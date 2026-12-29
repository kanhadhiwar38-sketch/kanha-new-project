/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/downloaded_episode_playback.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import com.example.core.download.DownloadRecord
import com.example.core.download.DownloadStatus
import com.example.core.models.Episode
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource

private val SEASON_PREFIX = Regex(
    """^S(\d+)(?=E\d|\s|[·.]|$)""",
    RegexOption.IGNORE_CASE,
)

internal fun downloadSeason(record: DownloadRecord): Int? {
    record.episodeSeason?.let { return it }
    val idSeason = SEASON_PREFIX.find(record.episodeId.trim())
        ?.groupValues?.get(1)?.toIntOrNull()
    // CloudStream also uses S0 in IDs when the source reports no season.
    if (idSeason != null && idSeason != 0) return idSeason
    return SEASON_PREFIX.find(record.episodeTitle.trim())
        ?.groupValues?.get(1)?.toIntOrNull()
}

/** Episode queue + start index for playing a downloaded episode. */
data class DownloadedPlaybackQueue(
    val episodes: List<Episode>,
    val startIndex: Int,
)

fun downloadedEpisodePlaybackQueue(
    record: DownloadRecord,
    episodes: List<Episode>? = null,
    startIndex: Int = 0,
): DownloadedPlaybackQueue {
    if (episodes.isNullOrEmpty()) {
        return DownloadedPlaybackQueue(
            episodes = listOf(
                Episode(
                    id = record.episodeId,
                    title = record.episodeTitle,
                    number = record.episodeNumber,
                    url = record.episodeUrl,
                    season = downloadSeason(record),
                ),
            ),
            startIndex = 0,
        )
    }
    return DownloadedPlaybackQueue(
        episodes = episodes,
        startIndex = startIndex.coerceIn(0, episodes.lastIndex),
    )
}

/**
 * Queues finished downloads from the same source/category by season and
 * episode. Older records recover seasons from structured IDs or titles.
 * Ambiguous numbering keeps selected-episode playback instead of guessing
 * an order.
 */
suspend fun downloadedSiblingQueue(
    showRecords: List<DownloadRecord>,
    record: DownloadRecord,
    filePresent: suspend (DownloadRecord) -> Boolean,
): DownloadedPlaybackQueue {
    val done = mutableListOf<DownloadRecord>()
    for (r in showRecords) {
        if (r.sourceId != record.sourceId || r.category != record.category) continue
        if (r.status == DownloadStatus.DONE && filePresent(r)) done.add(r)
    }
    val seasons = done.associate { it.id to downloadSeason(it) }
    val positions = done.map { seasons[it.id] to it.episodeNumber }.toSet()
    if (done.none { it.id == record.id } ||
        done.any { it.episodeNumber == null } ||
        (seasons.values.contains(null) && seasons.values.any { it != null }) ||
        positions.size != done.size
    ) {
        return downloadedEpisodePlaybackQueue(record)
    }
    done.sortWith(
        compareBy<DownloadRecord> { seasons[it.id] ?: 0 }
            .thenBy { it.episodeNumber ?: 0.0 },
    )
    val episodes = done.map { r ->
        Episode(
            id = r.episodeId,
            title = r.episodeTitle,
            number = r.episodeNumber,
            url = r.episodeUrl,
            season = seasons[r.id],
        )
    }
    val startIndex = done.indexOfFirst { it.id == record.id }
    return DownloadedPlaybackQueue(
        episodes = episodes,
        startIndex = startIndex.coerceIn(0, episodes.lastIndex),
    )
}

/** Local-file [VideoSource] for a finished download, with offline subtitles. */
fun downloadedVideoSource(record: DownloadRecord): VideoSource {
    val path = record.filePath
    require(!path.isNullOrEmpty()) { "record.filePath" }
    return VideoSource(
        url = path,
        container = SourceContainer.MP4,
        subtitles = record.subtitles.map { subtitle ->
            Subtitle(
                url = subtitle.path,
                lang = subtitle.lang,
                label = subtitle.label,
                isDefault = subtitle.isDefault,
            )
        },
    )
}
