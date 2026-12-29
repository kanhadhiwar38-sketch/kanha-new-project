/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_mapping.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import com.example.core.models.AudioKind
import com.example.core.models.Episode
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.ProviderType
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun statusFromInt(v: Int?): MediaStatus = when (v) {
    1 -> MediaStatus.ONGOING
    2 -> MediaStatus.COMPLETED
    5 -> MediaStatus.CANCELLED
    6 -> MediaStatus.HIATUS
    else -> MediaStatus.UNKNOWN
}

private fun itemStatus(v: Int?): MediaStatus? {
    val s = statusFromInt(v)
    return if (s == MediaStatus.UNKNOWN) null else s
}

private fun parseGenres(genre: String?): List<String> {
    if (genre.isNullOrEmpty()) return emptyList()
    return genre.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}

private fun millisToIso8601(millis: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return fmt.format(Date(millis))
}

private fun injectAniSrcMarker(
    sourceId: String,
    headers: Map<String, String>?,
): Map<String, String>? {
    if (headers.isNullOrEmpty()) return null
    val numericId = if (sourceId.startsWith("ani:")) sourceId.substring(4) else sourceId
    return LinkedHashMap<String, String>(headers.size + 1).apply {
        putAll(headers)
        put("x-ani-src", numericId)
    }
}

/** Converts one SAnime JSON map into a [MediaItem]. */
fun mediaItemFromSAnime(
    j: Map<String, Any?>,
    sourceId: String,
    headers: Map<String, String>? = null,
): MediaItem {
    val url = j["url"] as? String ?: ""
    return MediaItem(
        id = url,
        title = j["title"] as? String ?: "",
        cover = j["thumbnail_url"] as? String,
        coverHeaders = injectAniSrcMarker(sourceId, headers),
        url = url,
        type = ProviderType.ANIME,
        sourceId = sourceId,
        genres = parseGenres(j["genre"] as? String),
        status = itemStatus((j["status"] as? Number)?.toInt()),
    )
}

/** Converts one SAnime JSON map + pre-fetched episodes into a [MediaDetail]. */
fun mediaDetailFromSAnime(
    j: Map<String, Any?>,
    episodes: List<Episode>,
    sourceId: String,
    headers: Map<String, String>? = null,
): MediaDetail {
    val url = j["url"] as? String ?: ""
    return MediaDetail(
        id = url,
        title = j["title"] as? String ?: "",
        cover = j["thumbnail_url"] as? String,
        coverHeaders = injectAniSrcMarker(sourceId, headers),
        url = url,
        description = j["description"] as? String,
        status = statusFromInt((j["status"] as? Number)?.toInt()),
        genres = parseGenres(j["genre"] as? String),
        episodes = episodes,
        type = ProviderType.ANIME,
        sourceId = sourceId,
    )
}

/** Converts one SEpisode JSON map into an [Episode]. */
fun episodeFromSEpisode(j: Map<String, Any?>): Episode {
    val url = j["url"] as? String ?: ""
    val rawNum = (j["episode_number"] as? Number)?.toDouble()
    val epNum = if (rawNum != null && rawNum >= 0.0) rawNum else null
    val id = if (epNum != null) "ep-${String.format(Locale.US, "%.1f", epNum)}" else url
    val dateUpload = (j["date_upload"] as? Number)?.toLong()
    val dateStr = if (dateUpload != null && dateUpload > 0L) millisToIso8601(dateUpload) else null
    return Episode(
        id = id.ifEmpty { url },
        title = j["name"] as? String ?: "",
        number = epNum,
        url = url,
        date = dateStr,
        thumbnail = j["preview_url"] as? String,
        filler = j["fillermark"] as? Boolean ?: false,
    )
}

private val AUDIO_MARKER_REGEX = Regex(
    """\b(hard[\s-]?sub(?:bed)?|soft[\s-]?sub(?:bed)?|dub(?:bed)?|sub(?:bed)?|raw)\b""",
    RegexOption.IGNORE_CASE,
)

