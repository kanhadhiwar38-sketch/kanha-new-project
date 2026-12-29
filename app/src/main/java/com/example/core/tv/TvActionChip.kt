/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_action_chip.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import java.util.Locale

/**
 * Compact TV action chip used on source rows (Install / Update / Installed).
 *
 * Uses [TvFocusVariant.FLOAT] with scale 1.0 so accent-filled buttons still
 * get an unambiguous white outer focus outline.
 */
@Composable
fun TvActionChip(
    label: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    emphasized: Boolean = true,
    autofocus: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    semanticLabel: String? = null,
) {
    val fg = if (emphasized) Color.White else AppColors.textSecondary
    val shape = RoundedCornerShape(10.dp)
    val tag = "tv_action_chip_${label.lowercase(Locale.US).replace(' ', '_')}"

    TvFocusable(
        modifier = modifier,
        focusRequester = focusRequester,
        autofocus = autofocus,
        variant = TvFocusVariant.FLOAT,
        scale = 1.0f,
        borderRadius = 10.dp,
        semanticLabel = semanticLabel ?: label,
        testTag = tag,
        onTap = onTap,
    ) {
        val boxMod = if (emphasized) {
            Modifier.background(AppColors.accent, shape)
        } else {
            Modifier.border(1.dp, AppColors.textSecondary.copy(alpha = 0.4f), shape)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = boxMod
                .clearAndSetSemantics { }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = fg,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = AppText.caption.copy(
                    color = fg,
                    fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
                ),
            )
        }
    }
}
