/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/mobile_hero_art.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import kotlin.math.roundToInt

private val tmdbPathRegex = Regex("/t/p/[^/]+/")

const val K_HERO_DECODE_MAX_WIDTH = 2400

/** Portrait TMDB artwork suits a tall phone hero; keep other catalogues' art. */
fun mobileHeroArt(
    cover: String?,
    banner: String?,
    sourceId: String? = null,
): String? {
    if (sourceId == "stremio") {
        if (!banner.isNullOrBlank()) return banner
        return cover?.takeIf { it.isNotBlank() }
    }
    if (cover != null && cover.startsWith("https://image.tmdb.org/t/p/")) {
        return cover.replaceFirst(tmdbPathRegex, "/t/p/original/")
    }
    return banner ?: cover
}

/** Detail backgrounds sample the poster first, falling back to the backdrop. */
fun adaptiveArtUrl(poster: String?, backdrop: String?): String? {
    if (!poster.isNullOrBlank()) return poster
    return backdrop?.takeIf { it.isNotBlank() }
}

fun mobileHeroDecodeWidth(sourceId: String, screenWidth: Int): Int =
    if (sourceId == "stremio" && screenWidth < 1920) 1920 else screenWidth

/**
 * The hero's artwork on Home and in Detail: plain wide backdrop when present,
 * upgraded from TMDB `w780` to `original`, or the poster fallback when absent.
 */
fun homeHeroArt(cover: String?, banner: String?): String? {
    if (banner.isNullOrBlank()) {
        return mobileHeroArt(cover, null)
    }
    return if (banner.startsWith("https://image.tmdb.org/t/p/")) {
        banner.replaceFirst(tmdbPathRegex, "/t/p/original/")
    } else {
        banner
    }
}

fun heroCardDecodeHeight(screenHeightDp: Float, pixelRatio: Float): Int =
    ((screenHeightDp * 0.62f).coerceIn(380f, 560f) * pixelRatio * 1.15f).roundToInt()
