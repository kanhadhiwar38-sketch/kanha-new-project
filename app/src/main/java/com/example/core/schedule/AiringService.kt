/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/schedule/airing_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.schedule

import com.example.core.anilist.AniListGraphql
import com.example.core.error.isOfflineErrorConfirmed
import com.example.core.models.normalizeTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TreeMap

data class WeekWindowUtc(
    val startSec: Long,
    val endSec: Long,
)

/** UTC-epoch-seconds window: local midnight today .. +7 days. */
fun weekWindowUtc(nowLocalMs: Long = System.currentTimeMillis()): WeekWindowUtc {
    val cal = Calendar.getInstance().apply {
        timeInMillis = nowLocalMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val startSec = cal.timeInMillis / 1000L
    cal.add(Calendar.DAY_OF_YEAR, 7)
    val endSec = cal.timeInMillis / 1000L
    return WeekWindowUtc(startSec = startSec, endSec = endSec)
}

/** Local midnight epoch ms helper. */
internal fun localMidnightMs(epochMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = epochMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

/** Maps `data['Page']['airingSchedules']` -> entries (SFW, valid media only). */
fun parseAiringSchedules(data: Map<String, Any?>): List<AiringEntry> {
    val page = data["Page"] as? Map<*, *> ?: return emptyList()
    val list = page["airingSchedules"] as? List<*> ?: return emptyList()
    val out = ArrayList<AiringEntry>(list.size)
    for (raw in list) {
        val row = raw as? Map<*, *> ?: continue
        val media = row["media"] as? Map<*, *> ?: continue
        if (media["isAdult"] == true) continue
        val titleMap = media["title"] as? Map<*, *>
        val english = titleMap?.get("english") as? String
        val romaji = titleMap?.get("romaji") as? String
        val title = if (!english.isNullOrEmpty()) english else romaji.orEmpty()
        if (title.isEmpty()) continue
        val airingAt = (row["airingAt"] as? Number)?.toLong() ?: continue
        val cover = (media["coverImage"] as? Map<*, *>)?.get("large") as? String
        val alt = if (!english.isNullOrEmpty() && !romaji.isNullOrEmpty() && romaji != english) {
            romaji
        } else {
            null
        }
        out.add(
            AiringEntry(
                altTitle = alt,
                malId = (media["idMal"] as? Number)?.toInt(),
                title = title,
                coverUrl = cover,
                episode = (row["episode"] as? Number)?.toInt() ?: 0,
                airsAtLocalMs = airingAt * 1000L,
                format = (media["format"] as? String).orEmpty(),
                bannerUrl = media["bannerImage"] as? String,
                synopsis = cleanAiringDescription(media["description"] as? String),
            ),
        )
    }
    return out
}

private val BR_TAG_RE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val HTML_TAG_RE = Regex("<[^>]+>")
private val WHITESPACE_RE = Regex("\\s+")

private fun cleanAiringDescription(raw: String?): String? {
    if (raw.isNullOrEmpty()) return null
    val text = raw
        .replace(BR_TAG_RE, " ")
        .replace(HTML_TAG_RE, "")
        .replace(WHITESPACE_RE, " ")
        .trim()
    return text.ifEmpty { null }
}

/** Groups entries by their local calendar day midnight epoch ms, each day's list time-sorted. */
fun groupByLocalDay(entries: List<AiringEntry>): Map<Long, List<AiringEntry>> {
    val map = TreeMap<Long, MutableList<AiringEntry>>()
    for (e in entries) {
        val day = localMidnightMs(e.airsAtLocalMs)
        map.getOrPut(day) { ArrayList() }.add(e)
    }
    for (list in map.values) {
        list.sortBy { it.airsAtLocalMs }
    }
    return map
}

fun filterByMalIds(entries: List<AiringEntry>, malIds: Set<Int>): List<AiringEntry> =
    entries.filter { it.malId != null && malIds.contains(it.malId) }

/**
 * The shows the "My List" filter should keep.
 *
 * Matches MAL ids when enriched and normalized titles as a fallback so
 * un-enriched source entries still match.
 */
data class FollowedShows(
    val malIds: Set<Int> = emptySet(),
    /** Already normalized via [normalizeTitle]. */
    val titles: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = malIds.isEmpty() && titles.isEmpty()

    fun matches(entry: AiringEntry): Boolean {
        if (entry.malId != null && malIds.contains(entry.malId)) return true
        if (titles.isEmpty()) return false
        if (titles.contains(normalizeTitle(entry.title))) return true
        val alt = entry.altTitle
        return alt != null && titles.contains(normalizeTitle(alt))
    }
}

fun filterByFollowed(
    entries: List<AiringEntry>,
    followed: FollowedShows,
): List<AiringEntry> = entries.filter { followed.matches(it) }

/**
 * Fetches this week's anime airing schedule from AniList (public, no auth).
 */
class AiringService(
    private val client: OkHttpClient,
) {
    /**
     * Whether the LAST attempt failed because nothing could reach the network.
     * Reset at the start of each attempt.
     */
    @Volatile
    var lastFailureOffline: Boolean = false
        private set

    suspend fun weekAiring(nowLocalMs: Long = System.currentTimeMillis()): List<AiringEntry> {
        lastFailureOffline = false
        val win = weekWindowUtc(nowLocalMs)
        return fetchRange(win.startSec, win.endSec, maxPages = 10)
    }

    private data class PageResult(
        val entries: List<AiringEntry>,
        val hasNext: Boolean,
    )

    private suspend fun fetchRange(
        startSec: Long,
        endSec: Long,
        maxPages: Int,
    ): List<AiringEntry> = try {
        val first = fetchPage(startSec, endSec, 1)
        if (maxPages <= 1 || !first.hasNext) {
            first.entries
        } else {
            val rest = coroutineScope {
                (2..maxPages).map { page ->
                    async { fetchPage(startSec, endSec, page) }
                }.awaitAll()
            }
            buildList {
                addAll(first.entries)
                for (r in rest) addAll(r.entries)
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Throwable) {
        lastFailureOffline = isOfflineErrorConfirmed(e)
        emptyList()
    }

    private suspend fun fetchPage(
        startSec: Long,
        endSec: Long,
        page: Int,
    ): PageResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("query", QUERY)
            put(
                "variables",
                JSONObject().apply {
                    put("start", startSec)
                    put("end", endSec)
                    put("page", page)
                },
            )
        }.toString()

        val reqBuilder = Request.Builder()
            .url(AniListGraphql.ENDPOINT)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        for ((k, v) in AniListGraphql.headers) {
            reqBuilder.header(k, v)
        }

        client.newCall(reqBuilder.build()).execute().use { res ->
            if (res.code >= 500) {
                throw IllegalStateException("AniList airing HTTP ${res.code}")
            }
            val bodyStr = res.body?.string().orEmpty()
            if (bodyStr.isEmpty()) return@use PageResult(emptyList(), false)
            val parsed = jsonObjectToMap(JSONObject(bodyStr))
            @Suppress("UNCHECKED_CAST")
            val root = parsed["data"] as? Map<String, Any?> ?: emptyMap()
            val page0 = root["Page"] as? Map<*, *>
            val hasNext = ((page0?.get("pageInfo") as? Map<*, *>)?.get("hasNextPage")) == true
            PageResult(entries = parseAiringSchedules(root), hasNext = hasNext)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val QUERY =
            "query (\$start: Int, \$end: Int, \$page: Int) {\n" +
                "  Page(page: \$page, perPage: 50) {\n" +
                "    pageInfo { hasNextPage }\n" +
                "    airingSchedules(airingAt_greater: \$start, airingAt_lesser: \$end, sort: TIME) {\n" +
                "      episode\n" +
                "      airingAt\n" +
                "      media {\n" +
                "        idMal\n" +
                "        title { romaji english }\n" +
                "        coverImage { large }\n" +
                "        bannerImage\n" +
                "        description(asHtml: false)\n" +
                "        format\n" +
                "        isAdult\n" +
                "      }\n" +
                "    }\n" +
                "  }\n" +
                "}"

        private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(obj.length())
            val it = obj.keys()
            while (it.hasNext()) {
                val key = it.next()
                out[key] = jsonValueToKotlin(obj.opt(key))
            }
            return out
        }

        private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(v)
            is JSONArray -> List(v.length()) { idx -> jsonValueToKotlin(v.opt(idx)) }
            else -> v
        }
    }
}
