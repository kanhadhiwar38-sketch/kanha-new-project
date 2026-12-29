/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/tracker_badge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private data class TrackerBadgeBrand(
    val bg: Color,
    val label: String,
    val scale: Float,
)

/**
 * A tracker's mark — its brand colour and short name in a rounded tile, the way
 * AniList/MAL/Simkl are recognised at a glance.
 */
@Composable
fun TrackerBadge(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
) {
    val brand = remember(name) {
        when (name.lowercase(Locale.ROOT)) {
            "anilist" -> TrackerBadgeBrand(Color(0xFF02A9FF), "AL", 0.36f)
            "myanimelist", "mal" -> TrackerBadgeBrand(Color(0xFF2E51A2), "MAL", 0.28f)
            "simkl" -> TrackerBadgeBrand(Color(0xFF0B1622), "SK", 0.36f)
            else -> TrackerBadgeBrand(
                bg = Color(0xFF3A3A3C),
                label = name.firstOrNull()?.uppercase() ?: "?",
                scale = 0.40f,
            )
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.26f))
            .background(brand.bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = brand.label,
            color = Color.White,
            fontSize = (size.value * brand.scale).sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            maxLines = 1,
        )
    }
}

@Composable
fun PrivateTrackerBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .semantics { contentDescription = "Private AniList entry" }
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xB3000000))
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = "Private AniList entry",
            tint = Color.White,
            modifier = Modifier.size(16.dp),
        )
    }
}
