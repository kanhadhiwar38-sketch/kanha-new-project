/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/home_screen.dart (shell composition;
 * rows/hero components live in their own migrated files)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.announce.AnnouncementStore
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentModeCubit
import com.example.core.models.HomeRow
import com.example.core.models.HomeSection
import com.example.core.models.LocalContinueHomeRow
import com.example.core.models.NewEpisodesHomeRow
import com.example.core.models.ProviderHomeRow
import com.example.core.models.StreamingServicesHomeRow
import com.example.core.models.TrackerContinueHomeRow
import com.example.core.models.TrackerListHomeRow
import com.example.core.metadata.StreamingService
import com.example.core.models.BrowseMore
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.repository.SourceRepository
import com.example.core.playback.HistoryEntry
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.reading.ReadEntry
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.BannerStyle
import com.example.core.ui.ContentRow
import com.example.core.ui.DockTab
import com.example.core.ui.FeaturedBannerEdge
import com.example.core.ui.FloatingGlassCircleButton
import com.example.core.ui.FloatingGlassClusterAction
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.FloatingGlassHideOnScroll
import com.example.core.ui.FloatingGlassScrollHide
import com.example.core.ui.FloatingGlassTopScrim
import com.example.core.ui.HeroMeta
import com.example.core.ui.NavPrefs
import com.example.core.ui.PosterCard
import com.example.core.ui.RowSkeleton
import com.example.core.ui.posterRowHeight
import com.example.core.ui.posterRowWidth
import com.example.core.ui.resolveFloatingGlassStyle
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerListItem
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.TmdbCatalogue
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZModePrefs
import com.example.core.zmode.ZmodeIds
import com.example.features.home.cubit.HomeCubit
import com.example.features.home.cubit.releasedCount
import com.example.features.settings.StreamingServicesScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Home tab, composed like Dart `home_screen.dart` with the default
 * BannerStyle Edge + liquid dock + ZMode AniList look: full-bleed
 * [FeaturedBannerEdge] hero (max 6 Trending items), floating glass header
 * (logo circle left; downloads / notifications / search cluster right,
 * hidden while that destination is already a dock tab), Continue row,
 * then catalogue shelves in raw catalogue order with "See All" grids.
 */
