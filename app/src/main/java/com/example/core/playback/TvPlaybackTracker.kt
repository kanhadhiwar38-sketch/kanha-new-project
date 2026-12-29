/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/tv_playback_tracker.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.Episode
import kotlin.math.truncate

/**
 * Bridge contracts for `SimklPlaybackSession` and `TrackerHub` until
 * `lib/core/tracker/` lands.
 */
interface SimklPlaybackSessionBridge {
    fun update(positionMs: Long, durationMs: Long, playing: Boolean, completed: Boolean)
    fun stop()
}

interface TrackerHubBridge {
    fun simklPlayback(
        malId: Int? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int? = null,
        season: Int? = null,
    ): SimklPlaybackSessionBridge?

    fun markWatching(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
    )

    fun scrobble(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int,
        simklLive: Boolean = false,
        season: Int? = null,
    )
}

/**
 * Global hook providing the default [TrackerHubBridge] when `lib/core/tracker/`
 * is registered.
 */
object TvPlaybackTrackerHooks {
    @Volatile
    var trackerHubProvider: () -> TrackerHubBridge? = { null }
}

/**
 * Session-scoped AniList/MAL/Simkl auto-tracking for TV players.
 */
class TvPlaybackTracker(
    val malId: Int? = null,
    val scrobbleTitle: String? = null,
    val tmdbId: Int? = null,
    val tmdbIsTv: Boolean = false,
    val imdbId: String? = null,
    private val hub: TrackerHubBridge? = null,
) {
    private val scrobbled = HashSet<Int>()
    private var markedWatching = false
    private var live: SimklPlaybackSessionBridge? = null
    private var liveIndex = -1

    val hasTitleId: Boolean
        get() = malId != null ||
            !scrobbleTitle.isNullOrEmpty() ||
            tmdbId != null ||
            !imdbId.isNullOrEmpty()

    private val tracker: TrackerHubBridge?
        get() = hub ?: TvPlaybackTrackerHooks.trackerHubProvider()

    fun reset() {
        scrobbled.clear()
        markedWatching = false
        stopLive()
    }

    /** Feed the TV player's timeline to Simkl on every progress event. */
    fun liveProgress(
        index: Int,
        episode: Episode,
        positionMs: Long,
        durationMs: Long,
        playing: Boolean = true,
        completed: Boolean = false,
    ) {
        if (!hasTitleId) return
        val h = tracker ?: return
        if (index != liveIndex) {
            live?.stop()
            live = null
            liveIndex = index
        }
        val epNum = episode.number ?: (index + 1).toDouble()
        if (live == null) {
            live = h.simklPlayback(
                malId = malId,
                tmdbId = tmdbId,
                tmdbIsTv = tmdbIsTv,
                imdbId = imdbId,
                episode = if (epNum > 0.0 && epNum == truncate(epNum)) epNum.toInt() else null,
                season = episode.season,
            )
        }
        live?.update(
            positionMs = positionMs,
            durationMs = durationMs,
            playing = playing,
            completed = completed,
        )
    }

    /** Player closed or switched away: flush one final Simkl stop. */
    fun stopLive() {
        live?.stop()
        live = null
        liveIndex = -1
    }

    fun maybeMarkWatching() {
        if (markedWatching || !hasTitleId) return
        val h = tracker ?: return
        markedWatching = true
        h.markWatching(
            malId = malId,
            title = scrobbleTitle,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
        )
    }

    /**
     * Push episode progress to connected trackers when [positionMs] crosses
     * 92% or when [force] is true (natural completion / HLS without duration).
     */
    fun maybeScrobble(
        index: Int,
        episode: Episode,
        positionMs: Long,
        durationMs: Long,
        force: Boolean = false,
    ) {
        if (!hasTitleId) return
        maybeMarkWatching()
        val fire = if (force) {
            !scrobbled.contains(index)
        } else {
            shouldScrobble(
                positionMs = positionMs,
                durationMs = durationMs,
                alreadyScrobbled = scrobbled.contains(index),
            )
        }
        if (!fire) return
        val epNum = episode.number ?: (index + 1).toDouble()
        if (epNum <= 0.0 || epNum != truncate(epNum)) return
        val h = tracker ?: return
        scrobbled.add(index)
        h.scrobble(
            malId = malId,
            title = scrobbleTitle,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            episode = epNum.toInt(),
            simklLive = live != null && durationMs > 0L,
            season = episode.season,
        )
    }
}
