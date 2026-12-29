/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/search_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.locale.sourceOutcomeLabel
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.SearchHistory
import com.example.core.playback.SearchLayout
import com.example.core.playback.SearchPrefs
import com.example.core.playback.SearchScope
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.repository.CatalogueRepository
import com.example.core.repository.LoadedSource
import com.example.core.repository.SourceOutcome
import com.example.core.repository.SourceRepository
import com.example.core.state.ActiveSourceCubit
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.PosterCard
import com.example.core.ui.RowSkeleton
import com.example.core.ui.SkeletonGrid
import com.example.core.ui.posterGridCellWidth
import com.example.core.ui.posterGridColumns
import com.example.core.zmode.MetaFilters
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.ZModePrefs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

/** Max posters shown in a per-source section before it collapses to "See all". */
private const val SOURCE_PREVIEW_CAP = 12

/**
 * What a freshly opened Search starts filtered by.
 *
 * [MetaFilters.adult] follows Settings → Privacy rather than starting false.
 * Nothing on this screen is persisted, so defaulting it off meant someone who
 * had deliberately turned 18+ on in Settings still had to tap NSFW again on
 * every single search.
 */
fun initialSearchFilters(
    provided: MetaFilters?,
    privacyAllowsAdult: Boolean,
): MetaFilters = provided ?: MetaFilters(adult = privacyAllowsAdult)

/**
 * Dedicated search screen.
 *
 * Scope is derived, not user-chosen: Sources whenever the app itself is
 * source-driven (Z Mode off), Library (metadata catalogue) otherwise —
 * search follows whatever Home is browsing, exactly like Dart. Typing only
 * fetches lightweight suggestions; the heavy multi-source search runs on
 * Enter / search icon / suggestion tap.
 *
 * [focusSignal] is bumped by the shell each time the Search tab is selected,
 * so the embedded tab can auto-focus its field without stealing focus while
 * it sits idle.
 */
