/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/video_catalogue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem

/**
 * Contract for movie/TV metadata catalogues (TMDB / Simkl).
 */
interface VideoCatalogue {
    suspend fun home(): List<HomeSection>

    suspend fun browseRow(rowId: String, page: Int): List<MediaItem>

    suspend fun search(q: String): List<MediaItem>

    suspend fun searchFiltered(
        q: String,
        filters: MetaFilters? = null,
        page: Int = 1,
    ): List<MediaItem>

    val supportsFilters: Boolean

    suspend fun detail(c: ZCanonical): MediaDetail
}
