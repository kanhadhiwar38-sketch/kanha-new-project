/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/series_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.Episode
import com.example.core.models.MediaItem
import com.example.core.playback.SeriesCoverMode
import com.example.core.playback.SeriesGroup
import com.example.core.playback.SeriesGroupStore
import com.example.core.repository.CatalogueRepository
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassCircleButton
import com.example.core.ui.FloatingGlassClusterAction
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.FrostedSurface
import com.example.core.ui.SeriesStackedCover
import com.example.core.ui.SizedCachedImage
import com.example.core.ui.useMobileGlassHeader

private const val AUTO_COVER_SENTINEL = "__auto__"

/**
 * Detail view of one user-made series group: blurred hero backdrop,
 * Titles (with ordering & removal), and Episodes tabs across members.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesScreen(
    group: SeriesGroup,
    members: List<MediaItem>,
    onBack: () -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onPlayEpisode: (item: MediaItem, episodes: List<Episode>, index: Int) -> Unit,
    modifier: Modifier = Modifier,
    store: SeriesGroupStore? = sl.getOrNull<SeriesGroupStore>(),
) {
    BackHandler { onBack() }

    val l10n = appStrings()
    val revisionState = store?.revision?.collectAsState()
    val revision = revisionState?.value ?: 0
    val liveGroup = remember(revision, group) {
        store?.all()?.firstOrNull { it.id == group.id } ?: group
    }
    val byKey = remember(members) {
        members.associateBy { "${it.sourceId}::${it.id}" }
    }
    val heroCover = remember(liveGroup, byKey) {
        when (liveGroup.coverMode) {
            SeriesCoverMode.ENTRY -> byKey[liveGroup.coverMemberKey] ?: members.firstOrNull()
            SeriesCoverMode.AUTO, SeriesCoverMode.CUSTOM -> members.firstOrNull()
        }
    }

    val episodesCache = remember { mutableStateMapOf<String, List<Episode>?>() }
    val loadingKeys = remember { mutableStateMapOf<String, Boolean>() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showCoverSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab, liveGroup.memberKeys) {
        if (selectedTab != 1) return@LaunchedEffect
        val repo = sl.getOrNull<CatalogueRepository>() ?: return@LaunchedEffect
        for (k in liveGroup.memberKeys) {
            val item = byKey[k] ?: continue
            val mKey = "${item.sourceId}::${item.id}"
            if (episodesCache.containsKey(mKey) || loadingKeys[mKey] == true) continue
            loadingKeys[mKey] = true
            val eps = runCatching { repo.episodes(item.url, sourceId = item.sourceId) }.getOrNull()
            episodesCache[mKey] = eps ?: emptyList()
            loadingKeys[mKey] = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed blurred hero backdrop
            SeriesBackdrop(cover = heroCover)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "hero") {
                    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, top = statusTop + 80.dp, end = 24.dp, bottom = 20.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 112.dp, height = (112f / 0.7f).dp),
                        ) {
                            SeriesStackedCover(
                                covers = members,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AppColors.surface),
                                ) {
                                    val coverUrl = heroCover?.cover
                                    if (!coverUrl.isNullOrEmpty()) {
                                        SizedCachedImage(
                                            imageUrl = coverUrl,
                                            contentDescription = liveGroup.title,
                                            headers = heroCover.coverHeaders,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = liveGroup.title,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                style = AppText.title.copy(fontSize = 22.sp),
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (liveGroup.memberKeys.size == 1) {
                                    "1 title"
                                } else {
                                    "${liveGroup.memberKeys.size} titles"
                                },
                                style = AppText.body.copy(color = AppColors.textSecondary),
                            )
                        }
                    }
                }

                stickyHeader(key = "tabs") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.bg.copy(alpha = 0.92f)),
                    ) {
                        PrimaryTabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = Color.Transparent,
                            contentColor = AppColors.textPrimary,
                            divider = {},
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text("Titles") },
                                modifier = Modifier.testTag("series_tab_titles"),
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text("Episodes") },
                                modifier = Modifier.testTag("series_tab_episodes"),
                            )
                        }
                    }
                }

                if (selectedTab == 0) {
                    itemsIndexed(
                        items = liveGroup.memberKeys,
                        key = { _, key -> "title_$key" },
                    ) { index, key ->
                        val item = byKey[key]
                        SeriesMemberRow(
                            index = index,
                            totalCount = liveGroup.memberKeys.size,
                            item = item,
                            fallbackTitle = key,
                            onTap = item?.let { { onOpenDetail(it) } },
                            onMoveUp = if (index > 0) {
                                { store?.moveMember(liveGroup.id, key, index - 1) }
                            } else null,
                            onMoveDown = if (index < liveGroup.memberKeys.lastIndex) {
                                { store?.moveMember(liveGroup.id, key, index + 1) }
                            } else null,
                            onRemove = { store?.removeMember(liveGroup.id, key) },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                } else {
                    val memberItems = liveGroup.memberKeys.mapNotNull { byKey[it] }
                    itemsIndexed(
                        items = memberItems,
                        key = { _, item -> "eps_${item.sourceId}::${item.id}" },
                    ) { _, item ->
                        val mKey = "${item.sourceId}::${item.id}"
                        val eps = episodesCache[mKey]
                        val isLoading = loadingKeys[mKey] == true || eps == null
                        MemberEpisodesSection(
                            item = item,
                            episodes = eps,
                            loading = isLoading,
                            onTapEpisode = { list, idx -> onPlayEpisode(item, list, idx) },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }

            // Floating header bar at top
            SeriesTopBar(
                onBack = onBack,
                onRename = { showRenameDialog = true },
                onPickCover = { showCoverSheet = true },
                onDelete = { showDeleteDialog = true },
            )
        }
    }

    if (showRenameDialog) {
        var text by remember(liveGroup.title) { mutableStateOf(liveGroup.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = AppColors.surface,
            title = { Text("Rename series", style = AppText.title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = AppText.body.copy(color = AppColors.textPrimary),
                    modifier = Modifier.fillMaxWidth().testTag("series_rename_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        store?.rename(liveGroup.id, text)
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                ) { Text(l10n.rename) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text(l10n.cancel) }
            },
        )
    }

    if (showCoverSheet) {
        val currentKey = if (liveGroup.coverMode == SeriesCoverMode.ENTRY) {
            liveGroup.coverMemberKey ?: AUTO_COVER_SENTINEL
        } else {
            AUTO_COVER_SENTINEL
        }
        ModalBottomSheet(
            onDismissRequest = { showCoverSheet = false },
            containerColor = AppColors.surface,
        ) {
            SeriesCoverPickerContent(
                members = members,
                currentKey = currentKey,
                onPick = { picked ->
                    if (picked == AUTO_COVER_SENTINEL) {
                        store?.setCoverAuto(liveGroup.id)
                    } else {
                        store?.setCoverEntry(liveGroup.id, picked)
                    }
                    showCoverSheet = false
                },
            )
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = AppColors.surface,
            title = { Text(l10n.deleteSeries, style = AppText.title) },
            text = { Text(l10n.deleteSeriesConfirm, style = AppText.body) },
            confirmButton = {
                Button(
                    onClick = {
                        store?.delete(liveGroup.id)
                        showDeleteDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                ) { Text(l10n.delete) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text(l10n.cancel) }
            },
        )
    }
}

@Composable
private fun SeriesTopBar(
    onBack: () -> Unit,
    onRename: () -> Unit,
    onPickCover: () -> Unit,
    onDelete: () -> Unit,
) {
    if (useMobileGlassHeader) {
        FloatingGlassHeaderBar(
            showBack = true,
            onBack = onBack,
            actions = {
                FloatingGlassClusterAction(
                    icon = Icons.Rounded.Edit,
                    contentDescription = "Rename series",
                    onClick = onRename,
                    testTagName = "series_rename_action",
                )
                FloatingGlassClusterAction(
                    icon = Icons.Outlined.Image,
                    contentDescription = "Change cover",
                    onClick = onPickCover,
                    testTagName = "series_cover_action",
                )
                FloatingGlassClusterAction(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete series",
                    iconColor = AppColors.accent,
                    onClick = onDelete,
                    testTagName = "series_delete_action",
                )
            },
        )
        return
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = statusTop + 8.dp, start = 16.dp, end = 16.dp),
    ) {
        FloatingGlassCircleButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Back",
            onClick = onBack,
        )
        Spacer(modifier = Modifier.weight(1f))
        FloatingGlassCircleButton(
            icon = Icons.Rounded.Edit,
            contentDescription = "Rename series",
            onClick = onRename,
        )
        Spacer(modifier = Modifier.width(10.dp))
        FloatingGlassCircleButton(
            icon = Icons.Outlined.Image,
            contentDescription = "Change cover",
            onClick = onPickCover,
        )
        Spacer(modifier = Modifier.width(10.dp))
        FloatingGlassCircleButton(
            icon = Icons.Outlined.DeleteOutline,
            contentDescription = "Delete series",
            iconColor = AppColors.accent,
            onClick = onDelete,
        )
    }
}

@Composable
private fun SeriesBackdrop(cover: MediaItem?) {
    Box(modifier = Modifier.fillMaxSize()) {
        val url = cover?.cover
        if (!url.isNullOrEmpty()) {
            SizedCachedImage(
                imageUrl = url,
                contentDescription = null,
                headers = cover.coverHeaders,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(40.dp),
            )
        } else {
            Box(Modifier.fillMaxSize().background(AppColors.surface))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.1f))
                .background(
                    Brush.verticalGradient(
                        0f to AppColors.bg.copy(alpha = 0.55f),
                        0.5f to AppColors.bg.copy(alpha = 0.85f),
                        1f to AppColors.bg,
                    ),
                ),
        )
    }
}

@Composable
private fun SeriesMemberRow(
    index: Int,
    totalCount: Int,
    item: MediaItem?,
    fallbackTitle: String,
    onTap: (() -> Unit)?,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = AppColors.surface2,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .shadow(8.dp, RoundedCornerShape(24.dp), clip = false)
            .clip(RoundedCornerShape(24.dp))
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = (64f / 0.7f).dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppColors.surface),
            ) {
                val url = item?.cover
                if (!url.isNullOrEmpty()) {
                    SizedCachedImage(
                        imageUrl = url,
                        contentDescription = item.title,
                        headers = item.coverHeaders,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item?.title ?: fallbackTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.body.copy(
                        color = AppColors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    ),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .background(AppColors.accent.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "Title ${index + 1}",
                        style = AppText.caption.copy(
                            color = AppColors.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        ),
                    )
                }
            }
            if (totalCount > 1) {
                if (onMoveUp != null) {
                    IconButton(onClick = onMoveUp) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Move up",
                            tint = AppColors.textSecondary,
                        )
                    }
                }
                if (onMoveDown != null) {
                    IconButton(onClick = onMoveDown) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Move down",
                            tint = AppColors.textSecondary,
                        )
                    }
                }
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .background(AppColors.surface, CircleShape)
                    .testTag("series_remove_member_$index"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove from series",
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MemberEpisodesSection(
    item: MediaItem,
    episodes: List<Episode>?,
    loading: Boolean,
    onTapEpisode: (List<Episode>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var visibleCount by remember(item.url) { mutableIntStateOf(20) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = item.title,
            style = AppText.body.copy(
                color = AppColors.textPrimary,
                fontWeight = FontWeight.Bold,
            ),
            modifier = Modifier.padding(start = 4.dp, top = 12.dp, end = 4.dp, bottom = 8.dp),
        )
        when {
            loading -> EpisodeListSkeleton()
            episodes.isNullOrEmpty() -> Text(
                text = "No episodes found",
                style = AppText.body.copy(color = AppColors.textSecondary),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            else -> {
                val shown = episodes.take(visibleCount)
                for (i in shown.indices) {
                    SeriesEpisodeRow(
                        episode = shown[i],
                        fallbackImage = item.cover,
                        fallbackHeaders = item.coverHeaders,
                        onTap = { onTapEpisode(episodes, i) },
                    )
                }
                if (shown.size < episodes.size) {
                    TextButton(
                        onClick = { visibleCount += 20 },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("Show more (${episodes.size - shown.size} remaining)")
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesEpisodeRow(
    episode: Episode,
    fallbackImage: String?,
    fallbackHeaders: Map<String, String>?,
    onTap: () -> Unit,
) {
    val thumb = episode.thumbnail ?: fallbackImage
    val headers = if (episode.thumbnail != null) null else fallbackHeaders
    val number = episode.number

    Surface(
        color = AppColors.surface2,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onTap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(112.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.surface),
            ) {
                if (!thumb.isNullOrEmpty()) {
                    SizedCachedImage(
                        imageUrl = thumb,
                        contentDescription = episode.title,
                        headers = headers,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (number != null) {
                        val label = if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()
                        Box(
                            modifier = Modifier
                                .background(AppColors.accent.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "EP $label",
                                style = AppText.caption.copy(
                                    color = AppColors.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                ),
                            )
                        }
                    }
                    if (episode.filler) {
                        Box(
                            modifier = Modifier
                                .background(Color(0xFFFF9800).copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "FILLER",
                                style = AppText.caption.copy(
                                    color = Color(0xFFFF9800),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = episode.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.body.copy(
                        color = AppColors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                val date = episode.date
                if (!date.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = date,
                        style = AppText.caption.copy(color = AppColors.textSecondary),
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeListSkeleton() {
    val transition = rememberInfiniteTransition(label = "episode_skeleton")
    val anim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "episode_skeleton_alpha",
    )
    val color = AppColors.surface2.copy(alpha = 0.3f + 0.25f * anim)
    Column {
        repeat(3) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(112.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(color),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(width = 60.dp, height = 16.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(color),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(color),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeriesCoverPickerContent(
    members: List<MediaItem>,
    currentKey: String,
    onPick: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 8.dp),
    ) {
        Text(
            text = "Choose cover",
            style = AppText.headline,
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 6.dp),
        )
        LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
            item(key = AUTO_COVER_SENTINEL) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(AUTO_COVER_SENTINEL) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    RadioButton(
                        selected = currentKey == AUTO_COVER_SENTINEL,
                        onClick = { onPick(AUTO_COVER_SENTINEL) },
                        colors = RadioButtonDefaults.colors(selectedColor = AppColors.accent),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Automatic", style = AppText.body.copy(color = AppColors.textPrimary))
                }
            }
            itemsIndexed(members, key = { _, m -> "${m.sourceId}::${m.id}" }) { _, m ->
                val mKey = "${m.sourceId}::${m.id}"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(mKey) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    RadioButton(
                        selected = currentKey == mKey,
                        onClick = { onPick(mKey) },
                        colors = RadioButtonDefaults.colors(selectedColor = AppColors.accent),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = (36f / 0.7f).dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(AppColors.surface2),
                    ) {
                        val url = m.cover
                        if (!url.isNullOrEmpty()) {
                            SizedCachedImage(
                                imageUrl = url,
                                contentDescription = m.title,
                                headers = m.coverHeaders,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = m.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.body.copy(color = AppColors.textPrimary),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
