/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/app_colors.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Exact Kotlin port of `lib/core/theme/app_colors.dart`.
 *
 * Preserves runtime mutability of [bg], [surface], [surface2], and [accent]
 * so `ThemeController` can apply AMOLED, Material You, custom background, and
 * per-profile accent overrides at startup and runtime.
 */
object AppColors {
    /** The default near-black background. */
    val defaultBg: Color = Color(0xFF0B0B0F)
    val defaultSurface: Color = Color(0xFF16161C)
    val defaultSurface2: Color = Color(0xFF20212A)

    /**
     * Background + card surfaces. Runtime-mutable for the AMOLED (pure-black)
     * toggle: set by `ThemeController` at startup. Default to the original
     * values, so an untouched install looks exactly as before. AMOLED darkens
     * all three so the whole app reads near-black on OLED.
     */
    var bg: Color = defaultBg
    var surface: Color = defaultSurface
    var surface2: Color = defaultSurface2

    /**
     * Settings card fill — a dark step just above [bg] (darker than [surface]),
     * so the card reads as a subtle dark container. Tune the fraction toward 0
     * for even darker (closer to the background) or toward 1 for lighter.
     */
    val settingsCard: Color
        get() = lerp(bg, surface, 0.5f)

    val textPrimary: Color = Color(0xFFFFFFFF)
    val textSecondary: Color = Color(0xFFA7A7B2)
    val textTertiary: Color = Color(0xFF6E6E78)
    val hairline: Color = Color(0x14FFFFFF)

    /** The original coral-red signature — the default accent. */
    val defaultAccent: Color = Color(0xFFFF4D57)

    /**
     * The app-wide accent. Runtime-mutable so it can be themed: set once at
     * startup by `ThemeController` and updated when the user picks a new colour.
     * Defaults to [defaultAccent], so an untouched install looks exactly as before.
     */
    var accent: Color = defaultAccent

    /**
     * A ~15% tint of [accent] for chips/highlights. Derived so it always tracks
     * the chosen accent (was the const `0x26FF4D57`).
     */
    val accentSoft: Color
        get() = accent.copy(alpha = 0.15f)

    /** Bottom-up scrim start color (`0xF20B0B0F`). */
    val scrimStart: Color = Color(0xF20B0B0F)

    /** Bottom-up scrim end color (`0x000B0B0F`). */
    val scrimEnd: Color = Color(0x000B0B0F)

    /**
     * Bottom-up scrim for art overlays (near-black -> transparent).
     * Mirrors Flutter's `LinearGradient(begin: bottomCenter, end: topCenter,
     * colors: [0xF20B0B0F, 0x000B0B0F], stops: [0.0, 0.65])`.
     */
    val scrim: Brush = Brush.verticalGradient(
        0.0f to scrimEnd,
        0.35f to scrimEnd,
        1.0f to scrimStart,
    )

    /** Explicit bottom-to-top scrim stops matching Dart's `[0.0, 0.65]`. */
    const val SCRIM_START_STOP: Float = 0.0f
    const val SCRIM_END_STOP: Float = 0.65f
}