@Composable
fun HomeScreen(
    onOpenDetail: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
) {
    val l10n = appStrings()
    val cubit = remember { sl.getOrNull<HomeCubit>() }
    if (cubit == null) {
        Box(modifier.fillMaxSize().background(AppColors.bg), contentAlignment = Alignment.Center) {
            Text(l10n.somethingWentWrong, style = AppText.body, color = AppColors.textSecondary)
        }
        return
    }
    val state by cubit.state.collectAsState()

    LaunchedEffect(cubit) {
        if (state.sections == null && !state.loading) cubit.load()
    }

    // Internal destinations (Dart pushes routes; here they are HomeScreen
    // state so the shell/MainActivity wiring is untouched): section See All,
    // streaming-service catalogue, all-services grid, tracker My List tab,
    // and the fixed New Episodes grid.
    val scope = rememberCoroutineScope()
    var seeAllSection by remember { mutableStateOf<HomeSection?>(null) }
    var streamingCatalogue by remember { mutableStateOf<StreamingCatalogue?>(null) }
    var showAllServices by remember { mutableStateOf(false) }
    var trackerList by remember { mutableStateOf<Pair<String, WatchStatus>?>(null) }
    var newEpisodes by remember { mutableStateOf<List<TrackerListItem>?>(null) }

    // Dart `_openStreamingService`: prefetch page 1 via
    // BrowseMore(zm, zm_video, wp:<providerId>), then the paginated grid.
    // Rail taps also get search+filter (streamingServicePage); taps from the
    // all-services screen get the plain browseMore grid, like Dart.
    fun openStreamingService(service: StreamingService, withSearch: Boolean) {
        val repo = sl.getOrNull<MetadataRepository>() ?: return
        val more = BrowseMore(
            sourceId = ZmodeIds.SOURCE_ID,
            kind = "zm_video",
            categoryId = TmdbCatalogue.wpRowId(service.id),
        )
        scope.launch {
            val first = try {
                repo.browseMore(more, 1)
            } catch (_: Throwable) {
                emptyList()
            }
            streamingCatalogue = StreamingCatalogue(service, first, withSearch)
        }
    }

    // Dart `_openTrackerList`: only opens when the tracker still exists.
    fun openTrackerList(trackerName: String, status: WatchStatus) {
        val hub = sl.getOrNull<TrackerHub>() ?: return
        if (hub.trackers.none { it.displayName == trackerName }) return
        trackerList = trackerName to status
    }

    val openCatalogue = streamingCatalogue
    if (openCatalogue != null) {
        val service = openCatalogue.service
        val repo = sl.getOrNull<MetadataRepository>()
        val more = BrowseMore(
            sourceId = ZmodeIds.SOURCE_ID,
            kind = "zm_video",
            categoryId = TmdbCatalogue.wpRowId(service.id),
        )
        BackHandler { streamingCatalogue = null }
        SeeAllScreen(
            title = service.name,
            items = openCatalogue.first,
            onTap = onOpenDetail,
            onBack = { streamingCatalogue = null },
            modifier = modifier,
            onLoadMore = { page -> repo?.browseMore(more, page) ?: emptyList() },
            filterKind = if (openCatalogue.withSearch) ZKind.MOVIE else null,
            onSearch = if (openCatalogue.withSearch && repo != null) {
                { query, filters, page ->
                    repo.streamingServicePage(
                        service.id,
                        query = query,
                        filters = filters,
                        page = page,
                    )
                }
            } else {
                null
            },
        )
        return
    }

    if (showAllServices) {
        BackHandler { showAllServices = false }
        StreamingServicesScreen(
            onOpen = { service -> openStreamingService(service, withSearch = false) },
            onBack = { showAllServices = false },
            modifier = modifier,
        )
        return
    }

    val openTracker = trackerList
    if (openTracker != null) {
        val tracker = sl.getOrNull<TrackerHub>()?.trackers
            ?.firstOrNull { it.displayName == openTracker.first }
        BackHandler { trackerList = null }
        MyListScreen(
            onOpenDetail = { item, _ -> onOpenDetail(item) },
            onOpenSearch = { onOpenSearch() },
            onOpenLogin = {},
            onOpenSeries = { _, _ -> },
            onOpenArrangeTabs = { _, _, _ -> },
            modifier = modifier,
            pinnedTracker = tracker,
            initialStatus = openTracker.second,
            pinnedKind = sl.getOrNull<ContentModeCubit>()?.state,
            onBack = { trackerList = null },
        )
        return
    }

    val openNewEpisodes = newEpisodes
    if (openNewEpisodes != null) {
        // Dart `_openNewEpisodes`: fixed grid, +N waiting badge per item.
        val waiting = openNewEpisodes.associate {
            it.item.id to (releasedCount(it) - (it.progress ?: 0))
        }
        BackHandler { newEpisodes = null }
        SeeAllScreen(
            title = l10n.homeRowNewEpisodes,
            items = openNewEpisodes.map { it.item },
            onTap = onOpenDetail,
            onBack = { newEpisodes = null },
            modifier = modifier,
            tagsFor = { item -> listOf("+${waiting[item.id] ?: 0}") },
        )
        return
    }

    val openSection = seeAllSection
    if (openSection != null) {
        BackHandler { seeAllSection = null }
        SeeAllScreen(
            title = openSection.title,
            items = openSection.items,
            onTap = onOpenDetail,
            onBack = { seeAllSection = null },
            modifier = modifier,
            lazyFixedList = openSection.more == null && openSection.lazyFallback,
            // Dart `_openSeeAll`: metadata rows (Z Mode source id) page via
            // MetadataRepository, real sources via SourceRepository.
            onLoadMore = openSection.more?.let { more ->
                { page: Int ->
                    if (more.sourceId == ZmodeIds.SOURCE_ID) {
                        sl.getOrNull<MetadataRepository>()?.browseMore(more, page)
                            ?: emptyList()
                    } else {
                        sl.getOrNull<SourceRepository>()?.browseMore(more, page)
                            ?: emptyList()
                    }
                }
            },
        )
        return
    }

    // Per-kind scroll position, kept in a process-lifetime map so it
    // survives the shell disposing Home on tab switch (Dart keeps Home
    // mounted in an IndexedStack) and each mode returns to its own offset.
    val modeForKind = remember { sl.getOrNull<ContentModeCubit>() }
    val modeValue = modeForKind?.stateFlow?.collectAsState()?.value
    val zRevision by ZModePrefs.revision.collectAsState()
    val kindKey = remember(modeValue, zRevision) {
        "${modeValue?.wireName ?: "anime"}:${ZModePrefs.streamKind.wireName}"
    }
    val listState = remember(kindKey) {
        val saved = homeScrollPositions[kindKey]
        LazyListState(
            firstVisibleItemIndex = saved?.first ?: 0,
            firstVisibleItemScrollOffset = saved?.second ?: 0,
        )
    }
    LaunchedEffect(listState, kindKey) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { pos -> homeScrollPositions[kindKey] = pos }
    }
    DisposableEffect(listState, kindKey) {
        onDispose {
            homeScrollPositions[kindKey] =
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }
    val headerHide = remember { FloatingGlassScrollHide() }
    val scrollProgress by remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / 48f).coerceIn(0f, 1f)
            }
        }
    }
    LaunchedEffect(listState, headerHide) {
        var lastOffset = 0f
        snapshotFlow {
            if (listState.firstVisibleItemIndex > 0) {
                10_000f + listState.firstVisibleItemIndex * 1_000f +
                    listState.firstVisibleItemScrollOffset
            } else {
                listState.firstVisibleItemScrollOffset.toFloat()
            }
        }.collect { offset ->
            headerHide.onScroll(offset, offset - lastOffset)
            lastOffset = offset
        }
    }

    val sections = state.sections
    val heroItems = state.heroItems
    val modeCubit = remember { sl.getOrNull<ContentModeCubit>() }
    val reading = if (modeCubit != null) {
        modeCubit.stateFlow.collectAsState().value.isReading
    } else {
        false
    }
    val bannerStyle = remember { MutableStateFlow(BannerStyle.EDGE_ID) }
    val dockBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier.fillMaxSize().background(AppColors.bg)) {
        when {
            state.loading && sections.isNullOrEmpty() -> {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    item(key = "hero_skeleton") {
                        HomeBannerHeader(
                            bannerStyle = bannerStyle,
                            hasHero = false,
                            loading = true,
                            bannerBuilder = {},
                            headerBuilder = {},
                        )
                    }
                    items(3, key = { "row_skeleton_$it" }) {
                        RowSkeleton(
                            itemWidth = posterRowWidth(),
                            itemHeight = posterRowHeight(),
                        )
                    }
                    item(key = "dock_spacer") {
                        Spacer(Modifier.height(dockBottom + 96.dp))
                    }
                }
            }
            sections.isNullOrEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (state.offline) l10n.offlineTitle else l10n.nothingHereInThisFilter,
                        style = AppText.title,
                        color = AppColors.textPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        l10n.offlineBody,
                        style = AppText.body,
                        color = AppColors.textSecondary,
                    )
                }
            }
            else -> {
                val rows = state.rows
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    item(key = "hero:$kindKey") {
                        HomeBannerHeader(
                            bannerStyle = bannerStyle,
                            hasHero = heroItems.isNotEmpty(),
                            loading = state.loading,
                            bannerBuilder = {
                                FeaturedBannerEdge(
                                    items = heroItems.take(6),
                                    onInfo = onOpenDetail,
                                    reading = reading,
                                    meta = { item ->
                                        CompletableDeferred(
                                            HeroMeta(
                                                genres = item.genres.take(2),
                                                episodeCount = item.subCount
                                                    ?: item.dubCount ?: 0,
                                                year = null,
                                            ),
                                        )
                                    },
                                )
                            },
                            headerBuilder = {},
                        )
                    }
                    if (!rows.isNullOrEmpty()) {
                        // Composer order (Dart): Continue -> Streaming
                        // Services (movie layout) -> tracker rows (hidden
                        // by default) -> catalogue sections, honouring the
                        // saved arrangement.
                        homeRowsSlivers(
                            rows = rows,
                            keyPrefix = kindKey,
                            continueBuilder = {
                                ContinueSection(
                                    onResume = { entry, _ -> onOpenDetail(entry.toDetailItem()) },
                                    onLongPress = { entry -> onOpenDetail(entry.toDetailItem()) },
                                    onSeeAll = onOpenHistory,
                                    onResumeReading = { entry -> onOpenDetail(entry.toDetailItem()) },
                                    onLongPressReading = { entry -> onOpenDetail(entry.toDetailItem()) },
                                )
                            },
                            rowBuilder = { row ->
                                HomeRowContent(
                                    row = row,
                                    onOpenDetail = onOpenDetail,
                                    onSeeAllSection = { seeAllSection = it },
                                    onOpenStreaming = { service ->
                                        openStreamingService(service, withSearch = true)
                                    },
                                    onSeeAllStreaming = { showAllServices = true },
                                    onSeeAllTracker = { name, status ->
                                        openTrackerList(name, status)
                                    },
                                    onSeeAllNewEpisodes = { items ->
                                        newEpisodes = items
                                    },
                                )
                            },
                        )
                    } else {
                        item(key = "continue:$kindKey") {
                            ContinueSection(
                                onResume = { entry, _ -> onOpenDetail(entry.toDetailItem()) },
                                onLongPress = { entry -> onOpenDetail(entry.toDetailItem()) },
                                onSeeAll = onOpenHistory,
                                onResumeReading = { entry -> onOpenDetail(entry.toDetailItem()) },
                                onLongPressReading = { entry -> onOpenDetail(entry.toDetailItem()) },
                            )
                        }
                        items(sections, key = { "$kindKey:${it.title}" }) { section ->
                            HomeSectionRow(
                                section = section,
                                onOpenDetail = onOpenDetail,
                                onSeeAll = { seeAllSection = section },
                            )
                        }
                    }
                    item(key = "dock_spacer") {
                        Spacer(Modifier.height(dockBottom + 96.dp))
                    }
                }
            }
        }

        // Floating glass header over the hero (Dart: hide-on-scroll + scrim).
        FloatingGlassHideOnScroll(
            hide = headerHide.hidden,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            Box(Modifier.fillMaxWidth()) {
                FloatingGlassTopScrim(scrollProgress = scrollProgress)
                HomeTopBar(
                    scrollProgress = scrollProgress,
                    onOpenSearch = onOpenSearch,
                    onOpenDownloads = onOpenDownloads,
                    onOpenNotifications = onOpenNotifications,
                )
            }
        }
    }
}

