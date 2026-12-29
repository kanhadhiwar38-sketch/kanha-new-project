/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/downloads_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.download.ChapterDownloadStore
import com.example.core.download.DownloadManager
import com.example.core.download.DownloadPrefs
import com.example.core.download.DownloadRecord
import com.example.core.download.DownloadStatus
import com.example.core.download.downloadDestinationLabel
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.playback.ResumeMark
import com.example.core.playback.ResumeStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.AppDialog
import com.example.core.ui.AppToastController
import com.example.core.ui.EmptyState
import com.example.core.ui.nativeCoverModel
import com.example.core.ui.posterGridColumns
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal fun downloadMediaItem(record: DownloadRecord): MediaItem = MediaItem(
    id = record.showId,
    title = record.showTitle,
    cover = record.cover,
    coverHeaders = record.coverHeaders,
    url = record.showUrl,
    type = ProviderType.ANIME,
    sourceId = record.sourceId,
    malId = record.malId,
)

/**
 * Poster library for saved shows, opening the existing episode controls.
 *
 * Tabs: Episodes / Manga / Novels, search across the active tab, download
 * location label, storage summary strip, per-show poster grid, then a
 * per-show episode list with multi-select delete.
 *
 * Gaps vs Dart (no callback in this entry signature): the download-settings
 * sheet and location picker (settings feature), and offline playback —
 * tapping a finished episode verifies the file (toast if gone, like Dart)
 * then reports the show through [onOpenDetail] until a play callback lands.
 */
