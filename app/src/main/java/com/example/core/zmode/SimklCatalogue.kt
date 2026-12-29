/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/simkl_catalogue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.Environment
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Movie/TV metadata from Simkl, as a stand-in for TMDB.
 * Ids remain `tmdb:<n>` so Detail, Tracker, and MatchStore stay compatible.
 */
class SimklCatalogue(
    private val client: OkHttpClient,
) : VideoCatalogue {

    private data class TimedRows(val atMs: Long, val rows: List<Any?>)

    private val fileCache = ConcurrentHashMap<String, TimedRows>()

    companion object {
        private const val API = "https://api.simkl.com"
        private const val FILES = "https://data.simkl.in/discover/trending"
        private const val LIST_EXTENDED = "title,tmdb"
        private const val FILE_TTL_MS = 60L * 60L * 1000L
        private const val ROW_LENGTH = 30

        private val ROWS = listOf(
            Triple("Trending movies", "movies/week_100", false),
            Triple("Trending series", "tv/week_100", true),
            Triple("Popular movies", "movies/month_100", false),
            Triple("Popular series", "tv/month_100", true),
        )

        private val simklByTmdb = ConcurrentHashMap<Int, Int>()
        private val REDIRECT_ID_RE = Regex("/(?:movies|tv|anime)/(\\d+)")

        fun rowTitles(): List<String> = ROWS.map { it.first }

        fun resetIdCache() = simklByTmdb.clear()

        fun rememberSimklId(tmdbId: Int, raw: Any?) {
            val id = (raw as? Number)?.toInt() ?: raw?.toString()?.toIntOrNull()
            if (id != null && id > 0) simklByTmdb[tmdbId] = id
        }

        suspend fun simklIdFor(
            client: OkHttpClient,
            tmdbId: Int,
            isTv: Boolean,
        ): Int? {
            simklByTmdb[tmdbId]?.let { return it }
            return withContext(Dispatchers.IO) {
                try {
                    val url = "$API/redirect".toHttpUrl().newBuilder()
                        .addQueryParameter("to", "simkl")
                        .addQueryParameter("tmdb", "$tmdbId")
                        .addQueryParameter("type", if (isTv) "tv" else "movie")
                        .build()
                    val noFollowClient = client.newBuilder()
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .build()
                    val req = Request.Builder().url(url).get().build()
                    noFollowClient.newCall(req).execute().use { res ->
                        val loc = res.header("location") ?: ""
                        val id = REDIRECT_ID_RE.find(loc)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        if (id != null) simklByTmdb[tmdbId] = id
                        id
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }

        private fun tmdbIdOf(c: ZCanonical): String {
            if (!c.id.startsWith("tmdb:")) {
                throw IllegalStateException("Simkl cannot resolve ${c.id}")
            }
            return c.id.substringAfter(':')
        }

        private fun poster(p: String?): String? =
            if (p.isNullOrEmpty()) null else "https://simkl.in/posters/${p}_m.jpg"

        private fun fanart(p: String?): String? =
            if (p.isNullOrEmpty()) null else "https://simkl.in/fanart/${p}_medium.jpg"

        private fun score(ratings: Any?): Int? {
            val simkl = (ratings as? Map<*, *>)?.get("simkl") as? Map<*, *> ?: return null
            val v = (simkl["rating"] as? Number)?.toDouble() ?: return null
            return if (v <= 0.0) null else (v * 10.0).roundToInt()
        }

        private fun votes(ratings: Any?): Int? {
            val simkl = (ratings as? Map<*, *>)?.get("simkl") as? Map<*, *> ?: return null
            return (simkl["votes"] as? Number)?.toInt()
        }

        private fun isoDate(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() }

        private fun items(data: Any?, isTv: Boolean): List<MediaItem> {
            val list = data as? List<*> ?: return emptyList()
            val out = ArrayList<MediaItem>()
            val seen = HashSet<String>()
            for (row in list) {
                val map = row as? Map<*, *> ?: continue
                val ids = map["ids"] as? Map<*, *>
                val tmdbRaw = ids?.get("tmdb")
                val tmdbId = (tmdbRaw as? Number)?.toInt() ?: tmdbRaw?.toString()?.toIntOrNull()
                    ?: continue
                rememberSimklId(tmdbId, ids?.get("simkl_id") ?: ids?.get("simkl"))
                val title = (map["title"] as? String).orEmpty().trim()
                if (title.isEmpty()) continue
                val c = ZCanonical(if (isTv) ZKind.TV else ZKind.MOVIE, "tmdb:$tmdbId")
                if (!seen.add(c.id)) continue
                out.add(
                    MediaItem(
                        id = c.id,
                        title = title,
                        cover = poster(map["poster"] as? String),
                        banner = fanart(map["fanart"] as? String),
                        url = ZmodeIds.showUrl(c),
                        type = ProviderType.MOVIE,
                        sourceId = ZmodeIds.SOURCE_ID,
                        tmdbId = tmdbId,
                        tmdbIsTv = isTv,
                        score = score(map["ratings"]),
                    ),
                )
            }
            return out
        }

        private fun episodesFor(m: Map<*, *>, c: ZCanonical, isTv: Boolean): List<Episode> {
            if (!isTv) {
                return listOf(
                    Episode(
                        id = "1",
                        title = m["title"] as? String ?: "Movie",
                        number = 1.0,
                        url = ZmodeIds.episodeUrl(c, 1),
                    ),
                )
            }
            val n = (m["total_episodes"] as? Number)?.toInt() ?: 0
            if (n <= 0) return emptyList()
            return (1..n).map { i ->
                Episode(
                    id = "$i",
                    title = "Episode $i",
                    number = i.toDouble(),
                    url = ZmodeIds.episodeUrl(c, i),
                )
            }
        }
    }

    private suspend fun getAny(path: String, query: Map<String, String>): Any? =
        withContext(Dispatchers.IO) {
            val urlBuilder = "$API$path".toHttpUrl().newBuilder()
            for ((k, v) in query) urlBuilder.addQueryParameter(k, v)
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("simkl-api-key", Environment.simklClientId)
                .get()
                .build()
            var lastError: Throwable? = null
            repeat(2) { attempt ->
                try {
                    return@withContext client.newCall(req).execute().use { res ->
                        // 4xx error bodies are not records either; throw so
                        // search callers empty out and detail falls back to
                        // the other provider instead of building a shell.
                        if (!res.isSuccessful) {
                            android.util.Log.w("SimklCatalogue", "GET $path -> ${res.code}")
                            throw IllegalStateException("Simkl error ${res.code}")
                        }
                        val raw = res.body?.string().orEmpty().trim()
                        if (raw.isEmpty()) null else decodeSimklJson(raw)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: java.io.IOException) {
                    // Simkl redirect/record hops time out flakily; one retry.
                    android.util.Log.w("SimklCatalogue", "GET $path attempt $attempt failed: $e")
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("Simkl request failed: $path")
        }

    private suspend fun trending(row: String): List<Any?> {
        val now = System.currentTimeMillis()
        val hit = fileCache[row]
        if (hit != null && (now - hit.atMs) < FILE_TTL_MS) return hit.rows
        return withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$FILES/$row.json").get().build()
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) throw IllegalStateException("Simkl data error ${res.code}")
                val raw = res.body?.string().orEmpty().trim()
                if (!raw.startsWith("[")) return@withContext emptyList()
                val parsed = decodeSimklJson(raw) as? List<*> ?: return@withContext emptyList()
                fileCache[row] = TimedRows(now, parsed)
                parsed
            }
        }
    }

    override suspend fun home(): List<HomeSection> = coroutineScope {
        val sections = ROWS.map { (title, path, isTv) ->
            async {
                try {
                    val items = items(trending(path), isTv = isTv).take(ROW_LENGTH)
                    if (items.isEmpty()) {
                        null
                    } else {
                        HomeSection(
                            title = title,
                            items = items,
                            more = BrowseMore(
                                sourceId = ZmodeIds.SOURCE_ID,
                                kind = "zm_video",
                                categoryId = path,
                            ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }.awaitAll()
        sections.filterNotNull()
    }

    override suspend fun browseRow(rowId: String, page: Int): List<MediaItem> {
        val perPage = 30
        return try {
            val all = items(
                trending(rowId.replace("_100", "_500")),
                isTv = rowId.startsWith("tv/"),
            )
            val from = (page - 1) * perPage
            if (from >= all.size) return emptyList()
            all.subList(from, (from + perPage).coerceAtMost(all.size))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override val supportsFilters: Boolean = false

    override suspend fun searchFiltered(
        q: String,
        filters: MetaFilters?,
        page: Int,
    ): List<MediaItem> = if (q.trim().isEmpty()) emptyList() else search(q)

    override suspend fun search(q: String): List<MediaItem> = coroutineScope {
        val movies = async {
            try {
                items(
                    getAny("/search/movie", mapOf("q" to q, "extended" to LIST_EXTENDED, "limit" to "20")),
                    isTv = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        val tv = async {
            try {
                items(
                    getAny("/search/tv", mapOf("q" to q, "extended" to LIST_EXTENDED, "limit" to "20")),
                    isTv = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        movies.await() + tv.await()
    }

    override suspend fun detail(c: ZCanonical): MediaDetail {
        val tmdbId = tmdbIdOf(c)
        val isTv = c.kind == ZKind.TV
        val simklId = simklIdFor(client, tmdbId.toIntOrNull() ?: -1, isTv = isTv)
            ?: throw IllegalStateException("Simkl has no record for ${c.id}")
        val m = getAny("/${if (isTv) "tv" else "movies"}/$simklId", mapOf("extended" to "full")) as? Map<*, *>
            ?: throw IllegalStateException("Simkl returned no media for $c")
        val title = m["title"] as? String ?: ""
        if (title.isBlank()) throw IllegalStateException("Simkl returned no title for $c")
        val director = (m["director"] as? String)?.takeIf { it.isNotEmpty() }
        val altTitles = (m["alt_titles"] as? List<*>)?.mapNotNull { t ->
            when (t) {
                is Map<*, *> -> t["name"] as? String
                is String -> t
                else -> null
            }
        } ?: emptyList()

        return MediaDetail(
            id = c.id,
            title = title,
            cover = poster(m["poster"] as? String),
            banner = fanart(m["fanart"] as? String),
            url = ZmodeIds.showUrl(c),
            description = m["overview"] as? String,
            genres = (m["genres"] as? List<*>)?.map { it.toString() } ?: emptyList(),
            studios = listOfNotNull(director),
            episodes = episodesFor(m, c, isTv = isTv),
            year = m["year"]?.toString(),
            type = ProviderType.MOVIE,
            sourceId = ZmodeIds.SOURCE_ID,
            tmdbId = tmdbId.toIntOrNull(),
            tmdbIsTv = isTv,
            score = score(m["ratings"]),
            popularity = votes(m["ratings"]),
            durationMins = (m["runtime"] as? Number)?.toInt(),
            country = m["country"] as? String,
            startDate = isoDate(m["first_aired"] as? String),
            endDate = isoDate(m["last_aired"] as? String),
            synonyms = altTitles,
        )
    }
}

private fun decodeSimklJson(raw: String): Any? = when {
    raw.startsWith("{") -> simklJsonToMap(JSONObject(raw))
    raw.startsWith("[") -> simklJsonToList(JSONArray(raw))
    else -> null
}

private fun simklJsonToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = simklUnwrap(obj.get(k))
    }
    return map
}

private fun simklJsonToList(arr: JSONArray): ArrayList<Any?> {
    val list = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        list.add(simklUnwrap(arr.get(i)))
    }
    return list
}

private fun simklUnwrap(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> simklJsonToMap(v)
    is JSONArray -> simklJsonToList(v)
    else -> v
}
