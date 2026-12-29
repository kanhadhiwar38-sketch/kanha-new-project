/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/metadata_filters.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class MetaSeason {
    WINTER,
    SPRING,
    SUMMER,
    FALL,
    ;

    val wireName: String
        get() = name.lowercase(Locale.ROOT)
}

enum class MetaFormat(val wireName: String) {
    TV("tv"),
    MOVIE("movie"),
    OVA("ova"),
    SPECIAL("special"),
    MANGA("manga"),
    NOVEL("novel"),
    ONE_SHOT("oneShot"),
}

enum class MetaStatus(val wireName: String) {
    RELEASING("releasing"),
    FINISHED("finished"),
    NOT_YET_RELEASED("notYetReleased"),
    CANCELLED("cancelled"),
}

enum class MetaSort(val wireName: String) {
    POPULARITY("popularity"),
    SCORE("score"),
    TRENDING("trending"),
    NEWEST("newest"),
    TITLE("title"),
}

data class MetaFilters(
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val season: MetaSeason? = null,
    val format: MetaFormat? = null,
    val status: MetaStatus? = null,
    val sort: MetaSort = MetaSort.POPULARITY,
    val minScore: Int? = null,
    val adult: Boolean = false,
) {
    val isEmpty: Boolean
        get() = genres.isEmpty() &&
            tags.isEmpty() &&
            year == null &&
            season == null &&
            format == null &&
            status == null &&
            minScore == null &&
            !adult &&
            sort == MetaSort.POPULARITY

    val isNotEmpty: Boolean
        get() = !isEmpty

    val narrowsCatalogue: Boolean
        get() = genres.isNotEmpty() ||
            tags.isNotEmpty() ||
            year != null ||
            season != null ||
            format != null ||
            status != null ||
            minScore != null ||
            sort != MetaSort.POPULARITY

    fun toJson(): String {
        val obj = JSONObject()
        if (genres.isNotEmpty()) obj.put("g", JSONArray(genres))
        if (tags.isNotEmpty()) obj.put("t", JSONArray(tags))
        if (year != null) obj.put("y", year)
        if (season != null) obj.put("s", season.wireName)
        if (format != null) obj.put("f", format.wireName)
        if (status != null) obj.put("st", status.wireName)
        if (minScore != null) obj.put("ms", minScore)
        if (adult) obj.put("a", true)
        obj.put("so", sort.wireName)
        return obj.toString()
    }

    companion object {
        fun fromJson(raw: String?): MetaFilters? {
            if (raw.isNullOrEmpty()) return null
            return try {
                val m = JSONObject(raw)
                val genres = buildList {
                    val arr = m.optJSONArray("g")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                }
                val tags = buildList {
                    val arr = m.optJSONArray("t")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                }
                val year = if (m.has("y") && !m.isNull("y")) m.optInt("y") else null
                val minScore = if (m.has("ms") && !m.isNull("ms")) m.optInt("ms") else null
                val seasonStr = m.optString("s", "")
                val formatStr = m.optString("f", "")
                val statusStr = m.optString("st", "")
                val sortStr = m.optString("so", "")

                MetaFilters(
                    genres = genres,
                    tags = tags,
                    year = year,
                    season = MetaSeason.entries.firstOrNull { it.wireName == seasonStr },
                    format = MetaFormat.entries.firstOrNull { it.wireName == formatStr },
                    status = MetaStatus.entries.firstOrNull { it.wireName == statusStr },
                    minScore = minScore,
                    adult = m.optBoolean("a", false),
                    sort = MetaSort.entries.firstOrNull { it.wireName == sortStr }
                        ?: MetaSort.POPULARITY,
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

const val K_ADULT_GENRE: String = "Hentai"

fun metaGenresFor(kind: ZKind, adult: Boolean = false): List<String> {
    val base = baseMetaGenresFor(kind)
    if (!adult || kind == ZKind.MOVIE || kind == ZKind.TV) return base
    val out = base.toMutableList()
    val at = out.indexOfFirst { it > K_ADULT_GENRE }
    out.add(if (at < 0) out.size else at, K_ADULT_GENRE)
    return out.toList()
}

private fun baseMetaGenresFor(kind: ZKind): List<String> = when (kind) {
    ZKind.ANIME, ZKind.MANGA, ZKind.NOVEL -> listOf(
        "Action",
        "Adventure",
        "Comedy",
        "Drama",
        "Ecchi",
        "Fantasy",
        "Horror",
        "Mahou Shoujo",
        "Mecha",
        "Music",
        "Mystery",
        "Psychological",
        "Romance",
        "Sci-Fi",
        "Slice of Life",
        "Sports",
        "Supernatural",
        "Thriller",
    )

    ZKind.MOVIE, ZKind.TV -> listOf(
        "Action",
        "Adventure",
        "Animation",
        "Comedy",
        "Crime",
        "Documentary",
        "Drama",
        "Family",
        "Fantasy",
        "History",
        "Horror",
        "Music",
        "Mystery",
        "Romance",
        "Science Fiction",
        "Thriller",
        "War",
        "Western",
    )
}

private val tmdbMovieGenres: Map<String, Int> = mapOf(
    "Action" to 28,
    "Adventure" to 12,
    "Animation" to 16,
    "Comedy" to 35,
    "Crime" to 80,
    "Documentary" to 99,
    "Drama" to 18,
    "Family" to 10751,
    "Fantasy" to 14,
    "History" to 36,
    "Horror" to 27,
    "Music" to 10402,
    "Mystery" to 9648,
    "Romance" to 10749,
    "Science Fiction" to 878,
    "Thriller" to 53,
    "War" to 10752,
    "Western" to 37,
)

private val tmdbTvGenres: Map<String, Int> = mapOf(
    "Action" to 10759,
    "Adventure" to 10759,
    "Animation" to 16,
    "Comedy" to 35,
    "Crime" to 80,
    "Documentary" to 99,
    "Drama" to 18,
    "Family" to 10751,
    "Fantasy" to 10765,
    "History" to 36,
    "Mystery" to 9648,
    "Science Fiction" to 10765,
    "War" to 10768,
    "Western" to 37,
)

fun tmdbGenreNames(ids: List<Any?>, isTv: Boolean): List<String> {
    val table = if (isTv) tmdbTvGenres else tmdbMovieGenres
    val out = ArrayList<String>()
    for (raw in ids) {
        val id = (raw as? Number)?.toInt() ?: raw?.toString()?.toIntOrNull() ?: continue
        for ((name, tableId) in table) {
            if (tableId == id && !out.contains(name)) {
                out.add(name)
            }
        }
    }
    return out
}

fun tmdbGenreId(genre: String, isTv: Boolean): Int? =
    (if (isTv) tmdbTvGenres else tmdbMovieGenres)[genre]
