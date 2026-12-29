/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_skeleton.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.models.MediaItem
import com.example.core.theme.AppColors
import com.example.core.ui.SizedCachedImage

/** One shimmering placeholder block (Dart `_bone`). */
@Composable
private fun Bone(width: Dp?, height: Dp, radius: Dp = 8.dp, alpha: Float) {
    Box(
        Modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(height)
            .alpha(alpha)
            .clip(RoundedCornerShape(radius))
            .background(AppColors.surface2),
    )
}

@Composable
private fun rememberShimmerAlpha(): Float {
    val transition = rememberInfiniteTransition(label = "detail_shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "detail_shimmer_alpha",
    )
    return alpha
}

/**
 * Opening preview while the detail loads: the tapped item's own art paints
 * immediately (Dart `_DetailOpeningPreview`), bones stand in for the rest.
 */
@Composable
internal fun DetailOpeningPreview(
    item: MediaItem,
    heroHeight: Dp,
    onBack: () -> Unit,
) {
    val alpha = rememberShimmerAlpha()
    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(heroHeight)) {
                // The same art chain as the loaded hero (Dart: "the same
                // art as the real hero below it, so the swap does not
                // change picture") — banner/landscape backdrop first,
                // poster fallback, blanks skipped, paired headers.
                val art = heroArtFor(item)
                if (!art.url.isNullOrEmpty()) {
                    SizedCachedImage(
                        imageUrl = art.url,
                        contentDescription = item.title,
                        headers = art.headers,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(AppColors.surface2))
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(16.dp))
                Bone(width = 220.dp, height = 26.dp, alpha = alpha)
                Spacer(Modifier.height(12.dp))
                Bone(width = 150.dp, height = 14.dp, alpha = alpha)
                Spacer(Modifier.height(20.dp))
                Bone(width = null, height = 52.dp, radius = 26.dp, alpha = alpha)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(4) { Bone(width = 64.dp, height = 44.dp, alpha = alpha) }
                }
                Spacer(Modifier.height(22.dp))
                Bone(width = null, height = 14.dp, alpha = alpha)
                Spacer(Modifier.height(10.dp))
                Bone(width = null, height = 14.dp, alpha = alpha)
                Spacer(Modifier.height(10.dp))
                Bone(width = 180.dp, height = 14.dp, alpha = alpha)
            }
        }
        DetailBackButton(onBack = onBack)
    }
}

/** Episode-list skeleton shown while the matched source list is fetching. */
@Composable
internal fun EpisodeListSkeleton() {
    val alpha = rememberShimmerAlpha()
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(6) {
            Row {
                Box(
                    Modifier
                        .size(width = 116.dp, height = 65.dp)
                        .alpha(alpha)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.surface2),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Bone(width = 160.dp, height = 15.dp, alpha = alpha)
                    Spacer(Modifier.height(8.dp))
                    Bone(width = 90.dp, height = 12.dp, alpha = alpha)
                    Spacer(Modifier.height(8.dp))
                    Bone(width = null, height = 12.dp, alpha = alpha)
                }
            }
        }
    }
}
