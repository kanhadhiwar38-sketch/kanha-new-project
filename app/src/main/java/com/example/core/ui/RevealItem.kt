/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/reveal_item.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import kotlinx.coroutines.delay

/**
 * Entrance animation for a list/grid item: a fade with a slide-up / scale
 * staggered by [index] when [AnimationPrefs.listAnimations] is enabled on
 * non-TV devices.
 */
@Composable
fun RevealItem(
    index: Int,
    modifier: Modifier = Modifier,
    shouldReveal: (() -> Boolean)? = null,
    startShown: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    if (startShown || isTv || !AnimationPrefs.listAnimations || (shouldReveal != null && !shouldReveal())) {
        Box(modifier = modifier) { content() }
        return
    }

    val style = remember { AnimationPrefs.style }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val delayMs = 45L * (index % 8)
        if (delayMs > 0L) delay(delayMs)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            val t = progress.value
            val fade = (t * 1.4f).coerceIn(0f, 1f)
            alpha = fade
            when (style) {
                ListAnimStyle.FADE -> Unit
                ListAnimStyle.ZOOM -> {
                    val s = 0.85f + 0.15f * t
                    scaleX = s
                    scaleY = s
                }
                ListAnimStyle.RISE -> {
                    translationY = (1f - t) * 18f * density
                    val s = 0.94f + 0.06f * t
                    scaleX = s
                    scaleY = s
                }
            }
        },
    ) {
        content()
    }
}
