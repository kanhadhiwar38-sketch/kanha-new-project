/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/home_banner_header.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.ui.BannerStyle
import com.example.core.ui.LocalHeroPullDp
import com.example.core.ui.heroHeightFor
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Keeps the selected header layout while banner artwork is still loading.
 */
@Composable
fun HomeBannerHeader(
    bannerStyle: StateFlow<String>,
    hasHero: Boolean,
    bannerBuilder: @Composable (bannerId: String) -> Unit,
    headerBuilder: @Composable (edgeBanner: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    pullDp: Float = 0f,
) {
    val bannerId by bannerStyle.collectAsState()
    CompositionLocalProvider(LocalHeroPullDp provides pullDp) {
        val edgeBanner = bannerId == BannerStyle.EDGE_ID
        if (!hasHero && !loading) {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .background(AppColors.bg)
                    .testTag("home_banner_header_plain"),
            ) {
                headerBuilder(edgeBanner)
            }
        } else {
            val height = heroHeightFor()
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height((height.value - 10f).coerceAtLeast(0f).dp)
                    .clipToBounds()
                    .testTag("home_banner_header"),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height),
                ) {
                    if (hasHero) {
                        bannerBuilder(bannerId)
                    } else {
                        HeroSkeleton(modifier = Modifier.fillMaxSize())
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(),
                    ) {
                        headerBuilder(edgeBanner)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "hero_skeleton")
    val anim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "hero_skeleton_sweep",
    )
    val base = AppColors.surface
    val highlight = AppColors.surface2
    val sweep = -3f + 6f * anim
    val pulseAlpha = 0.7f + 0.3f * (1f - abs(2f * anim - 1f))

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("hero_skeleton_artwork")
                .background(
                    Brush.linearGradient(
                        colors = listOf(base, highlight, base),
                        start = Offset((sweep - 1f) * 300f, 0f),
                        end = Offset((sweep + 1f) * 300f, 0f),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1.0f to AppColors.bg,
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 24.dp, end = 24.dp, bottom = 64.dp)
                .alpha(pulseAlpha),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .testTag("hero_skeleton_title")
                    .size(width = 192.dp, height = 30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(highlight),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .testTag("hero_skeleton_metadata")
                    .size(width = 112.dp, height = 14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(highlight),
            )
            Spacer(modifier = Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .testTag("hero_skeleton_actions")
                    .size(width = 148.dp, height = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(highlight),
            )
        }
    }
}
