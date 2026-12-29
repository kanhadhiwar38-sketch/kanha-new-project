/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/tracker_hub.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import com.example.core.anilist.AniListService
import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.models.WatchStatus
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.SimklPlaybackSessionBridge
import com.example.core.playback.TrackerHubBridge
import com.example.core.privacy.IncognitoMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Fans every list/progress write out to all connected trackers at once
 * (AniList + MyAnimeList + Simkl + MangaBaka). Each tracker self-gates, and a
 * failure in one never blocks the others.
 */
class TrackerHub(
    val trackers: List<Tracker>,
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    val connected: List<Tracker>
        get() = trackers.filter { it.isConnected }

    val anyConnected: Boolean
        get() = trackers.any { it.isConnected }

    fun forMode(mode: ContentMode): List<Tracker> = if (mode.isReading) {
        trackers.filter { it.supportsReading }
    } else {
        trackers.filter(::trackerSupportsVideo)
    }

    fun connectedForMode(mode: ContentMode): List<Tracker> =
        forMode(mode).filter { it.isConnected }

    fun simklPlayback(
        malId: Int? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int? = null,
        season: Int? = null,
        seasonEpisode: Int? = null,
    ): SimklPlaybackSession? {
        for (tracker in trackers) {
            if (tracker is SimklService) {
                return tracker.playbackSession(
                    malId = malId,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                    episode = episode,
                    season = season,
                    seasonEpisode = seasonEpisode,
                    allowed = { autoTrackOn && !IncognitoMode.on },
                )
            }
        }
        return null
    }

    suspend fun markWatching(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        kind: MediaKind = MediaKind.ANIME,
        simklLive: Boolean = false,
    ) {
        if (!autoTrackOn || IncognitoMode.on) return
        fan { t ->
            if (!(simklLive && t is SimklService)) {
                t.markWatching(
                    malId = malId,
                    title = title,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                    kind = kind,
                )
            }
        }
    }

    suspend fun scrobble(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int,
        season: Int? = null,
        seasonEpisode: Int? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
        auto: Boolean = true,
        simklLive: Boolean = false,
    ) {
        if (auto && !autoTrackOn) return
        if (IncognitoMode.on) return
        fan { t ->
            if (!(auto && simklLive && t is SimklService)) {
                t.scrobble(
                    malId = malId,
                    title = title,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                    episode = episode,
                    season = season,
                    seasonEpisode = seasonEpisode,
                    kind = kind,
                    novel = novel,
                )
            }
        }
    }

    suspend fun setStatus(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        status: WatchStatus,
        kind: MediaKind = MediaKind.ANIME,
    ) = fan { t ->
        t.setStatus(
            malId = malId,
            title = title,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            status = status,
            kind = kind,
        )
    }

    suspend fun removeFromList(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        kind: MediaKind = MediaKind.ANIME,
    ) = fan { t ->
        t.removeFromList(
            malId = malId,
            title = title,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            kind = kind,
        )
    }

    suspend fun fetchEntry(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedIds: Map<String, String>? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): TrackerEntry? {
        val results = fetchEntries(
            malId = malId,
            title = title,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            pinnedIds = pinnedIds,
            kind = kind,
            novel = novel,
        )
        return results.firstOrNull { it.onList } ?: results.firstOrNull()
    }

    suspend fun fetchEntries(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedIds: Map<String, String>? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): List<TrackerEntry> = coroutineScope {
        connected.map { t ->
            async {
                try {
                    t.fetchEntry(
                        malId = malId,
                        title = title,
                        tmdbId = tmdbId,
                        tmdbIsTv = tmdbIsTv,
                        imdbId = imdbId,
                        pinnedId = pinnedIds?.get(t.displayName),
                        kind = kind,
                        novel = novel,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
    }

    suspend fun updateEntry(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedIds: Map<String, String>? = null,
        status: WatchStatus? = null,
        score: Double? = null,
        progress: Int? = null,
        isPrivate: Boolean? = null,
        kind: MediaKind = MediaKind.ANIME,
    ) {
        if (isPrivate != null) {
            for (tracker in connected.filterIsInstance<AniListService>()) {
                tracker.updateEntry(
                    malId = malId,
                    title = title,
                    pinnedId = pinnedIds?.get(tracker.displayName),
                    isPrivate = isPrivate,
                    kind = kind,
                )
            }
            if (status == null && score == null && progress == null) return
        }
        fan { t ->
            t.updateEntry(
                malId = malId,
                title = title,
                tmdbId = tmdbId,
                tmdbIsTv = tmdbIsTv,
                imdbId = imdbId,
                pinnedId = pinnedIds?.get(t.displayName),
                status = status,
                score = score,
                progress = progress,
                kind = kind,
            )
        }
    }

    suspend fun searchEntries(
        query: String,
        kind: MediaKind = MediaKind.ANIME,
    ): List<TrackerSearchResult> = coroutineScope {
        connected.map { t ->
            async {
                try {
                    t.searchEntries(query, kind = kind)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun fan(op: suspend (Tracker) -> Unit) = coroutineScope {
        connected.map { t ->
            async {
                try {
                    op(t)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
            }
        }.awaitAll()
    }

    /** Adapts this [TrackerHub] for [com.example.core.playback.TvPlaybackTracker]. */
    fun asTvPlaybackTrackerHubBridge(): TrackerHubBridge = object : TrackerHubBridge {
        override fun simklPlayback(
            malId: Int?,
            tmdbId: Int?,
            tmdbIsTv: Boolean,
            imdbId: String?,
            episode: Int?,
            season: Int?,
        ): SimklPlaybackSessionBridge? = this@TrackerHub.simklPlayback(
            malId = malId,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            episode = episode,
            season = season,
        )

        override fun markWatching(
            malId: Int?,
            title: String?,
            tmdbId: Int?,
            tmdbIsTv: Boolean,
            imdbId: String?,
        ) {
            backgroundScope.launch {
                this@TrackerHub.markWatching(
                    malId = malId,
                    title = title,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                )
            }
        }

        override fun scrobble(
            malId: Int?,
            title: String?,
            tmdbId: Int?,
            tmdbIsTv: Boolean,
            imdbId: String?,
            episode: Int,
            simklLive: Boolean,
            season: Int?,
        ) {
            backgroundScope.launch {
                this@TrackerHub.scrobble(
                    malId = malId,
                    title = title,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                    episode = episode,
                    season = season,
                    simklLive = simklLive,
                )
            }
        }
    }

    companion object {
        private val autoTrackOn: Boolean
            get() = !sl.isRegistered<PlaybackPrefs>() || sl.get<PlaybackPrefs>().autoTrack
    }
}

/** False for MangaBaka, which is reading-only. */
fun trackerSupportsVideo(t: Tracker): Boolean = t !is MangaBakaService
