/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/chapter_downloads_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.download.ChapterDownload
import com.example.core.download.ChapterDownloadStatus
import com.example.core.download.ChapterDownloadStore
import com.example.core.download.ChapterDownloader
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.AppDialog
import com.example.core.ui.AppToastController
import com.example.core.ui.EmptyState
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.nativeCoverModel
import com.example.core.ui.posterGridColumns
import java.util.Locale
import kotlinx.coroutines.launch

/** Human size label shared by the video and chapter libraries. */
fun fmtDownloadSize(bytes: Long): String = when {
    bytes >= (1L shl 30) -> String.format(Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= (1L shl 20) -> String.format(Locale.ROOT, "%.0f MB", bytes / (1L shl 20).toDouble())
    bytes >= (1L shl 10) -> String.format(Locale.ROOT, "%.0f KB", bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

/** Small glyph that tells a manga chapter from a novel one at a glance. */
fun chapterIcon(mode: ContentMode): ImageVector =
    if (mode == ContentMode.NOVEL) Icons.Rounded.Article else Icons.Rounded.MenuBook

internal fun chapterMediaItem(chapter: ChapterDownload): MediaItem = MediaItem(
    id = chapter.showId,
    title = chapter.showTitle,
    cover = chapter.cover,
    url = chapter.chapterUrl,
    type = if (chapter.mode == ContentMode.NOVEL) ProviderType.NOVEL else ProviderType.MANGA,
    sourceId = chapter.sourceId,
)

/**
 * Saved chapters for one reading mode. Embedded inside [DownloadsScreen]'s
 * Manga/Novels tabs (poster grid, like Dart) or standalone with its own
 * header + search (expandable groups, like Dart).
 *
 * Tapping a saved chapter reports its show through [onOpenDetail]; Dart
 * pushed the manga/novel reader, which has no callback in this entry
 * signature yet (coordinator gap).
 */
@Composable
fun ChapterDownloadsScreen(
    mode: ContentMode,
    embedded: Boolean = false,
    query: String? = null,
    onBack: () -> Unit = {},
    onOpenDetail: (MediaItem) -> Unit = {},
) {
    val l10n = appStrings()
    val store = remember { sl<ChapterDownloadStore>() }
    val downloader = remember { sl<ChapterDownloader>() }
    val storeRevision by store.revision.collectAsState()
    val inFlight by downloader.inFlightFlow.collectAsState()
    var localQuery by remember { mutableStateOf("") }
    val effectiveQuery = query ?: localQuery
    var openShowKey by remember(mode) { mutableStateOf<String?>(null) }

    @Suppress("UNUSED_EXPRESSION")
    storeRevision
    val all = remember(storeRevision) { store.all() }
    val isNovel = mode == ContentMode.NOVEL

    val content: @Composable () -> Unit = {
        when {
            all.none { it.mode == mode } -> EmptyState(
                icon = if (isNovel) Icons.Outlined.Article else Icons.Outlined.MenuBook,
                message = if (isNovel) {
                    l10n.novelChaptersYouDownloadAppearHere
                } else {
                    l10n.mangaChaptersYouDownloadAppearHere
                },
                modifier = Modifier.fillMaxSize(),
            )
            embedded && openShowKey != null -> DownloadedChaptersDetail(
                showKey = openShowKey!!,
                mode = mode,
                query = effectiveQuery,
                all = all,
                onBack = { openShowKey = null },
                onOpenDetail = onOpenDetail,
            )
            embedded -> EmbeddedChapterLibrary(
                mode = mode,
                query = effectiveQuery,
                all = all,
                inFlight = inFlight,
                onOpenShow = { openShowKey = it },
            )
            else -> Column(modifier = Modifier.fillMaxSize()) {
                ChapterSearchField(
                    query = localQuery,
                    onQueryChange = { localQuery = it },
                )
                ChapterSectionsList(
                    mode = mode,
                    query = effectiveQuery,
                    all = all,
                    inFlight = inFlight,
                    onOpenDetail = onOpenDetail,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (embedded) {
        Box(modifier = Modifier.fillMaxSize()) { content() }
    } else {
        Scaffold(containerColor = AppColors.bg) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                FloatingGlassHeaderBar(
                    title = if (isNovel) l10n.novelDownloads else l10n.mangaDownloads,
                    showBack = true,
                    onBack = onBack,
                )
                Box(modifier = Modifier.weight(1f)) { content() }
            }
        }
    }
}

private fun ChapterDownload.matchesQuery(query: String): Boolean {
    val q = query.trim().lowercase()
    return q.isEmpty() ||
        showTitle.lowercase().contains(q) ||
        chapterTitle.lowercase().contains(q)
}

/** Active (running/queued/failed) chapters for [mode], Dart `_sections` rule. */
private fun activeChapters(
    mode: ContentMode,
    query: String,
    all: List<ChapterDownload>,
    inFlight: Map<String, ChapterDownload>,
): List<ChapterDownload> {
    val live = inFlight.values.filter { it.mode == mode }
    val saved = all.filter { it.mode == mode && it.matchesQuery(query) }
    return live.filter { it.matchesQuery(query) } +
        saved.filter {
            it.id !in inFlight && it.status == ChapterDownloadStatus.FAILED
        }
}

private fun doneByShow(
    mode: ContentMode,
    query: String,
    all: List<ChapterDownload>,
): Map<String, List<ChapterDownload>> {
    val byShow = LinkedHashMap<String, MutableList<ChapterDownload>>()
    for (chapter in all) {
        if (chapter.mode != mode ||
            chapter.status != ChapterDownloadStatus.DONE ||
            !chapter.matchesQuery(query)
        ) {
            continue
        }
        byShow.getOrPut("${chapter.sourceId}|${chapter.showId}") { mutableListOf() }
            .add(chapter)
    }
    return byShow
}

@Composable
private fun EmbeddedChapterLibrary(
    mode: ContentMode,
    query: String,
    all: List<ChapterDownload>,
    inFlight: Map<String, ChapterDownload>,
    onOpenShow: (String) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val store = remember { sl<ChapterDownloadStore>() }
    val active = activeChapters(mode, query, all, inFlight)
    val groups = doneByShow(mode, query, all)
    var pendingDelete by remember { mutableStateOf<List<ChapterDownload>?>(null) }
    var confirmStopAll by remember { mutableStateOf<Int?>(null) }

    if (active.isEmpty() && groups.isEmpty()) {
        EmptyState(
            icon = Icons.Rounded.SearchOff,
            message = l10n.noDownloadsMatchYourSearch,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val running = active.count { it.id in inFlight }
    val failed = active.size - running
    LazyVerticalGrid(
        columns = GridCells.Fixed(posterGridColumns()),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (active.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ChapterSectionHeader(
                    text = l10n.downloadingSection,
                    action = if (running > 0) l10n.stopAllCount(running) else null,
                    onAction = if (running > 0) {
                        { confirmStopAll = running }
                    } else {
                        null
                    },
                    extra = if (failed > 0) l10n.clearFailedCount(failed) else null,
                    onExtra = if (failed > 0) {
                        {
                            scope.launch {
                                val n = sl<ChapterDownloader>().clearFailed()
                                AppToastController.show(l10n.clearedFailedCount(n))
                            }
                        }
                    } else {
                        null
                    },
                )
            }
            items(
                items = active,
                span = { GridItemSpan(maxLineSpan) },
                key = { "active-${it.id}" },
            ) { chapter ->
                ChapterProgressTile(
                    chapter = inFlight[chapter.id] ?: chapter,
                    live = chapter.id in inFlight,
                    compact = true,
                )
            }
        }
        if (groups.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ChapterSectionHeader(text = l10n.downloaded)
            }
            items(
                items = groups.entries.toList(),
                key = { it.key },
            ) { (key, chapters) ->
                val head = chapters.first()
                val bytes = chapters.sumOf { it.bytes }
                DownloadLibraryPoster(
                    title = head.showTitle,
                    cover = head.cover,
                    countLabel = "${chapters.size}",
                    sizeLabel = fmtDownloadSize(bytes),
                    deleteTooltip = l10n.deleteAllChaptersTooltip,
                    onDelete = { pendingDelete = chapters },
                    onOpen = { onOpenShow(key) },
                )
            }
        }
    }

    pendingDelete?.let { chapters ->
        ConfirmDeleteChaptersDialog(
            chapters = chapters,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch { chapters.forEach { store.remove(it.id) } }
            },
        )
    }
    confirmStopAll?.let { count ->
        StopAllChaptersDialog(
            count = count,
            onDismiss = { confirmStopAll = null },
            onConfirm = {
                confirmStopAll = null
                scope.launch { sl<ChapterDownloader>().cancelAll() }
            },
        )
    }
}

@Composable
private fun ChapterSectionsList(
    mode: ContentMode,
    query: String,
    all: List<ChapterDownload>,
    inFlight: Map<String, ChapterDownload>,
    onOpenDetail: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    var expanded by remember(mode) { mutableStateOf<Set<String>>(emptySet()) }
    var confirmStopAll by remember { mutableStateOf<Int?>(null) }

    val active = activeChapters(mode, query, all, inFlight)
    val byShow = doneByShow(mode, query, all)
    val running = active.count { it.id in inFlight }
    val failed = active.size - running

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (active.isNotEmpty()) {
            item(key = "downloading-header") {
                ChapterSectionHeader(
                    text = l10n.downloadingSection,
                    action = if (running > 0) l10n.stopAllCount(running) else null,
                    onAction = if (running > 0) {
                        { confirmStopAll = running }
                    } else {
                        null
                    },
                    extra = if (failed > 0) l10n.clearFailedCount(failed) else null,
                    onExtra = if (failed > 0) {
                        {
                            scope.launch {
                                val n = sl<ChapterDownloader>().clearFailed()
                                AppToastController.show(l10n.clearedFailedCount(n))
                            }
                        }
                    } else {
                        null
                    },
                )
            }
            items(active, key = { "active-${it.id}" }) { chapter ->
                ChapterProgressTile(
                    chapter = inFlight[chapter.id] ?: chapter,
                    live = chapter.id in inFlight,
                    compact = false,
                )
            }
        }
        if (byShow.isNotEmpty()) {
            item(key = "downloaded-header") {
                ChapterSectionHeader(text = l10n.downloaded)
            }
            items(byShow.entries.toList(), key = { it.key }) { (key, chapters) ->
                ChapterGroup(
                    chapters = chapters,
                    expanded = query.trim().isNotEmpty() || key in expanded,
                    onToggle = {
                        expanded = if (key in expanded) expanded - key else expanded + key
                    },
                    onOpenChapter = { onOpenDetail(chapterMediaItem(it)) },
                )
            }
        }
    }

    confirmStopAll?.let { count ->
        StopAllChaptersDialog(
            count = count,
            onDismiss = { confirmStopAll = null },
            onConfirm = {
                confirmStopAll = null
                scope.launch { sl<ChapterDownloader>().cancelAll() }
            },
        )
    }
}

@Composable
private fun ChapterSectionHeader(
    text: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    extra: String? = null,
    onExtra: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.padding(
            start = 16.dp,
            top = 18.dp,
            end = 8.dp,
            bottom = if (action == null) 4.dp else 0.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text.uppercase(),
            style = AppText.overline,
            modifier = Modifier.weight(1f),
        )
        if (extra != null && onExtra != null) {
            TextButton(onClick = onExtra) {
                Text(
                    text = extra,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }
        }
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    text = action,
                    style = AppText.caption.copy(
                        color = AppColors.accent,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
private fun StopAllChaptersDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val l10n = appStrings()
    AppDialog.Confirm(
        title = l10n.stopDownloading,
        message = l10n.stopDownloadingBody(count),
        cancelLabel = l10n.keepGoing,
        confirmLabel = l10n.stopAll,
        destructive = true,
        onCancel = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
private fun ConfirmDeleteChaptersDialog(
    chapters: List<ChapterDownload>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val l10n = appStrings()
    AppDialog.Confirm(
        title = l10n.deleteAllChapters2,
        message = l10n.removeAllChaptersOfShow(
            chapters.size,
            chapters.first().showTitle,
        ),
        confirmLabel = l10n.deleteAll,
        destructive = true,
        onCancel = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
private fun ChapterSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val l10n = appStrings()
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = {
            Text(
                text = l10n.searchDownloads,
                style = AppText.body.copy(color = AppColors.textTertiary),
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = AppColors.textTertiary,
            )
        },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = l10n.clear,
                        tint = AppColors.textTertiary,
                    )
                }
            }
        },
        textStyle = AppText.body.copy(color = AppColors.textPrimary),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = AppColors.surface,
            unfocusedContainerColor = AppColors.surface,
            focusedBorderColor = AppColors.surface,
            unfocusedBorderColor = AppColors.surface,
            cursorColor = AppColors.accent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 6.dp),
    )
}

/**
 * One chapter that's running, queued, or dead. The X cancels a live one and
 * clears a failed one — both end up dropping the record and its files.
 */
@Composable
private fun ChapterProgressTile(
    chapter: ChapterDownload,
    live: Boolean,
    compact: Boolean,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val title = chapter.chapterTitle.trim().ifEmpty { l10n.chapter }
    val subtitle = when {
        !live -> l10n.showTitleWithError(
            chapter.showTitle,
            chapter.error ?: l10n.downloadFailedStatus,
        )
        chapter.status == ChapterDownloadStatus.QUEUED ->
            l10n.showTitleQueued(chapter.showTitle)
        chapter.pageCount > 0 ->
            "${chapter.showTitle} · " +
                l10n.chapterPagesProgress(chapter.pagesDone, chapter.pageCount)
        else -> l10n.showTitleDownloading(chapter.showTitle)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (live) chapterIcon(chapter.mode) else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.size(if (compact) 21.dp else 26.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.body.copy(
                    color = AppColors.textPrimary,
                    fontSize = if (compact) 13.sp else 15.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (live) {
                Spacer(modifier = Modifier.height(6.dp))
                val progress = chapter.progress.toFloat()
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
        IconButton(
            onClick = {
                scope.launch {
                    if (live) {
                        sl<ChapterDownloader>().cancel(chapter.id)
                    } else {
                        sl<ChapterDownloadStore>().remove(chapter.id)
                    }
                }
            },
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = if (live) {
                    l10n.cancelDownloadTooltip
                } else {
                    l10n.removeDownloadTooltip
                },
                tint = AppColors.textSecondary,
            )
        }
    }
}

/** Saved chapters of one show, collapsed by default (standalone layout). */
@Composable
private fun ChapterGroup(
    chapters: List<ChapterDownload>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenChapter: (ChapterDownload) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val store = remember { sl<ChapterDownloadStore>() }
    var pendingDelete by remember { mutableStateOf(false) }
    val head = chapters.first()
    val bytes = chapters.sumOf { it.bytes }
    val ordered = orderedChapters(chapters)

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 62.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AppColors.surface2),
            ) {
                if (!head.cover.isNullOrEmpty()) {
                    AsyncImage(
                        model = nativeCoverModel(head.cover, null),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = head.showTitle,
                    style = AppText.headline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = l10n.chaptersWithSize(chapters.size, fmtDownloadSize(bytes)),
                    style = AppText.caption,
                )
            }
            IconButton(onClick = { pendingDelete = true }) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = l10n.deleteAllChaptersTooltip,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.rotate(if (expanded) 90f else 0f),
            )
        }
        if (expanded) {
            for (chapter in ordered) {
                SavedChapterTile(
                    chapter = chapter,
                    compact = false,
                    onTap = { onOpenChapter(chapter) },
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }

    if (pendingDelete) {
        ConfirmDeleteChaptersDialog(
            chapters = chapters,
            onDismiss = { pendingDelete = false },
            onConfirm = {
                pendingDelete = false
                scope.launch { chapters.forEach { store.remove(it.id) } }
            },
        )
    }
}

/** Reading order: by chapter number when every chapter has one, else saved order. */
internal fun orderedChapters(chapters: List<ChapterDownload>): List<ChapterDownload> {
    val numbered = chapters.all { it.number != null }
    return if (numbered) {
        chapters.sortedBy { it.number ?: 0.0 }
    } else {
        chapters.sortedBy { it.createdAt }
    }
}

/** Downloaded chapters of one show (embedded poster tap target). */
@Composable
private fun DownloadedChaptersDetail(
    showKey: String,
    mode: ContentMode,
    query: String,
    all: List<ChapterDownload>,
    onBack: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val store = remember { sl<ChapterDownloadStore>() }
    var pendingDelete by remember { mutableStateOf(false) }

    val chapters = orderedChapters(
        all.filter { chapter ->
            "${chapter.sourceId}|${chapter.showId}" == showKey &&
                chapter.mode == mode &&
                chapter.status == ChapterDownloadStatus.DONE &&
                chapter.matchesQuery(query)
        },
    )
    if (chapters.isEmpty()) {
        // Everything was deleted under us — Dart popped back to the grid.
        androidx.compose.runtime.LaunchedEffect(showKey) { onBack() }
        return
    }
    val head = chapters.first()
    val bytes = chapters.sumOf { it.bytes }

    Column(modifier = Modifier.fillMaxSize()) {
        FloatingGlassHeaderBar(
            title = if (mode == ContentMode.NOVEL) l10n.novelDownloads else l10n.mangaDownloads,
            showBack = true,
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "summary") {
                DownloadTitleSummary(
                    title = head.showTitle,
                    subtitle = l10n.chaptersWithSize(
                        chapters.size,
                        fmtDownloadSize(bytes),
                    ),
                    cover = head.cover,
                    deleteTooltip = l10n.deleteAllChaptersTooltip,
                    onDelete = { pendingDelete = true },
                )
            }
            items(chapters, key = { it.id }) { chapter ->
                SavedChapterTile(
                    chapter = chapter,
                    compact = true,
                    onTap = { onOpenDetail(chapterMediaItem(chapter)) },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp, end = 20.dp),
                    color = AppColors.hairline,
                )
            }
        }
    }

    if (pendingDelete) {
        ConfirmDeleteChaptersDialog(
            chapters = chapters,
            onDismiss = { pendingDelete = false },
            onConfirm = {
                pendingDelete = false
                scope.launch { chapters.forEach { store.remove(it.id) } }
            },
        )
    }
}

/** One saved chapter — tapping opens it (reader via detail callback). */
@Composable
private fun SavedChapterTile(
    chapter: ChapterDownload,
    compact: Boolean,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumbnail = chapter.thumbnail?.trim()
        if (!thumbnail.isNullOrEmpty()) {
            AsyncImage(
                model = nativeCoverModel(thumbnail, null),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(
                        width = if (compact) 30.dp else 36.dp,
                        height = if (compact) 40.dp else 48.dp,
                    )
                    .clip(RoundedCornerShape(5.dp))
                    .background(AppColors.surface2),
            )
        } else {
            Icon(
                imageVector = chapterIcon(chapter.mode),
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(if (compact) 21.dp else 26.dp),
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.chapterTitle.trim().ifEmpty { l10n.chapter },
                style = AppText.body.copy(
                    color = AppColors.textPrimary,
                    fontSize = if (compact) 13.sp else 15.sp,
                    fontWeight = if (compact) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (chapter.bytes > 0) {
                    fmtDownloadSize(chapter.bytes)
                } else {
                    l10n.downloaded
                },
                style = AppText.caption,
            )
        }
        IconButton(
            onClick = {
                scope.launch { sl<ChapterDownloadStore>().remove(chapter.id) }
            },
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = l10n.delete,
                tint = AppColors.textTertiary,
            )
        }
    }
}
