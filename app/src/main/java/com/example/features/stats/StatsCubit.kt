/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/stats/stats_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.stats

import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.playback.HistoryEntry
import com.example.core.playback.ListStatusStore
import com.example.core.playback.MyListStore
import com.example.core.playback.ResumeStore
import com.example.core.playback.WatchHistory
import com.example.core.reading.ReadEntry
import com.example.core.reading.ReadHistory
import com.example.core.reading.ReadStore
import com.example.core.stats.BackfillEpisodeEvent
import com.example.core.stats.DayActivity
import com.example.core.stats.StatsActivityLog
import com.example.core.stats.StatsGenreCache
import com.example.core.stats.StatsInputs
import com.example.core.stats.TrackStats
import com.example.core.stats.computeTrackStats
import com.example.core.tracker.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class StatsState(
    val watching: TrackStats,
    val reading: TrackStats,
)

private data class StatsSnap(
    val myList: List<MediaItem>,
    val history: List<HistoryEntry>,
    val reads: List<ReadEntry>,
    val epsCount: Int,
    val epsMs: Long,
    val epsShows: Set<String>,
    val chsCount: Int,
    val chsShows: Set<String>,
    val days: List<DayActivity>,
    val statuses: ListStatusStore?,
) {
    fun libraryGenres(reading: Boolean): Map<String, List<String>> {
        val done = if (reading) chsShows else epsShows
        val out = LinkedHashMap<String, List<String>>()
        for (m in myList) {
            if (isReading(m) == reading && m.genres.isNotEmpty()) {
                val k = keyOf(m)
                if (k in done) out[k] = m.genres
            }
        }
        return out
    }

    fun malIds(reading: Boolean): List<Int> {
        val have = libraryGenres(reading).keys
        return if (reading) {
            reads.mapNotNull { r ->
                val k = "${r.sourceId}::${r.showId}"
                if (k in chsShows && k !in have) malOf(r.showId) else null
            }
        } else {
            history.mapNotNull { h ->
                val k = "${h.sourceId}::${h.showId}"
                if (h.malId != null && k in epsShows && k !in have) h.malId else null
            }
        }
    }

    fun tmdbIds(): List<Int> {
        val have = libraryGenres(false).keys
        return myList.mapNotNull { m ->
            if (m.tmdbId != null && m.type == ProviderType.MOVIE &&
                keyOf(m) !in have && keyOf(m) in epsShows
            ) {
                m.tmdbId
            } else null
        }
    }

    companion object {
        private val MAL_RE = Regex("^mal:(\\d+)$")
        fun isReading(m: MediaItem) = m.type == ProviderType.MANGA || m.type == ProviderType.NOVEL
        fun keyOf(m: MediaItem) = "${m.sourceId}::${m.id}"
        fun malOf(showId: String): Int? = MAL_RE.matchEntire(showId)?.groupValues?.get(1)?.toIntOrNull()

        fun take(): StatsSnap {
            val myList = sl.getOrNull<MyListStore>()?.all().orEmpty()
            val history = sl.getOrNull<WatchHistory>()?.all().orEmpty()
            val reads = sl.getOrNull<ReadHistory>()?.all().orEmpty()
            val resumeTotals = sl.getOrNull<ResumeStore>()?.finishedSummary()
            val readTotals = sl.getOrNull<ReadStore>()?.finishedSummary()
            val days = sl.getOrNull<StatsActivityLog>()?.all().orEmpty()
            val statuses = sl.getOrNull<ListStatusStore>()

            return StatsSnap(
                myList = myList,
                history = history,
                reads = reads,
                epsCount = resumeTotals?.count ?: history.count { it.finished },
                epsMs = resumeTotals?.totalMs ?: history.filter { it.finished }.sumOf { it.durationMs },
                epsShows = resumeTotals?.shows ?: history.filter { it.finished }.mapTo(HashSet()) { "${it.sourceId}::${it.showId}" },
                chsCount = readTotals?.count ?: reads.count { it.finished },
                chsShows = readTotals?.shows ?: reads.filter { it.finished }.mapTo(HashSet()) { "${it.sourceId}::${it.showId}" },
                days = days,
                statuses = statuses,
            )
        }
    }
}

