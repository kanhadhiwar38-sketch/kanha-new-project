/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_art.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

private val tmdbSizeRegex = Regex("""image\.tmdb\.org/t/p/[^/]+/""")

/**
 * Returns [url] requested from TMDB at the smallest size that still covers
 * [pixelWidth] screen pixels. Low-end TVs never go past `w1280`.
 * Art from anywhere else is returned unchanged.
 */
fun tvArtUrl(url: String, pixelWidth: Double): String {
    if (!url.contains("image.tmdb.org/t/p/")) return url
    val size = when {
        pixelWidth <= 300.0 -> "w300"
        pixelWidth <= 780.0 -> "w780"
        pixelWidth <= 1280.0 || LowEndDevice.isLowEnd -> "w1280"
        else -> "original"
    }
    return url.replaceFirst(tmdbSizeRegex, "image.tmdb.org/t/p/$size/")
}

fun tvArtUrl(url: String, pixelWidth: Float): String = tvArtUrl(url, pixelWidth.toDouble())
