/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/image_fade.dart & lib/core/ui/steady_gif.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Smoothly fades decoded network images in (250ms easeOut) while rendering
 * already-cached images immediately. Coil's `crossfade(250)` handles this
 * natively; this modifier helper supports custom painters/async states.
 */
@Composable
fun Modifier.imageFadeIn(loaded: Boolean, wasSynchronouslyLoaded: Boolean = false): Modifier {
    if (wasSynchronouslyLoaded) return this
    val alpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "image_fade_in",
    )
    return graphicsLayer { this.alpha = alpha }
}
