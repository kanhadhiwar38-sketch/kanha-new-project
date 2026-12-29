/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/episode_download_icon.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.download.DownloadManager
import com.example.core.download.DownloadRecord
import com.example.core.download.DownloadStatus
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.launch

/**
 * Per-episode download glyph for episode lists. While a download is live
 * (or paused/queued/resolving), tapping the ring opens a Pause/Cancel menu
 * instead of re-opening the server picker ([onTap]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeDownloadIcon(
    sourceId: String,
    showId: String,
    episodeId: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val manager = remember { sl<DownloadManager>() }
    val records by manager.recordsFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var menuRecord by remember { mutableStateOf<DownloadRecord?>(null) }

    // recordsFlow is the live trigger; recordFor reads the manager's map.
    @Suppress("UNUSED_EXPRESSION")
    records
    val rec = manager.recordFor(sourceId, showId, episodeId)
    val status = rec?.status
    val inProgress = rec != null && (
        status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.PAUSED ||
            status == DownloadStatus.QUEUED ||
            status == DownloadStatus.RESOLVING
        )

    val label = when (status) {
        DownloadStatus.DONE -> l10n.downloaded
        DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED,
        DownloadStatus.WAITING_FOR_NETWORK, DownloadStatus.RETRYING,
        DownloadStatus.FINALIZING, DownloadStatus.QUEUED,
        DownloadStatus.RESOLVING -> l10n.downloading
        DownloadStatus.UNSUPPORTED -> l10n.downloadUnsupported
        DownloadStatus.FAILED -> l10n.retryDownload
        else -> l10n.downloadEpisode
    }

    IconButton(
        onClick = { if (inProgress) menuRecord = rec else onTap() },
        modifier = modifier,
    ) {
        when (status) {
            DownloadStatus.DONE -> Icon(
                imageVector = Icons.Rounded.DownloadDone,
                contentDescription = label,
                tint = AppColors.accent,
                modifier = Modifier.size(24.dp),
            )
            DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED -> {
                val progress = (rec?.progress ?: 0.0).toFloat()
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
            DownloadStatus.WAITING_FOR_NETWORK, DownloadStatus.RETRYING,
            DownloadStatus.FINALIZING, DownloadStatus.QUEUED,
            DownloadStatus.RESOLVING -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = AppColors.textSecondary,
                strokeWidth = 2.dp,
            )
            DownloadStatus.UNSUPPORTED -> Icon(
                imageVector = Icons.Outlined.CloudOff,
                contentDescription = label,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(22.dp),
            )
            DownloadStatus.FAILED -> Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = label,
                tint = AppColors.accent,
                modifier = Modifier.size(24.dp),
            )
            else -> Icon(
                imageVector = Icons.Outlined.FileDownload,
                contentDescription = label,
                tint = AppColors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }

    val target = menuRecord
    if (target != null) {
        val paused = target.status == DownloadStatus.PAUSED
        ModalBottomSheet(
            onDismissRequest = { menuRecord = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.surface,
        ) {
            Column(modifier = Modifier.padding(bottom = 16.dp)) {
                TextButton(
                    onClick = {
                        menuRecord = null
                        scope.launch {
                            if (paused) manager.resume(target) else manager.pause(target)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            tint = AppColors.textPrimary,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = if (paused) l10n.resumeDownload else l10n.pauseDownload,
                            style = AppText.body.copy(color = AppColors.textPrimary),
                        )
                    }
                }
                TextButton(
                    onClick = {
                        menuRecord = null
                        scope.launch { manager.cancel(target) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = AppColors.accent,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = l10n.cancelDownload,
                            style = AppText.body.copy(color = AppColors.accent),
                        )
                    }
                }
            }
        }
    }
}
