/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/my_list_screen_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentModeCubit
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.models.shortLabelFor
import com.example.core.playback.CategoryStore
import com.example.core.playback.HistoryEntry
import com.example.core.playback.ListCategory
import com.example.core.playback.MyListStore
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PosterCardLayout
import com.example.core.playback.WatchHistory
import com.example.core.prefs.ListSort
import com.example.core.prefs.ListSortPrefs
import com.example.core.prefs.defaultSortFor
import com.example.core.prefs.listSortDirectionLabel
import com.example.core.prefs.listSortLabel
import com.example.core.prefs.optionsFor
import com.example.core.prefs.sortLibrary
import com.example.core.profiles.kDefaultProfileId
import com.example.core.stremio.K_STREMIO_SOURCE_ID
import com.example.core.stremio.StremioLibraryBadge
import com.example.core.theme.AppColors
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.playableTrackerItem
import com.example.core.tv.TvPosterTile
import com.example.core.ui.EmptyState
import com.example.core.ui.ListStatusPickerHost
import com.example.core.ui.PrivateTrackerBadge
import com.example.core.ui.TrackerEntrySheet
import com.example.features.home.cubit.MyListCubit
import com.example.features.home.cubit.MyListEntry
import com.example.features.home.cubit.TrackerListCubit
import com.example.features.home.cubit.TrackerListStatus
import com.example.features.home.cubit.behindLabel
import com.example.features.home.tv_search.TvGlassPill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private const val TV_EDGE_DP = 20
private const val TV_PORTRAIT_COLUMNS = 6
private const val TV_WIDE_COLUMNS = 4
private const val TV_GRID_GAP_DP = 18

/**
 * TV My List screen: backdrop stage at top + source & filter pill strips +
 * 4/6-column D-pad-navigable poster grid.
 */
