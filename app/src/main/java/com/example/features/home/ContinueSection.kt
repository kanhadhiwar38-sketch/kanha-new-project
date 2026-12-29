/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/continue_section.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.models.ProviderType
import com.example.core.playback.HistoryEntry
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PosterCardSize
import com.example.core.playback.WatchHistory
import com.example.core.poster_source.CustomPosterPrefs
import com.example.core.poster_source.CustomPosterSource
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.reading.ReadEntry
import com.example.core.reading.ReadHistory
import com.example.core.theme.AppText
import com.example.core.ui.AnimationPrefs
import com.example.core.ui.ContentRow
import com.example.core.ui.ContinueCard
import com.example.core.ui.ContinueCardSizing
import com.example.core.ui.ContinueReadingCard
import com.example.core.ui.DisintegratingPoster
import com.example.core.ui.libraryKeyVisible
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.roundToInt

/** A tapped Continue Watching card: where it sits and what it shows. */
data class ContinueTap(
    val from: Rect,
    val imageUrl: String?,
)

fun watchGhostKey(e: HistoryEntry): String = "${e.sourceId}::${e.showId}"

fun readGhostKey(e: ReadEntry): String = "${e.sourceId}::${e.showId}"

private const val K_BASE_CONTINUE_WIDTH = 190f

private fun continueScaleFor(size: PosterCardSize): Float = when (size) {
    PosterCardSize.SMALL -> 0.85f
    PosterCardSize.STANDARD -> 1.0f
    PosterCardSize.LARGE -> 1.15f
}

private fun continuePosterSize(): PosterCardSize =
    sl.getOrNull<PlaybackPrefs>()?.posterLandscapeSize ?: PosterCardSize.STANDARD

private fun <T> visibleEntries(
    entries: List<T>,
    keyOf: (T) -> String,
    prefix: String,
    hiddenIds: MutableSet<String>?,
    pendingIds: Set<String>,
): List<T> {
    if (hiddenIds.isNullOrEmpty()) return entries
    hiddenIds.removeAll { k ->
        libraryKeyVisible(
            commitInFlight = k in pendingIds,
            presentInStore = entries.any { "$prefix${keyOf(it)}" == k },
        )
    }
    if (hiddenIds.isEmpty()) return entries
    return entries.filter { "$prefix${keyOf(it)}" !in hiddenIds }
}

/**
 * Home's "Continue Watching" / "Continue Reading" section, switching cleanly
 * between video and reading histories based on [ContentModeCubit].
 */
@Composable
fun ContinueSection(
    onResume: (HistoryEntry, ContinueTap) -> Unit,
    onLongPress: (HistoryEntry) -> Unit,
    onSeeAll: () -> Unit,
    onResumeReading: (ReadEntry) -> Unit,
    onLongPressReading: (ReadEntry) -> Unit,
    modifier: Modifier = Modifier,
    exitingIds: Set<String> = emptySet(),
    ghostWatch: List<HistoryEntry> = emptyList(),
    ghostReading: List<ReadEntry> = emptyList(),
    hiddenIds: MutableSet<String>? = null,
    pendingIds: Set<String> = emptySet(),
    onExited: ((String) -> Unit)? = null,
    opening: StateFlow<String?>? = null,
) {
    val modeCubit = sl.getOrNull<ContentModeCubit>()
    val mode = if (modeCubit != null) {
        modeCubit.stateFlow.collectAsState().value
    } else {
        ContentMode.ANIME
    }

    if (mode.isReading) {
        val readHistory = sl.getOrNull<ReadHistory>() ?: return
        val rev by readHistory.revision.collectAsState()
        val type = if (mode == ContentMode.MANGA) ProviderType.MANGA else ProviderType.NOVEL
        val entries = remember(rev, type, ghostReading, hiddenIds?.size, pendingIds.size) {
            val all = readHistory.recent(type = type).toMutableList()
            for (g in ghostReading) {
                if (all.none { readGhostKey(it) == readGhostKey(g) }) {
                    all.add(g)
                }
            }
            all.sortByDescending { it.updatedMs }
            visibleEntries(all, ::readGhostKey, "r::", hiddenIds, pendingIds)
        }
        ContinueReadingRow(
            history = entries,
            onResumeReading = onResumeReading,
            onLongPress = onLongPressReading,
            onSeeAll = onSeeAll,
            exitingIds = exitingIds,
            onExited = onExited,
            modifier = modifier,
        )
    } else {
        val watchHistory = sl.getOrNull<WatchHistory>() ?: return
        val rev by watchHistory.revision.collectAsState()
        val entries = remember(rev, ghostWatch, hiddenIds?.size, pendingIds.size) {
            val all = watchHistory.recent().toMutableList()
            for (g in ghostWatch) {
                if (all.none { watchGhostKey(it) == watchGhostKey(g) }) {
                    all.add(g)
                }
            }
            all.sortByDescending { it.updatedAt }
            visibleEntries(all, ::watchGhostKey, "w::", hiddenIds, pendingIds)
        }
        ContinueWatchingRow(
            history = entries,
            onSeeAll = onSeeAll,
            onResume = onResume,
            onLongPress = onLongPress,
            exitingIds = exitingIds,
            onExited = onExited,
            opening = opening,
            modifier = modifier,
        )
    }
}

