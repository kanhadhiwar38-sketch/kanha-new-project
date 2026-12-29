/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/sized_cached_image.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import okhttp3.Headers
import kotlin.math.ceil
import kotlin.math.max

/**
 * Coil-backed cached network image that decodes at the size it is drawn
 * (bounded to [MAX_DECODE_WIDTH]) and automatically routes Aniyomi/Mihon
 * `x-ani-src` / `x-mihon-src` headers through their native CF image bridge.
 *
 * Gapless, like Dart's `CachedNetworkImage(gaplessPlayback: true)` inside
 * an `AnimatedSwitcher`: when [imageUrl] changes, the picture already on
 * screen stays painted underneath until the new one has loaded, then the
 * new one crossfades in over it. There is never a blank/placeholder frame
 * between two artworks — the old behaviour (one Coil request swapped in
 * place, placeholder-less loading state) flashed the page background for
 * the whole load + 500ms crossfade whenever the hero art upgraded from
 * the tapped item's banner to the detail/TMDB backdrop.
 *
 * The placeholder and error slots keep their old meaning for the FIRST
 * load (nothing shown yet); once a picture is up, a failed replacement
 * simply leaves the old picture in place.
 */
object SizedCachedImageSizing {
    const val MAX_DECODE_WIDTH = 1280

    fun decodeWidthFor(maxWidthDp: Float, maxHeightDp: Float, density: Float): Int? {
        val w = if (maxWidthDp.isFinite()) maxWidthDp else 0f
        val h = if (maxHeightDp.isFinite()) maxHeightDp * 16f / 9f else 0f
        val logical = max(w, h)
        if (logical <= 0f) return null
        val px = ceil(logical * density).toInt()
        return px.coerceAtMost(MAX_DECODE_WIDTH)
    }
}

/** One artwork identity: the URL plus the headers issued for it. */
private data class ArtKey(
    val url: String,
    val headers: Map<String, String>?,
)

private fun artRequest(
    context: Context,
    art: ArtKey,
    decodePx: Int?,
): ImageRequest {
    val model = nativeCoverModel(art.url, art.headers)
    return ImageRequest.Builder(context)
        .data(model)
        // The crossfade is ours (layered, gapless); Coil's own would fade
        // the incoming layer in from transparent over nothing.
        .crossfade(false)
        .apply {
            if (decodePx != null) {
                size(decodePx)
            }
            if (model is String && !art.headers.isNullOrEmpty()) {
                val hb = Headers.Builder()
                art.headers.forEach { (k, v) ->
                    if (k != "x-ani-src" && k != "x-mihon-src") {
                        hb.add(k, v)
                    }
                }
                headers(hb.build())
            }
        }
        .build()
}

@Composable
fun SizedCachedImage(
    imageUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    headers: Map<String, String>? = null,
    width: Dp? = null,
    height: Dp? = null,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    fadeInDurationMs: Int = 500,
    placeholder: (@Composable () -> Unit)? = null,
    error: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val sizedModifier = when {
        width != null && height != null -> modifier.size(width, height)
        else -> modifier
    }

    BoxWithConstraints(modifier = sizedModifier) {
        val targetW = width?.value ?: if (maxWidth != Dp.Infinity) maxWidth.value else Float.POSITIVE_INFINITY
        val targetH = height?.value ?: if (maxHeight != Dp.Infinity) maxHeight.value else Float.POSITIVE_INFINITY
        val decodePx = SizedCachedImageSizing.decodeWidthFor(targetW, targetH, density)

        val target = ArtKey(imageUrl, headers)
        // The artwork currently painted underneath (last one that loaded).
        var shown by remember { mutableStateOf<ArtKey?>(null) }
        // The artwork whose load failed while it was the target; not
        // retried until the target moves away and back.
        var failed by remember { mutableStateOf<ArtKey?>(null) }
        LaunchedEffect(target) {
            if (failed != null && failed != target) failed = null
        }

        Box(Modifier.fillMaxSize()) {
            val base = shown
            if (base == null && placeholder != null && target != failed) {
                Box(modifier = Modifier.fillMaxSize()) { placeholder() }
            }
            if (base != null) {
                key(base) {
                    ArtLayer(
                        context = context,
                        art = base,
                        decodePx = decodePx,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        alignment = alignment,
                        fadeInDurationMs = 0,
                        onLoaded = {},
                        onFailed = {},
                    )
                }
            }
            if (target != base && target != failed) {
                key(target) {
                    ArtLayer(
                        context = context,
                        art = target,
                        decodePx = decodePx,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        alignment = alignment,
                        fadeInDurationMs = fadeInDurationMs,
                        onLoaded = { shown = target },
                        onFailed = { failed = target },
                    )
                }
            }
            if (base == null && target == failed && error != null) {
                Box(modifier = Modifier.fillMaxSize()) { error() }
            }
        }
    }
}

/**
 * One artwork layer. Starts transparent, fades to opaque once Coil reports
 * success, and only then tells the parent to promote it to the base layer
 * (so the layer underneath is never removed before this one is visible).
 */
@Composable
private fun ArtLayer(
    context: Context,
    art: ArtKey,
    decodePx: Int?,
    contentDescription: String?,
    contentScale: ContentScale,
    alignment: Alignment,
    fadeInDurationMs: Int,
    onLoaded: () -> Unit,
    onFailed: () -> Unit,
) {
    // The request is keyed by artwork alone: a decode-size change mid-life
    // (rotation, resize) must not restart the load and blank the layer.
    val request = remember(art) { artRequest(context, art, decodePx) }
    val alpha = remember(art) { Animatable(if (fadeInDurationMs > 0) 0f else 1f) }
    val scope = rememberCoroutineScope()
    var settled by remember(art) { mutableStateOf(false) }

    SubcomposeAsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        alignment = alignment,
        onSuccess = {
            if (!settled) {
                settled = true
                if (fadeInDurationMs > 0) {
                    scope.launch {
                        alpha.animateTo(1f, tween(durationMillis = fadeInDurationMs))
                        onLoaded()
                    }
                } else {
                    onLoaded()
                }
            }
        },
        onError = {
            if (!settled) {
                settled = true
                onFailed()
            }
        },
        loading = {},
        error = {},
        modifier = Modifier.fillMaxSize().alpha(alpha.value),
    )
}
