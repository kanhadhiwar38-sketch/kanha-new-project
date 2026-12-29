/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/meta_filter_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.zmode.MetaFilters
import com.example.core.zmode.MetaSort
import com.example.core.zmode.ZKind

/**
 * Filter sheet for the metadata catalogue.
 *
 * Adult content is deliberately NOT here — it is a privacy setting, not a
 * search refinement, and lives in Settings → Privacy. (The [MetaFilters.adult]
 * flag carried in [current] is preserved untouched on apply/reset.)
 *
 * Dart `showMetaFilterSheet` returned a `Future<MetaFilters?>`; the Compose
 * equivalent reports through [onApply] (null = dismissed without applying,
 * via [onDismiss]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MetaFilterSheet(
    kind: ZKind,
    current: MetaFilters,
    showStatus: Boolean = true,
    onDismiss: () -> Unit,
    onApply: (MetaFilters) -> Unit,
) {
    val l10n = appStrings()
    var filters by remember(current) { mutableStateOf(current) }

    // Sort is excluded unless moved off its default: every search is sorted, so
    // counting it would say "1 filter" on an untouched sheet.
    val count = (if (filters.genres.isNotEmpty()) 1 else 0) +
        (if (filters.year != null) 1 else 0) +
        (if (filters.season != null) 1 else 0) +
        (if (filters.format != null) 1 else 0) +
        (if (showStatus && filters.status != null) 1 else 0) +
        (if (filters.minScore != null) 1 else 0) +
        (if (filters.sort != MetaSort.POPULARITY) 1 else 0)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.defaultBg,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = l10n.filters,
                    style = AppText.barTitle,
                    modifier = Modifier.weight(1f),
                )
                // Only when there IS something to reset — a permanently
                // visible one reads as an action you forgot to take.
                if (count > 0) {
                    TextButton(
                        onClick = {
                            // Keep the privacy-driven adult flag: reset clears
                            // refinements, not the Settings → Privacy choice.
                            filters = MetaFilters(adult = filters.adult)
                        },
                    ) {
                        Text(
                            text = l10n.reset,
                            style = AppText.button.copy(
                                fontSize = 14.sp,
                                color = AppColors.accent,
                            ),
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .padding(horizontal = 20.dp),
            ) {
                for (group in metaFilterGroups(l10n, kind, filters, showStatus)) {
                    item(key = group.key) {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = group.title.uppercase(),
                                style = AppText.overline.copy(
                                    color = AppColors.textTertiary,
                                ),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (choice in group.choices) {
                                    SearchFilterChip(
                                        label = choice.label,
                                        selected = choice.on,
                                        onClick = {
                                            metaFilterToggled(
                                                filters,
                                                group.key,
                                                choice.id,
                                            )?.let { filters = it }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onApply(filters) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = l10n.apply,
                            style = AppText.button.copy(color = Color.White),
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

/** One selectable pill in the search filter sheets. */
@Composable
internal fun SearchFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) AppColors.accent else AppColors.surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = AppText.body.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color.White else AppColors.textPrimary,
            ),
            maxLines = 1,
        )
    }
}
