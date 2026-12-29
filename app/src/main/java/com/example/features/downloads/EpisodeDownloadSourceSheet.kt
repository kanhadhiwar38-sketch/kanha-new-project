/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/episode_download_source_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.download.DownloadManager
import com.example.core.download.DownloadRecord
import com.example.core.download.SizeEstimate
import com.example.core.download.estimateEpisodeBytes
import com.example.core.download.formatApproxBytes
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.models.Episode
import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import java.net.URI
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private fun sourceName(l10n: AppStrings, source: VideoSource, index: Int): String {
    val label = source.label?.trim()
    if (!label.isNullOrEmpty()) return label
    val quality = source.quality?.trim()
    if (!quality.isNullOrEmpty()) return quality
    val host = runCatching { URI(source.url).host }.getOrNull()
        ?.removePrefix("www.").orEmpty()
    return if (host.isNotEmpty()) {
        l10n.serverWithHost(index + 1, host)
    } else {
        l10n.serverNumber(index + 1)
    }
}

/**
 * Show id for a download: the known id, else an existing record for the same
 * source+show URL, else [loadShowId]. Throws when nothing resolves, like Dart.
 */
suspend fun resolveEpisodeDownloadShowId(
    sourceId: String,
    showUrl: String,
    knownId: String? = null,
    downloads: Iterable<DownloadRecord>,
    loadShowId: suspend () -> String,
): String {
    if (!knownId.isNullOrEmpty()) return knownId
    for (record in downloads) {
        if (record.sourceId == sourceId && record.showUrl == showUrl) {
            return record.showId
        }
    }
    val id = loadShowId()
    check(id.isNotEmpty()) { "Missing download title ID" }
    return id
}

// Dart `seasonOf` (detail_cubit.dart) has no Kotlin port yet; same rule here.
private fun seasonOf(episode: Episode): Int? =
    episode.season ?: Regex("""^S(\d+)""").find(episode.title.trim())
        ?.groupValues?.get(1)?.toIntOrNull()

/** The single episode in [episodes] matching [original], or null if ambiguous. */
fun matchDownloadEpisode(original: Episode, episodes: List<Episode>): Episode? {
    val matches = episodes.filter { candidate ->
        (seasonOf(candidate) ?: 1) == (seasonOf(original) ?: 1) &&
            if (original.number != null) {
                candidate.number == original.number
            } else {
                candidate.url == original.url ||
                    (original.title.trim().isNotEmpty() &&
                        candidate.title.trim() == original.title.trim())
            }
    }
    return if (matches.size == 1) matches.single() else null
}

/** What the sheet hands back when the user picks a server. */
data class SingleEpisodeDownloadChoice(
    val chosen: VideoSource,
    val all: List<VideoSource>,
    val episode: Episode,
    val category: String,
)

