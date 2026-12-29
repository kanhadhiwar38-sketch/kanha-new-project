/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/backdrop_focus.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Horizontal framing profile for wide hero backdrops inside tall portrait cards,
 * using seam-salience column analysis to center on the subject instead of edge crops.
 */
class BackdropFocus(
    val columns: DoubleArray,
    val imageAspect: Double,
) {
    fun biasFor(boxAspect: Double): Float {
        if (columns.isEmpty() || imageAspect <= boxAspect * 1.05 || boxAspect <= 0.0) {
            return 0f
        }
        val windowFrac = (boxAspect / imageAspect).coerceIn(0.05, 1.0)
        val n = columns.size
        val winCols = max(1, (n * windowFrac).toInt().coerceAtMost(n))
        if (winCols >= n) return 0f

        var curSum = 0.0
        for (i in 0 until winCols) curSum += columns[i]
        var bestSum = curSum
        var bestStart = 0
        for (start in 1..(n - winCols)) {
            curSum += columns[start + winCols - 1] - columns[start - 1]
            if (curSum > bestSum) {
                bestSum = curSum
                bestStart = start
            }
        }
        val centerIdx = bestStart + winCols / 2.0
        val centerNorm = centerIdx / n
        // Map normalized center [0..1] to Alignment horizontal bias [-1..1], weighted
        // inside the slack range so crop edges never run past bounds.
        return ((centerNorm * 2.0) - 1.0).toFloat().coerceIn(-1f, 1f)
    }
}

object BackdropFocusAnalyzer {
    private const val SAMPLE_WIDTH = 96
    private const val RETRY_AFTER_MS = 120_000L
    private const val MAX_CACHE = 256

    private val srgbToLinear = DoubleArray(256) { v ->
        val c = v / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun labF(t: Double): Double =
        if (t > 0.008856) t.pow(1.0 / 3.0) else 7.787 * t + 16.0 / 116.0

    private fun rgbToLab(argb: Int): Triple<Double, Double, Double> {
        val r = srgbToLinear[(argb shr 16) and 0xFF]
        val g = srgbToLinear[(argb shr 8) and 0xFF]
        val b = srgbToLinear[argb and 0xFF]
        val x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047
        val y = r * 0.2126 + g * 0.7152 + b * 0.0722
        val z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883
        val fx = labF(x)
        val fy = labF(y)
        val fz = labF(z)
        return Triple(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
    }

    private fun rowWeight(yNorm: Double): Double =
        0.4 + 0.6 * (1.0 - abs(yNorm - 0.45) * 1.4).coerceIn(0.0, 1.0)

    fun analyzeBitmap(bitmap: Bitmap): DoubleArray {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return DoubleArray(0)
        val gw = max(2, w / 2)
        val gh = max(2, h / 2)
        val cells = gw * gh
        val labL = DoubleArray(cells)
        val labA = DoubleArray(cells)
        val labB = DoubleArray(cells)

        for (gy in 0 until gh) {
            val py = min(h - 1, gy * 2)
            for (gx in 0 until gw) {
                val px = min(w - 1, gx * 2)
                val (l, a, b) = rgbToLab(bitmap.getPixel(px, py))
                val idx = gy * gw + gx
                labL[idx] = l
                labA[idx] = a
                labB[idx] = b
            }
        }

        val dist = DoubleArray(cells) { Double.MAX_VALUE }
        val pq = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
        for (i in 0 until cells) {
            val gx = i % gw
            val gy = i / gw
            if (gy == 0 || gx == 0 || gx == gw - 1) {
                dist[i] = 0.0
                pq.add(i to 0.0)
            }
        }

        val done = BooleanArray(cells)
        val dx = intArrayOf(-1, 1, 0, 0)
        val dy = intArrayOf(0, 0, -1, 1)
        while (pq.isNotEmpty()) {
            val (cur, curDist) = pq.poll() ?: break
            if (done[cur] || curDist > dist[cur]) continue
            done[cur] = true
            val cx = cur % gw
            val cy = cur / gw
            for (k in 0 until 4) {
                val nx = cx + dx[k]
                val ny = cy + dy[k]
                if (nx !in 0 until gw || ny !in 0 until gh) continue
                val nb = ny * gw + nx
                if (done[nb]) continue
                val dl = labL[cur] - labL[nb]
                val da = labA[cur] - labA[nb]
                val db = labB[cur] - labB[nb]
                val cost = sqrt(dl * dl + da * da + db * db)
                val cand = curDist + cost
                if (cand < dist[nb]) {
                    dist[nb] = cand
                    pq.add(nb to cand)
                }
            }
        }

        val out = DoubleArray(w)
        for (gy in 0 until gh) {
            val weight = rowWeight((gy + 0.5) / gh)
            for (gx in 0 until gw) {
                val v = dist[gy * gw + gx] * weight
                val x0 = gx * 2
                if (x0 < w) out[x0] += v
                if (x0 + 1 < w) out[x0 + 1] += v
            }
        }
        val total = out.sum()
        if (total > 1e-9) {
            for (i in out.indices) out[i] /= total
        }
        return out
    }

    private val cache = object : LinkedHashMap<String, BackdropFocus>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BackdropFocus>?): Boolean =
            size > MAX_CACHE
    }
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<BackdropFocus?>>()

    @Synchronized
    fun cached(key: String): BackdropFocus? = cache[key]

    suspend fun focusFor(
        context: Context,
        url: String,
        headers: Map<String, String>? = null,
        key: String = url,
    ): BackdropFocus? {
        cached(key)?.let { return it }
        val failMs = failedAt[key]
        if (failMs != null && System.currentTimeMillis() - failMs < RETRY_AFTER_MS) {
            return null
        }
        val deferred = CompletableDeferred<BackdropFocus?>()
        val existing = inflight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()

        return try {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val model = nativeCoverModel(url, headers)
                    val req = ImageRequest.Builder(context)
                        .data(model)
                        .size(SAMPLE_WIDTH)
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
                    val result = context.imageLoader.execute(req) as? SuccessResult ?: return@runCatching null
                    val bmp = drawableToSampleBitmap(result.drawable, maxDim = SAMPLE_WIDTH)
                        ?: return@runCatching null
                    val cols = analyzeBitmap(bmp)
                    if (cols.isEmpty()) null else BackdropFocus(cols, bmp.width.toDouble() / bmp.height.toDouble())
                }.getOrNull()
            }
            if (res != null) {
                synchronized(this) { cache[key] = res }
                failedAt.remove(key)
            } else {
                failedAt[key] = System.currentTimeMillis()
            }
            deferred.complete(res)
            res
        } finally {
            inflight.remove(key)
        }
    }
}

@Composable
fun FocusedHeroImage(
    url: String,
    focusKey: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    headers: Map<String, String>? = null,
    decodeWidthPx: Int = K_HERO_DECODE_MAX_WIDTH,
) {
    val context = LocalContext.current
    var focus by remember(focusKey) { mutableStateOf(BackdropFocusAnalyzer.cached(focusKey)) }

    LaunchedEffect(focusKey, url) {
        if (focus == null) {
            focus = BackdropFocusAnalyzer.focusFor(context, url, headers, key = focusKey)
        }
    }

    val request = remember(url, headers, decodeWidthPx) {
        val model = nativeCoverModel(url, headers)
        ImageRequest.Builder(context)
            .data(model)
            .size(decodeWidthPx)
            .crossfade(250)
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
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val boxAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 0f
        val bias = focus?.biasFor(boxAspect.toDouble()) ?: 0f
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(horizontalBias = bias, verticalBias = -1f),
            modifier = Modifier.fillMaxSize(),
        )
    }
}
