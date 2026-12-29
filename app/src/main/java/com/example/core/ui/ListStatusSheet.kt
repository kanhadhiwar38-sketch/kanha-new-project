/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/list_status_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.models.labelFor
import com.example.core.playback.CategoryStore
import com.example.core.playback.ListStatusStore
import com.example.core.playback.MyListStore
import com.example.core.playback.SeriesGroupStore
import com.example.core.repository.CatalogueRepository
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.trackerIdsFromItem
import com.example.core.tv.TvListFocusable
import com.example.core.zmode.ZmodeIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Hooks wired by `features/auth` and `features/home` so `core/ui` sheets can
 * trigger login gating and series grouping without circular imports.
 */
object ListSheetHooks {
    @Volatile
    var isSignedIn: () -> Boolean = { true }

    @Volatile
    var requireLogin: (action: String) -> Boolean = { true }

    @Volatile
    var showSeriesSheet: (@Composable (item: MediaItem, onDismiss: () -> Unit) -> Unit)? = null
}

private val syncBackgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Best-effort tracker push for a library status change or removal. */
fun syncStatusToTrackers(
    item: MediaItem,
    status: WatchStatus?,
    malId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    imdbId: String? = null,
    isAnime: Boolean = item.type == ProviderType.ANIME,
    reading: Boolean = item.type == ProviderType.MANGA || item.type == ProviderType.NOVEL,
    remove: Boolean = false,
) {
    syncBackgroundScope.launch {
        val hub = sl.getOrNull<TrackerHub>() ?: return@launch
        if (!hub.anyConnected) return@launch
        val fromItem = trackerIdsFromItem(item)
        var mal = malId ?: fromItem.malId
        var tmdb = tmdbId ?: fromItem.tmdbId
        var imdb = imdbId ?: item.imdbId
        var isTv = tmdbIsTv || fromItem.tmdbIsTv

        val isZ = item.sourceId == ZmodeIds.SOURCE_ID || ZmodeIds.isZ(item.url)
        val catRepo = sl.getOrNull<CatalogueRepository>()
        if (!isZ && mal == null && tmdb == null && imdb.isNullOrEmpty() && catRepo != null) {
            try {
                val d = catRepo.detail(item.url, sourceId = item.sourceId)
                mal = d.malId
                tmdb = d.tmdbId
                imdb = d.imdbId
                isTv = d.tmdbIsTv
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }

        val title = if (isAnime || reading) item.title else null
        val kind = if (reading) MediaKind.MANGA else MediaKind.ANIME
        try {
            if (remove) {
                hub.removeFromList(
                    malId = mal,
                    title = title,
                    tmdbId = tmdb,
                    tmdbIsTv = isTv,
                    imdbId = imdb,
                    kind = kind,
                )
            } else if (status != null) {
                hub.setStatus(
                    malId = mal,
                    title = title,
                    tmdbId = tmdb,
                    tmdbIsTv = isTv,
                    imdbId = imdb,
                    status = status,
                    kind = kind,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }
}

sealed interface ListStatusPick {
    data class Status(val status: WatchStatus) : ListStatusPick
    data object Categories : ListStatusPick
    data object Series : ListStatusPick
    data object Remove : ListStatusPick
}

/**
 * Orchestrates the "Add to your list" bottom sheet, optional Category & Series
 * child sheets, local [MyListStore]/[ListStatusStore] mutations, and background
 * tracker sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListStatusPickerHost(
    item: MediaItem,
    onDismiss: () -> Unit,
    malId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    imdbId: String? = null,
    onChanged: (() -> Unit)? = null,
    onRemove: (suspend (item: MediaItem, commit: suspend () -> Unit) -> Unit)? = null,
) {
    val myList = remember { sl.getOrNull<MyListStore>() }
    val statusStore = remember { sl.getOrNull<ListStatusStore>() }
    val current = remember(item) { statusStore?.statusOf(item) }
    val inList = remember(item, current) { current != null || (myList?.contains(item) == true) }
    val reading = item.type == ProviderType.MANGA || item.type == ProviderType.NOVEL
    val isAnime = item.type == ProviderType.ANIME

    var showCategories by remember { mutableStateOf(false) }
    var showSeries by remember { mutableStateOf(false) }
    var showMainSheet by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    if (showMainSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = AppColors.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 4.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(AppColors.hairline),
                )
            },
        ) {
            ListStatusSheetContent(
                current = current,
                inList = inList,
                reading = reading,
                showCategories = sl.isRegistered<CategoryStore>(),
                showSeries = sl.isRegistered<SeriesGroupStore>() && ListSheetHooks.showSeriesSheet != null,
                onPick = { pick ->
                    val signedIn = ListSheetHooks.isSignedIn()
                    when (pick) {
                        ListStatusPick.Categories -> {
                            if (!signedIn && !ListSheetHooks.requireLogin("manage My List")) {
                                onDismiss()
                                return@ListStatusSheetContent
                            }
                            showMainSheet = false
                            scope.launch {
                                if (!inList && myList != null) {
                                    myList.add(item)
                                    onChanged?.invoke()
                                }
                                showCategories = true
                            }
                        }
                        ListStatusPick.Series -> {
                            if (!signedIn && !ListSheetHooks.requireLogin("manage My List")) {
                                onDismiss()
                                return@ListStatusSheetContent
                            }
                            showMainSheet = false
                            scope.launch {
                                if (!inList && myList != null) {
                                    myList.add(item)
                                    onChanged?.invoke()
                                }
                                showSeries = true
                            }
                        }
                        ListStatusPick.Remove -> {
                            onDismiss()
                            scope.launch {
                                val commit: suspend () -> Unit = {
                                    myList?.remove(item)
                                    statusStore?.remove(item)
                                    sl.getOrNull<SeriesGroupStore>()?.purgeTitle("${item.sourceId}::${item.id}")
                                    onChanged?.invoke()
                                    syncStatusToTrackers(
                                        item = item,
                                        status = null,
                                        malId = malId,
                                        tmdbId = tmdbId,
                                        tmdbIsTv = tmdbIsTv,
                                        imdbId = imdbId,
                                        isAnime = isAnime,
                                        reading = reading,
                                        remove = true,
                                    )
                                }
                                if (onRemove != null) {
                                    onRemove(item, commit)
                                } else {
                                    commit()
                                }
                            }
                        }
                        is ListStatusPick.Status -> {
                            onDismiss()
                            scope.launch {
                                if (signedIn && myList != null && statusStore != null) {
                                    myList.add(item)
                                    statusStore.setStatus(item, pick.status)
                                    myList.pushStatus(item)
                                }
                                onChanged?.invoke()
                                syncStatusToTrackers(
                                    item = item,
                                    status = pick.status,
                                    malId = malId,
                                    tmdbId = tmdbId,
                                    tmdbIsTv = tmdbIsTv,
                                    imdbId = imdbId,
                                    isAnime = isAnime,
                                    reading = reading,
                                )
                            }
                        }
                    }
                },
            )
        }
    }

    if (showCategories) {
        CategoryPickerSheet(
            item = item,
            onDismiss = {
                showCategories = false
                onDismiss()
            },
        )
    }

    if (showSeries) {
        val seriesSheet = ListSheetHooks.showSeriesSheet
        if (seriesSheet != null) {
            seriesSheet(item) {
                showSeries = false
                onDismiss()
            }
        } else {
            onDismiss()
        }
    }
}

@Composable
fun ListStatusSheetContent(
    current: WatchStatus?,
    inList: Boolean,
    reading: Boolean,
    showCategories: Boolean = false,
    showSeries: Boolean = false,
    onPick: (ListStatusPick) -> Unit,
) {
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val strings = appStrings()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 12.dp),
    ) {
        Text(
            text = "Add to your list",
            style = AppText.headline,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
        )

        WatchStatus.entries.forEachIndexed { idx, status ->
            val selected = current == status
            ListStatusOptionRow(
                icon = iconForWatchStatus(status),
                iconTint = if (selected) AppColors.accent else AppColors.textSecondary,
                label = labelFor(status, reading = reading),
                labelColor = if (selected) AppColors.accent else AppColors.textPrimary,
                labelWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                trailing = if (selected) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = AppColors.accent,
                        )
                    }
                } else {
                    null
                },
                isTv = isTv,
                autofocus = idx == 0,
                testTag = "list_status_${status.key}",
                onTap = { onPick(ListStatusPick.Status(status)) },
            )
        }

        if (showSeries) {
            HorizontalDivider(color = AppColors.hairline)
            ListStatusOptionRow(
                icon = Icons.Rounded.DynamicFeed,
                iconTint = AppColors.textSecondary,
                label = strings.addToSeries,
                labelColor = AppColors.textPrimary,
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                },
                isTv = isTv,
                testTag = "list_status_series",
                onTap = { onPick(ListStatusPick.Series) },
            )
        }

        if (showCategories) {
            HorizontalDivider(color = AppColors.hairline)
            ListStatusOptionRow(
                icon = Icons.Outlined.Folder,
                iconTint = AppColors.textSecondary,
                label = "Categories",
                labelColor = AppColors.textPrimary,
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                },
                isTv = isTv,
                testTag = "list_status_categories",
                onTap = { onPick(ListStatusPick.Categories) },
            )
        }

        if (inList) {
            HorizontalDivider(color = AppColors.hairline)
            ListStatusOptionRow(
                icon = Icons.Outlined.Delete,
                iconTint = AppColors.accent,
                label = "Remove from list",
                labelColor = AppColors.accent,
                isTv = isTv,
                testTag = "list_status_remove",
                onTap = { onPick(ListStatusPick.Remove) },
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ListStatusOptionRow(
    icon: ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    label: String,
    labelColor: androidx.compose.ui.graphics.Color,
    labelWeight: FontWeight = FontWeight.Normal,
    trailing: (@Composable () -> Unit)? = null,
    isTv: Boolean,
    autofocus: Boolean = false,
    testTag: String,
    onTap: () -> Unit,
) {
    val body: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                style = AppText.body.copy(
                    color = labelColor,
                    fontWeight = labelWeight,
                ),
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) trailing()
        }
    }

    if (isTv) {
        TvListFocusable(
            autofocus = autofocus,
            onTap = onTap,
            semanticLabel = label,
            testTag = testTag,
        ) {
            body()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onTap)
                .testTag(testTag),
        ) {
            body()
        }
    }
}

private fun iconForWatchStatus(s: WatchStatus): ImageVector = when (s) {
    WatchStatus.PLANNING -> Icons.Outlined.BookmarkAdd
    WatchStatus.WATCHING -> Icons.Outlined.PlayCircle
    WatchStatus.COMPLETED -> Icons.Outlined.CheckCircle
    WatchStatus.PAUSED -> Icons.Outlined.PauseCircle
    WatchStatus.DROPPED -> Icons.Outlined.Cancel
}
