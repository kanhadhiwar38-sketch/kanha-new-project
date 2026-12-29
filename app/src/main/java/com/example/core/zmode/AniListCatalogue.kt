/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/anilist_catalogue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.anilist.aniListAltTitle
import com.example.core.anilist.aniListRateLimitOf
import com.example.core.anilist.aniListTitle
import com.example.core.anilist.titleLanguagePref
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.MediaTag
import com.example.core.models.ProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

typealias AniListGql = suspend (query: String, variables: Map<String, Any?>) -> Map<String, Any?>?

/**
 * AniList as a browsing catalogue: home rows, search, and a detail with a
 * synthetic episode list. Anonymous — no token required.
 */
class AniListCatalogue(
    private val gql: AniListGql,
    private val adultAllowed: () -> Boolean = { false },
) : AnimeCatalogue {

    private val adultExclusion: String
        get() = if (adultAllowed()) "" else ",isAdult:false"

    companion object {
        private const val ENDPOINT = "https://graphql.anilist.co"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val FIELDS =
            "id idMal title{romaji english native} coverImage{large extraLarge} " +
                "bannerImage episodes chapters status genres description(asHtml:false) " +
                "seasonYear studios(isMain:true){nodes{name}} " +
                "nextAiringEpisode{episode airingAt} " +
                "averageScore popularity favourites format duration source countryOfOrigin " +
                "isAdult synonyms startDate{year month day} endDate{year month day} " +
                "tags{name rank isMediaSpoiler}"

        private const val LIST_FIELDS =
            "id idMal title{romaji english native} coverImage{large} bannerImage " +
                "averageScore genres"

        /** Production OkHttp transport mirroring `AniListCatalogue.dioGql`. */
        fun okHttpGql(client: OkHttpClient): AniListGql = { query, variables ->
            withContext(Dispatchers.IO) {
                try {
                    val bodyJson = JSONObject().apply {
                        put("query", query)
                        put("variables", toJsonObj(variables))
                    }.toString()
                    val req = Request.Builder()
                        .url(ENDPOINT)
                        .header("Accept", "application/json")
                        .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    client.newCall(req).execute().use { res ->
                        if (res.code >= 500) return@withContext null
                        val raw = res.body?.string().orEmpty()
                        if (raw.isEmpty()) return@withContext null
                        val parsed = JSONObject(raw)
                        val data = parsed.optJSONObject("data") ?: return@withContext null
                        jsonObjToMap(data)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    // Transport errors & rate limits must propagate so callers can distinguish
                    // offline/outage from empty results.
                    if (aniListRateLimitOf(e) != null) throw e
                    throw e
                } catch (e: Throwable) {
                    if (aniListRateLimitOf(e) != null) throw e
                    null
                }
            }
        }

        private fun typeFor(k: ZKind): String = if (k == ZKind.ANIME) "ANIME" else "MANGA"

        private fun formatFor(k: ZKind): String = when (k) {
            ZKind.NOVEL -> ",format_in:[NOVEL]"
            ZKind.MANGA -> ",format_not_in:[NOVEL]"
            else -> ""
        }

        private fun providerType(k: ZKind): ProviderType = when (k) {
            ZKind.MANGA -> ProviderType.MANGA
            ZKind.NOVEL -> ProviderType.NOVEL
            else -> ProviderType.ANIME
        }

        fun rowTitles(k: ZKind): List<String> = rows(k).map { it.first }

        private fun rows(k: ZKind): List<Pair<String, String>> {
            val cal = Calendar.getInstance()
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val season = when (month) {
                1, 2, 3 -> "WINTER"
                4, 5, 6 -> "SPRING"
                7, 8, 9 -> "SUMMER"
                else -> "FALL"
            }
            val today = year * 10000 + month * 100 + day
            fun recent(minPopularity: Int): String =
                "sort:START_DATE_DESC,status_in:[RELEASING,FINISHED]," +
                    "popularity_greater:$minPopularity,startDate_lesser:$today"

            if (k != ZKind.ANIME) {
                return listOf(
                    "Recently released" to recent(if (k == ZKind.NOVEL) 50 else 1000),
                    "Trending" to "sort:TRENDING_DESC",
                    "Popular" to "sort:POPULARITY_DESC",
                    "Top rated" to "sort:SCORE_DESC",
                    "Action" to "genre_in:[\"Action\"],sort:POPULARITY_DESC",
                    "Romance" to "genre_in:[\"Romance\"],sort:POPULARITY_DESC",
                )
            }
            val (nextSeason, nextYear) = when (season) {
                "WINTER" -> "SPRING" to year
                "SPRING" -> "SUMMER" to year
                "SUMMER" -> "FALL" to year
                else -> "WINTER" to (year + 1)
            }
            return listOf(
                "Recently released" to recent(2000),
                "Trending" to "sort:TRENDING_DESC",
                "Popular this season" to "sort:POPULARITY_DESC,season:$season,seasonYear:$year",
                "Upcoming next season" to
                    "sort:POPULARITY_DESC,season:$nextSeason,seasonYear:$nextYear,status:NOT_YET_RELEASED",
                "All-time popular" to "sort:POPULARITY_DESC",
                "Top rated" to "sort:SCORE_DESC",
                "Action" to "genre_in:[\"Action\"],sort:POPULARITY_DESC",
                "Romance" to "genre_in:[\"Romance\"],sort:POPULARITY_DESC",
            )
        }

        private fun alFormat(f: MetaFormat?): String? = when (f) {
            null -> null
            MetaFormat.TV -> "TV"
            MetaFormat.MOVIE -> "MOVIE"
            MetaFormat.OVA -> "OVA"
            MetaFormat.SPECIAL -> "SPECIAL"
            MetaFormat.MANGA -> "MANGA"
            MetaFormat.NOVEL -> "NOVEL"
            MetaFormat.ONE_SHOT -> "ONE_SHOT"
        }

        private fun alStatus(s: MetaStatus?): String? = when (s) {
            null -> null
            MetaStatus.RELEASING -> "RELEASING"
            MetaStatus.FINISHED -> "FINISHED"
            MetaStatus.NOT_YET_RELEASED -> "NOT_YET_RELEASED"
            MetaStatus.CANCELLED -> "CANCELLED"
        }

        private fun alSort(s: MetaSort): String = when (s) {
            MetaSort.POPULARITY -> "POPULARITY_DESC"
            MetaSort.SCORE -> "SCORE_DESC"
            MetaSort.TRENDING -> "TRENDING_DESC"
            MetaSort.NEWEST -> "START_DATE_DESC"
            MetaSort.TITLE -> "TITLE_ROMAJI"
        }

        private fun prettyEnum(v: String?): String? {
            if (v.isNullOrEmpty()) return null
            val words = v.replace('_', ' ').lowercase(Locale.ROOT)
            return words.replaceFirstChar { it.uppercaseChar() }
        }

        private fun airingAtIso(node: Any?): String? {
            val map = node as? Map<*, *> ?: return null
            val secs = (map["airingAt"] as? Number)?.toLong() ?: return null
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return fmt.format(Date(secs * 1000L))
        }

        private fun fuzzyDateIso(node: Any?): String? {
            val map = node as? Map<*, *> ?: return null
            val y = (map["year"] as? Number)?.toInt() ?: return null
            val m = ((map["month"] as? Number)?.toInt() ?: 1).coerceIn(1, 12)
            val d = ((map["day"] as? Number)?.toInt() ?: 1).coerceIn(1, 31)
            return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        }

        private fun tags(raw: Any?): List<MediaTag> {
            val list = raw as? List<*> ?: return emptyList()
            val out = ArrayList<MediaTag>()
            for (t in list) {
                val map = t as? Map<*, *> ?: continue
                val name = map["name"] as? String
                val rank = (map["rank"] as? Number)?.toInt()
                if (name.isNullOrEmpty() || (rank ?: 0) < 50) continue
                out.add(
                    MediaTag(
                        name = name,
                        rank = rank,
                        isSpoiler = map["isMediaSpoiler"] == true,
                    ),
                )
            }
            out.sortByDescending { it.rank ?: 0 }
            return out.take(20)
        }

        private fun idArg(c: ZCanonical): Triple<String, String, Map<String, Any?>> {
            val n = c.id.substringAfter(':').toInt()
            return if (c.id.startsWith("mal:")) {
                Triple("\$idMal:Int", "idMal:\$idMal", mapOf("idMal" to n))
            } else {
                Triple("\$id:Int", "id:\$id", mapOf("id" to n))
            }
        }

        private fun canonical(m: Map<*, *>, kind: ZKind): ZCanonical {
            val mal = (m["idMal"] as? Number)?.toInt()
            val idVal = (m["id"] as? Number)?.toInt() ?: m["id"]
            return ZCanonical(kind, if (mal != null) "mal:$mal" else "al:$idVal")
        }

        private fun itemsFromPage(page: Any?, kind: ZKind): List<MediaItem> {
            val pageMap = page as? Map<*, *> ?: return emptyList()
            val media = pageMap["media"] as? List<*> ?: return emptyList()
            return media.mapNotNull { entry ->
                (entry as? Map<*, *>)?.let { item(it, kind) }
            }
        }

        private fun item(m: Map<*, *>, kind: ZKind): MediaItem {
            val c = canonical(m, kind)
            val t = m["title"] as? Map<*, *>
            val shown = aniListTitle(t, titleLanguagePref) ?: ""
            val coverMap = m["coverImage"] as? Map<*, *>
            val rawGenres = m["genres"] as? List<*> ?: emptyList<Any?>()
            return MediaItem(
                id = c.id,
                title = shown,
                englishTitle = aniListAltTitle(t, shown),
                cover = coverMap?.get("large") as? String,
                banner = m["bannerImage"] as? String,
                url = ZmodeIds.showUrl(c),
                type = providerType(kind),
                sourceId = ZmodeIds.SOURCE_ID,
                malId = (m["idMal"] as? Number)?.toInt(),
                genres = rawGenres.map { it.toString() },
                score = (m["averageScore"] as? Number)?.toInt(),
                isAdult = m["isAdult"] == true,
            )
        }

        private fun episodesFor(m: Map<*, *>, c: ZCanonical): List<Episode> {
            var n: Int? = if (c.kind == ZKind.ANIME) {
                val epCount = (m["episodes"] as? Number)?.toInt()
                val nextEp = ((m["nextAiringEpisode"] as? Map<*, *>)?.get("episode") as? Number)?.toInt()
                if (nextEp != null) nextEp - 1 else epCount
            } else {
                (m["chapters"] as? Number)?.toInt()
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

        private fun mediaStatus(s: String?): MediaStatus = when (s) {
            "RELEASING" -> MediaStatus.ONGOING
            "FINISHED" -> MediaStatus.COMPLETED
            "HIATUS" -> MediaStatus.HIATUS
            "CANCELLED" -> MediaStatus.CANCELLED
            else -> MediaStatus.UNKNOWN
        }
    }

    override suspend fun home(kind: ZKind): List<HomeSection> {
        val rowDefs = rows(kind)
        val queryBody = rowDefs.mapIndexed { i, (_, args) ->
            "r$i: Page(perPage:30){ media(type:${typeFor(kind)}$adultExclusion${formatFor(kind)},$args){ $LIST_FIELDS } }"
        }.joinToString(" ")
        val data = gql("query{ $queryBody }", emptyMap())
        val out = ArrayList<HomeSection>()
        for ((i, pair) in rowDefs.withIndex()) {
            val (title, args) = pair
            val items = itemsFromPage(data?.get("r$i"), kind)
            if (items.isEmpty()) continue
            out.add(
                HomeSection(
                    title = title,
                    items = items,
                    more = BrowseMore(
                        sourceId = ZmodeIds.SOURCE_ID,
                        kind = "zm_${kind.wireName}",
                        categoryId = args,
                    ),
                ),
            )
        }
        return out
    }

    override suspend fun browseRow(kind: ZKind, rowId: String, page: Int): List<MediaItem> {
        val data = gql(
            "query{ Page(page:$page,perPage:30){ media(type:${typeFor(kind)}$adultExclusion${formatFor(kind)},$rowId){ $LIST_FIELDS } } }",
            emptyMap(),
        )
        return itemsFromPage(data?.get("Page"), kind)
    }

    override suspend fun search(q: String, kind: ZKind): List<MediaItem> =
        searchFiltered(q, kind)

    suspend fun genreCollection(): List<String> = try {
        val data = gql("{GenreCollection}", emptyMap())
        val raw = data?.get("GenreCollection") as? List<*> ?: return emptyList()
        raw.filterIsInstance<String>().filter { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }

    override val supportsFilters: Boolean = true

    override suspend fun searchFiltered(
        q: String,
        kind: ZKind,
        filters: MetaFilters?,
        page: Int,
    ): List<MediaItem> {
        val f = filters
        val fmtClause = formatFor(kind)
        val argList = buildList {
            if (q.trim().isNotEmpty()) add("search:\$q")
            add("type:${typeFor(kind)}")
            if (fmtClause.isNotEmpty()) add(fmtClause.removePrefix(","))
            if (f == null) {
                add("isAdult:false")
            } else {
                if (f.genres.isNotEmpty()) {
                    add("genre_in:[${f.genres.joinToString(",") { "\"$it\"" }}]")
                }
                if (f.tags.isNotEmpty()) {
                    add("tag_in:[${f.tags.joinToString(",") { "\"$it\"" }}]")
                }
                if (f.year != null) add("seasonYear:${f.year}")
                if (f.season != null) add("season:${f.season.name}")
                val formatted = alFormat(f.format)
                if (kind == ZKind.ANIME && formatted != null) add("format:$formatted")
                val statusVal = alStatus(f.status)
                if (statusVal != null) add("status:$statusVal")
                if (f.minScore != null) add("averageScore_greater:${f.minScore - 1}")
                if (!f.adult) add("isAdult:false")
                add("sort:${alSort(f.sort)}")
            }
        }.filter { it.isNotEmpty() }.joinToString(",")

        val vars = LinkedHashMap<String, Any?>().apply {
            put("n", 30)
            if (q.trim().isNotEmpty()) put("q", q)
        }
        val decl = if (q.trim().isEmpty()) "(\$n:Int)" else "(\$q:String,\$n:Int)"
        val full = "query$decl{ Page(page:$page,perPage:\$n){ media($argList){ $LIST_FIELDS } } }"
        val data = gql(full, vars)
        return itemsFromPage(data?.get("Page"), kind)
    }

    override suspend fun detail(c: ZCanonical): MediaDetail {
        val (varDecl, argExpr, vars) = idArg(c)
        val q = "query($varDecl){ Media($argExpr,type:${typeFor(c.kind)}){ $FIELDS } }"
        val m = gql(q, vars)?.get("Media") as? Map<*, *>
            ?: throw IllegalStateException("AniList returned no media for $c")
        val eps = episodesFor(m, c)
        val t = m["title"] as? Map<*, *>
        val cover = m["coverImage"] as? Map<*, *>
        val shown = aniListTitle(t, titleLanguagePref) ?: ""
        val studioNodes = ((m["studios"] as? Map<*, *>)?.get("nodes") as? List<*>) ?: emptyList<Any?>()
        return MediaDetail(
            id = c.id,
            title = shown,
            englishTitle = aniListAltTitle(t, shown),
            cover = (cover?.get("extraLarge") ?: cover?.get("large")) as? String,
            banner = m["bannerImage"] as? String,
            url = ZmodeIds.showUrl(c),
            description = m["description"] as? String,
            status = mediaStatus(m["status"] as? String),
            genres = (m["genres"] as? List<*>)?.map { it.toString() } ?: emptyList(),
            studios = studioNodes.mapNotNull { (it as? Map<*, *>)?.get("name") as? String },
            episodes = eps,
            year = m["seasonYear"]?.toString(),
            type = providerType(c.kind),
            sourceId = ZmodeIds.SOURCE_ID,
            malId = (m["idMal"] as? Number)?.toInt(),
            score = (m["averageScore"] as? Number)?.toInt(),
            format = prettyEnum(m["format"] as? String),
            durationMins = (m["duration"] as? Number)?.toInt(),
            airingAt = airingAtIso(m["nextAiringEpisode"]),
            nextEpisode = ((m["nextAiringEpisode"] as? Map<*, *>)?.get("episode") as? Number)?.toInt(),
            tags = tags(m["tags"]),
            startDate = fuzzyDateIso(m["startDate"]),
            endDate = fuzzyDateIso(m["endDate"]),
            sourceMaterial = prettyEnum(m["source"] as? String),
            country = m["countryOfOrigin"] as? String,
            popularity = (m["popularity"] as? Number)?.toInt(),
            favourites = (m["favourites"] as? Number)?.toInt(),
            nativeTitle = t?.get("native") as? String,
            synonyms = (m["synonyms"] as? List<*>)?.map { it.toString() } ?: emptyList(),
            isAdult = m["isAdult"] == true,
        )
    }

    override suspend fun episodes(c: ZCanonical): List<Episode> = detail(c).episodes
}

private fun toJsonObj(map: Map<String, Any?>): JSONObject = JSONObject().apply {
    for ((k, v) in map) {
        put(k, toJsonVal(v))
    }
}

private fun toJsonVal(v: Any?): Any = when (v) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply {
        for ((k, value) in v) put(k.toString(), toJsonVal(value))
    }
    is Iterable<*> -> JSONArray().apply {
        for (item in v) put(toJsonVal(item))
    }
    else -> v
}

private fun jsonObjToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = unwrapJson(obj.get(k))
    }
    return map
}

private fun jsonArrToList(arr: JSONArray): ArrayList<Any?> {
    val list = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        list.add(unwrapJson(arr.get(i)))
    }
    return list
}

private fun unwrapJson(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjToMap(v)
    is JSONArray -> jsonArrToList(v)
    else -> v
}
