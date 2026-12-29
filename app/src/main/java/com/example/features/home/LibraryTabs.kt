/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/library_tabs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.features.home.cubit.MyListEntry
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * One tab in the library row: a label, the test that fills its page, and the
 * long-press that manages it (categories only).
 */
data class LibraryTab(
    val id: String,
    val label: String,
    val count: Int,
    val test: (MyListEntry) -> Boolean,
    val onLongPress: (() -> Unit)? = null,
)

/**
 * The status row and the grid it filters, backed by a swipeable [HorizontalPager].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryTabs(
    tabs: List<LibraryTab>,
    selectedId: String,
    onSelected: (String) -> Unit,
    bodyFor: @Composable (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
) {
    if (tabs.isEmpty()) return
    val wantedIndex = tabs.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }
    val pagerState = rememberPagerState(
        initialPage = wantedIndex,
        pageCount = { tabs.size },
    )
    val scope = rememberCoroutineScope()
    val tabRowScroll = rememberScrollState()

    LaunchedEffect(wantedIndex, tabs.size) {
        val target = wantedIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(target)
        }
    }

    LaunchedEffect(pagerState, tabs) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled ->
                val tab = tabs.getOrNull(settled) ?: return@collect
                if (tab.id != selectedId) {
                    onSelected(tab.id)
                }
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(tabRowScroll)
                    .padding(start = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val at = pagerState.currentPage + pagerState.currentPageOffsetFraction
                tabs.forEachIndexed { index, tab ->
                    val near = (1f - abs(at - index)).coerceIn(0f, 1f)
                    val labelColor = lerp(AppColors.textSecondary, MaterialTheme.colorScheme.primary, near)
                    val countColor = lerp(AppColors.textTertiary, MaterialTheme.colorScheme.primary, near)
                    Column(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                onClick = {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                    onSelected(tab.id)
                                },
                                onLongClick = tab.onLongPress,
                            )
                            .padding(vertical = 6.dp)
                            .testTag("library_tab_${tab.id}"),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = tab.label,
                                style = AppText.body.copy(
                                    color = labelColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                ),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${tab.count}",
                                style = AppText.caption.copy(
                                    color = countColor,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .height(2.5.dp)
                                .width((tab.label.length * 7 + 16).dp)
                                .background(
                                    color = if (near > 0.35f) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = near)
                                    } else {
                                        AppColors.bg.copy(alpha = 0f)
                                    },
                                    shape = RoundedCornerShape(2.dp),
                                ),
                        )
                    }
                }
            }
            if (onAdd != null) {
                IconButton(
                    onClick = onAdd,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .testTag("library_tabs_add_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "New category",
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { index -> tabs[index].id },
        ) { page ->
            bodyFor(tabs[page])
        }
    }
}
