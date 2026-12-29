/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/lists_hub_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.trackerSupportsVideo
import com.example.core.ui.FloatingGlassHeaderBar
import java.util.Locale

/**
 * Schedule and your tracker libraries, behind one door.
 */
@Composable
fun ListsHubScreen(
    onBack: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenTrackerList: (Tracker, ContentMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onBack() }

    val l10n = appStrings()
    val trackers = sl.getOrNull<TrackerHub>()?.connected ?: emptyList()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.bg,
        contentWindowInsets = WindowInsets(0.dp),
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    top = statusTop + 68.dp,
                    end = 20.dp,
                    bottom = navBottom + 40.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "section_browse") {
                    HubSectionLabel("BROWSE")
                }
                item(key = "row_schedule") {
                    HubRow(
                        icon = Icons.Rounded.CalendarMonth,
                        tint = MaterialTheme.colorScheme.primary,
                        title = l10n.schedule,
                        desc = l10n.scheduleHubDesc,
                        onClick = onOpenSchedule,
                        testTagName = "lists_hub_schedule_row",
                    )
                }
                for (t in trackers) {
                    item(key = "tracker_header_${t.displayName}") {
                        Column {
                            Spacer(modifier = Modifier.height(16.dp))
                            HubSectionLabel(t.displayName.uppercase(Locale.ROOT))
                        }
                    }
                    val kinds = kindsFor(t)
                    for (k in kinds) {
                        item(key = "tracker_row_${t.displayName}_${k.name}") {
                            HubRow(
                                icon = iconFor(k),
                                tint = tintFor(t, MaterialTheme.colorScheme.primary),
                                title = titleFor(l10n, t, k),
                                desc = descFor(l10n, k),
                                onClick = { onOpenTrackerList(t, k) },
                                testTagName = "lists_hub_${t.displayName}_${k.name}",
                            )
                        }
                    }
                }
            }

            FloatingGlassHeaderBar(
                title = l10n.scheduleAndLists,
                showBack = true,
                onBack = onBack,
            )
        }
    }
}

private fun kindsFor(t: Tracker): List<ContentMode> = buildList {
    if (trackerSupportsVideo(t)) add(ContentMode.ANIME)
    if (t.supportsReading) {
        add(ContentMode.MANGA)
        add(ContentMode.NOVEL)
    }
}

private fun iconFor(k: ContentMode): ImageVector = when (k) {
    ContentMode.ANIME -> Icons.Outlined.PlayCircle
    ContentMode.MANGA -> Icons.Outlined.AutoStories
    ContentMode.NOVEL -> Icons.AutoMirrored.Rounded.MenuBook
}

private fun titleFor(l10n: AppStrings, t: Tracker, k: ContentMode): String =
    if (t.supportsReading) kindLabel(l10n, k) else l10n.trackerCoversVideo

private fun kindLabel(l10n: AppStrings, k: ContentMode): String = when (k) {
    ContentMode.ANIME -> l10n.anime
    ContentMode.MANGA -> l10n.listKindManga
    ContentMode.NOVEL -> l10n.listKindNovel
}

private fun descFor(l10n: AppStrings, k: ContentMode): String = when (k) {
    ContentMode.ANIME -> l10n.listKindAnimeDesc
    ContentMode.MANGA -> l10n.listKindMangaDesc
    ContentMode.NOVEL -> l10n.listKindNovelDesc
}

private fun tintFor(t: Tracker, fallback: Color): Color = when (t.displayName) {
    "AniList" -> Color(0xFF02A9FF)
    "MyAnimeList" -> Color(0xFF2E51A2)
    "Simkl" -> Color(0xFF00B4E4)
    else -> fallback
}

@Composable
private fun HubSectionLabel(text: String) {
    Text(
        text = text,
        style = AppText.overline,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun HubRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    desc: String,
    onClick: () -> Unit,
    testTagName: String,
) {
    Surface(
        color = AppColors.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTagName),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(AppColors.surface2, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppText.headline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = desc,
                    style = AppText.caption,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AppColors.textSecondary,
            )
        }
    }
}