@Composable
fun SearchScreen(
    onOpenDetail: (MediaItem) -> Unit,
    onBack: () -> Unit,
    focusSignal: Int = 0,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    // Reactive to ZModePrefs.revision so a mode-bar pick (Sources vs a
    // content mode) rebuilds this with the right derived scope, recreating
    // the bloc — same pattern as Dart's ValueListenableBuilder.
    val zmodeRevision by ZModePrefs.revision.collectAsState()
    val scope = remember(zmodeRevision) {
        if (!ZModePrefs.enabled || !sl.isRegistered<MetadataRepository>()) {
            SearchScope.SOURCES
        } else {
            SearchScope.LIBRARY
        }
    }
    val repo: CatalogueRepository? = remember(scope) {
        when (scope) {
            SearchScope.LIBRARY -> sl.getOrNull<MetadataRepository>()
            SearchScope.SOURCES -> sl.getOrNull<SourceRepository>()
                ?: sl.getOrNull<CatalogueRepository>()
        }
    }
    val history = remember {
        sl.getOrNull<SearchHistory>() ?: SearchHistory()
    }
    val searchPrefs = remember {
        sl.getOrNull<SearchPrefs>() ?: SearchPrefs()
    }

    if (repo == null) {
        // Bootstrap has not registered a catalogue yet — say so plainly
        // instead of crashing on a missing registration.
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

    // The bloc caches results and its source list, so a scope change builds a
    // NEW bloc rather than swapping the repo underneath the old one.
    val bloc = remember(scope, repo) {
        SearchBloc(repo = repo, history = history, prefs = searchPrefs).also {
            // SearchStarted only fetches the idle "Top picks" strip, which the
            // metadata search no longer shows — Home already carries Trending.
            if (scope != SearchScope.LIBRARY) {
                it.add(SearchStarted)
            }
        }
    }
    DisposableEffect(bloc) {
        onDispose { bloc.close() }
    }
    val state by bloc.stateFlow.collectAsState()

    val mode = remember {
        sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
    }
    val modeSources: List<LoadedSource> = remember(repo, mode, state.queriedSources) {
        repo.loadedSources.filter { sourceIdMatchesContentMode(it.id, mode) }
    }

    var fieldValue by remember(scope) { mutableStateOf(TextFieldValue("")) }
    var metaFilters by remember(scope) {
        mutableStateOf(
            initialSearchFilters(
                provided = null,
                privacyAllowsAdult =
                    sl.getOrNull<PlaybackPrefs>()?.adultMetadata == true,
            ),
        )
    }
    var showFilterSheet by remember { mutableStateOf(false) }
    var recentRevision by remember { mutableIntStateOf(0) }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusSignal) {
        // Initial composition (pushed screen) and every shell re-selection.
        runCatching { focusRequester.requestFocus() }
    }
    BackHandler(onBack = onBack)

    fun runQuery(q: String) {
        fieldValue = TextFieldValue(
            text = q,
            selection = androidx.compose.ui.text.TextRange(q.length),
        )
        focusManager.clearFocus()
        bloc.add(SearchRunRequested(q))
        recentRevision++
    }

    fun clearQuery() {
        fieldValue = TextFieldValue("")
        bloc.add(SearchQueryChanged(""))
    }

    val filterBadge = if (scope == SearchScope.LIBRARY) {
        metaFilterActiveCount(metaFilters)
    } else {
        state.activeFilterCount
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .statusBarsPadding(),
    ) {
        // ── Search bar ────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = l10n.back,
                    tint = AppColors.textPrimary,
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.surface)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (fieldValue.text.isEmpty()) {
                        Text(
                            text = searchHintForScope(l10n, scope),
                            style = AppText.body.copy(color = AppColors.textTertiary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { next ->
                            fieldValue = next
                            bloc.add(SearchQueryChanged(next.text))
                        },
                        singleLine = true,
                        textStyle = AppText.body.copy(color = AppColors.textPrimary),
                        cursorBrush = SolidColor(AppColors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val q = fieldValue.text.trim()
                                if (q.isNotEmpty()) runQuery(q)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 13.dp)
                            .focusRequester(focusRequester),
                    )
                }
                if (fieldValue.text.isNotEmpty()) {
                    IconButton(onClick = { clearQuery() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = l10n.clear,
                            tint = AppColors.textTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Box {
                IconButton(
                    onClick = {
                        if (scope == SearchScope.LIBRARY) {
                            if (metaFiltersCanOpen(context, l10n)) {
                                showFilterSheet = true
                            }
                        } else {
                            showFilterSheet = true
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = l10n.filters,
                        tint = if (filterBadge > 0) {
                            AppColors.accent
                        } else {
                            AppColors.textSecondary
                        },
                    )
                }
                if (filterBadge > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(AppColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$filterBadge",
                            style = AppText.caption.copy(
                                fontSize = 10.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }
        }

        // Source line — what's being searched. Library scope queries the
        // metadata catalogue, not a source, so this is Sources-only.
        if (scope == SearchScope.SOURCES) {
            val activeId = sl.getOrNull<ActiveSourceCubit>()?.state ?: repo.sourceId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchFilterChip(
                    label = "${l10n.currentSource}: ${repo.displayName(activeId)}",
                    selected = state.currentSourceOnly,
                    onClick = { bloc.add(SearchScopeChanged(true)) },
                )
                SearchFilterChip(
                    label = l10n.allSources,
                    selected = !state.currentSourceOnly,
                    onClick = { bloc.add(SearchScopeChanged(false)) },
                )
            }
            // Ecosystem tabs (all-sources only): a pure view filter.
            if (!state.currentSourceOnly) {
                val tabs = remember(modeSources) {
                    ecosystemTabsFor(modeSources.map { it.id })
                }
                if (tabs.size > 2) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        items(tabs) { tab ->
                            SearchFilterChip(
                                label = if (tab == SearchEcosystem.ALL) {
                                    l10n.all
                                } else {
                                    tab.label
                                },
                                selected = state.ecosystem == tab,
                                onClick = { bloc.add(SearchEcosystemChanged(tab)) },
                            )
                        }
                    }
                }
            }
            // Per-source result pills — direct jump to one source's results.
            val chipGroups = state.sourceChipGroups
            if (chipGroups.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    item {
                        SearchFilterChip(
                            label = l10n.allSources,
                            selected = state.sourceFilter == K_ALL_SOURCES,
                            onClick = {
                                bloc.add(SearchSourceFilterChanged(K_ALL_SOURCES))
                            },
                        )
                    }
                    items(chipGroups, key = { it.sourceId }) { g ->
                        SearchFilterChip(
                            label = "${g.sourceName} · ${state.countFor(g)}",
                            selected = state.sourceFilter == g.sourceId,
                            onClick = {
                                bloc.add(SearchSourceFilterChanged(g.sourceId))
                            },
                        )
                    }
                }
            }
        } else {
            // What the catalogue is currently narrowed to, spelled out.
            ActiveMetaFilterChips(
                filters = metaFilters,
                onClear = {
                    metaFilters = MetaFilters(adult = metaFilters.adult)
                    applyMetaFilters(bloc, metaFilters)
                },
            )
        }

        HorizontalDivider(
            color = AppColors.hairline,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            when {
                // While typing (before a search runs), show the live
                // suggestion list instead of the idle/results body.
                state.status != SearchStatus.SUCCESS &&
                    state.suggestions.isNotEmpty() -> {
                    SuggestionList(
                        suggestions = state.suggestions,
                        history = history,
                        onRun = { runQuery(it) },
                        onFill = { q ->
                            fieldValue = TextFieldValue(
                                text = q,
                                selection =
                                    androidx.compose.ui.text.TextRange(q.length),
                            )
                            bloc.add(SearchQueryChanged(q))
                        },
                    )
                }
                state.status == SearchStatus.IDLE -> {
                    if (state.filteredBrowseLoading) {
                        Box(modifier = Modifier.padding(20.dp)) {
                            SkeletonGrid()
                        }
                    } else {
                        IdleView(
                            state = state,
                            scope = scope,
                            repo = repo,
                            history = history,
                            recentRevision = recentRevision,
                            onRunQuery = { runQuery(it) },
                            onHistoryChanged = { recentRevision++ },
                            onOpenDetail = onOpenDetail,
                            onClearFilteredBrowse = {
                                bloc.add(
                                    SearchSourceFiltersApplied(
                                        state.filteredBrowseSourceId,
                                        "",
                                    ),
                                )
                            },
                            onLoadMoreFilteredBrowse = {
                                bloc.add(SearchFilteredBrowseMore)
                            },
                        )
                    }
                }
                state.status == SearchStatus.LOADING -> {
                    Box(modifier = Modifier.padding(20.dp)) {
                        SkeletonGrid()
                    }
                }
                state.status == SearchStatus.ERROR -> {
                    ErrorView(
                        state = state,
                        repo = repo,
                        onRetryAll = { bloc.add(SearchRetryRequested()) },
                    )
                }
                else -> {
                    ResultsBody(
                        state = state,
                        modeSources = modeSources,
                        layout = searchPrefs.layout,
                        repo = repo,
                        onOpenDetail = onOpenDetail,
                        onSeeAllSource = { sourceId ->
                            bloc.add(SearchSourceFilterChanged(sourceId))
                        },
                        onRetrySource = { sourceId ->
                            bloc.add(SearchRetryRequested(sourceId))
                        },
                        onClearFilters = {
                            bloc.add(
                                SearchContentFilterChanged(SearchContentFilter.ALL),
                            )
                            bloc.add(SearchAudioFilterChanged(SearchAudioFilter.ANY))
                            bloc.add(SearchGenreFilterChanged(null))
                            bloc.add(
                                SearchStatusFilterChanged(SearchStatusFilter.ANY),
                            )
                        },
                    )
                }
            }
        }
    }

    if (showFilterSheet) {
        if (scope == SearchScope.LIBRARY) {
            val kind = currentMetaFilterKind()
            if (kind != null) {
                MetaFilterSheet(
                    kind = kind,
                    current = metaFilters,
                    onDismiss = { showFilterSheet = false },
                    onApply = { picked ->
                        metaFilters = picked
                        showFilterSheet = false
                        applyMetaFilters(bloc, picked)
                    },
                )
            } else {
                showFilterSheet = false
            }
        } else {
            SearchFilterSheet(
                state = state,
                mode = mode,
                modeSources = modeSources,
                onEvent = { bloc.add(it) },
                onDismiss = { showFilterSheet = false },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveMetaFilterChips(
    filters: MetaFilters,
    onClear: () -> Unit,
) {
    val l10n = appStrings()
    if (metaFilterActiveCount(filters) == 0) return
    val labels = buildList {
        addAll(filters.genres)
        filters.format?.let { add(metaFormatLabel(it)) }
        filters.status?.let { add(metaStatusLabel(it)) }
        filters.season?.let { add(metaSeasonLabel(it)) }
        filters.year?.let { add("$it") }
        filters.minScore?.let { add("$it+") }
        if (filters.sort != com.example.core.zmode.MetaSort.POPULARITY) {
            add(metaSortLabel(l10n, filters.sort))
        }
    }
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (label in labels) {
            SearchFilterChip(label = label, selected = true, onClick = {})
        }
        SearchFilterChip(
            label = l10n.clearFilters,
            selected = false,
            onClick = onClear,
        )
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<String>,
    history: SearchHistory,
    onRun: (String) -> Unit,
    onFill: (String) -> Unit,
) {
    val historySet = remember(suggestions) {
        history.recent().mapTo(mutableSetOf()) { it.lowercase(Locale.ROOT) }
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(suggestions, key = { it }) { s ->
            val fromHistory = s.lowercase(Locale.ROOT) in historySet
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onRun(s) }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (fromHistory) {
                        Icons.Rounded.History
                    } else {
                        Icons.Rounded.Search
                    },
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = s,
                    style = AppText.body.copy(color = AppColors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // Tap to fill the field without running yet (CloudStream-style).
                IconButton(onClick = { onFill(s) }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.CallMade,
                        contentDescription = null,
                        tint = AppColors.textTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleView(
    state: SearchState,
    scope: SearchScope,
    repo: CatalogueRepository,
    history: SearchHistory,
    recentRevision: Int,
    onRunQuery: (String) -> Unit,
    onHistoryChanged: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onClearFilteredBrowse: () -> Unit,
    onLoadMoreFilteredBrowse: () -> Unit,
) {
    val l10n = appStrings()
    val coroutineScope = rememberCoroutineScope()
    val recent = remember(recentRevision, state.query) { history.recent() }
    val browsing = state.hasFilteredBrowse
    val trending = if (browsing) state.filteredBrowse else state.trending
    val columns = posterGridColumns()
    val cellWidth = posterGridCellWidth()
    val listState = rememberLazyListState()

    // Infinite scroll for a filters-only browse; the bloc ignores the event
    // unless a browse is active and idle, so this costs nothing otherwise.
    LaunchedEffect(listState, browsing, state.canLoadMoreFilteredBrowse) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= info.totalItemsCount - 3 && info.totalItemsCount > 0
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && browsing && state.canLoadMoreFilteredBrowse) {
                onLoadMoreFilteredBrowse()
            }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (recent.isNotEmpty()) {
            item(key = "recent-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = l10n.recentSearches.uppercase(),
                        style = AppText.overline,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (scope == SearchScope.LIBRARY) {
                            l10n.clearAll
                        } else {
                            l10n.clear
                        },
                        style = AppText.caption.copy(color = AppColors.accent),
                        modifier = Modifier
                            .clickable {
                                coroutineScope.launch {
                                    history.clear()
                                    onHistoryChanged()
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (q in recent) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppColors.surface2)
                                .clickable { onRunQuery(q) }
                                .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = AppColors.textTertiary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = q,
                                style = AppText.body.copy(
                                    fontSize = 13.sp,
                                    color = AppColors.textPrimary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // Drop one term without clearing the lot.
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = l10n.remove,
                                tint = AppColors.textTertiary,
                                modifier = Modifier
                                    .clickable {
                                        coroutineScope.launch {
                                            history.remove(q)
                                            onHistoryChanged()
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .size(14.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                HorizontalDivider(color = AppColors.hairline)
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        if (trending.isNotEmpty()) {
            item(key = "trending-header") {
                if (browsing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = l10n.filteredSource(
                                repo.displayName(state.filteredBrowseSourceId),
                            ).uppercase(),
                            style = AppText.overline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = l10n.clear,
                            style = AppText.caption.copy(
                                color = AppColors.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier
                                .clickable { onClearFilteredBrowse() }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    Text(
                        text = l10n.topPicks.uppercase(),
                        style = AppText.overline,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            posterGridItems(
                items = trending,
                columns = columns,
                cellWidth = cellWidth,
                keyPrefix = "idle",
                onOpenDetail = onOpenDetail,
            )
            if (browsing && state.filteredBrowseLoadingMore) {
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
        } else if (recent.isEmpty()) {
            item(key = "idle-empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 64.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AppColors.textTertiary,
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = l10n.searchForSomethingToWatch,
                        style = AppText.headline,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultsBody(
    state: SearchState,
    modeSources: List<LoadedSource>,
    layout: SearchLayout,
    repo: CatalogueRepository,
    onOpenDetail: (MediaItem) -> Unit,
    onSeeAllSource: (String) -> Unit,
    onRetrySource: (String) -> Unit,
    onClearFilters: () -> Unit,
) {
    val l10n = appStrings()
    val groups = state.sortedVisibleGroups
    val columns = posterGridColumns()
    val cellWidth = posterGridCellWidth()

    // Sources still loading: queried, not landed, not responded. Driven by
    // state.queriedSources — what the bloc ACTUALLY searched.
    val landed = groups.mapTo(mutableSetOf()) { it.sourceId }
    val pending = if (state.currentSourceOnly || state.sourceFilter != K_ALL_SOURCES) {
        emptyList()
    } else {
        modeSources.filter { s ->
            s.id in state.queriedSources &&
                s.id !in landed &&
                s.id !in state.respondedSources &&
                (state.ecosystem == SearchEcosystem.ALL ||
                    ecosystemOf(s.id) == state.ecosystem)
        }
    }
    val stillLoading = pending.isNotEmpty()
    val failed = if (state.currentSourceOnly || state.sourceFilter != K_ALL_SOURCES) {
        emptyList()
    } else {
        state.failedSources.entries.filter { e ->
            state.ecosystem == SearchEcosystem.ALL ||
                ecosystemOf(e.key) == state.ecosystem
        }
    }

    if (groups.isEmpty() && !stillLoading && failed.isEmpty()) {
        NoResults(state = state, onClearFilters = onClearFilters)
        return
    }

    // A single-source view reads best as the dense flat grid rather than one
    // lonely section.
    val singleSource = state.sourceFilter != K_ALL_SOURCES ||
        (groups.size == 1 && !stillLoading)
    if (singleSource) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = 32.dp,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            posterGridItems(
                items = state.visibleResults,
                columns = columns,
                cellWidth = cellWidth,
                keyPrefix = "flat",
                onOpenDetail = onOpenDetail,
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        for (g in groups) {
            item(key = "header-${g.sourceId}") {
                SectionHeader(
                    name = g.addonName?.let { "$it · ${g.sourceName}" } ?: g.sourceName,
                    count = g.items.size,
                    onSeeAll = if (g.items.size > SOURCE_PREVIEW_CAP) {
                        { onSeeAllSource(g.sourceId) }
                    } else {
                        null
                    },
                )
            }
            if (layout == SearchLayout.HORIZONTAL) {
                item(key = "row-${g.sourceId}") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            g.items.take(SOURCE_PREVIEW_CAP),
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
            } else {
                posterGridItems(
                    items = g.items.take(SOURCE_PREVIEW_CAP),
                    columns = columns,
                    cellWidth = cellWidth,
                    keyPrefix = "group-${g.sourceId}",
                    horizontalPadding = 16.dp,
                    onOpenDetail = onOpenDetail,
                )
            }
            item(key = "gap-${g.sourceId}") {
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
        // Sources whose results haven't arrived yet.
        for (s in pending) {
            item(key = "pending-${s.id}") {
                if (layout == SearchLayout.HORIZONTAL) {
                    RowSkeleton()
                } else {
                    Column {
                        SectionHeader(name = s.name, count = 0, pending = true)
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            SkeletonGrid()
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
        // Sources that broke. Shown in place, with why, rather than just
        // going missing from the list with no explanation.
        for (f in failed) {
            item(key = "failed-${f.key}") {
                FailedSection(
                    sourceName = repo.displayName(f.key),
                    outcome = f.value,
                    onRetry = { onRetrySource(f.key) },
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(
    name: String,
    count: Int,
    pending: Boolean = false,
    onSeeAll: (() -> Unit)? = null,
) {
    val l10n = appStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = AppText.body.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (pending) {
                        AppColors.textTertiary
                    } else {
                        AppColors.textPrimary
                    },
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (pending || count > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (pending) l10n.searchingEllipsis else "$count",
                    style = AppText.caption.copy(fontSize = 11.5.sp),
                )
            }
        }
        if (onSeeAll != null) {
            Row(
                modifier = Modifier
                    .clickable { onSeeAll() }
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = l10n.seeAll,
                    style = AppText.caption.copy(
                        color = AppColors.textTertiary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    text = " ›",
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                )
            }
        }
    }
}

@Composable
private fun FailedSection(
    sourceName: String,
    outcome: SourceOutcome,
    onRetry: () -> Unit,
) {
    val l10n = appStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = outcomeIcon(outcome),
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sourceName,
                style = AppText.body.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textSecondary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sourceOutcomeLabel(l10n, outcome),
                style = AppText.caption,
            )
        }
        TextButton(onClick = onRetry) {
            Text(
                text = l10n.retry,
                style = AppText.button.copy(fontSize = 13.sp, color = AppColors.accent),
            )
        }
    }
}

/**
 * The whole search failed — nothing came back at all. Names what went wrong
 * per source instead of the old blanket "try again".
 */
@Composable
private fun ErrorView(
    state: SearchState,
    repo: CatalogueRepository,
    onRetryAll: () -> Unit,
) {
    val l10n = appStrings()
    val failed = state.failedSources.entries.toList()
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(52.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                // state.error is set for the cases that aren't a source failure
                // at all (nothing switched on to search).
                text = state.error ?: if (failed.size == 1) {
                    l10n.thatSourceCouldNotBeReached
                } else {
                    l10n.noSourceCouldBeReached
                },
                style = AppText.headline,
                textAlign = TextAlign.Center,
            )
            if (failed.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                // Capped: with a dozen sources switched on, a full list would
                // push the retry off screen.
                for (f in failed.take(4)) {
                    Text(
                        text = "${repo.displayName(f.key)} — " +
                            sourceOutcomeLabel(l10n, f.value)
                                .lowercase(Locale.ROOT),
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (failed.size > 4) {
                    Text(
                        text = l10n.andNMore(failed.size - 4),
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onRetryAll) {
                    Text(
                        text = l10n.retry,
                        style = AppText.button.copy(color = AppColors.accent),
                    )
                }
            }
        }
    }
}

/** Cleaner no-results state with the searched query echoed back. */
@Composable
private fun NoResults(
    state: SearchState,
    onClearFilters: () -> Unit,
) {
    val l10n = appStrings()
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.SearchOff,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(52.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = l10n.noResultsFor(state.query),
                style = AppText.headline,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (state.hasActiveFilter) {
                    l10n.tryClearingYourFiltersOrSearchDifferentTitle
                } else {
                    l10n.checkTheSpellingOrTryADifferentTitle
                },
                style = AppText.caption,
                textAlign = TextAlign.Center,
            )
            if (state.hasActiveFilter) {
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onClearFilters) {
                    Text(
                        text = l10n.clearFilters,
                        style = AppText.body.copy(color = AppColors.accent),
                    )
                }
            }
        }
    }
}

private fun outcomeIcon(outcome: SourceOutcome): ImageVector = when (outcome) {
    SourceOutcome.TIMEOUT -> Icons.Rounded.HourglassEmpty
    SourceOutcome.BLOCKED -> Icons.Rounded.Shield
    else -> Icons.Rounded.ErrorOutline
}

/** Poster tags for a search result (quality has its own corner badge). */
internal fun searchTagsFor(item: MediaItem): List<String> {
    val tags = ArrayList<String>()
    if ((item.dubCount ?: 0) > 0) tags.add("DUB")
    if ((item.subCount ?: 0) > 0 && tags.size < 2) tags.add("SUB")
    if (tags.isEmpty() && item.type == ProviderType.MOVIE) {
        tags.add("MOVIE")
    }
    return tags
}

@Composable
internal fun SearchPosterCard(
    item: MediaItem,
    cellWidth: Dp,
    onOpenDetail: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    PosterCard(
        title = item.englishTitle ?: item.title,
        modifier = modifier,
        logoItem = item,
        surface = CustomPosterSurface.SEARCH,
        imageUrl = item.cover,
        wideImageUrl = item.banner,
        genres = item.genres,
        isAdult = item.isAdult,
        headers = item.coverHeaders,
        tags = searchTagsFor(item),
        qualityBadge = item.quality,
        scoreBadge = item.score,
        dubBadge = item.dubBadge,
        cellWidth = cellWidth,
        onTap = { onOpenDetail(item) },
    )
}

/**
 * Poster grid rows inside a [LazyColumn] (chunked, so grids can live inside
 * the grouped-sections list without nested lazy layouts).
 */
private fun androidx.compose.foundation.lazy.LazyListScope.posterGridItems(
    items: List<MediaItem>,
    columns: Int,
    cellWidth: Dp,
    keyPrefix: String,
    horizontalPadding: Dp = 0.dp,
    onOpenDetail: (MediaItem) -> Unit,
) {
    val rows = items.chunked(columns.coerceAtLeast(1))
    items(rows.size, key = { "$keyPrefix-row-$it" }) { rowIndex ->
        val row = rows[rowIndex]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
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
}
