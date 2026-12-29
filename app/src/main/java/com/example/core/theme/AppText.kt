/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/app_text.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Exact Kotlin port of `lib/core/theme/app_text.dart`.
 *
 * Apple-like type scale, with platform CJK fallback metadata so
 * Japanese/Chinese copy isn't tofu when the UI language isn't Latin.
 *
 * Styles are GETTERS, not constants: [fontFamily] is chosen by the user
 * (Settings -> Interface -> Appearance -> Font) and changes while the app runs.
 */
object AppText {
    /** The family every style below is drawn in. Set from [AppFontPrefs]. */
    var fontFamily: String = DEFAULT_FONT_FAMILY

    /** What a fresh install uses. */
    const val DEFAULT_FONT_FAMILY: String = "System"

    /**
     * Platform CJK fonts retained from upstream for reference and subtitle
     * fallback chains. Android resolves missing CJK glyphs via system fallback
     * (Noto Sans CJK) automatically.
     */
    val fontFamilyFallback: List<String> = listOf(
        "Hiragino Sans",
        "Hiragino Kaku Gothic ProN",
        "PingFang SC",
        "PingFang TC",
        "Noto Sans CJK JP",
        "Noto Sans CJK SC",
        "Noto Sans CJK TC",
        "sans-serif",
    )

    /** Bundled font families declared in upstream `pubspec.yaml`. */
    val InterFontFamily: FontFamily = FontFamily(
        Font(R.font.inter, FontWeight.Normal),
        Font(R.font.inter, FontWeight.Medium),
        Font(R.font.inter, FontWeight.SemiBold),
        Font(R.font.inter, FontWeight.Bold),
    )

    val NunitoFontFamily: FontFamily = FontFamily(
        Font(R.font.nunito_regular, FontWeight.Normal),
        Font(R.font.nunito_regular, FontWeight.Medium),
        Font(R.font.nunito_regular, FontWeight.SemiBold),
        Font(R.font.nunito_regular, FontWeight.Bold),
    )

    val NotoSansFontFamily: FontFamily = FontFamily(
        Font(R.font.noto_sans_regular, FontWeight.Normal),
        Font(R.font.noto_sans_regular, FontWeight.Medium),
        Font(R.font.noto_sans_regular, FontWeight.SemiBold),
        Font(R.font.noto_sans_regular, FontWeight.Bold),
    )

    /** Episode card number/name family (`Rubik-SemiBold.ttf`, weight 600). */
    val EpisodeCardFontFamily: FontFamily = FontFamily(
        Font(R.font.rubik_semibold, FontWeight.SemiBold),
    )

    /**
     * Optional resolver for on-demand downloaded families loaded by
     * `SubtitleFontService` (migrated later in `lib/features/player/`).
     */
    var dynamicFontResolver: ((String) -> FontFamily?)? = null

    /**
     * Resolves the current string [fontFamily] name to a Compose [FontFamily].
     * Returns `null` when `"System"` is selected (matching Dart's `String? _f`).
     */
    val resolvedFontFamily: FontFamily?
        get() = resolveFontFamily(fontFamily)

    fun resolveFontFamily(family: String): FontFamily? = when (family) {
        "System" -> null
        "Inter" -> InterFontFamily
        "Nunito" -> NunitoFontFamily
        "Noto Sans" -> NotoSansFontFamily
        "EpisodeCard" -> EpisodeCardFontFamily
        else -> dynamicFontResolver?.invoke(family)
    }

    private val activeFamily: FontFamily
        get() = resolvedFontFamily ?: FontFamily.Default

    val largeTitle: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 32.sp,
            lineHeight = (32f * 1.1f).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            color = AppColors.textPrimary,
        )

    val title: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 22.sp,
            lineHeight = (22f * 1.15f).sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            color = AppColors.textPrimary,
        )

    val headline: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 17.sp,
            lineHeight = (17f * 1.2f).sp,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.textPrimary,
        )

    val homeShelfTitle: TextStyle
        get() = headline.copy(
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            lineHeight = (18f * 1.15f).sp,
        )

    /**
     * Compact app-bar title for settings-family screens — matches the settings
     * section header so drilling deeper keeps one header size.
     */
    val barTitle: TextStyle
        get() = headline.copy(
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )

    val body: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 15.sp,
            lineHeight = (15f * 1.35f).sp,
            fontWeight = FontWeight.Normal,
            color = AppColors.textSecondary,
        )

    val caption: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 13.sp,
            lineHeight = (13f * 1.3f).sp,
            fontWeight = FontWeight.Medium,
            color = AppColors.textTertiary,
        )

    val button: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
        )

    val overline: TextStyle
        get() = TextStyle(
            fontFamily = activeFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = AppColors.textSecondary,
        )
}
