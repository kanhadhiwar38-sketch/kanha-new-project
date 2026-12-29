/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/poster_source/custom_poster_source.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.poster_source

import com.example.core.models.MediaItem
import com.example.core.models.MediaRelation
import com.example.core.models.ProviderType

/**
 * Temporary bridge for `HistoryEntry` fields consumed by [CustomPosterSource]
 * until `lib/core/playback/watch_history.dart` is migrated.
 */
interface CustomPosterHistoryRef {
    val showUrl: String
    val showId: String
    val malId: Int?
}

/**
 * Applies the Custom Poster Source to Zangetsu's content models.
 *
 * Returns only the resolved URL (or null): the caller keeps its original
 * poster and hands both to the image loader, so a failed custom load can fall
 * back without touching the model or the cached list.
 */
object CustomPosterSource {
    /**
     * Hook wired to `ZmodeIds.parseShow(url)?.let { it.id to (it.kind == ZKind.movie) }`
     * once `lib/core/zmode/zmode_ids.dart` is migrated.
     */
    @Volatile
    var zmShowResolver: ((url: String) -> Pair<String, Boolean>?)? = null

    /**
     * Custom poster for a browse/detail [MediaItem], or null to keep `cover`.
     *
     * Manga and novel rows always return null because their covers carry no
     * IMDb/TMDB identity.
     */
    fun urlForItem(
        item: MediaItem,
        surface: CustomPosterSurface,
        shape: String,
    ): String? {
        if (item.type == ProviderType.MANGA || item.type == ProviderType.NOVEL) {
            return null
        }
        val pattern = CustomPosterPrefs.patternForSurface(surface)
        if (pattern.isEmpty()) return null
        if (shape == "landscape" && !CustomPosterUrlResolver.patternSupportsShape(pattern)) {
            // A poster-only service cannot supply 16:9 art. Keep the real backdrop.
            return null
        }
        return CustomPosterUrlResolver.resolve(
            pattern = pattern,
            ids = idsForItem(item),
            type = contentTypeForItem(item),
            shape = shape,
        )
    }

    fun idsForItem(item: MediaItem): CustomPosterIds =
        CustomPosterUrlResolver.extractIds(
            metaId = item.id,
            explicitImdbId = item.imdbId,
            explicitTmdbId = item.tmdbId?.toString(),
            explicitAnilistId = item.anilistId?.toString(),
            explicitMalId = item.malId?.toString(),
        )

    /** `movie` or `series` for the `{type}` placeholder. */
    fun contentTypeForItem(item: MediaItem): String {
        if (item.tmdbIsTv) return "series"
        val id = item.id
        // An id that says "movie" wins over the blanket anime rule below.
        if (id.startsWith("movie:") || id.startsWith("tmdb:movie:")) return "movie"
        if (id.startsWith("series:") ||
            id.startsWith("tv:") ||
            id.startsWith("tmdb:tv:")
        ) {
            return "series"
        }
        // Anime without a movie id is treated as a series (the common case).
        return if (item.type == ProviderType.ANIME) "series" else "movie"
    }

    /**
     * Custom poster for a Continue Watching entry.
     *
     * History stores the show URL (`zm://kind/id`) rather than a [MediaItem];
     * parsing it recovers the canonical metadata id.
     */
    fun urlForHistory(
        entry: CustomPosterHistoryRef,
        surface: CustomPosterSurface,
        shape: String,
    ): String? {
        val pattern = CustomPosterPrefs.patternForSurface(surface)
        if (pattern.isEmpty()) return null
        // Continue Watching cards are landscape; a pattern without {shape}
        // still supplies art resolved as a poster overlay.
        val actualShape = if (shape == "landscape" && !CustomPosterUrlResolver.patternSupportsShape(pattern)) {
            "poster"
        } else {
            shape
        }
        return CustomPosterUrlResolver.resolve(
            pattern = pattern,
            ids = idsForHistory(entry),
            type = contentTypeForHistory(entry),
            shape = actualShape,
        )
    }

    fun idsForHistory(entry: CustomPosterHistoryRef): CustomPosterIds {
        val canonical = zmShowResolver?.invoke(entry.showUrl)
        val id = canonical?.first ?: entry.showId
        return CustomPosterUrlResolver.extractIds(
            metaId = id,
            explicitMalId = entry.malId?.toString(),
        )
    }

    fun contentTypeForHistory(entry: CustomPosterHistoryRef): String {
        val isMovie = zmShowResolver?.invoke(entry.showUrl)?.second
        return if (isMovie == true) "movie" else "series"
    }

    /** Custom poster for a Details → Relations/More Like This card. */
    fun urlForRelation(
        relation: MediaRelation,
        surface: CustomPosterSurface,
        shape: String,
    ): String? {
        if (relation.isReading) return null
        val pattern = CustomPosterPrefs.patternForSurface(surface)
        if (pattern.isEmpty()) return null
        if (shape == "landscape" && !CustomPosterUrlResolver.patternSupportsShape(pattern)) {
            return null
        }
        return CustomPosterUrlResolver.resolve(
            pattern = pattern,
            ids = idsForRelation(relation),
            type = if (relation.tmdbId != null && !relation.tmdbIsTv) "movie" else "series",
            shape = shape,
        )
    }

    fun idsForRelation(relation: MediaRelation): CustomPosterIds {
        val tmdbId = relation.tmdbId?.toString()
        val malId = relation.malId?.toString()
        val anilistId = relation.anilistId?.toString()
        val metaId = when {
            tmdbId != null -> "tmdb:$tmdbId"
            malId != null -> "mal:$malId"
            anilistId != null -> "anilist:$anilistId"
            else -> ""
        }
        return CustomPosterUrlResolver.extractIds(
            metaId = metaId,
            explicitTmdbId = tmdbId,
            explicitMalId = malId,
            explicitAnilistId = anilistId,
        )
    }
}
