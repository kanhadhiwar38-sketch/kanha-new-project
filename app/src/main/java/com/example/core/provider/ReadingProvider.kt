/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/reading_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import com.example.core.models.ChapterText
import com.example.core.models.PageImage

/**
 * Reading counterpart of [BaseProvider]'s video leaf. A source that serves
 * manga or novels implements this alongside [BaseProvider] to supply
 * [PageImage]s / [ChapterText] for a chapter URL.
 */
interface ReadingProvider {
    /** Manga leaf: ordered page images for a chapter. */
    suspend fun getPages(chapterUrl: String): List<PageImage>

    /** Novel leaf: a chapter's text/HTML. */
    suspend fun getText(chapterUrl: String): ChapterText
}
