/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_episodes.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.download.ChapterDownload
import com.example.core.download.ChapterDownloadStore
import com.example.core.download.ChapterDownloader
import com.example.core.download.DownloadManager
import com.example.core.locale.appStrings
import com.example.core.metadata.EnrichmentSeasonEntry
import com.example.core.models.Episode
import com.example.core.models.cleanTitle
import com.example.core.models.episodeDisplayTitle
import com.example.core.models.scanlatorLabel
import com.example.core.playback.ResumeStore
import com.example.core.reading.ReadStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.DetailPrefs
import com.example.core.ui.EmptyState
import com.example.core.ui.SizedCachedImage
import com.example.features.downloads.EpisodeDownloadIcon
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Episodes tab state (Dart `_EpisodesTabState`): list/grid, reverse,
 * scanlator group, bookmarked-only, range chunk, jump highlight.
 * Dart has no text search field here — the header search circle is the
 * jump-to-episode dialog, and only appears past one 50-episode range.
 */
internal class DetailEpisodesState {
    var grid by mutableStateOf(false)
    var reverseList by mutableStateOf(DetailPrefs.reverseEpisodesDefault)
    var scanlator by mutableStateOf<String?>(null)
    var bookmarkedOnly by mutableStateOf(false)
    var rangeIndex by mutableIntStateOf(0)
    var showJump by mutableStateOf(false)
    var highlightEpId by mutableStateOf<String?>(null)
    var bookmarkRevision by mutableIntStateOf(0)
}

@Composable
internal fun rememberDetailEpisodesState(): DetailEpisodesState =
    remember { DetailEpisodesState() }

private data class EpisodeRowState(
    val watched: Boolean,
    val inProgress: Boolean,
    val resume: Boolean,
    val fraction: Float,
)

/**
 * The episodes/chapters section as LazyColumn items, so a 1000-episode list
 * stays lazy inside the detail page's single scroll (Dart used slivers).
 *
 * Season logic is Dart's, unchanged: `seasonOf = ep.season ?: ^S(\d+)`
 * title prefix, a missing season counts as 1, multi-season only when the
 * set has more than one entry, the current season is the selected one when
 * present else the smallest, filtering preserves source order, and episode
 * numbers are shown verbatim (`ep.number.toInt()`) with no offset
 * subtraction — Season 1 can legitimately start at 64.
 *
 * One addition on top of Dart: when the source episodes carry a single
 * season but the franchise chain ([franchiseSeasons], AniList
 * PREQUEL/SEQUEL walk) knows several, the pill/sheet show the franchise
 * seasons instead — the current one selected, picking another opens that
 * season's own detail page via [onOpenFranchiseSeason]. Until the chain
 * loads (or when it is empty) the pill keeps the episode-season label.
 */
