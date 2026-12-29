/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_settings.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import com.example.core.theme.AppColors
import kotlin.math.roundToInt

/**
 * Pixel width to decode a manga page at: display width times [zoomHeadroom],
 * clamped between [deviceWidthPx] and 4096 (GPU texture ceiling).
 */
fun readerDecodeWidth(deviceWidthPx: Int, zoomHeadroom: Double = 2.0): Int {
    val scaled = (deviceWidthPx * zoomHeadroom).roundToInt()
    return scaled.coerceIn(deviceWidthPx, 4096)
}

/**
 * Webtoon strip decode headroom: 1x until zoomed past 1.05x, clamped to 3x.
 */
fun webtoonZoomHeadroom(scale: Double): Double =
    if (scale <= 1.05) 1.0 else scale.coerceIn(1.0, 3.0)

/** How a manga page scales inside its viewport. Mirrors `ReaderPrefs.fitMode`. */
enum class FitMode(val wireName: String) {
    CONTAIN("contain"),
    WIDTH("width"),
    HEIGHT("height"),
    ORIGINAL("original"),
    SMART("smart"),
    ;

    companion object {
        fun fromWire(value: String?): FitMode =
            entries.firstOrNull { it.wireName == value } ?: CONTAIN
    }
}

/**
 * Maps [FitMode] to Compose [ContentScale]. `SMART` chooses [ContentScale.FillWidth]
 * when the page is narrower/taller than the viewport aspect ratio, else
 * [ContentScale.FillHeight].
 */
fun fitToContentScale(
    mode: FitMode,
    pageAspect: Double,
    screenAspect: Double,
): ContentScale = when (mode) {
    FitMode.CONTAIN -> ContentScale.Fit
    FitMode.WIDTH -> ContentScale.FillWidth
    FitMode.HEIGHT -> ContentScale.FillHeight
    FitMode.ORIGINAL -> ContentScale.None
    FitMode.SMART ->
        if (pageAspect < screenAspect) ContentScale.FillWidth else ContentScale.FillHeight
}

/** Reader background colour for `ReaderPrefs.mangaBackground` keys. */
fun readerBgColor(key: String): Color = when (key) {
    "black" -> Color(0xFF000000)
    "white" -> Color(0xFFFFFFFF)
    "gray" -> Color(0xFF121212)
    else -> AppColors.bg
}

/**
 * Reading colour filter for `ReaderPrefs.colorFilter` keys: `'grayscale'`,
 * `'invert'`, `'sepia'`. `'none'` (or unrecognized) returns `null` so the
 * caller skips wrapping the image entirely.
 */
fun readerColorFilter(key: String): ColorFilter? = when (key) {
    "grayscale" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.2126f, 0.7152f, 0.0722f, 0f, 0f,
                0.2126f, 0.7152f, 0.0722f, 0f, 0f,
                0.2126f, 0.7152f, 0.0722f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )

    "invert" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )

    "sepia" -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )

    else -> null
}

/** Blend mode for the custom colour filter. */
fun readerCustomBlendMode(key: String): BlendMode = when (key) {
    "multiply" -> BlendMode.Multiply
    "screen" -> BlendMode.Screen
    "overlay" -> BlendMode.Overlay
    "dodge" -> BlendMode.ColorDodge
    "lighten" -> BlendMode.Lighten
    else -> BlendMode.SrcOver
}

/**
 * Groups page indices into double-page landscape spreads. Wide pages stand alone,
 * and [rtl] reverses the two indices within a pair.
 */
fun pairPages(
    count: Int,
    rtl: Boolean,
    wide: Set<Int> = emptySet(),
): List<List<Int>> {
    val spreads = ArrayList<List<Int>>()
    var i = 0
    while (i < count) {
        if (i in wide || i + 1 >= count || (i + 1) in wide) {
            spreads.add(listOf(i))
            i += 1
        } else {
            spreads.add(if (rtl) listOf(i + 1, i) else listOf(i, i + 1))
            i += 2
        }
    }
    return spreads
}
