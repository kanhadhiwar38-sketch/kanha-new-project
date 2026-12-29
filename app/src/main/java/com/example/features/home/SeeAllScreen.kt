/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/see_all_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.models.MediaItemPage
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.PosterCard
import com.example.core.ui.posterGridColumns
import com.example.core.ui.posterRowWidth
import com.example.core.zmode.MetaFilters
import com.example.core.zmode.ZKind
import com.example.features.search.MetaFilterSheet
import kotlinx.coroutines.launch

/**
 * Full-grid view of a single home row ("See All"), Dart `see_all_screen.dart`.
 *
 * When [onLoadMore] is provided the grid paginates: scrolling to ~80% fetches
 * the next page and appends it (infinite scroll, deduped by id/url; an empty
 * or all-duplicate page ends pagination). The initial [items] ARE page 1, so
 * the first fetch requests page 2. When it is null the grid is a fixed list,
 * unless [lazyFixedList] reveals [items] in batches of 24 on scroll.
 *
 * When [onSearch] is provided (streaming-service catalogue from the Home
 * rail) the header exposes search + filters and the grid can be refreshed
 * in place; [MediaItemPage.hasMore] drives the Dart "Next" affordance.
 */
@Composable
fun SeeAllScreen(
    title: String,
    items: List<MediaItem>,
    onTap: (MediaItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((MediaItem) -> Unit)? = null,
    tagsFor: ((MediaItem) -> List<String>)? = null,
    onLoadMore: (suspend (Int) -> List<MediaItem>)? = null,
    lazyFixedList: Boolean = false,
    onSearch: (suspend (String, MetaFilters, Int) -> MediaItemPage)? = null,
    filterKind: ZKind? = null,
    initialFilters: MetaFilters = MetaFilters(),
    surface: CustomPosterSurface = CustomPosterSurface.HOME,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val dockBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var shown by remember(title) {
        mutableStateOf(if (lazyFixedList) items.take(LAZY_BATCH) else items)
    }
    var page by remember(title) { mutableIntStateOf(1) }
    var loading by remember(title) { mutableStateOf(false) }
    var end by remember(title) { mutableStateOf(false) }
    var showNextPage by remember(title) { mutableStateOf(false) }
    var searching by remember(title) { mutableStateOf(false) }
    var query by remember(title) { mutableStateOf("") }
    var filters by remember(title) { mutableStateOf(initialFilters) }
    var showFilters by remember(title) { mutableStateOf(false) }
    var generation by remember(title) { mutableIntStateOf(0) }
    val seen = remember(title) {
        shown.mapTo(HashSet()) { keyOf(it) }
    }

    fun loadMore() {
        if ((onLoadMore == null && onSearch == null && !lazyFixedList) || loading || end) return
        val gen = generation
        loading = true
        showNextPage = false
        scope.launch {
            var next: List<MediaItem> = emptyList()
            var searchPage: MediaItemPage? = null
            try {
                when {
                    onSearch != null -> {
                        searchPage = onSearch(query.trim(), filters, page + 1)
                        next = searchPage.items
                    }
                    onLoadMore != null -> next = onLoadMore(page + 1)
                    lazyFixedList -> next = items.drop(shown.size).take(LAZY_BATCH)
                }
            } catch (_: Throwable) {
                next = emptyList()
                searchPage = null
            }
            if (gen != generation) return@launch
            val fresh = next.filter { seen.add(keyOf(it)) }
            loading = false
            val sp = searchPage
            when {
                sp != null -> {
                    page += 1
                    shown = shown + fresh
                    end = !sp.hasMore
                    showNextPage = sp.hasMore
                }
                fresh.isEmpty() -> end = true
                else -> {
                    shown = shown + fresh
                    page += 1
                }
            }
        }
    }

    fun runQuery(q: String) {
        val search = onSearch ?: return
        generation += 1
        val gen = generation
        shown = emptyList()
        seen.clear()
        page = 1
        end = false
        loading = true
        showNextPage = false
        scope.launch {
            var first = MediaItemPage(items = emptyList(), hasMore = false)
            try {
                first = search(q.trim(), filters, 1)
            } catch (_: Throwable) {
                // Dart: a failed query shows the empty state, not a crash.
            }
            if (gen != generation) return@launch
            shown = first.items.filter { seen.add(keyOf(it)) }
            loading = false
            end = !first.hasMore
            showNextPage = first.hasMore
        }
    }

    val paginating = onLoadMore != null || onSearch != null || lazyFixedList
    if (paginating) {
        LaunchedEffect(gridState, shown.size, loading, end) {
            snapshotFlow {
                val info = gridState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                last to info.totalItemsCount
            }.collect { (last, total) ->
                // Dart: pixels >= maxScrollExtent * 0.8.
                if (total > 0 && last >= (total - 1) * 0.8f) loadMore()
            }
        }
    }

    Column(modifier.fillMaxSize().background(AppColors.bg)) {
        FloatingGlassHeaderBar(
            title = if (searching) null else title,
            titleContent = if (searching) {
                {
                    val focusRequester = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focusRequester.requestFocus() }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = AppText.body.copy(color = AppColors.textPrimary),
                        cursorBrush = SolidColor(AppColors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runQuery(query) }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("see-all-search-field"),
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        text = l10n.search2,
                                        style = AppText.body,
                                        color = AppColors.textSecondary,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
            } else {
                null
            },
            showBack = true,
            onBack = onBack,
            actions = if (onSearch == null) {
                null
            } else {
                {
                    IconButton(
                        onClick = {
                            if (!searching) {
                                searching = true
                            } else {
                                val hadQuery = query.trim().isNotEmpty()
                                query = ""
                                searching = false
                                if (hadQuery) runQuery("")
                            }
                        },
                        modifier = Modifier.testTag("see-all-search"),
                    ) {
                        Icon(
                            imageVector = if (searching) {
                                Icons.Rounded.Close
                            } else {
                                Icons.Rounded.Search
                            },
                            contentDescription = l10n.search2,
                            tint = AppColors.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = { if (filterKind != null) showFilters = true },
                        modifier = Modifier.testTag("see-all-filter"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = l10n.filters,
                            tint = if (filters.isEmpty) {
                                AppColors.textPrimary
                            } else {
                                AppColors.accent
                            },
                        )
                    }
                }
            },
        )

        if (onSearch != null && shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (loading) {
                        CircularProgressIndicator(color = AppColors.accent)
                    } else {
                        Text(
                            text = l10n.noResults,
                            style = AppText.body,
                            color = AppColors.textSecondary,
                        )
                    }
                    if (showNextPage && !loading) {
                        Spacer(Modifier.height(12.dp))
                        NextPageButton(label = l10n.next) { loadMore() }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(posterGridColumns()),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = dockBottom + 110.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                gridItems(shown, key = { keyOf(it) }) { item ->
                    PosterCard(
                        title = item.englishTitle ?: item.title,
                        imageUrl = item.cover,
                        wideImageUrl = item.banner,
                        headers = item.coverHeaders,
                        tags = tagsFor?.invoke(item) ?: emptyList(),
                        genres = item.genres,
                        isAdult = item.isAdult,
                        qualityBadge = item.quality,
                        scoreBadge = item.score,
                        dubBadge = item.dubBadge,
                        cellWidth = posterRowWidth(),
                        surface = surface,
                        logoItem = item,
                        onTap = { onTap(item) },
                        onLongPress = onLongPress?.let { cb -> { cb(item) } },
                    )
                }
                if (paginating && loading && shown.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().height(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = AppColors.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                } else if (showNextPage && shown.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().height(56.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            NextPageButton(label = l10n.next) { loadMore() }
                        }
                    }
                }
            }
        }
    }

    if (showFilters && filterKind != null) {
        MetaFilterSheet(
            kind = filterKind,
            current = filters,
            showStatus = false,
            onDismiss = { showFilters = false },
            onApply = { picked ->
                showFilters = false
                filters = picked
                runQuery(query)
            },
        )
    }
}

private const val LAZY_BATCH = 24

/** Dedupe key — prefer the stable id, fall back to the url (Dart `_keyOf`). */
private fun keyOf(m: MediaItem): String = m.id.ifEmpty { m.url }

@Composable
private fun NextPageButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag("see-all-next-page")) {
        Icon(
            imageVector = Icons.Rounded.ArrowForward,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(text = label, style = AppText.body, color = AppColors.accent)
    }
}
