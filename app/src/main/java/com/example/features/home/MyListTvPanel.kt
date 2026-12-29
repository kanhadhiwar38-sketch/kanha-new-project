/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/my_list_tv_panel.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.example.core.di.sl
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.labelFor
import com.example.core.playback.HistoryEntry
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds
import com.example.features.home.cubit.MyListEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val PanelHtmlBrRegex = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val PanelHtmlTagRegex = Regex("<[^>]*>")
private val PanelWhitespaceRegex = Regex("\\s+")

private fun isCatalogueSeries(item: MediaItem): Boolean =
    ZmodeIds.parseShow(item.url)?.kind == ZKind.TV

/**
 * Episodes (or chapters) watched through, read from the last one played.
 */
fun episodesWatchedFrom(h: HistoryEntry): Int? {
    val n = h.episodeNumber ?: return null
    if (n <= 0.0) return null
    val watched = if (h.finished) floor(n).toInt() else (ceil(n).toInt() - 1)
    return if (watched > 0) watched else null
}

/** Catalogue copy shown on top of what a TV My List entry carries. */
data class MyListTvPanelMeta(
    val year: String? = null,
    val description: String? = null,
    val episodeCount: Int? = null,
)

private object MyListTvPanelMetaCache {
    private val cache = ConcurrentHashMap<String, MyListTvPanelMeta>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun get(item: MediaItem): MyListTvPanelMeta? {
        if (!ZmodeIds.isZ(item.url) || !sl.isRegistered<MetadataRepository>()) return null
        cache[item.url]?.let { return it }
        if (cache.size > 200) cache.clear()

        fun fromDetail(d: MediaDetail) = MyListTvPanelMeta(
            year = d.year,
            description = d.description,
            episodeCount = if (d.episodes.isEmpty()) null else d.episodes.size,
        )

        val repo = sl<MetadataRepository>()
        val deferred = CompletableDeferred<MyListTvPanelMeta?>()
        val job = scope.launch {
            try {
                val detail = repo.detail(
                    item.url,
                    onPartial = { d ->
                        if (!deferred.isCompleted) deferred.complete(fromDetail(d))
                    },
                    abandoned = { deferred.isCompleted },
                )
                if (!deferred.isCompleted) deferred.complete(fromDetail(detail))
            } catch (_: Throwable) {
                if (!deferred.isCompleted) deferred.complete(null)
            }
        }
        val res = withTimeoutOrNull(10_000L) { deferred.await() }
        if (res != null) {
            cache[item.url] = res
        } else {
            job.cancel()
        }
        return res
    }
}

/**
 * Top-left copy of the TV My List page for one entry over [TvBackdropStage].
 */
