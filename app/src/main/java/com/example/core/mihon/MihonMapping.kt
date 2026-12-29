/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_mapping.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import com.example.core.models.Episode
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.PageImage
import com.example.core.models.ProviderType
import com.example.core.models.scanlatorLabel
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

private fun authorsToStudios(author: String?, artist: String?): List<String> {
    val result = ArrayList<String>(2)
    for (raw in listOf(author, artist)) {
        val v = raw?.trim()
        if (!v.isNullOrEmpty() && !result.contains(v)) {
            result.add(v)
        }
    }
    return result
}

private fun millisToIso8601(millis: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return fmt.format(Date(millis))
}

private fun injectMihonSrcMarker(
    sourceId: String,
    headers: Map<String, String>?,
): Map<String, String>? {
    if (headers.isNullOrEmpty()) return null
    val numericId = if (sourceId.startsWith("mihon:")) sourceId.substring(6) else sourceId
    return LinkedHashMap<String, String>(headers.size + 1).apply {
        putAll(headers)
        put("x-mihon-src", numericId)
    }
}

/** Converts one SManga JSON map into a [MediaItem]. */
fun mediaItemFromSManga(
    j: Map<String, Any?>,
    sourceId: String,
    headers: Map<String, String>? = null,
): MediaItem {
    val url = j["url"] as? String ?: ""
    return MediaItem(
        id = url,
        title = j["title"] as? String ?: "",
        cover = j["thumbnail_url"] as? String,
        coverHeaders = injectMihonSrcMarker(sourceId, headers),
        url = url,
        type = ProviderType.MANGA,
        sourceId = sourceId,
        genres = parseGenres(j["genre"] as? String),
        status = itemStatus((j["status"] as? Number)?.toInt()),
    )
}

/** Converts one SManga JSON map + pre-fetched chapter list into a [MediaDetail]. */
fun mediaDetailFromSManga(
    j: Map<String, Any?>,
    chapters: List<Episode>,
    sourceId: String,
    headers: Map<String, String>? = null,
): MediaDetail {
    val url = j["url"] as? String ?: ""
    return MediaDetail(
        id = url,
        title = j["title"] as? String ?: "",
        cover = j["thumbnail_url"] as? String,
        coverHeaders = injectMihonSrcMarker(sourceId, headers),
        url = url,
        description = j["description"] as? String,
        status = statusFromInt((j["status"] as? Number)?.toInt()),
        genres = parseGenres(j["genre"] as? String),
        studios = authorsToStudios(j["author"] as? String, j["artist"] as? String),
        episodes = chapters,
        type = ProviderType.MANGA,
        sourceId = sourceId,
    )
}

/** Converts one SChapter JSON map into an [Episode]. */
fun episodeFromSChapter(j: Map<String, Any?>): Episode {
    val url = j["url"] as? String ?: ""
    val name = j["name"] as? String ?: ""
    val rawNum = (j["chapter_number"] as? Number)?.toDouble()
    val chapterNum = if (rawNum != null && rawNum >= 0.0) {
        rawNum
    } else {
        parseChapterNumber(name)
    }
    val rawScanlator = (j["scanlator"] as? String)?.trim()
    val numberedId = if (chapterNum != null) {
        "ch-${String.format(Locale.US, "%.1f", chapterNum)}"
    } else {
        null
    }
    val id = if (numberedId != null && !rawScanlator.isNullOrEmpty()) {
        "$numberedId-$rawScanlator"
    } else {
        numberedId ?: url
    }
    val dateUpload = (j["date_upload"] as? Number)?.toLong()
    val dateStr = if (dateUpload != null && dateUpload > 0L) millisToIso8601(dateUpload) else null
    return Episode(
        id = id.ifEmpty { url },
        title = name,
        number = chapterNum,
        url = url,
        date = dateStr,
        scanlator = scanlatorLabel(rawScanlator),
    )
}

/** Converts a single resolved `MihonJson.pageToJson` object into a [PageImage]. */
fun pageImageFromJson(j: Map<String, Any?>): PageImage? {
    val imageUrl = j["imageUrl"] as? String
    if (imageUrl.isNullOrEmpty()) return null
    val rawHeaders = j["headers"] as? Map<*, *>
    val headers = if (rawHeaders != null && rawHeaders.isNotEmpty()) {
        rawHeaders.entries.associate { (k, v) -> k.toString() to v.toString() }
    } else {
        null
    }
    return PageImage(url = imageUrl, headers = headers)
}

/** Converts the full `getPages` JSON array into an ordered list of resolved [PageImage]s. */
fun pagesFromJson(raw: Any?): List<PageImage> {
    if (raw !is List<*>) return emptyList()
    val result = ArrayList<PageImage>(raw.size)
    for (element in raw) {
        if (element !is Map<*, *>) continue
        @Suppress("UNCHECKED_CAST")
        val page = pageImageFromJson(element as Map<String, Any?>)
        if (page != null) result.add(page)
    }
    return result
}

private val MARKED_CHAPTER_REGEX = Regex("""(?:chapter|chap|ch)\.?\s*(\d+(?:\.\d+)?)""")
private val HASH_CHAPTER_REGEX = Regex("""#\s*(\d+(?:\.\d+)?)""")
private val BARE_CHAPTER_REGEX = Regex("""(?<![\d.])(\d+(?:\.\d+)?)(?![\d.])""")

/**
 * Best-effort chapter number extracted from a chapter's display name when
 * `chapter_number` is negative (`-1.0`).
 */
fun parseChapterNumber(name: String): Double? {
    val n = name.lowercase(Locale.ROOT)
    MARKED_CHAPTER_REGEX.find(n)?.groupValues?.get(1)?.toDoubleOrNull()?.let {
        if (it >= 0.0) return it
    }
    HASH_CHAPTER_REGEX.find(n)?.groupValues?.get(1)?.toDoubleOrNull()?.let {
        if (it >= 0.0) return it
    }
    BARE_CHAPTER_REGEX.find(n)?.groupValues?.get(1)?.toDoubleOrNull()?.let {
        if (it >= 0.0) return it
    }
    return null
}
