/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/search/title_suggestion_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.search

import com.example.core.anilist.AniListGraphql
import com.example.core.metadata.Tmdb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Lightweight title autocomplete for the search field. Per debounced keystroke
 * it fires two fast metadata calls in parallel — AniList (anime) + TMDB
 * (movies/TV) — and interleaves matching titles. Never throws.
 */
class TitleSuggestionService(
    private val client: OkHttpClient,
) {
    private val shortClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val cache = ConcurrentHashMap<String, List<String>>()

    suspend fun suggest(query: String, limit: Int = 8): List<String> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val key = q.lowercase(Locale.US)
        cache[key]?.let { return it }

        val (anime, film) = coroutineScope {
            val a = async { anilist(q, limit) }
            val t = async { tmdb(q, limit) }
            a.await() to t.await()
        }

        val out = ArrayList<String>(limit)
        val seen = HashSet<String>()
        var i = 0
        while (out.size < limit && (i < film.size || i < anime.size)) {
            for (list in listOf(film, anime)) {
                if (i < list.size) {
                    val t = list[i]
                    if (t.isNotEmpty() && seen.add(t.lowercase(Locale.US))) {
                        out.add(t)
                    }
                    if (out.size >= limit) break
                }
            }
            i++
        }
        cache[key] = out
        return out
    }

    private suspend fun anilist(q: String, limit: Int): List<String> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put(
                    "query",
                    "query(\$search:String,\$n:Int){ Page(perPage:\$n){ media(" +
                        "search:\$search, type:ANIME, sort:SEARCH_MATCH){ " +
                        "title{ romaji english } } } }",
                )
                put(
                    "variables",
                    JSONObject().apply {
                        put("search", q)
                        put("n", limit)
                    },
                )
            }.toString()

            val req = Request.Builder()
                .url(AniListGraphql.ENDPOINT)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()

            shortClient.newCall(req).execute().use { res ->
                if (res.code >= 500) return@use emptyList()
                val body = res.body?.string().orEmpty()
                if (body.isEmpty()) return@use emptyList()
                val data = JSONObject(body).optJSONObject("data") ?: return@use emptyList()
                val page = data.optJSONObject("Page") ?: return@use emptyList()
                val media = page.optJSONArray("media") ?: return@use emptyList()
                val out = ArrayList<String>(media.length())
                for (idx in 0 until media.length()) {
                    val item = media.optJSONObject(idx) ?: continue
                    val t = item.optJSONObject("title") ?: continue
                    val english = t.optString("english", "")
                    val romaji = t.optString("romaji", "")
                    val title = if (english.isNotEmpty()) english else romaji
                    if (title.isNotEmpty()) out.add(title)
                }
                out
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun tmdb(q: String, limit: Int): List<String> {
        val url = "${Tmdb.BASE}/search/multi".toHttpUrl().newBuilder()
            .addQueryParameter("query", q)
            .addQueryParameter("include_adult", "false")
            .build()
            .toString()

        for (attempt in 0..1) {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val req = Request.Builder().url(url).get().build()
                    shortClient.newCall(req).execute().use { res ->
                        if (res.code >= 500) return@use null
                        val body = res.body?.string().orEmpty()
                        if (body.isEmpty()) return@use null
                        val results = JSONObject(body).optJSONArray("results") ?: return@use emptyList()
                        val out = ArrayList<String>(limit)
                        for (idx in 0 until results.length()) {
                            val r = results.optJSONObject(idx) ?: continue
                            val mt = r.optString("media_type", "")
                            if (mt != "movie" && mt != "tv") continue
                            val title = r.optString("title", "").ifEmpty { r.optString("name", "") }
                            if (title.isNotEmpty()) out.add(title)
                            if (out.size >= limit) break
                        }
                        out
                    }
                }
                if (parsed != null) return parsed
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (attempt == 0) {
                    delay(600L)
                    continue
                }
            }
        }
        return emptyList()
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
