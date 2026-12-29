/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/title_badges.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import java.util.Locale

/**
 * The small facts shown in a row at the top of a title's Overview: the age
 * tag ("TV-MA") and the IMDb score. Both are optional; a title that has
 * neither simply shows no extras.
 */
data class TitleBadges(
    val ageRating: String? = null,
    /** One decimal, like "8.5". */
    val imdbRating: String? = null,
    /** The people behind the title, when they can be found. */
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    /** For a series' "created by". */
    val creators: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = ageRating == null &&
            imdbRating == null &&
            directors.isEmpty() &&
            writers.isEmpty() &&
            creators.isEmpty()
}

/** Result of [tmdbFromFind] (movie match preferred over series). */
data class TmdbFindMatch(
    val id: Int,
    val isTv: Boolean,
)

/** Director and writer credit lists. */
data class CreditsPair(
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
)

private val TMDB_WRITER_JOBS = setOf("Writer", "Screenplay", "Story", "Novel")
private val ANILIST_DIRECTOR_ROLES = setOf("Director", "Chief Director")
private val ANILIST_WRITER_ROLES = setOf(
    "Original Creator",
    "Original Story",
    "Series Composition",
    "Script",
)

/**
 * The age certification out of a TMDB title fetched with
 * `append_to_response=release_dates` (movies) or `content_ratings` (series).
 *
 * Prefers `US` and otherwise takes the first country that has one.
 */
fun certificationFrom(tmdb: Map<String, Any?>, isTv: Boolean): String? {
    val block = tmdb[if (isTv) "content_ratings" else "release_dates"] as? Map<*, *>
    val results = block?.get("results") as? List<*> ?: return null

    fun certOf(entry: Map<*, *>): String? {
        if (isTv) return cleanBadgeString(entry["rating"])
        val dates = entry["release_dates"] as? List<*> ?: return null
        for (d in dates) {
            val map = d as? Map<*, *> ?: continue
            val c = cleanBadgeString(map["certification"])
            if (c != null) return c
        }
        return null
    }

    var fallback: String? = null
    for (r in results) {
        val map = r as? Map<*, *> ?: continue
        val cert = certOf(map) ?: continue
        if (map["iso_3166_1"] == "US") return cert
        if (fallback == null) fallback = cert
    }
    return fallback
}

/**
 * The IMDb id (`tt1234567`) out of a TMDB title fetched with
 * `append_to_response=external_ids`.
 */
fun imdbIdFrom(tmdb: Map<String, Any?>): String? {
    val ids = tmdb["external_ids"] as? Map<*, *> ?: return null
    val id = cleanBadgeString(ids["imdb_id"])
    return if (id != null && id.startsWith("tt")) id else null
}

/**
 * The TMDB id (and whether it is a series) out of TMDB's "find by IMDb id"
 * answer. Takes the movie match first, then the series one.
 */
fun tmdbFromFind(found: Map<String, Any?>?): TmdbFindMatch? {
    fun firstId(list: Any?): Int? {
        val items = list as? List<*> ?: return null
        val first = items.firstOrNull() as? Map<*, *> ?: return null
        return (first["id"] as? Number)?.toInt()
    }
    firstId(found?.get("movie_results"))?.let { return TmdbFindMatch(id = it, isTv = false) }
    firstId(found?.get("tv_results"))?.let { return TmdbFindMatch(id = it, isTv = true) }
    return null
}

/**
 * The IMDb score out of a Cinemeta title answer (`{"meta":{"imdbRating":"8.5"}}`),
 * as one decimal, or null when there is none or it is not above zero.
 */
fun imdbRatingFrom(cinemeta: Map<String, Any?>?): String? {
    val meta = cinemeta?.get("meta") as? Map<*, *> ?: return null
    val raw = meta["imdbRating"]
    val value = (raw as? Number)?.toDouble() ?: raw?.toString()?.toDoubleOrNull()
    if (value == null || value <= 0.0) return null
    return String.format(Locale.US, "%.1f", value)
}