/**
 * Server picker for one episode download. Resolves sources for the chosen
 * sub/dub category, probes each link's size a few at a time, and reports the
 * pick through [onChoice] (Dart popped the sheet with the same record).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EpisodeDownloadSourceSheet(
    title: String,
    category: String,
    episode: Episode,
    availableCategories: List<String>,
    resolve: suspend (Episode) -> List<VideoSource>,
    resolveEpisodes: suspend (String) -> Map<Int, List<Episode>>,
    onChoice: (SingleEpisodeDownloadChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val l10n = appStrings()
    var sources by remember { mutableStateOf<List<VideoSource>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var currentCategory by remember { mutableStateOf(category) }
    var currentEpisode by remember { mutableStateOf<Episode?>(null) }
    var request by remember { mutableIntStateOf(0) }
    // Estimated size per link url. Absent = not measured yet, null = unknown.
    val sizes = remember { mutableStateMapOf<String, SizeEstimate?>() }
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp

    LaunchedEffect(currentCategory) {
        val thisRequest = ++request
        currentEpisode = null
        sources = null
        sizes.clear()
        loading = true
        loadFailed = false
        try {
            var ep: Episode? = episode
            if (currentCategory != category) {
                val seasons = resolveEpisodes(currentCategory)
                if (thisRequest != request) return@LaunchedEffect
                val pool = seasons[seasonOf(episode) ?: 1] ?: emptyList()
                ep = matchDownloadEpisode(episode, pool)
            }
            if (ep == null) {
                loading = false
                return@LaunchedEffect
            }
            val resolved = resolve(ep)
            if (thisRequest != request) return@LaunchedEffect
            currentEpisode = ep
            val filtered = DownloadManager.sourcesForDownloadCategory(
                resolved,
                currentCategory,
            )
            sources = filtered
            loading = false
            // Fills in each link's size a few at a time, so a long list
            // doesn't open a dozen connections at once.
            probeSizes(filtered, episode.runtimeMinutes) { url, estimate ->
                if (thisRequest == request) sizes[url] = estimate
            }
        } catch (_: Exception) {
            if (thisRequest == request) {
                loadFailed = true
                loading = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.surface,
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 24.dp),
        ) {
            Text(text = l10n.downloadChooseServer, style = AppText.title)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = title,
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (availableCategories.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    for (cat in availableCategories) {
                        FilterChip(
                            selected = currentCategory == cat,
                            onClick = {
                                if (currentCategory != cat) currentCategory = cat
                            },
                            label = {
                                Text(text = if (cat == "dub") l10n.dub else l10n.sub)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.accentSoft,
                                selectedLabelColor = AppColors.accent,
                                labelColor = AppColors.textSecondary,
                            ),
                        )
                    }
                }
            }
            when {
                loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = AppColors.accent,
                        strokeWidth = 2.4.dp,
                    )
                }
                loadFailed || sources.isNullOrEmpty() -> Text(
                    text = if (loadFailed) {
                        l10n.couldntLoadDownloadOptions
                    } else {
                        l10n.noDownloadSourcesFound
                    },
                    style = AppText.body.copy(color = AppColors.textSecondary),
                    modifier = Modifier.padding(vertical = 24.dp),
                )
                else -> {
                    val list = sources.orEmpty()
                    LazyColumn(modifier = Modifier.heightIn(max = maxListHeight)) {
                        itemsIndexed(list) { index, source ->
                            SourceRow(
                                source = source,
                                index = index,
                                size = sizes[source.url],
                                onTap = {
                                    val ep = currentEpisode
                                    if (!loading && ep != null) {
                                        onChoice(
                                            SingleEpisodeDownloadChoice(
                                                chosen = source,
                                                all = list.ifEmpty { listOf(source) },
                                                episode = ep,
                                                category = currentCategory,
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun probeSizes(
    list: List<VideoSource>,
    runtimeMinutes: Int?,
    onSize: (String, SizeEstimate?) -> Unit,
) {
    var next = 0
    coroutineScope {
        val workers = (0 until 3).map {
            async {
                while (true) {
                    val index = synchronized(this@coroutineScope) {
                        if (next >= list.size) -1 else next++
                    }
                    if (index < 0) break
                    val source = list[index]
                    if (!source.url.startsWith("http")) continue
                    val estimate = estimateEpisodeBytes(
                        source,
                        runtimeMinutes = runtimeMinutes,
                    )
                    onSize(source.url, estimate)
                }
            }
        }
        workers.awaitAll()
    }
}

@Composable
private fun SourceRow(
    source: VideoSource,
    index: Int,
    size: SizeEstimate?,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val hls = source.container == SourceContainer.HLS ||
        (runCatching { URI(source.url).path }.getOrNull() ?: source.url)
            .lowercase().endsWith(".m3u8")
    val label = sourceName(l10n, source, index)
    val sub = listOfNotNull(
        source.quality?.trim()?.takeIf { it.isNotEmpty() },
        if (hls) l10n.hls else l10n.direct,
        size?.let { formatApproxBytes(it.bytes) },
    ).joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onTap)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = AppColors.accent,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = AppText.body.copy(color = AppColors.textPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = sub, style = AppText.caption)
        }
    }
}