@Composable
fun MyListTvStageInfo(
    entry: MyListEntry,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    lookupItem: ((MediaItem) -> MediaItem)? = null,
    reading: Boolean = false,
    lastWatched: HistoryEntry? = null,
) {
    val target = lookupItem?.invoke(entry.item) ?: entry.item
    var meta by remember(target.url) { mutableStateOf<MyListTvPanelMeta?>(null) }

    LaunchedEffect(target.url) {
        meta = MyListTvPanelMetaCache.get(target)
    }

    val chapters = reading || entry.item.type == ProviderType.MANGA || entry.item.type == ProviderType.NOVEL
    val typeLabel = when (entry.item.type) {
        ProviderType.ANIME -> "Anime"
        ProviderType.MOVIE -> if (entry.item.tmdbIsTv || entry.tmdbIsTv || isCatalogueSeries(entry.item)) "Series" else "Movie"
        ProviderType.MANGA -> "Manga"
        ProviderType.NOVEL -> "Novel"
    }

    val total = entry.totalEpisodes ?: meta?.episodeCount
    val unit = if (chapters) "chapter" else "episode"
    val parts = buildList {
        add(typeLabel)
        val yr = meta?.year
        if (!yr.isNullOrEmpty()) add(yr)
        if (total != null && total > 0) {
            add("$total ${if (total == 1) unit else "${unit}s"}")
        }
    }
    val desc = meta?.description
        ?.replace(PanelHtmlBrRegex, " ")
        ?.replace(PanelHtmlTagRegex, "")
        ?.replace(PanelWhitespaceRegex, " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    Column(modifier = modifier.fillMaxHeight()) {
        MyListPanelTitleOrLogo(title = entry.item.title, logoUrl = logoUrl)
        Spacer(modifier = Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = parts.joinToString("  •  "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = AppColors.textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (entry.item.score != null) {
                Spacer(modifier = Modifier.width(12.dp))
                TvScoreChip(score = entry.item.score!!)
            }
        }

        MyListStatusSection(
            entry = entry,
            total = total,
            reading = reading,
            chapters = chapters,
            lastWatched = lastWatched,
        )

        if (desc != null) {
            Spacer(modifier = Modifier.height(12.dp))
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val lines = (maxHeight.value / (13f * 1.45f)).toInt().coerceIn(0, 4)
                if (lines > 0) {
                    Text(
                        text = desc,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        color = Color(0xDBFFFFFF),
                        fontSize = 13.sp,
                        lineHeight = (13f * 1.45f).sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MyListStatusSection(
    entry: MyListEntry,
    total: Int?,
    reading: Boolean,
    chapters: Boolean,
    lastWatched: HistoryEntry?,
) {
    val status = entry.status
    val progress = entry.progress ?: lastWatched?.let { episodesWatchedFrom(it) }
    val resume = lastWatched?.let { resumeLineFor(it, chapters) }
    if (status == null && progress == null && resume == null) return

    val word = if (chapters) "Chapter" else "Episode"
    val hasTotal = progress != null && total != null && total > 0

    Spacer(modifier = Modifier.height(14.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (status != null) {
            Text(
                text = labelFor(status, reading = reading),
                color = AppColors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        if (progress != null) {
            Text(
                text = if (hasTotal) "$word $progress of $total" else "$word $progress",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (hasTotal && total != null && progress != null && total > progress) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${total - progress} left",
                color = AppColors.textTertiary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    if (resume != null && lastWatched != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = resume,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = AppColors.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (lastWatched.durationMs > 0L) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { lastWatched.progress.toFloat().coerceIn(0f, 1f) },
                color = AppColors.accent,
                trackColor = Color.White.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        }
    }
}

private fun resumeLineFor(h: HistoryEntry, chapters: Boolean): String? {
    if (h.finished || h.positionMs < 10_000L) return null
    val at = "${formatClock(h.positionMs)} of ${formatClock(h.durationMs)}"
    val n = h.episodeNumber ?: return "Stopped at $at"
    val word = if (chapters) "Chapter" else "Episode"
    val number = if (n == n.roundToInt().toDouble()) n.roundToInt().toString() else n.toString()
    return "$word $number  •  stopped at $at"
}

private fun formatClock(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    fun two(v: Long) = v.toString().padStart(2, '0')
    return if (s >= 3600L) {
        "${s / 3600L}:${two((s % 3600L) / 60L)}:${two(s % 60L)}"
    } else {
        "${s / 60L}:${two(s % 60L)}"
    }
}

@Composable
private fun MyListPanelTitleOrLogo(
    title: String,
    logoUrl: String?,
) {
    if (logoUrl.isNullOrEmpty()) {
        MyListPanelTitleText(title)
        return
    }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.heightIn(max = 62.dp).widthIn(max = 300.dp),
    ) {
        SubcomposeAsyncImage(
            model = logoUrl,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            loading = { MyListPanelTitleText(title) },
            error = { MyListPanelTitleText(title) },
            modifier = Modifier.heightIn(max = 62.dp).widthIn(max = 300.dp),
        )
    }
}

@Composable
private fun MyListPanelTitleText(title: String) {
    Text(
        text = title,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = AppText.largeTitle.copy(
            fontSize = 32.sp,
            lineHeight = (32f * 1.05f).sp,
            letterSpacing = (-0.6).sp,
            fontWeight = FontWeight.ExtraBold,
        ),
    )
}
