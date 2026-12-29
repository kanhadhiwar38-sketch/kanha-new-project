/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/badge.dart & lib/core/ui/nuvio_beta_badge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * Small pill badge used for "DUB" / "SUB" / "NEW" / "FILLER" labels.
 */
@Composable
fun TagBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val labelColor = color ?: AppColors.accent
    val fillColor = if (color != null) color.copy(alpha = 0.15f) else AppColors.accentSoft
    Box(
        modifier = modifier
            .background(color = fillColor, shape = RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = AppText.overline.copy(color = labelColor),
        )
    }
}

/**
 * Subtle `BETA` pill shown on experimental Nuvio provider surfaces.
 */
@Composable
fun NuvioBetaBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 5.dp else 6.dp)
    Box(
        modifier = modifier
            .background(color = AppColors.accentSoft, shape = shape)
            .border(
                width = if (compact) 0.8.dp else 1.dp,
                color = AppColors.accent.copy(alpha = 0.45f),
                shape = shape,
            )
            .padding(
                horizontal = if (compact) 5.dp else 7.dp,
                vertical = if (compact) 1.5.dp else 2.5.dp,
            ),
    ) {
        Text(
            text = appStrings().nuvioBetaBadge,
            color = AppColors.accent,
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = if (compact) 0.6.sp else 0.7.sp,
        )
    }
}
