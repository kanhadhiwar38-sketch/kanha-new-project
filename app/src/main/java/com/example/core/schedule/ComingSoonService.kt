/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/schedule/coming_soon_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.schedule

import com.example.core.error.isOfflineErrorConfirmed
import com.example.core.metadata.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TreeMap

/**
 * Seam for `SimklCatalogue.rememberSimklId` until `lib/core/zmode/simkl_catalogue.dart` lands.
 */
object ComingSoonHooks {
    @Volatile
    var rememberSimklId: ((tmdbId: Int, rawSimklId: Any?) -> Unit)? = null
}

/** Parses `YYYY-MM-DD` or ISO-8601 date/datetime into local epoch ms. */
internal fun parseReleaseDateMs(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val s = raw.trim()
    if (s.length == 10 && s[4] == '-' && s[7] == '-') {
        return try {
            val y = s.substring(0, 4).toInt()
            val m = s.substring(5, 7).toInt()
            val d = s.substring(8, 10).toInt()
            Calendar.getInstance().apply {
                clear()
                set(y, m - 1, d, 0, 0, 0)
            }.timeInMillis
        } catch (_: Throwable) {
            null
        }
    }
    val patterns = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd",
    )
    for (p in patterns) {
        try {
            val fmt = SimpleDateFormat(p, Locale.US)
            if (p.endsWith("'Z'")) {
                fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            val parsed = fmt.parse(s)
            if (parsed != null) return parsed.time
        } catch (_: Throwable) {
        }
    }
    return null
}

private fun isoDateKey(epochMs: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    return fmt.format(java.util.Date(epochMs))
}

/** Maps a TMDB results array to entries; drops title-less or poster-and-date-less rows. */
fun parseTmdbComingSoonResults(
    results: List<*>,
    isTv: Boolean,
): List<ComingSoonEntry> {
    val out = ArrayList<ComingSoonEntry>(results.size)
    for (raw in results) {
        val row = raw as? Map<*, *> ?: continue
        val id = (row["id"] as? Number)?.toInt() ?: continue
        val title = ((if (isTv) row["name"] else row["title"]) as? String).orEmpty()
        if (title.isEmpty()) continue
        val posterPath = row["poster_path"] as? String
        val dateStr = (if (isTv) row["first_air_date"] else row["release_date"]) as? String
        val dateMs = parseReleaseDateMs(dateStr)
        val poster = if (!posterPath.isNullOrEmpty()) "${Tmdb.IMG}/w342$posterPath" else null
        if (poster == null && dateMs == null) continue
        val backdropPath = row["backdrop_path"] as? String
        val backdrop = if (!backdropPath.isNullOrEmpty()) "${Tmdb.IMG}/w780$backdropPath" else null
        val overview = row["overview"] as? String
        out.add(
            ComingSoonEntry(
                tmdbId = id,
                isTv = isTv,
                title = title,
                posterUrl = poster,
                releaseDateMs = dateMs,
                backdropUrl = backdrop,
                synopsis = overview?.trim()?.ifEmpty { null },
            ),
        )
    }
    return out
}

/** Maps Simkl's static calendar JSON rows into [ComingSoonEntry] items. */
fun parseSimklCalendar(
    rows: List<*>,
    isTv: Boolean,
): List<ComingSoonEntry> {
    val out = ArrayList<ComingSoonEntry>(rows.size)
    val seen = HashSet<String>(rows.size)
    for (raw in rows) {
        val row = raw as? Map<*, *> ?: continue
        val ids = row["ids"] as? Map<*, *>
        val tmdbRaw = ids?.get("tmdb")
        val tmdbId = (tmdbRaw as? Number)?.toInt() ?: tmdbRaw?.toString()?.toIntOrNull() ?: continue
        ComingSoonHooks.rememberSimklId?.invoke(tmdbId, ids?.get("simkl_id") ?: ids?.get("simkl"))

        val title = (row["title"] as? String)?.trim().orEmpty()
        if (title.isEmpty()) continue
        val dateMs = parseReleaseDateMs(row["date"]?.toString()) ?: continue

        var epLabel: String? = null
        val ep = row["episode"] as? Map<*, *>
        if (isTv && ep != null) {
            val sn = ep["season"]
            val en = ep["episode"]
            if (sn != null && en != null) {
                epLabel = "S${sn}E$en"
            }
        }
        val key = "$tmdbId|${isoDateKey(dateMs)}|${epLabel.orEmpty()}"
        if (!seen.add(key)) continue
        val poster = (row["poster"] as? String)?.trim()
        val rawRank = (row["rank"] as? Number)?.toInt()
        out.add(
            ComingSoonEntry(
                tmdbId = tmdbId,
                isTv = isTv,
                title = title,
                posterUrl = if (poster.isNullOrEmpty()) null else "https://simkl.in/posters/${poster}_m.jpg",
                releaseDateMs = dateMs,
                episodeLabel = epLabel,
                rank = if (rawRank != null && rawRank != 0) rawRank else null,
            ),
        )
    }
    return out
}

/** Concatenate + sort ascending by releaseDate; null dates sort last. */
fun mergeSortByDate(
    a: List<ComingSoonEntry>,
    b: List<ComingSoonEntry>,
): List<ComingSoonEntry> {
    val all = ArrayList<ComingSoonEntry>(a.size + b.size)
    all.addAll(a)
    all.addAll(b)
    all.sortWith { x, y ->
        val xd = x.releaseDateMs
        val yd = y.releaseDateMs
        when {
            xd == null && yd == null -> 0
            xd == null -> 1
            yd == null -> -1
            else -> xd.compareTo(yd)
        }
    }
    return all
}

