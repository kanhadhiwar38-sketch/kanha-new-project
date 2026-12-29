/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/liquid_nav_glass.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Glass styling parameters for the mobile floating navigation capsule and
 * mode pill, matching `liquidNavGlassSettings` in `liquid_nav_glass.dart`.
 */
data class LiquidNavGlassSettings(
    val glassColor: Color,
    val blurRadiusDp: Float,
    val thicknessDp: Float = 26f,
    val lightIntensity: Float = 0.16f,
    val saturation: Float = 1.15f,
    val ambientStrength: Float = 0.06f,
    val fresnelStrength: Float = 0.55f,
    val glowIntensity: Float = 0.12f,
    val rimShade: Float = 0.45f,
    val rimShadeEnds: Float = 0.1f,
    val rimLight: Float = 0.12f,
    val bodyShade: Float = 0.12f,
)

fun liquidNavGlassSettings(
    tint: Float,
    extraBlur: Boolean = true,
    glassVisibility: Float = 0f,
): LiquidNavGlassSettings {
    val t = tint.coerceIn(0f, 1f)
    val shade = if (glassVisibility.isFinite()) glassVisibility.coerceIn(0f, 1f) else 0f
    val base = lerp(Color.White, Color.Black, t).copy(alpha = 0.12f)
    val tinted = lerp(base, Color.Black.copy(alpha = 0.72f), shade)
    return LiquidNavGlassSettings(
        glassColor = tinted,
        blurRadiusDp = if (extraBlur) 18f else 4f,
    )
}
