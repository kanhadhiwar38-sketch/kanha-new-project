/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/app_theme.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Theme geometry and app-bar / sheet defaults mirroring
 * `buildAppTheme()` in `lib/core/theme/app_theme.dart`.
 */
object AppThemeDefaults {
    val appBarBackground: Color = Color.Transparent
    val appBarElevation: Dp = 0.dp
    const val APP_BAR_CENTER_TITLE: Boolean = false

    val bottomSheetBackground: Color = Color.Transparent
    val bottomSheetTopRadius: Dp = 20.dp
    val bottomSheetShape = RoundedCornerShape(
        topStart = bottomSheetTopRadius,
        topEnd = bottomSheetTopRadius,
    )

    val dividerColor: Color = AppColors.hairline
    val dividerThickness: Dp = 0.5.dp
    val dividerSpace: Dp = 0.5.dp
}

/**
 * Performance-mode transition helper mirroring Flutter's `_InstantTransitions`
 * (`PageTransitionsBuilder` returning `child` unchanged when enabled).
 */
object AppThemeTransitions {
    /**
     * Hook wired to `PerformancePrefs.enabled` when `lib/core/ui/` is migrated.
     */
    var performanceModeProvider: () -> Boolean = { false }

    val useInstantTransitions: Boolean
        get() = performanceModeProvider()

    val enter: EnterTransition
        get() = EnterTransition.None

    val exit: ExitTransition
        get() = ExitTransition.None
}

/** No-op indication mirroring Flutter's `NoSplash.splashFactory`. */
private object NoSplashIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }

    override fun hashCode(): Int = -1
    override fun equals(other: Any?): Boolean = other === this
}

/**
 * Builds the Material 3 dark [ColorScheme] matching upstream `buildAppTheme()`.
 */
fun buildZangetsuColorScheme(): ColorScheme = darkColorScheme(
    surface = AppColors.bg,
    background = AppColors.bg,
    surfaceVariant = AppColors.surface,
    surfaceContainer = AppColors.surface,
    surfaceContainerHigh = AppColors.surface2,
    primary = AppColors.textPrimary, // white primary actions
    secondary = AppColors.accent,
    onPrimary = Color.Black,
    onSecondary = Color.White,
    onBackground = AppColors.textPrimary,
    onSurface = AppColors.textPrimary,
    onSurfaceVariant = AppColors.textSecondary,
    outlineVariant = AppColors.hairline,
)

/**
 * Builds the Material 3 [Typography] from live [AppText] getters so user font
 * changes take effect immediately on recomposition.
 */
fun buildZangetsuTypography(): Typography = Typography(
    displaySmall = AppText.largeTitle,
    headlineMedium = AppText.title,
    titleLarge = AppText.barTitle,
    titleMedium = AppText.headline,
    titleSmall = AppText.homeShelfTitle,
    bodyLarge = AppText.body,
    bodyMedium = AppText.body,
    bodySmall = AppText.caption,
    labelLarge = AppText.button,
    labelMedium = AppText.caption,
    labelSmall = AppText.overline,
)

/**
 * Material 3 shapes matching upstream `bottomSheetTheme` rounded top corners (20dp).
 */
val ZangetsuShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = AppThemeDefaults.bottomSheetShape,
)

/**
 * Exact Compose equivalent of Flutter's `buildAppTheme()`.
 */
@Composable
fun ZangetsuTheme(
    performanceMode: Boolean = AppThemeTransitions.useInstantTransitions,
    content: @Composable () -> Unit,
) {
    val colorScheme = buildZangetsuColorScheme()
    val typography = buildZangetsuTypography()

    val themedContent: @Composable () -> Unit = {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = ZangetsuShapes,
            content = content,
        )
    }

    if (performanceMode) {
        CompositionLocalProvider(LocalIndication provides NoSplashIndication) {
            themedContent()
        }
    } else {
        themedContent()
    }
}
