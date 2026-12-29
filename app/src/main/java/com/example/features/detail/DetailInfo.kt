/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_info.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/** One of the outlined icon-over-label actions (Netflix-style). */
@Composable
internal fun DetailIconAction(
    icon: ImageVector,
    label: String,
    tooltip: String,
    onTap: () -> Unit,
    active: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val color = if (active) AppColors.accent else AppColors.textPrimary
    Column(
        modifier = modifier
            .semantics { role = Role.Button; contentDescription = tooltip }
            .clickable { onTap() }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = AppText.caption.copy(
                color = if (active) AppColors.accent else AppColors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

/**
 * Chip tabs (Dart `_ChipTabs`): Overview / Episodes on the left, Comments
 * pushed to the right edge. The bar is 56dp tall; chips sit in 16/10
 * padding. On a very narrow screen the row scrolls sideways instead of
 * overflowing. The comments feature itself is not ported — the caller
 * toasts on tap rather than faking a comments page.
 */
@Composable
internal fun DetailChipTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
    trailingIcon: ImageVector? = null,
    onTrailingTap: (() -> Unit)? = null,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(AppColors.bg),
    ) {
        val minRowWidth = (maxWidth - 32.dp).coerceAtLeast(0.dp)
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .widthIn(min = minRowWidth),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { i, label ->
                    if (i > 0) Spacer(Modifier.width(8.dp))
                    DetailTabChip(
                        label = label,
                        selected = selectedIndex == i,
                        onTap = { onSelect(i) },
                    )
                }
            }
            if (trailingLabel != null) {
                Spacer(Modifier.width(8.dp))
                DetailTabChip(
                    label = trailingLabel,
                    selected = selectedIndex == labels.size,
                    onTap = { onTrailingTap?.invoke() },
                    icon = trailingIcon,
                )
            }
        }
    }
}

/** One chip: accent-soft fill when selected, surface2 otherwise. */
@Composable
internal fun DetailTabChip(
    label: String,
    selected: Boolean,
    onTap: () -> Unit,
    icon: ImageVector? = null,
) {
    val fg = if (selected) AppColors.accent else AppColors.textSecondary
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) AppColors.accentSoft else AppColors.surface2)
            .semantics {
                role = Role.Tab
                this.selected = selected
                contentDescription = label
            }
            .clickable { onTap() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                style = AppText.caption.copy(
                    color = fg,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                ),
            )
        }
    }
}
