/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/schedule/schedule_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.playback.MyListStore
import com.example.core.schedule.AiringEntry
import com.example.core.schedule.AiringService
import com.example.core.schedule.ComingSoonEntry
import com.example.core.schedule.ComingSoonService
import com.example.core.schedule.filterByFollowed
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.TrackerHub
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.zmode.ZCanonical
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val LIVE_GREEN = Color(0xFF3ED598)

fun canonicalMediaItem(
    kind: ZKind,
    id: String,
    title: String,
    coverUrl: String?,
): MediaItem {
    val c = ZCanonical(kind, id)
    return MediaItem(
        id = id,
        title = title,
        url = ZmodeIds.showUrl(c),
        type = when (kind) {
            ZKind.MANGA -> ProviderType.MANGA
            ZKind.NOVEL -> ProviderType.NOVEL
            ZKind.MOVIE, ZKind.TV -> ProviderType.MOVIE
            ZKind.ANIME -> ProviderType.ANIME
        },
        sourceId = ZmodeIds.SOURCE_ID,
        cover = coverUrl,
    )
}

@Composable
fun ScheduleScreen(
    onOpenDetail: (MediaItem) -> Unit = {},
    onBack: () -> Unit = {},
) {
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    if (isTv) {
        ScheduleScreenTv(onOpenDetail = onOpenDetail, onBack = onBack)
        return
    }

    val l10n = appStrings()
    val cubit = remember {
        ScheduleCubit(
            airing = sl<AiringService>(),
            comingSoon = sl<ComingSoonService>(),
            myList = sl.getOrNull<MyListStore>(),
            trackers = sl.getOrNull<TrackerHub>(),
        )
    }
    val state by cubit.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) } // 0 = Anime, 1 = Coming Soon

    BackHandler { onBack() }

    val todayMs = remember { ScheduleCubit.localDayMidnight(System.currentTimeMillis()) }
    val selectedDayMs = state.selectedDayMs ?: todayMs
    val weekDays = remember(todayMs) {
        List(7) { offset ->
            Calendar.getInstance().apply {
                timeInMillis = todayMs
                add(Calendar.DAY_OF_YEAR, offset)
            }.timeInMillis
        }
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = {
            FloatingGlassHeaderBar(
                title = l10n.schedule,
                showBack = true,
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { cubit.load() },
                        modifier = Modifier.testTag("schedule_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = l10n.retry,
                            tint = AppColors.textPrimary,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            // Mode tabs: Anime | Movies & TV
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScheduleTabChip(
                    label = l10n.modeAnime,
                    selected = tab == 0,
                    testTag = "schedule_tab_anime",
                    onClick = { tab = 0 },
                    modifier = Modifier.weight(1f),
                )
                ScheduleTabChip(
                    label = l10n.comingSoonShort,
                    selected = tab == 1,
                    testTag = "schedule_tab_soon",
                    onClick = { tab = 1 },
                    modifier = Modifier.weight(1f),
                )
            }

            if (tab == 0) {
                // Day strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(weekDays) { dayMs ->
                        val isSelected = dayMs == selectedDayMs
                        val cal = Calendar.getInstance().apply { timeInMillis = dayMs }
                        val dow = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(dayMs))
                        val dom = cal.get(Calendar.DAY_OF_MONTH).toString()
                        val rawEntries = state.airingByDay[dayMs].orEmpty()
                        val followed = state.activeFollowed
                        val count = if (followed != null) filterByFollowed(rawEntries, followed).size else rawEntries.size

                        Surface(
                            color = if (isSelected) AppColors.accent else AppColors.settingsCard,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { cubit.selectDay(dayMs) }
                                .testTag("schedule_day_$dom"),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = if (dayMs == todayMs) l10n.relativeToday else dow,
                                    style = AppText.caption.copy(
                                        color = if (isSelected) Color.White else AppColors.textSecondary,
                                    ),
                                )
                                Text(
                                    text = dom,
                                    style = AppText.body.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else AppColors.textPrimary,
                                    ),
                                )
                                if (count > 0) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 3.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color.White else AppColors.accent),
                                    )
                                }
                            }
                        }
                    }
                }

                // Filter chips: All | My List | Connected trackers
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterPill(
                            label = "All",
                            selected = !state.myListOnly && state.trackerFilterName == null,
                            testTag = "schedule_filter_all",
                            onClick = { cubit.selectAllFilter() },
                        )
                    }
                    item {
                        FilterPill(
                            label = l10n.myList,
                            selected = state.myListOnly,
                            testTag = "schedule_filter_mylist",
                            onClick = { cubit.selectMyListFilter() },
                        )
                    }
                    items(state.connectedTrackerNames) { name ->
                        val busy = state.loadingTrackerName == name
                        FilterPill(
                            label = if (busy) "$name…" else name,
                            selected = state.trackerFilterName == name && !state.myListOnly,
                            testTag = "schedule_filter_tracker_$name",
                            onClick = { cubit.selectTrackerFilter(name) },
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                when {
                    state.loadingAiring && state.airingAll.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AppColors.accent)
                        }
                    }
                    state.errorAiring -> {
                        ScheduleErrorBox(
                            message = if (state.offline) "Offline — check your connection" else l10n.couldnTLoadComingSoonPullToRefresh,
                            onRetry = { cubit.load() },
                        )
                    }
                    else -> {
                        val dayEntries = state.airingByDay[selectedDayMs].orEmpty()
                        val filtered = state.activeFollowed?.let { filterByFollowed(dayEntries, it) } ?: dayEntries
                        if (filtered.isEmpty()) {
                            ScheduleEmptyBox(message = "Nothing airing on this day.")
                        } else {
                            val nowMs = System.currentTimeMillis()
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize().testTag("schedule_airing_list"),
                            ) {
                                items(filtered, key = { "${it.title}_${it.episode}_${it.airsAtLocalMs}" }) { entry ->
                                    AiringRowCard(
                                        entry = entry,
                                        nowMs = nowMs,
                                        inMyList = state.followed.matches(entry),
                                        onClick = {
                                            val mal = entry.malId ?: return@AiringRowCard
                                            onOpenDetail(
                                                canonicalMediaItem(
                                                    kind = ZKind.ANIME,
                                                    id = "mal:$mal",
                                                    title = entry.title,
                                                    coverUrl = entry.coverUrl,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                when {
                    state.loadingSoon && state.comingSoon.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AppColors.accent)
                        }
                    }
                    state.errorSoon -> {
                        ScheduleErrorBox(
                            message = l10n.couldnTLoadComingSoonPullToRefresh,
                            onRetry = { cubit.load() },
                        )
                    }
                    state.comingSoon.isEmpty() -> {
                        ScheduleEmptyBox(message = "Nothing scheduled yet.")
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize().testTag("schedule_soon_list"),
                        ) {
                            items(state.comingSoon, key = { "${it.tmdbId}_${it.isTv}_${it.releaseDateMs}" }) { entry ->
                                ComingSoonRowCard(
                                    entry = entry,
                                    onClick = {
                                        onOpenDetail(
                                            canonicalMediaItem(
                                                kind = if (entry.isTv) ZKind.TV else ZKind.MOVIE,
                                                id = "tmdb:${entry.tmdbId}",
                                                title = entry.title,
                                                coverUrl = entry.posterUrl,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleTabChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (selected) AppColors.accent else AppColors.settingsCard,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = AppText.body.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) Color.White else AppColors.textSecondary,
                ),
            )
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) AppColors.accent.copy(alpha = 0.22f) else AppColors.settingsCard,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .border(
                width = 1.dp,
                color = if (selected) AppColors.accent else AppColors.hairline,
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Text(
            text = label,
            style = AppText.caption.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) AppColors.accent else AppColors.textSecondary,
            ),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun AiringRowCard(
    entry: AiringEntry,
    nowMs: Long,
    inMyList: Boolean,
    onClick: () -> Unit,
) {
    val l10n = appStrings()
    val diffMs = entry.airsAtLocalMs - nowMs
    val aired = diffMs < 0
    val live = aired && (-diffMs) < 30L * 60L * 1000L
    val timeStr = remember(entry.airsAtLocalMs) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(entry.airsAtLocalMs))
    }
    val statusText = when {
        live -> l10n.scheduleLive
        aired -> l10n.scheduleAired
        diffMs < 60L * 60L * 1000L -> "${diffMs / 60_000L}m"
        diffMs < 24L * 60L * 60L * 1000L -> "${diffMs / 3_600_000L}h ${(diffMs / 60_000L) % 60}m"
        else -> "${diffMs / 86_400_000L}d"
    }

    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .alpha(if (aired && !live) 0.65f else 1f)
            .clickable(enabled = entry.malId != null, onClick = onClick)
            .testTag("schedule_airing_${entry.title}_${entry.episode}"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(58.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface),
            ) {
                if (!entry.coverUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = entry.coverUrl,
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (inMyList) {
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(LIVE_GREEN),
                        )
                    }
                    Text(
                        text = entry.title,
                        style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(
                        "EP ${entry.episode}",
                        entry.format.takeIf { it.isNotEmpty() },
                        timeStr,
                    ).joinToString(" · "),
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                color = if (live) LIVE_GREEN.copy(alpha = 0.2f) else AppColors.surface,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = statusText,
                    style = AppText.caption.copy(
                        color = if (live) LIVE_GREEN else AppColors.textSecondary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ComingSoonRowCard(
    entry: ComingSoonEntry,
    onClick: () -> Unit,
) {
    val dateStr = remember(entry.releaseDateMs) {
        entry.releaseDateMs?.let {
            SimpleDateFormat.getDateInstance(SimpleDateFormat.MEDIUM, Locale.getDefault()).format(Date(it))
        } ?: "TBA"
    }
    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("schedule_soon_${entry.tmdbId}"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(58.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface),
            ) {
                if (!entry.posterUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = entry.posterUrl,
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(
                        if (entry.isTv) "Series" else "Movie",
                        entry.episodeLabel,
                        dateStr,
                    ).joinToString(" · "),
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
                if (!entry.synopsis.isNullOrEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = entry.synopsis!!,
                        style = AppText.caption.copy(color = AppColors.textTertiary, fontSize = 11.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleEmptyBox(message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.EventBusy,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(message, style = AppText.body.copy(color = AppColors.textSecondary))
    }
}

@Composable
private fun ScheduleErrorBox(
    message: String,
    onRetry: () -> Unit,
) {
    val l10n = appStrings()
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, style = AppText.body.copy(color = AppColors.textSecondary))
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
        ) { Text(l10n.retry) }
    }
}
