/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/crop_borders.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** Pixel bounds of the non-margin artwork inside a decoded page. */
data class ContentRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

private inline fun Byte.u8(): Int = toInt() and 0xFF

/**
 * The rectangle of a page that actually has artwork in it.
 *
 * Manga and manhwa pages routinely arrive with flat margins — a white band
 * down a scan's edge, a black strip where a webtoon slicer padded a slice to
 * a uniform height. On a continuous strip every page's padding stacks with
 * the next one's, filling the reader with bands that are not part of the art.
 *
 * [rgba] is row-major RGBA, [tolerance] how far a pixel may stray from the
 * edge's own colour and still count as flat, and [maxFraction] the most of
 * any side that may be taken — a page that is genuinely a black panel must
 * not be cropped down to nothing.
 *
 * Returns `left`, `top`, `right`, `bottom` in pixels: the content box.
 */
fun findContentRect(
    rgba: ByteArray,
    width: Int,
    height: Int,
    tolerance: Int = 12,
    maxFraction: Double = 0.4,
): ContentRect {
    if (width <= 0 || height <= 0 || rgba.size < width * height * 4) {
        return ContentRect(left = 0, top = 0, right = width, bottom = height)
    }

    fun at(x: Int, y: Int): Int = (y * width + x) * 4

    fun near(i: Int, r: Int, g: Int, b: Int): Boolean =
        abs(rgba[i].u8() - r) <= tolerance &&
            abs(rgba[i + 1].u8() - g) <= tolerance &&
            abs(rgba[i + 2].u8() - b) <= tolerance

    // Sample across a row/column rather than testing every pixel: a margin is
    // flat everywhere, so a stride is enough and keeps this cheap on tall pages.
    val xStep = max(1, width / 64)
    val yStep = max(1, height / 64)

    // Each edge is judged against the colour of THAT edge, not against each
    // row's own first pixel — otherwise a row of flat artwork counts as margin
    // and the trim eats into the page.
    fun rowIs(y: Int, r: Int, g: Int, b: Int): Boolean {
        var x = 0
        while (x < width) {
            if (!near(at(x, y), r, g, b)) return false
            x += xStep
        }
        return near(at(width - 1, y), r, g, b)
    }

    fun colIs(x: Int, r: Int, g: Int, b: Int): Boolean {
        var y = 0
        while (y < height) {
            if (!near(at(x, y), r, g, b)) return false
            y += yStep
        }
        return near(at(x, height - 1), r, g, b)
    }

    val maxY = floor(height * maxFraction).toInt()
    val maxX = floor(width * maxFraction).toInt()

    val topRef = at(0, 0)
    val tr = rgba[topRef].u8()
    val tg = rgba[topRef + 1].u8()
    val tb = rgba[topRef + 2].u8()
    var top = 0
    while (top < maxY && rowIs(top, tr, tg, tb)) {
        top++
    }

    val botRef = at(0, height - 1)
    val br = rgba[botRef].u8()
    val bg2 = rgba[botRef + 1].u8()
    val bb = rgba[botRef + 2].u8()
    var bottom = height
    while (bottom > height - maxY && bottom > top + 1 && rowIs(bottom - 1, br, bg2, bb)) {
        bottom--
    }

    val leftRef = at(0, 0)
    val lr = rgba[leftRef].u8()
    val lg = rgba[leftRef + 1].u8()
    val lb = rgba[leftRef + 2].u8()
    var left = 0
    while (left < maxX && colIs(left, lr, lg, lb)) {
        left++
    }

    val rightRef = at(width - 1, 0)
    val rr = rgba[rightRef].u8()
    val rg = rgba[rightRef + 1].u8()
    val rb = rgba[rightRef + 2].u8()
    var right = width
    while (right > width - maxX && right > left + 1 && colIs(right - 1, rr, rg, rb)) {
        right--
    }

    // A page with nothing to trim must come back untouched, not off by a pixel.
    return ContentRect(left = left, top = top, right = right, bottom = bottom)
}
