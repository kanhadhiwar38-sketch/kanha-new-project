/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/browse_source_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.repository.SourceRepository
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SkeletonGrid
import com.example.core.ui.SourceIconTile
import com.example.core.ui.categorizedSources
import com.example.core.ui.posterGridCellWidth
import com.example.core.ui.posterGridColumns
import com.example.core.ui.showAppToast
import com.example.core.ui.sourceTypeOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * One source's own catalogue: its home sections, a search scoped to it, and
 * (for Mangayomi sources) its own filter sheet.
 *
 * NOTE: Dart also offers Aniyomi/Mihon typed filter sheets and an overflow
 * menu (Cloudflare solve, open site, domain override, reset data) here.
 * Those live in the Dart `features/aniyomi`, `features/mihon` and
 * `core/repository/source_actions.dart` surfaces, which are outside this
 * feature's port; they are deliberately not faked here.
 */
@Composable
fun BrowseSourceScreen(
    sourceId: String,
    title: String,
    onOpenDetail: (MediaItem) -> Unit,
    onBack: () -> Unit,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val repo = remember { sl.getOrNull<SourceRepository>() }
    BackHandler(onBack = onBack)

    if (repo == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bg)
                .statusBarsPadding(),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = l10n.back,
                    tint = AppColors.textPrimary,
                )
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = l10n.noSourcesInstalled,
                    style = AppText.headline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
        return
    }

    val cubit = remember(sourceId) {
        BrowseSourceCubit(repo = repo, sourceId = sourceId).also { it.load() }
    }
    DisposableEffect(cubit) {
        onDispose { cubit.close() }
    }
    val state by cubit.stateFlow.collectAsState()

    // Identity header content — computed once, it never changes for the life
    // of this screen.
    val displayName = remember(sourceId) { repo.displayName(sourceId) }
    val ecosystem = remember(sourceId) { ecosystemOf(sourceId) }
    val kindLabel = remember(sourceId) {
        sourceTypeOf(sourceId).name.lowercase()
            .replaceFirstChar { it.uppercase() }
    }
    val iconUrl = remember(sourceId) {
        try {
            val b = categorizedSources()
            listOf(b.anime, b.movies, b.nsfw, b.manga, b.novel)
                .flatten()
                .firstOrNull { it.id == sourceId && !it.icon.isNullOrEmpty() }
                ?.icon
        } catch (_: Throwable) {
            null
        }
    }
    // Only the extension ecosystems publish a filter schema. Mangayomi's is
    // wired here; Aniyomi/Mihon typed sheets are a separate feature port.
    val canFilter = ecosystem == SearchEcosystem.MANGAYOMI
    var mangayomiFilters by remember {
        mutableStateOf<List<Map<String, Any?>>?>(null)
    }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(searching) {
        if (searching) runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = l10n.back,
                    tint = AppColors.textPrimary,
                )
            }
            if (searching) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(AppColors.surface)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                text = l10n.searchThisSource,
                                style = AppText.body.copy(
                                    color = AppColors.textTertiary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = AppText.body.copy(
                                color = AppColors.textPrimary,
                            ),
                            cursorBrush = SolidColor(AppColors.accent),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search,
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = { cubit.search(query) },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                                .focusRequester(focusRequester),
                        )
                    }
                    IconButton(
                        onClick = {
                            query = ""
                            searching = false
                            cubit.clearSearch()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = l10n.clear,
                            tint = AppColors.textTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Text(
                    text = title,
                    style = AppText.headline.copy(fontSize = 20.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (canFilter) {
                    IconButton(
                        onClick = {
                            coroutineScope.launch {
                                val filters = repo.mangayomiFilters(sourceId)
                                if (filters.isEmpty()) {
                                    showAppToast(context, l10n.thisSourceHasNoFilters)
                                } else {
                                    mangayomiFilters = filters
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = l10n.sourceFilters,
                            tint = if (state.filtersJson.isNotEmpty()) {
                                AppColors.accent
                            } else {
                                AppColors.textSecondary
                            },
                        )
                    }
                }
                IconButton(onClick = { searching = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = l10n.search,
                        tint = AppColors.textSecondary,
                    )
                }
            }
        }

        // Identity header: icon, clean name, ecosystem · kind.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceIconTile(name = displayName, icon = iconUrl, size = 48.dp)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = AppText.headline.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${ecosystem.label} · $kindLabel",
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                )
            }
            if (state.filtersJson.isNotEmpty()) {
                TextButton(onClick = { cubit.applyFilters("") }) {
                    Text(
                        text = l10n.clearFilters,
                        style = AppText.button.copy(
                            fontSize = 13.sp,
                            color = AppColors.accent,
                        ),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when {
                state.loading || state.searching -> {
                    Box(modifier = Modifier.padding(20.dp)) {
                        SkeletonGrid()
                    }
                }
                state.failed || state.searchFailed -> {
                    BrowseMessage(
                        message = l10n.somethingWentWrong,
                        actionLabel = l10n.retry,
                        onAction = {
                            if (state.searchFailed) {
                                if (state.query.isNotEmpty()) {
                                    cubit.search(state.query)
                                } else {
                                    cubit.applyFilters(state.filtersJson)
                                }
                            } else {
                                cubit.load()
                            }
                        },
                    )
                }
                state.isSearchActive -> {
                    val results = state.searchResults ?: emptyList()
                    if (results.isEmpty()) {
                        BrowseMessage(message = l10n.noTitlesInThisList)
                    } else {
                        BrowseResultsGrid(
                            items = results,
                            loadingMore = state.loadingMore,
                            onOpenDetail = onOpenDetail,
                            onLoadMore = { cubit.loadMore() },
                        )
                    }
                }
                state.sections.isEmpty() -> {
                    BrowseMessage(message = l10n.noTitlesInThisList)
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 32.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        for (section in state.sections) {
                            if (section.items.isEmpty()) continue
                            item(key = "section-${section.title}") {
                                Text(
                                    text = section.title,
                                    style = AppText.homeShelfTitle,
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 16.dp,
                                        bottom = 10.dp,
                                    ),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(
                                        horizontal = 16.dp,
                                    ),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        section.items,
                                        key = { "${it.sourceId}-${it.url}" },
                                    ) { item ->
                                        SearchPosterCard(
                                            item = item,
                                            cellWidth = 124.dp,
                                            onOpenDetail = onOpenDetail,
                                            modifier = Modifier.width(124.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val filters = mangayomiFilters
    if (filters != null) {
        MangayomiFilterSheet(
            filters = filters,
            onDismiss = { mangayomiFilters = null },
            onApply = { selected ->
                mangayomiFilters = null
                val json = JSONArray(
                    selected.map { JSONObject(it) },
                ).toString()
                cubit.applyFilters(json)
            },
        )
    }
}

@Composable
private fun BrowseMessage(
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = AppText.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = onAction) {
                    Text(
                        text = actionLabel,
                        style = AppText.button.copy(color = AppColors.accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseResultsGrid(
    items: List<MediaItem>,
    loadingMore: Boolean,
    onOpenDetail: (MediaItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val columns = posterGridColumns()
    val cellWidth = posterGridCellWidth()
    val listState = rememberLazyListState()
    LaunchedEffect(listState, items.size) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= info.totalItemsCount - 3 && info.totalItemsCount > 0
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd) onLoadMore()
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 6.dp,
            bottom = 32.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        val rows = items.chunked(columns.coerceAtLeast(1))
        items(rows.size, key = { "browse-row-$it" }) { rowIndex ->
            val row = rows[rowIndex]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (item in row) {
                    SearchPosterCard(
                        item = item,
                        cellWidth = cellWidth,
                        onOpenDetail = onOpenDetail,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
        if (loadingMore) {
            item(key = "browse-loading-more") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = AppColors.accent,
                    )
                }
            }
        }
    }
}
