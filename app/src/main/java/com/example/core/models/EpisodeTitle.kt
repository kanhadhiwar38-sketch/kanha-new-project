/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/episode_title.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import kotlin.math.roundToLong

private val SEASON_EP_PREFIX = Regex("^S\\d+\\s+E\\d+\\s*[-–—]?\\s*")
private val GENERIC_CARD_NAME = Regex("^(episode|ep\\.?|e)?\\s*[\\d.]+$", RegexOption.IGNORE_CASE)
private val LEFTOVER_SEASON_EP = Regex("^S\\d+\\s*[·.]\\s*E\\d+\\s*$", RegexOption.IGNORE_CASE)

/**
 * Strip a leading `S1 E3 -` prefix so multi-season source titles show a
 * clean name. No-op when the title has no such prefix.
 */
fun cleanTitle(title: String): String =
    title.replaceFirst(SEASON_EP_PREFIX, "").trim()

/**
 * Drop a leading generic "Episode 12" / "Ep. 12" / "E12" / "12." marker.
 * Empty result means the source title was only that marker.
 */
fun stripGenericEpisodePrefix(title: String, n: Int): String {
    val t = title.trim()
    val word = Regex(
        "^(?:episode|ep\\.?|e)\\s*0*$n(?![0-9])\\s*[:\\-–—.)\\]]*\\s*",
        RegexOption.IGNORE_CASE,
    )
    val bare = Regex("^0*$n(?![0-9])\\s*[:\\-–—.)\\]]+\\s*")
    val match = word.find(t) ?: bare.find(t) ?: return t
    return t.substring(match.range.last + 1).trim()
}

/** Returns the episode number as an [Int] if finite and whole-valued. */
fun episodeNumberInt(ep: Episode): Int? {
    val n = ep.number ?: return null
    if (!n.isFinite() || n != n.roundToLong().toDouble()) return null
    return n.toInt()
}

/**
 * Visible episode name: source title when it is real, else AniZip/TMDB
 * [Episode.metaTitle]. Generic "Episode N" source titles do not count.
 */
fun episodeDisplayTitle(
    ep: Episode,
    sourceTitle: String? = null,
    number: Int? = null,
): String? {
    val n = number ?: episodeNumberInt(ep)
    var src = (sourceTitle ?: ep.title).trim()
    src = cleanTitle(src)
    if (n != null) src = stripGenericEpisodePrefix(src, n)
    if (src.isNotEmpty()) return src

    var meta = ep.metaTitle?.trim().orEmpty()
    if (meta.isEmpty()) return null
    meta = cleanTitle(meta)
    if (n != null) meta = stripGenericEpisodePrefix(meta, n)
    return meta.ifEmpty { null }
}

/**
 * The episode's real name for the loading card, or `null` when the source only
 * has a generic "Episode 12" (the card shows the number big already).
 */
fun episodeCardName(ep: Episode): String? {
    val name = episodeDisplayTitle(ep) ?: return null
    return if (ep.number != null && GENERIC_CARD_NAME.matches(name)) null else name
}

/**
 * Player / Discord details line: `Episode 47 · The Title`, or `Episode 47`
 * when no real name is known.
 */
fun episodePresenceDetails(ep: Episode, fallbackNumber: Int? = null): String? {
    val n = episodeNumberInt(ep) ?: fallbackNumber
    val title = episodeDisplayTitle(ep, number = n)
    if (n == null) return title
    if (title == null) return "Episode $n"
    return "Episode $n · $title"
}

/** True when [title] is empty or only a generic "Episode N" / "S1 · E2" marker. */
fun isGenericEpisodeTitle(title: String?, number: Int?): Boolean {
    val t = title?.trim().orEmpty()
    if (t.isEmpty()) return true
    var cleaned = cleanTitle(t)
    if (number != null) cleaned = stripGenericEpisodePrefix(cleaned, number)
    // Also treat "S1 · E3" / "S1 E3" leftovers after cleanTitle as generic.
    cleaned = cleaned.replaceFirst(LEFTOVER_SEASON_EP, "").trim()
    return cleaned.isEmpty()
}

/**
 * Keep catalogue / AniZip / TMDB display fields when a stream-source episode
 * list replaces an already-painted one (same episode numbers).
 *
 * Returns [next] unchanged when no episode metadata was merged.
 */
fun carryEpisodeDisplayMeta(
    previous: List<Episode>?,
    next: List<Episode>,
): List<Episode> {
    if (previous.isNullOrEmpty() || next.isEmpty()) return next
    val byNum = LinkedHashMap<Int, Episode>()
    for (e in previous) {
        val n = episodeNumberInt(e)
        if (n != null) byNum[n] = e
    }
    if (byNum.isEmpty()) return next

    var changed = false
    val out = next.map { e ->
        val n = episodeNumberInt(e)
        val prev = if (n == null) null else byNum[n]
        if (prev == null) return@map e

        val keepTitle = isGenericEpisodeTitle(e.title, n) &&
            !isGenericEpisodeTitle(prev.title, n)
        val merged = e.copy(
            title = if (keepTitle) prev.title else e.title,
            description = prev.description ?: e.description,
            metaTitle = prev.metaTitle ?: e.metaTitle,
            thumbnail = if (!prev.thumbnail.isNullOrEmpty()) prev.thumbnail else e.thumbnail,
            date = if (!prev.date.isNullOrEmpty()) prev.date else e.date,
            rating = prev.rating ?: e.rating,
            runtimeMinutes = prev.runtimeMinutes ?: e.runtimeMinutes,
            season = e.season ?: prev.season,
        )
        if (merged != e) {
            changed = true
        }
        merged
    }
    return if (changed) out else next
}
