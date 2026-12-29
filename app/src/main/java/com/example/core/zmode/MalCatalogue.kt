/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/mal_catalogue.dart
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
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Anime/manga metadata from MyAnimeList, as a stand-in for AniList.
 * Reads use `X-MAL-CLIENT-ID` only (no user token required for public browsing).
 */
class MalCatalogue(
    private val client: OkHttpClient,
) : AnimeCatalogue {

    companion object {
        private const val API = "https://api.myanimelist.net/v2"
        private const val LIST_FIELDS =
            "id,title,main_picture,alternative_titles,num_episodes,status,genres," +
                "start_season,start_date,mean,media_type"
        private const val DETAIL_FIELDS =
            "$LIST_FIELDS,synopsis,studios,media_type,num_chapters," +
                "mean,num_list_users,average_episode_duration,source," +
                "start_date,end_date,nsfw"

        private const val RECENT_ROW = "season_recent"
        private const val SEASON_ROW = "season_popular"

        private fun isSeasonRow(id: String): Boolean = id == RECENT_ROW || id == SEASON_ROW

        private fun providerType(k: ZKind): ProviderType = when (k) {
            ZKind.MANGA -> ProviderType.MANGA
            ZKind.NOVEL -> ProviderType.NOVEL
            else -> ProviderType.ANIME
        }

        private fun path(k: ZKind): String = if (k == ZKind.ANIME) "anime" else "manga"

        private fun typeOf(kind: ZKind, mediaType: String?): ProviderType {
            if (kind != ZKind.MANGA && kind != ZKind.NOVEL) return ProviderType.ANIME
            return if (mediaType == "novel" || mediaType == "light_novel") {
                ProviderType.NOVEL
            } else {
                ProviderType.MANGA
            }
        }

        private fun matchesKind(kind: ZKind, type: ProviderType): Boolean = when (kind) {
            ZKind.MANGA -> type == ProviderType.MANGA
            ZKind.NOVEL -> type == ProviderType.NOVEL
            else -> type == ProviderType.ANIME || type == ProviderType.MOVIE
        }

        fun rowTitles(k: ZKind): List<String> = rows(k).map { it.first }

        private fun rows(k: ZKind): List<Pair<String, String>> = if (k == ZKind.ANIME) {
            listOf(
                "Recently released" to RECENT_ROW,
                "Trending" to "airing",
                "Popular this season" to SEASON_ROW,
                "Upcoming next season" to "upcoming",
                "All-time popular" to "bypopularity",
                "Top rated" to "all",
                "Most favorited" to "favorite",
            )
        } else {
            listOf(
                "Trending" to "bypopularity",
                "Popular" to "bypopularity",
                "Top rated" to "all",
            )
        }

        private fun currentSeason(): Pair<Int, String> {
            val cal = Calendar.getInstance()
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val s = when (m) {
                1, 2, 3 -> "winter"
                4, 5, 6 -> "spring"
                7, 8, 9 -> "summer"
                else -> "fall"
            }
            return y to s
        }

        private fun seasonStartEpochMs(cal: Calendar): Long {
            val month = cal.get(Calendar.MONTH)
            val startMonth = (month / 3) * 3
            return Calendar.getInstance().apply {
                clear()
                set(cal.get(Calendar.YEAR), startMonth, 1, 0, 0, 0)
            }.timeInMillis
        }

        /** Parses `YYYY`, `YYYY-MM`, or `YYYY-MM-DD` to normalized date string. */
        private fun normalizeDateStr(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val p = raw.trim().split('-')
            val y = p.firstOrNull()?.toIntOrNull() ?: return null
            val m = p.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
            val d = p.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 31) ?: 1
            return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        }

        private fun parseDateEpochMs(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val p = raw.trim().split('-')
            val y = p.firstOrNull()?.toIntOrNull() ?: return null
            val m = p.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
            val d = p.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 31) ?: 1
            return Calendar.getInstance().apply {
                clear()
                set(y, m - 1, d, 0, 0, 0)
            }.timeInMillis
        }

        private fun startOf(row: Any?): Long? {
            val node = (row as? Map<*, *>)?.get("node") as? Map<*, *> ?: return null
            return parseDateEpochMs(node["start_date"] as? String)
        }

        private fun cutSeason(rows: List<Any?>, rowId: String): List<Any?> {
            val nowCal = Calendar.getInstance()
            val nowMs = nowCal.timeInMillis
            if (rowId == SEASON_ROW) {
                val fromMs = seasonStartEpochMs(nowCal) - 24L * 60L * 60L * 1000L
                val minEpoch = Calendar.getInstance().apply {
                    clear()
                    set(1900, 0, 1)
                }.timeInMillis
                return rows.filter { r -> (startOf(r) ?: minEpoch) > fromMs }
            }
            return rows.filter { r ->
                val st = startOf(r)
                st != null && st <= nowMs
            }.sortedByDescending { startOf(it) ?: 0L }
        }

        private fun score(mean: Any?): Int? {
            val v = (mean as? Number)?.toDouble() ?: return null
            return if (v <= 0.0) null else (v * 10.0).roundToInt()
        }

        private fun durationMins(seconds: Any?): Int? {
            val v = (seconds as? Number)?.toInt() ?: return null
            return if (v <= 0) null else (v / 60.0).roundToInt()
        }

        private fun prettyEnum(v: String?): String? {
            if (v.isNullOrEmpty()) return null
            val words = v.replace('_', ' ').lowercase(Locale.ROOT)
            return words.replaceFirstChar { it.uppercaseChar() }
        }

        private fun malIdOf(c: ZCanonical): String {
            if (!c.id.startsWith("mal:")) {
                throw IllegalStateException("MAL cannot resolve ${c.id} (AniList-only id)")
            }
            return c.id.substringAfter(':')
        }

        private fun picture(m: Map<*, *>, large: Boolean = false): String? {
            val p = m["main_picture"] as? Map<*, *> ?: return null
            return ((if (large) p["large"] else null) ?: p["medium"] ?: p["large"]) as? String
        }

        private fun status(s: String?): MediaStatus = when (s) {
            "currently_airing", "currently_publishing" -> MediaStatus.ONGOING
            "finished_airing", "finished" -> MediaStatus.COMPLETED
            else -> MediaStatus.UNKNOWN
        }

        private fun nextEpisode(m: Map<*, *>): Int? {
            if (m["status"] != "currently_airing") return null
            val total = (m["num_episodes"] as? Number)?.toInt() ?: return null
            if (total <= 0) return null
            val startMs = parseDateEpochMs(m["start_date"] as? String) ?: return null
            val diffDays = ((System.currentTimeMillis() - startMs) / (24L * 60L * 60L * 1000L)).toInt()
            val weeks = diffDays / 7
            if (weeks < 0) return 1
            val aired = weeks + 1
            return if (aired >= total) null else aired + 1
        }

        private fun episodesFor(m: Map<*, *>, c: ZCanonical): List<Episode> {
            val n = if (c.kind == ZKind.ANIME) {
                (m["num_episodes"] as? Number)?.toInt()
            } else {
                (m["num_chapters"] as? Number)?.toInt()
            }
            if (n == null || n <= 0) return emptyList()
            val word = if (c.kind == ZKind.ANIME) "Episode" else "Chapter"
            return (1..n).map { i ->
                Episode(
                    id = "$i",
                    title = "$word $i",
                    number = i.toDouble(),
                    url = ZmodeIds.episodeUrl(c, i),
                )
            }
        }

        private fun items(data: Any?, kind: ZKind): List<MediaItem> {
            val rows = (data as? Map<*, *>)?.get("data") as? List<*> ?: return emptyList()
            val out = ArrayList<MediaItem>()
            for (row in rows) {
                val node = (row as? Map<*, *>)?.get("node") as? Map<*, *> ?: continue
                val id = (node["id"] as? Number)?.toInt() ?: continue
                val c = ZCanonical(kind, "mal:$id")
                val titles = node["alternative_titles"] as? Map<*, *>
                val enTitle = (titles?.get("en") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val genres = (node["genres"] as? List<*>)?.mapNotNull {
                    (it as? Map<*, *>)?.get("name") as? String
                } ?: emptyList()
                out.add(
                    MediaItem(
                        id = c.id,
                        title = node["title"] as? String ?: "",
                        englishTitle = enTitle,
                        cover = picture(node, large = true),
                        banner = null,
                        url = ZmodeIds.showUrl(c),
                        type = typeOf(kind, node["media_type"] as? String),
                        sourceId = ZmodeIds.SOURCE_ID,
                        malId = id,
                        genres = genres,
                        score = score(node["mean"]),
                    ),
                )
            }
            return out.filter { matchesKind(kind, it.type) }
        }
    }

    private suspend fun getMap(path: String, query: Map<String, String>): Map<String, Any?>? =
        withContext(Dispatchers.IO) {
            val urlBuilder = "$API$path".toHttpUrl().newBuilder()
            for ((k, v) in query) urlBuilder.addQueryParameter(k, v)
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("X-MAL-CLIENT-ID", Environment.malClientId)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) {
                    throw IllegalStateException("MAL server error ${res.code}")
                }
                val raw = res.body?.string().orEmpty()
                if (raw.isEmpty() || !raw.trimStart().startsWith("{")) return@withContext null
                jsonObjectToLinkedMap(JSONObject(raw))
            }
        }

    private suspend fun seasonRows(): List<Any?> {
        val (year, season) = currentSeason()
        val data = getMap(
            "/anime/season/$year/$season",
            mapOf(
                "sort" to "anime_num_list_users",
                "limit" to "100",
                "fields" to LIST_FIELDS,
            ),
        )
        return data?.get("data") as? List<*> ?: emptyList()
    }

    override suspend fun home(kind: ZKind): List<HomeSection> = coroutineScope {
        val rowDefs = rows(kind)
        val season = if (rowDefs.any { isSeasonRow(it.second) }) {
            try {
                seasonRows()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }

        val results = rowDefs.map { (_, rankingType) ->
            async {
                if (isSeasonRow(rankingType)) {
                    items(mapOf("data" to cutSeason(season, rankingType)), kind)
                } else {
                    try {
                        val data = getMap(
                            "/${path(kind)}/ranking",
                            mapOf(
                                "ranking_type" to rankingType,
                                "limit" to (if (kind == ZKind.ANIME) "30" else "100"),
                                "fields" to LIST_FIELDS,
                            ),
                        )
                        items(data, kind)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }
        }.awaitAll()

        rowDefs.mapIndexedNotNull { i, (title, rankingType) ->
            val list = results[i]
            if (list.isEmpty()) {
                null
            } else {
                HomeSection(
                    title = title,
                    items = list,
                    more = BrowseMore(
                        sourceId = ZmodeIds.SOURCE_ID,
                        kind = "zm_${kind.wireName}",
                        categoryId = rankingType,
                    ),
                )
            }
        }
    }

    override suspend fun browseRow(kind: ZKind, rowId: String, page: Int): List<MediaItem> {
        val limit = 30
        return try {
            if (isSeasonRow(rowId)) {
                val cut = cutSeason(seasonRows(), rowId)
                val from = (page - 1) * limit
                if (from >= cut.size) return emptyList()
                val slice = cut.subList(from, (from + limit).coerceAtMost(cut.size))
                return items(mapOf("data" to slice), kind)
            }
            val data = getMap(
                "/${path(kind)}/ranking",
                mapOf(
                    "ranking_type" to rowId,
                    "limit" to "$limit",
                    "offset" to "${(page - 1) * limit}",
                    "fields" to LIST_FIELDS,
                ),
            )
            items(data, kind)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override val supportsFilters: Boolean = false

    override suspend fun searchFiltered(
        q: String,
        kind: ZKind,
        filters: MetaFilters?,
        page: Int,
    ): List<MediaItem> {
        val limit = 20
        if (q.trim().isEmpty()) return emptyList()
        return try {
            val data = getMap(
                "/${path(kind)}",
                mapOf(
                    "q" to q,
                    "limit" to "$limit",
                    "offset" to "${(page - 1) * limit}",
                    "fields" to LIST_FIELDS,
                    "nsfw" to "${filters?.adult ?: false}",
                ),
            )
            items(data, kind)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun search(q: String, kind: ZKind): List<MediaItem> {
        val data = getMap(
            "/${path(kind)}",
            mapOf(
                "q" to q,
                "limit" to "20",
                "fields" to LIST_FIELDS,
            ),
        )
        return items(data, kind)
    }

    override suspend fun detail(c: ZCanonical): MediaDetail {
        val id = malIdOf(c)
        val m = getMap("/${path(c.kind)}/$id", mapOf("fields" to DETAIL_FIELDS))
            ?: throw IllegalStateException("MAL returned no media for $c")
        val titles = m["alternative_titles"] as? Map<*, *>
        val enTitle = (titles?.get("en") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val jaTitle = (titles?.get("ja") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val nsfw = m["nsfw"] as? String
        return MediaDetail(
            id = c.id,
            title = m["title"] as? String ?: "",
            englishTitle = enTitle,
            cover = picture(m, large = true),
            banner = null,
            url = ZmodeIds.showUrl(c),
            description = m["synopsis"] as? String,
            status = status(m["status"] as? String),
            genres = (m["genres"] as? List<*>)?.mapNotNull {
                (it as? Map<*, *>)?.get("name") as? String
            } ?: emptyList(),
            studios = (m["studios"] as? List<*>)?.mapNotNull {
                (it as? Map<*, *>)?.get("name") as? String
            } ?: emptyList(),
            episodes = episodesFor(m, c),
            year = (m["start_season"] as? Map<*, *>)?.get("year")?.toString(),
            type = providerType(c.kind),
            sourceId = ZmodeIds.SOURCE_ID,
            malId = id.toIntOrNull(),
            score = score(m["mean"]),
            format = prettyEnum(m["media_type"] as? String),
            durationMins = durationMins(m["average_episode_duration"]),
            sourceMaterial = prettyEnum(m["source"] as? String),
            nextEpisode = nextEpisode(m),
            startDate = normalizeDateStr(m["start_date"] as? String),
            endDate = normalizeDateStr(m["end_date"] as? String),
            popularity = (m["num_list_users"] as? Number)?.toInt(),
            nativeTitle = jaTitle,
            synonyms = (titles?.get("synonyms") as? List<*>)?.map { it.toString() } ?: emptyList(),
            isAdult = nsfw != null && nsfw != "white",
        )
    }

    override suspend fun episodes(c: ZCanonical): List<Episode> = detail(c).episodes
}

private fun jsonObjectToLinkedMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = jsonValue(obj.get(k))
    }
    return map
}

private fun jsonArrayToArrayList(arr: JSONArray): ArrayList<Any?> {
    val list = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        list.add(jsonValue(arr.get(i)))
    }
    return list
}

private fun jsonValue(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjectToLinkedMap(v)
    is JSONArray -> jsonArrayToArrayList(v)
    else -> v
}
