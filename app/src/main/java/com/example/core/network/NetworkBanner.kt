/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/network/network_banner.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.network

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import kotlinx.coroutines.delay

// Exact Flutter Curves.easeOutCubic control points.
private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1.0f)
private const val AUTO_HIDE_DELAY_MS = 2_500L
private const val SLIDE_DURATION_MS = 320
private const val OPACITY_DURATION_MS = 240
private const val HIDDEN_SLIDE_OFFSET_Y = -1.6f

/**
 * A pill that slides in from the top when the connection really changes
 * ("No internet connection" / "Back online") and slides away on its own.
 * Never takes taps. Silent for the first answer after launch.
 */
@Composable
fun NetworkBanner(
    modifier: Modifier = Modifier,
) {
    val onlineState by NetworkStatus.online.collectAsStateWithLifecycle()

    var was by remember { mutableStateOf(onlineState) }
    var bannerOnline by remember { mutableStateOf(true) }
    var shown by remember { mutableStateOf(false) }
    var used by remember { mutableStateOf(false) } // nothing to draw until the first flip
    var hideToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(onlineState) {
        val now = onlineState
        val previous = was
        was = now
        if (previous == null || now == null || previous == now) return@LaunchedEffect
        bannerOnline = now
        shown = true
        used = true
        hideToken++
    }

    LaunchedEffect(hideToken) {
        if (hideToken == 0) return@LaunchedEffect
        delay(AUTO_HIDE_DELAY_MS)
        shown = false
    }

    if (!used) return

    val slideOffsetY by animateFloatAsState(
        targetValue = if (shown) 0f else HIDDEN_SLIDE_OFFSET_Y,
        animationSpec = tween(durationMillis = SLIDE_DURATION_MS, easing = EaseOutCubic),
        label = "network_banner_slide",
    )
    val opacity by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = OPACITY_DURATION_MS, easing = LinearEasing),
        label = "network_banner_opacity",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .graphicsLayer {
                translationY = slideOffsetY * size.height
                alpha = opacity
            }
            .padding(top = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            color = colorResource(id = R.color.zangetsu_network_banner_scrim),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .testTag("network_banner_pill")
                .semantics {
                    if (shown) {
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        ) {
            Text(
                text = stringResource(
                    id = if (bannerOnline) R.string.back_online else R.string.no_internet,
                ),
                color = colorResource(id = R.color.white),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.None,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
            )
        }
    }
}
