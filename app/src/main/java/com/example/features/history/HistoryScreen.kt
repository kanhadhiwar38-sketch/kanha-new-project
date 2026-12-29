/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/history/history_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.Episode
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.playback.HistoryEntry
import com.example.core.playback.MyListStore
import com.example.core.playback.WatchHistory
import com.example.core.reading.ReadEntry
import com.example.core.reading.ReadHistory
import com.example.core.repository.CatalogueRepository
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.AppDialog
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.ListStatusPickerHost
import com.example.core.ui.MediaInfoSheet
import com.example.core.ui.nativeCoverModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface HistoryInfoTarget {
    data class Watch(val entry: HistoryEntry) : HistoryInfoTarget
    data class Read(val entry: ReadEntry) : HistoryInfoTarget
}

@Composable
fun HistoryScreen(
    initialIndex: Int = 0,
    showBack: Boolean = true,
    onOpenDetail: (MediaItem) -> Unit = {},
    onResumeWatch: (HistoryEntry) -> Unit = {},
    onResumeRead: (ReadEntry, Episode) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val watch = remember { sl<WatchHistory>() }
    val read = remember { sl<ReadHistory>() }
    val repo = remember { sl<CatalogueRepository>() }
    val myList = remember { sl<MyListStore>() }

    var selectedTab by remember { mutableIntStateOf(initialIndex.coerceIn(0, 2)) }
    val readRev by read.revision.collectAsState()
    var animeRev by remember { mutableIntStateOf(0) }

    val animeEntries = remember(animeRev) { watch.all() }
    val mangaEntries = remember(readRev) { read.all().filter { it.type == ProviderType.MANGA } }
    val novelEntries = remember(readRev) { read.all().filter { it.type == ProviderType.NOVEL } }

    var loadingMoreAnime by remember { mutableStateOf(false) }
    var loadingMoreManga by remember { mutableStateOf(false) }
    var loadingMoreNovel by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var infoTarget by remember { mutableStateOf<HistoryInfoTarget?>(null) }
    var listPickerItem by remember { mutableStateOf<MediaItem?>(null) }

    if (showBack) {
        BackHandler { onBack() }
    }

    val activeNotEmpty = when (selectedTab) {
        0 -> animeEntries.isNotEmpty()
        1 -> mangaEntries.isNotEmpty()
        else -> novelEntries.isNotEmpty()
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = {
            FloatingGlassHeaderBar(
                title = l10n.history,
                showBack = showBack,
                onBack = onBack,
                actions = {
                    if (activeNotEmpty) {
                        IconButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.testTag("history_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = l10n.clearAll,
                                tint = AppColors.textPrimary,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = AppColors.bg,
                contentColor = AppColors.accent,
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                        color = AppColors.accent,
                    )
                },
            ) {
                listOf(l10n.modeAnime, l10n.modeManga, l10n.modeNovel).forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = label,
                                color = if (selectedTab == idx) AppColors.accent else AppColors.textSecondary,
                                fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        modifier = Modifier.testTag("history_tab_$idx"),
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    if (animeEntries.isEmpty()) {
                        HistoryEmptyBox("No watch history yet.")
                    } else {
                        val grouped = remember(animeEntries) { groupByDayLabel(animeEntries) { it.updatedAt } }
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize().testTag("history_anime_list"),
                        ) {
                            grouped.forEach { (dayLabel, itemsInDay) ->
                                item(key = "hdr_a_$dayLabel") {
                                    DayHeader(dayLabel)
                                }
                                items(itemsInDay, key = { "${it.sourceId}::${it.showId}" }) { entry ->
                                    WatchHistoryRow(
                                        entry = entry,
                                        onClick = { onResumeWatch(entry) },
                                        onLongClick = { infoTarget = HistoryInfoTarget.Watch(entry) },
                                        onRemove = {
                                            scope.launch {
                                                watch.remove(entry.sourceId, entry.showId)
                                                animeRev++
                                            }
                                        },
                                    )
                                }
                            }
                            if (watch.hasMoreCloudPages()) {
                                item(key = "more_anime") {
                                    LoadMoreRow(
                                        loading = loadingMoreAnime,
                                        onLoadMore = {
                                            scope.launch {
                                                loadingMoreAnime = true
                                                try {
                                                    watch.loadMoreFromCloud()
                                                    animeRev++
                                                } finally {
                                                    loadingMoreAnime = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                1, 2 -> {
                    val type = if (selectedTab == 1) ProviderType.MANGA else ProviderType.NOVEL
                    val entries = if (selectedTab == 1) mangaEntries else novelEntries
                    val loadingMore = if (selectedTab == 1) loadingMoreManga else loadingMoreNovel
                    if (entries.isEmpty()) {
                        HistoryEmptyBox("No reading history yet.")
                    } else {
                        val grouped = remember(entries) { groupByDayLabel(entries) { it.updatedMs } }
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize().testTag("history_reading_list_$selectedTab"),
                        ) {
                            grouped.forEach { (dayLabel, itemsInDay) ->
                                item(key = "hdr_r_${selectedTab}_$dayLabel") {
                                    DayHeader(dayLabel)
                                }
                                items(itemsInDay, key = { "${it.sourceId}::${it.showId}" }) { entry ->
                                    ReadHistoryRow(
                                        entry = entry,
                                        onClick = {
                                            val ch = Episode(
                                                id = entry.chapterId,
                                                title = entry.chapterNumber?.let { l10n.chapterLabel(it.toInt()) } ?: l10n.chapter,
                                                number = entry.chapterNumber,
                                                url = entry.chapterUrl,
                                            )
                                            onResumeRead(entry, ch)
                                        },
                                        onLongClick = { infoTarget = HistoryInfoTarget.Read(entry) },
                                        onRemove = {
                                            scope.launch { read.remove(entry.sourceId, entry.showId) }
                                        },
                                    )
                                }
                            }
                            if (read.hasMoreCloudPages(type)) {
                                item(key = "more_read_$selectedTab") {
                                    LoadMoreRow(
                                        loading = loadingMore,
                                        onLoadMore = {
                                            scope.launch {
                                                if (type == ProviderType.MANGA) loadingMoreManga = true else loadingMoreNovel = true
                                                try {
                                                    read.loadMoreFromCloud(type)
                                                } finally {
                                                    if (type == ProviderType.MANGA) loadingMoreManga = false else loadingMoreNovel = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        val label = when (selectedTab) {
            0 -> l10n.modeAnime
            1 -> l10n.modeManga
            else -> l10n.modeNovel
        }
        AppDialog.Confirm(
            title = l10n.clearKindHistoryTitle(label),
            message = "Clear all $label history? This won’t touch your other tabs.",
            confirmLabel = l10n.clear,
            destructive = true,
            onCancel = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                scope.launch {
                    when (selectedTab) {
                        0 -> {
                            watch.clearAll()
                            animeRev++
                        }
                        1 -> read.clearType(ProviderType.MANGA)
                        else -> read.clearType(ProviderType.NOVEL)
                    }
                }
            },
        )
    }

    when (val target = infoTarget) {
        is HistoryInfoTarget.Watch -> {
            val e = target.entry
            val stub = MediaItem(
                id = e.showId,
                title = e.showTitle,
                cover = e.cover,
                coverHeaders = e.coverHeaders,
                url = e.showUrl,
                type = ProviderType.ANIME,
                sourceId = e.sourceId,
            )
            val pct = (e.progress * 100.0).toInt().coerceIn(0, 100)
            MediaInfoSheet(
                title = e.showTitle,
                cover = e.cover,
                headers = e.coverHeaders,
                loadDetail = { runCatching { repo.detail(e.showUrl, sourceId = e.sourceId) }.getOrNull() },
                inMyList = myList.contains(stub),
                playLabel = l10n.resume,
                progress = e.progress.toFloat(),
                progressLabel = e.episodeNumber?.let { l10n.episodeWatchedPct(it.toInt(), pct) }
                    ?: l10n.percentWatched(pct),
                onPlay = { onResumeWatch(e) },
                onOpenDetail = { onOpenDetail(stub) },
                onToggleMyList = {
                    listPickerItem = stub
                    myList.contains(stub)
                },
                onRemoveFromContinue = {
                    scope.launch {
                        watch.remove(e.sourceId, e.showId)
                        animeRev++
                    }
                },
                onDismiss = { infoTarget = null },
            )
        }
        is HistoryInfoTarget.Read -> {
            val e = target.entry
            val stub = MediaItem(
                id = e.showId,
                title = e.title,
                cover = e.cover,
                coverHeaders = e.coverHeaders,
                url = e.detailUrl,
                type = e.type,
                sourceId = e.sourceId,
            )
            val hasProgress = e.total > 0
            val prog = if (hasProgress) (e.pos.toFloat() / e.total.toFloat()).coerceIn(0f, 1f) else null
            val chLbl = e.chapterNumber?.let { l10n.chapterLabel(it.toInt()) }
            val pctLbl = prog?.let { l10n.percentRead((it * 100).toInt()) }
            MediaInfoSheet(
                title = e.title,
                cover = e.cover,
                headers = e.coverHeaders,
                typeLabel = if (e.type == ProviderType.MANGA) l10n.modeManga else l10n.modeNovel,
                loadDetail = { runCatching { repo.detail(e.detailUrl, sourceId = e.sourceId) }.getOrNull() },
                inMyList = myList.contains(stub),
                playLabel = l10n.resume,
                progress = prog,
                progressLabel = listOfNotNull(chLbl, pctLbl).joinToString("  ·  ").takeIf { it.isNotEmpty() },
                onPlay = {
                    val ch = Episode(
                        id = e.chapterId,
                        title = chLbl ?: l10n.chapter,
                        number = e.chapterNumber,
                        url = e.chapterUrl,
                    )
                    onResumeRead(e, ch)
                },
                onOpenDetail = { onOpenDetail(stub) },
                onToggleMyList = {
                    listPickerItem = stub
                    myList.contains(stub)
                },
                onRemoveFromContinue = {
                    scope.launch { read.remove(e.sourceId, e.showId) }
                },
                onDismiss = { infoTarget = null },
            )
        }
        null -> Unit
    }

    listPickerItem?.let { item ->
        ListStatusPickerHost(
            item = item,
            onDismiss = { listPickerItem = null },
        )
    }
}

@Composable
private fun DayHeader(label: String) {
    Text(
        text = label,
        style = AppText.caption.copy(
            color = AppColors.textSecondary,
            fontWeight = FontWeight.SemiBold,
        ),
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchHistoryRow(
    entry: HistoryEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val l10n = appStrings()
    val pct = (entry.progress * 100.0).toInt().coerceIn(0, 100)
    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("history_watch_${entry.sourceId}_${entry.showId}"),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface),
            ) {
                if (!entry.cover.isNullOrEmpty()) {
                    AsyncImage(
                        model = nativeCoverModel(entry.cover, entry.coverHeaders),
                        contentDescription = entry.showTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.showTitle,
                    style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = entry.episodeNumber?.let { l10n.episodeWatchedPct(it.toInt(), pct) }
                        ?: l10n.percentWatched(pct),
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { entry.progress.toFloat().coerceIn(0f, 1f) },
                    color = AppColors.accent,
                    trackColor = AppColors.surface,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("history_remove_${entry.showId}"),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = l10n.remove, tint = AppColors.textTertiary)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReadHistoryRow(
    entry: ReadEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val l10n = appStrings()
    val hasProgress = entry.total > 0
    val prog = if (hasProgress) (entry.pos.toFloat() / entry.total.toFloat()).coerceIn(0f, 1f) else 0f
    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("history_read_${entry.sourceId}_${entry.showId}"),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface),
            ) {
                if (!entry.cover.isNullOrEmpty()) {
                    AsyncImage(
                        model = nativeCoverModel(entry.cover, entry.coverHeaders),
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(
                        entry.chapterNumber?.let { l10n.chapterLabel(it.toInt()) },
                        if (hasProgress) l10n.percentRead((prog * 100).toInt()) else null,
                    ).joinToString(" · "),
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
                if (hasProgress) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { prog },
                        color = AppColors.accent,
                        trackColor = AppColors.surface,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    )
                }
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("history_read_remove_${entry.showId}"),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = l10n.remove, tint = AppColors.textTertiary)
            }
        }
    }
}

@Composable
private fun LoadMoreRow(loading: Boolean, onLoadMore: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = AppColors.accent, modifier = Modifier.size(24.dp))
        } else {
            OutlinedButton(onClick = onLoadMore) { Text("Load older history") }
        }
    }
}

@Composable
private fun HistoryEmptyBox(message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.History,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(message, style = AppText.body.copy(color = AppColors.textSecondary))
    }
}

private fun <T> groupByDayLabel(items: List<T>, timeMsOf: (T) -> Long): List<Pair<String, List<T>>> {
    val todayCal = Calendar.getInstance()
    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val fmt = SimpleDateFormat.getDateInstance(SimpleDateFormat.MEDIUM, Locale.getDefault())

    val groups = LinkedHashMap<String, MutableList<T>>()
    for (item in items) {
        val ms = timeMsOf(item)
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val label = when {
            sameDay(cal, todayCal) -> "Today"
            sameDay(cal, yesterdayCal) -> "Yesterday"
            else -> fmt.format(Date(ms))
        }
        groups.getOrPut(label) { ArrayList() }.add(item)
    }
    return groups.entries.map { it.key to it.value }
}

private fun sameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
