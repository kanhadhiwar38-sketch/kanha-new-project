/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/schedule/schedule_models.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.schedule

/**
 * One anime episode airing event (from AniList AiringSchedule).
 */
data class AiringEntry(
    val malId: Int?,
    val title: String,
    /**
     * The other title AniList had (romaji when [title] is the English one).
     *
     * Kept because the "My List" filter falls back to matching titles, and a
     * list entry saved from a source is usually the romaji spelling while
     * AniList hands back the English one. Null when they're the same.
     */
    val altTitle: String? = null,
    val coverUrl: String?,
    val episode: Int,
    /** Local epoch milliseconds at which this episode airs. */
    val airsAtLocalMs: Long,
    val format: String,
    /** Wide 16:9 art (AniList `bannerImage`), for the New & Hot backdrop cards. */
    val bannerUrl: String? = null,
    /** Plain-text synopsis (AniList `description`), or null. */
    val synopsis: String? = null,
)

/**
 * One upcoming movie/TV title (from Simkl calendar or TMDB Discover).
 */
data class ComingSoonEntry(
    val tmdbId: Int,
    val isTv: Boolean,
    val title: String,
    val posterUrl: String?,
    /** Local/date epoch milliseconds for the release date, or null if TBA. */
    val releaseDateMs: Long?,
    /** Wide 16:9 art (TMDB `backdrop_path`); falls back to [posterUrl]. */
    val backdropUrl: String? = null,
    /** Plain-text synopsis (TMDB `overview`), or null. */
    val synopsis: String? = null,
    /**
     * `S2E7` for a dated TV airing, null for a movie release (or a TV entry
     * from a source that only knows premieres).
     */
    val episodeLabel: String? = null,
    /**
     * Simkl's popularity rank — LOWER is more popular. Null when the feed has
     * none, which is most movies. Used only for ordering a day's rows.
     */
    val rank: Int? = null,
)
