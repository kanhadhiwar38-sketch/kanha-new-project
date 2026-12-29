/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/my_list_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.contentModeLabel
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.playback.ListCategory
import com.example.core.playback.PlaybackPrefs
import com.example.core.prefs.ListSort
import com.example.core.prefs.listSortLabel
import com.example.core.prefs.optionsFor
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import com.example.core.ui.FloatingGlassPill
import com.example.core.ui.GlassPrefs
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.launch

@Composable
internal fun MyListHeader(
    pinnedTracker: Tracker?,
    activeTracker: Tracker?,
    selectedKind: ContentMode,
    scrollOffsetPx: Float,
    searching: Boolean,
    query: String,
    isMyList: Boolean,
    activeSort: ListSort,
    sortDesc: Boolean,
    shuffleAvailable: Boolean,
    onToggleSearch: () -> Unit,
    onShuffle: () -> Unit,
    onArrangeTabs: () -> Unit,
    onSelectSort: (ListSort) -> Unit,
    onOpenTrackerSwitch: () -> Unit,
) {
    val l10n = appStrings()
    val hub = sl.getOrNull<TrackerHub>()
    val authCubit = sl.getOrNull<AuthCubit>()
    val authState by (authCubit?.state?.collectAsState() ?: remember { mutableStateOf(null) })
    val glassRev by GlassPrefs.revision.collectAsState()
    val posterRev by PlaybackPrefs.posterRevision.collectAsState()
    val progress = (scrollOffsetPx / 48f).coerceIn(0f, 1f)

    val display = pinnedTracker ?: activeTracker
    val who = display?.viewerName
    val title = when {
        display == null -> "Zangetsu List"
        who.isNullOrEmpty() -> display.displayName
        else -> "${display.displayName} · $who"
    }
    val subtitle = if (display == null) {
        l10n.yourSavedTitles
    } else {
        when (selectedKind) {
            ContentMode.MANGA -> l10n.yourSavedMangaList
            ContentMode.NOVEL -> l10n.yourSavedNovelList
            ContentMode.ANIME -> l10n.yourSavedAnimeList
        }
    }

    val avatarUrl = display?.viewerAvatar ?: authState?.avatarUrl
    val avatarLetter = display?.displayName?.firstOrNull()?.toString() ?: "Z"

    val headerRow: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            HeaderAvatar(url = avatarUrl, letter = avatarLetter)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.title.copy(fontSize = 15.5.sp),
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption.copy(
                        color = AppColors.textTertiary,
                        fontSize = 11.sp,
                    ),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            HeaderPillIcon(
                icon = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                contentDescription = l10n.search2,
                active = query.isNotEmpty(),
                testTag = "mylist_search_toggle",
                onClick = onToggleSearch,
            )
            LibraryOptionsMenuButton(
                isMyList = isMyList,
                activeSort = activeSort,
                sortDesc = sortDesc,
                shuffleAvailable = shuffleAvailable,
                posterRev = posterRev,
                onShuffle = onShuffle,
                onArrangeTabs = onArrangeTabs,
                onSelectSort = onSelectSort,
            )
            if (pinnedTracker == null && hub != null && hub.connected.isNotEmpty()) {
                HeaderPillIcon(
                    icon = Icons.Rounded.SwapHoriz,
                    contentDescription = "Switch tracker",
                    active = activeTracker != null,
                    testTag = "mylist_switch_tracker",
                    onClick = onOpenTrackerSwitch,
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 10.dp),
    ) {
        if (!GlassPrefs.glass) {
            val shape = RoundedCornerShape(26.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, shape, ambientColor = AppColors.accent.copy(alpha = 0.1f))
                    .clip(shape)
                    .background(AppColors.surface.copy(alpha = 0.72f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
                    .padding(start = 10.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
            ) {
                headerRow()
            }
        } else {
            FloatingGlassPill(
                cornerRadius = 26.dp,
                padding = PaddingValues(start = 10.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
                scrollProgress = progress,
                height = 56.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.align(Alignment.Center)) {
                    headerRow()
                }
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION")
    glassRev
}

@Composable
private fun HeaderAvatar(url: String?, letter: String) {
    val fallback: @Composable () -> Unit = {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.accent),
        ) {
            Text(
                text = letter,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp,
            )
        }
    }
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(AppColors.surface2)
            .border(1.5.dp, AppColors.accent.copy(alpha = 0.35f), CircleShape),
    ) {
        if (!url.isNullOrEmpty()) {
            SubcomposeAsyncImage(
                model = url,
                contentDescription = letter,
                contentScale = ContentScale.Crop,
                loading = { fallback() },
                error = { fallback() },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            fallback()
        }
    }
}

@Composable
private fun HeaderPillIcon(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) AppColors.accentSoft else AppColors.surface2)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = AppColors.accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun LibraryOptionsMenuButton(
    isMyList: Boolean,
    activeSort: ListSort,
    sortDesc: Boolean,
    shuffleAvailable: Boolean,
    posterRev: Int,
    onShuffle: () -> Unit,
    onArrangeTabs: () -> Unit,
    onSelectSort: (ListSort) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }

    Box {
        HeaderPillIcon(
            icon = Icons.Rounded.MoreVert,
            contentDescription = l10n.more,
            active = expanded,
            testTag = "mylist_options_menu",
            onClick = { expanded = !expanded },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(AppColors.surface2),
        ) {
            DropdownMenuItem(
                enabled = shuffleAvailable,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        tint = if (shuffleAvailable) AppColors.textSecondary else AppColors.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                text = { Text(l10n.shuffle) },
                onClick = {
                    expanded = false
                    onShuffle()
                },
            )
            if (!isMyList) {
                val showBehind = remember(posterRev) {
                    sl.getOrNull<PlaybackPrefs>()?.posterBehindBadge ?: true
                }
                DropdownMenuItem(
                    leadingIcon = {
                        if (showBehind) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Spacer(Modifier.size(18.dp))
                        }
                    },
                    text = { Text(l10n.newEpisodeBadges) },
                    onClick = {
                        expanded = false
                        val prefs = sl.getOrNull<PlaybackPrefs>()
                        if (prefs != null) {
                            scope.launch { prefs.posterBehindBadge = !showBehind }
                        }
                    },
                )
            }
            if (isMyList) {
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    text = { Text("Arrange tabs") },
                    onClick = {
                        expanded = false
                        onArrangeTabs()
                    },
                )
            }
            HorizontalDivider(color = AppColors.hairline)
            Text(
                text = l10n.sortBy,
                style = AppText.caption.copy(
                    color = AppColors.textTertiary,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            for (option in optionsFor(isMyList = isMyList)) {
                val selected = option == activeSort
                DropdownMenuItem(
                    leadingIcon = {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Spacer(Modifier.size(18.dp))
                        }
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = if (sortDesc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else null,
                    text = {
                        Text(
                            text = listSortLabel(option),
                            color = if (selected) AppColors.accent else AppColors.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectSort(option)
                    },
                )
            }
        }
    }
}

@Composable
internal fun MyListSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val l10n = appStrings()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(AppColors.surface)
            .padding(horizontal = 14.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = l10n.search2,
                    style = AppText.body.copy(color = AppColors.textTertiary),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = AppText.body.copy(color = AppColors.textPrimary),
                cursorBrush = SolidColor(AppColors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mylist_search_input"),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun MyListKindTabs(
    kinds: List<ContentMode>,
    selected: ContentMode,
    onSelect: (ContentMode) -> Unit,
) {
    val l10n = appStrings()
    if (kinds.isEmpty()) return
    val idx = kinds.indexOf(selected).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 10.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(AppColors.surface2)
            .padding(4.dp),
    ) {
        val segWidth = maxWidth / kinds.size
        val indicatorOffset by animateDpAsState(
            targetValue = segWidth * idx,
            animationSpec = tween(durationMillis = 220),
            label = "kind_tab_offset",
        )
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segWidth)
                .fillMaxHeight()
                .background(AppColors.accent, RoundedCornerShape(19.dp)),
        )
        Row(modifier = Modifier.fillMaxSize()) {
            for (k in kinds) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(19.dp))
                        .clickable { onSelect(k) }
                        .testTag("mylist_kind_${k.name.lowercase()}"),
                ) {
                    Text(
                        text = contentModeLabel(l10n, k),
                        style = AppText.body.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected == k) Color.White else AppColors.textSecondary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun CreateCategoryDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    val l10n = appStrings()
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        title = { Text(l10n.newCategory, style = AppText.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(l10n.personaGym) },
                textStyle = AppText.body.copy(color = AppColors.textPrimary),
                modifier = Modifier.fillMaxWidth().testTag("new_category_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(text) },
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
            ) { Text(l10n.create) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(l10n.cancel) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManageCategorySheet(
    category: ListCategory,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val l10n = appStrings()
    var showRenameDialog by remember { mutableStateOf(false) }

    if (showRenameDialog) {
        var text by remember(category.name) { mutableStateOf(category.name) }
        AlertDialog(
            onDismissRequest = {
                showRenameDialog = false
                onDismiss()
            },
            containerColor = AppColors.surface,
            title = { Text(l10n.renameCategory, style = AppText.title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = AppText.body.copy(color = AppColors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRenameDialog = false
                        onRename(text)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                ) { Text(l10n.rename) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRenameDialog = false
                        onDismiss()
                    },
                ) { Text(l10n.cancel) }
            },
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(
                text = category.name,
                style = AppText.title,
                modifier = Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 8.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { showRenameDialog = true }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null, tint = AppColors.textSecondary)
                Spacer(Modifier.width(16.dp))
                Text(l10n.rename, style = AppText.body.copy(color = AppColors.textPrimary))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { onDelete() }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = AppColors.accent)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(l10n.deleteCategory, style = AppText.body.copy(color = AppColors.accent))
                    Text(
                        text = l10n.yourTitlesStayOnlyTheLabelGoes,
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                    )
                }
            }
        }
    }
}
