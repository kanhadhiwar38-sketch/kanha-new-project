/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/episode_filter.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import com.example.core.locale.AppStrings
import com.example.core.models.Episode
import com.example.core.models.scanlatorLabel
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.ceil

/** CloudStream-style chunk size for long season navigation (1–50, 51–100, …). */
const val EPISODE_RANGE_CHUNK: Int = 50

/**
 * Filters [episodes] by a case-insensitive substring [query] over each
 * episode's title and number. An empty/whitespace query returns the list
 * unchanged. A whole-number match ignores the trailing `.0` (so "12" matches
 * episode `12.0`, and "1.5" matches `1.5`).
 */
fun filterEpisodes(episodes: List<Episode>, query: String): List<Episode> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return episodes
    return episodes.filter { e ->
        if (e.title.lowercase().contains(q)) return@filter true
        val n = e.number
        if (n != null) {
            val s = if (n == kotlin.math.round(n)) n.toInt().toString() else n.toString()
            if (s.contains(q)) return@filter true
        }
        false
    }
}

/** How many range chips a list of [total] episodes needs. */
fun episodeRangeCount(total: Int): Int =
    if (total <= 0) 0 else ceil(total.toDouble() / EPISODE_RANGE_CHUNK).toInt()

/** Which range chip holds [localIndex] in the filtered list (-1 → 0). */
fun episodeRangeIndex(localIndex: Int, total: Int? = null, reversed: Boolean = false): Int {
    if (localIndex < 0) return 0
    if (!reversed || total == null) return localIndex / EPISODE_RANGE_CHUNK
    val firstRangeLength = total % EPISODE_RANGE_CHUNK
    if (firstRangeLength == 0 || localIndex < firstRangeLength) return 0
    return 1 + (localIndex - firstRangeLength) / EPISODE_RANGE_CHUNK
}

/**
 * Position for a 1-based episode number when the source omits episode
 * numbers and the row falls back to its list position.
 */
fun episodePositionForNumber(number: Int, total: Int, reversed: Boolean = false): Int =
    if (reversed) total - number else number - 1

/** Inclusive start, exclusive end slice bounds for [rangeIndex]. */
fun episodeRangeSlice(rangeIndex: Int, total: Int, reversed: Boolean = false): IntRange {
    if (total <= 0) return IntRange.EMPTY
    if (reversed) {
        val remainder = total % EPISODE_RANGE_CHUNK
        val firstRangeLength = if (remainder == 0) EPISODE_RANGE_CHUNK else remainder
        val index = rangeIndex.coerceIn(0, episodeRangeCount(total))
        val start = (if (index == 0) 0 else firstRangeLength + (index - 1) * EPISODE_RANGE_CHUNK)
            .coerceIn(0, total)
        val end = (start + if (index == 0) firstRangeLength else EPISODE_RANGE_CHUNK)
            .coerceIn(0, total)
        return start until end
    }
    val start = (rangeIndex * EPISODE_RANGE_CHUNK).coerceIn(0, total)
    val end = (start + EPISODE_RANGE_CHUNK).coerceIn(0, total)
    return start until end
}

fun episodeNumLabel(e: Episode, fallback: Int): String =
    (e.number?.toInt() ?: fallback).toString()

/** Display label for a range chip, e.g. `1–50` or `51–60`. */
fun episodeRangeLabel(
    episodes: List<Episode>,
    rangeIndex: Int,
    reversed: Boolean = false,
    fallbackNumber: ((Episode) -> Int)? = null,
): String {
    val total = episodes.size
    if (total == 0) return ""
    val safeRangeIndex = rangeIndex.coerceIn(0, episodeRangeCount(total) - 1)
    val slice = episodeRangeSlice(safeRangeIndex, total, reversed)
    val start = slice.first
    val end = slice.last
    val fallbackStart = fallbackNumber?.invoke(episodes[start])
        ?: if (reversed) total - start else start + 1
    val fallbackEnd = fallbackNumber?.invoke(episodes[end])
        ?: if (reversed) total - end else end + 1
    return "${episodeNumLabel(episodes[start], fallbackStart)}" +
        "–${episodeNumLabel(episodes[end], fallbackEnd)}"
}

/*
 * Migrated 1:1 from: lib/features/detail/chapter_meta.dart
 * (kept in this file: both are the pure episode/chapter row helpers)
 */

/**
 * Line 2 of a chapter row in reading (manga/novel) mode.
 *
 * Reads `scanlator · relative date`, dropping whichever half is missing.
 * Returns null when there's nothing to show.
 */
fun chapterMetaLine(l10n: AppStrings, ep: Episode, nowMs: Long = System.currentTimeMillis()): String? {
    val parts = listOfNotNull(
        scanlatorLabel(ep.scanlator),
        relativeDate(l10n, ep.date, nowMs),
    )
    return if (parts.isEmpty()) null else parts.joinToString("  ·  ")
}

/**
 * "2 days ago" for anything we can parse as a date; the raw string verbatim
 * when we can't; null for empty/absent.
 */
fun relativeDate(l10n: AppStrings, raw: String?, nowMs: Long = System.currentTimeMillis()): String? {
    val s = raw?.trim()
    if (s.isNullOrEmpty()) return null
    val parsedMs = parseEpisodeDateMs(s) ?: return s
    val days = ((nowMs - parsedMs) / 86_400_000L).toInt()
    return when {
        days <= 0 -> l10n.relativeToday
        days == 1 -> l10n.relativeYesterday
        days < 7 -> l10n.relativeDaysAgo(days)
        days < 30 -> l10n.relativeWeeksAgo(days / 7)
        days < 365 -> l10n.relativeMonthsAgo(days / 30)
        else -> l10n.relativeYearsAgo(days / 365)
    }
}

private val EPISODE_DATE_PATTERNS = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd'T'HH:mm:ss",
    "yyyy-MM-dd HH:mm:ss",
    "yyyy-MM-dd",
    "dd/MM/yyyy",
    "MM/dd/yyyy",
    "dd MMM yyyy",
    "MMM dd, yyyy",
)

private fun parseEpisodeDateMs(raw: String): Long? {
    // Epoch seconds / millis some sources hand over as a bare number.
    raw.toLongOrNull()?.let { return if (it < 10_000_000_000L) it * 1000L else it }
    for (pattern in EPISODE_DATE_PATTERNS) {
        try {
            val fmt = SimpleDateFormat(pattern, Locale.US)
            fmt.isLenient = false
            return fmt.parse(raw)?.time ?: continue
        } catch (_: Exception) {
            // Try the next shape.
        }
    }
    return null
}
