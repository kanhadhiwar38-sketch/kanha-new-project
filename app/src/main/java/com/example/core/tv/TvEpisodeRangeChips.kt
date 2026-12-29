/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_episode_range_chips.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

enum class TvRangeAxis {
    HORIZONTAL,
    VERTICAL,
}

/**
 * D-pad focusable chip rail — episode ranges (`1–50`, `51–100`, ...),
 * TV detail season picker (`Season 1`, `Season 2`, ...), and player overlay
 * episode rail (vertical axis).
 */
@Composable
fun TvEpisodeRangeChips(
    count: Int,
    selected: Int,
    labelFor: (Int) -> String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    axis: TvRangeAxis = TvRangeAxis.HORIZONTAL,
    selectedChipFocusRequester: FocusRequester? = null,
    episodeReturnFocusRequester: FocusRequester? = null,
    chipKey: ((Int) -> Any)? = null,
) {
    if (count <= 1) return

    if (axis == TvRangeAxis.HORIZONTAL) {
        LazyRow(
            modifier = modifier.height(56.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(
                count = count,
                key = { i -> chipKey?.invoke(i) ?: "tv-range-$i" },
            ) { index ->
                RangeChipItem(
                    index = index,
                    label = labelFor(index),
                    isSelected = index == selected,
                    axis = axis,
                    selectedChipFocusRequester = selectedChipFocusRequester,
                    episodeReturnFocusRequester = episodeReturnFocusRequester,
                    onSelect = { onSelect(index) },
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.width(96.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(
                count = count,
                key = { i -> chipKey?.invoke(i) ?: "tv-range-$i" },
            ) { index ->
                RangeChipItem(
                    index = index,
                    label = labelFor(index),
                    isSelected = index == selected,
                    axis = axis,
                    selectedChipFocusRequester = selectedChipFocusRequester,
                    episodeReturnFocusRequester = episodeReturnFocusRequester,
                    onSelect = { onSelect(index) },
                )
            }
        }
    }
}

@Composable
private fun RangeChipItem(
    index: Int,
    label: String,
    isSelected: Boolean,
    axis: TvRangeAxis,
    selectedChipFocusRequester: FocusRequester?,
    episodeReturnFocusRequester: FocusRequester?,
    onSelect: () -> Unit,
) {
    val requester = if (isSelected && selectedChipFocusRequester != null) {
        selectedChipFocusRequester
    } else {
        remember(index) { FocusRequester() }
    }
    val shape = RoundedCornerShape(20.dp)
    val navModifier = if (episodeReturnFocusRequester != null) {
        Modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                runCatching { episodeReturnFocusRequester.requestFocus() }
                true
            } else {
                false
            }
        }
    } else {
        Modifier
    }

    TvFocusable(
        modifier = navModifier,
        variant = TvFocusVariant.BOX,
        scale = 1.0f,
        borderRadius = 20.dp,
        focusRequester = requester,
        semanticLabel = label,
        testTag = "tv_range_$index",
        onTap = onSelect,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clearAndSetSemantics { }
                .defaultMinSize(
                    minWidth = if (axis == TvRangeAxis.HORIZONTAL) 72.dp else 80.dp,
                    minHeight = 32.dp,
                )
                .background(
                    if (isSelected) AppColors.accent else AppColors.surface2,
                    shape,
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                textAlign = TextAlign.Center,
                style = AppText.caption.copy(
                    color = if (isSelected) Color.White else AppColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}
