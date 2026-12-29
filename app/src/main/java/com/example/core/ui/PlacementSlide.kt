/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/placement_slide.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer

const val K_SLIDE_DURATION_MS = 300

/** Visibility rule for optimistically-removed library keys. */
fun libraryKeyVisible(
    commitInFlight: Boolean,
    presentInStore: Boolean,
): Boolean = presentInStore && !commitInFlight

/** A travel ticket for one moved card: glide from [from] to its real spot. */
data class SlideSpec(
    val from: Offset,
    val unplace: () -> Unit,
    val durationMs: Int = K_SLIDE_DURATION_MS,
)

/**
 * One-shot glide from [from] to the card's real spot with no opacity change.
 */
@Composable
fun PlacementSlide(
    from: Offset,
    durationMs: Int = K_SLIDE_DURATION_MS,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val offset = remember { Animatable(from, Offset.VectorConverter) }

    LaunchedEffect(from) {
        if (from != Offset.Zero) {
            offset.snapTo(from)
            offset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
            )
            onDone()
        } else {
            offset.snapTo(Offset.Zero)
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            translationX = offset.value.x
            translationY = offset.value.y
        },
    ) {
        content()
    }
}
