/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/media_item.dart & media_item.g.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import com.squareup.moshi.JsonClass

/**
 * Exact Kotlin port of `lib/core/models/media_item.dart` & `media_item.g.dart`.
 *
 * One row in a search / browse listing.
 */
@JsonClass(generateAdapter = true)
data class MediaItem(
    val id: String,
    val title: String,
    /** Optional romanized / English alternative title. UI falls back to [title]. */
    val englishTitle: String? = null,
    val cover: String? = null,
    val coverHeaders: Map<String, String>? = null,
    /** Wide 16:9 art (AniList `bannerImage` / TMDB `backdrop_path`) for home hero. */
    val banner: String? = null,
    /** Addon title artwork; kept out of saved list and cloud payloads. */
    @Transient val titleLogo: String? = null,
    /** Catalogue artwork shape; browse hint, not saved library data. */
    @Transient val posterShape: String? = null,
    @Transient val landscapePoster: String? = null,
    val url: String,
    val type: ProviderType,
    val sourceId: String,
    /** Release quality ("4K", "HD", "CAM"…). Browse-time hint, not serialized. */
    @Transient val quality: String? = null,
    /** "SUB", "DUB" or "SUB DUB" badge for CloudStream anime listings. */
    val dubBadge: String? = null,
    val subCount: Int? = null,
    val dubCount: Int? = null,
    /** MyAnimeList id for tracker sync without re-fetching detail. */
    val malId: Int? = null,
    /** AniList media id (especially Korean/Chinese entries without MAL id). */
    val anilistId: Int? = null,
    /** TMDB id (movies/series) for Simkl tracking; [tmdbIsTv] selects namespace. */
    val tmdbId: Int? = null,
    val tmdbIsTv: Boolean = false,
    /** IMDb id (e.g. `tt1234567`) for Simkl tracking fallback. */
    val imdbId: String? = null,
    /** Metadata catalogue this title came from, stamped at save time. */
    val savedFrom: String? = null,
    /** Millis since epoch when saved, stamped alongside [savedFrom]. */
    val savedAtMs: Long? = null,
    /** Genres provided on search/browse item (Mihon/Aniyomi). */
    val genres: List<String> = emptyList(),
    /**
     * Publication status on list item. `null` (NOT [MediaStatus.UNKNOWN]) means
     * the source didn't specify a status.
     */
    val status: MediaStatus? = null,
    /** Community score, 0–100, from metadata catalogue; `null` on source rows. */
    val score: Int? = null,
    /** True only when a catalogue explicitly marks this listing adult. */
    val isAdult: Boolean = false,
) : HomeSectionMediaItemRef {

    /**
     * Wire-compatible JSON map matching `media_item.g.dart` `_$MediaItemToJson`.
     * Excludes runtime-only fields ([titleLogo], [posterShape], [landscapePoster], [quality]).
     */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "englishTitle" to englishTitle,
        "cover" to cover,
        "coverHeaders" to coverHeaders,
        "banner" to banner,
        "url" to url,
        "type" to type.wireValue,
        "sourceId" to sourceId,
        "dubBadge" to dubBadge,
        "subCount" to subCount,
        "dubCount" to dubCount,
        "malId" to malId,
        "anilistId" to anilistId,
        "tmdbId" to tmdbId,
        "tmdbIsTv" to tmdbIsTv,
        "imdbId" to imdbId,
        "savedFrom" to savedFrom,
        "savedAtMs" to savedAtMs,
        "genres" to genres,
        "status" to status?.wireValue,
        "score" to score,
        "isAdult" to isAdult,
    )

    companion object {
        /** Wire-compatible parser matching `media_item.g.dart` `_$MediaItemFromJson`. */
        fun fromJson(json: Map<String, Any?>): MediaItem {
            val coverHeadersMap = (json["coverHeaders"] as? Map<*, *>)
                ?.entries
                ?.associate { (k, v) -> k as String to v as String }
            val rawStatus = json["status"] as? String
            return MediaItem(
                id = json["id"] as String,
                title = json["title"] as String,
                englishTitle = json["englishTitle"] as? String,
                cover = json["cover"] as? String,
                coverHeaders = coverHeadersMap,
                banner = json["banner"] as? String,
                url = json["url"] as String,
                type = ProviderType.fromWire(json["type"] as? String),
                sourceId = json["sourceId"] as String,
                dubBadge = json["dubBadge"] as? String,
                subCount = (json["subCount"] as? Number)?.toInt(),
                dubCount = (json["dubCount"] as? Number)?.toInt(),
                savedFrom = json["savedFrom"] as? String,
                savedAtMs = (json["savedAtMs"] as? Number)?.toLong(),
                malId = (json["malId"] as? Number)?.toInt(),
                anilistId = (json["anilistId"] as? Number)?.toInt(),
                tmdbId = (json["tmdbId"] as? Number)?.toInt(),
                tmdbIsTv = json["tmdbIsTv"] as? Boolean ?: false,
                imdbId = json["imdbId"] as? String,
                genres = (json["genres"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                status = rawStatus?.let(MediaStatus::fromWire),
                score = (json["score"] as? Number)?.toInt(),
                isAdult = json["isAdult"] as? Boolean ?: false,
            )
        }
    }
}

/**
 * A catalogue page keeps its paging signal even when client-side filters
 * remove every item from that page.
 */
data class MediaItemPage(
    val items: List<MediaItem>,
    val hasMore: Boolean,
)

private val TITLE_DECORATIONS = Regex(
    "\\b(?:" +
        "(?:19|20)\\d{2}" +
        "|s\\d{1,2}(?:e\\d{1,3})?" +
        "|season\\s*\\d+|part\\s*\\d+|episode\\s*\\d+" +
        "|watch|online|full\\s*movie|free" +
        "|dual\\s*audio|multi\\s*audio" +
        "|\\d{3,4}p|4k|hd|cam|hdrip|webrip|bluray" +
        ")\\b",
    RegexOption.IGNORE_CASE,
)

private fun stripTitleDecorations(s: String): String =
    s.replace(TITLE_DECORATIONS, " ")

private val TITLE_NOISE = Regex(
    "\\b(?:" +
        "watch|online|full\\s*movie|free" +
        "|dual\\s*audio|multi\\s*audio" +
        "|\\d{3,4}p|4k|hd|cam|hdrip|webrip|bluray" +
        ")\\b",
    RegexOption.IGNORE_CASE,
)

private val AMPERSAND_VARIANTS = Regex("[&＆﹠]")
private val NON_ALNUM_UNICODE = Regex("[^\\p{L}\\p{N}]+")

private val FOLDED_LETTERS: Map<String, String> = mapOf(
    "á" to "a",
    "à" to "a",
    "â" to "a",
    "ä" to "a",
    "ã" to "a",
    "å" to "a",
    "ā" to "a",
    "é" to "e",
    "è" to "e",
    "ê" to "e",
    "ë" to "e",
    "ē" to "e",
    "í" to "i",
    "ì" to "i",
    "î" to "i",
    "ï" to "i",
    "ī" to "i",
    "ó" to "o",
    "ò" to "o",
    "ô" to "o",
    "ö" to "o",
    "õ" to "o",
    "ø" to "o",
    "ō" to "o",
    "ú" to "u",
    "ù" to "u",
    "û" to "u",
    "ü" to "u",
    "ū" to "u",
    "ñ" to "n",
    "ç" to "c",
    "ý" to "y",
    "ÿ" to "y",
    "ß" to "ss",
    "æ" to "ae",
    "œ" to "oe",
)

/**
 * Whether [m] is strictly the SAME TITLE as [wanted].
 * Preserves years and season/part markers; strips only noise words.
 * A MAL id match always wins outright.
 */
fun titleIdentityMatches(
    m: MediaItem,
    wanted: String,
    wantedMalId: Int? = null,
): Boolean {
    if (wantedMalId != null && m.malId != null && m.malId == wantedMalId) {
        return true
    }
    val want = normalizeTitle(wanted.replace(TITLE_NOISE, " "))
    if (want.isEmpty()) return false
    val title = normalizeTitle(m.title.replace(TITLE_NOISE, " "))
    val english = m.englishTitle?.let { normalizeTitle(it.replace(TITLE_NOISE, " ")) }
    return want == title || (english != null && want == english)
}

/**
 * Whether [m] is the title being looked for: same MAL id, or a normalized
 * title (or English title) equal to [wanted], [altTitle], or any of
 * [metadataAliases] after stripping [TITLE_DECORATIONS].
 */
fun titleMatches(
    m: MediaItem,
    wanted: String,
    altTitle: String? = null,
    metadataAliases: Iterable<String> = emptyList(),
    wantedMalId: Int? = null,
): Boolean {
    if (wantedMalId != null && m.malId != null && m.malId == wantedMalId) {
        return true
    }
    val wants = buildSet {
        add(normalizeTitle(stripTitleDecorations(wanted)))
        if (!altTitle.isNullOrEmpty()) {
            add(normalizeTitle(stripTitleDecorations(altTitle)))
        }
        for (alias in metadataAliases) {
            if (alias.isNotEmpty()) {
                add(normalizeTitle(stripTitleDecorations(alias)))
            }
        }
    }.filterTo(mutableSetOf()) { it.isNotEmpty() }

    val title = normalizeTitle(stripTitleDecorations(m.title))
    val english = m.englishTitle?.let { normalizeTitle(stripTitleDecorations(it)) }
    return wants.contains(title) || (english != null && wants.contains(english))
}

/**
 * Pick the search result that best matches a tapped relation / work.
 * Separate MAL-id pass ensures a MAL match anywhere beats an earlier title match.
 * Falls back to the first result when no exact match exists; `null` only if empty.
 */
fun bestTitleMatch(
    results: List<MediaItem>,
    wanted: String,
    altTitle: String? = null,
    metadataAliases: Iterable<String> = emptyList(),
    wantedMalId: Int? = null,
): MediaItem? {
    if (results.isEmpty()) return null
    if (wantedMalId != null) {
        for (m in results) {
            if (m.malId != null && m.malId == wantedMalId) return m
        }
    }
    for (m in results) {
        if (titleMatches(m, wanted, altTitle = altTitle, metadataAliases = metadataAliases)) {
            return m
        }
    }
    return results.first()
}

/**
 * Lowercase + expand `&` variants + fold Latin-1 accented letters + strip
 * non-letter/number characters for tolerant title matching.
 */
fun normalizeTitle(s: String): String {
    var out = s.lowercase().replace(AMPERSAND_VARIANTS, "and")
    for ((accented, plain) in FOLDED_LETTERS) {
        if (out.contains(accented)) {
            out = out.replace(accented, plain)
        }
    }
    return out.replace(NON_ALNUM_UNICODE, "")
}
