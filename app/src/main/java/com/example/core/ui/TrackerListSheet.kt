/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/tracker_list_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.models.shortLabelFor
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerBindingStore
import com.example.core.tracker.TrackerEntry
import com.example.core.tracker.TrackerHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class TrackerListRowState(
    val tracker: Tracker,
    val entry: TrackerEntry? = null,
    val pinned: Boolean = false,
)

/**
 * Tracking entry point on phone: one row per connected tracker, each showing
 * what that tracker matched and its own progress, plus a "Sync all at once"
 * button opening the combined [TrackerSyncSheet].
 *
 * Calls [onDismiss] with the applied progress when closed (null when unchanged).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerListSheet(
    title: String,
    isAnime: Boolean,
    reading: Boolean = false,
    malId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    imdbId: String? = null,
    bindingKey: String? = null,
    onDismiss: (appliedProgress: Int?) -> Unit,
) {
    val context = LocalContext.current
    val hub = remember { sl.get<TrackerHub>() }
    val kind = if (reading) MediaKind.MANGA else MediaKind.ANIME
    val mode = if (reading) ContentMode.MANGA else ContentMode.ANIME
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var rows by remember { mutableStateOf<List<TrackerListRowState>>(emptyList()) }
    var pinnedIds by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var appliedProgress by remember { mutableStateOf<Int?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    // Nested sync sheet state (null = closed; Pair(show = true, tracker = null) = combined).
    var syncSheetOpen by remember { mutableStateOf(false) }
    var syncSingleTracker by remember { mutableStateOf<Tracker?>(null) }
    var confirmRemoveRow by remember { mutableStateOf<TrackerListRowState?>(null) }

    LaunchedEffect(reloadNonce, title, reading, malId, tmdbId, imdbId, bindingKey) {
        loading = true
        val pins = if (bindingKey != null) {
            sl.get<TrackerBindingStore>().get(bindingKey)
        } else {
            emptyMap()
        }
        pinnedIds = pins
        val trackers = hub.connectedForMode(mode)
        val entries = coroutineScope {
            trackers.map { t ->
                async {
                    try {
                        t.fetchEntry(
                            malId = malId,
                            title = if (isAnime || reading) title else null,
                            tmdbId = tmdbId,
                            tmdbIsTv = tmdbIsTv,
                            imdbId = imdbId,
                            pinnedId = pins[t.displayName],
                            kind = kind,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
            }.awaitAll()
        }
        rows = trackers.indices.map { idx ->
            val tracker = trackers[idx]
            TrackerListRowState(
                tracker = tracker,
                entry = entries[idx],
                pinned = pins.containsKey(tracker.displayName),
            )
        }
        loading = false
    }

    if (confirmRemoveRow != null) {
        val row = confirmRemoveRow!!
        val name = row.tracker.displayName
        AppDialog.Confirm(
            title = "Remove from $name?",
            message = "$title will be taken off your $name list. Your progress in the app stays as it is.",
            confirmLabel = "Remove",
            destructive = true,
            onCancel = { confirmRemoveRow = null },
            onConfirm = {
                confirmRemoveRow = null
                loading = true
                scope.launch {
                    row.tracker.removeFromList(
                        malId = malId,
                        title = title,
                        tmdbId = tmdbId,
                        tmdbIsTv = tmdbIsTv,
                        imdbId = imdbId,
                        pinnedId = pinnedIds[name],
                        kind = kind,
                    )
                    if (bindingKey != null) {
                        sl.get<TrackerBindingStore>().remove(bindingKey, name)
                    }
                    reloadNonce++
                }
            },
        )
    }

    if (syncSheetOpen) {
        TrackerSyncSheet(
            title = title,
            isAnime = isAnime,
            reading = reading,
            malId = malId,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            bindingKey = bindingKey,
            tracker = syncSingleTracker,
            onDismiss = { progress ->
                val wasCombined = syncSingleTracker == null
                syncSheetOpen = false
                syncSingleTracker = null
                if (progress != null) appliedProgress = progress
                if (wasCombined) {
                    onDismiss(appliedProgress)
                } else {
                    reloadNonce++
                }
            },
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onDismiss(appliedProgress) },
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.textSecondary.copy(alpha = 0.3f)),
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = "Tracking", style = AppText.title)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.caption,
            )
            Spacer(modifier = Modifier.height(14.dp))

            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                rows.isEmpty() -> {
                    Text(
                        text = "No trackers connected.\nConnect one in Settings → Connections.",
                        textAlign = TextAlign.Center,
                        style = AppText.body.copy(color = AppColors.textSecondary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                    )
                }

                else -> {
                    for (row in rows) {
                        TrackerListRowItem(
                            row = row,
                            reading = reading,
                            onTap = {
                                syncSingleTracker = row.tracker
                                syncSheetOpen = true
                            },
                            onOpenInBrowser = {
                                val url = row.entry?.url ?: return@TrackerListRowItem
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            onCopyLink = {
                                val url = row.entry?.url ?: return@TrackerListRowItem
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("Tracker URL", url))
                                GlobalMessenger.showGlobalSnack("Link copied")
                            },
                            onRemove = { confirmRemoveRow = row },
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            syncSingleTracker = null
                            syncSheetOpen = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.accent,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("tracker_list_sync_all"),
                    ) {
                        Text(
                            text = "Sync all at once",
                            style = AppText.button.copy(color = Color.White),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackerListRowItem(
    row: TrackerListRowState,
    reading: Boolean,
    onTap: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onCopyLink: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val entry = row.entry
    val onList = entry?.onList == true
    val hasUrl = !entry?.url.isNullOrEmpty()
    val matched = entry?.title?.takeIf { it.isNotEmpty() }
    val subtitle = if (onList && entry != null) {
        trackerListSubtitleFor(entry, reading)
    } else if (matched != null) {
        "Not on your list"
    } else {
        "Add tracking"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .testTag("tracker_list_row_${row.tracker.displayName}")
            .clickable(onClick = onTap)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackerBadge(name = row.tracker.displayName, size = 36.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.tracker.displayName,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
                if (row.pinned) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "Pinned match",
                        tint = AppColors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = matched ?: "Add tracking",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(
                    color = AppColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            if (matched != null) {
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption,
                )
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("tracker_list_menu_${row.tracker.displayName}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "${row.tracker.displayName} options",
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = AppColors.surface,
            ) {
                DropdownMenuItem(
                    text = { Text("Open in browser") },
                    enabled = hasUrl,
                    onClick = {
                        menuExpanded = false
                        onOpenInBrowser()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Copy link") },
                    enabled = hasUrl,
                    onClick = {
                        menuExpanded = false
                        onCopyLink()
                    },
                )
                if (onList) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Remove tracking",
                                color = AppColors.accent,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}

private fun trackerListSubtitleFor(entry: TrackerEntry, reading: Boolean): String {
    val bits = ArrayList<String>()
    entry.status?.let { bits.add(shortLabelFor(it, reading = reading)) }
    val progress = entry.progress
    if (progress != null) {
        val total = if (reading) entry.chapters else entry.maxEpisodes
        bits.add(if (total != null && total > 0) "$progress/$total" else "$progress")
    }
    val score = entry.score
    if (score != null && score > 0.0) {
        bits.add(score.toInt().toString())
    }
    return if (bits.isEmpty()) "On your list" else bits.joinToString(" · ")
}
