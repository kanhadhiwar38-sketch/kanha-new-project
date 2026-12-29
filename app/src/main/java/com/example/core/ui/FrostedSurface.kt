/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/frosted_surface.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors

/**
 * Translucent / frosted surface container matching `FrostedSurface` in
 * `lib/core/ui/frosted_surface.dart`.
 */
@Composable
fun FrostedSurface(
    modifier: Modifier = Modifier,
    blur: Boolean = true,
    opacity: Float = 0.6f,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val effectiveAlpha = if (blur && !PerformancePrefs.enabled) {
        opacity.coerceIn(0f, 1f)
    } else {
        (opacity + 0.16f).coerceIn(0f, 0.96f)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(AppColors.surface.copy(alpha = effectiveAlpha)),
        content = content,
    )
}

/**
 * Frosted-glass look from a static top-to-bottom highlight sheen and subtle
 * hairline border matching `FakeFrost` in `lib/core/ui/frosted_surface.dart`.
 */
@Composable
fun FakeFrost(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    opacity: Float = 0.85f,
    padding: PaddingValues = PaddingValues(0.dp),
    shadowElevation: Dp = 6.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val base = AppColors.surface.copy(alpha = opacity.coerceIn(0f, 1f))
    val top = Color.White.copy(alpha = 0.07f).compositeOver(base)
    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.35f),
                spotColor = Color.Black.copy(alpha = 0.35f),
            )
            .clip(shape)
            .background(Brush.verticalGradient(colors = listOf(top, base)))
            .border(width = 0.5.dp, color = Color.White.copy(alpha = 0.14f), shape = shape)
            .padding(padding),
        content = content,
    )
}
