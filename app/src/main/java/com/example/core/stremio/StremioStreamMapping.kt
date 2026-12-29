/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_stream_mapping.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.playback.languageOfSource
import com.example.core.torrent.buildTorrentMagnet
import com.example.core.torrent.isTorrentUrl
import java.net.URI
import java.util.Locale

private val STREAM_QUALITY_REGEX = Regex(
    "\\b(2160p|4k|1080p|720p|480p|360p|cam)\\b",
    RegexOption.IGNORE_CASE,
)

/** Converts a playable Stremio link for the existing player. */
fun stremioVideoSource(
    choice: StremioLinkChoice,
    extraSubtitles: List<Subtitle> = emptyList(),
    streamAddonName: String? = null,
    allowTorrent: Boolean = true,
    torboxUrl: String? = null,
): VideoSource? {
    val stream = choice.stream
    val seen = LinkedHashSet<String>()
    val mergedSubs = ArrayList<Subtitle>(stream.subtitles.size + extraSubtitles.size)
    for (track in stream.subtitles) {
        if (seen.add(track.url)) {
            mergedSubs.add(
                Subtitle(
                    url = track.url,
                    lang = track.lang,
                    label = languageOfSource(track.lang)?.name ?: track.lang,
                    format = track.format,
                    providerName = streamAddonName,
                ),
            )
        }
    }
    for (track in extraSubtitles) {
        if (seen.add(track.url)) mergedSubs.add(track)
    }
    val quality = stremioStreamQuality("${stream.name ?: ""} ${stream.description ?: ""}")

    if (stream.kind == StremioStreamKind.DIRECT ||
        (stream.kind == StremioStreamKind.TORRENT && torboxUrl != null)
    ) {
        val url = torboxUrl ?: stream.url ?: return null
        return VideoSource(
            url = url,
            quality = quality,
            label = choice.label,
            container = stremioStreamContainer(url),
            headers = if (torboxUrl != null || stream.headers.isEmpty()) null else stream.headers,
            bingeGroup = stream.bingeGroup,
            subtitles = mergedSubs,
        )
    }

    if (stream.kind == StremioStreamKind.TORRENT && allowTorrent) {
        val hash = stream.infoHash ?: return null
        val magnet = buildTorrentMagnet(
            infoHash = hash,
            trackers = stream.trackers,
            fileIndex = stream.fileIndex,
        ) ?: return null
        return VideoSource(
            url = magnet,
            quality = quality,
            label = choice.label,
            container = SourceContainer.TORRENT,
            torrentFileIndex = stream.fileIndex,
            bingeGroup = stream.bingeGroup,
            subtitles = mergedSubs,
        )
    }

    return null
}

fun stremioStreamQuality(text: String): String? =
    STREAM_QUALITY_REGEX.find(text)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)

fun stremioStreamLabel(stream: StremioStream): String {
    val parts = buildList {
        if (!stream.name.isNullOrEmpty()) add(stream.name)
        if (!stream.description.isNullOrEmpty()) add(stream.description)
    }
    return if (parts.isEmpty()) "Stream" else parts.joinToString(" · ")
}

fun stremioStreamContainer(url: String): SourceContainer {
    val path = runCatching { URI(url).path }.getOrNull()?.lowercase(Locale.ROOT) ?: ""
    return when {
        path.endsWith(".m3u8") -> SourceContainer.HLS
        path.endsWith(".mp4") || path.endsWith(".mkv") -> SourceContainer.MP4
        else -> SourceContainer.UNKNOWN
    }
}

fun stremioPlayerPackage(
    sourceId: String,
    seed: VideoSource?,
    preferred: String,
): String = if (sourceId == K_STREMIO_SOURCE_ID && seed != null && isTorrentUrl(seed.url)) {
    ""
} else {
    preferred
}

fun stremioSeedSources(
    sourceId: String,
    seed: VideoSource?,
): List<VideoSource>? = if (sourceId == K_STREMIO_SOURCE_ID && seed != null) {
    listOf(seed)
} else {
    null
}
