/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_poster_shape.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.models.MediaItem
import java.util.Locale

/** Only Stremio catalogue cards opt into addon-defined artwork geometry. */
fun stremioPosterAspect(
    item: MediaItem,
    landscape: Boolean = false,
): Float? {
    if (item.sourceId != "stremio") return null
    if (landscape) return 16f / 9f
    return when (item.posterShape?.trim()?.lowercase(Locale.ROOT)) {
        "landscape" -> 16f / 9f
        "square" -> 1f
        "poster" -> 2f / 3f
        else -> null
    }
}

/** Use artwork already supplied by the addon; no metadata lookup is needed. */
fun stremioPosterImage(
    item: MediaItem,
    landscape: Boolean,
    failedUrls: Set<String> = emptySet(),
): String? {
    val candidates = if (landscape) {
        listOf(item.landscapePoster, item.banner, item.cover)
    } else {
        listOf(item.cover)
    }
    for (url in candidates) {
        if (!url.isNullOrBlank() && url !in failedUrls) {
            return url
        }
    }
    return null
}
