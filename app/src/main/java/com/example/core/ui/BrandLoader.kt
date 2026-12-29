/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/brand_loader.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

@Composable
fun BrandLoader(
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val transition = rememberInfiniteTransition(label = "brand_loader")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "brand_loader_sweep",
    )

    Column(
        modifier = modifier.testTag("brand_loader"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val accent = AppColors.accent
        val trackColor = AppColors.surface2
        Canvas(
            modifier = Modifier
                .width(120.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp)),
        ) {
            drawRect(color = trackColor)
            val barWidth = size.width * 0.4f
            val x = -barWidth + (size.width + barWidth) * progress
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0x00FF4D57),
                        accent,
                        Color(0x00FF4D57),
                    ),
                    startX = x,
                    endX = x + barWidth,
                ),
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
            )
        }
        if (label != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = label, style = AppText.body)
        }
    }
}
