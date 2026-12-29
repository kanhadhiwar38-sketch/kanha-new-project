/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/skip_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.metadata.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.roundToLong
import kotlin.math.truncate

/** One opening/ending/recap interval to skip. */
data class SkipInterval(
    override val startMs: Long,
    override val endMs: Long,
    /** `"op"` (opening) | `"ed"` (ending) | `"recap"`. */
    val type: String,
) : SkipIntervalRef

/** Uses `endsWith("ed")` so `mixed-op` is not misclassified as an ending. */
fun isEndingSkip(type: String): Boolean = type.endsWith("ed")

/** Checked before [isEndingSkip] so recaps obey their own toggle. */
fun isRecapSkip(type: String): Boolean = type == "recap"

private fun skipEnabled(type: String, op: Boolean, ed: Boolean, recap: Boolean): Boolean = when {
    isRecapSkip(type) -> recap
    isEndingSkip(type) -> ed
    else -> op
}

/** Button label for a skip interval. */
fun skipLabel(type: String): String = when {
    isRecapSkip(type) -> "Skip Recap"
    isEndingSkip(type) -> "Skip Ending"
    else -> "Skip Opening"
}

/**
 * The interval to auto-skip at [positionMs], or `null` when nothing should fire.
 * [fired] holds interval `startMs` values already skipped for this episode.
 * The last 1 second is left alone to avoid landing past the interval end.
 */
fun autoSkipAt(
    intervals: List<SkipInterval>,
    positionMs: Long,
    op: Boolean,
    ed: Boolean,
    recap: Boolean,
    fired: Set<Long>,
): SkipInterval? {
    for (iv in intervals) {
        if (!skipEnabled(iv.type, op, ed, recap)) continue
        if (fired.contains(iv.startMs)) continue
        if (positionMs >= iv.startMs && positionMs < iv.endMs - 1_000L) return iv
    }
    return null
}

/** Skip timings from AniSkip for anime and IntroDB for movies and series. */
class SkipService(
    private val client: OkHttpClient,
) {
    private val lock = Any()
    private val malCache = HashMap<String, Int?>()
    private val imdbCache = HashMap<Pair<Boolean, Int>, String>()

    suspend fun introDbTimes(
        imdbId: String?,
        tmdbId: Int?,
        isTv: Boolean,
        season: Int?,
        episode: Double?,
        durationMs: Long,
    ): List<SkipInterval> = withContext(Dispatchers.IO) {
        if (durationMs <= 0L) return@withContext emptyList()
        if (isTv && (
                season == null ||
                    season < 1 ||
                    episode == null ||
                    !episode.isFinite() ||
                    episode < 1.0 ||
                    episode != truncate(episode)
                )
        ) {
            return@withContext emptyList()
        }
        try {
            var id = imdbId
            if (id == null || !IMDB_PATTERN.matches(id)) {
                if (tmdbId == null || tmdbId <= 0) return@withContext emptyList()
                val key = isTv to tmdbId
                id = synchronized(lock) { imdbCache[key] }
                if (id == null) {
                    val kind = if (isTv) "tv" else "movie"
                    val req = Request.Builder()
                        .url("${Tmdb.BASE}/$kind/$tmdbId/external_ids")
                        .build()
                    val body = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        resp.body?.string()
                    } ?: return@withContext emptyList()
                    val value = JSONObject(body).optString("imdb_id", "")
                    if (!IMDB_PATTERN.matches(value)) return@withContext emptyList()
                    synchronized(lock) { imdbCache[key] = value }
                    id = value
                }
            }
            val urlBuilder = "https://api.introdb.app/segments".toHttpUrl().newBuilder()
                .addQueryParameter("imdb_id", id)
            if (isTv) {
                urlBuilder.addQueryParameter("season", season.toString())
                urlBuilder.addQueryParameter("episode", episode!!.toInt().toString())
            } else {
                urlBuilder.addQueryParameter("is_movie", "true")
            }
            val req = Request.Builder().url(urlBuilder.build()).build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            } ?: return@withContext emptyList()
            val data = JSONObject(body)
            val result = ArrayList<SkipInterval>()
            for ((key, type) in INTRODB_KEYS) {
                if (!isTv && key != "outro") continue
                if (data.optBoolean("no_$key", false)) continue
                val seg = data.optJSONObject(key) ?: continue
                if (!seg.has("start_ms") || !seg.has("end_ms")) continue
                val start = seg.optLong("start_ms", -1L)
                val end = seg.optLong("end_ms", -1L)
                if (start < 0L || end <= start || end > durationMs) continue
                result.add(SkipInterval(startMs = start, endMs = end, type = type))
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun resolveMalId(title: String): Int? {
        synchronized(lock) {
            if (malCache.containsKey(title)) return malCache[title]
        }
        var mal: Int? = null
        try {
            val payload = JSONObject()
                .put("query", ANILIST_QUERY)
                .put("variables", JSONObject().put("search", title))
                .toString()
            val req = Request.Builder()
                .url(ANILIST_ENDPOINT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (resp.code >= 500) return@use null
                resp.body?.string()
            }
            if (!body.isNullOrEmpty()) {
                val media = JSONObject(body)
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
                if (media != null && media.has("idMal") && !media.isNull("idMal")) {
                    mal = media.optInt("idMal")
                }
            }
        } catch (_: Throwable) {
            // Leave mal null.
        }
        synchronized(lock) { malCache[title] = mal }
        return mal
    }

    /**
     * OP/ED/recap intervals for [episode] of the anime named [title].
     * Empty when not anime or absent from AniSkip.
     */
    suspend fun skipTimes(
        title: String,
        episode: Int,
        durationMs: Long,
    ): List<SkipInterval> = withContext(Dispatchers.IO) {
        val mal = resolveMalId(title) ?: return@withContext emptyList()
        try {
            val url = "https://api.aniskip.com/v2/skip-times/$mal/$episode" +
                "?types=op&types=ed&types=recap&episodeLength=${durationMs / 1000L}"
            val req = Request.Builder().url(url).build()
            val body = client.newCall(req).execute().use { resp ->
                if (resp.code >= 500) return@use null
                resp.body?.string()
            } ?: return@withContext emptyList()
            val map = JSONObject(body)
            if (!map.optBoolean("found", false)) return@withContext emptyList()
            val results = map.optJSONArray("results") ?: return@withContext emptyList()
            val out = ArrayList<SkipInterval>()
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                val iv = r.optJSONObject("interval") ?: continue
                val start = iv.optDouble("startTime", Double.NaN)
                val end = iv.optDouble("endTime", Double.NaN)
                if (!start.isFinite() || !end.isFinite() || end <= start) continue
                out.add(
                    SkipInterval(
                        startMs = (start * 1000.0).roundToLong(),
                        endMs = (end * 1000.0).roundToLong(),
                        type = r.optString("skipType", "op"),
                    ),
                )
            }
            out
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
        private const val ANILIST_QUERY =
            "query(\$search:String){ Media(search:\$search, type:ANIME){ idMal } }"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val IMDB_PATTERN = Regex("""^tt[0-9]+$""")
        private val INTRODB_KEYS = listOf(
            "intro" to "op",
            "recap" to "recap",
            "outro" to "ed",
        )
    }
}
