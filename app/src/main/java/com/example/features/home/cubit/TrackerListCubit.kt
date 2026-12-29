/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/tracker_list_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import com.example.core.anilist.AniListService
import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TrackerListSource {
    data object MyListSource : TrackerListSource
    data class TrackerSource(val tracker: Tracker) : TrackerListSource
}

enum class TrackerListStatus { IDLE, LOADING, READY, ERROR }

data class TrackerListState(
    val source: TrackerListSource = TrackerListSource.MyListSource,
    val status: TrackerListStatus = TrackerListStatus.IDLE,
    val entries: List<MyListEntry> = emptyList(),
    val customListNames: List<String> = emptyList(),
) {
    val isMyList: Boolean get() = source is TrackerListSource.MyListSource
    val tracker: Tracker? get() = (source as? TrackerListSource.TrackerSource)?.tracker
}

class TrackerListCubit(
    val pinnedKind: ContentMode? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(TrackerListState())
    val state: StateFlow<TrackerListState> = _state.asStateFlow()

    private val cache = LinkedHashMap<Tracker, List<MyListEntry>>()
    private val nameCache = LinkedHashMap<Pair<Tracker, MediaKind>, List<String>>()
    private var viewKind: ContentMode? = null

    @Volatile
    private var isClosed = false

    private val activeKind: MediaKind
        get() {
            val mode = viewKind ?: pinnedKind ?: sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
            return if (mode.isReading) MediaKind.MANGA else MediaKind.ANIME
        }

    fun selectMyList() {
        if (_state.value.isMyList) return
        _state.value = TrackerListState()
    }

    fun selectTracker(tracker: Tracker, kind: ContentMode? = null) {
        if (kind != null) viewKind = kind
        val cached = cache[tracker]
        if (cached != null) {
            _state.value = TrackerListState(
                source = TrackerListSource.TrackerSource(tracker),
                status = TrackerListStatus.READY,
                entries = cached,
                customListNames = nameCache[tracker to activeKind].orEmpty(),
            )
            scope.launch { fetch(tracker) }
            return
        }
        _state.value = TrackerListState(
            source = TrackerListSource.TrackerSource(tracker),
            status = TrackerListStatus.LOADING,
        )
        scope.launch { fetch(tracker) }
    }

    fun selectKind(kind: ContentMode) {
        if (isClosed || viewKind == kind) return
        viewKind = kind
        val tracker = _state.value.tracker as? AniListService ?: return
        _state.value = _state.value.copy(
            customListNames = nameCache[tracker to activeKind].orEmpty(),
        )
        scope.launch { loadCustomListNames(tracker) }
    }

    suspend fun refresh() {
        val tracker = _state.value.tracker ?: return
        fetch(tracker)
    }

    fun invalidateCustomListNames() {
        nameCache.clear()
    }

    private suspend fun loadCustomListNames(tracker: AniListService) {
        val kind = activeKind
        val cached = nameCache[tracker to kind]
        if (cached != null) {
            if (!isClosed && _state.value.tracker == tracker) {
                _state.value = _state.value.copy(customListNames = cached)
            }
            return
        }
        try {
            val names = tracker.customListNames(kind = kind)
            nameCache[tracker to kind] = names
            if (isClosed || _state.value.tracker != tracker || kind != activeKind) return
            _state.value = _state.value.copy(customListNames = names)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Leave tabs off rather than disturbing a loaded library.
        }
    }

    private suspend fun fetch(tracker: Tracker) {
        try {
            val raw = tracker.fetchList()
            if (isClosed) return
            val entries = raw.map { t ->
                MyListEntry(
                    item = t.item,
                    status = t.status,
                    progress = t.progress,
                    score = t.score,
                    tmdbIsTv = t.tmdbIsTv,
                    updatedAtMs = t.updatedAtMs,
                    customLists = t.customLists,
                    isPrivate = t.isPrivate,
                    totalEpisodes = t.totalEpisodes,
                    nextAiringEpisode = t.nextAiringEpisode,
                    isUnreleased = t.isUnreleased,
                )
            }
            cache[tracker] = entries
            if (isClosed || _state.value.tracker != tracker) return
            _state.value = _state.value.copy(
                status = TrackerListStatus.READY,
                entries = entries,
            )
            if (tracker is AniListService) {
                scope.launch { loadCustomListNames(tracker) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            if (isClosed || _state.value.tracker != tracker) return
            _state.value = _state.value.copy(status = TrackerListStatus.ERROR)
        }
    }

    fun close() {
        isClosed = true
        scope.cancel()
    }
}
