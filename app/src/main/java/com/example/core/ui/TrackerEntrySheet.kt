/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/tracker_entry_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.anilist.AniListService
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import com.example.core.tracker.trackerIdsFromItem
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.tv.TvListFocusable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Per-card editor for ONE tracker's library entry (AniList / MAL / Simkl / MangaBaka).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackerEntrySheet(
    tracker: Tracker,
    item: MediaItem,
    status: WatchStatus? = null,
    progress: Int? = null,
    score: Double? = null,
    tmdbIsTv: Boolean = false,
    customLists: List<String> = emptyList(),
    isPrivate: Boolean = false,
    onFind: (() -> Unit)? = null,
    onChanged: (() -> Unit)? = null,
    onRemove: (suspend (MediaItem, suspend () -> Unit) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val kind = remember(item.type) {
        when (item.type) {
            ProviderType.MANGA, ProviderType.NOVEL -> MediaKind.MANGA
            ProviderType.ANIME, ProviderType.MOVIE -> MediaKind.ANIME
        }
    }
    val reading = kind == MediaKind.MANGA
    val initProgress = progress ?: 0
    val initScore = (score ?: 0.0).roundToInt().coerceIn(0, 10)

    var selectedStatus by remember(status) { mutableStateOf(status) }
    var currentProgress by remember(initProgress) { mutableIntStateOf(initProgress) }
    var currentScore by remember(initScore) { mutableIntStateOf(initScore) }
    var currentPrivate by remember(isPrivate) { mutableStateOf(isPrivate) }
    var busy by remember { mutableStateOf(false) }
    var showCustomLists by remember { mutableStateOf(false) }

    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun applyChanges() {
        if (busy) return
        val statusChanged = selectedStatus != status
        val progressChanged = currentProgress != initProgress
        val scoreChanged = currentScore != initScore
        val privacyChanged = tracker is AniListService && currentPrivate != isPrivate
        if (!statusChanged && !progressChanged && !scoreChanged && !privacyChanged) {
            onDismiss()
            return
        }
        busy = true
        scope.launch {
            try {
                tracker.updateEntry(
                    malId = item.malId,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    title = item.title,
                    pinnedId = if (tracker is AniListService) item.anilistId?.toString() else null,
                    tmdbIsTv = tmdbIsTv,
                    status = if (statusChanged) selectedStatus else null,
                    score = if (scoreChanged) currentScore.toDouble() else null,
                    progress = if (progressChanged) currentProgress else null,
                    kind = kind,
                    isPrivate = if (privacyChanged) currentPrivate else null,
                )
                onChanged?.invoke()
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                busy = false
                GlobalMessenger.showGlobalSnack("Could not save changes. Please try again.")
            }
        }
    }

    fun removeEntry() {
        if (busy) return
        busy = true
        val commit: suspend () -> Unit = {
            val ids = trackerIdsFromItem(item)
            tracker.removeFromList(
                malId = ids.malId,
                tmdbId = ids.tmdbId,
                imdbId = item.imdbId,
                title = item.title,
                pinnedId = if (tracker is AniListService) item.anilistId?.toString() else null,
                tmdbIsTv = ids.tmdbIsTv || tmdbIsTv,
                kind = kind,
            )
            onChanged?.invoke()
        }
        if (onRemove != null) {
            onDismiss()
            scope.launch { onRemove.invoke(item, commit) }
            return
        }
        scope.launch {
            try {
                commit()
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                busy = false
                GlobalMessenger.showGlobalSnack("Could not remove entry. Please try again.")
            }
        }
    }

    if (showCustomLists && tracker is AniListService) {
        AniListCustomListsSheet(
            service = tracker,
            item = item,
            current = customLists,
            onDismiss = {
                showCustomLists = false
                onChanged?.invoke()
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 62.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AppColors.surface2),
                ) {
                    val cover = item.cover
                    if (!cover.isNullOrEmpty()) {
                        SizedCachedImage(
                            imageUrl = cover,
                            contentDescription = item.title,
                            headers = item.coverHeaders,
                            width = 44.dp,
                            height = 62.dp,
                            contentScale = ContentScale.Crop,
                            placeholder = { Box(Modifier.background(AppColors.surface2)) },
                            error = { Box(Modifier.background(AppColors.surface2)) },
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.headline,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "on ${tracker.displayName}",
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
            Spacer(modifier = Modifier.height(14.dp))

            // Status chips
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    text = "STATUS",
                    style = AppText.caption.copy(
                        color = AppColors.textTertiary,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    ),
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (s in WatchStatus.entries) {
                        val selected = selectedStatus == s
                        val chipContent: @Composable () -> Unit = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (selected) AppColors.accent else AppColors.surface2)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = s.shortLabel,
                                    style = AppText.body.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else AppColors.textSecondary,
                                    ),
                                )
                            }
                        }
                        if (isTv) {
                            TvFocusable(
                                onTap = { if (!busy) selectedStatus = s },
                                variant = if (selected) TvFocusVariant.FLOAT else TvFocusVariant.BOX,
                                scale = 1.0f,
                                borderRadius = 18.dp,
                                semanticLabel = "${s.shortLabel} status",
                                testTag = "tracker_entry_status_${s.key}",
                            ) {
                                chipContent()
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .testTag("tracker_entry_status_${s.key}")
                                    .clickable(enabled = !busy) { selectedStatus = s },
                                contentAlignment = Alignment.Center,
                            ) {
                                chipContent()
                            }
                        }
                    }
                }
            }

            if (tracker is AniListService) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !busy) { currentPrivate = !currentPrivate }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Private on AniList",
                            style = AppText.body.copy(color = AppColors.textPrimary),
                        )
                        Text(
                            text = "Hidden from your public profile and followers",
                            style = AppText.caption,
                        )
                    }
                    Switch(
                        checked = currentPrivate,
                        onCheckedChange = if (busy) null else { v -> currentPrivate = v },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AppColors.accent,
                        ),
                    )
                }

                val customListsSubtitle = if (customLists.isEmpty()) {
                    "Not in any"
                } else {
                    customLists.joinToString(", ")
                }
                TrackerEntryTvRow(
                    isTv = isTv,
                    onTap = { if (!busy) showCustomLists = true },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("tracker_entry_custom_lists")
                            .clickable(enabled = !busy) { showCustomLists = true }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Custom lists",
                                style = AppText.body.copy(color = AppColors.textPrimary),
                            )
                            Text(
                                text = customListsSubtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = AppText.caption,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            TrackerEntryStepperRow(
                label = if (reading) "Chapters read" else "Episodes watched",
                value = currentProgress.toString(),
                isTv = isTv,
                onMinus = if (!busy && currentProgress > 0) {
                    { currentProgress-- }
                } else {
                    null
                },
                onPlus = if (!busy) {
                    { currentProgress++ }
                } else {
                    null
                },
                testTagPrefix = "tracker_entry_progress",
            )

            Spacer(modifier = Modifier.height(14.dp))
            TrackerEntryStepperRow(
                label = "Score",
                value = if (currentScore == 0) "—" else "$currentScore / 10",
                isTv = isTv,
                onMinus = if (!busy && currentScore > 0) {
                    { currentScore-- }
                } else {
                    null
                },
                onPlus = if (!busy && currentScore < 10) {
                    { currentScore++ }
                } else {
                    null
                },
                testTagPrefix = "tracker_entry_score",
            )

            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = ::applyChanges,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 20.dp)
                    .testTag("tracker_entry_apply"),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = "Apply",
                        style = AppText.button.copy(color = Color.White),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (onFind != null) {
                TrackerEntryActionRow(
                    icon = Icons.Rounded.Search,
                    label = "Find to watch",
                    color = AppColors.textPrimary,
                    isTv = isTv,
                    enabled = !busy,
                    testTag = "tracker_entry_find",
                    onTap = {
                        onDismiss()
                        onFind()
                    },
                )
            }
            TrackerEntryActionRow(
                icon = Icons.Outlined.Delete,
                label = "Remove from ${tracker.displayName}",
                color = AppColors.accent,
                isTv = isTv,
                enabled = !busy,
                testTag = "tracker_entry_remove",
                onTap = ::removeEntry,
            )
        }
    }
}

