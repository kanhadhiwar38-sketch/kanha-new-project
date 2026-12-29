/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/anime_catalogue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem

/**
 * Contract for anime/manga/novel metadata catalogues (AniList / MyAnimeList).
 */
interface AnimeCatalogue {
    suspend fun home(kind: ZKind): List<HomeSection>

    suspend fun browseRow(kind: ZKind, rowId: String, page: Int): List<MediaItem>

    suspend fun search(q: String, kind: ZKind): List<MediaItem>

    suspend fun searchFiltered(
        q: String,
        kind: ZKind,
        filters: MetaFilters? = null,
        page: Int = 1,
    ): List<MediaItem>

    val supportsFilters: Boolean

    suspend fun detail(c: ZCanonical): MediaDetail

    suspend fun episodes(c: ZCanonical): List<Episode>
}