@Composable
fun MyListScreenTv(
    onOpenDetail: (MediaItem) -> Unit,
    onOpenSearch: (initialQuery: String) -> Unit,
    onOpenArrangeTabs: (reading: Boolean, categories: List<ListCategory>, profileId: String) -> Unit,
    modifier: Modifier = Modifier,
    initialStatus: WatchStatus? = null,
    onBack: (() -> Unit)? = null,
) {
    if (onBack != null) {
        BackHandler { onBack() }
    }

    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val reading = remember { sl.getOrNull<ContentModeCubit>()?.state?.isReading == true }
    val myListCubit = remember { sl<MyListCubit>() }
    val trackerListCubit = remember { sl.getOrNull<TrackerListCubit>() ?: TrackerListCubit() }
    val cats = remember { sl.getOrNull<CategoryStore>() }
    val myListAll by myListCubit.state.collectAsState()
    val tlState by trackerListCubit.state.collectAsState()

    val stageFocus = remember { MutableStateFlow<MediaItem?>(null) }
    var focusedIndex by remember { mutableIntStateOf(-1) }
    var sortBy by remember { mutableStateOf<ListSort?>(ListSortPrefs.sortBy) }
    var sortDesc by remember { mutableStateOf(ListSortPrefs.descending) }

    var statusFilter by remember(initialStatus) { mutableStateOf(initialStatus) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }
    var customListFilter by remember { mutableStateOf<String?>(null) }
    var pickedFilter by remember { mutableStateOf(false) }

    var editingOwnEntry by remember { mutableStateOf<MyListEntry?>(null) }
    var editingTrackerEntry by remember { mutableStateOf<MyListEntry?>(null) }

    val historyRevState = sl.getOrNull<WatchHistory>()?.revision?.collectAsState()
    val historyRev = historyRevState?.value ?: 0
    val historyLookups = remember(historyRev) {
        buildHistoryLookups(sl.getOrNull<WatchHistory>()?.all().orEmpty())
    }

    fun historyFor(item: MediaItem): HistoryEntry? =
        historyLookups.byShow["${item.sourceId}:${item.id}"]
            ?: item.malId?.let { historyLookups.byMal[it] }
            ?: historyLookups.byTitle[item.title.trim().lowercase()]

    fun progressOf(entry: MyListEntry): Int? {
        if (entry.progress != null || !tlState.isMyList) return entry.progress
        return historyFor(entry.item)?.let { episodesWatchedFrom(it) }
    }

    fun videoOnly(entries: List<MyListEntry>): List<MyListEntry> =
        entries.filter { it.item.type != ProviderType.MANGA && it.item.type != ProviderType.NOVEL }

    fun withoutDuplicates(entries: List<MyListEntry>): List<MyListEntry> {
        val out = ArrayList<MyListEntry>(entries.size)
        val slotOf = HashMap<String, Int>()
        for (e in entries) {
            val item = e.item
            val title = item.title.trim().lowercase()
            val keys = buildList {
                item.malId?.let { add("mal:$it") }
                item.anilistId?.let { add("al:$it") }
                item.tmdbId?.let { add("tmdb:$it:${item.tmdbIsTv}") }
                if (title.isNotEmpty()) add("title:${item.type.name}:$title")
            }
            var slot: Int? = null
            for (k in keys) {
                val at = slotOf[k] ?: continue
                val other = out[at].item.malId
                if (k.startsWith("title:") && other != null && item.malId != null && other != item.malId) {
                    continue
                }
                slot = at
                break
            }
            if (slot == null) {
                slot = out.size
                out.add(e)
            } else if (out[slot].status == null && e.status != null) {
                out[slot] = e
            }
            for (k in keys) slotOf.putIfAbsent(k, slot)
        }
        return out
    }

    fun sortFor(isMyList: Boolean): ListSort {
        val chosen = sortBy
        val opts = optionsFor(isMyList = isMyList)
        return if (chosen != null && chosen in opts) chosen else defaultSortFor(isMyList = isMyList)
    }

    fun openTrackerItem(stub: MediaItem) {
        val item = playableTrackerItem(stub)
        if (item != null) {
            onOpenDetail(item)
            myListCubit.reload()
        } else {
            onOpenSearch(stub.title)
        }
    }

    val isMyList = tlState.isMyList
    val baseEntries = remember(isMyList, myListAll, tlState.entries) {
        if (isMyList) withoutDuplicates(videoOnly(myListAll)) else videoOnly(tlState.entries)
    }

    val stageKeyMap = remember(baseEntries, isMyList) {
        baseEntries.associateBy(
            keySelector = {
                val item = if (isMyList) it.item else (playableTrackerItem(it.item) ?: it.item)
                item.url
            },
        )
    }
    val stageItems = remember(baseEntries, isMyList) {
        baseEntries.associateWith { e ->
            if (isMyList) e.item else (playableTrackerItem(e.item) ?: e.item)
        }
    }

    val selectedFilterId = when {
        categoryFilter != null -> "cat:$categoryFilter"
        customListFilter != null -> "list:$customListFilter"
        statusFilter != null -> "status:${statusFilter!!.key}"
        else -> "all"
    }

    val statuses = remember(baseEntries) { presentLibraryStatuses(baseEntries) }
    val customLists = remember(isMyList, baseEntries, tlState.customListNames) {
        if (isMyList) emptyList() else {
            val s = LinkedHashSet(tlState.customListNames)
            for (e in baseEntries) s.addAll(e.customLists)
            s.sortedWith(String.CASE_INSENSITIVE_ORDER)
        }
    }
    val categories = remember(isMyList, cats?.revision?.collectAsState()?.value) {
        if (isMyList) cats?.all().orEmpty() else emptyList()
    }
    val rawTabIds = remember(statuses, categories) {
        buildList {
            add("all")
            for (st in statuses) add("status:${st.key}")
            for (c in categories) add("cat:${c.id}")
        }
    }
    val orderedIds = remember(isMyList, rawTabIds) {
        if (isMyList) {
            orderLibraryTabs(rawTabIds, { it }, profileId = cats?.profileId ?: kDefaultProfileId)
        } else {
            rawTabIds
        }
    }
    val activeFilterId = if (isMyList && !pickedFilter && initialStatus == null) {
        orderedIds.firstOrNull() ?: "all"
    } else {
        selectedFilterId
    }

    val activeStatusFilter = if (activeFilterId.startsWith("status:")) {
        WatchStatus.entries.firstOrNull { it.key == activeFilterId.removePrefix("status:") }
    } else null
    val activeCategoryId = if (activeFilterId.startsWith("cat:")) activeFilterId.removePrefix("cat:") else null

    val shown = remember(baseEntries, activeStatusFilter, customListFilter, activeCategoryId, sortBy, sortDesc, isMyList) {
        sortLibrary(
            filterLibraryEntries(
                entries = baseEntries,
                status = activeStatusFilter,
                customList = customListFilter,
                inCategory = activeCategoryId?.let { id -> { e -> cats?.isIn(e.item, id) == true } },
            ),
            by = sortFor(isMyList),
            desc = sortDesc,
        )
    }

    val firstShown = remember(shown, stageItems) { shown.firstOrNull()?.let { stageItems[it] } }
    if (stageFocus.value == null && firstShown != null) {
        stageFocus.value = firstShown
    }

    val wide = sl.getOrNull<PlaybackPrefs>()?.posterCardLayout == PosterCardLayout.WIDE
    val columns = if (wide) TV_WIDE_COLUMNS else TV_PORTRAIT_COLUMNS

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("my_list_screen_tv"),
        containerColor = AppColors.bg,
    ) { _ ->
        TvBackdropStage(
            focused = stageFocus,
            fallback = firstShown,
            active = true,
            metaOf = { null },
            infoBuilder = { item, logo ->
                val entry = stageKeyMap[item.url]
                if (entry != null) {
                    MyListTvStageInfo(
                        entry = entry,
                        logoUrl = logo,
                        lookupItem = { item },
                        reading = reading,
                        lastWatched = if (isMyList) historyFor(entry.item) else null,
                    )
                }
            },
            header = {
                Box(
                    contentAlignment = Alignment.TopEnd,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, start = 20.dp, end = 16.dp),
                ) {
                    TvSourceChipsRow(
                        isMyList = isMyList,
                        currentTracker = tlState.tracker,
                        autofocusMyList = isMyList && baseEntries.isEmpty(),
                        onSelectMyList = {
                            trackerListCubit.selectMyList()
                            scope.launch { sl.getOrNull<MyListStore>()?.pullFromCloud() }
                        },
                        onSelectTracker = { trackerListCubit.selectTracker(it) },
                    )
                }
            },
            rows = {
                when {
                    !isMyList && tlState.status == TrackerListStatus.LOADING -> {
                        Box(
                            contentAlignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().padding(top = 48.dp),
                        ) {
                            CircularProgressIndicator(color = AppColors.accent)
                        }
                    }
                    !isMyList && tlState.status == TrackerListStatus.ERROR -> {
                        EmptyState(
                            icon = Icons.Rounded.CloudOff,
                            message = l10n.couldnTLoadTryAgainFromSettings,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    baseEntries.isEmpty() -> {
                        EmptyState(
                            icon = Icons.Outlined.BookmarkBorder,
                            message = if (isMyList) l10n.titlesYouAddAppearHere else l10n.noTitlesInThisList,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    else -> {
                        val counts = remember(baseEntries) {
                            val m = HashMap<String, Int>()
                            m["all"] = baseEntries.size
                            for (e in baseEntries) {
                                e.status?.let { st ->
                                    val key = "status:${st.key}"
                                    m[key] = (m[key] ?: 0) + 1
                                }
                            }
                            m
                        }
                        val shuffleCandidates = if (isMyList) shown else shown.filter { playableTrackerItem(it.item) != null }
                        val sortCurrent = sortFor(isMyList)
                        val sortLabel = "${listSortLabel(sortCurrent)} · ${listSortDirectionLabel(sortCurrent, sortDesc)}"

                        Column(modifier = Modifier.fillMaxSize()) {
                            TvFilterChipsRow(
                                statuses = statuses,
                                counts = counts,
                                customLists = customLists,
                                categories = categories,
                                tabIds = orderedIds,
                                selectedId = activeFilterId,
                                sortLabel = sortLabel,
                                reading = reading,
                                autofocusAll = shown.isEmpty(),
                                onSelect = { id ->
                                    statusFilter = null
                                    customListFilter = null
                                    categoryFilter = null
                                    pickedFilter = true
                                    when {
                                        id.startsWith("status:") -> {
                                            statusFilter = WatchStatus.entries.firstOrNull { it.key == id.removePrefix("status:") }
                                        }
                                        id.startsWith("cat:") -> categoryFilter = id.removePrefix("cat:")
                                        id.startsWith("list:") -> customListFilter = id.removePrefix("list:")
                                    }
                                },
                                onCycleSort = {
                                    val opts = optionsFor(isMyList)
                                    val next = opts[(opts.indexOf(sortCurrent) + 1) % opts.size]
                                    sortBy = next
                                    ListSortPrefs.save(next, sortDesc)
                                },
                                onToggleSortDir = {
                                    sortDesc = !sortDesc
                                    ListSortPrefs.save(sortCurrent, sortDesc)
                                },
                                onArrange = if (isMyList) {
                                    { onOpenArrangeTabs(reading, categories, cats?.profileId ?: kDefaultProfileId) }
                                } else null,
                                onShuffle = if (shuffleCandidates.isEmpty()) null else {
                                    {
                                        val picked = pickRandomLibraryEntry(shuffleCandidates)
                                        if (picked != null) {
                                            if (isMyList) {
                                                onOpenDetail(picked.item)
                                                myListCubit.reload()
                                            } else {
                                                openTrackerItem(picked.item)
                                            }
                                        }
                                    }
                                },
                            )

                            if (shown.isEmpty()) {
                                EmptyState(
                                    icon = Icons.Rounded.FilterListOff,
                                    message = l10n.noTitlesInThisList,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(columns),
                                    contentPadding = PaddingValues(start = TV_EDGE_DP.dp, top = 26.dp, end = TV_EDGE_DP.dp, bottom = 32.dp),
                                    horizontalArrangement = Arrangement.spacedBy(TV_GRID_GAP_DP.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                ) {
                                    itemsIndexed(
                                        items = shown,
                                        key = { _, e -> "${e.item.sourceId}:${e.item.id}" },
                                    ) { index, entry ->
                                        val prog = progressOf(entry)
                                        val unit = if (entry.item.type == ProviderType.MANGA || entry.item.type == ProviderType.NOVEL) "Ch" else "EP"
                                        Box(
                                            modifier = Modifier.onFocusChanged { state ->
                                                if (state.isFocused || state.hasFocus) {
                                                    focusedIndex = index
                                                    stageFocus.value = stageItems[entry] ?: entry.item
                                                } else if (focusedIndex == index) {
                                                    focusedIndex = -1
                                                }
                                            },
                                        ) {
                                            TvPosterTile(
                                                autofocus = index == 0,
                                                title = entry.item.title,
                                                logoItem = entry.item,
                                                topLeftBadge = behindLabel(entry, l10n.comingSoonShort),
                                                topRightBadge = when {
                                                    entry.item.sourceId == K_STREMIO_SOURCE_ID -> {
                                                        { StremioLibraryBadge() }
                                                    }
                                                    entry.isPrivate -> {
                                                        { PrivateTrackerBadge() }
                                                    }
                                                    else -> null
                                                },
                                                imageUrl = entry.item.cover,
                                                wideImageUrl = entry.item.banner,
                                                headers = entry.item.coverHeaders,
                                                genres = entry.item.genres,
                                                isAdult = entry.item.isAdult,
                                                scoreBadge = entry.item.score,
                                                progressBadge = prog?.let { "$unit $it" },
                                                onTap = {
                                                    if (isMyList) {
                                                        onOpenDetail(entry.item)
                                                        myListCubit.reload()
                                                    } else {
                                                        openTrackerItem(entry.item)
                                                    }
                                                },
                                                onLongPress = {
                                                    if (isMyList) editingOwnEntry = entry else editingTrackerEntry = entry
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }

    val ownEdit = editingOwnEntry
    if (ownEdit != null) {
        ListStatusPickerHost(
            item = ownEdit.item,
            malId = ownEdit.item.malId,
            tmdbId = ownEdit.item.tmdbId,
            tmdbIsTv = ownEdit.item.tmdbIsTv,
            imdbId = ownEdit.item.imdbId,
            onDismiss = { editingOwnEntry = null },
            onChanged = { myListCubit.reload() },
        )
    }

    val trEdit = editingTrackerEntry
    val tracker = tlState.tracker
    if (trEdit != null && tracker != null) {
        TrackerEntrySheet(
            tracker = tracker,
            item = trEdit.item,
            status = trEdit.status,
            progress = trEdit.progress,
            score = trEdit.score,
            tmdbIsTv = trEdit.tmdbIsTv,
            customLists = trEdit.customLists,
            isPrivate = trEdit.isPrivate,
            onFind = {
                editingTrackerEntry = null
                openTrackerItem(trEdit.item)
            },
            onChanged = { scope.launch { trackerListCubit.refresh() } },
            onDismiss = { editingTrackerEntry = null },
        )
    }
}

private data class HistoryLookups(
    val byShow: Map<String, HistoryEntry>,
    val byMal: Map<Int, HistoryEntry>,
    val byTitle: Map<String, HistoryEntry>,
)

private fun buildHistoryLookups(entries: List<HistoryEntry>): HistoryLookups {
    val byShow = HashMap<String, HistoryEntry>()
    val byMal = HashMap<Int, HistoryEntry>()
    val byTitle = HashMap<String, HistoryEntry>()
    for (h in entries) {
        byShow.putIfAbsent("${h.sourceId}:${h.showId}", h)
        h.malId?.let { byMal.putIfAbsent(it, h) }
        val t = h.showTitle.trim().lowercase()
        if (t.isNotEmpty()) byTitle.putIfAbsent(t, h)
    }
    return HistoryLookups(byShow, byMal, byTitle)
}

@Composable
private fun TvSourceChipsRow(
    isMyList: Boolean,
    currentTracker: com.example.core.tracker.Tracker?,
    autofocusMyList: Boolean,
    onSelectMyList: () -> Unit,
    onSelectTracker: (com.example.core.tracker.Tracker) -> Unit,
) {
    val l10n = appStrings()
    val hub = sl.getOrNull<TrackerHub>() ?: return
    val mode = sl.getOrNull<ContentModeCubit>()?.state ?: return
    val connected = hub.connectedForMode(mode)
    if (connected.isEmpty()) return

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        TvGlassPill(
            label = l10n.myList,
            autofocus = autofocusMyList,
            height = 28.dp,
            fontSize = 13.sp,
            selected = isMyList,
            onTap = onSelectMyList,
        )
        for (t in connected) {
            TvGlassPill(
                label = if (t.displayName == "MyAnimeList") "MAL" else t.displayName,
                height = 28.dp,
                fontSize = 13.sp,
                selected = currentTracker === t,
                onTap = { onSelectTracker(t) },
            )
        }
    }
}

@Composable
private fun TvFilterChipsRow(
    statuses: List<WatchStatus>,
    counts: Map<String, Int>,
    customLists: List<String>,
    categories: List<ListCategory>,
    tabIds: List<String>,
    selectedId: String,
    sortLabel: String,
    reading: Boolean,
    autofocusAll: Boolean,
    onSelect: (String) -> Unit,
    onCycleSort: () -> Unit,
    onToggleSortDir: () -> Unit,
    onArrange: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
) {
    val l10n = appStrings()
    val labels = buildMap {
        put("all", l10n.all)
        for (st in statuses) put("status:${st.key}", shortLabelFor(st, reading = reading))
        for (c in categories) put("cat:${c.id}", c.name)
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = TV_EDGE_DP.dp, end = 16.dp),
    ) {
        tabIds.forEachIndexed { idx, id ->
            TvGlassPill(
                label = labels[id] ?: id,
                badge = counts[id],
                selected = selectedId == id,
                autofocus = idx == 0 && autofocusAll,
                onTap = { onSelect(id) },
            )
        }
        for (name in customLists) {
            val id = "list:$name"
            TvGlassPill(
                label = name,
                selected = selectedId == id,
                onTap = { onSelect(id) },
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        TvGlassPill(
            icon = Icons.Rounded.Sort,
            label = sortLabel,
            onTap = onCycleSort,
            onLongPress = onToggleSortDir,
        )
        if (onArrange != null) {
            TvGlassPill(
                icon = Icons.Rounded.SwapHoriz,
                label = "Arrange tabs",
                onTap = onArrange,
            )
        }
        if (onShuffle != null) {
            TvGlassPill(
                icon = Icons.Rounded.Shuffle,
                label = l10n.shuffle,
                onTap = onShuffle,
            )
        }
    }
}
