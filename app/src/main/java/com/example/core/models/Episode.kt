/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/episode.dart & episode.g.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import com.squareup.moshi.JsonClass

private val INVISIBLE_SCANLATOR_CHARS = Regex("[\\u200B-\\u200F\\uFEFF]")

/**
 * A scanlation group name fit to show, or `null` when there isn't really one.
 *
 * Strips invisible zero-width/BOM/bidi characters (U+200B..U+200F, U+FEFF)
 * before trimming so blank Mihon fields do not render invisible chips or stray
 * leading bullets. Use for DISPLAY only — never when constructing chapter IDs.
 */
fun scanlatorLabel(raw: String?): String? {
    if (raw == null) return null
    val cleaned = raw.replace(INVISIBLE_SCANLATOR_CHARS, "").trim()
    return cleaned.ifEmpty { null }
}

/**
 * Exact Kotlin port of `lib/core/models/episode.dart` (and generated JSON
 * serialization from `episode.g.dart`).
 *
 * One episode (or chapter) within a series. Uses the same wire keys
 * (`id`, `title`, `number`, `url`, `date`, `thumbnail`, `filler`).
 */
@JsonClass(generateAdapter = true)
data class Episode(
    val id: String,
    val title: String,
    val number: Double? = null,
    val url: String,
    val date: String? = null,
    val thumbnail: String? = null,
    val filler: Boolean = false,
    /**
     * Season number when the source reports one per episode (CloudStream does).
     * Not serialized: detail screen always fetches episodes fresh.
     */
    @Transient val season: Int? = null,
    /**
     * Which scanlation group released this chapter (manga / some novel sources).
     * Not serialized. Kept raw for ID differentiation; display via [scanlatorLabel].
     */
    @Transient val scanlator: String? = null,
    /** Per-episode synopsis (AniZip/TMDB); `null` when unknown. Not serialized. */
    @Transient val description: String? = null,
    /** Real episode title from AniZip/TMDB for generic "Episode N" rows. Not serialized. */
    @Transient val metaTitle: String? = null,
    /** Per-episode rating (0–10, AniZip/TMDB). Not serialized. */
    @Transient val rating: Double? = null,
    /** Per-episode runtime in minutes. Not serialized. */
    @Transient val runtimeMinutes: Int? = null,
    /**
     * Short, already-worded reason this can't be played yet ("Airs 12 Sep",
     * "Not out yet", "Not on HiAnime"), or `null` when playable/unknown.
     * Not serialized.
     */
    @Transient val unavailable: String? = null,
) {
    /** False only when something concrete is known to block playback. */
    val available: Boolean
        get() = unavailable == null

    /** Wire-compatible JSON map matching `episode.g.dart` `_$EpisodeToJson`. */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "number" to number,
        "url" to url,
        "date" to date,
        "thumbnail" to thumbnail,
        "filler" to filler,
    )

    companion object {
        /** Wire-compatible parser matching `episode.g.dart` `_$EpisodeFromJson`. */
        fun fromJson(json: Map<String, Any?>): Episode = Episode(
            id = json["id"] as String,
            title = json["title"] as String,
            number = (json["number"] as? Number)?.toDouble(),
            url = json["url"] as String,
            date = json["date"] as? String,
            thumbnail = json["thumbnail"] as? String,
            filler = json["filler"] as? Boolean ?: false,
        )
    }
}

/**
 * Where [ep] sits inside its OWN season, 1-based — or `null` when [ep] reports
 * no season or isn't in [eps].
 *
 * Counts by position rather than arithmetic on [Episode.number] so specials
 * and gaps never corrupt the season-relative index.
 */
fun seasonEpisodeOf(eps: List<Episode>, ep: Episode): Int? {
    val season = ep.season ?: return null
    var n = 0
    for (e in eps) {
        if (e.season != season) continue
        n++
        if (e.id == ep.id) return n
    }
    return null
}