/** Keep only genuinely-upcoming titles (release today or later) plus TBA (null date). */
fun onlyUpcoming(
    all: List<ComingSoonEntry>,
    nowMs: Long = System.currentTimeMillis(),
): List<ComingSoonEntry> {
    val cutoff = localMidnightMs(nowMs)
    return all.filter { it.releaseDateMs == null || it.releaseDateMs >= cutoff }
}

/** Groups coming-soon entries by local release day midnight ms, rank-first then alphabetical. */
fun groupSoonByLocalDay(entries: List<ComingSoonEntry>): Map<Long, List<ComingSoonEntry>> {
    val map = TreeMap<Long, MutableList<ComingSoonEntry>>()
    for (e in entries) {
        val d = e.releaseDateMs ?: continue
        val day = localMidnightMs(d)
        map.getOrPut(day) { ArrayList() }.add(e)
    }
    for (list in map.values) {
        list.sortWith { a, b ->
            val ra = a.rank
            val rb = b.rank
            if (ra != rb) {
                when {
                    ra == null -> 1
                    rb == null -> -1
                    else -> ra.compareTo(rb)
                }
            } else {
                a.title.lowercase(Locale.US).compareTo(b.title.lowercase(Locale.US))
            }
        }
    }
    return map
}

/**
 * Fetches upcoming movies & TV from Simkl's static calendar CDN with TMDB
 * Discover fallback. Returns `emptyList()` on any error.
 */
class ComingSoonService(
    private val client: OkHttpClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    var lastFailureOffline: Boolean = false
        private set

    private var cache: List<ComingSoonEntry>? = null
    private var cachedAtMs: Long = 0L

    suspend fun upcoming(): List<ComingSoonEntry> {
        lastFailureOffline = false
        val cached = cache
        if (cached != null && (clockMs() - cachedAtMs) < CACHE_TTL_MS) {
            return cached
        }
        val simkl = fromSimkl()
        if (simkl.isNotEmpty()) {
            cache = simkl
            cachedAtMs = clockMs()
            return simkl
        }
        return fromTmdb()
    }

    private suspend fun fromSimkl(): List<ComingSoonEntry> = try {
        coroutineScope {
            val tvDef = async { getJson(SIMKL_TV) as? List<*> ?: emptyList<Any?>() }
            val moviesDef = async { getJson(SIMKL_MOVIES) as? List<*> ?: emptyList<Any?>() }
            val tv = tvDef.await()
            val movies = moviesDef.await()
            val merged = mergeSortByDate(
                parseSimklCalendar(tv, isTv = true),
                parseSimklCalendar(movies, isTv = false),
            )
            onlyUpcoming(merged, clockMs())
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Throwable) {
        lastFailureOffline = isOfflineErrorConfirmed(e)
        emptyList()
    }

    private suspend fun fromTmdb(): List<ComingSoonEntry> {
        val now = clockMs()
        val from = tmdbDate(now)
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, 42)
        }
        val to = tmdbDate(cal.timeInMillis)
        return try {
            val movieUrl = "${Tmdb.BASE}/discover/movie".toHttpUrl().newBuilder()
                .addQueryParameter("primary_release_date.gte", from)
                .addQueryParameter("primary_release_date.lte", to)
                .addQueryParameter("sort_by", "popularity.desc")
                .addQueryParameter("with_release_type", "2|3")
                .build()
                .toString()
            val tvUrl = "${Tmdb.BASE}/discover/tv".toHttpUrl().newBuilder()
                .addQueryParameter("first_air_date.gte", from)
                .addQueryParameter("first_air_date.lte", to)
                .addQueryParameter("sort_by", "popularity.desc")
                .build()
                .toString()

            coroutineScope {
                val movieDef = async { getJson(movieUrl) }
                val tvDef = async { getJson(tvUrl) }
                val merged = mergeSortByDate(
                    parseTmdbComingSoonResults(resultsList(movieDef.await()), isTv = false),
                    parseTmdbComingSoonResults(resultsList(tvDef.await()), isTv = true),
                )
                onlyUpcoming(merged, now)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            lastFailureOffline = isOfflineErrorConfirmed(e)
            emptyList()
        }
    }

    private suspend fun getJson(url: String): Any? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("HTTP ${res.code} from ${req.url.host}")
            }
            val text = res.body?.string()?.trim().orEmpty()
            if (text.isEmpty()) return@use null
            when {
                text.startsWith("[") -> jsonArrayToList(JSONArray(text))
                text.startsWith("{") -> jsonObjectToMap(JSONObject(text))
                else -> null
            }
        }
    }

    private fun resultsList(data: Any?): List<*> =
        ((data as? Map<*, *>)?.get("results") as? List<*>) ?: emptyList<Any?>()

    companion object {
        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val SIMKL_TV = "https://data.simkl.in/calendar/tv.json"
        private const val SIMKL_MOVIES = "https://data.simkl.in/calendar/movie_release.json"

        internal fun tmdbDate(epochMs: Long): String {
            val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
            val y = cal.get(Calendar.YEAR).toString().padStart(4, '0')
            val m = (cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
            val d = cal.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
            return "$y-$m-$d"
        }

        private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(obj.length())
            val it = obj.keys()
            while (it.hasNext()) {
                val key = it.next()
                out[key] = jsonValueToKotlin(obj.opt(key))
            }
            return out
        }

        private fun jsonArrayToList(arr: JSONArray): List<Any?> =
            List(arr.length()) { i -> jsonValueToKotlin(arr.opt(i)) }

        private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(v)
            is JSONArray -> jsonArrayToList(v)
            else -> v
        }
    }
}
