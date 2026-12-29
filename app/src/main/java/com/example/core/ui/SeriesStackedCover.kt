/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/series_stacked_cover.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.core.models.MediaItem

/**
 * Fanned deck of covers for a grouped series card — [child] in front with up to
 * two extra covers peeking out rotated behind it on each side.
 */
@Composable
fun SeriesStackedCover(
    covers: List<MediaItem>,
    modifier: Modifier = Modifier,
    child: @Composable () -> Unit,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (covers.size > 2) {
            PeekCover(
                cover = covers[2],
                xFactor = 0.12f,
                rotationDeg = -12.6f,
                scale = 0.88f,
                opacity = 0.55f,
            )
        }
        if (covers.size > 1) {
            PeekCover(
                cover = covers[1],
                xFactor = -0.10f,
                rotationDeg = 8.0f,
                scale = 0.94f,
                opacity = 0.80f,
            )
        }
        child()
    }
}

@Composable
private fun PeekCover(
    cover: MediaItem,
    xFactor: Float,
    rotationDeg: Float,
    scale: Float,
    opacity: Float,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = size.width * xFactor
                rotationZ = rotationDeg
                scaleX = scale
                scaleY = scale
            }
            .alpha(opacity)
            .clip(RoundedCornerShape(10.dp)),
    ) {
        val url = cover.cover
        if (url.isNullOrEmpty()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.26f)))
        } else {
            SizedCachedImage(
                imageUrl = url,
                contentDescription = cover.title,
                headers = cover.coverHeaders,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