/** Scroll offsets per browse kind ("anime:anime", "anime:movie", ...). */
private val homeScrollPositions = HashMap<String, Pair<Int, Int>>()

/** One opened streaming-service catalogue (Dart `_openStreamingService`). */
private data class StreamingCatalogue(
    val service: StreamingService,
    val first: List<MediaItem>,
    val withSearch: Boolean,
)

@Composable
private fun HomeRowContent(
    row: HomeRow,
    onOpenDetail: (MediaItem) -> Unit,
    onSeeAllSection: (HomeSection) -> Unit,
    onOpenStreaming: (StreamingService) -> Unit,
    onSeeAllStreaming: () -> Unit,
    onSeeAllTracker: (String, WatchStatus) -> Unit,
    onSeeAllNewEpisodes: (List<TrackerListItem>) -> Unit,
) {
    when (row) {
        is LocalContinueHomeRow -> Unit // rendered by continueBuilder
        is StreamingServicesHomeRow -> {
            StreamingServicesRow(onOpen = onOpenStreaming, onSeeAll = onSeeAllStreaming)
            Spacer(Modifier.height(14.dp))
        }
        is ProviderHomeRow -> HomeSectionRow(
            section = row.section,
            onOpenDetail = onOpenDetail,
            onSeeAll = { onSeeAllSection(row.section) },
        )
        is TrackerContinueHomeRow -> {
            TrackerContinueSection(
                items = row.items.filterIsInstance<TrackerListItem>(),
                trackerName = row.trackerName,
                onOpen = { onOpenDetail(it.item) },
                onSeeAll = { onSeeAllTracker(row.trackerName, WatchStatus.WATCHING) },
                onLongPress = { onOpenDetail(it.item) },
            )
            Spacer(Modifier.height(14.dp))
        }
        is NewEpisodesHomeRow -> {
            val items = row.items.filterIsInstance<TrackerListItem>()
            NewEpisodesSection(
                items = items,
                trackerName = row.trackerName,
                onOpen = { onOpenDetail(it.item) },
                onSeeAll = { onSeeAllNewEpisodes(items) },
                onLongPress = { onOpenDetail(it.item) },
            )
            Spacer(Modifier.height(14.dp))
        }
        is TrackerListHomeRow -> {
            TrackerBucketSection(
                status = row.status,
                items = row.items.filterIsInstance<TrackerListItem>(),
                trackerName = row.trackerName,
                onOpen = { onOpenDetail(it.item) },
                onSeeAll = { onSeeAllTracker(row.trackerName, row.status) },
                onLongPress = { onOpenDetail(it.item) },
            )
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun HomeSectionRow(
    section: HomeSection,
    onOpenDetail: (MediaItem) -> Unit,
    onSeeAll: () -> Unit,
) {
    if (section.items.isEmpty()) return
    ContentRow(
        title = section.title,
        titleStyle = AppText.homeShelfTitle,
        itemCount = section.items.size,
        itemWidth = posterRowWidth(),
        itemHeight = posterRowHeight(),
        itemKeys = section.items.map { it.id },
        prefetchUrl = { index -> section.items[index].cover },
        prefetchHeaders = { index -> section.items[index].coverHeaders },
        onSeeAll = onSeeAll,
        itemBuilder = { index ->
            val item = section.items[index]
            PosterCard(
                title = item.englishTitle ?: item.title,
                imageUrl = item.cover,
                wideImageUrl = item.banner,
                headers = item.coverHeaders,
                genres = item.genres,
                isAdult = item.isAdult,
                qualityBadge = item.quality,
                scoreBadge = item.score,
                dubBadge = item.dubBadge,
                cellWidth = posterRowWidth(),
                surface = CustomPosterSurface.HOME,
                logoItem = item,
                onTap = { onOpenDetail(item) },
            )
        },
    )
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun HomeTopBar(
    scrollProgress: Float,
    onOpenSearch: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenNotifications: () -> Unit,
) {
    val l10n = appStrings()
    val navPrefs = remember { sl.getOrNull<NavPrefs>() }
    val navRevision = navPrefs?.revision?.collectAsState()?.value ?: 0
    val dockTabs = remember(navRevision) { navPrefs?.tabs ?: emptyList() }
    val announcementStore = remember { sl.getOrNull<AnnouncementStore>() }
    val hasUnread = remember(announcementStore) {
        runCatching { (announcementStore?.unseenCount() ?: 0) > 0 }.getOrDefault(false)
    }
    val style = resolveFloatingGlassStyle(scrollProgress)

    FloatingGlassHeaderBar(
        scrollProgress = scrollProgress,
        leading = {
            FloatingGlassCircleButton(
                scrollProgress = scrollProgress,
                contentDescription = "Zangetsu",
                onClick = {},
            ) {
                Image(
                    painter = painterResource(R.drawable.zangetsu_icon_fg),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(31.dp).clip(CircleShape),
                )
            }
        },
        actions = {
            if (DockTab.DOWNLOADS !in dockTabs) {
                FloatingGlassClusterAction(
                    icon = Icons.Rounded.Download,
                    iconSize = 21.dp,
                    contentDescription = l10n.downloads,
                    scrollProgress = scrollProgress,
                    onClick = onOpenDownloads,
                )
            }
            FloatingGlassClusterAction(
                contentDescription = l10n.notifications,
                scrollProgress = scrollProgress,
                onClick = onOpenNotifications,
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = style.foreground,
                        modifier = Modifier.size(21.dp),
                    )
                    if (hasUnread) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 1.dp, y = (-1).dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(style.accent)
                                .border(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = CircleShape,
                                ),
                        )
                    }
                }
            }
            if (DockTab.SEARCH !in dockTabs) {
                FloatingGlassClusterAction(
                    icon = Icons.Rounded.Search,
                    iconSize = 21.dp,
                    contentDescription = l10n.search,
                    scrollProgress = scrollProgress,
                    onClick = onOpenSearch,
                )
            }
        },
    )
}

private fun HistoryEntry.toDetailItem(): MediaItem = MediaItem(
    id = showId,
    title = showTitle,
    cover = cover,
    coverHeaders = coverHeaders,
    url = showUrl,
    type = ProviderType.ANIME,
    sourceId = sourceId,
    malId = malId,
)

private fun ReadEntry.toDetailItem(): MediaItem = MediaItem(
    id = showId,
    title = title,
    cover = cover,
    coverHeaders = coverHeaders,
    url = detailUrl,
    type = type,
    sourceId = sourceId,
    malId = malId,
)
