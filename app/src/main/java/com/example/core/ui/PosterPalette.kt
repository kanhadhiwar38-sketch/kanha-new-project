/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/poster_palette.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.core.theme.AppColors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Headers
import java.util.concurrent.ConcurrentHashMap
import android.graphics.Color as AndroidColor

const val ADAPTIVE_COLOUR_BLEND = 0.36f
const val ADAPTIVE_COLOUR_DURATION_MS = 600
const val DETAIL_ADAPTIVE_COLOUR_DURATION_MS = 320
val AdaptiveColourCurve = CubicBezierEasing(0f, 0f, 0.2f, 1f)

private val tmdbSizePattern = Regex("image\\.tmdb\\.org/t/p/[^/]+/")

/**
 * Resize TMDB sample URLs cleanly (`w500` posters / `w1280` backdrops) for
 * consistent palette extraction.
 */
fun adaptiveSampleUrl(url: String, backdrop: Boolean): String {
    val trimmed = url.trim()
    if (!trimmed.contains("image.tmdb.org/t/p/")) return trimmed
    val size = if (backdrop) "w1280" else "w500"
    return trimmed.replaceFirst(tmdbSizePattern, "image.tmdb.org/t/p/$size/")
}

/**
 * Lift dark chromatic tints before blending; neutral colours stay neutral.
 */
fun tintFromDominant(dominant: Color, blend: Float = 0.42f): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(dominant.toArgb(), hsv)
    val lifted = if (hsv[1] == 0f) {
        dominant
    } else {
        val argb = dominant.toArgb()
        val r = ((argb shr 16) and 255) / 255f
        val g = ((argb shr 8) and 255) / 255f
        val b = (argb and 255) / 255f
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val l = (maxC + minC) / 2f
        val targetL = l.coerceIn(0.45f, 0.8f)
        val factor = if (l > 1e-4f) targetL / l else 1f
        Color(
            red = (r * factor).coerceIn(0f, 1f),
            green = (g * factor).coerceIn(0f, 1f),
            blue = (b * factor).coerceIn(0f, 1f),
        )
    }
    return lerp(AppColors.bg, lifted, blend.coerceIn(0f, 1f))
}

internal fun drawableToSampleBitmap(drawable: Drawable, maxDim: Int = 96): Bitmap? {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        val src = drawable.bitmap
        if (src.width <= maxDim && src.height <= maxDim) return src
        val ratio = minOf(maxDim.toFloat() / src.width, maxDim.toFloat() / src.height)
        val tw = (src.width * ratio).toInt().coerceAtLeast(1)
        val th = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, tw, th, true)
    }
    val w = drawable.intrinsicWidth.coerceAtLeast(1).coerceAtMost(maxDim)
    val h = drawable.intrinsicHeight.coerceAtLeast(1).coerceAtMost(maxDim)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, w, h)
    drawable.draw(canvas)
    return bmp
}

object PosterPaletteCache {
    private const val MAX_ENTRIES = 200
    private val cache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?): Boolean =
            size > MAX_ENTRIES
    }
    private val dominantMem = ConcurrentHashMap<Pair<String, Boolean>, Color>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Color?>>()

    @Synchronized
    fun lookup(url: String): Color? = cache[url]

    @Synchronized
    fun put(url: String, color: Color) {
        cache[url] = color
    }

    fun clear() {
        synchronized(this) { cache.clear() }
        dominantMem.clear()
    }

    suspend fun load(
        context: Context,
        url: String,
        headers: Map<String, String>? = null,
    ): Color? {
        lookup(url)?.let { return it }
        val existing = pending[url]
        if (existing != null) return existing.await()
        val deferred = CompletableDeferred<Color?>()
        val race = pending.putIfAbsent(url, deferred)
        if (race != null) return race.await()
        try {
            val extracted = extractAdaptiveColor(context, url, headers)
            if (extracted != null) {
                put(url, extracted)
            }
            deferred.complete(extracted)
            return extracted
        } finally {
            pending.remove(url)
        }
    }

    suspend fun extractAdaptiveColor(
        context: Context,
        url: String,
        headers: Map<String, String>? = null,
    ): Color? = extractDominantColor(context, url, headers, adaptive = true, sampleDim = 96)

    suspend fun extractDominantColor(
        context: Context,
        url: String,
        headers: Map<String, String>? = null,
        adaptive: Boolean = false,
        sampleDim: Int = 180,
    ): Color? {
        val key = url to adaptive
        dominantMem[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val model = nativeCoverModel(url, headers)
                val req = ImageRequest.Builder(context)
                    .data(model)
                    .size(sampleDim)
                    .allowHardware(false)
                    .apply {
                        if (model is String && !headers.isNullOrEmpty()) {
                            val hb = Headers.Builder()
                            headers.forEach { (k, v) ->
                                if (k != "x-ani-src" && k != "x-mihon-src") hb.add(k, v)
                            }
                            headers(hb.build())
                        }
                    }
                    .build()
                val res = withTimeoutOrNull(15_000L) { context.imageLoader.execute(req) }
                val drawable = (res as? SuccessResult)?.drawable ?: return@withContext null
                val bmp = drawableToSampleBitmap(drawable, maxDim = sampleDim)
                    ?: return@withContext null
                val color = if (adaptive) {
                    adaptiveDominantColorFromBitmap(bmp)
                } else {
                    adaptiveVibrantOrDominantFromBitmap(bmp)
                }
                if (color != null) {
                    dominantMem[key] = color
                }
                color
            }.getOrNull()
        }
    }
}

@Composable
fun PosterTintLayer(
    tintState: StateFlow<Color?>,
    modifier: Modifier = Modifier,
    durationMs: Int = ADAPTIVE_COLOUR_DURATION_MS,
) {
    val tint by tintState.collectAsState()
    val animated by animateColorAsState(
        targetValue = tint ?: AppColors.bg,
        animationSpec = tween(durationMillis = durationMs, easing = AdaptiveColourCurve),
        label = "poster_tint_layer",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(animated),
    )
}
