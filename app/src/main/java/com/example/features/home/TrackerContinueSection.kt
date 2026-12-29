/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/tracker_continue_section.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.TrackerListItem
import com.example.core.ui.ContentRow
import com.example.core.ui.PosterCard
import com.example.core.ui.PosterCardTitle
import com.example.core.ui.PrivateTrackerBadge
import com.example.core.ui.posterLayout
import com.example.core.ui.posterRowHeight
import com.example.core.ui.posterRowWidth
import com.example.core.ui.posterTitleInside
import com.example.core.playback.PosterCardLayout
import com.example.features.home.cubit.releasedCount
import kotlin.math.max

typealias TrackerEntryOpen = (TrackerListItem) -> Unit

fun trackerEntryIsReading(e: TrackerListItem): Boolean =
    e.item.type == ProviderType.MANGA || e.item.type == ProviderType.NOVEL

fun trackerBucketTitle(l10n: AppStrings, status: WatchStatus, reading: Boolean): String =
    when (status) {
        WatchStatus.WATCHING -> l10n.statusWatching
        WatchStatus.PLANNING -> if (reading) l10n.statusPlanToRead else l10n.statusPlanning
        WatchStatus.PAUSED -> l10n.statusPaused
        WatchStatus.DROPPED -> l10n.statusDropped
        WatchStatus.COMPLETED -> l10n.statusCompleted
    }

fun trackerResumeFraction(e: TrackerListItem): Double {
    val total = e.totalEpisodes ?: 0
    return if (total > 0) ((e.progress ?: 0).toDouble() / total.toDouble()).coerceIn(0.0, 1.0) else 0.0
}

fun trackerProgressSubtitle(e: TrackerListItem): String {
    val unit = if (trackerEntryIsReading(e)) "Ch" else "EP"
    val total = e.totalEpisodes
    val prog = e.progress ?: 0
    return if (total != null && total > 0) "$unit $prog/$total" else "$unit $prog"
}

fun trackerNextSubtitle(e: TrackerListItem): String =
    if (trackerEntryIsReading(e)) "Ch ${(e.progress ?: 0) + 1}" else "EP ${(e.progress ?: 0) + 1}"

fun trackerCaughtUp(e: TrackerListItem): Boolean =
    e.nextAiringEpisode != null && (e.progress ?: 0) >= releasedCount(e)

fun trackerContinueCaption(l10n: AppStrings, e: TrackerListItem): String =
    if (trackerCaughtUp(e)) l10n.trackerCaughtUp else trackerProgressSubtitle(e)

@Composable
fun TrackerContinueSection(
    items: List<TrackerListItem>,
    trackerName: String,
    onOpen: TrackerEntryOpen,
    modifier: Modifier = Modifier,
    onSeeAll: (() -> Unit)? = null,
    onLongPress: TrackerEntryOpen? = null,
) {
    if (items.isEmpty()) return
    val l10n = appStrings()
    val w = posterRowWidth()
    val h = posterRowHeight()
    ContentRow(
        title = l10n.homeRowTrackerContinue(trackerName),
        titleStyle = AppText.homeShelfTitle,
        onSeeAll = onSeeAll,
        itemWidth = w,
        itemHeight = h,
        itemCount = items.size,
        modifier = modifier,
        itemBuilder = { i ->
            val e = items[i]
            TrackerPosterCard(
                entry = e,
                caption = trackerContinueCaption(l10n, e),
                captionColor = AppColors.textSecondary,
                onTap = { onOpen(e) },
                onLongPress = onLongPress?.let { cb -> { cb(e) } },
            )
        },
    )
}

@Composable
fun NewEpisodesSection(
    items: List<TrackerListItem>,
    trackerName: String,
    onOpen: TrackerEntryOpen,
    modifier: Modifier = Modifier,
    onSeeAll: (() -> Unit)? = null,
    onLongPress: TrackerEntryOpen? = null,
) {
    if (items.isEmpty()) return
    val l10n = appStrings()
    val w = posterRowWidth()
    val h = posterRowHeight()
    ContentRow(
        title = l10n.homeRowNewEpisodes,
        overline = trackerName,
        titleStyle = AppText.homeShelfTitle,
        onSeeAll = onSeeAll,
        itemWidth = w,
        itemHeight = h,
        itemCount = items.size,
        modifier = modifier,
        itemBuilder = { i ->
            val e = items[i]
            val behind = max(0, releasedCount(e) - (e.progress ?: 0))
            TrackerPosterCard(
                entry = e,
                caption = trackerNextSubtitle(e),
                captionColor = AppColors.accent,
                captionBold = true,
                badge = { WaitingBadge(behind) },
                onTap = { onOpen(e) },
                onLongPress = onLongPress?.let { cb -> { cb(e) } },
            )
        },
    )
}

@Composable
fun TrackerBucketSection(
    status: WatchStatus,
    items: List<TrackerListItem>,
    trackerName: String,
    onOpen: TrackerEntryOpen,
    modifier: Modifier = Modifier,
    onSeeAll: (() -> Unit)? = null,
    onLongPress: TrackerEntryOpen? = null,
) {
    if (items.isEmpty()) return
    val l10n = appStrings()
    val reading = trackerEntryIsReading(items.first())
    val w = posterRowWidth()
    val h = posterRowHeight()
    ContentRow(
        title = trackerBucketTitle(l10n, status, reading),
        overline = trackerName,
        titleStyle = AppText.homeShelfTitle,
        onSeeAll = onSeeAll,
        itemWidth = w,
        itemHeight = h,
        itemCount = items.size,
        modifier = modifier,
        itemBuilder = { i ->
            val e = items[i]
            PosterCard(
                title = e.item.title,
                imageUrl = e.item.cover,
                scoreBadge = e.item.score,
                logoItem = e.item,
                surface = CustomPosterSurface.HOME,
                topRightBadge = if (e.isPrivate) ({ PrivateTrackerBadge() }) else null,
                cellWidth = w,
                onTap = { onOpen(e) },
                onLongPress = onLongPress?.let { cb -> { cb(e) } },
            )
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackerPosterCard(
    entry: TrackerListItem,
    caption: String,
    captionColor: Color,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    captionBold: Boolean = false,
    badge: (@Composable () -> Unit)? = null,
) {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val titleInside = posterTitleInside(wide = wide)
    val cardWidth = posterRowWidth()

    Column(
        modifier = Modifier
            .width(cardWidth)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress,
            )
            .testTag("tracker_poster_card"),
    ) {
        PosterCard(
            title = entry.item.title,
            imageUrl = entry.item.cover,
            logoItem = entry.item,
            surface = CustomPosterSurface.HOME,
            topRightBadge = when {
                badge != null -> badge
                entry.isPrivate -> ({ PrivateTrackerBadge() })
                else -> null
            },
            cellWidth = cardWidth,
            showTitle = false,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(
                fontSize = 11.sp,
                color = captionColor,
                fontWeight = if (captionBold) FontWeight.Bold else FontWeight.SemiBold,
            ),
        )
        if (!titleInside) {
            Spacer(modifier = Modifier.height(2.dp))
            PosterCardTitle(
                title = entry.item.title,
                logoItem = entry.item,
                width = cardWidth,
                maxHeight = 20.dp,
                inside = false,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun WaitingBadge(count: Int) {
    if (count <= 0) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.accent)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = "+$count",
            style = AppText.caption.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
            ),
        )
    }
}
