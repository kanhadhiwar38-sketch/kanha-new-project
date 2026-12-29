/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/streaming_logo_tint.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.core.ui.drawableToSampleBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * The background colour read off a streaming logo's edges, paired with a mark
 * content-scale factor so every platform mark occupies a balanced card share.
 */
data class StreamingTint(
    val start: Color,
    val end: Color,
    val vertical: Boolean,
    val contentScale: Float = 1.0f,
) {
    val isFlat: Boolean get() = start == end
}

/**
 * Session cache of [StreamingTint] per logo URL.
 */
object StreamingLogoTint {
    private const val TARGET_FILL = 0.80f
    private const val MAX_SCALE = 1.35f

    private val cache = ConcurrentHashMap<String, StreamingTint>()
    private val knownNulls = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<StreamingTint?>>()

    fun cached(url: String): StreamingTint? = cache[url]

    fun isKnown(url: String): Boolean = cache.containsKey(url) || knownNulls.contains(url)

    suspend fun of(context: Context, url: String): StreamingTint? {
        cache[url]?.let { return it }
        if (knownNulls.contains(url)) return null
        inFlight[url]?.let { return it.await() }

        val deferred = CompletableDeferred<StreamingTint?>()
        val existing = inFlight.putIfAbsent(url, deferred)
        if (existing != null) return existing.await()

        return try {
            val result = read(context, url)
            if (result != null) {
                cache[url] = result
            } else {
                knownNulls.add(url)
            }
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            knownNulls.add(url)
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(url)
        }
    }

    fun clearCacheForTest() {
        cache.clear()
        knownNulls.clear()
        inFlight.clear()
    }

    /** Samples edge pixels from RGBA byte buffer (useful for unit tests & direct decoding). */
    fun sampleRgba(
        rgba: ByteArray,
        width: Int,
        height: Int,
        inset: Int = 6,
    ): StreamingTint? {
        if (width <= inset * 2 || height <= inset * 2) return null
        fun at(x: Int, y: Int): Color? {
            val o = (y * width + x) * 4
            if (o < 0 || o + 3 >= rgba.size) return null
            val a = rgba[o + 3].toInt() and 0xFF
            if (a < 250) return null
            return Color(
                red = rgba[o].toInt() and 0xFF,
                green = rgba[o + 1].toInt() and 0xFF,
                blue = rgba[o + 2].toInt() and 0xFF,
                alpha = a,
            )
        }

        val left = at(inset, height / 2) ?: return null
        val right = at(width - 1 - inset, height / 2) ?: return null
        val top = at(width / 2, inset) ?: return null
        val bottom = at(width / 2, height - 1 - inset) ?: return null
        val vertical = delta(top, bottom) > delta(left, right)
        val scale = contentScaleFromRgba(rgba, width, height, left)
        return if (vertical) {
            StreamingTint(top, bottom, vertical = true, contentScale = scale)
        } else {
            StreamingTint(left, right, vertical = false, contentScale = scale)
        }
    }

    fun sampleBitmap(bitmap: Bitmap, inset: Int = 6): StreamingTint? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= inset * 2 || h <= inset * 2) return null
        fun at(x: Int, y: Int): Color? {
            val px = bitmap.getPixel(x, y)
            val a = AndroidColor.alpha(px)
            if (a < 250) return null
            return Color(
                red = AndroidColor.red(px),
                green = AndroidColor.green(px),
                blue = AndroidColor.blue(px),
                alpha = a,
            )
        }

        val left = at(inset, h / 2) ?: return null
        val right = at(w - 1 - inset, h / 2) ?: return null
        val top = at(w / 2, inset) ?: return null
        val bottom = at(w / 2, h - 1 - inset) ?: return null
        val vertical = delta(top, bottom) > delta(left, right)
        val scale = contentScaleFromBitmap(bitmap, w, h, left)
        return if (vertical) {
            StreamingTint(top, bottom, vertical = true, contentScale = scale)
        } else {
            StreamingTint(left, right, vertical = false, contentScale = scale)
        }
    }

    private fun contentScaleFromBitmap(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        background: Color,
    ): Float {
        val br = (background.red * 255f).roundToIntClamped()
        val bg = (background.green * 255f).roundToIntClamped()
        val bb = (background.blue * 255f).roundToIntClamped()
        var x0 = width
        var y0 = height
        var x1 = 0
        var y1 = 0
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                val px = bitmap.getPixel(x, y)
                if (AndroidColor.alpha(px) < 250) continue
                val d = abs(AndroidColor.red(px) - br) +
                    abs(AndroidColor.green(px) - bg) +
                    abs(AndroidColor.blue(px) - bb)
                if (d <= 60) continue
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
        return finishScale(width, height, x0, y0, x1, y1)
    }

    private fun contentScaleFromRgba(
        rgba: ByteArray,
        width: Int,
        height: Int,
        background: Color,
    ): Float {
        val br = (background.red * 255f).roundToIntClamped()
        val bg = (background.green * 255f).roundToIntClamped()
        val bb = (background.blue * 255f).roundToIntClamped()
        var x0 = width
        var y0 = height
        var x1 = 0
        var y1 = 0
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                val o = (y * width + x) * 4
                if (o + 3 >= rgba.size) continue
                if ((rgba[o + 3].toInt() and 0xFF) < 250) continue
                val d = abs((rgba[o].toInt() and 0xFF) - br) +
                    abs((rgba[o + 1].toInt() and 0xFF) - bg) +
                    abs((rgba[o + 2].toInt() and 0xFF) - bb)
                if (d <= 60) continue
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
        return finishScale(width, height, x0, y0, x1, y1)
    }

    private fun finishScale(width: Int, height: Int, x0: Int, y0: Int, x1: Int, y1: Int): Float {
        if (x1 <= x0 || y1 <= y0) return 1.0f
        val side = maxOf(width, height)
        val mark = maxOf(x1 - x0, y1 - y0)
        val fill = mark.toFloat() / side.toFloat()
        if (fill <= 0f) return 1.0f
        return (TARGET_FILL / fill).coerceIn(1.0f, MAX_SCALE)
    }

    private fun delta(a: Color, b: Color): Int =
        abs((a.red * 255f).roundToIntClamped() - (b.red * 255f).roundToIntClamped()) +
            abs((a.green * 255f).roundToIntClamped() - (b.green * 255f).roundToIntClamped()) +
            abs((a.blue * 255f).roundToIntClamped() - (b.blue * 255f).roundToIntClamped())

    private fun Float.roundToIntClamped(): Int = (this + 0.5f).toInt().coerceIn(0, 255)

    private suspend fun read(context: Context, url: String): StreamingTint? =
        withContext(Dispatchers.IO) {
            val req = ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false)
                .build()
            val res = context.imageLoader.execute(req) as? SuccessResult ?: return@withContext null
            val bmp = drawableToSampleBitmap(res.drawable, maxDim = 256) ?: return@withContext null
            sampleBitmap(bmp)
        }
}
