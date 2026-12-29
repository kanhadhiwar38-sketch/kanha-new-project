/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/parental_guide_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.metadata.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One line of the content warnings card: a category and how strong it is. */
data class ParentalWarning(
    val label: String,
    val severity: String,
) {
    fun toJson(): Map<String, String> = mapOf(
        "label" to label,
        "severity" to severity,
    )
}

/**
 * IMDb "Parents Guide" levels (Violence · Moderate, Profanity · Mild ...) for
 * the short card shown when playback starts.
 *
 * Only the IMDb id is sent. Every failure just returns an empty list so
 * playback is never blocked or delayed.
 */
class ParentalGuideService(
    private val client: OkHttpClient = defaultClient(),
) {
    private val lock = Any()
    private val byImdb = LinkedHashMap<String, List<ParentalWarning>>()
    private val imdbByTmdb = HashMap<Pair<Boolean, Int>, String>()

    /** Warnings for a title, worst first, at most five. Empty when unknown. */
    suspend fun warnings(
        imdbId: String? = null,
        tmdbId: Int? = null,
        isTv: Boolean,
    ): List<ParentalWarning> = withContext(Dispatchers.IO) {
        try {
            val id = resolveImdb(imdbId, tmdbId, isTv) ?: return@withContext emptyList()
            synchronized(lock) { byImdb[id] }?.let { return@withContext it }

            val req = Request.Builder()
                .url("$BASE/titles/$id/parentsGuide")
                .header("Accept", "application/json")
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
            val result = if (body.isNullOrEmpty()) emptyList() else parse(JSONObject(body))
            synchronized(lock) {
                if (byImdb.size >= MAX_CACHED) {
                    val firstKey = byImdb.keys.firstOrNull()
                    if (firstKey != null) byImdb.remove(firstKey)
                }
                byImdb[id] = result
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun resolveImdb(imdbId: String?, tmdbId: Int?, isTv: Boolean): String? {
        val direct = imdbId?.let { IMDB_PATTERN.find(it)?.value }
        if (direct != null) return direct
        if (tmdbId == null || tmdbId <= 0) return null
        val key = isTv to tmdbId
        synchronized(lock) { imdbByTmdb[key] }?.let { return it }

        val path = if (isTv) "tv" else "movie"
        val req = Request.Builder()
            .url("${Tmdb.BASE}/$path/$tmdbId/external_ids")
            .build()
        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body?.string()
        } ?: return null
        val value = JSONObject(body).optString("imdb_id", "")
        if (!IMDB_PATTERN.containsMatchIn(value)) return null
        synchronized(lock) { imdbByTmdb[key] = value }
        return value
    }

    companion object {
        private const val BASE = "https://api.tiffara.com"
        private const val MAX_CACHED = 200
        private val IMDB_PATTERN = Regex("""tt\d+""")

        // Display order for equal severities, and the IMDb category each reads.
        private val CATEGORIES = listOf(
            "SEXUAL_CONTENT" to "Nudity",
            "VIOLENCE" to "Violence",
            "PROFANITY" to "Profanity",
            "ALCOHOL_DRUGS" to "Alcohol/Drugs",
            "FRIGHTENING_INTENSE_SCENES" to "Frightening",
        )

        private val RANK = mapOf(
            "severe" to 0,
            "moderate" to 1,
            "mild" to 2,
        )

        /**
         * Turns the service's JSON into warning lines. A category only counts
         * when more people voted for some level above `"none"` than for `"none"`.
         */
        fun parse(json: JSONObject?): List<ParentalWarning> {
            val list = json?.optJSONArray("parentsGuide") ?: return emptyList()
            val byCategory = HashMap<String, JSONObject>()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val cat = item.optString("category", "")
                if (cat.isNotEmpty()) {
                    byCategory[cat.uppercase(Locale.ROOT)] = item
                }
            }
            val found = ArrayList<Pair<String, String>>()
            for ((key, label) in CATEGORIES) {
                val level = dominant(byCategory[key])
                if (level != null) found.add(label to level)
            }
            val sorted = found.withIndex().sortedWith(
                compareBy(
                    { RANK[it.value.second] ?: 3 },
                    { it.index },
                ),
            )
            return sorted.take(5).map { (_, pair) ->
                val (label, level) = pair
                ParentalWarning(
                    label = label,
                    severity = level.replaceFirstChar { it.uppercaseChar() },
                )
            }
        }

        private fun dominant(category: JSONObject?): String? {
            val rows = category?.optJSONArray("severityBreakdowns") ?: return null
            var best: String? = null
            var bestVotes = -1
            var noneVotes = 0
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val level = row.optString("severityLevel", "").lowercase(Locale.ROOT)
                val votes = row.optInt("voteCount", 0)
                if (level == "none") {
                    noneVotes = votes
                } else if (RANK.containsKey(level) && votes > bestVotes) {
                    best = level
                    bestVotes = votes
                }
            }
            return if (best == null || bestVotes <= noneVotes) null else best
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }
}