/** Up to [max] distinct names out of a list of names, or of `{name: ...}` maps. */
fun namesFrom(list: Any?, max: Int = 5): List<String> {
    val items = list as? List<*> ?: return emptyList()
    val out = ArrayList<String>()
    for (item in items) {
        val name = if (item is Map<*, *>) {
            cleanBadgeString(item["name"])
        } else {
            cleanBadgeString(item)
        }
        if (name != null && !out.contains(name)) {
            out.add(name)
        }
        if (out.size >= max) break
    }
    return out
}

/**
 * Director and writer names out of a Cinemeta title answer
 * (`{"meta":{"director":["A"],"writer":["B","C"]}}`).
 */
fun cinemetaCredits(cinemeta: Map<String, Any?>?): CreditsPair {
    val meta = cinemeta?.get("meta") as? Map<*, *> ?: return CreditsPair()
    return CreditsPair(
        directors = namesFrom(meta["director"]),
        writers = namesFrom(meta["writer"]),
    )
}

/**
 * Director and writer names out of a TMDB movie fetched with
 * `append_to_response=credits`.
 */
fun tmdbCrewCredits(tmdb: Map<String, Any?>): CreditsPair {
    val credits = tmdb["credits"] as? Map<*, *> ?: return CreditsPair()
    val crew = credits["crew"] as? List<*> ?: return CreditsPair()
    val directors = ArrayList<String>()
    val writers = ArrayList<String>()
    for (c in crew) {
        val map = c as? Map<*, *> ?: continue
        val name = cleanBadgeString(map["name"]) ?: continue
        val job = cleanBadgeString(map["job"]) ?: continue
        if (job == "Director" && !directors.contains(name)) directors.add(name)
        if (TMDB_WRITER_JOBS.contains(job) && !writers.contains(name)) writers.add(name)
    }
    return CreditsPair(
        directors = directors.take(5),
        writers = writers.take(5),
    )
}

/** "Created by" names out of a TMDB series. */
fun tmdbCreators(tmdb: Map<String, Any?>): List<String> =
    namesFrom(tmdb["created_by"])

/**
 * Director and writer names out of an AniList anime's `staff` edges
 * (`{staff:{edges:[{role, node:{name:{full}}}]}}`).
 */
fun anilistStaffCredits(media: Map<String, Any?>?): CreditsPair {
    val staff = media?.get("staff") as? Map<*, *> ?: return CreditsPair()
    val edges = staff["edges"] as? List<*> ?: return CreditsPair()
    val directors = ArrayList<String>()
    val writers = ArrayList<String>()
    for (e in edges) {
        val edgeMap = e as? Map<*, *> ?: continue
        val role = cleanBadgeString(edgeMap["role"]) ?: continue
        val node = edgeMap["node"] as? Map<*, *>
        val nameMap = node?.get("name") as? Map<*, *>
        val name = cleanBadgeString(nameMap?.get("full")) ?: continue
        if (ANILIST_DIRECTOR_ROLES.contains(role) && !directors.contains(name)) {
            directors.add(name)
        }
        if (ANILIST_WRITER_ROLES.contains(role) && !writers.contains(name)) {
            writers.add(name)
        }
    }
    return CreditsPair(
        directors = directors.take(4),
        writers = writers.take(4),
    )
}

/** "1h 45m", "2h", "48m" — or null when the length is unknown. */
fun formatRuntime(minutes: Int?): String? {
    if (minutes == null || minutes <= 0) return null
    val h = minutes / 60
    val m = minutes % 60
    if (h == 0) return "${m}m"
    return if (m == 0) "${h}h" else "${h}h ${m}m"
}

private fun cleanBadgeString(value: Any?): String? {
    val s = (value as? String)?.trim()
    return if (s.isNullOrEmpty()) null else s
}
