/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/search_filter_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.playback.SearchSourcePrefs
import com.example.core.repository.LoadedSource
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.launch

/**
 * Whether the filter sheet's Type and Audio groups apply in [mode]. Both are
 * anime-only concepts — [SearchContentFilter] only distinguishes anime vs
 * movie, and [SearchAudioFilter] keys off sub/dub counts, which reading
 * sources never set.
 */
fun searchTypeAudioGroupsVisible(mode: ContentMode): Boolean = !mode.isReading

/**
 * The merged Filters sheet for source search: sort, type, audio, genre and
 * status (all client-side over the loaded groups), plus — in all-sources
 * scope — which installed sources search is allowed to query at all
 * ([SearchSourcePrefs], search-only; Home use is unaffected).
 *
 * Every pick dispatches its bloc event immediately, exactly like Dart, so
 * the result count on the confirm button is always live.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchFilterSheet(
    state: SearchState,
    mode: ContentMode,
    modeSources: List<LoadedSource>,
    onEvent: (SearchEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val sourcePrefs = remember {
        sl.getOrNull<SearchSourcePrefs>() ?: SearchSourcePrefs()
    }
    var excluded by remember { mutableStateOf(sourcePrefs.excluded) }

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
                if (state.activeFilterCount > 0) {
                    TextButton(
                        onClick = {
                            onEvent(SearchSortChanged(SearchSort.BEST_MATCH))
                            onEvent(SearchContentFilterChanged(SearchContentFilter.ALL))
                            onEvent(SearchAudioFilterChanged(SearchAudioFilter.ANY))
                            onEvent(SearchGenreFilterChanged(null))
                            onEvent(SearchStatusFilterChanged(SearchStatusFilter.ANY))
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
                    .heightIn(max = 560.dp)
                    .padding(horizontal = 20.dp),
            ) {
                item(key = "sort") {
                    FilterGroupTitle(l10n.sortUpper)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (s in SearchSort.entries) {
                            SearchFilterChip(
                                label = s.label,
                                selected = state.sort == s,
                                onClick = { onEvent(SearchSortChanged(s)) },
                            )
                        }
                    }
                }
                if (searchTypeAudioGroupsVisible(mode)) {
                    item(key = "type") {
                        FilterGroupTitle(l10n.typeUpper)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (f in SearchContentFilter.entries) {
                                SearchFilterChip(
                                    label = f.label,
                                    selected = state.contentFilter == f,
                                    onClick = {
                                        onEvent(SearchContentFilterChanged(f))
                                    },
                                )
                            }
                        }
                    }
                    // Self-hides when no result carries sub/dub counts (movie
                    // sources never set them), unless a pick is active so a
                    // stale selection stays clearable.
                    if (state.hasAnyAudio ||
                        state.audioFilter != SearchAudioFilter.ANY
                    ) {
                        item(key = "audio") {
                            FilterGroupTitle(l10n.audioUpper)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (f in SearchAudioFilter.entries) {
                                    SearchFilterChip(
                                        label = f.label,
                                        selected = state.audioFilter == f,
                                        onClick = {
                                            onEvent(SearchAudioFilterChanged(f))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                // Genre pills derive from the actual result set; kept visible
                // (with just "Any") while a filter is active so a stale
                // selection stays clearable.
                val availableGenres = state.availableGenres
                if (availableGenres.isNotEmpty() || state.genreFilter != null) {
                    item(key = "genre") {
                        FilterGroupTitle(l10n.genreUpper)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SearchFilterChip(
                                label = l10n.any,
                                selected = state.genreFilter == null,
                                onClick = { onEvent(SearchGenreFilterChanged(null)) },
                            )
                            for (g in availableGenres) {
                                SearchFilterChip(
                                    label = g,
                                    selected = state.genreFilter == g,
                                    onClick = { onEvent(SearchGenreFilterChanged(g)) },
                                )
                            }
                        }
                        if (state.genreFilter != null && state.hasItemsWithoutGenre) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = l10n.someSourcesDonTProvideGenres,
                                style = AppText.caption.copy(
                                    color = AppColors.textTertiary,
                                ),
                            )
                        }
                    }
                }
                // Status self-hides via hasAnyStatus — most sources never
                // report it — unless a pick is active.
                if (state.hasAnyStatus ||
                    state.statusFilter != SearchStatusFilter.ANY
                ) {
                    item(key = "status") {
                        FilterGroupTitle(l10n.status2)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (f in SearchStatusFilter.entries) {
                                SearchFilterChip(
                                    label = f.label,
                                    selected = state.statusFilter == f,
                                    onClick = {
                                        onEvent(SearchStatusFilterChanged(f))
                                    },
                                )
                            }
                        }
                    }
                }
                // Which sources an all-sources search may query. Search-only:
                // turning one off here does not affect Home.
                if (!state.currentSourceOnly && modeSources.isNotEmpty()) {
                    item(key = "sources-header") {
                        FilterGroupTitle(l10n.searchInSources.uppercase())
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = l10n.sourcesOnCount(
                                    modeSources.count { it.id !in excluded },
                                    modeSources.size,
                                ),
                                style = AppText.caption.copy(
                                    color = AppColors.textSecondary,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        sourcePrefs.setManyIncluded(
                                            modeSources.map { it.id },
                                            included = true,
                                        )
                                        excluded = sourcePrefs.excluded
                                    }
                                },
                            ) {
                                Text(
                                    text = l10n.turnAllOn,
                                    style = AppText.button.copy(
                                        fontSize = 13.sp,
                                        color = AppColors.accent,
                                    ),
                                )
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        sourcePrefs.setManyIncluded(
                                            modeSources.map { it.id },
                                            included = false,
                                        )
                                        excluded = sourcePrefs.excluded
                                    }
                                },
                            ) {
                                Text(
                                    text = l10n.turnAllOff,
                                    style = AppText.button.copy(
                                        fontSize = 13.sp,
                                        color = AppColors.accent,
                                    ),
                                )
                            }
                        }
                    }
                    items(modeSources.size, key = { "src-${modeSources[it].id}" }) { i ->
                        val source = modeSources[i]
                        val included = source.id !in excluded
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        sourcePrefs.setIncluded(source.id, !included)
                                        excluded = sourcePrefs.excluded
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = source.name,
                                style = AppText.body.copy(
                                    color = if (included) {
                                        AppColors.textPrimary
                                    } else {
                                        AppColors.textTertiary
                                    },
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = included,
                                onCheckedChange = { next ->
                                    scope.launch {
                                        sourcePrefs.setIncluded(source.id, next)
                                        excluded = sourcePrefs.excluded
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = AppColors.accent,
                                ),
                            )
                        }
                    }
                }
                item(key = "confirm") {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        // TODO(l10n): needs new string filter_show_results
                        // ("Show {count} result(s)") — not in appStrings yet;
                        // literal fallback until the coordinator adds it.
                        Text(
                            text = if (state.totalCount == 1) {
                                "Show 1 result"
                            } else {
                                "Show ${state.totalCount} results"
                            },
                            style = AppText.button.copy(color = Color.White),
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun FilterGroupTitle(title: String) {
    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = title,
        style = AppText.overline.copy(color = AppColors.textTertiary),
    )
    Spacer(modifier = Modifier.height(10.dp))
}
