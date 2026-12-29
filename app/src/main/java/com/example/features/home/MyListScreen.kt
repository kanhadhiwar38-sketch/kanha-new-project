/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/my_list_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.anilist.AniListService
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.models.shortLabelFor
import com.example.core.playback.CategoryStore
import com.example.core.playback.ListCategory
import com.example.core.playback.MyListStore
import com.example.core.playback.SeriesGroup
import com.example.core.prefs.ListSort
import com.example.core.prefs.ListSortPrefs
import com.example.core.prefs.defaultSortFor
import com.example.core.prefs.optionsFor
import com.example.core.prefs.sortLibrary
import com.example.core.profiles.kDefaultProfileId
import com.example.core.stremio.K_STREMIO_SOURCE_ID
import com.example.core.stremio.StremioLibraryBadge
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerSwitchPrefs
import com.example.core.tracker.playableTrackerItem
import com.example.core.ui.AnimationPrefs
import com.example.core.ui.CreateAniListListDialog
import com.example.core.ui.DisintegratingPoster
import com.example.core.ui.EmptyState
import com.example.core.ui.FloatingGlassTopScrim
import com.example.core.ui.GlassPrefs
import com.example.core.ui.GlobalMessenger
import com.example.core.ui.ListStatusPickerHost
import com.example.core.ui.PlacementSlide
import com.example.core.ui.PosterCard
import com.example.core.ui.PrimaryButton
import com.example.core.ui.PrivateTrackerBadge
import com.example.core.ui.RevealItem
import com.example.core.ui.SeriesStackedCover
import com.example.core.ui.TrackerEntrySheet
import com.example.core.ui.libraryKeyVisible
import com.example.core.ui.posterGridCellWidth
import com.example.core.ui.posterGridColumns
import com.example.core.zmode.PreferredProvider
import com.example.features.auth.AuthCubit
import com.example.features.home.cubit.MyListCubit
import com.example.features.home.cubit.MyListEntry
import com.example.features.home.cubit.SeriesCardEntry
import com.example.features.home.cubit.TrackerListCubit
import com.example.features.home.cubit.TrackerListStatus
import com.example.features.home.cubit.behindLabel
import kotlinx.coroutines.launch

private const val STACKED_COVER_SCALE = 0.86f

/**
 * Empty-state message for My List's per-status/type filter turning up nothing.
 */
fun myListFilteredEmptyMessage(l10n: AppStrings, mode: ContentMode): String = when (mode) {
    ContentMode.ANIME -> l10n.nothingHereInThisFilter
    ContentMode.MANGA -> l10n.noMangaHereInThisFilter
    ContentMode.NOVEL -> l10n.noNovelsHereInThisFilter
}

/**
 * Empty-state message for a genuinely empty My List.
 */
fun myListEmptyMessage(l10n: AppStrings, mode: ContentMode): String = when (mode) {
    ContentMode.ANIME -> l10n.titlesYouAddAppearHere
    ContentMode.MANGA -> l10n.mangaYouAddAppearHere
    ContentMode.NOVEL -> l10n.novelsYouAddAppearHere
}

