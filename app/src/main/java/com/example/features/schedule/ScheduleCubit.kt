/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/schedule/schedule_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.schedule

import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.normalizeTitle
import com.example.core.playback.MyListStore
import com.example.core.schedule.AiringEntry
import com.example.core.schedule.AiringService
import com.example.core.schedule.ComingSoonEntry
import com.example.core.schedule.ComingSoonService
import com.example.core.schedule.FollowedShows
import com.example.core.schedule.filterByFollowed
import com.example.core.schedule.filterByMalIds
import com.example.core.schedule.groupByLocalDay
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TreeMap

data class ScheduleState(
    val airingAll: List<AiringEntry> = emptyList(),
    /** Day midnight ms -> entries */
    val airingByDay: Map<Long, List<AiringEntry>> = emptyMap(),
    val myListByDay: Map<Long, List<AiringEntry>> = emptyMap(),
    val comingSoon: List<ComingSoonEntry> = emptyList(),
    val loadingAiring: Boolean = true,
    val loadingSoon: Boolean = true,
    val errorAiring: Boolean = false,
    val offline: Boolean = false,
    val errorSoon: Boolean = false,
    val selectedDayMs: Long? = null,
    val myListOnly: Boolean = false,
    val followed: FollowedShows = FollowedShows(),
    val soonByDay: Map<Long, List<ComingSoonEntry>> = emptyMap(),
    val connectedTrackerNames: List<String> = emptyList(),
    val trackerFilterName: String? = null,
    val trackerFollowedByName: Map<String, FollowedShows> = emptyMap(),
    val loadingTrackerName: String? = null,
) {
    val activeFollowed: FollowedShows?
        get() {
            if (myListOnly) return followed
            val name = trackerFilterName ?: return null
            return trackerFollowedByName[name] ?: FollowedShows()
        }
}

class ScheduleCubit(
    private val airing: AiringService,
    private val comingSoon: ComingSoonService,
    private val myList: MyListStore? = null,
    private val trackers: TrackerHub? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow(ScheduleState())
    val state: StateFlow<ScheduleState> = _state.asStateFlow()

    init {
        load()
    }

    fun selectDay(dayMs: Long) {
        val norm = localDayMidnight(dayMs)
        _state.value = _state.value.copy(selectedDayMs = norm)
    }

    fun toggleMyListOnly() {
        val cur = _state.value
        val next = !cur.myListOnly
        _state.value = cur.copy(
            myListOnly = next,
            trackerFilterName = if (next) null else cur.trackerFilterName,
        )
    }

    fun selectAllFilter() {
        _state.value = _state.value.copy(
            myListOnly = false,
            trackerFilterName = null,
        )
    }

    fun selectMyListFilter() {
        _state.value = _state.value.copy(
            myListOnly = true,
            trackerFilterName = null,
        )
    }

    fun selectTrackerFilter(trackerName: String) {
        val cur = _state.value
        if (cur.trackerFilterName == trackerName && !cur.myListOnly) {
            selectAllFilter()
            return
        }
        val cached = cur.trackerFollowedByName[trackerName]
        _state.value = cur.copy(
            myListOnly = false,
            trackerFilterName = trackerName,
            loadingTrackerName = if (cached == null) trackerName else null,
        )
        if (cached != null) return

        val tracker = trackers?.connected?.firstOrNull {
            !it.supportsReading && it.displayName == trackerName
        } ?: return

        scope.launch {
            val loaded = fetchTrackerFollowed(tracker)
            val now = _state.value
            val updatedMap = now.trackerFollowedByName.toMutableMap().apply {
                put(trackerName, loaded)
            }
            _state.value = now.copy(
                trackerFollowedByName = updatedMap,
                loadingTrackerName = if (now.trackerFilterName == trackerName) null else now.loadingTrackerName,
            )
        }
    }

    private suspend fun fetchTrackerFollowed(tracker: Tracker): FollowedShows = try {
        val list = tracker.fetchList()
        followedFromItems(list.map { it.item })
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        FollowedShows()
    }

    fun load() {
        val today = localDayMidnight(System.currentTimeMillis())
        val myListItems = myList?.all().orEmpty()
        val trackedIds = myListItems.mapNotNull { it.malId }.toSet()
        val followed = followedFromItems(myListItems)
        val connectedAnimeTrackers = trackers?.connected
            ?.filter { !it.supportsReading }
            ?.map { it.displayName }
            .orEmpty()

        val cur = _state.value
        _state.value = cur.copy(
            loadingAiring = true,
            loadingSoon = true,
            errorAiring = false,
            offline = false,
            errorSoon = false,
            selectedDayMs = cur.selectedDayMs ?: today,
            followed = followed,
            connectedTrackerNames = connectedAnimeTrackers,
            trackerFilterName = cur.trackerFilterName?.takeIf { it in connectedAnimeTrackers },
        )

        scope.launch {
            coroutineScope {
                val airingJob = async {
                    try {
                        val entries = airing.weekAiring()
                        val byDay = groupByLocalDay(entries)
                        val myDay = groupByLocalDay(
                            if (followed.isEmpty) filterByMalIds(entries, trackedIds)
                            else filterByFollowed(entries, followed),
                        )
                        _state.value = _state.value.copy(
                            airingAll = entries,
                            airingByDay = byDay,
                            myListByDay = myDay,
                            loadingAiring = false,
                            errorAiring = entries.isEmpty() && airing.lastFailureOffline,
                            offline = airing.lastFailureOffline,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        _state.value = _state.value.copy(
                            loadingAiring = false,
                            errorAiring = true,
                            offline = airing.lastFailureOffline,
                        )
                    }
                }
                val soonJob = async {
                    try {
                        val soon = comingSoon.upcoming()
                        val grouped = groupSoonByDay(soon)
                        _state.value = _state.value.copy(
                            comingSoon = soon,
                            soonByDay = grouped,
                            loadingSoon = false,
                            errorSoon = false,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        _state.value = _state.value.copy(
                            loadingSoon = false,
                            errorSoon = true,
                        )
                    }
                }
                airingJob.await()
                soonJob.await()
            }
        }
    }

    private fun followedFromItems(items: List<MediaItem>): FollowedShows {
        val ids = LinkedHashSet<Int>()
        val titles = LinkedHashSet<String>()
        for (m in items) {
            if (m.type == ProviderType.MANGA || m.type == ProviderType.NOVEL) continue
            m.malId?.let { ids.add(it) }
            val norm = normalizeTitle(m.title)
            if (norm.isNotEmpty()) titles.add(norm)
            m.englishTitle?.let { eng ->
                val enNorm = normalizeTitle(eng)
                if (enNorm.isNotEmpty()) titles.add(enNorm)
            }
        }
        return FollowedShows(malIds = ids, titles = titles)
    }

    private fun groupSoonByDay(entries: List<ComingSoonEntry>): Map<Long, List<ComingSoonEntry>> {
        val out = TreeMap<Long, MutableList<ComingSoonEntry>>()
        for (e in entries) {
            val ms = e.releaseDateMs ?: continue
            val day = localDayMidnight(ms)
            out.getOrPut(day) { ArrayList() }.add(e)
        }
        return out
    }

    companion object {
        fun localDayMidnight(epochMs: Long): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = epochMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }
    }
}
