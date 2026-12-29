/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/episode_player_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.locale.appStrings
import com.example.core.models.AudioKind
import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import com.example.core.playback.ExternalPlayer
import com.example.core.playback.ExternalPlayerInfo
import com.example.core.playback.availableKinds
import com.example.core.playback.sortByQuality
import com.example.core.playback.sourcesForKind
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.flow.StateFlow

/**
 * What a long-press on an episode chose: which player to open it in, this once.
 * An empty [packageName] means the built-in player.
 */
data class PlayerChoice(
    val packageName: String,
    val label: String,
)

/**
 * What the long-press menu was asked to do.
 */
enum class EpisodeAction {
    PICK_PLAYER,
    RELOAD_LINKS,
    TOGGLE_WATCHED,
    MARK_ABOVE_WATCHED,
    PLAY_MIRROR,
    OPEN_IN_BROWSER,
    TOGGLE_BOOKMARK,
    WHERE_TO_WATCH,
}

/**
 * Long-press episode action menu sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeActionSheet(
    episodeLabel: String,
    currentPlayerLabel: String,
    isWatched: Boolean,
    tracksToServices: Boolean,
    canSurveySources: Boolean = false,
    canOpenInBrowser: Boolean = false,
    chapterBookmarked: Boolean? = null,
    reading: Boolean = false,
    onAction: (EpisodeAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = appStrings()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.hairline),
            )
            Text(
                text = episodeLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.headline,
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 8.dp),
            )

            if (!reading) {
                PlayerActionRow(
                    icon = Icons.Outlined.PlayCircle,
                    label = "Play with…",
                    trailingText = currentPlayerLabel,
                    testTag = "episode_action_pick_player",
                    onTap = { onAction(EpisodeAction.PICK_PLAYER) },
                )
                PlayerActionRow(
                    icon = Icons.Rounded.SwapHoriz,
                    label = "Play mirror",
                    subtitle = "Choose the source before it starts",
                    testTag = "episode_action_play_mirror",
                    onTap = { onAction(EpisodeAction.PLAY_MIRROR) },
                )
            }
            if (canSurveySources && !reading) {
                PlayerActionRow(
                    icon = Icons.Rounded.TravelExplore,
                    label = "Where to watch",
                    subtitle = "See which of your sources has this episode",
                    testTag = "episode_action_where_to_watch",
                    onTap = { onAction(EpisodeAction.WHERE_TO_WATCH) },
                )
            }
            if (!reading) {
                PlayerActionRow(
                    icon = Icons.Rounded.Refresh,
                    label = "Reload links",
                    subtitle = "Fetch fresh streams if playback keeps failing",
                    testTag = "episode_action_reload_links",
                    onTap = { onAction(EpisodeAction.RELOAD_LINKS) },
                )
            }

            HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)

            if (chapterBookmarked != null) {
                PlayerActionRow(
                    icon = if (chapterBookmarked) {
                        Icons.Outlined.BookmarkRemove
                    } else {
                        Icons.Outlined.BookmarkAdd
                    },
                    label = if (chapterBookmarked) {
                        strings.removeChapterBookmark
                    } else {
                        strings.bookmarkChapter
                    },
                    testTag = "episode_action_toggle_bookmark",
                    onTap = { onAction(EpisodeAction.TOGGLE_BOOKMARK) },
                )
            }

            PlayerActionRow(
                icon = if (isWatched) {
                    Icons.Rounded.RemoveDone
                } else {
                    Icons.Outlined.CheckCircle
                },
                label = when {
                    reading && isWatched -> "Mark as unread"
                    reading -> "Mark as read"
                    isWatched -> "Mark as unwatched"
                    else -> "Mark as watched"
                },
                subtitle = if (tracksToServices) "Also updates your connected trackers" else null,
                testTag = "episode_action_toggle_watched",
                onTap = { onAction(EpisodeAction.TOGGLE_WATCHED) },
            )

            PlayerActionRow(
                icon = Icons.Rounded.DoneAll,
                label = if (reading) {
                    "Mark this and all above as read"
                } else {
                    "Mark this and all above as watched"
                },
                testTag = "episode_action_mark_above",
                onTap = { onAction(EpisodeAction.MARK_ABOVE_WATCHED) },
            )

            if (reading && canOpenInBrowser) {
                PlayerActionRow(
                    icon = Icons.Rounded.Public,
                    label = "Open in browser",
                    subtitle = "Read it on the source's own site",
                    testTag = "episode_action_open_browser",
                    onTap = { onAction(EpisodeAction.OPEN_IN_BROWSER) },
                )
            }
        }
    }
}

/**
 * Pick which player opens a single episode without rewriting Settings default.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodePlayerSheet(
    episodeLabel: String,
    defaultPackage: String,
    onSelect: (PlayerChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    var installed by remember { mutableStateOf<List<ExternalPlayerInfo>?>(null) }
    LaunchedEffect(Unit) {
        installed = ExternalPlayer().installed()
    }

    val players = installed ?: emptyList()
    val knownPlayers = remember(players) { players.filter { it.known } }
    val otherPlayers = remember(players) { players.filter { !it.known } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.hairline),
            )
            Column(
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 2.dp),
            ) {
                Text(text = "Play episode with", style = AppText.headline)
                Text(
                    text = episodeLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }

            PlayerActionRow(
                icon = Icons.Rounded.PlayCircleFilled,
                label = "Built-in player",
                isDefault = defaultPackage.isEmpty(),
                testTag = "player_choice_builtin",
                onTap = { onSelect(PlayerChoice("", "Built-in")) },
            )
            if (players.isNotEmpty()) {
                PlayerActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = "Ask every time",
                    subtitle = "System app chooser",
                    testTag = "player_choice_chooser",
                    onTap = { onSelect(PlayerChoice("*", "Ask")) },
                )
            }
            for (p in knownPlayers) {
                PlayerActionRow(
                    icon = Icons.Rounded.VideoLibrary,
                    label = p.label,
                    isDefault = defaultPackage == p.packageName,
                    testTag = "player_choice_${p.packageName}",
                    onTap = { onSelect(PlayerChoice(p.packageName, p.label)) },
                )
            }
            if (otherPlayers.isNotEmpty()) {
                Text(
                    text = "Other apps",
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 2.dp),
                )
                for (p in otherPlayers) {
                    PlayerActionRow(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = p.label,
                        isDefault = defaultPackage == p.packageName,
                        testTag = "player_choice_${p.packageName}",
                        onTap = { onSelect(PlayerChoice(p.packageName, p.label)) },
                    )
                }
            }
            if (installed != null && players.isEmpty()) {
                Text(
                    text = "No other video apps installed. VLC, MX Player and Just Player all show up here once installed.",
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 16.dp),
                )
            }
        }
    }
}

private data class MirrorRowEntry(
    val kind: AudioKind,
    val source: VideoSource,
)

/**
 * Pick one of an episode's mirrors, supporting live-streaming link additions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MirrorSheet(
    episodeLabel: String,
    initialSources: List<VideoSource> = emptyList(),
    liveSourcesFlow: StateFlow<List<VideoSource>>? = null,
    loadingMoreFlow: StateFlow<Boolean>? = null,
    lastUsedLabel: String? = null,
    onRetry: (() -> Unit)? = null,
    onSelect: (VideoSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val liveSources by liveSourcesFlow?.collectAsStateWithLifecycle()
        ?: remember(initialSources) { mutableStateOf(initialSources) }
    val loading by loadingMoreFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }

    val trimmedLast = remember(lastUsedLabel) { lastUsedLabel?.trim().orEmpty() }
    val rows = remember(liveSources) {
        buildList {
            for (k in availableKinds(liveSources)) {
                for (s in sortByQuality(sourcesForKind(liveSources, k))) {
                    add(MirrorRowEntry(kind = k, source = s))
                }
            }
        }
    }
    val (lastRows, restRows) = remember(rows, trimmedLast) {
        if (trimmedLast.isEmpty()) {
            emptyList<MirrorRowEntry>() to rows
        } else {
            rows.partition { (it.source.label ?: "").trim() == trimmedLast }
        }
    }

    val countLabel = if (!loading && rows.isNotEmpty()) {
        "${rows.size} ${if (rows.size == 1) "link" else "links"}"
    } else {
        null
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 560.dp)
                .padding(bottom = 8.dp),
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.hairline),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Choose a link", style = AppText.headline)
                    Text(
                        text = episodeLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.caption.copy(color = AppColors.textSecondary),
                    )
                }
                if (countLabel != null) {
                    Text(
                        text = countLabel,
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }

            if (rows.isEmpty() && !loading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No links for this episode",
                        style = AppText.body.copy(color = AppColors.textSecondary),
                    )
                    if (onRetry != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("mirror_sheet_retry"),
                        ) {
                            Text("Retry")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    if (lastRows.isNotEmpty()) {
                        item(key = "section_last") {
                            MirrorSectionHeader("Last used")
                        }
                        itemsIndexed(
                            items = lastRows,
                            key = { idx, item -> "last_${idx}_${item.source.url}" },
                        ) { idx, entry ->
                            if (idx > 0) HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
                            MirrorSourceRow(entry = entry, onSelect = { onSelect(entry.source) })
                        }
                        if (restRows.isNotEmpty()) {
                            item(key = "section_more") {
                                MirrorSectionHeader("More links")
                            }
                        }
                    }
                    itemsIndexed(
                        items = restRows,
                        key = { idx, item -> "rest_${idx}_${item.source.url}" },
                    ) { idx, entry ->
                        if (idx > 0) HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
                        MirrorSourceRow(entry = entry, onSelect = { onSelect(entry.source) })
                    }
                    if (loading) {
                        val count = if (rows.isEmpty()) 3 else 1
                        items(count = count, key = { idx -> "skeleton_$idx" }) {
                            MirrorSkeletonRow()
                        }
                    }
                }
            }

            if (loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = AppColors.textSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (rows.isEmpty()) "Finding links…" else "Finding more links…",
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                    )
                }
            }
        }
    }
}

@Composable
private fun MirrorSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = AppText.caption.copy(
            color = AppColors.textTertiary,
            letterSpacing = 1.1.sp,
            fontSize = 11.sp,
        ),
        modifier = Modifier.padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 2.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MirrorSourceRow(
    entry: MirrorRowEntry,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val s = entry.source
    val trimmedLabel = s.label?.trim().orEmpty()
    val hasLabel = trimmedLabel.isNotEmpty()
    val container = if (s.container == SourceContainer.UNKNOWN) null else s.container.name
    val kindName = if (entry.kind == AudioKind.UNKNOWN) null else entry.kind.name
    val sub = listOfNotNull(container, kindName).joinToString(" · ")
    val quality = if (hasLabel) s.quality else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .combinedClickable(
                onClick = onSelect,
                onLongClick = { copyPlaybackLink(context, s.url) },
            )
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (hasLabel) trimmedLabel else (s.quality ?: s.container.name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(
                    color = AppColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            if (sub.isNotEmpty()) {
                Text(
                    text = sub,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }
        }
        if (quality != null) {
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = quality,
                style = AppText.caption.copy(
                    fontWeight = FontWeight.Bold,
                    color = AppColors.textPrimary,
                ),
            )
        }
    }
}

@Composable
private fun MirrorSkeletonRow() {
    val transition = rememberInfiniteTransition(label = "mirror_skeleton")
    val shift by transition.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mirror_skeleton_shift",
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            AppColors.surface2,
            AppColors.surface2.copy(alpha = 0.5f),
            AppColors.surface2,
        ),
        start = Offset(shift * 200f, 0f),
        end = Offset((shift + 1f) * 200f, 0f),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(width = 140.dp, height = 12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .size(width = 84.dp, height = 9.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(brush),
            )
        }
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(brush),
        )
    }
}

@Composable
private fun PlayerActionRow(
    icon: ImageVector,
    label: String,
    onTap: () -> Unit,
    isDefault: Boolean = false,
    subtitle: String? = null,
    trailingText: String? = null,
    testTag: String? = null,
) {
    val trailing = trailingText ?: if (isDefault) "Default" else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable(onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = AppText.body.copy(color = AppColors.textPrimary),
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = trailing,
                style = AppText.caption.copy(color = AppColors.textSecondary),
            )
        }
    }
}
