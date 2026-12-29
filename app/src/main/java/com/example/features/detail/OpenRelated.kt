/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/open_related.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.bestTitleMatch
import com.example.core.repository.CatalogueRepository
import com.example.core.zmode.ZCanonical
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds

/**
 * Open a title that a metadata API pointed at — a relation, a recommendation,
 * or one of a person's works. Dart pushed a new DetailScreen route; here the
 * resolved [MediaItem] is handed to [onOpenDetail], which the host wires to
 * its navigation. Returns an error message key ("couldnt_open" /
 * "not_on_source") for the caller to toast, or null on success.
 *
 * Two ways in, and the kind decides which:
 *  * Same kind as the page you came from — search THAT source, open match.
 *  * Different kind — skip the source, open the metadata page by id.
 */
suspend fun openRelatedTitle(
    title: String,
    romaji: String? = null,
    cover: String? = null,
    isReading: Boolean,
    malId: Int? = null,
    anilistId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    sourceId: String?,
    fromReadingPage: Boolean,
    onOpenDetail: (MediaItem) -> Unit,
): String? {
    val canonical = canonicalForRelated(
        isReading = isReading,
        malId = malId,
        anilistId = anilistId,
        tmdbId = tmdbId,
        tmdbIsTv = tmdbIsTv,
    )
    if (canonical != null && isReading != fromReadingPage) {
        onOpenDetail(metaItem(canonical, title, cover, malId, anilistId, tmdbId, tmdbIsTv))
        return null
    }
    // No source behind the page: the metadata page is the only answer.
    if (sourceId.isNullOrEmpty()) {
        if (canonical == null) return "couldnt_open"
        onOpenDetail(metaItem(canonical, title, cover, malId, anilistId, tmdbId, tmdbIsTv))
        return null
    }
    val repo = sl.getOrNull<CatalogueRepository>() ?: return "couldnt_open"
    return try {
        val results = repo.search(title, sourceId = sourceId)
        val match = bestTitleMatch(
            results = results,
            wanted = title,
            altTitle = romaji,
            wantedMalId = if (isReading) null else malId,
        )
        if (match != null) {
            onOpenDetail(match)
            null
        } else if (canonical != null) {
            // Nothing on this source: open the metadata page rather than
            // refusing — the toast survives only for id-less relations.
            onOpenDetail(metaItem(canonical, title, cover, malId, anilistId, tmdbId, tmdbIsTv))
            null
        } else {
            "not_on_source"
        }
    } catch (_: Exception) {
        "couldnt_open"
    }
}

/** Which catalogue entry a relation points at (pure; Dart `canonicalForRelated`). */
fun canonicalForRelated(
    isReading: Boolean,
    malId: Int? = null,
    anilistId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
): ZCanonical? {
    if (malId != null) {
        // MAL's manga and anime ids are separate sequences; novels live
        // under manga on AniList and open as manga.
        return ZCanonical(if (isReading) ZKind.MANGA else ZKind.ANIME, "mal:$malId")
    }
    if (tmdbId != null) {
        return ZCanonical(if (tmdbIsTv) ZKind.TV else ZKind.MOVIE, "tmdb:$tmdbId")
    }
    if (anilistId != null) {
        return ZCanonical(if (isReading) ZKind.MANGA else ZKind.ANIME, "al:$anilistId")
    }
    return null
}

/** The `zm://` stand-in for a title we only know from a metadata API. */
private fun metaItem(
    c: ZCanonical,
    title: String,
    cover: String?,
    malId: Int?,
    anilistId: Int?,
    tmdbId: Int?,
    tmdbIsTv: Boolean,
): MediaItem = MediaItem(
    id = c.id,
    title = title,
    cover = cover,
    url = ZmodeIds.showUrl(c),
    type = when (c.kind) {
        ZKind.MANGA -> ProviderType.MANGA
        ZKind.NOVEL -> ProviderType.NOVEL
        // ProviderType has no `tv`: series and films are both MOVIE there,
        // and tmdbIsTv carries the distinction.
        ZKind.MOVIE, ZKind.TV -> ProviderType.MOVIE
        ZKind.ANIME -> ProviderType.ANIME
    },
    sourceId = ZmodeIds.SOURCE_ID,
    malId = malId,
    anilistId = anilistId,
    tmdbId = tmdbId,
    tmdbIsTv = tmdbIsTv,
)