@Composable
fun ContinueWatchingRow(
    history: List<HistoryEntry>,
    onSeeAll: () -> Unit,
    onResume: (HistoryEntry, ContinueTap) -> Unit,
    onLongPress: (HistoryEntry) -> Unit,
    modifier: Modifier = Modifier,
    exitingIds: Set<String> = emptySet(),
    onExited: ((String) -> Unit)? = null,
    opening: StateFlow<String?>? = null,
) {
    if (history.isEmpty()) return
    val l10n = appStrings()
    val posterRev by PlaybackPrefs.posterRevision.collectAsState()
    val customRev by CustomPosterPrefs.revision.collectAsState()
    val animRev by AnimationPrefs.revision.collectAsState()
    val fadeRemovals = remember(animRev) { AnimationPrefs.fadeListRemovals }
    val openingKey = if (opening != null) opening.collectAsState().value else null

    val itemWidth = remember(posterRev) {
        (K_BASE_CONTINUE_WIDTH * continueScaleFor(continuePosterSize())).dp
    }
    val fontScale = LocalDensity.current.fontScale
    val itemHeight = max(
        (itemWidth.value * 9f / 16f).roundToInt().toFloat(),
        ContinueCardSizing.minimumHeightDp(fontScale),
    ).dp

    val keys = remember(history) { history.map(::watchGhostKey) }

    ContentRow(
        title = l10n.continueWatching,
        titleStyle = AppText.homeShelfTitle,
        itemWidth = itemWidth,
        itemHeight = itemHeight,
        onSeeAll = onSeeAll,
        itemCount = history.size,
        itemKeys = keys,
        modifier = modifier,
        itemBuilder = { i ->
            val e = history[i]
            val key = watchGhostKey(e)
            val exiting = key in exitingIds && onExited != null
            val originalImage = e.thumbnail ?: e.cover
            val customImage = remember(customRev, e) {
                CustomPosterSource.urlForHistory(
                    entry = e,
                    surface = CustomPosterSurface.CONTINUE_WATCHING,
                    shape = "landscape",
                )
            }
            var cardRect = remember(key) { Rect.Zero }

            val cardContent: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .alpha(if (openingKey == key) 0f else 1f)
                        .onGloballyPositioned { coords ->
                            cardRect = coords.boundsInWindow()
                        },
                ) {
                    ContinueCard(
                        title = e.showTitle,
                        imageUrl = customImage ?: originalImage,
                        fallbackImageUrl = originalImage,
                        headers = e.coverHeaders,
                        progress = e.progress.toFloat(),
                        positionMs = e.positionMs,
                        durationMs = e.durationMs,
                        episodeNumber = e.episodeNumber,
                        cellWidth = itemWidth,
                        onTap = {
                            onResume(
                                e,
                                ContinueTap(from = cardRect, imageUrl = customImage ?: originalImage),
                            )
                        },
                        onLongPress = { onLongPress(e) },
                    )
                }
            }

            if (exiting) {
                DisintegratingPoster(
                    disintegrating = true,
                    fade = fadeRemovals,
                    borderRadius = 14.dp,
                    onDisintegrated = { onExited?.invoke(key) },
                    content = cardContent,
                )
            } else {
                cardContent()
            }
        },
    )
}

@Composable
fun ContinueReadingRow(
    history: List<ReadEntry>,
    onResumeReading: (ReadEntry) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((ReadEntry) -> Unit)? = null,
    onSeeAll: (() -> Unit)? = null,
    exitingIds: Set<String> = emptySet(),
    onExited: ((String) -> Unit)? = null,
) {
    if (history.isEmpty()) return
    val animRev by AnimationPrefs.revision.collectAsState()
    val fadeRemovals = remember(animRev) { AnimationPrefs.fadeListRemovals }
    val keys = remember(history) { history.map(::readGhostKey) }

    ContentRow(
        title = "Continue Reading",
        titleStyle = AppText.homeShelfTitle,
        itemWidth = 236.dp,
        itemHeight = 76.dp,
        onSeeAll = onSeeAll,
        itemCount = history.size,
        itemKeys = keys,
        modifier = modifier,
        itemBuilder = { i ->
            val e = history[i]
            val key = readGhostKey(e)
            val exiting = key in exitingIds && onExited != null && onLongPress != null
            val progress = if (e.total > 0) (e.pos.toFloat() / e.total.toFloat()).coerceIn(0f, 1f) else 0f

            val cardContent: @Composable () -> Unit = {
                ContinueReadingCard(
                    title = e.title,
                    imageUrl = e.cover,
                    headers = e.coverHeaders,
                    progress = progress,
                    subtitle = e.chapterNumber?.let { "Chapter ${it.toInt()}" },
                    onTap = { onResumeReading(e) },
                    onLongPress = onLongPress?.let { cb -> { cb(e) } },
                )
            }

            if (exiting) {
                DisintegratingPoster(
                    disintegrating = true,
                    fade = fadeRemovals,
                    onDisintegrated = { onExited?.invoke(key) },
                    content = cardContent,
                )
            } else {
                cardContent()
            }
        },
    )
}
