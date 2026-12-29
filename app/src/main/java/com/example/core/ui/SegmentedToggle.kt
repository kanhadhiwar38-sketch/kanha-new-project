/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/segmented_toggle.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

@Composable
fun SegmentedToggle(
    segments: List<String>,
    index: Int,
    onChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (segments.isEmpty()) return
    val clampedIndex = index.coerceIn(0, segments.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.surface2),
    ) {
        val segmentWidth = maxWidth / segments.size
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * clampedIndex,
            animationSpec = tween(durationMillis = 200),
            label = "segmented_thumb",
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .padding(3.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x24FFFFFF)),
        )

        Row(modifier = Modifier.fillMaxSize()) {
            segments.forEachIndexed { i, label ->
                val selected = i == clampedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            role = Role.Tab,
                            onClick = { onChanged(i) },
                        )
                        .testTag("segmented_toggle_$i"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = if (selected) {
                            AppText.headline.copy(color = AppColors.textPrimary)
                        } else {
                            AppText.headline.copy(
                                color = AppColors.textSecondary,
                                fontWeight = FontWeight.Normal,
                            )
                        },
                    )
                }
            }
        }
    }
}
