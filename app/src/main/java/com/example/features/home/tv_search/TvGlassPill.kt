/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/tv_search/tv_glass_pill.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.tv_search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppColors
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import java.util.Locale

/**
 * Glass pill action control used across TV search and TV library strips.
 */
@Composable
fun TvGlassPill(
    label: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    badge: Int? = null,
    selected: Boolean = false,
    autofocus: Boolean = false,
    focusRequester: FocusRequester = androidx.compose.runtime.remember { FocusRequester() },
    height: Dp = 34.dp,
    fontSize: TextUnit = 14.sp,
    horizontalPadding: Dp = 13.dp,
    semanticLabel: String? = null,
) {
    val radius = height / 2
    val shape = RoundedCornerShape(radius)
    val tag = "tv_glass_pill_${label.lowercase(Locale.US).replace(' ', '_')}"

    TvFocusable(
        modifier = modifier,
        focusRequester = focusRequester,
        autofocus = autofocus,
        waitForKeyUp = true,
        requireKeyDown = true,
        scale = 1.05f,
        variant = TvFocusVariant.NONE,
        borderRadius = radius,
        semanticLabel = semanticLabel ?: label,
        testTag = tag,
        onTap = onTap,
        onLongPress = onLongPress,
    ) { focused ->
        val fg = if (focused) Color.Black else AppColors.textPrimary
        val iconColor = when {
            focused -> Color.Black
            selected -> Color.White
            else -> AppColors.textSecondary
        }
        val bgColor = when {
            focused -> Color.White
            selected -> Color.White.copy(alpha = 0.20f)
            else -> Color.White.copy(alpha = 0.09f)
        }
        val borderColor = when {
            focused -> Color.White
            selected -> Color.White.copy(alpha = 0.18f)
            else -> Color.White.copy(alpha = 0.07f)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(height)
                .background(bgColor, shape)
                .border(1.dp, borderColor, shape)
                .padding(horizontal = horizontalPadding)
                .clearAndSetSemantics { },
        ) {
            if (leading != null) {
                leading()
                Spacer(modifier = Modifier.width(horizontalPadding * 0.55f))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size((fontSize.value + 1f).dp),
                )
                Spacer(modifier = Modifier.width(7.dp))
            }
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                color = fg,
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.SemiBold,
            )
            if (badge != null && badge > 0) {
                Spacer(modifier = Modifier.width(7.dp))
                CountBadge(count = badge, inverted = focused)
            }
            if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size((fontSize.value + 1f).dp),
                )
            }
        }
    }
}

@Composable
private fun CountBadge(
    count: Int,
    inverted: Boolean,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 18.dp)
            .height(18.dp)
            .background(
                color = if (inverted) Color.Black else AppColors.accent,
                shape = RoundedCornerShape(9.dp),
            )
            .padding(horizontal = 5.dp),
    ) {
        Text(
            text = count.toString(),
            color = Color.White,
            fontSize = 11.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
