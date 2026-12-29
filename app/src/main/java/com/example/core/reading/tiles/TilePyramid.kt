/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/tiles/tile_pyramid.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.tiles

import androidx.compose.ui.geometry.Rect
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * One square of a page, at one level of detail.
 *
 * [source] is in FULL-image pixels regardless of [sample], so a tile means
 * the same part of the page at every level and can be compared across them.
 */
data class TileSpec(
    /** 1 is full resolution; 2 is half; 4 is a quarter. Always a power of two. */
    val sample: Int,
    val source: Rect,
) {
    override fun toString(): String = "TileSpec(1/$sample, $source)"
}

/**
 * Decides which squares of a page are worth decoding right now. Pure geometry.
 */
class TilePyramid(
    val imageWidth: Int,
    val imageHeight: Int,
    val tileSize: Int = 512,
) {
    init {
        require(imageWidth > 0 && imageHeight > 0 && tileSize > 0) {
            "imageWidth ($imageWidth), imageHeight ($imageHeight), and tileSize ($tileSize) must be > 0"
        }
    }

    /**
     * The coarsest level — the first power of two at which the whole page fits
     * in a single grid tile.
     */
    val maxSample: Int
        get() {
            var sample = 1
            while ((imageWidth.toDouble() / sample) > tileSize ||
                (imageHeight.toDouble() / sample) > tileSize
            ) {
                sample *= 2
            }
            return sample
        }

    /** A clearer full-page preview, capped at 2 MiB and safe texture dimensions. */
    val baseTile: TileSpec
        get() {
            var sample = maxSample
            while (sample > 1) {
                val next = sample / 2
                val width = ceil(imageWidth.toDouble() / next).toInt()
                val height = ceil(imageHeight.toDouble() / next).toInt()
                if (width > tileSize ||
                    height > 4096 ||
                    width * height * 4L > 2L * 1024L * 1024L
                ) {
                    break
                }
                sample = next
            }
            return TileSpec(
                sample = sample,
                source = Rect(0f, 0f, imageWidth.toFloat(), imageHeight.toFloat()),
            )
        }

    /**
     * The level to use when the page is drawn at [scale] of its full width.
     * Rounds toward MORE detail than strictly needed.
     */
    fun sampleFor(scale: Double): Int {
        if (scale <= 0.0) return maxSample
        var sample = 1
        while (sample < maxSample && scale <= 1.0 / (sample * 2)) {
            sample *= 2
        }
        return sample
    }

    /** Every tile at [sample] that overlaps [visible] (full-image pixels). */
    fun tilesFor(visible: Rect, sample: Int): List<TileSpec> {
        if (visible.isEmpty) return emptyList()
        val page = Rect(0f, 0f, imageWidth.toFloat(), imageHeight.toFloat())
        val wanted = visible.intersect(page)
        if (wanted.isEmpty || wanted.width <= 0f || wanted.height <= 0f) {
            return emptyList()
        }

        val span = (tileSize * sample).toDouble()
        val firstCol = floor(wanted.left / span).toInt()
        val lastCol = floor((wanted.right - 0.0001) / span).toInt()
        val firstRow = floor(wanted.top / span).toInt()
        val lastRow = floor((wanted.bottom - 0.0001) / span).toInt()

        val tiles = ArrayList<TileSpec>()
        for (row in firstRow..lastRow) {
            for (col in firstCol..lastCol) {
                val left = (col * span).toFloat()
                val top = (row * span).toFloat()
                val right = min((left + span).toFloat(), imageWidth.toFloat())
                val bottom = min((top + span).toFloat(), imageHeight.toFloat())
                if (right <= left || bottom <= top) continue
                tiles.add(
                    TileSpec(
                        sample = sample,
                        source = Rect(left, top, right, bottom),
                    ),
                )
            }
        }
        return tiles
    }
}