@Composable
private fun TrackerEntryTvRow(
    isTv: Boolean,
    onTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!isTv) {
        content()
    } else {
        TvListFocusable(onTap = onTap) {
            content()
        }
    }
}

@Composable
private fun TrackerEntryActionRow(
    icon: ImageVector,
    label: String,
    color: Color,
    isTv: Boolean,
    enabled: Boolean,
    testTag: String,
    onTap: () -> Unit,
) {
    TrackerEntryTvRow(isTv = isTv, onTap = { if (enabled) onTap() }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag(testTag)
                .clickable(enabled = enabled, onClick = onTap)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(21.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                style = AppText.body.copy(color = color),
            )
        }
    }
}

@Composable
private fun TrackerEntryStepperRow(
    label: String,
    value: String,
    isTv: Boolean,
    onMinus: (() -> Unit)?,
    onPlus: (() -> Unit)?,
    testTagPrefix: String,
) {
    @Composable
    fun StepperBtn(
        icon: ImageVector,
        onTap: (() -> Unit)?,
        semantic: String,
        tag: String,
    ) {
        val visual: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AppColors.surface2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = semantic,
                    tint = if (onTap == null) AppColors.textTertiary else AppColors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (isTv && onTap != null) {
            TvFocusable(
                onTap = onTap,
                variant = TvFocusVariant.BOX,
                scale = 1.12f,
                borderRadius = 17.dp,
                semanticLabel = semantic,
                testTag = tag,
            ) {
                visual()
            }
        } else {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(tag)
                    .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                visual()
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = AppText.body.copy(color = AppColors.textPrimary),
            modifier = Modifier.weight(1f),
        )
        StepperBtn(
            icon = Icons.Rounded.Remove,
            onTap = onMinus,
            semantic = "Decrease $label",
            tag = "${testTagPrefix}_minus",
        )
        Text(
            text = value,
            textAlign = TextAlign.Center,
            style = AppText.body.copy(
                color = AppColors.textPrimary,
                fontWeight = FontWeight.Bold,
            ),
            modifier = Modifier.width(84.dp),
        )
        StepperBtn(
            icon = Icons.Rounded.Add,
            onTap = onPlus,
            semantic = "Increase $label",
            tag = "${testTagPrefix}_plus",
        )
    }
}
