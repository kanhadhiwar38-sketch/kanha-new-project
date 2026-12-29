/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/tiles/tiled_page_image.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.tiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Draws a manga/webtoon page from subsampled tiles: a coarse base layer with
 * sharper viewport-only tiles drawn over it, evicting off-screen tiles.
 *
 * When tiling is unavailable or base decoding fails, [fallbackContent] renders
 * instead so the reader never shows a partial page.
 */
@Composable
fun TiledPageImage(
    path: String,
    imageWidth: Int,
    imageHeight: Int,
    decoder: TileSource,
    modifier: Modifier = Modifier,
    colorFilter: ColorFilter? = null,
    scrollTick: Any? = null,
    fallbackContent: @Composable () -> Unit,
) {
    val pyramid = remember(path, imageWidth, imageHeight) {
        TilePyramid(imageWidth = imageWidth, imageHeight = imageHeight)
    }
    val tiles = remember(path) { mutableStateMapOf<TileSpec, TileImage>() }
    var failed by remember(path) { mutableStateOf(!decoder.available) }
    var baseLoaded by remember(path) { mutableStateOf(false) }
    var coords by remember(path) { mutableStateOf<LayoutCoordinates?>(null) }
    var paintVersion by remember(path) { mutableIntStateOf(0) }
    val rootView = LocalView.current
    val scope = rememberCoroutineScope()

    DisposableEffect(path, decoder) {
        onDispose {
            tiles.values.forEach { it.dispose() }
            tiles.clear()
            decoder.release(path)
        }
    }

    LaunchedEffect(path, decoder) {
        if (!decoder.available) {
            failed = true
            return@LaunchedEffect
        }
        val base = decoder.decode(path, pyramid.baseTile)
        if (base == null) {
            failed = true
            return@LaunchedEffect
        }
        tiles[base.spec] = base
        baseLoaded = true
        paintVersion++
    }

    fun computeBand(c: LayoutCoordinates, viewportMargin: Float): Rect? {
        if (!c.isAttached || c.size.width <= 0 || c.size.height <= 0) return null
        val viewportH = rootView.height.toFloat().takeIf { it > 0f } ?: return null
        val bounds = c.boundsInWindow()
        val pxPerImagePx = c.size.height.toFloat() / imageHeight.toFloat()
        if (pxPerImagePx <= 0f) return null

        val topImagePx = (-bounds.top) / pxPerImagePx
        val visibleImageH = viewportH / pxPerImagePx
        val bandTop = topImagePx - visibleImageH * viewportMargin
        val bandBottom = bandTop + visibleImageH * (1f + 2f * viewportMargin)

        val clampedLeft = 0f
        val clampedTop = max(0f, bandTop)
        val clampedRight = imageWidth.toFloat()
        val clampedBottom = min(imageHeight.toFloat(), bandBottom)
        if (clampedRight <= clampedLeft || clampedBottom <= clampedTop) return null
        return Rect(clampedLeft, clampedTop, clampedRight, clampedBottom)
    }

    LaunchedEffect(path, baseLoaded, coords, scrollTick) {
        if (failed || !baseLoaded) return@LaunchedEffect
        val c = coords ?: return@LaunchedEffect
        delay(40L)

        val visible = computeBand(c, 0f) ?: return@LaunchedEffect
        val band = computeBand(c, 0.75f) ?: return@LaunchedEffect
        val retained = computeBand(c, 1.25f) ?: band
        if (c.size.width <= 0) return@LaunchedEffect

        val scale = c.size.width.toDouble() / imageWidth.toDouble()
        val sample = pyramid.sampleFor(scale)

        val wanted = LinkedHashSet<TileSpec>().apply {
            addAll(pyramid.tilesFor(visible, sample))
            addAll(pyramid.tilesFor(band, sample))
        }

        val baseSpec = pyramid.baseTile
        val stale = tiles.keys.filter { spec ->
            spec != baseSpec && (spec.sample != sample || !spec.source.overlaps(retained))
        }
        if (stale.isNotEmpty()) {
            for (spec in stale) {
                tiles.remove(spec)?.dispose()
            }
            paintVersion++
        }

        for (spec in wanted) {
            if (spec in tiles) continue
            val tile = decoder.decode(path, spec) ?: continue
            if (spec in tiles) {
                tile.dispose()
                continue
            }
            tiles[spec] = tile
            paintVersion++
        }
    }

    if (failed) {
        fallbackContent()
        return
    }

    // Touch paintVersion so Canvas redraws deterministically when tiles swap.
    @Suppress("UNUSED_VARIABLE")
    val version = paintVersion
    val aspect = imageWidth.toFloat() / imageHeight.toFloat()

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .onGloballyPositioned { coords = it },
    ) {
        val snapshot = tiles.values.sortedByDescending { it.spec.sample }
        if (snapshot.isEmpty()) return@Canvas
        val scaleX = size.width / imageWidth.toFloat()
        val scaleY = size.height / imageHeight.toFloat()
        for (tile in snapshot) {
            val left = (tile.spec.source.left * scaleX).roundToInt()
            val top = (tile.spec.source.top * scaleY).roundToInt()
            val right = (tile.spec.source.right * scaleX).roundToInt()
            val bottom = (tile.spec.source.bottom * scaleY).roundToInt()
            val dstW = (right - left).coerceAtLeast(1)
            val dstH = (bottom - top).coerceAtLeast(1)
            drawImage(
                image = tile.image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(tile.image.width, tile.image.height),
                dstOffset = IntOffset(left, top),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.Low,
                colorFilter = colorFilter,
            )
        }
    }
}
