/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/downloads_screen_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.download.DownloadManager
import com.example.core.download.DownloadPrefs
import com.example.core.download.DownloadRecord
import com.example.core.download.DownloadStatus
import com.example.core.download.downloadDestinationLabel
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.playback.ResumeStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.AppDialog
import com.example.core.ui.AppToastController
import com.example.core.ui.EmptyState
import com.example.core.ui.nativeCoverModel
import kotlinx.coroutines.launch

/**
 * TV Downloads: a full-screen focusable list of downloaded episodes backed by
 * [DownloadManager]. Mirrors the phone layout and data; only the interaction
 * model changes: each episode row is D-pad focusable and OK opens the action
 * dialog (Play/Pause/Resume/Cancel/Delete as applicable).
 *
 * Play reports the show through [onOpenDetail] after the file check, same
 * gap as the phone screen (no player callback in the entry signature).
 * The location row is read-only here: Dart's TV folder picker depends on
 * the settings feature's picker, which is not ported into this directory.
 */
@Composable
fun DownloadsScreenTv(
    onOpenDetail: (MediaItem) -> Unit = {},
) {
    val l10n = appStrings()
    val manager = remember { sl<DownloadManager>() }
    val resume = remember { ResumeStore() }
    val records by manager.recordsFlow.collectAsState()
    val groups = remember(records) {
        val out = LinkedHashMap<String, MutableList<DownloadRecord>>()
        for (record in records) {
            out.getOrPut(record.showId) { mutableListOf() }.add(record)
        }
        out
    }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                text = l10n.downloads,
                style = AppText.largeTitle,
                modifier = Modifier.padding(start = 48.dp, top = 24.dp, end = 48.dp, bottom = 16.dp),
            )
            TvLocationHeader()
            if (groups.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Download,
                    message = l10n.episodesYouDownloadAppearHere,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(groups.entries.toList(), key = { it.key }) { (_, groupRecords) ->
                        TvShowGroup(
                            records = groupRecords.sortedBy { it.episodeNumber ?: 0.0 },
                            manager = manager,
                            resume = resume,
                            autofocusFirst = groupRecords === groups.values.first(),
                            onOpenDetail = onOpenDetail,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvLocationHeader() {
    val l10n = appStrings()
    val prefs = remember { DownloadPrefs() }
    val label = downloadDestinationLabel(
        keepPrivate = prefs.keepPrivate,
        locationLabel = prefs.locationLabel,
        publicFallback = l10n.downloadsZangetsu,
    )
    Row(
        modifier = Modifier.padding(horizontal = 48.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Folder,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = AppText.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TvShowGroup(
    records: List<DownloadRecord>,
    manager: DownloadManager,
    resume: ResumeStore,
    autofocusFirst: Boolean,
    onOpenDetail: (MediaItem) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val head = records.first()
    val done = records.count { it.status == DownloadStatus.DONE }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var actionRecord by remember { mutableStateOf<DownloadRecord?>(null) }

    Column {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 8.dp),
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
                        model = nativeCoverModel(head.cover, head.coverHeaders),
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
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = l10n.episodesDownloadedOfTotal(done, records.size),
                    style = AppText.caption,
                )
            }
            TvFocusableBox(
                onClick = { confirmDeleteAll = true },
                modifier = Modifier.padding(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = l10n.deleteAllEpisodesTooltip,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        records.forEachIndexed { index, record ->
            TvFocusableBox(
                onClick = { actionRecord = record },
                autofocus = autofocusFirst && index == 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                DownloadTile(
                    record = record,
                    manager = manager,
                    resume = resume,
                    onPlay = { actionRecord = it },
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }

    if (confirmDeleteAll) {
        AppDialog.Confirm(
            title = l10n.deleteAllDownloads,
            message = l10n.removeAllEpisodesOfShow(records.size, head.showTitle),
            confirmLabel = l10n.deleteAll,
            destructive = true,
            onCancel = { confirmDeleteAll = false },
            onConfirm = {
                confirmDeleteAll = false
                scope.launch { manager.deleteAll(records) }
            },
        )
    }

    actionRecord?.let { record ->
        TvDownloadActions(
            record = record,
            manager = manager,
            onDismiss = { actionRecord = null },
            onPlay = {
                actionRecord = null
                scope.launch {
                    if (!manager.filePresent(record)) {
                        AppToastController.show(l10n.downloadFileGone)
                    } else {
                        onOpenDetail(downloadMediaItem(record))
                    }
                }
            },
        )
    }
}

/** D-pad focusable wrapper with an accent focus ring (Dart `TvFocusable`). */
@Composable
private fun TvFocusableBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    autofocus: Boolean = false,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    if (autofocus) {
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (focused) {
                    Modifier.border(2.dp, AppColors.accent, RoundedCornerShape(16.dp))
                } else {
                    Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(focusRequester)
            .focusable()
            .clickable(onClick = onClick),
    ) {
        content()
    }
}

/**
 * TV action dialog for a single download row: only the actions valid for
 * the record's current status, each D-pad focusable.
 */
@Composable
private fun TvDownloadActions(
    record: DownloadRecord,
    manager: DownloadManager,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()

    data class TvAction(
        val label: String,
        val icon: ImageVector,
        val run: () -> Unit,
    )

    val actions = buildList {
        if (record.status == DownloadStatus.DONE) {
            add(TvAction(l10n.play, Icons.Rounded.PlayArrow, onPlay))
        }
        if (record.status == DownloadStatus.DOWNLOADING) {
            add(
                TvAction(l10n.pause, Icons.Rounded.Pause) {
                    scope.launch { manager.pause(record) }
                },
            )
        }
        if (record.status == DownloadStatus.PAUSED) {
            add(
                TvAction(l10n.resume, Icons.Rounded.PlayArrow) {
                    scope.launch { manager.resume(record) }
                },
            )
        }
        if (record.status == DownloadStatus.FAILED && !record.isTorrent) {
            add(
                TvAction(l10n.retry, Icons.Rounded.Refresh) {
                    scope.launch { manager.retry(record) }
                },
            )
        }
        if (record.isActive) {
            add(
                TvAction(l10n.cancel, Icons.Rounded.Close) {
                    scope.launch { manager.delete(record) }
                },
            )
        }
        add(
            TvAction(l10n.delete, Icons.Outlined.DeleteOutline) {
                scope.launch { manager.delete(record) }
            },
        )
    }

    AppDialog.Show(
        title = record.episodeTitle.ifEmpty { record.showTitle },
        actions = emptyList(),
        onDismissRequest = onDismiss,
    ) {
        Column {
            actions.forEachIndexed { index, action ->
                TvFocusableBox(
                    onClick = {
                        onDismiss()
                        action.run()
                    },
                    autofocus = index == 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = AppColors.textPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(text = action.label, style = AppText.headline)
                    }
                }
            }
        }
    }
}