internal fun LazyListScope.detailEpisodesSection(
    state: DetailEpisodesState,
    loading: Boolean,
    eps: List<Episode>,
    seasonEps: List<Episode>,
    hasMultipleSeasons: Boolean,
    seasonSet: Set<Int>,
    currentSeason: Int,
    onSelectSeason: (Int) -> Unit,
    franchiseSeasons: List<EnrichmentSeasonEntry> = emptyList(),
    onOpenFranchiseSeason: (EnrichmentSeasonEntry) -> Unit = {},
    coverUrl: String?,
    coverHeaders: Map<String, String>?,
    sourceId: String,
    downloadSourceId: String,
    showId: String,
    showUrl: String,
    resumeEpisodeId: String?,
    hasAnyMark: Boolean,
    isReading: Boolean,
    canBookmarkChapters: Boolean,
    hasScheduledVideos: Boolean,
    versionPicker: (@Composable () -> Unit)?,
    onOpen: (Episode) -> Unit,
    onRefresh: (() -> Unit)?,
    filmMeta: String? = null,
    filmTitle: String? = null,
    onDownloadEpisode: (Episode) -> Unit = {},
    onBulkDownload: ((List<Episode>) -> Unit)? = null,
    onToast: (String) -> Unit = {},
) {
    // Scanlator groups, first-seen order (the source's own ordering).
    val scanlators = seasonEps.mapNotNull { scanlatorLabel(it.scanlator) }.distinct()
    val groupEps = state.scanlator?.let { want ->
        seasonEps.filter { scanlatorLabel(it.scanlator) == want }
    } ?: seasonEps
    val readStore = sl.getOrNull<ReadStore>()
    val bookmarkedEps = if (state.bookmarkedOnly && readStore != null) {
        // Touch the revision so a bookmark toggle recomposes this section.
        @Suppress("UNUSED_EXPRESSION") state.bookmarkRevision
        groupEps.filter { readStore.isBookmarked(downloadSourceId, showId, it.id) }
    } else {
        groupEps
    }
    val displayEps = if (state.reverseList) bookmarkedEps.reversed() else bookmarkedEps
    val total = displayEps.size
    val rangeCount = episodeRangeCount(total)
    val showRanges = rangeCount > 1
    val rangeIndex = state.rangeIndex.coerceIn(0, (rangeCount - 1).coerceAtLeast(0))
    val visible = if (showRanges) {
        val slice = episodeRangeSlice(rangeIndex, total, state.reverseList)
        displayEps.subList(slice.first, slice.last + 1)
    } else {
        displayEps
    }
    val sliceStart = if (showRanges) {
        episodeRangeSlice(rangeIndex, total, state.reverseList).first
    } else {
        0
    }

    item(key = "episodes_header") {
        EpisodesHeader(
            state = state,
            hasMultipleSeasons = hasMultipleSeasons && filmMeta == null,
            seasonSet = seasonSet,
            currentSeason = currentSeason,
            onSelectSeason = onSelectSeason,
            franchiseSeasons = franchiseSeasons,
            onOpenFranchiseSeason = onOpenFranchiseSeason,
            isReading = isReading,
            canBookmarkChapters = canBookmarkChapters,
            versionPicker = versionPicker,
            onRefresh = onRefresh,
            filmMeta = filmMeta,
            showJump = showRanges,
            onJump = { state.showJump = true },
            onBulkDownload = if (onBulkDownload != null && isReading) {
                { onBulkDownload(groupEps) }
            } else {
                null
            },
            rangeCount = rangeCount,
            rangeIndex = rangeIndex,
            onToast = onToast,
        )
        if (state.showJump) {
            JumpDialog(
                onDismiss = { state.showJump = false },
                onJump = { n ->
                    state.showJump = false
                    // Match by episode number; fall back to a 1-based position
                    // in the filtered display order (Dart `_jump`).
                    var local = displayEps.indexOfFirst { it.number?.toInt() == n }
                    if (local < 0 && state.bookmarkedOnly) {
                        if (n in 1..eps.size && eps[n - 1].number == null) {
                            local = displayEps.indexOfFirst { it.id == eps[n - 1].id }
                        }
                    } else if (local < 0 && n in 1..displayEps.size) {
                        local = episodePositionForNumber(
                            n, displayEps.size, reversed = state.reverseList,
                        )
                    }
                    if (local >= 0) {
                        state.rangeIndex = episodeRangeIndex(
                            local,
                            total = displayEps.size,
                            reversed = state.reverseList,
                        )
                        state.grid = true
                        state.highlightEpId = displayEps[local].id
                    }
                },
            )
        }
    }

    if (seasonEps.isEmpty()) {
        item(key = "episodes_empty") {
            val l10n = appStrings()
            if (loading) {
                EpisodeListSkeleton()
            } else {
                EmptyState(
                    icon = Icons.Outlined.VideoLibrary,
                    message = if (hasScheduledVideos) {
                        l10n.episodesNotYetAired
                    } else {
                        l10n.noEpisodesAvailableFromThisSource
                    },
                    modifier = Modifier.padding(vertical = 32.dp),
                )
            }
        }
        return
    }

    if (scanlators.size > 1) {
        item(key = "episodes_scanlators") {
            val l10n = appStrings()
            RangeChips(
                count = scanlators.size + 1,
                selected = if (state.scanlator == null) {
                    0
                } else {
                    scanlators.indexOf(state.scanlator) + 1
                },
                labelFor = { i -> if (i == 0) l10n.all else scanlators[i - 1] },
                episodeRanges = false,
                onSelect = { i ->
                    state.scanlator = if (i == 0) null else scanlators[i - 1]
                    state.rangeIndex = 0
                    state.highlightEpId = null
                },
            )
        }
    }
    if (showRanges) {
        item(key = "episodes_ranges") {
            RangeChips(
                count = rangeCount,
                selected = rangeIndex,
                labelFor = { i ->
                    episodeRangeLabel(
                        displayEps,
                        i,
                        reversed = state.reverseList,
                        fallbackNumber = if (state.bookmarkedOnly) {
                            { ep -> eps.indexOfFirst { it.id == ep.id } + 1 }
                        } else {
                            null
                        },
                    )
                },
                episodeRanges = true,
                onSelect = {
                    state.rangeIndex = it
                    state.highlightEpId = null
                },
            )
        }
    }

    if (visible.isEmpty()) {
        item(key = "episodes_no_match") {
            val l10n = appStrings()
            EmptyState(
                icon = Icons.Outlined.VideoLibrary,
                message = when {
                    state.bookmarkedOnly -> l10n.noBookmarkedChapters
                    else -> l10n.noEpisodesAvailableFromThisSource
                },
                modifier = Modifier.padding(vertical = 32.dp),
            )
        }
        return
    }

    if (state.grid && filmMeta == null) {
        item(key = "episodes_grid") {
            val rows = (visible.size + 4) / 5
            // Dart: pad 16,6,16,0, 5 columns, spacing 10, aspect 1.15.
            // Cell width depends on screen width; height is derived from
            // the row count at a nominal phone width so the nested grid
            // can live inside the page LazyColumn without its own scroll.
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier
                    .fillMaxWidth()
                    .height((rows * 62 + 6).dp)
                    .padding(start = 16.dp, top = 6.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                userScrollEnabled = false,
            ) {
                itemsIndexed(visible, key = { i, ep -> "${ep.id}_$i" }) { i, ep ->
                    val rowState = episodeRowState(
                        ep = ep,
                        isReading = isReading,
                        sourceId = sourceId,
                        downloadSourceId = downloadSourceId,
                        showId = showId,
                        showUrl = showUrl,
                        resumeEpisodeId = resumeEpisodeId,
                        hasAnyMark = hasAnyMark,
                    )
                    EpisodeGridTile(
                        number = episodeNumberFor(
                            ep, eps, sliceStart + i, total, state,
                        ),
                        rowState = rowState,
                        filler = ep.filler,
                        bookmarked = canBookmarkChapters && readStore != null &&
                            readStore.isBookmarked(downloadSourceId, showId, ep.id),
                        highlight = state.highlightEpId == ep.id,
                        available = ep.available,
                        onTap = { onOpen(ep) },
                    )
                }
            }
        }
        return
    }

    itemsIndexed(visible, key = { i, ep -> "${ep.id}_$i" }) { i, ep ->
        val rowState = episodeRowState(
            ep = ep,
            isReading = isReading,
            sourceId = sourceId,
            downloadSourceId = downloadSourceId,
            showId = showId,
            showUrl = showUrl,
            resumeEpisodeId = resumeEpisodeId,
            hasAnyMark = hasAnyMark,
        )
        val epNum = episodeNumberFor(ep, eps, sliceStart + i, total, state)
        val singleMovie = filmMeta != null && eps.size == 1
        val displayTitle = when {
            singleMovie && !filmTitle.isNullOrEmpty() -> filmTitle
            hasMultipleSeasons -> cleanTitle(ep.title)
            else -> ep.title
        }
        if (isReading) {
            ChapterRow(
                ep = ep,
                number = epNum,
                displayTitle = displayTitle,
                coverUrl = coverUrl,
                coverHeaders = coverHeaders,
                rowState = rowState,
                bookmarked = canBookmarkChapters && readStore != null &&
                    readStore.isBookmarked(downloadSourceId, showId, ep.id),
                canBookmark = canBookmarkChapters && readStore != null,
                onToggleBookmark = {
                    if (readStore != null) {
                        val now = readStore.isBookmarked(downloadSourceId, showId, ep.id)
                        readStore.setBookmarked(
                            downloadSourceId, showId, ep.id, bookmarked = !now,
                        )
                        state.bookmarkRevision++
                    }
                },
                downloadSourceId = downloadSourceId,
                onDownload = { onDownloadEpisode(ep) },
                onTap = { onOpen(ep) },
            )
        } else {
            EpisodeRow(
                ep = ep,
                epNum = epNum,
                isMovie = singleMovie,
                displayTitle = displayTitle,
                coverUrl = coverUrl,
                coverHeaders = coverHeaders,
                rowState = rowState,
                sourceId = sourceId,
                showId = showId,
                onDownload = { onDownloadEpisode(ep) },
                onTap = { onOpen(ep) },
            )
        }
    }
}