@Composable
fun DownloadsScreen(
    onBack: () -> Unit = {},
    onOpenDetail: (MediaItem) -> Unit = {},
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val manager = remember { sl<DownloadManager>() }
    val chapterStore = remember { sl<ChapterDownloadStore>() }
    val records by manager.recordsFlow.collectAsState()
    val chapterRevision by chapterStore.revision.collectAsState()

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var tabIndex by remember { mutableIntStateOf(0) }
    var openShowId by remember { mutableStateOf<String?>(null) }

    // Drop downloads whose file was deleted outside the app. Non-blocking.
    LaunchedEffect(Unit) {
        scope.launch { manager.pruneMissing() }
    }

    BackHandler(enabled = openShowId != null || searching) {
        when {
            openShowId != null -> openShowId = null
            searching -> {
                searching = false
                query = ""
            }
        }
    }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding(),
        ) {
            if (openShowId != null) {
                DownloadedShowDetail(
                    showId = openShowId!!,
                    query = query,
                    records = records,
                    onBack = { openShowId = null },
                    onOpenDetail = onOpenDetail,
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }

            DownloadsHeader(
                searching = searching,
                query = query,
                onQueryChange = { query = it },
                onBack = {
                    if (searching) {
                        searching = false
                        query = ""
                    } else {
                        onBack()
                    }
                },
                onToggleSearch = {
                    searching = !searching
                    if (!searching) query = ""
                },
            )

            // Chapter counts update independently of the video library.
            @Suppress("UNUSED_EXPRESSION")
            chapterRevision
            TabRow(
                selectedTabIndex = tabIndex,
                containerColor = AppColors.bg,
                contentColor = AppColors.accent,
                divider = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(AppColors.hairline),
                    )
                },
                indicator = { positions ->
                    if (tabIndex in positions.indices) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(positions[tabIndex]),
                            height = 2.dp,
                            color = AppColors.accent,
                        )
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Tab(
                    selected = tabIndex == 0,
                    onClick = {
                        tabIndex = 0
                        query = ""
                    },
                    modifier = Modifier.height(34.dp),
                    selectedContentColor = AppColors.accent,
                    unselectedContentColor = AppColors.textSecondary,
                ) {
                    Text(
                        text = l10n.episodes,
                        style = AppText.body.copy(
                            fontSize = 13.sp,
                            fontWeight = if (tabIndex == 0) FontWeight.Bold else FontWeight.Normal,
                        ),
                    )
                }
                listOf(ContentMode.MANGA, ContentMode.NOVEL).forEachIndexed { offset, mode ->
                    val index = offset + 1
                    val count = chapterStore.countDone(mode)
                    Tab(
                        selected = tabIndex == index,
                        onClick = {
                            tabIndex = index
                            query = ""
                        },
                        modifier = Modifier.height(34.dp),
                        selectedContentColor = AppColors.accent,
                        unselectedContentColor = AppColors.textSecondary,
                    ) {
                        Text(
                            text = buildString {
                                append(if (mode == ContentMode.NOVEL) l10n.novels else l10n.modeManga)
                                if (count > 0) append("  $count")
                            },
                            style = AppText.body.copy(
                                fontSize = 13.sp,
                                fontWeight = if (tabIndex == index) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            LocationHeader()

            Box(modifier = Modifier.weight(1f)) {
                when (tabIndex) {
                    0 -> DownloadEntrance(modifier = Modifier.fillMaxSize()) {
                        val groups = groupByShow(records)
                        if (groups.isEmpty()) {
                            EmptyState(
                                icon = Icons.Outlined.Download,
                                message = l10n.episodesYouDownloadAppearHere,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            EpisodePosterGrid(
                                groups = groups,
                                allRecords = records,
                                query = query,
                                onOpenShow = { openShowId = it },
                            )
                        }
                    }
                    1 -> DownloadEntrance(modifier = Modifier.fillMaxSize()) {
                        ChapterDownloadsScreen(
                            mode = ContentMode.MANGA,
                            embedded = true,
                            query = query,
                            onOpenDetail = onOpenDetail,
                        )
                    }
                    else -> DownloadEntrance(modifier = Modifier.fillMaxSize()) {
                        ChapterDownloadsScreen(
                            mode = ContentMode.NOVEL,
                            embedded = true,
                            query = query,
                            onOpenDetail = onOpenDetail,
                        )
                    }
                }
            }
        }
    }
}

private fun groupByShow(
    records: List<DownloadRecord>,
): Map<String, List<DownloadRecord>> {
    val out = LinkedHashMap<String, MutableList<DownloadRecord>>()
    for (record in records) {
        out.getOrPut(record.showId) { mutableListOf() }.add(record)
    }
    return out
}

@Composable
private fun DownloadsHeader(
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onToggleSearch: () -> Unit,
) {
    val l10n = appStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(AppColors.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = l10n.back,
                tint = AppColors.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            if (searching) {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = AppText.body.copy(
                        fontSize = 13.sp,
                        color = AppColors.textPrimary,
                    ),
                    cursorBrush = SolidColor(AppColors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .padding(vertical = 8.dp),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text(
                                text = l10n.searchDownloads,
                                style = AppText.body.copy(
                                    fontSize = 13.sp,
                                    color = AppColors.textTertiary,
                                ),
                            )
                        }
                        inner()
                    },
                )
            } else {
                Column {
                    Text(
                        text = l10n.downloads,
                        style = AppText.headline.copy(fontSize = 15.5.sp),
                    )
                    Text(
                        text = l10n.downloadsSubtitleTv,
                        style = AppText.caption.copy(fontSize = 11.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IconButton(
            onClick = onToggleSearch,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(AppColors.surface2),
        ) {
            Icon(
                imageVector = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                contentDescription = l10n.search,
                tint = AppColors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** "Saving to: folder" label. The picker itself lives in Settings (gap). */
@Composable
private fun LocationHeader() {
    val l10n = appStrings()
    val prefs = remember { DownloadPrefs() }
    val label = downloadDestinationLabel(
        keepPrivate = prefs.keepPrivate,
        locationLabel = prefs.locationLabel,
        publicFallback = l10n.downloadsZangetsu,
    )
    Row(
        modifier = Modifier.padding(start = 20.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Folder,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = AppText.caption.copy(fontSize = 11.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Lowercased text a download is matched against when searching. */
private fun episodeSearchText(record: DownloadRecord): String {
    val number = record.episodeNumber?.toInt()
    return "e${number ?: ""} ${record.episodeTitle}".lowercase()
}

@Composable
private fun EpisodePosterGrid(
    groups: Map<String, List<DownloadRecord>>,
    allRecords: List<DownloadRecord>,
    query: String,
    onOpenShow: (String) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val manager = remember { sl<DownloadManager>() }
    var pendingDelete by remember { mutableStateOf<List<DownloadRecord>?>(null) }

    val q = query.trim().lowercase()
    val done = allRecords.filter { it.status == DownloadStatus.DONE }
    val totalBytes = done.sumOf { it.bytesTotal }
    val shown = mutableListOf<Pair<String, List<DownloadRecord>>>()
    for ((showId, groupRecords) in groups) {
        if (groupRecords.isEmpty()) continue
        val sorted = groupRecords.sortedBy { it.episodeNumber ?: 0.0 }
        val showMatch = sorted.first().showTitle.lowercase().contains(q)
        val episodes = if (q.isEmpty() || showMatch) {
            sorted
        } else {
            sorted.filter { episodeSearchText(it).contains(q) }
        }
        if (episodes.isNotEmpty()) shown.add(showId to sorted)
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(posterGridColumns()),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = l10n.downloadedSummary(done.size, fmtDownloadSize(totalBytes)),
                style = AppText.caption.copy(fontSize = 11.sp),
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
            )
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    message = l10n.noDownloadsMatchYourSearch,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            items(shown, key = { it.first }) { (showId, groupRecords) ->
                DownloadPoster(
                    records = groupRecords,
                    onOpen = { onOpenShow(showId) },
                    onDelete = { pendingDelete = groupRecords },
                )
            }
        }
    }

    pendingDelete?.let { groupRecords ->
        ConfirmDeleteShowDialog(
            records = groupRecords,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch { manager.deleteAll(groupRecords) }
            },
        )
    }
}

@Composable
private fun ConfirmDeleteShowDialog(
    records: List<DownloadRecord>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val l10n = appStrings()
    AppDialog.Confirm(
        title = l10n.deleteAllDownloads,
        message = l10n.removeAllEpisodesOfShow(
            records.size,
            records.first().showTitle,
        ),
        confirmLabel = l10n.deleteAll,
        destructive = true,
        onCancel = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
private fun DownloadPoster(
    records: List<DownloadRecord>,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val l10n = appStrings()
    val head = records.first()
    val done = records.filter { it.status == DownloadStatus.DONE }
    val bytes = done.sumOf { it.bytesTotal }
    val pending = records.filter { it.status != DownloadStatus.DONE }
    val active = pending.filter { it.status == DownloadStatus.DOWNLOADING }
    val current = active.firstOrNull() ?: pending.firstOrNull()
    val status = when (current?.status) {
        DownloadStatus.DOWNLOADING ->
            l10n.downloadProgressPercent((current.progress * 100).roundToInt())
        DownloadStatus.PAUSED ->
            l10n.downloadPausedProgress((current.progress * 100).roundToInt())
        DownloadStatus.FINALIZING -> l10n.downloadFinalizing
        DownloadStatus.QUEUED -> l10n.downloadQueued
        DownloadStatus.WAITING_FOR_NETWORK -> l10n.offlineTitle
        DownloadStatus.RETRYING, DownloadStatus.RESOLVING -> l10n.downloadPreparing
        DownloadStatus.FAILED -> l10n.downloadFailedStatus
        DownloadStatus.UNSUPPORTED -> l10n.notAvailableOfflineYet
        DownloadStatus.CANCELED -> l10n.downloadCanceled
        else -> null
    }
    DownloadLibraryPoster(
        title = head.showTitle,
        cover = head.cover,
        coverHeaders = head.coverHeaders,
        countLabel = "${done.size}/${records.size}",
        sizeLabel = fmtDownloadSize(bytes),
        status = status,
        progress = if (current?.status == DownloadStatus.DOWNLOADING ||
            current?.status == DownloadStatus.PAUSED
        ) {
            current.progress.toFloat()
        } else {
            null
        },
        isDownloading = active.isNotEmpty(),
        deleteTooltip = l10n.deleteAllEpisodesTooltip,
        onOpen = onOpen,
        onDelete = onDelete,
    )
}

/** Per-show episode list with multi-select delete (Dart `_DownloadedShowScreen`). */
@Composable
private fun DownloadedShowDetail(
    showId: String,
    query: String,
    records: List<DownloadRecord>,
    onBack: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val manager = remember { sl<DownloadManager>() }
    val resume = remember { ResumeStore() }

    var selected by remember(showId) { mutableStateOf<Set<String>>(emptySet()) }
    var selecting by remember(showId) { mutableStateOf(false) }
    var busy by remember(showId) { mutableStateOf(false) }
    var pendingDeleteShow by remember { mutableStateOf(false) }
    var pendingDeleteSelected by remember { mutableStateOf(false) }

    val showRecords = records
        .filter { it.showId == showId }
        .sortedBy { it.episodeNumber ?: 0.0 }
    val q = query.trim().lowercase()
    val episodes = when {
        showRecords.isEmpty() -> emptyList()
        q.isEmpty() || showRecords.first().showTitle.lowercase().contains(q) -> showRecords
        else -> showRecords.filter { episodeSearchText(it).contains(q) }
    }
    if (episodes.isEmpty()) {
        LaunchedEffect(showId, records) { onBack() }
        return
    }
    val head = showRecords.first()
    val chosen = episodes.filter { it.id in selected }
    val allSelected = chosen.size == episodes.size
    val done = showRecords.filter { it.status == DownloadStatus.DONE }
    val bytes = done.sumOf { it.bytesTotal }

    BackHandler(enabled = selecting && !busy) {
        selecting = false
        selected = emptySet()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (!busy) {
                        if (selecting) {
                            selecting = false
                            selected = emptySet()
                        } else {
                            onBack()
                        }
                    }
                },
            ) {
                Icon(
                    imageVector = if (selecting) {
                        Icons.Rounded.Close
                    } else {
                        Icons.AutoMirrored.Rounded.ArrowBack
                    },
                    contentDescription = if (selecting) l10n.cancel else l10n.back,
                    tint = AppColors.textPrimary,
                )
            }
            Text(
                text = if (selecting) {
                    l10n.selectedEpisodesOfTotal(chosen.size, episodes.size)
                } else {
                    l10n.downloads
                },
                style = AppText.headline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selecting) {
                IconButton(
                    onClick = {
                        selected = if (allSelected) {
                            emptySet()
                        } else {
                            episodes.map { it.id }.toSet()
                        }
                    },
                    enabled = !busy,
                ) {
                    Icon(
                        imageVector = if (allSelected) {
                            Icons.Rounded.Deselect
                        } else {
                            Icons.Rounded.SelectAll
                        },
                        contentDescription = if (allSelected) l10n.clear else l10n.selectAll,
                        tint = AppColors.textPrimary,
                    )
                }
                IconButton(
                    onClick = { pendingDeleteSelected = true },
                    enabled = !busy && chosen.isNotEmpty(),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = AppColors.accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = l10n.delete,
                            tint = AppColors.textPrimary,
                        )
                    }
                }
            } else {
                IconButton(onClick = { selecting = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Checklist,
                        contentDescription = l10n.selectEpisodes,
                        tint = AppColors.textPrimary,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "summary") {
                DownloadTitleSummary(
                    title = head.showTitle,
                    subtitle = "${l10n.ofTotalDownloaded(done.size, showRecords.size)}" +
                        " · ${fmtDownloadSize(bytes)}",
                    cover = head.cover,
                    coverHeaders = head.coverHeaders,
                    deleteTooltip = l10n.deleteAllEpisodesTooltip,
                    onDelete = if (selecting || busy) {
                        null
                    } else {
                        { pendingDeleteShow = true }
                    },
                )
            }
            item(key = "episodes-header") {
                Text(
                    text = l10n.episodes,
                    style = AppText.body.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            items(episodes, key = { it.id }) { record ->
                DownloadTile(
                    record = record,
                    manager = manager,
                    resume = resume,
                    compact = true,
                    selected = record.id in selected,
                    onSelect = if (selecting) {
                        {
                            if (!busy) {
                                selecting = true
                                selected = if (record.id in selected) {
                                    selected - record.id
                                } else {
                                    selected + record.id
                                }
                            }
                        }
                    } else {
                        null
                    },
                    onLongPress = {
                        if (!busy) {
                            selecting = true
                            selected = if (record.id in selected) {
                                selected - record.id
                            } else {
                                selected + record.id
                            }
                        }
                    },
                    onPlay = { playRecord ->
                        scope.launch {
                            if (!manager.filePresent(playRecord)) {
                                AppToastController.show(l10n.downloadFileGone)
                            } else {
                                onOpenDetail(downloadMediaItem(playRecord))
                            }
                        }
                    },
                )
            }
        }
    }

    if (pendingDeleteShow) {
        ConfirmDeleteShowDialog(
            records = showRecords,
            onDismiss = { pendingDeleteShow = false },
            onConfirm = {
                pendingDeleteShow = false
                scope.launch { manager.deleteAll(showRecords) }
            },
        )
    }
    if (pendingDeleteSelected) {
        AppDialog.Confirm(
            title = l10n.delete,
            message = "${l10n.selectedEpisodesOfTotal(chosen.size, episodes.size)}\n" +
                chosen.firstOrNull()?.showTitle.orEmpty(),
            confirmLabel = l10n.delete,
            destructive = true,
            onCancel = { pendingDeleteSelected = false },
            onConfirm = {
                pendingDeleteSelected = false
                if (!busy && chosen.isNotEmpty()) {
                    busy = true
                    val ids = chosen.map { it.id }.toSet()
                    scope.launch {
                        try {
                            // Refresh records after the dialog: active
                            // downloads may have finished.
                            manager.deleteAll(
                                manager.all.filter { it.id in ids },
                            )
                            selected = emptySet()
                            selecting = false
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
    }
}

/**
 * One downloaded episode row. Tapping a finished row plays it via [onPlay]
 * (Dart launched the player here); long-press / selection mode toggles
 * multi-select. The overflow menu carries pause/resume/retry/cancel/delete
 * exactly as Dart's `_TileMenu`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadTile(
    record: DownloadRecord,
    manager: DownloadManager,
    resume: ResumeStore? = null,
    compact: Boolean = false,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onPlay: (DownloadRecord) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val isDone = record.status == DownloadStatus.DONE
    val active = record.status == DownloadStatus.DOWNLOADING ||
        record.status == DownloadStatus.PAUSED
    val selecting = onSelect != null
    val thumb = record.episodeThumbnail?.trim()?.takeIf { it.isNotEmpty() } ?: record.cover
    val mark = resume?.get(record.sourceId, record.showId, record.episodeId)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected && selecting) AppColors.accentSoft else AppColors.surface)
            .border(
                width = 1.dp,
                color = if (selected && selecting) AppColors.accent else AppColors.hairline,
                shape = RoundedCornerShape(16.dp),
            )
            .combinedClickable(
                onClick = {
                    when {
                        onSelect != null -> onSelect()
                        isDone -> onPlay(record)
                    }
                },
                onLongClick = onLongPress,
            )
            .padding(start = 10.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileThumb(
                url = thumb,
                headers = record.coverHeaders,
                record = record,
                mark = mark,
                width = if (compact) 64.dp else 68.dp,
                selecting = selecting,
                selected = selected,
                onSelect = onSelect,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = episodeLabel(l10n, record),
                    style = AppText.body.copy(
                        color = AppColors.textPrimary,
                        fontSize = if (compact) 13.sp else 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tileSubtitle(l10n, record, manager),
                    style = AppText.caption.copy(
                        color = if (isDone) AppColors.textSecondary else AppColors.accent,
                        fontWeight = if (isDone) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isDone) {
                    Spacer(modifier = Modifier.height(4.dp))
                    WatchMeta(record = record, mark = mark)
                }
                if (active) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val progress = record.progress.toFloat()
                    if (progress > 0f) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = AppColors.accent,
                            trackColor = AppColors.surface2,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = AppColors.accent,
                            trackColor = AppColors.surface2,
                        )
                    }
                }
            }
            if (selecting) {
                Icon(
                    imageVector = if (selected) {
                        Icons.Outlined.CheckCircle
                    } else {
                        Icons.Outlined.Circle
                    },
                    contentDescription = null,
                    tint = if (selected) AppColors.accent else AppColors.textTertiary,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(22.dp),
                )
            } else {
                TileMenu(record = record, manager = manager)
            }
        }
    }
}

private fun episodeLabel(l10n: AppStrings, record: DownloadRecord): String {
    val number = record.episodeNumber?.toInt()
    val title = record.episodeTitle.trim()
    if (number != null) {
        val short = l10n.episodeNumberShort(number)
        if (title.isEmpty() || title == short || title == l10n.episodeLabel(number)) {
            return short
        }
        return l10n.episodeWithTitleDot(number, title)
    }
    val generic = l10n.episodeSemantic(1)
        .replaceFirst(" 1", "")
        .replaceFirst("1", "")
    return if (title.isEmpty() || title == generic) generic else "$generic · $title"
}

private fun tileSubtitle(
    l10n: AppStrings,
    record: DownloadRecord,
    manager: DownloadManager,
): String {
    // A finished torrent is streamed into the user's folder — surface that phase.
    if (record.isTorrent &&
        manager.torrentProgress[record.id]?.status == "copying"
    ) {
        return l10n.savingToYourFolder
    }
    val percent = (record.progress * 100).roundToInt()
    return when (record.status) {
        DownloadStatus.DONE ->
            if (record.bytesTotal > 0) fmtDownloadSize(record.bytesTotal) else l10n.downloaded
        DownloadStatus.DOWNLOADING ->
            (if (record.bytesTotal > 0) {
                l10n.downloadProgressPercentOfSize(
                    percent,
                    fmtDownloadSize(record.bytesTotal),
                )
            } else {
                l10n.downloadProgressPercent(percent)
            }) + torrentSuffix(l10n, record, manager)
        DownloadStatus.PAUSED -> l10n.downloadPausedProgress(percent)
        DownloadStatus.FINALIZING -> l10n.downloadFinalizing
        DownloadStatus.QUEUED -> l10n.downloadQueued
        DownloadStatus.WAITING_FOR_NETWORK -> l10n.offlineTitle
        DownloadStatus.RETRYING, DownloadStatus.RESOLVING -> l10n.downloadPreparing
        DownloadStatus.UNSUPPORTED -> record.error ?: l10n.notAvailableOfflineYet
        DownloadStatus.FAILED -> record.error ?: l10n.downloadFailedStatus
        DownloadStatus.CANCELED -> l10n.downloadCanceled
    }
}

/** " · N peers · X MB/s" for an active torrent download (empty otherwise). */
private fun torrentSuffix(
    l10n: AppStrings,
    record: DownloadRecord,
    manager: DownloadManager,
): String {
    if (!record.isTorrent) return ""
    val progress = manager.torrentProgress[record.id] ?: return ""
    val parts = mutableListOf<String>()
    if (progress.peers > 0) parts.add(l10n.peerCount(progress.peers))
    val speedBps = progress.downloadRateBytesPerSec
    if (speedBps > 0) {
        val mb = speedBps / (1024.0 * 1024.0)
        parts.add(
            if (mb >= 1) {
                l10n.downloadSpeedMbps(String.format(java.util.Locale.ROOT, "%.1f", mb))
            } else {
                l10n.downloadSpeedKbps((speedBps / 1024.0).roundToInt())
            },
        )
    }
    return if (parts.isEmpty()) "" else " · ${parts.joinToString(" · ")}"
}

/** Square episode still with status veil / watch badge / duration chip. */
@Composable
private fun TileThumb(
    url: String?,
    headers: Map<String, String>?,
    record: DownloadRecord,
    mark: ResumeMark?,
    width: androidx.compose.ui.unit.Dp,
    selecting: Boolean,
    selected: Boolean,
    onSelect: (() -> Unit)?,
) {
    val done = record.status == DownloadStatus.DONE
    Box(
        modifier = Modifier
            .size(width)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.surface2),
    ) {
        if (!url.isNullOrEmpty()) {
            AsyncImage(
                model = nativeCoverModel(url, headers),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x8C000000)),
            )
        }
        if (!done && !selecting) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                StatusGlyph(record = record)
            }
        }
        if (done && !selecting) {
            ThumbWatchBadge(mark = mark)
            ThumbDuration(mark = mark)
        }
        if (selecting) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onSelect?.invoke() },
                colors = CheckboxDefaults.colors(
                    checkedColor = AppColors.accent,
                    checkmarkColor = Color.White,
                    uncheckedColor = Color.White,
                ),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun ThumbWatchBadge(mark: ResumeMark?) {
    if (mark == null) return
    if (mark.finished) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AppColors.accent)
                    .padding(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
        return
    }
    if (mark.durationMs <= 0L) return
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0x99000000))
                .padding(9.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun ThumbDuration(mark: ResumeMark?) {
    val totalMs = mark?.durationMs ?: return
    if (totalMs <= 0L) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(5.dp),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Text(
            text = clockLabel(totalMs),
            style = AppText.caption.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xD2000000))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

/** "quality · CC langs · watched / total" under a finished download. */
@Composable
private fun WatchMeta(record: DownloadRecord, mark: ResumeMark?) {
    val l10n = appStrings()
    val quality = record.quality.trim()
    val finished = mark?.finished ?: false
    val hasDuration = (mark?.durationMs ?: 0L) > 0L
    val watched = when {
        mark != null && mark.finished ->
            if (hasDuration) "${clockLabel(mark.durationMs)} ✓" else "✓"
        mark != null && hasDuration ->
            "${clockLabel(mark.positionMs)} / ${clockLabel(mark.durationMs)}"
        else -> null
    }
    val parts = listOfNotNull(
        quality.takeIf { it.isNotEmpty() }
            ?.let { if (it.lowercase() == "best") l10n.best else it },
        if (record.subtitles.isNotEmpty()) ccLabel(record) else null,
        watched,
    )
    if (parts.isEmpty()) return
    Column {
        Text(
            text = parts.joinToString(" · "),
            style = AppText.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val showBar = !finished && mark != null && hasDuration && mark.positionMs > 0L
        if (showBar) {
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = {
                    (mark.positionMs.toFloat() / mark.durationMs.toFloat())
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = AppColors.accent,
                trackColor = AppColors.surface2,
            )
        }
    }
}

private fun ccLabel(record: DownloadRecord): String {
    val langs = LinkedHashSet<String>()
    for (subtitle in record.subtitles) {
        val lang = subtitle.lang.trim()
        if (lang.isEmpty()) continue
        langs.add(lang.take(3).uppercase())
    }
    if (langs.isEmpty()) return "CC"
    val shown = langs.take(2).joinToString(" ")
    return "CC $shown${if (langs.size > 2) " +${langs.size - 2}" else ""}"
}

/** `m:ss` under an hour, `h:mm:ss` from then on — language-neutral. */
private fun clockLabel(durationMs: Long): String {
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:$seconds"
    } else {
        "$minutes:$seconds"
    }
}

@Composable
private fun StatusGlyph(record: DownloadRecord) {
    when (record.status) {
        DownloadStatus.DONE -> Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.size(32.dp),
        )
        DownloadStatus.DOWNLOADING -> {
            val progress = record.progress.toFloat()
            if (progress > 0f) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(26.dp),
                    color = AppColors.accent,
                    trackColor = AppColors.surface2,
                    strokeWidth = 2.4.dp,
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = AppColors.accent,
                    trackColor = AppColors.surface2,
                    strokeWidth = 2.4.dp,
                )
            }
        }
        // Indeterminate on purpose: joining and remuxing report nothing, so a
        // bar frozen at 100% is exactly the lie this state exists to stop.
        DownloadStatus.FINALIZING -> CircularProgressIndicator(
            modifier = Modifier.size(26.dp),
            color = AppColors.accent,
            strokeWidth = 2.4.dp,
        )
        DownloadStatus.PAUSED -> Icon(
            imageVector = Icons.Rounded.PauseCircleOutline,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(30.dp),
        )
        DownloadStatus.UNSUPPORTED -> Icon(
            imageVector = Icons.Outlined.CloudOff,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(26.dp),
        )
        DownloadStatus.FAILED -> Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.size(28.dp),
        )
        DownloadStatus.CANCELED -> Icon(
            imageVector = Icons.Outlined.Cancel,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(26.dp),
        )
        else -> CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = AppColors.textSecondary,
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun TileMenu(record: DownloadRecord, manager: DownloadManager) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }

    data class MenuAction(
        val icon: ImageVector,
        val label: String,
        val run: suspend () -> Unit,
    )

    val actions = buildList {
        if (record.status == DownloadStatus.DOWNLOADING) {
            add(MenuAction(Icons.Rounded.Pause, l10n.pause) { manager.pause(record) })
        }
        if (record.status == DownloadStatus.PAUSED) {
            add(MenuAction(Icons.Rounded.PlayArrow, l10n.resume) { manager.resume(record) })
        }
        if (record.status == DownloadStatus.FAILED && !record.isTorrent) {
            add(MenuAction(Icons.Rounded.Refresh, l10n.retry) { manager.retry(record) })
        }
        if (record.isActive) {
            // Cancel an in-flight download = stop it AND remove it from the
            // list (delete cancels the task, drops the record, clears fallbacks).
            add(MenuAction(Icons.Rounded.Close, l10n.cancel) { manager.delete(record) })
        }
        add(
            MenuAction(Icons.Outlined.DeleteOutline, l10n.delete) {
                manager.delete(record)
            },
        )
    }

    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = null,
                tint = AppColors.textSecondary,
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = AppColors.surface2,
        ) {
            for (action in actions) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.label,
                            style = AppText.body.copy(color = AppColors.textPrimary),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = AppColors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        open = false
                        scope.launch { action.run() }
                    },
                )
            }
        }
    }
}