/**
 * Library & synced tracker lists screen for Phone and Tablet.
 * Automatically delegates to [MyListScreenTv] when running on Android TV.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyListScreen(
    onOpenDetail: (item: MediaItem, prefer: PreferredProvider?) -> Unit,
    onOpenSearch: (initialQuery: String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenSeries: (group: SeriesGroup, members: List<MediaItem>) -> Unit,
    onOpenArrangeTabs: (reading: Boolean, categories: List<ListCategory>, profileId: String) -> Unit,
    modifier: Modifier = Modifier,
    pinnedTracker: Tracker? = null,
    initialStatus: WatchStatus? = null,
    pinnedKind: ContentMode? = null,
    onBack: (() -> Unit)? = null,
) {
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    if (isTv) {
        MyListScreenTv(
            initialStatus = initialStatus,
            onOpenDetail = { item -> onOpenDetail(item, null) },
            onOpenSearch = onOpenSearch,
            onOpenArrangeTabs = onOpenArrangeTabs,
            onBack = onBack,
            modifier = modifier,
        )
        return
    }

    if (onBack != null) {
        BackHandler { onBack() }
    }

    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val myListCubit = remember { sl<MyListCubit>() }
    val trackerListCubit = remember {
        sl.getOrNull<TrackerListCubit>() ?: TrackerListCubit(pinnedKind = pinnedKind)
    }
    val cats = remember { sl.getOrNull<CategoryStore>() }
    val myListEntries by myListCubit.state.collectAsState()
    val tlState by trackerListCubit.state.collectAsState()
    val catRevState = cats?.revision?.collectAsState()
    val catRev = catRevState?.value ?: 0
    val categoryCounts = remember(cats) { cats?.let { LibraryCategoryCounts(it) } }

    var statusFilter by remember(initialStatus) { mutableStateOf(initialStatus) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }
    var customListFilter by remember { mutableStateOf<String?>(null) }
    var pickedTab by remember { mutableStateOf(false) }

    var sortBy by remember { mutableStateOf<ListSort?>(ListSortPrefs.sortBy) }
    var sortDesc by remember { mutableStateOf(ListSortPrefs.descending) }
    var kind by remember { mutableStateOf(sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME) }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var userPickedTracker by remember { mutableStateOf(false) }
    var restoreScheduled by remember { mutableStateOf(false) }
    var showTrackerSwitch by remember { mutableStateOf(false) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var manageCategoryTarget by remember { mutableStateOf<ListCategory?>(null) }
    var newAniListTracker by remember { mutableStateOf<AniListService?>(null) }
    var editingMyListEntry by remember { mutableStateOf<MyListEntry?>(null) }
    var editingTrackerEntry by remember { mutableStateOf<MyListEntry?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val exiting = remember { mutableStateMapOf<String, Boolean>() }
    val gone = remember { mutableStateMapOf<String, Boolean>() }
    val pendingCommits = remember { mutableStateMapOf<String, suspend () -> Unit>() }

    fun entryKey(e: MyListEntry): String = "${e.item.sourceId}::${e.item.id}"

    fun sortFor(isMyList: Boolean): ListSort {
        val chosen = sortBy
        val opts = optionsFor(isMyList = isMyList)
        return if (chosen != null && chosen in opts) chosen else defaultSortFor(isMyList = isMyList)
    }

    fun selectedKind(): ContentMode = libraryKindForTracker(
        tracker = tlState.tracker,
        preferred = if (pinnedTracker == null) kind else (pinnedKind ?: sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME),
    )

    fun providerOf(t: Tracker?): PreferredProvider? = when (t?.displayName) {
        "AniList" -> PreferredProvider.ANILIST
        "MyAnimeList" -> PreferredProvider.MAL
        "Simkl" -> PreferredProvider.SIMKL
        else -> null
    }

    fun openItem(item: MediaItem, prefer: PreferredProvider? = null) {
        onOpenDetail(item, prefer)
        myListCubit.reload()
    }

    fun openTrackerItem(stub: MediaItem) {
        val t = tlState.tracker
        val playable = playableTrackerItem(stub, savedFrom = t?.displayName)
        if (playable != null) {
            openItem(playable, prefer = providerOf(t))
        } else {
            onOpenSearch(stub.title)
        }
    }

    suspend fun commitExiting(key: String) {
        val commit = pendingCommits[key] ?: return
        exiting.remove(key)
        gone[key] = true
        try {
            commit()
        } catch (e: Throwable) {
            gone.remove(key)
            pendingCommits.remove(key)
            GlobalMessenger.showGlobalSnack(l10n.removeFailed(e.toString()))
            return
        }
        pendingCommits.remove(key)
    }

    suspend fun animatedRemove(entry: MyListEntry, commit: suspend () -> Unit) {
        val key = entryKey(entry)
        if (exiting[key] == true) {
            commit()
            return
        }
        exiting[key] = true
        pendingCommits[key] = commit
    }

    // Restore pinned tracker or last picked tracker once
    LaunchedEffect(pinnedTracker) {
        if (pinnedTracker != null) {
            trackerListCubit.selectTracker(pinnedTracker)
        } else if (!userPickedTracker && !restoreScheduled) {
            restoreScheduled = true
            val saved = TrackerSwitchPrefs.lastTracker()
            if (saved != null && trackerListCubit.state.value.isMyList) {
                val match = sl.getOrNull<TrackerHub>()?.connected?.firstOrNull { it.displayName == saved }
                if (match != null) {
                    trackerListCubit.selectTracker(match, kind = libraryKindForTracker(match, kind))
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    sl.getOrNull<MyListStore>()?.pullFromCloud()
                    trackerListCubit.refresh()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val remaining = pendingCommits.values.toList()
            pendingCommits.clear()
            exiting.clear()
            if (remaining.isNotEmpty()) {
                scope.launch {
                    for (c in remaining) runCatching { c() }
                }
            }
        }
    }

    val mode = selectedKind()
    val isMyList = tlState.isMyList
    val rawEntries = if (isMyList) myListEntries else tlState.entries
    val visibleEntries = remember(rawEntries, gone.keys.toSet(), pendingCommits.keys.toSet()) {
        val goneKeys = gone.keys.toList()
        for (k in goneKeys) {
            if (libraryKeyVisible(
                    commitInFlight = pendingCommits.containsKey(k),
                    presentInStore = rawEntries.any { entryKey(it) == k },
                )
            ) {
                gone.remove(k)
            }
        }
        if (gone.isEmpty()) rawEntries else rawEntries.filter { !gone.containsKey(entryKey(it)) }
    }

    val modeEntries = remember(visibleEntries, mode) {
        visibleEntries.filter { mode.matchesProvider(it.item.type) }
    }
    val presentStatuses = remember(modeEntries) { presentLibraryStatuses(modeEntries) }
    val categoryCountsMap = remember(isMyList, visibleEntries, mode, catRev) {
        if (isMyList) categoryCounts?.forEntries(visibleEntries, mode).orEmpty() else emptyMap()
    }

    val customLists = remember(tlState.customListNames, modeEntries) {
        val set = LinkedHashSet<String>(tlState.customListNames)
        for (e in modeEntries) set.addAll(e.customLists)
        set.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    fun categoryFitsKind(c: ListCategory): Boolean {
        if (cats == null) return false
        if (categoryFilter == c.id) return true
        val madeIn = c.kind
        if (madeIn != null) return madeIn == kind.name
        if ((categoryCountsMap[c.id] ?: 0) > 0) return true
        return (categoryCounts?.total(c.id) ?: 0) == 0
    }

    val builtViews = remember(modeEntries, presentStatuses, isMyList, catRev, categoryCountsMap, customLists, mode) {
        buildList {
            add(LibraryTab(id = "all", label = l10n.all, count = modeEntries.size, test = { true }))
            for (st in presentStatuses) {
                add(
                    LibraryTab(
                        id = "status:${st.key}",
                        label = shortLabelFor(st, reading = mode.isReading),
                        count = modeEntries.count { it.status == st },
                        test = { it.status == st },
                    ),
                )
            }
            if (isMyList && cats != null) {
                for (c in cats.all().filter(::categoryFitsKind)) {
                    add(
                        LibraryTab(
                            id = "cat:${c.id}",
                            label = c.name,
                            count = categoryCountsMap[c.id] ?: 0,
                            test = { cats.isIn(it.item, c.id) },
                            onLongPress = { manageCategoryTarget = c },
                        ),
                    )
                }
            }
            if (!isMyList) {
                for (name in customLists) {
                    add(
                        LibraryTab(
                            id = "list:$name",
                            label = name,
                            count = modeEntries.count { name in it.customLists },
                            test = { name in it.customLists },
                        ),
                    )
                }
            }
        }
    }

    val views = remember(builtViews, isMyList, catRev) {
        if (isMyList) {
            orderLibraryTabs(
                tabs = builtViews,
                idOf = { it.id },
                profileId = cats?.profileId ?: kDefaultProfileId,
            )
        } else {
            builtViews
        }
    }

    val currentSelectedId = when {
        categoryFilter != null -> "cat:$categoryFilter"
        customListFilter != null -> "list:$customListFilter"
        statusFilter != null -> "status:${statusFilter!!.key}"
        else -> "all"
    }
    val selectedId = if (pickedTab || initialStatus != null || !isMyList) {
        currentSelectedId
    } else {
        views.firstOrNull()?.id ?: "all"
    }
    val selectedView = views.firstOrNull { it.id == selectedId } ?: views.first()

    fun matchesQuery(e: MyListEntry): Boolean {
        if (query.isEmpty()) return true
        val q = query.lowercase()
        return e.item.title.lowercase().contains(q) ||
            (e.item.englishTitle?.lowercase()?.contains(q) == true)
    }

    val shuffleCandidates = remember(modeEntries, selectedView, query, isMyList) {
        modeEntries.filter { entry ->
            selectedView.test(entry) &&
                matchesQuery(entry) &&
                (isMyList || playableTrackerItem(entry.item) != null)
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val columns = posterGridColumns()
    val cellW = posterGridCellWidth()
    val fadeRemovalsRev by AnimationPrefs.revision.collectAsState()

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("my_list_screen"),
        containerColor = AppColors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            MyListHeader(
                pinnedTracker = pinnedTracker,
                activeTracker = tlState.tracker,
                selectedKind = mode,
                scrollOffsetPx = 0f,
                searching = searching,
                query = query,
                isMyList = isMyList,
                activeSort = sortFor(isMyList),
                sortDesc = sortDesc,
                shuffleAvailable = shuffleCandidates.isNotEmpty(),
                onToggleSearch = {
                    searching = !searching
                    if (!searching) query = ""
                },
                onShuffle = {
                    val pick = pickRandomLibraryEntry(shuffleCandidates)
                    if (pick != null) {
                        if (isMyList) openItem(pick.item) else openTrackerItem(pick.item)
                    }
                },
                onArrangeTabs = {
                    val filteredCats = cats?.all()?.filter(::categoryFitsKind).orEmpty()
                    onOpenArrangeTabs(mode.isReading, filteredCats, cats?.profileId ?: kDefaultProfileId)
                    refreshTick++
                },
                onSelectSort = { action ->
                    val active = sortFor(isMyList)
                    if (action == active) {
                        sortDesc = !sortDesc
                    } else {
                        sortBy = action
                        sortDesc = action != ListSort.TITLE
                    }
                    ListSortPrefs.save(sortFor(isMyList), sortDesc)
                },
                onOpenTrackerSwitch = { showTrackerSwitch = true },
            )

            if (searching) {
                MyListSearchField(
                    query = query,
                    onQueryChange = { query = it },
                )
            }

            if (pinnedKind == null) {
                val kinds = libraryKindsForTracker(tlState.tracker)
                MyListKindTabs(
                    kinds = kinds,
                    selected = mode,
                    onSelect = { nextKind ->
                        if (mode.isReading != nextKind.isReading) customListFilter = null
                        kind = nextKind
                        val catId = categoryFilter
                        if (catId != null) {
                            val made = cats?.all()?.firstOrNull { it.id == catId }?.kind
                            if (made != null && made != nextKind.name) categoryFilter = null
                        }
                        trackerListCubit.selectKind(nextKind)
                    },
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = {
                        refreshing = true
                        scope.launch {
                            try {
                                if (isMyList) {
                                    sl.getOrNull<MyListStore>()?.pullFromCloud()
                                } else {
                                    trackerListCubit.refresh()
                                }
                            } finally {
                                refreshing = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        !isMyList && tlState.status == TrackerListStatus.LOADING -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = AppColors.accent)
                            }
                        }
                        !isMyList && tlState.status == TrackerListStatus.ERROR -> {
                            EmptyState(
                                icon = Icons.Rounded.CloudOff,
                                message = l10n.couldnTLoadPullToRefresh,
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                            )
                        }
                        rawEntries.isEmpty() -> {
                            if (isMyList) {
                                MyListEmptyState(
                                    mode = mode,
                                    onOpenLogin = onOpenLogin,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                EmptyState(
                                    icon = Icons.Outlined.BookmarkBorder,
                                    message = l10n.noTitlesInThisList,
                                    modifier = Modifier.fillMaxSize().padding(24.dp),
                                )
                            }
                        }
                        else -> {
                            val activeTracker = tlState.tracker
                            val onAddTab: (() -> Unit)? = if (isMyList) {
                                if (cats != null) {
                                    { showNewCategoryDialog = true }
                                } else null
                            } else if (activeTracker is AniListService) {
                                { newAniListTracker = activeTracker }
                            } else null

                            LibraryTabs(
                                tabs = views,
                                selectedId = selectedId,
                                onSelected = { id ->
                                    pickedTab = true
                                    statusFilter = null
                                    categoryFilter = null
                                    customListFilter = null
                                    when {
                                        id.startsWith("status:") -> {
                                            val name = id.removePrefix("status:")
                                            statusFilter = WatchStatus.entries.firstOrNull { it.key == name }
                                        }
                                        id.startsWith("cat:") -> categoryFilter = id.removePrefix("cat:")
                                        id.startsWith("list:") -> customListFilter = id.removePrefix("list:")
                                    }
                                },
                                onAdd = onAddTab,
                                bodyFor = { view ->
                                val filtered = modeEntries.filter { view.test(it) && matchesQuery(it) }
                                val shown = sortLibrary(filtered, sortFor(isMyList), sortDesc)
                                if (shown.isEmpty()) {
                                    EmptyState(
                                        icon = Icons.Rounded.FilterListOff,
                                        message = myListFilteredEmptyMessage(l10n, mode),
                                        modifier = Modifier.fillMaxSize().padding(24.dp),
                                    )
                                } else {
                                    val gridState = rememberLazyGridState()
                                    val fadeRemovals = remember(fadeRemovalsRev) { AnimationPrefs.fadeListRemovals }
                                    AnimatedLibraryGrid(
                                        items = shown,
                                        columns = columns,
                                        keyOf = ::entryKey,
                                        state = gridState,
                                        contentPadding = PaddingValues(
                                            start = 16.dp,
                                            top = 4.dp,
                                            end = 16.dp,
                                            bottom = navBottom + 24.dp,
                                        ),
                                        horizontalSpacing = 12.dp,
                                        verticalSpacing = 16.dp,
                                    ) { index, entry, slide ->
                                        val key = entryKey(entry)
                                        val isExiting = exiting[key] == true
                                        val stacked = entry is SeriesCardEntry && entry.memberItems.size > 1
                                        val effectiveCellW = if (stacked) cellW * STACKED_COVER_SCALE else cellW
                                        val unit = if (entry.item.type == ProviderType.MANGA || entry.item.type == ProviderType.NOVEL) "Ch" else "EP"
                                        val card: @Composable () -> Unit = {
                                            PosterCard(
                                                title = entry.item.title,
                                                logoItem = entry.item,
                                                topLeftBadge = behindLabel(entry, l10n.comingSoonShort),
                                                topRightBadge = when {
                                                    entry is SeriesCardEntry -> null
                                                    isMyList && entry.item.sourceId == K_STREMIO_SOURCE_ID -> {
                                                        { StremioLibraryBadge() }
                                                    }
                                                    entry.isPrivate -> {
                                                        { PrivateTrackerBadge() }
                                                    }
                                                    else -> null
                                                },
                                                imageUrl = entry.item.cover,
                                                wideImageUrl = entry.item.banner,
                                                genres = entry.item.genres,
                                                isAdult = entry.item.isAdult,
                                                progressBadge = entry.progress?.let { "$unit $it" },
                                                headers = entry.item.coverHeaders,
                                                cellWidth = effectiveCellW,
                                                onTap = {
                                                    if (entry is SeriesCardEntry) {
                                                        onOpenSeries(entry.group, entry.memberItems)
                                                    } else if (isMyList) {
                                                        openItem(entry.item)
                                                    } else {
                                                        openTrackerItem(entry.item)
                                                    }
                                                },
                                                onLongPress = {
                                                    if (isMyList) {
                                                        editingMyListEntry = entry
                                                    } else {
                                                        editingTrackerEntry = entry
                                                    }
                                                },
                                            )
                                        }
                                        RevealItem(index = index) {
                                            PlacementSlide(from = slide.from, onDone = slide.unplace) {
                                                DisintegratingPoster(
                                                    disintegrating = isExiting,
                                                    fade = fadeRemovals,
                                                    onDisintegrated = { scope.launch { commitExiting(key) } },
                                                ) {
                                                    if (stacked && entry is SeriesCardEntry) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier.scale(STACKED_COVER_SCALE),
                                                        ) {
                                                            SeriesStackedCover(covers = entry.memberItems) {
                                                                card()
                                                            }
                                                        }
                                                    } else {
                                                        card()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }

                if (GlassPrefs.glass) {
                    FloatingGlassTopScrim(
                        scrollProgress = 0.4f,
                        height = 18.dp,
                        featherOnly = true,
                        color = AppColors.bg,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }

    // Popups & Modal Sheets
    if (showTrackerSwitch) {
        val hub = sl.getOrNull<TrackerHub>()
        val auth = sl.getOrNull<AuthCubit>()?.state?.collectAsState()?.value
        val connected = hub?.connected.orEmpty()
        TrackerSwitchPopup(
            current = tlState.tracker,
            trackers = connected,
            ownAvatarUrl = auth?.avatarUrl,
            ownName = auth?.displayName,
            onPick = { picked ->
                userPickedTracker = true
                if (picked == null) {
                    trackerListCubit.selectMyList()
                } else {
                    trackerListCubit.selectTracker(picked, kind = libraryKindForTracker(picked, kind))
                }
                TrackerSwitchPrefs.saveLastTracker(picked?.displayName)
            },
            onDismiss = { showTrackerSwitch = false },
        )
    }

    if (showNewCategoryDialog && cats != null) {
        CreateCategoryDialog(
            onDismiss = { showNewCategoryDialog = false },
            onCreate = { raw ->
                showNewCategoryDialog = false
                val made = cats.create(raw, kind = kind.name)
                if (made == null) {
                    GlobalMessenger.showGlobalSnack(
                        if (raw.trim().isEmpty()) l10n.giveItAName else l10n.youAlreadyHaveThatOne,
                    )
                } else {
                    categoryFilter = made.id
                    pickedTab = true
                }
            },
        )
    }

    val catTarget = manageCategoryTarget
    if (catTarget != null && cats != null) {
        ManageCategorySheet(
            category = catTarget,
            onDismiss = { manageCategoryTarget = null },
            onRename = { raw ->
                manageCategoryTarget = null
                val ok = cats.rename(catTarget.id, raw)
                if (!ok) GlobalMessenger.showGlobalSnack(l10n.thatNameIsTaken)
                refreshTick++
            },
            onDelete = {
                manageCategoryTarget = null
                cats.delete(catTarget.id)
                if (categoryFilter == catTarget.id) categoryFilter = null
            },
        )
    }

    val aniTracker = newAniListTracker
    if (aniTracker != null) {
        CreateAniListListDialog(
            service = aniTracker,
            kind = if (mode.isReading) MediaKind.MANGA else MediaKind.ANIME,
            onDismiss = { newAniListTracker = null },
            onCreated = {
                newAniListTracker = null
                trackerListCubit.invalidateCustomListNames()
                scope.launch { trackerListCubit.refresh() }
            },
        )
    }

    val myEdit = editingMyListEntry
    if (myEdit != null) {
        ListStatusPickerHost(
            item = myEdit.item,
            onDismiss = { editingMyListEntry = null },
            onChanged = { myListCubit.reload() },
            onRemove = { _, commit -> animatedRemove(myEdit, commit) },
        )
    }

    val trEdit = editingTrackerEntry
    val activeTracker = tlState.tracker
    if (trEdit != null && activeTracker != null) {
        TrackerEntrySheet(
            tracker = activeTracker,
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
            onRemove = { _, commit -> animatedRemove(trEdit, commit) },
            onDismiss = { editingTrackerEntry = null },
        )
    }
    @Suppress("UNUSED_EXPRESSION")
    refreshTick
}
}

@Composable
private fun MyListEmptyState(
    mode: ContentMode,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val authState = sl.getOrNull<AuthCubit>()?.state?.collectAsState()?.value
    if (authState != null && !authState.isLoggedIn) {
        Box(modifier = modifier.padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.BookmarkBorder,
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = l10n.signInToBuildYourList,
                    style = AppText.body,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                PrimaryButton(
                    label = l10n.signIn,
                    onClick = onOpenLogin,
                    testTagName = "mylist_sign_in_button",
                    modifier = Modifier.width(180.dp),
                )
            }
        }
    } else {
        val currentMode = sl.getOrNull<ContentModeCubit>()?.state ?: mode
        EmptyState(
            icon = Icons.Outlined.BookmarkBorder,
            message = myListEmptyMessage(l10n, currentMode),
            modifier = modifier.padding(24.dp),
        )
    }
}
