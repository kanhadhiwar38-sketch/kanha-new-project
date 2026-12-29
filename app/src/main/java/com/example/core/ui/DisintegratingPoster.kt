/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/disintegrating_poster.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import kotlin.random.Random

private data class AshGrain(
    val nx: Float,
    val ny: Float,
    val threshold: Float,
    val driftX: Float,
    val driftY: Float,
    val radius: Float,
    val shade: Float,
)

/**
 * Thanos-style delete: crumbles/dissolves the poster into rising ash grains
 * (or cleanly fades when [fade] is true) before committing removal in
 * [onDisintegrated]. Guarantees [onDisintegrated] fires on completion or
 * dispose if disintegration started.
 */
@Composable
fun DisintegratingPoster(
    disintegrating: Boolean,
    onDisintegrated: () -> Unit,
    modifier: Modifier = Modifier,
    fade: Boolean = false,
    durationMs: Int = 1500,
    borderRadius: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    val latestOnDone by rememberUpdatedState(onDisintegrated)
    var fired by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    val grains = remember {
        val r = Random(31)
        List(160) {
            val nx = r.nextFloat()
            val ny = r.nextFloat()
            AshGrain(
                nx = nx,
                ny = ny,
                threshold = (nx * 0.65f + r.nextFloat() * 0.35f).coerceIn(0f, 0.85f),
                driftX = (r.nextFloat() - 0.15f) * 34f,
                driftY = -(18f + r.nextFloat() * 44f),
                radius = 1.4f + r.nextFloat() * 2.4f,
                shade = 0.55f + r.nextFloat() * 0.45f,
            )
        }
    }

    fun fireOnce() {
        if (fired) return
        fired = true
        latestOnDone()
    }

    DisposableEffect(disintegrating) {
        onDispose {
            if (disintegrating) fireOnce()
        }
    }

    LaunchedEffect(disintegrating, fade, durationMs) {
        if (!disintegrating) {
            fired = false
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        if (PerformancePrefs.enabled) {
            fireOnce()
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = if (fade) 220 else durationMs,
                easing = LinearEasing,
            ),
        )
        fireOnce()
    }

    val p = progress.value
    Box(
        modifier = modifier.clip(RoundedCornerShape(borderRadius)),
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                alpha = if (!disintegrating) 1f else (1f - p * 1.15f).coerceIn(0f, 1f)
            },
        ) {
            content()
        }
        if (disintegrating && !fade && p > 0f && p < 1f) {
            val baseColor = AppColors.textSecondary
            Canvas(modifier = Modifier.fillMaxSize()) {
                for (g in grains) {
                    val local = ((p - g.threshold) / (1f - g.threshold).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
                    if (local <= 0f || local >= 1f) continue
                    val x = g.nx * size.width + g.driftX * local
                    val y = g.ny * size.height + g.driftY * local
                    drawCircle(
                        color = Color(
                            red = baseColor.red * g.shade,
                            green = baseColor.green * g.shade,
                            blue = baseColor.blue * g.shade,
                            alpha = (1f - local) * 0.85f,
                        ),
                        radius = g.radius * (1f - local * 0.4f),
                        center = Offset(x, y),
                    )
                }
            }
        }
    }
}