/** Dart `_buildList` number: verbatim `ep.number.toInt()`, else position. */
private fun episodeNumberFor(
    ep: Episode,
    eps: List<Episode>,
    displayIndex: Int,
    total: Int,
    state: DetailEpisodesState,
): Int {
    ep.number?.let { return it.toInt() }
    if (state.bookmarkedOnly) {
        val full = eps.indexOfFirst { it.id == ep.id }
        if (full >= 0) return full + 1
    }
    return if (state.reverseList) total - displayIndex else displayIndex + 1
}

private fun episodeRowState(
    ep: Episode,
    isReading: Boolean,
    sourceId: String,
    downloadSourceId: String,
    showId: String,
    showUrl: String,
    resumeEpisodeId: String?,
    hasAnyMark: Boolean,
): EpisodeRowState {
    if (isReading) {
        val store = sl.getOrNull<ReadStore>()
            ?: return EpisodeRowState(false, false, false, 0f)
        val mark = store.get(downloadSourceId, showId, ep.id)
        val done = store.finished(downloadSourceId, showId, ep.id)
        val inProgress = mark != null && !done && mark.total > 0
        return EpisodeRowState(
            watched = done,
            inProgress = inProgress,
            resume = false,
            fraction = if (inProgress && mark != null) {
                (mark.pos.toFloat() / mark.total).coerceIn(0f, 1f)
            } else {
                0f
            },
        )
    }
    val store = sl.getOrNull<ResumeStore>()
        ?: return EpisodeRowState(false, false, false, 0f)
    val mark = store.get(sourceId, showUrl, ep.id)
    val inProgress = mark != null && !mark.finished && mark.durationMs > 0L
    return EpisodeRowState(
        watched = mark?.finished == true,
        inProgress = inProgress,
        resume = hasAnyMark && ep.id == resumeEpisodeId,
        fraction = if (inProgress && mark != null) {
            (mark.positionMs.toFloat() / mark.durationMs).coerceIn(0f, 1f)
        } else {
            0f
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodesHeader(
    state: DetailEpisodesState,
    hasMultipleSeasons: Boolean,
    seasonSet: Set<Int>,
    currentSeason: Int,
    onSelectSeason: (Int) -> Unit,
    franchiseSeasons: List<EnrichmentSeasonEntry>,
    onOpenFranchiseSeason: (EnrichmentSeasonEntry) -> Unit,
    isReading: Boolean,
    canBookmarkChapters: Boolean,
    versionPicker: (@Composable () -> Unit)?,
    onRefresh: (() -> Unit)?,
    filmMeta: String?,
    showJump: Boolean,
    onJump: () -> Unit,
    onBulkDownload: (() -> Unit)?,
    rangeCount: Int,
    rangeIndex: Int,
    onToast: (String) -> Unit,
) {
    val l10n = appStrings()
    var seasonSheet by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // Franchise mode: single episode-season, but the AniList chain knows
    // the franchise's real seasons. The pill then names the CURRENT
    // franchise season (e.g. "Season 3") and the sheet lists them all.
    val franchiseCurrent = franchiseSeasons.firstOrNull { it.isCurrent }
    val useFranchiseSeasons = !hasMultipleSeasons &&
        franchiseSeasons.size > 1 && franchiseCurrent != null
    val pillSeason = if (useFranchiseSeasons) {
        franchiseCurrent.number
    } else {
        currentSeason
    }
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            // Season pill always shows when episodes exist, even for a
            // single season (Dart showed a plain "Episodes" headline then;
            // the season must be visible, so the pill wins). Reading
            // (chapters) and films keep the plain label.
            if (!isReading && filmMeta == null && seasonSet.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.surface2)
                        .clickable { seasonSheet = true }
                        .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        l10n.seasonNumber(pillSeason),
                        style = AppText.headline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = AppColors.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                Text(
                    filmMeta ?: if (isReading) l10n.chapters else l10n.episodes,
                    style = AppText.headline,
                )
            }
        }
        if (versionPicker != null) {
            Spacer(Modifier.width(8.dp))
            versionPicker()
            Spacer(Modifier.width(8.dp))
        }
        if (onBulkDownload != null) {
            HeaderCircle(
                icon = Icons.Rounded.Download,
                label = l10n.downloadChapters,
                onTap = onBulkDownload,
            )
            Spacer(Modifier.width(8.dp))
        }
        if (showJump) {
            HeaderCircle(
                icon = Icons.Rounded.Search,
                label = l10n.findEpisode,
                onTap = onJump,
            )
            Spacer(Modifier.width(8.dp))
        }
        if (filmMeta == null) {
            HeaderCircle(
                icon = if (state.grid) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                label = if (state.grid) l10n.listView else l10n.gridView,
                onTap = { state.grid = !state.grid },
            )
            Spacer(Modifier.width(8.dp))
        }
        Box {
            HeaderCircle(
                icon = Icons.Rounded.MoreVert,
                label = l10n.more,
                onTap = { menuOpen = true },
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                if (onRefresh != null) {
                    DropdownMenuItem(
                        text = {
                            HeaderMenuLabel(
                                icon = Icons.Rounded.Refresh,
                                label = if (isReading) {
                                    l10n.refreshChapters
                                } else {
                                    l10n.refreshEpisodes
                                },
                                checked = null,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onRefresh()
                            onToast(
                                if (isReading) {
                                    l10n.refreshingChapters
                                } else {
                                    l10n.refreshingEpisodes
                                },
                            )
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        HeaderMenuLabel(
                            icon = Icons.Rounded.SwapVert,
                            label = l10n.reverseList,
                            checked = state.reverseList,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        state.reverseList = !state.reverseList
                        if (rangeCount > 0) {
                            state.rangeIndex = rangeCount - 1 - rangeIndex
                        }
                        state.highlightEpId = null
                    },
                )
                if (canBookmarkChapters) {
                    DropdownMenuItem(
                        text = {
                            HeaderMenuLabel(
                                icon = Icons.Outlined.BookmarkBorder,
                                label = l10n.bookmarked,
                                checked = state.bookmarkedOnly,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            state.bookmarkedOnly = !state.bookmarkedOnly
                            state.rangeIndex = 0
                            state.highlightEpId = null
                        },
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
    }
    if (seasonSheet) {
        ModalBottomSheet(
            onDismissRequest = { seasonSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            dragHandle = null,
        ) {
            if (useFranchiseSeasons) {
                SeasonSheet(
                    seasonNumbers = franchiseSeasons.map { it.number },
                    selectedIndex = franchiseSeasons.indexOfFirst { it.isCurrent },
                    onPick = { index ->
                        seasonSheet = false
                        val entry = franchiseSeasons.getOrNull(index)
                        if (entry != null && !entry.isCurrent) {
                            onOpenFranchiseSeason(entry)
                        }
                    },
                )
            } else {
                val sortedSeasons = seasonSet.sorted()
                SeasonSheet(
                    seasonNumbers = sortedSeasons,
                    selectedIndex = sortedSeasons.indexOf(currentSeason),
                    onPick = { index ->
                        seasonSheet = false
                        state.rangeIndex = 0
                        state.highlightEpId = null
                        sortedSeasons.getOrNull(index)?.let(onSelectSeason)
                    },
                )
            }
        }
    }
}

@Composable
private fun HeaderMenuLabel(icon: ImageVector, label: String, checked: Boolean?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (checked == true) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Dart `_SeasonSheet`: handle, "Seasons" title, season rows with accent
 * check on the selected one. Index-based so franchise seasons (whose
 * numbers come from the chain, not the episode list) reuse the same sheet.
 */
@Composable
private fun SeasonSheet(
    seasonNumbers: List<Int>,
    selectedIndex: Int,
    onPick: (Int) -> Unit,
) {
    val l10n = appStrings()
    Column {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 10.dp, bottom = 6.dp)
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AppColors.textTertiary),
        )
        Text(
            l10n.seasons,
            style = AppText.title,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 12.dp),
        )
        LazyColumn(
            modifier = Modifier.heightIn(max = 420.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            itemsIndexed(seasonNumbers) { index, season ->
                val selected = index == selectedIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(index) }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        l10n.seasonNumber(season),
                        style = AppText.body.copy(
                            color = if (selected) {
                                AppColors.textPrimary
                            } else {
                                AppColors.textSecondary
                            },
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = AppColors.accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Dart header circle: 36dp surface2, 20dp white icon (padding 8). */
@Composable
private fun HeaderCircle(
    icon: ImageVector,
    label: String,
    onTap: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(AppColors.surface2)
            .semantics { role = Role.Button; contentDescription = label }
            .clickable { onTap() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = AppColors.textPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Dart `_RangeChips`. Episode ranges: 40dp pill, padH 12, selected accent
 * fill with white caption700. Scanlator groups: 42dp, radius 9, padH 14.
 */
@Composable
private fun RangeChips(
    count: Int,
    selected: Int,
    labelFor: (Int) -> String,
    episodeRanges: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (episodeRanges) 40.dp else 42.dp)
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (i in 0 until count) {
            val on = i == selected
            Box(
                modifier = Modifier
                    .height(if (episodeRanges) 32.dp else 34.dp)
                    .clip(RoundedCornerShape(if (episodeRanges) 999.dp else 9.dp))
                    .background(if (on) AppColors.accent else AppColors.surface2)
                    .clickable { onSelect(i) }
                    .padding(horizontal = if (episodeRanges) 12.dp else 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    labelFor(i),
                    style = AppText.caption.copy(
                        color = if (on) Color.White else AppColors.textSecondary,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }
    }
}

/** Dart `_EpisodeGridTile`. */
@Composable
private fun EpisodeGridTile(
    number: Int,
    rowState: EpisodeRowState,
    filler: Boolean,
    bookmarked: Boolean,
    highlight: Boolean,
    available: Boolean,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val bg = when {
        rowState.resume -> AppColors.accent
        rowState.watched -> AppColors.surface
        else -> AppColors.surface2
    }
    val fg = when {
        !available -> AppColors.textTertiary
        rowState.resume -> Color.White
        rowState.watched -> AppColors.textTertiary
        else -> AppColors.textPrimary
    }
    Box(
        modifier = Modifier
            .aspectRatio(1.15f)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(
                when {
                    highlight -> Modifier.border(2.dp, AppColors.accent, RoundedCornerShape(10.dp))
                    rowState.resume -> Modifier
                    else -> Modifier.border(0.5.dp, AppColors.hairline, RoundedCornerShape(10.dp))
                },
            )
            .clickable { onTap() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            style = AppText.body.copy(color = fg, fontWeight = FontWeight.Bold),
        )
        if (rowState.watched && !rowState.resume) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .size(13.dp),
            )
        }
        if (bookmarked) {
            Icon(
                Icons.Rounded.Bookmark,
                contentDescription = l10n.bookmarked,
                tint = AppColors.accent,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 4.dp, start = 4.dp)
                    .size(13.dp),
            )
        } else if (filler) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 6.dp, start = 6.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(AppColors.textTertiary),
            )
        }
        if (rowState.inProgress) {
            ThumbnailProgressBar(
                fraction = rowState.fraction,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun JumpDialog(onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    val l10n = appStrings()
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        title = { Text(l10n.goToEpisode, style = AppText.headline) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { c -> c.isDigit() } },
                singleLine = true,
                placeholder = { Text(l10n.episodeNumber) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { text.toIntOrNull()?.let(onJump) ?: onDismiss() },
            ) {
                Text("Go", style = AppText.body.copy(color = AppColors.accent))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(l10n.cancel, style = AppText.body)
            }
        },
    )
}

/** Dart `_ThumbnailProgressBar`: accent fill over the thumbnail's foot. */
@Composable
private fun ThumbnailProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(Color.Black.copy(alpha = 0.5f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .background(AppColors.accent),
        )
    }
}

/**
 * Dart `_EpisodeRow`: 116dp 16:9 thumb, "{num}. {title}" heading, runtime ·
 * verbatim date meta, CONTINUE/FILLER badges, per-episode download icon,
 * full-width italic description below. No dividers.
 */
@Composable
private fun EpisodeRow(
    ep: Episode,
    epNum: Int,
    isMovie: Boolean,
    displayTitle: String,
    coverUrl: String?,
    coverHeaders: Map<String, String>?,
    rowState: EpisodeRowState,
    sourceId: String,
    showId: String,
    onDownload: () -> Unit,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val unavailable = !ep.available
    val titleColor = when {
        unavailable -> AppColors.textTertiary
        rowState.resume -> AppColors.accent
        rowState.watched -> AppColors.textSecondary
        else -> AppColors.textPrimary
    }
    val desc = ep.description?.trim()?.takeIf { it.isNotEmpty() }
    val metaLine = if (unavailable) {
        ep.unavailable.orEmpty()
    } else {
        buildList {
            ep.runtimeMinutes?.let { add("$it min") }
            ep.date?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }.joinToString("  ·  ")
    }
    val srcTitle = displayTitle.trim()
    val titleText = episodeDisplayTitle(ep, sourceTitle = srcTitle, number = epNum).orEmpty()
    val heading = when {
        isMovie -> srcTitle.ifEmpty { l10n.movie }
        titleText.isNotEmpty() -> "$epNum. $titleText"
        else -> l10n.episodeLabel(epNum)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTap() }
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(116.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface2),
            ) {
                val thumb = ep.thumbnail?.takeIf { it.isNotEmpty() } ?: coverUrl
                if (!thumb.isNullOrEmpty()) {
                    SizedCachedImage(
                        imageUrl = thumb,
                        contentDescription = null,
                        headers = coverHeaders,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (rowState.watched) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (unavailable) {
                            Icons.Rounded.HourglassEmpty
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = null,
                        tint = if (unavailable) Color.White.copy(alpha = 0.7f) else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (rowState.watched) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 4.dp)
                            .size(16.dp),
                    )
                }
                ep.rating?.let { rating ->
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 4.dp, start = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.7f))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(11.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            String.format(Locale.US, "%.1f", rating),
                            style = AppText.caption.copy(
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 11.sp,
                            ),
                        )
                    }
                }
                if (rowState.inProgress) {
                    ThumbnailProgressBar(
                        fraction = rowState.fraction,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    heading,
                    style = AppText.body.copy(
                        color = titleColor,
                        fontWeight = if (rowState.resume) {
                            FontWeight.ExtraBold
                        } else {
                            FontWeight.Bold
                        },
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        metaLine,
                        style = AppText.caption.copy(color = AppColors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (rowState.resume || ep.filler) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rowState.resume) DetailBadge(l10n.continueBadge)
                        if (ep.filler) DetailBadge(l10n.fillerBadge)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            if (sl.isRegistered<DownloadManager>()) {
                EpisodeDownloadIcon(
                    sourceId = sourceId,
                    showId = showId,
                    episodeId = ep.id,
                    onTap = onDownload,
                )
            } else {
                IconButton(onClick = onDownload) {
                    Icon(
                        Icons.Outlined.FileDownload,
                        contentDescription = l10n.download,
                        tint = AppColors.textPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (desc != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                desc,
                style = AppText.caption.copy(
                    color = AppColors.textSecondary,
                    fontStyle = FontStyle.Italic,
                    lineHeight = (13f * 1.4f).sp,
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Dart `_ChapterRow`: 44x62 portrait cover, title, meta, progress, actions. */
@Composable
private fun ChapterRow(
    ep: Episode,
    number: Int,
    displayTitle: String,
    coverUrl: String?,
    coverHeaders: Map<String, String>?,
    rowState: EpisodeRowState,
    bookmarked: Boolean,
    canBookmark: Boolean,
    onToggleBookmark: () -> Unit,
    downloadSourceId: String,
    onDownload: () -> Unit,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val title = displayTitle.trim().ifEmpty { l10n.chapterLabel(number) }
    val meta = chapterMetaLine(l10n, ep)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTap() }
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 44.dp, height = 62.dp)
                .alpha(if (rowState.watched) 0.45f else 1f)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.surface2),
        ) {
            val art = ep.thumbnail?.takeIf { it.isNotEmpty() } ?: coverUrl
            if (!art.isNullOrEmpty()) {
                SizedCachedImage(
                    imageUrl = art,
                    contentDescription = null,
                    headers = coverHeaders,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = AppText.body.copy(
                    color = if (rowState.watched) {
                        AppColors.textTertiary
                    } else {
                        AppColors.textPrimary
                    },
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    meta,
                    style = AppText.caption.copy(
                        color = if (rowState.watched) {
                            AppColors.textTertiary
                        } else {
                            AppColors.textSecondary
                        },
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (rowState.inProgress && rowState.fraction > 0f) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth(rowState.fraction.coerceIn(0f, 1f))
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(AppColors.accent),
                )
            }
        }
        if (canBookmark) {
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (bookmarked) {
                        l10n.removeChapterBookmark
                    } else {
                        l10n.bookmarkChapter
                    },
                    tint = if (bookmarked) AppColors.accent else AppColors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        ChapterDownloadIcon(
            sourceId = downloadSourceId,
            chapterUrl = ep.url,
            onDownload = onDownload,
        )
    }
}

/** Dart `_ChapterDownloadIcon`: live ring, downloaded check, else download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterDownloadIcon(
    sourceId: String,
    chapterUrl: String,
    onDownload: () -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val downloader = remember { sl.getOrNull<ChapterDownloader>() }
    val store = remember { sl.getOrNull<ChapterDownloadStore>() }
    var deleteSheet by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val id = ChapterDownload.idFor(sourceId, chapterUrl)
    val inFlight = downloader?.inFlightFlow?.collectAsState()?.value
    @Suppress("UNUSED_EXPRESSION") revision
    val live = inFlight?.get(id) ?: downloader?.progressOf(id)
    when {
        live != null -> IconButton(
            onClick = {
                scope.launch {
                    downloader?.cancel(id)
                    revision++
                }
            },
        ) {
            val progress = live.progress.toFloat()
            if (progress > 0f) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(20.dp),
                    color = AppColors.accent,
                    trackColor = AppColors.surface2,
                    strokeWidth = 2.4.dp,
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = AppColors.accent,
                    trackColor = AppColors.surface2,
                    strokeWidth = 2.4.dp,
                )
            }
        }
        store?.isDownloaded(sourceId, chapterUrl) == true -> IconButton(
            onClick = { deleteSheet = true },
        ) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = l10n.downloaded,
                tint = AppColors.accent,
                modifier = Modifier.size(24.dp),
            )
        }
        else -> IconButton(onClick = onDownload) {
            Icon(
                Icons.Outlined.FileDownload,
                contentDescription = l10n.downloadChapter,
                tint = AppColors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
    if (deleteSheet) {
        ModalBottomSheet(
            onDismissRequest = { deleteSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        deleteSheet = false
                        scope.launch {
                            store?.remove(id)
                            revision++
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = AppColors.accent,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    l10n.deleteDownload,
                    style = AppText.body.copy(color = AppColors.accent),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Dart `TagBadge`: accent-soft fill, overline accent text, radius 6. */
@Composable
internal fun DetailBadge(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.accentSoft)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            style = AppText.overline.copy(color = AppColors.accent),
        )
    }
}
