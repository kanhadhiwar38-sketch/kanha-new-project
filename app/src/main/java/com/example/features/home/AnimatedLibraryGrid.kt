/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/animated_library_grid.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.ui.K_SLIDE_DURATION_MS
import com.example.core.ui.SlideSpec

/**
 * A grid whose membership changes glide instead of blinking, powered by
 * Compose's keyed `animateItem` placement animation.
 */
@Composable
fun <T> AnimatedLibraryGrid(
    items: List<T>,
    columns: Int,
    keyOf: (T) -> String,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalSpacing: Dp = 12.dp,
    verticalSpacing: Dp = 14.dp,
    slideDurationMs: Int = K_SLIDE_DURATION_MS,
    itemBuilder: @Composable (index: Int, item: T, slide: SlideSpec) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceAtLeast(1)),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
    ) {
        itemsIndexed(
            items = items,
            key = { _, item -> "cell:${keyOf(item)}" },
        ) { index, item ->
            val slide = SlideSpec(
                from = Offset.Zero,
                unplace = {},
                durationMs = slideDurationMs,
            )
            Box(
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = null,
                    placementSpec = tween(
                        durationMillis = slideDurationMs,
                        easing = FastOutSlowInEasing,
                    ),
                ),
            ) {
                itemBuilder(index, item, slide)
            }
        }
    }
}

/**
 * Where a card now sitting in [slot] travelled from: its old slot along the
 * row-major path.
 */
fun placementFrom(
    slot: Int,
    cellW: Float,
    cellH: Float,
    cross: Float,
    main: Float,
    columns: Int,
): Offset {
    fun at(s: Int): Offset = Offset(
        x = (s % columns) * (cellW + cross),
        y = (s / columns) * (cellH + main),
    )
    return at(slot + 1) - at(slot)
}

internal fun Offset.toIntOffset(): IntOffset = IntOffset(x.toInt(), y.toInt())
