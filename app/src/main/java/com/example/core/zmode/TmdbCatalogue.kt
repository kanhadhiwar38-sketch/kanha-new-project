/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/tmdb_catalogue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.metadata.Tmdb
import com.example.core.metadata.TmdbGet
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaItemPage
import com.example.core.models.MediaStatus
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
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * TMDB as a browsing catalogue for films and series.
 * Shared `OkHttpClient` attaches the TMDB API key via `Tmdb.apiKeyInterceptor`.
 */
class TmdbCatalogue(
    private val get: TmdbGet,
) : VideoCatalogue {

    private val watchProviderCache = LinkedHashMap<String, Map<String, Set<Int>>>()

    companion object {
        const val WP_PREFIX: String = "wp:"

        fun wpRowId(providerId: Int): String = "$WP_PREFIX$providerId"

        private val ROWS = listOf(
            "Now playing" to "/movie/now_playing",
            "Airing now" to "/tv/on_the_air",
            "Trending" to "/trending/all/week",
            "Popular movies" to "/movie/popular",
            "Popular series" to "/tv/popular",
            "Top rated" to "/movie/top_rated",
            "Upcoming" to "/movie/upcoming",
        )

        fun rowTitles(): List<String> = ROWS.map { it.first }

        fun okHttpGet(client: OkHttpClient): TmdbGet = { path, params ->
            withContext(Dispatchers.IO) {
                fun attempt(base: String): Map<String, Any?>? = try {
                    val urlBuilder = "$base$path".toHttpUrl().newBuilder()
                    for ((k, v) in params) urlBuilder.addQueryParameter(k, v)
                    val req = Request.Builder().url(urlBuilder.build()).get().build()
                    client.newCall(req).execute().use { res ->
                        // Dart's Dio throws on non-2xx and dioGet catches it
                        // into null; OkHttp does not throw, so an error body
                        // (404/401 JSON) must not be read as a real payload.
                        if (!res.isSuccessful) {
                            android.util.Log.w("TmdbCatalogue", "GET $path -> ${res.code} ($base)")
                            return@use null
                        }
                        val raw = res.body?.string().orEmpty()
                        if (raw.isEmpty() || !raw.trimStart().startsWith("{")) null
                        else tmdbObjToMap(JSONObject(raw))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    android.util.Log.w("TmdbCatalogue", "GET $path failed ($base): $e")
                    null
                }
                // ISPs that block api.themoviedb.org often answer with a
                // block page / error status instead of dropping the
                // connection, so the IOException-only fallback interceptor
                // never fires. Retry once on the fallback host on ANY
                // null result (404s retry too — one extra call, same 404).
                attempt(Tmdb.BASE) ?: attempt("https://${Tmdb.FALLBACK_HOST}/3")
            }
        }

        private fun interleave(a: List<MediaItem>, b: List<MediaItem>): List<MediaItem> {
            val out = ArrayList<MediaItem>(a.size + b.size)
            val n = maxOf(a.size, b.size)
            for (i in 0 until n) {
                if (i < a.size) out.add(a[i])
                if (i < b.size) out.add(b[i])
            }
            return out
        }

        private fun sortValue(sort: MetaSort, isTv: Boolean): String = when (sort) {
            MetaSort.SCORE -> "vote_average.desc"
            MetaSort.NEWEST -> if (isTv) "first_air_date.desc" else "primary_release_date.desc"
            MetaSort.TITLE -> if (isTv) "name.asc" else "title.asc"
            else -> "popularity.desc"
        }

        private fun dateValue(item: Map<*, *>): Long {
            val raw = (item["first_air_date"] ?: item["release_date"]) as? String ?: return 0L
            return try {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw)?.time ?: 0L
            } catch (_: Throwable) {
                0L
            }
        }

        private fun compareSearchResults(
            a: Map<*, *>,
            b: Map<*, *>,
            sort: MetaSort,
        ): Int = when (sort) {
            MetaSort.TITLE -> {
                val at = ((a["name"] ?: a["title"]) as? String ?: "").lowercase(Locale.ROOT)
                val bt = ((b["name"] ?: b["title"]) as? String ?: "").lowercase(Locale.ROOT)
                at.compareTo(bt)
            }
            MetaSort.NEWEST -> dateValue(b).compareTo(dateValue(a))
            MetaSort.SCORE -> {
                val av = (a["vote_average"] as? Number)?.toDouble() ?: 0.0
                val bv = (b["vote_average"] as? Number)?.toDouble() ?: 0.0
                bv.compareTo(av)
            }
            else -> {
                val ap = (a["popularity"] as? Number)?.toDouble() ?: 0.0
                val bp = (b["popularity"] as? Number)?.toDouble() ?: 0.0
                bp.compareTo(ap)
            }
        }

        private fun matchesProviderSearchFilters(
            item: Map<*, *>,
            filters: MetaFilters,
        ): Boolean {
            val mediaType = item["media_type"]
            val isTv = mediaType == "tv"
            if (mediaType != "movie" && !isTv) return false
            if (filters.format == MetaFormat.TV && !isTv) return false
            if (filters.format == MetaFormat.MOVIE && isTv) return false
            if (filters.minScore != null) {
                val score = (item["vote_average"] as? Number)?.toDouble() ?: 0.0
                val votes = (item["vote_count"] as? Number)?.toInt() ?: 0
                if (score < filters.minScore / 10.0 || votes < 200) return false
            }
            if (filters.year != null) {
                val date = if (isTv) item["first_air_date"] else item["release_date"]
                if (date !is String || !date.startsWith("${filters.year}-")) return false
            }
            if (filters.genres.isNotEmpty()) {
                val rawGenres = item["genre_ids"] as? List<*> ?: return false
                val genreIds = rawGenres.mapNotNull { (it as? Number)?.toInt() }.toSet()
                val wanted = filters.genres.map { tmdbGenreId(it, isTv = isTv) }
                if (wanted.any { it == null || it !in genreIds }) return false
            }
            return true
        }

        private fun score(v: Any?): Int? {
            val d = (v as? Number)?.toDouble() ?: return null
            return if (d <= 0.0) null else (d * 10.0).roundToInt()
        }

        private fun runtime(v: Any?): Int? {
            if (v is Number && v.toInt() > 0) return v.toInt()
            if (v is List<*>) {
                val first = v.firstOrNull() as? Number
                if (first != null && first.toInt() > 0) return first.toInt()
            }
            return null
        }

        private fun country(v: Any?): String? {
            val list = v as? List<*> ?: return null
            val first = list.firstOrNull() as? Map<*, *> ?: return null
            return first["iso_3166_1"] as? String
        }

        private fun isoDate(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() }

        private fun poster(path: String?): String? =
            if (path.isNullOrEmpty()) null else "${Tmdb.IMG}/w500$path"

        private fun backdrop(path: String?): String? =
            if (path.isNullOrEmpty()) null else "${Tmdb.IMG}/w780$path"

        private fun items(data: Map<String, Any?>?, forcedTv: Boolean?): List<MediaItem> {
            val results = data?.get("results") as? List<*> ?: return emptyList()
            val out = ArrayList<MediaItem>()
            for (r in results) {
                val m = r as? Map<*, *> ?: continue
                val mediaType = m["media_type"]
                if (forcedTv == null && mediaType != "tv" && mediaType != "movie") continue
                val isTv = forcedTv ?: (mediaType == "tv")
                val id = (m["id"] as? Number)?.toInt() ?: continue
                val c = ZCanonical(if (isTv) ZKind.TV else ZKind.MOVIE, "tmdb:$id")
                val rawGenres = (m["genre_ids"] as? List<*>) ?: emptyList<Any?>()
                out.add(
                    MediaItem(
                        id = c.id,
                        title = ((if (isTv) m["name"] else m["title"]) as? String) ?: "",
                        cover = poster(m["poster_path"] as? String),
                        banner = backdrop(m["backdrop_path"] as? String),
                        url = ZmodeIds.showUrl(c),
                        type = ProviderType.MOVIE,
                        sourceId = ZmodeIds.SOURCE_ID,
                        tmdbId = id,
                        tmdbIsTv = isTv,
                        genres = tmdbGenreNames(rawGenres, isTv = isTv),
                        score = score(m["vote_average"]),
                        isAdult = m["adult"] == true,
                    ),
                )
            }
            return out
        }

        private fun tvEpisodes(m: Map<*, *>, c: ZCanonical): List<Episode> {
            val seasons = (m["seasons"] as? List<*> ?: emptyList<Any?>())
                .filterIsInstance<Map<*, *>>()
                .filter { ((it["season_number"] as? Number)?.toInt() ?: 0) > 0 }
                .sortedBy { (it["season_number"] as? Number)?.toInt() ?: 0 }
            val out = ArrayList<Episode>()
            var n = 0
            for (s in seasons) {
                val count = (s["episode_count"] as? Number)?.toInt() ?: 0
                val season = (s["season_number"] as? Number)?.toInt() ?: continue
                for (i in 1..count) {
                    n++
                    out.add(
                        Episode(
                            id = "$n",
                            title = "S$season · E$i",
                            number = n.toDouble(),
                            url = ZmodeIds.episodeUrl(c, n),
                            season = season,
                        ),
                    )
                }
            }
            return out
        }
    }

    override suspend fun home(): List<HomeSection> = coroutineScope {
        ROWS.map { row -> async { fetchRow(row) } }.awaitAll().filterNotNull()
    }

    private suspend fun fetchRow(row: Pair<String, String>): HomeSection? {
        val (title, path) = row
        val forcedTv = when {
            path.startsWith("/tv/") -> true
            path.startsWith("/movie/") -> false
            else -> null
        }
        val list = items(get(path, emptyMap()), forcedTv = forcedTv)
        if (list.isEmpty()) return null
        return HomeSection(
            title = title,
            items = list,
            more = BrowseMore(
                sourceId = ZmodeIds.SOURCE_ID,
                kind = "zm_video",
                categoryId = path,
            ),
        )
    }

    override suspend fun browseRow(rowId: String, page: Int): List<MediaItem> {
        if (rowId.startsWith(WP_PREFIX)) {
            val id = rowId.substring(WP_PREFIX.length).toIntOrNull() ?: return emptyList()
            return discoverProvider(id, page)
        }
        val forcedTv = when {
            rowId.startsWith("/tv/") -> true
            rowId.startsWith("/movie/") -> false
            else -> null
        }
        return try {
            items(get(rowId, mapOf("page" to "$page")), forcedTv = forcedTv)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun browseProvider(
        providerId: Int,
        page: Int,
        filters: MetaFilters = MetaFilters(),
    ): MediaItemPage = coroutineScope {
        val region = ZModeUiHooks.streamingRegion()
        val onlyTv = filters.format == MetaFormat.TV
        val onlyMovie = filters.format == MetaFormat.MOVIE
        val deferreds = buildList {
            if (!onlyMovie) {
                add(async { discoverProviderFiltered(providerId, page, filters, region = region, isTv = true) })
            }
            if (!onlyTv) {
                add(async { discoverProviderFiltered(providerId, page, filters, region = region, isTv = false) })
            }
        }
        val both = deferreds.awaitAll()
        if (both.size == 1) return@coroutineScope both.single()
        MediaItemPage(
            items = interleave(both[0].items, both[1].items),
            hasMore = both.any { it.hasMore },
        )
    }

    private suspend fun discoverProviderFiltered(
        providerId: Int,
        page: Int,
        filters: MetaFilters,
        region: String,
        isTv: Boolean,
    ): MediaItemPage {
        if (filters.genres.any { tmdbGenreId(it, isTv = isTv) == null }) {
            return MediaItemPage(items = emptyList(), hasMore = false)
        }
        val ids = filters.genres.mapNotNull { tmdbGenreId(it, isTv = isTv) }.toSet()
        val params = LinkedHashMap<String, String>().apply {
            put("page", "$page")
            put("include_adult", "${filters.adult}")
            put("with_watch_providers", "$providerId")
            put("watch_region", region)
            put("sort_by", sortValue(filters.sort, isTv = isTv))
            if (ids.isNotEmpty()) put("with_genres", ids.joinToString(","))
            if (filters.year != null) {
                put(if (isTv) "first_air_date_year" else "primary_release_year", "${filters.year}")
            }
            if (filters.sort == MetaSort.SCORE || filters.minScore != null) {
                put("vote_count.gte", "200")
            }
            if (filters.minScore != null) {
                put("vote_average.gte", "${filters.minScore / 10.0}")
            }
        }
        return safePage(forcedTv = isTv, page = page) {
            get("/discover/${if (isTv) "tv" else "movie"}", params)
        }
    }

    private suspend fun safePage(
        forcedTv: Boolean,
        page: Int,
        call: suspend () -> Map<String, Any?>?,
    ): MediaItemPage = try {
        val response = call()
        val totalPages = (response?.get("total_pages") as? Number)?.toInt()
        MediaItemPage(
            items = items(response, forcedTv = forcedTv),
            hasMore = totalPages != null && page < totalPages,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        MediaItemPage(items = emptyList(), hasMore = false)
    }

    suspend fun searchProvider(
        providerId: Int,
        query: String,
        filters: MetaFilters = MetaFilters(),
        page: Int = 1,
    ): MediaItemPage = coroutineScope {
        if (query.trim().isEmpty()) {
            return@coroutineScope browseProvider(providerId, page, filters = filters)
        }
        val region = ZModeUiHooks.streamingRegion()
        val response = get(
            "/search/multi",
            mapOf(
                "query" to query.trim(),
                "page" to "$page",
                "include_adult" to "${filters.adult}",
            ),
        )
        val rawResults = response?.get("results") as? List<*>
            ?: return@coroutineScope MediaItemPage(items = emptyList(), hasMore = false)
        val candidates = rawResults
            .filterIsInstance<Map<*, *>>()
            .filter { matchesProviderSearchFilters(it, filters) }
            .sortedWith { a, b -> compareSearchResults(a, b, filters.sort) }

        val found = ArrayList<MediaItem>()
        for (start in candidates.indices step 4) {
            val end = (start + 4).coerceAtMost(candidates.size)
            val batch = candidates.subList(start, end)
            val availability = batch.map { item ->
                async { hasProvider(providerId, item, region) }
            }.awaitAll()
            for (i in batch.indices) {
                if (availability[i]) {
                    found.addAll(items(mapOf("results" to listOf(batch[i])), forcedTv = null))
                }
            }
        }
        val totalPages = (response["total_pages"] as? Number)?.toInt()
        MediaItemPage(
            items = found,
            hasMore = totalPages != null && page < totalPages,
        )
    }

    private suspend fun hasProvider(
        providerId: Int,
        item: Map<*, *>,
        region: String,
    ): Boolean {
        val mediaType = item["media_type"]
        val id = (item["id"] as? Number)?.toInt()
        if ((mediaType != "movie" && mediaType != "tv") || id == null) return false
        val key = "$mediaType:$id"
        var byRegion = synchronized(watchProviderCache) { watchProviderCache[key] }
        if (byRegion == null) {
            val response = get("/$mediaType/$id/watch/providers", emptyMap())
            val regions = response?.get("results") as? Map<*, *> ?: return false
            val built = LinkedHashMap<String, Set<Int>>()
            for ((regKey, regVal) in regions) {
                val regMap = regVal as? Map<*, *> ?: continue
                val pSet = HashSet<Int>()
                for (section in regMap.values) {
                    val list = section as? List<*> ?: continue
                    for (prov in list) {
                        val pm = prov as? Map<*, *> ?: continue
                        val pid = (pm["provider_id"] as? Number)?.toInt()
                        if (pid != null) pSet.add(pid)
                    }
                }
                built[regKey.toString()] = pSet
            }
            synchronized(watchProviderCache) {
                if (watchProviderCache.size >= 256) {
                    val firstKey = watchProviderCache.keys.firstOrNull()
                    if (firstKey != null) watchProviderCache.remove(firstKey)
                }
                watchProviderCache[key] = built
            }
            byRegion = built
        }
        return byRegion[region]?.contains(providerId) == true
    }

    private suspend fun discoverProvider(providerId: Int, page: Int): List<MediaItem> = coroutineScope {
        val params = mapOf(
            "with_watch_providers" to "$providerId",
            "watch_region" to ZModeUiHooks.streamingRegion(),
            "sort_by" to "popularity.desc",
            "page" to "$page",
        )
        val tvDeferred = async { safe { get("/discover/tv", params) } to true }
        val movieDeferred = async { safe { get("/discover/movie", params) } to false }
        val tvItems = items(tvDeferred.await().first, forcedTv = true)
        val movieItems = items(movieDeferred.await().first, forcedTv = false)
        interleave(tvItems, movieItems)
    }

    private suspend fun safe(call: suspend () -> Map<String, Any?>?): Map<String, Any?>? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    override suspend fun search(q: String): List<MediaItem> =
        items(get("/search/multi", mapOf("query" to q)), forcedTv = null)

    override val supportsFilters: Boolean = true

    override suspend fun searchFiltered(
        q: String,
        filters: MetaFilters?,
        page: Int,
    ): List<MediaItem> {
        val f = filters ?: return search(q)
        if (q.trim().isNotEmpty() && !f.narrowsCatalogue) {
            return items(
                get(
                    "/search/multi",
                    mapOf(
                        "query" to q,
                        "page" to "$page",
                        "include_adult" to "${f.adult}",
                    ),
                ),
                forcedTv = null,
            )
        }
        val isTv = f.format == MetaFormat.TV
        val ids = f.genres.mapNotNull { tmdbGenreId(it, isTv = isTv) }.toSet()
        val params = LinkedHashMap<String, String>().apply {
            put("page", "$page")
            put("include_adult", "${f.adult}")
            put("sort_by", sortValue(f.sort, isTv = isTv))
            if (ids.isNotEmpty()) put("with_genres", ids.joinToString(","))
            if (f.year != null) {
                put(if (isTv) "first_air_date_year" else "primary_release_year", "${f.year}")
            }
            if (f.sort == MetaSort.SCORE || f.minScore != null) put("vote_count.gte", "200")
            if (f.minScore != null) put("vote_average.gte", "${f.minScore / 10.0}")
        }
        val list = items(get("/discover/${if (isTv) "tv" else "movie"}", params), forcedTv = isTv)
        val needle = q.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return list
        return list.filter { it.title.lowercase(Locale.ROOT).contains(needle) }
    }

    override suspend fun detail(c: ZCanonical): MediaDetail {
        val isTv = c.kind == ZKind.TV
        val id = c.id.substringAfter(':')
        val m = get(if (isTv) "/tv/$id" else "/movie/$id", emptyMap())
            ?: throw IllegalStateException("TMDB returned nothing for $c")
        // Defensive: an error-shaped map must throw so the provider
        // fallback runs, never become an empty-shell detail page.
        val title = (if (isTv) m["name"] else m["title"]) as? String ?: ""
        if (title.isBlank()) throw IllegalStateException("TMDB returned no title for $c")
        val date = (if (isTv) m["first_air_date"] else m["release_date"]) as? String
        val statusStr = m["status"] as? String
        val status = when (statusStr) {
            "Returning Series" -> MediaStatus.ONGOING
            "Ended", "Released" -> MediaStatus.COMPLETED
            "Canceled" -> MediaStatus.CANCELLED
            else -> MediaStatus.UNKNOWN
        }
        val genres = (m["genres"] as? List<*>)?.mapNotNull {
            (it as? Map<*, *>)?.get("name") as? String
        } ?: emptyList()

        return MediaDetail(
            id = c.id,
            title = title,
            cover = poster(m["poster_path"] as? String),
            banner = backdrop(m["backdrop_path"] as? String),
            url = ZmodeIds.showUrl(c),
            description = m["overview"] as? String,
            status = status,
            genres = genres,
            episodes = if (isTv) {
                tvEpisodes(m, c)
            } else {
                listOf(
                    Episode(
                        id = "1",
                        title = m["title"] as? String ?: "Movie",
                        number = 1.0,
                        url = ZmodeIds.episodeUrl(c, 1),
                    ),
                )
            },
            year = if (date != null && date.length >= 4) date.substring(0, 4) else null,
            type = ProviderType.MOVIE,
            sourceId = ZmodeIds.SOURCE_ID,
            tmdbId = id.toIntOrNull(),
            score = score(m["vote_average"]),
            popularity = (m["vote_count"] as? Number)?.toInt(),
            durationMins = runtime(if (isTv) m["episode_run_time"] else m["runtime"]),
            country = country(m["production_countries"]),
            startDate = isoDate(date),
            endDate = isoDate(m["last_air_date"] as? String),
            nativeTitle = (if (isTv) m["original_name"] else m["original_title"]) as? String,
            isAdult = m["adult"] == true,
            tmdbIsTv = isTv,
        )
    }
}

private fun tmdbObjToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = tmdbUnwrap(obj.get(k))
    }
    return map
}

private fun tmdbArrToList(arr: JSONArray): ArrayList<Any?> {
    val list = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        list.add(tmdbUnwrap(arr.get(i)))
    }
    return list
}

private fun tmdbUnwrap(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> tmdbObjToMap(v)
    is JSONArray -> tmdbArrToList(v)
    else -> v
}
