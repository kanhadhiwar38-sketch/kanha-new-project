/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/adaptive_palette.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

private data class Swatch(
    val color: Color,
    val population: Int,
)

private data class HslTuple(
    val hue: Float,
    val saturation: Float,
    val lightness: Float,
)

private fun argbFromQuantized(quantized: Int): Int {
    val r = ((quantized shr 10) and 31) shl 3
    val g = ((quantized shr 5) and 31) shl 3
    val b = (quantized and 31) shl 3
    return AndroidColor.rgb(r, g, b)
}

private fun toHslTuple(color: Color): HslTuple {
    val argb = color.toArgb()
    val r = ((argb shr 16) and 255) / 255f
    val g = ((argb shr 8) and 255) / 255f
    val b = (argb and 255) / 255f
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val delta = maxC - minC
    val l = (maxC + minC) / 2f
    if (maxC == minC) return HslTuple(0f, 0f, l)
    var h = when (maxC) {
        r -> ((g - b) / delta) % 6f
        g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    val s = delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
    h *= 60f
    if (h < 0f) h += 360f
    return HslTuple(
        hue = h.coerceIn(0f, 360f),
        saturation = s.coerceIn(0f, 1f),
        lightness = l.coerceIn(0f, 1f),
    )
}

private fun allowedColor(color: Color): Boolean {
    val hsl = toHslTuple(color)
    return hsl.lightness > 0.05f &&
        hsl.lightness < 0.95f &&
        !(hsl.hue in 10f..37f && hsl.saturation <= 0.82f)
}

private fun swapChannel(color: Int, dimension: Int): Int = when (dimension) {
    1 -> (((color shr 5) and 31) shl 10) or (((color shr 10) and 31) shl 5) or (color and 31)
    2 -> ((color and 31) shl 10) or (color and (31 shl 5)) or ((color shr 10) and 31)
    else -> color
}

private fun roundEvenMean(sum: Int, count: Int): Int {
    if (count <= 0) return 0
    val value = sum / count
    val twiceRemainder = (sum % count) * 2
    return if (twiceRemainder > count || (twiceRemainder == count && (value and 1) == 1)) {
        value + 1
    } else {
        value
    }
}

private class ColorBox(
    private val histogram: IntArray,
    private val colors: IntArray,
    private val lower: Int,
    private var upper: Int,
) {
    private val minC = IntArray(3)
    private val maxC = IntArray(3)
    var population = 0
        private set

    init {
        fit()
    }

    val canSplit: Boolean
        get() = lower < upper

    val volume: Int
        get() = (maxC[0] - minC[0] + 1) * (maxC[1] - minC[1] + 1) * (maxC[2] - minC[2] + 1)

    private fun fit() {
        minC.fill(31)
        maxC.fill(0)
        population = 0
        for (i in lower..upper) {
            val c = colors[i]
            population += histogram[c]
            for (ch in 0 until 3) {
                val v = (c shr (10 - ch * 5)) and 31
                if (v < minC[ch]) minC[ch] = v
                if (v > maxC[ch]) maxC[ch] = v
            }
        }
    }

    fun split(): ColorBox {
        val r = maxC[0] - minC[0]
        val g = maxC[1] - minC[1]
        val b = maxC[2] - minC[2]
        val dim = when {
            r >= g && r >= b -> 0
            g >= r && g >= b -> 1
            else -> 2
        }
        val len = upper - lower + 1
        val subset = IntArray(len) { idx -> swapChannel(colors[lower + idx], dim) }
        subset.sort()
        for (idx in 0 until len) {
            colors[lower + idx] = swapChannel(subset[idx], dim)
        }
        val midpoint = population / 2
        var count = 0
        var splitIndex = lower
        for (i in lower..upper) {
            count += histogram[colors[i]]
            if (count >= midpoint) {
                splitIndex = if (i < upper) i else upper - 1
                break
            }
        }
        val next = ColorBox(histogram, colors, splitIndex + 1, upper)
        upper = splitIndex
        fit()
        return next
    }

    fun average(): Swatch {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in lower..upper) {
            val c = colors[i]
            val count = histogram[c]
            rSum += count * ((c shr 10) and 31)
            gSum += count * ((c shr 5) and 31)
            bSum += count * (c and 31)
        }
        return Swatch(
            color = Color(
                red = (roundEvenMean(rSum, population) shl 3) / 255f,
                green = (roundEvenMean(gSum, population) shl 3) / 255f,
                blue = (roundEvenMean(bSum, population) shl 3) / 255f,
            ),
            population = population,
        )
    }
}

/**
 * Extracts the most common balanced swatch from a [Bitmap] using median-cut
 * quantization, matching `adaptiveDominantColor` in `adaptive_palette.dart`.
 */
fun adaptiveDominantColorFromBitmap(bitmap: Bitmap): Color? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val histogram = IntArray(1 shl 15)
    for (p in pixels) {
        val a = (p ushr 24) and 0xFF
        if (a < 16) continue
        val r = ((p ushr 16) and 0xFF) shr 3
        val g = ((p ushr 8) and 0xFF) shr 3
        val b = (p and 0xFF) shr 3
        histogram[(r shl 10) or (g shl 5) or b]++
    }
    val valid = ArrayList<Int>()
    for (c in histogram.indices) {
        if (histogram[c] == 0) continue
        val col = Color(argbFromQuantized(c))
        if (allowedColor(col)) {
            valid.add(c)
        } else {
            histogram[c] = 0
        }
    }
    if (valid.isEmpty()) return null
    val swatches = if (valid.size <= 16) {
        valid.map { Swatch(Color(argbFromQuantized(it)), histogram[it]) }
    } else {
        val colorsArr = valid.toIntArray()
        val boxes = ArrayList<ColorBox>(16)
        boxes.add(ColorBox(histogram, colorsArr, 0, colorsArr.lastIndex))
        while (boxes.size < 16) {
            val bestIdx = boxes.indices.filter { boxes[it].canSplit }.maxByOrNull { boxes[it].volume } ?: break
            val best = boxes.removeAt(bestIdx)
            boxes.add(best.split())
            boxes.add(best)
        }
        boxes.map { it.average() }.filter { allowedColor(it.color) }
    }
    return swatches.maxByOrNull { it.population }?.color
}

/** Fallback dominant accent/tint swatch picker biased toward balanced chromatic swatches. */
fun adaptiveVibrantOrDominantFromBitmap(bitmap: Bitmap): Color? {
    val dominant = adaptiveDominantColorFromBitmap(bitmap) ?: return null
    val hsl = toHslTuple(dominant)
    return if (hsl.saturation > 0.1f) {
        dominant
    } else {
        // Sample center-weighted grid to catch chromatic highlights if background is neutral
        val w = bitmap.width
        val h = bitmap.height
        val stepX = max(1, w / 24)
        val stepY = max(1, h / 24)
        var bestColor: Color? = null
        var bestScore = 0.0
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val c = Color(bitmap.getPixel(x, y))
                val ch = toHslTuple(c)
                if (ch.lightness in 0.18f..0.82f && ch.saturation > 0.25f) {
                    val score = ch.saturation.toDouble().pow(1.2)
                    if (score > bestScore) {
                        bestScore = score
                        bestColor = c
                    }
                }
            }
        }
        bestColor ?: dominant
    }
}
