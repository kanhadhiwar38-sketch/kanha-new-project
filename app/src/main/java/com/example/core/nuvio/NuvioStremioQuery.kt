/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_stremio_query.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import java.util.Locale

private val TMDB_ID_REGEX = Regex("^tmdb:([1-9][0-9]*)$")
private val IMDB_ID_REGEX = Regex("^tt[0-9]+$")
private val COORDINATES_REGEX = Regex("^([0-9]+):([1-9][0-9]*)$")

/** Narrow bridge view over `StremioRef` until `lib/core/stremio/` lands. */
interface NuvioStremioRef {
    val type: String
    val itemId: String
    val videoId: String?
}

data class StremioNuvioHints(
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val malId: Int? = null,
    val isTv: Boolean? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String? = null,
)

private fun isChannelType(type: String): Boolean {
    val lower = type.lowercase(Locale.ROOT)
    return lower == "tv" ||
        lower.startsWith("tv:") ||
        lower.startsWith("channel") ||
        lower == "live"
}

private fun isMovieType(type: String): Boolean {
    val lower = type.lowercase(Locale.ROOT)
    return lower.startsWith("movie") || lower.startsWith("film")
}

suspend fun resolveNuvioQueryForStremio(
    ref: NuvioStremioRef,
    imdbToTmdb: (suspend (imdbId: String) -> Int?)? = null,
    animeLookup: NuvioAnimeLookup? = null,
    hints: StremioNuvioHints? = null,
): NuvioQuery? {
    if (isChannelType(ref.type)) return null
    val movie = if (hints?.isTv == null) isMovieType(ref.type) else !hints.isTv
    val type = ref.type.lowercase(Locale.ROOT)
    val video = ref.videoId
    val prefix = "${ref.itemId}:"
    val tail = if (video != null && video.startsWith(prefix)) {
        video.substring(prefix.length)
    } else {
        ""
    }
    val coordinates = COORDINATES_REGEX.matchEntire(tail)
    val season = hints?.season ?: coordinates?.groupValues?.getOrNull(1)?.toIntOrNull()
    val episode = hints?.episode ?: coordinates?.groupValues?.getOrNull(2)?.toIntOrNull()
    val hintedTmdb = hints?.tmdbId
    val hasTmdbHint = hintedTmdb != null && hintedTmdb > 0
    val animeId = when {
        isNuvioAnimeId(ref.itemId) -> ref.itemId
        (hints?.malId ?: 0) > 0 -> "mal:${hints!!.malId}"
        else -> null
    }
    if (!hasTmdbHint && animeId != null && animeLookup != null) {
        return resolveAnimeTmdbMapping(
            id = animeId,
            flatEpisode = hints?.episode ?: episode ?: tail.toIntOrNull(),
            lookup = animeLookup,
        )
    }
    if (!movie && type != "series" && hints?.isTv != true) return null
    if (!movie && (season == null || season < 0 || episode == null || episode < 1)) return null
    if (!movie && season == 0 && (hasTmdbHint || animeId != null)) return null

    var id = if (hasTmdbHint) {
        hintedTmdb.toString()
    } else {
        TMDB_ID_REGEX.matchEntire(ref.itemId)?.groupValues?.getOrNull(1)
    }
    val imdb = hints?.imdbId ?: ref.itemId
    if (id == null && IMDB_ID_REGEX.matches(imdb)) {
        val found = imdbToTmdb?.invoke(imdb)
        if (found != null && found > 0) id = found.toString()
    }
    if (id == null) return null
    return NuvioQuery(
        tmdbId = id,
        mediaType = if (movie) "movie" else "tv",
        season = if (movie) null else season,
        episode = if (movie) null else episode,
    )
}
