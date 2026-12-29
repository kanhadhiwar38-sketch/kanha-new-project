/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/source_icon_tile.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.graphics.Bitmap
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.SubcomposeAsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val measuredLogoZooms = mutableStateMapOf<String, Float>()

/**
 * Computes how much to enlarge a logo so its empty transparent border falls
 * outside a round tile. Returns a zoom multiplier in `[1.0f, 1.6f]`.
 */
@VisibleForTesting
fun logoZoom(bitmap: Bitmap): Float {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return 1f
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    var left = w
    var top = h
    var right = -1
    var bottom = -1
    for (y in 0 until h) {
        val rowOffset = y * w
        for (x in 0 until w) {
            val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
            if (alpha <= 128) continue
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
    }
    if (right < 0) return 1f
    val side = max(w, h).toFloat()
    val margin = min(
        min(left, w - 1 - right) + (side - w) / 2f,
        min(top, h - 1 - bottom) + (side - h) / 2f,
    )
    val denom = side - 2f * margin
    if (denom <= 0f) return 1f
    return min(side / denom, 1.6f)
}

/**
 * Square (or circular) logo identifying a source in a list, falling back to
 * the source's first letter on a plate when [icon] is missing, loading, or errors.
 */
@Composable
fun SourceIconTile(
    name: String,
    icon: String? = null,
    size: Dp = 30.dp,
    round: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val hasIcon = !icon.isNullOrEmpty()
    val radius = if (round) size / 2f else size * 0.3f
    val shape = RoundedCornerShape(radius)
    val initial = remember(name) {
        val n = name.trim()
        if (n.isEmpty()) "?" else n.substring(0, 1).uppercase(Locale.ROOT)
    }

    val letterTile: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(AppColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial,
                style = AppText.headline.copy(
                    color = AppColors.textSecondary,
                    fontSize = (size.value * 0.47f).sp,
                ),
            )
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (hasIcon && !round) Color.Transparent else AppColors.surface2),
        contentAlignment = Alignment.Center,
    ) {
        if (!hasIcon) {
            letterTile()
        } else {
            val iconUrl = icon!!
            val context = LocalContext.current
            val decodePx = with(LocalDensity.current) { (size * 3).toPx().roundToInt().coerceAtLeast(32) }
            val imageLoader = remember(context) { context.imageLoader }
            val request = remember(iconUrl, decodePx) {
                ImageRequest.Builder(context)
                    .data(iconUrl)
                    .size(decodePx)
                    .precision(Precision.INEXACT)
                    .crossfade(false)
                    .build()
            }

            if (!round) {
                SubcomposeAsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = "$name icon",
                    contentScale = ContentScale.Fit,
                    loading = { letterTile() },
                    error = { letterTile() },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                var zoom by remember(iconUrl) {
                    mutableFloatStateOf(measuredLogoZooms[iconUrl] ?: -1f)
                }
                var loadedBitmap by remember(iconUrl) {
                    androidx.compose.runtime.mutableStateOf<Bitmap?>(null)
                }

                LaunchedEffect(iconUrl, decodePx) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { imageLoader.execute(request) }.getOrNull()
                    }
                    val bmp = (result as? SuccessResult)?.drawable?.toBitmap()
                    if (bmp != null) {
                        val computed = measuredLogoZooms[iconUrl]
                            ?: withContext(Dispatchers.Default) { logoZoom(bmp) }.also {
                                measuredLogoZooms[iconUrl] = it
                            }
                        loadedBitmap = bmp
                        zoom = computed
                    } else {
                        zoom = 1f
                    }
                }

                val bmp = loadedBitmap
                if (bmp == null || zoom < 0f) {
                    letterTile()
                } else {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "$name icon",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                            },
                    )
                }
            }
        }
    }
}
