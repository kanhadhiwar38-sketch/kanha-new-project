/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/stats/stats_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.stats

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.profiles.ViewerProfileStore
import com.example.core.stats.DayPart
import com.example.core.stats.TrackStats
import com.example.core.stats.watchTimeText
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassHeaderBar
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private val SAGE_ACCENT = Color(0xFF7FA98F)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    val cubit = remember { StatsCubit() }
    val state by cubit.state.collectAsState()
    var reading by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    val stats = if (reading) state.reading else state.watching
    val unit = if (reading) "chapters" else "episodes"
    val profileName = remember {
        sl.getOrNull<ViewerProfileStore>()?.activeProfile?.name ?: "Zangetsu"
    }

    fun shareSummary() {
        val lead = if (reading) {
            "Across ${fmtInt(stats.titlesStarted)} series"
        } else {
            watchTimeText(stats.watchedMs)
        }
        val text = buildString {
            append("$profileName · Zangetsu Stats (${if (reading) "Reading" else "Watching"})\n")
            append("${fmtInt(stats.total)} $unit · $lead\n")
            if (stats.streak > 0) append("Streak: ${stats.streak}d (Best: ${stats.bestStreak}d)\n")
            if (stats.chips.isNotEmpty()) append(stats.chips.joinToString(" · "))
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share Stats"))
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = {
            FloatingGlassHeaderBar(
                title = "Stats",
                showBack = true,
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = ::shareSummary,
                        modifier = Modifier.testTag("stats_share_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share", tint = AppColors.accent)
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Watching / Reading segmented toggle
                Surface(
                    color = AppColors.settingsCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(4.dp)) {
                        listOf("Watching" to false, "Reading" to true).forEach { (label, isRead) ->
                            val selected = reading == isRead
                            Surface(
                                color = if (selected) AppColors.accent else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { reading = isRead }
                                    .testTag(if (isRead) "stats_tab_reading" else "stats_tab_watching"),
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
                    }
                }

                // Hero card
                StatsHeroCard(stats = stats, reading = reading, unit = unit)

                // Metric tiles
                StatsMetricRow(stats = stats, reading = reading)

                Spacer(Modifier.height(6.dp))
                Text("Activity", style = AppText.headline, modifier = Modifier.padding(horizontal = 6.dp))

                // 12-week Heatmap
                StatsPanelCard(title = "12-WEEK HEATMAP") {
                    HeatmapGrid(stats = stats, unit = unit)
                }

                // Weekdays chart
                StatsPanelCard(title = "BEST DAY OF THE WEEK") {
                    WeekdayChart(stats = stats)
                }

                // Time of day chart
                StatsPanelCard(title = "TIME OF DAY") {
                    DayPartChart(stats = stats)
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Taste", style = AppText.headline)
                    if (stats.genres.isNotEmpty()) {
                        Text(
                            text = "based on ${stats.genreTitles} of ${stats.titlesStartedForGenres} titles",
                            style = AppText.caption.copy(color = AppColors.textTertiary),
                        )
                    }
                }

                StatsPanelCard(title = "GENRES") {
                    if (stats.genres.isEmpty()) {
                        Text(
                            "Genres show up as you add titles to My List.",
                            style = AppText.body.copy(color = AppColors.textTertiary),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            stats.genres.forEach { g ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(g.name, style = AppText.body)
                                        Text("${g.percent}%", style = AppText.caption.copy(color = AppColors.accent))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AppColors.surface),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(fraction = (g.percent / 100f).coerceIn(0.02f, 1f))
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(AppColors.accent),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                StatsPanelCard(title = "BALANCE") {
                    val totalBal = stats.balanceA + stats.balanceB
                    if (totalBal == 0) {
                        Text("Nothing yet.", style = AppText.body.copy(color = AppColors.textTertiary))
                    } else {
                        val labelA = if (reading) "Manga" else "Anime"
                        val labelB = if (reading) "Novels" else "Movies & TV"
                        val fracA = stats.balanceA.toFloat() / totalBal.toFloat()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("$labelA (${stats.balanceA})", style = AppText.caption.copy(color = AppColors.accent))
                                Text("$labelB (${stats.balanceB})", style = AppText.caption.copy(color = SAGE_ACCENT))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp)),
                            ) {
                                if (stats.balanceA > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight(max(0.05f, fracA))
                                            .fillMaxHeight()
                                            .background(AppColors.accent),
                                    )
                                }
                                if (stats.balanceB > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight(max(0.05f, 1f - fracA))
                                            .fillMaxHeight()
                                            .background(SAGE_ACCENT),
                                    )
                                }
                            }
                        }
                    }
                }

                StatsPanelCard(title = "YOU ARE") {
                    if (stats.chips.isEmpty()) {
                        Text(
                            "Labels appear as your habits build up.",
                            style = AppText.body.copy(color = AppColors.textTertiary),
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            stats.chips.forEach { chip ->
                                Surface(
                                    color = AppColors.accent.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = chip,
                                        style = AppText.caption.copy(
                                            color = AppColors.accent,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun StatsPanelCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = AppText.caption.copy(letterSpacing = 1.4.sp, color = AppColors.textSecondary),
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun StatsHeroCard(
    stats: TrackStats,
    reading: Boolean,
    unit: String,
) {
    val maxWeek = max(1, stats.weeks.maxOrNull() ?: 1)
    val delta = if (stats.thisMonth == 0) null else {
        val arrow = when {
            stats.thisMonth > stats.lastMonth -> "↑ "
            stats.thisMonth < stats.lastMonth -> "↓ "
            else -> ""
        }
        "$arrow${fmtInt(stats.thisMonth)} this month"
    }
    val lead = if (reading) {
        if (stats.titlesStarted == 0) "Nothing read yet" else "Across ${fmtInt(stats.titlesStarted)} series"
    } else {
        if (stats.watchedMs >= 60_000L) "${watchTimeText(stats.watchedMs)} of watching" else "Nothing finished yet"
    }

    Surface(
        color = AppColors.accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (reading) "READING" else "WATCHING",
                    style = AppText.caption.copy(letterSpacing = 1.4.sp, color = AppColors.textSecondary),
                )
                if (delta != null) {
                    Surface(
                        color = AppColors.accent.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = delta,
                            style = AppText.caption.copy(color = AppColors.accent, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = fmtInt(stats.total),
                    style = AppText.largeTitle.copy(fontSize = 52.sp, color = AppColors.accent),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = unit,
                    style = AppText.title.copy(color = AppColors.accent.copy(alpha = 0.75f)),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Text(text = lead, style = AppText.body)
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                stats.weeks.forEachIndexed { idx, w ->
                    val frac = if (w == 0) 0.08f else (w.toFloat() / maxWeek.toFloat()).coerceIn(0.16f, 1f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                            .background(
                                when {
                                    w == 0 -> AppColors.accent.copy(alpha = 0.14f)
                                    idx == stats.weeks.lastIndex -> AppColors.accent
                                    else -> AppColors.accent.copy(alpha = 0.38f)
                                },
                            ),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = if (stats.weeks.all { it == 0 }) "Nothing in the last 12 weeks" else "12 weeks ago",
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                )
                Text("This week", style = AppText.caption.copy(color = AppColors.textTertiary))
            }
        }
    }
}

@Composable
private fun StatsMetricRow(stats: TrackStats, reading: Boolean) {
    val firstVal = if (reading) String.format(Locale.US, "%.1f", stats.perActiveDay) else "${(stats.avgEpisodeMs / 60_000.0).roundToInt()}m"
    val firstLbl = if (reading) "Per day" else "Avg episode"
    val firstIcon = if (reading) Icons.Rounded.MenuBook else Icons.Rounded.Schedule
    val thirdVal = if (reading) String.format(Locale.US, "%.1f", stats.perTitle) else fmtInt(stats.titlesStarted)
    val thirdLbl = if (reading) "Per title" else "Started"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricTile(firstVal, firstLbl, firstIcon, AppColors.accent.copy(alpha = 0.14f), Modifier.weight(1f))
        MetricTile(fmtInt(stats.titlesFinished), "Finished", Icons.Outlined.CheckCircleOutline, AppColors.settingsCard, Modifier.weight(1f))
        MetricTile(thirdVal, thirdLbl, Icons.Outlined.Layers, SAGE_ACCENT.copy(alpha = 0.16f), Modifier.weight(1f))
    }
}

@Composable
private fun MetricTile(
    value: String,
    label: String,
    icon: ImageVector,
    bg: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(10.dp))
            Text(value, style = AppText.title.copy(fontSize = 24.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = label.uppercase(Locale.ROOT),
                style = AppText.caption.copy(fontSize = 10.sp, letterSpacing = 1.sp, color = AppColors.textSecondary),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HeatmapGrid(stats: TrackStats, unit: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        stats.grid.forEach { weekCol ->
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                weekCol.forEach { level ->
                    val cellColor = when (level) {
                        -1 -> Color.Transparent
                        0 -> AppColors.surface
                        1 -> AppColors.accent.copy(alpha = 0.25f)
                        2 -> AppColors.accent.copy(alpha = 0.48f)
                        3 -> AppColors.accent.copy(alpha = 0.72f)
                        else -> AppColors.accent
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(cellColor),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("${stats.streak}d streak · Best ${stats.bestStreak}d", style = AppText.caption.copy(color = AppColors.textSecondary))
        }
        Text("${stats.activeDays} active days", style = AppText.caption.copy(color = AppColors.textSecondary))
    }
}

@Composable
private fun WeekdayChart(stats: TrackStats) {
    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val maxVal = max(1, stats.weekdays.maxOrNull() ?: 1)
    Row(
        modifier = Modifier.fillMaxWidth().height(92.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        stats.weekdays.forEachIndexed { idx, value ->
            val highlight = stats.busiestWeekday == idx && value > 0
            val frac = if (value == 0) 0.08f else (value.toFloat() / maxVal.toFloat()).coerceIn(0.16f, 1f)
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (highlight) AppColors.accent else AppColors.accent.copy(alpha = 0.28f)),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = labels[idx],
                    style = AppText.caption.copy(
                        fontSize = 11.sp,
                        color = if (highlight) AppColors.accent else AppColors.textSecondary,
                        fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

@Composable
private fun DayPartChart(stats: TrackStats) {
    val labels = listOf("Morning", "Afternoon", "Evening", "Night")
    val maxVal = max(1, stats.parts.maxOrNull() ?: 1)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DayPart.entries.forEachIndexed { idx, part ->
            val count = stats.parts.getOrNull(idx) ?: 0
            val highlight = stats.busiestPart == part && count > 0
            val frac = if (count == 0) 0f else (count.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = labels[idx],
                    style = AppText.caption.copy(
                        color = if (highlight) AppColors.accent else AppColors.textSecondary,
                        fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    modifier = Modifier.width(76.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(AppColors.surface),
                ) {
                    if (frac > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (highlight) AppColors.accent else AppColors.accent.copy(alpha = 0.35f)),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = fmtInt(count),
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                )
            }
        }
    }
}

private fun fmtInt(n: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)