class StatsCubit(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow(compute(StatsSnap.take()))
    val state: StateFlow<StatsState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            val snap = StatsSnap.take()
            var changed = backfill(snap)
            changed = changed || fillGenres(snap)
            if (changed) {
                _state.value = compute(StatsSnap.take())
            }
        }
    }

    private suspend fun backfill(s: StatsSnap): Boolean {
        val log = sl.getOrNull<StatsActivityLog>() ?: return false
        val episodes = s.history.filter { it.finished }.map {
            BackfillEpisodeEvent(atMs = it.updatedAt, ms = it.durationMs)
        }
        val chapters = s.reads.filter { it.finished }.map { it.updatedMs }
        return log.backfillOnce(episodes = episodes, chaptersMs = chapters)
    }

    private suspend fun fillGenres(s: StatsSnap): Boolean {
        val cache = sl.getOrNull<StatsGenreCache>() ?: return false
        val a = cache.fill(MediaKind.ANIME, s.malIds(reading = false))
        val m = cache.fill(MediaKind.MANGA, s.malIds(reading = true))
        val t = cache.fillTmdb(s.tmdbIds())
        return a || m || t
    }

    companion object {
        private fun genreTally(
            malIds: List<Int>,
            kind: MediaKind,
            tmdb: List<Int> = emptyList(),
            library: Map<String, List<String>> = emptyMap(),
        ): Pair<Map<String, Int>, Int> {
            val counts = LinkedHashMap<String, Int>()
            var titles = 0
            fun add(g: List<String>?) {
                if (g.isNullOrEmpty()) return
                titles++
                for (name in g) {
                    counts[name] = (counts[name] ?: 0) + 1
                }
            }
            library.values.forEach(::add)
            for (id in malIds.toSet()) add(StatsGenreCache.cached(kind, id))
            for (id in tmdb.toSet()) add(StatsGenreCache.cachedTmdb(id))
            return counts to titles
        }

        private fun compute(s: StatsSnap): StatsState {
            val now = System.currentTimeMillis()
            val (wCounts, wTitles) = genreTally(
                malIds = s.malIds(reading = false),
                kind = MediaKind.ANIME,
                tmdb = s.tmdbIds(),
                library = s.libraryGenres(reading = false),
            )
            val (rCounts, rTitles) = genreTally(
                malIds = s.malIds(reading = true),
                kind = MediaKind.MANGA,
                library = s.libraryGenres(reading = true),
            )

            fun done(m: MediaItem): Boolean = s.statuses?.statusOf(m) == WatchStatus.COMPLETED

            val watchedKeys = s.history.mapTo(HashSet()) { "${it.sourceId}::${it.showId}" }
            val watchedItems = s.myList.filter { !StatsSnap.isReading(it) && StatsSnap.keyOf(it) in watchedKeys }
            val startedWatching = s.history
                .filter { "${it.sourceId}::${it.showId}" in s.epsShows }
                .mapTo(HashSet()) { "${it.sourceId}::${it.showId}" }

            val watching = computeTrackStats(
                StatsInputs(
                    reading = false,
                    total = s.epsCount,
                    watchedMs = s.epsMs,
                    titlesStarted = startedWatching.size,
                    titlesFinished = s.myList.count { !StatsSnap.isReading(it) && done(it) },
                    days = s.days,
                    todayMs = now,
                    genreCounts = wCounts,
                    genreTitles = wTitles,
                    balanceA = watchedItems.count { it.type == ProviderType.ANIME },
                    balanceB = watchedItems.count { it.type == ProviderType.MOVIE },
                ),
            )

            val startedReading = s.reads
                .filter { "${it.sourceId}::${it.showId}" in s.chsShows }
                .mapTo(HashSet()) { "${it.sourceId}::${it.showId}" }

            val reading = computeTrackStats(
                StatsInputs(
                    reading = true,
                    total = s.chsCount,
                    watchedMs = 0L,
                    titlesStarted = startedReading.size,
                    titlesFinished = s.myList.count { StatsSnap.isReading(it) && done(it) },
                    days = s.days,
                    todayMs = now,
                    genreCounts = rCounts,
                    genreTitles = rTitles,
                    balanceA = s.reads.count { it.type == ProviderType.MANGA },
                    balanceB = s.reads.count { it.type == ProviderType.NOVEL },
                ),
            )

            return StatsState(watching = watching, reading = reading)
        }
    }
}
