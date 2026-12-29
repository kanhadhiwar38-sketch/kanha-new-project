/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/film.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Minimal kind classification mirroring `ZKind` from `lib/core/zmode/zmode_ids.dart`.
 * Will delegate directly to `ZmodeIds.parseShow` once `lib/core/zmode/` is migrated.
 */
enum class FilmZKind {
    MOVIE,
    TV,
    ANIME,
}

/**
 * Cross-folder wiring hook for `lib/core/models/film.dart`.
 * Attach `{ url -> ZmodeIds.parseShow(url)?.kind?.toFilmZKind() }` when
 * `lib/core/zmode/zmode_ids.dart` is migrated.
 */
var zmKindResolver: ((String) -> FilmZKind?)? = null

/**
 * Exact Kotlin port of `isFilmContent` from `lib/core/models/film.dart`.
 *
 * True when this title plays as one continuous video — a film.
 *
 * Metadata first, so a partial source listing (an airing show with one
 * episode out) can never be misread: a zm movie url, an AniList MOVIE
 * format, or a TMDB movie id all say "film" outright. Only a metadata-less
 * title falls back to the single-entry heuristic, and then only when the
 * entry is titled like the whole show ("A", "Movie", "Full Movie") — a
 * generic "Episode 1" is an episode, not a film.
 *
 * Note: The `MediaDetail.isFilm` extension property will be added right here
 * once `media_detail.dart` and `provider_info.dart` are migrated later in
 * `lib/core/models/`.
 */
fun isFilmContent(
    episodes: List<Episode>,
    showTitle: String? = null,
    format: String? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    zmUrl: String? = null,
): Boolean {
    val kind = zmUrl?.let { zmKindResolver?.invoke(it) }
    if (kind == FilmZKind.MOVIE) return true
    if (kind == FilmZKind.TV || tmdbIsTv) return false

    val f = format?.trim()?.lowercase()
    if (!f.isNullOrEmpty()) return f == "movie"
    if (tmdbId != null) return true
    if (kind == FilmZKind.ANIME) return false
    if (episodes.size != 1) return false

    val t = episodes.single().title.trim().lowercase()
    if (t.isEmpty()) return false
    val show = showTitle?.trim()?.lowercase().orEmpty()
    return t == show || t == "movie" || t.startsWith("full movie")
}
