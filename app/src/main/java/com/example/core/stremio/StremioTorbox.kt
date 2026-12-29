/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_torbox.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.debrid.TorboxStream
import com.example.core.debrid.TorboxStreamFilters
import java.util.Locale
import kotlin.math.roundToLong

fun stremioTorboxStream(choice: StremioLinkChoice): TorboxStream? {
    val stream = choice.stream
    val hash = stream.infoHash
    if (stream.kind != StremioStreamKind.TORRENT || hash == null) return null
    val videoId = choice.ref.videoId
    val prefix = "${choice.ref.itemId}:"
    val suffix = if (videoId != null && videoId.startsWith(prefix)) {
        videoId.substring(prefix.length).split(':')
    } else {
        emptyList()
    }
    return TorboxStream(
        hash = hash,
        fileIndex = stream.fileIndex,
        filenameHint = stream.fileName,
        season = if (suffix.size == 2) suffix.first().toIntOrNull() else null,
        episode = if (suffix.isNotEmpty()) suffix.last().toIntOrNull() else null,
    )
}

private val RESOLUTION_REGEX = Regex("\\b(4k|2160p|1080p|720p|480p)\\b")
private val SIZE_REGEX = Regex("\\b(\\d+(?:[.,]\\d+)?)\\s*(gib|gb|mib|mb)\\b")
private val DOLBY_VISION_REGEX = Regex("\\b(?:dolby[ ._-]*vision|dovi|dv)\\b")
private val HDR_REGEX = Regex("\\bhdr(?:10\\+?)?\\b")
private val CODEC_REGEXES = mapOf(
    "hevc" to Regex("\\b(?:hevc|[xh][ ._-]?265)\\b"),
    "avc" to Regex("\\b(?:avc|[xh][ ._-]?264)\\b"),
    "av1" to Regex("\\bav1\\b"),
)

private data class StreamRank(
    val choice: StremioLinkChoice,
    val original: Int,
    val cached: Boolean,
    val preference: Int,
    val quality: Int,
    val size: Long?,
)

private fun parseQuality(text: String): Int {
    var quality = 0
    for (match in RESOLUTION_REGEX.findAll(text)) {
        val value = match.value
        val height = if (value == "4k") {
            2160
        } else {
            value.substring(0, value.length - 1).toIntOrNull() ?: 0
        }
        if (height > quality) quality = height
    }
    return quality
}

private fun streamSize(stream: StremioStream, text: String): Long? {
    val reported = stream.videoSize
    if (reported != null && reported > 0L) return reported
    val match = SIZE_REGEX.find(text) ?: return null
    val amount = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val bytes = when (match.groupValues[2]) {
        "gib" -> 1073741824L
        "gb" -> 1000000000L
        "mib" -> 1048576L
        else -> 1000000L
    }
    val size = amount * bytes
    return if (size.isFinite() && size > 0.0) size.roundToLong() else null
}

private fun allowsRange(filter: String, present: Boolean): Boolean = when (filter) {
    "exclude" -> !present
    "only" -> present
    else -> true
}

private fun compareSize(left: Long?, right: Long?, descending: Boolean): Int {
    if (left == null) return if (right == null) 0 else 1
    if (right == null) return -1
    return if (descending) right.compareTo(left) else left.compareTo(right)
}

/**
 * Orders playable choices from one addon. Callers apply P2P availability and
 * platform constraints before ranking so hidden torrents never consume a slot.
 */
fun rankTorboxStreams(
    choices: Iterable<StremioLinkChoice>,
    filters: TorboxStreamFilters,
    isCached: (StremioLinkChoice) -> Boolean,
): List<StremioLinkChoice> {
    val ranked = ArrayList<StreamRank>()
    val minimum = parseQuality(filters.minQuality)
    val codec = CODEC_REGEXES[filters.codecFilter]
    for (choice in choices) {
        val stream = choice.stream
        val title = "${stream.name ?: ""} ${stream.description ?: ""}"
            .lowercase(Locale.ROOT)
            .replace('_', ' ')
        val quality = parseQuality(title)
        val dolbyVision = DOLBY_VISION_REGEX.containsMatchIn(title)
        val hdr = HDR_REGEX.containsMatchIn(title)
        if (quality < minimum ||
            !allowsRange(filters.dolbyVisionFilter, dolbyVision) ||
            !allowsRange(filters.hdrFilter, hdr) ||
            (codec != null && !codec.containsMatchIn(title))
        ) {
            continue
        }
        ranked.add(
            StreamRank(
                choice = choice,
                original = ranked.size,
                cached = isCached(choice),
                preference = (if (filters.dolbyVisionFilter == "prefer" && dolbyVision) 1 else 0) +
                    (if (filters.hdrFilter == "prefer" && hdr) 1 else 0),
                quality = quality,
                size = streamSize(stream, title),
            ),
        )
    }

    ranked.sortWith { left, right ->
        if (left.cached != right.cached) return@sortWith if (left.cached) -1 else 1
        val pref = right.preference.compareTo(left.preference)
        if (pref != 0) return@sortWith pref
        val order = when (filters.streamSortMode) {
            "quality" -> right.quality.compareTo(left.quality)
            "size_desc" -> compareSize(left.size, right.size, descending = true)
            "size_asc" -> compareSize(left.size, right.size, descending = false)
            else -> 0
        }
        if (order == 0) left.original.compareTo(right.original) else order
    }

    val limit = filters.maxResults
    val slice = if (limit == 0) ranked else ranked.take(limit)
    return slice.map { it.choice }
}