private val ORPHAN_SEPARATORS_REGEX = Regex("""^[\s\-–—·•|:/()\[\]]+|[\s\-–—·•|:/()\[\]]+$""")
private val DOUBLED_SEPARATORS_REGEX = Regex("""\s*([\-–—·•|])\s*\1*\s*""")
private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

data class ParsedAudioLabel(
    val kind: AudioKind,
    val quality: String?,
)

/** Splits an Aniyomi video title like `"Dub - 1080p"` into `(AudioKind.DUB, "1080p")`. */
fun audioKindFromTitle(title: String?): ParsedAudioLabel {
    if (title.isNullOrBlank()) return ParsedAudioLabel(AudioKind.UNKNOWN, null)
    val m = AUDIO_MARKER_REGEX.find(title)
        ?: return ParsedAudioLabel(AudioKind.UNKNOWN, title)
    val word = m.groupValues[1].lowercase(Locale.ROOT).replace(Regex("""[\s-]"""), "")
    val kind = when {
        word == "raw" -> AudioKind.RAW
        word.startsWith("dub") -> AudioKind.DUB
        else -> AudioKind.SUB
    }
    var rest = title.replaceRange(m.range, " ")
    rest = DOUBLED_SEPARATORS_REGEX.replace(rest) { match -> " ${match.groupValues[1]} " }
    rest = ORPHAN_SEPARATORS_REGEX.replace(rest, "").trim()
    rest = MULTI_SPACE_REGEX.replace(rest, " ")
    return ParsedAudioLabel(kind = kind, quality = rest.ifEmpty { null })
}

/** Falls back to [AudioKind.SUB] when at least one video in the list is marked Dub. */
fun fallbackAudioKind(videoTitles: Iterable<String?>): AudioKind {
    val anyDub = videoTitles.any { audioKindFromTitle(it).kind == AudioKind.DUB }
    return if (anyDub) AudioKind.SUB else AudioKind.UNKNOWN
}

/** Converts one Video JSON map (from native `getVideoList`) into a [VideoSource]. */
fun videoSourceFromVideo(
    j: Map<String, Any?>,
    fallbackKind: AudioKind = AudioKind.UNKNOWN,
): VideoSource {
    val videoUrl = j["videoUrl"] as? String ?: ""
    val lowerUrl = videoUrl.lowercase(Locale.ROOT)
    val container = if (lowerUrl.endsWith(".m3u8")) SourceContainer.HLS else SourceContainer.MP4

    val rawHeaders = j["headers"] as? Map<*, *>
    val headers = if (rawHeaders != null && rawHeaders.isNotEmpty()) {
        rawHeaders.entries.associate { (k, v) -> k.toString() to v.toString() }
    } else {
        null
    }

    val subtitles = ArrayList<Subtitle>()
    val rawSubs = j["subtitleTracks"] as? List<*>
    if (rawSubs != null) {
        for (s in rawSubs) {
            if (s is Map<*, *>) {
                val subUrl = s["url"] as? String ?: ""
                if (subUrl.isNotEmpty()) {
                    subtitles.add(
                        Subtitle(
                            url = subUrl,
                            lang = s["lang"] as? String ?: "",
                        ),
                    )
                }
            }
        }
    }

    val audio = audioKindFromTitle(j["videoTitle"] as? String)
    val quality = audio.quality
    val proxyUrl = j["proxyUrl"] as? String
    return VideoSource(
        url = videoUrl,
        quality = if (!quality.isNullOrEmpty()) quality else null,
        kind = if (audio.kind == AudioKind.UNKNOWN) fallbackKind else audio.kind,
        container = container,
        headers = if (headers.isNullOrEmpty()) null else headers,
        subtitles = subtitles,
        proxyUrl = if (!proxyUrl.isNullOrEmpty()) proxyUrl else null,
    )
}
