/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/schedule/schedule_screen_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.playback.MyListStore
import com.example.core.schedule.AiringEntry
import com.example.core.schedule.AiringService
import com.example.core.schedule.ComingSoonService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.TrackerHub
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.zmode.ZKind
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class TvFocusedScheduleShow(
    val title: String,
    val banner: String?,
    val meta: String,
    val synopsis: String?,
)

@Composable
fun ScheduleScreenTv(
    onOpenDetail: (MediaItem) -> Unit = {},
    onBack: () -> Unit = {},
) {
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
    var tab by remember { mutableIntStateOf(0) } // 0 = Anime, 1 = Movies & TV, 2 = My List
    val todayMs = remember { ScheduleCubit.localDayMidnight(System.currentTimeMillis()) }
    var selectedDayMs by remember { mutableStateOf(todayMs) }
    var focusedShow by remember { mutableStateOf<TvFocusedScheduleShow?>(null) }

    BackHandler { onBack() }

    val weekDays = remember(todayMs) {
        List(7) { offset ->
            Calendar.getInstance().apply {
                timeInMillis = todayMs
                add(Calendar.DAY_OF_YEAR, offset)
            }.timeInMillis
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg),
    ) {
        // Backdrop stage
        focusedShow?.banner?.takeIf { it.isNotEmpty() }?.let { banner ->
            AsyncImage(
                model = banner,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.32f),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                AppColors.bg.copy(alpha = 0.45f),
                                AppColors.bg.copy(alpha = 0.85f),
                                AppColors.bg,
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 44.dp, vertical = 28.dp),
        ) {
            // Top bar: focused show summary + tabs on the right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 32.dp)) {
                    Text(
                        text = focusedShow?.title ?: l10n.schedule,
                        style = AppText.largeTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (focusedShow != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = focusedShow!!.meta,
                            style = AppText.caption.copy(color = AppColors.accent),
                        )
                        focusedShow!!.synopsis?.let { syn ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = syn,
                                style = AppText.body.copy(color = AppColors.textSecondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf<Pair<String, Int>>(
                        l10n.modeAnime to 0,
                        l10n.comingSoonShort to 1,
                        l10n.myList to 2,
                    ).forEach { (label, idx) ->
                        TvFocusable(
                            variant = TvFocusVariant.PILL,
                            onTap = { tab = idx },
                            modifier = Modifier.testTag("tv_schedule_tab_$idx"),
                        ) { focused ->
                            Surface(
                                color = when {
                                    tab == idx -> AppColors.accent
                                    focused -> AppColors.surface2
                                    else -> AppColors.settingsCard
                                },
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = AppText.body.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (tab == idx || focused) Color.White else AppColors.textSecondary,
                                    ),
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            if (tab != 1) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 14.dp),
                ) {
                    items(weekDays) { dayMs ->
                        val label = if (dayMs == todayMs) {
                            l10n.relativeToday
                        } else {
                            SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(dayMs))
                        }
                        TvFocusable(
                            variant = TvFocusVariant.PILL,
                            onTap = { selectedDayMs = dayMs },
                        ) { focused ->
                            Surface(
                                color = when {
                                    selectedDayMs == dayMs -> AppColors.accent
                                    focused -> AppColors.surface2
                                    else -> AppColors.settingsCard
                                },
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = AppText.caption.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selectedDayMs == dayMs || focused) Color.White else AppColors.textSecondary,
                                    ),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }

                val map = if (tab == 2) state.myListByDay else state.airingByDay
                val orderedDays = remember(selectedDayMs, weekDays) {
                    val idx = weekDays.indexOf(selectedDayMs).coerceAtLeast(0)
                    weekDays.drop(idx) + weekDays.take(idx)
                }

                if (state.loadingAiring && state.airingAll.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AppColors.accent)
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                    ) {
                        items(orderedDays) { dayMs ->
                            val itemsForDay = map[dayMs].orEmpty()
                            if (itemsForDay.isNotEmpty()) {
                                val header = if (dayMs == todayMs) {
                                    l10n.relativeToday
                                } else {
                                    SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(dayMs))
                                }
                                Column {
                                    Text(header, style = AppText.title)
                                    Spacer(Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        items(itemsForDay) { entry ->
                                            TvScheduleAiringCard(
                                                entry = entry,
                                                onFocus = {
                                                    val t = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(entry.airsAtLocalMs))
                                                    focusedShow = TvFocusedScheduleShow(
                                                        title = entry.title,
                                                        banner = entry.bannerUrl ?: entry.coverUrl,
                                                        meta = "EP ${entry.episode} · ${entry.format} · $t",
                                                        synopsis = entry.synopsis,
                                                    )
                                                },
                                                onTap = {
                                                    val mal = entry.malId ?: return@TvScheduleAiringCard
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
                    }
                }
            } else {
                if (state.loadingSoon && state.comingSoon.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AppColors.accent)
                    }
                } else {
                    val dayKeys = state.soonByDay.keys.toList()
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                    ) {
                        items(dayKeys) { dayMs ->
                            val dayEntries = state.soonByDay[dayMs].orEmpty()
                            val header = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(dayMs))
                            Column {
                                Text(header, style = AppText.title)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    items(dayEntries) { entry ->
                                        TvFocusable(
                                            variant = TvFocusVariant.FLOAT,
                                            onTap = {
                                                onOpenDetail(
                                                    canonicalMediaItem(
                                                        kind = if (entry.isTv) ZKind.TV else ZKind.MOVIE,
                                                        id = "tmdb:${entry.tmdbId}",
                                                        title = entry.title,
                                                        coverUrl = entry.posterUrl,
                                                    ),
                                                )
                                            },
                                        ) { focused ->
                                            LaunchedEffect(focused) {
                                                if (focused) {
                                                    focusedShow = TvFocusedScheduleShow(
                                                        title = entry.title,
                                                        banner = entry.backdropUrl ?: entry.posterUrl,
                                                        meta = "${if (entry.isTv) "Series" else "Movie"} · $header",
                                                        synopsis = entry.synopsis,
                                                    )
                                                }
                                            }
                                            Column(modifier = Modifier.width(134.dp)) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(2f / 3f)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(AppColors.settingsCard),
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
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    entry.title,
                                                    style = AppText.caption.copy(fontWeight = FontWeight.Medium),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvScheduleAiringCard(
    entry: AiringEntry,
    onFocus: () -> Unit,
    onTap: () -> Unit,
) {
    val timeText = remember(entry.airsAtLocalMs) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(entry.airsAtLocalMs))
    }
    TvFocusable(
        variant = TvFocusVariant.FLOAT,
        onTap = onTap,
    ) { focused ->
        LaunchedEffect(focused) {
            if (focused) onFocus()
        }
        Column(modifier = Modifier.width(134.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.settingsCard),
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = entry.title,
                style = AppText.caption.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "EP ${entry.episode} · $timeText",
                style = AppText.caption.copy(color = AppColors.textTertiary),
                maxLines = 1,
            )
        }
    }
}
