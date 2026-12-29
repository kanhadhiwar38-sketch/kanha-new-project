/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_viewport.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Gives every TV surface the same screen-relative coordinate system.
 *
 * Android TV devices commonly expose a 960x540 logical surface; keeping a
 * 540dp design height and scaling density uniformly prevents oversized/undersized
 * TV cards across 720p/1080p/4K display configurations.
 */
object TvViewportDefaults {
    const val DESIGN_HEIGHT_DP: Float = 540f
}

@Composable
fun TvViewport(
    modifier: Modifier = Modifier,
    designHeightDp: Float = TvViewportDefaults.DESIGN_HEIGHT_DP,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val currentDensity = LocalDensity.current
        val heightDp = maxHeight.value
        val scale = if (heightDp > 0f && heightDp.isFinite()) {
            heightDp / designHeightDp
        } else {
            1f
        }
        val normalizedDensity = Density(
            density = currentDensity.density * scale,
            fontScale = currentDensity.fontScale,
        )
        CompositionLocalProvider(LocalDensity provides normalizedDensity) {
            Box(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}
