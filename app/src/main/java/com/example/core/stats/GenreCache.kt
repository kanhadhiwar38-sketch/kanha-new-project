/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stats/genre_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stats

import com.example.core.anilist.AniListApi
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.metadata.Tmdb
import com.example.core.tracker.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Genres per title, looked up once from AniList by MAL id (or TMDB for movies/TV)
 * and kept locally. Titles with no id are left out of the genre chart.
 */
class StatsGenreCache(
    private val api: AniListApi,
    private val client: OkHttpClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    /**
     * Looks up whatever isn't cached yet (at most 50 per call). Returns true if
     * anything new was stored.
     */
    suspend fun fill(kind: MediaKind, malIds: Iterable<Int>): Boolean {
        if (!isBoxOpen(BOX_NAME)) return false
        val todo = malIds.toSet().filter { cached(kind, it) == null }.take(50)
        if (todo.isEmpty()) return false
        val found = api.genresByMalIds(todo, kind = kind)
        if (found.isEmpty()) return false
        for ((malId, genres) in found) {
            write(key(kind, malId), genres, clockMs())
        }
        // AniList answered but doesn't know these: remember that for 3 days.
        for (id in todo) {
            if (!found.containsKey(id)) {
                write(key(kind, id), emptyList(), clockMs())
            }
        }
        return true
    }

    /**
     * Looks up movies/shows not cached yet on TMDB (at most 25 per call).
     * Tries the movie endpoint, then TV. Returns true if anything new was stored.
     */
    suspend fun fillTmdb(tmdbIds: Iterable<Int>): Boolean {
        if (!isBoxOpen(BOX_NAME)) return false
        val todo = tmdbIds.toSet().filter { cachedTmdb(it) == null }.take(25)
        var any = false
        for (id in todo) {
            for (kind in listOf("movie", "tv")) {
                try {
                    val genres = withContext(Dispatchers.IO) {
                        val req = Request.Builder()
                            .url("${Tmdb.BASE}/$kind/$id")
                            .get()
                            .build()
                        client.newCall(req).execute().use { res ->
                            if (res.code != 200) return@use null
                            val body = res.body?.string().orEmpty()
                            if (body.isEmpty()) return@use null
                            val arr = JSONObject(body).optJSONArray("genres") ?: return@use null
                            buildList<String> {
                                for (i in 0 until arr.length()) {
                                    val g = arr.optJSONObject(i)
                                    if (g != null) {
                                        val name = g.optString("name", "")
                                        if (name.isNotEmpty()) add(name)
                                    }
                                }
                            }
                        }
                    }
                    if (genres != null) {
                        write(tmdbKey(id), genres, clockMs())
                        any = true
                        break
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    break // offline: try again next time
                }
            }
        }
        return any
    }

    companion object {
        const val BOX_NAME: String = "stats_genres"
        private const val DAY_MS: Long = 24L * 60L * 60L * 1000L

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        private fun key(kind: MediaKind, malId: Int): String =
            "${if (kind == MediaKind.MANGA) "m" else "a"}:$malId"

        private fun tmdbKey(tmdbId: Int): String = "t:$tmdbId"

        fun read(
            key: String,
            nowMs: Long = System.currentTimeMillis(),
        ): List<String>? {
            if (!isBoxOpen(BOX_NAME)) return null
            val v = openBoxSafelyBlocking(BOX_NAME)[key]
            if (v is List<*>) return v.map { it.toString() }
            if (v !is Map<*, *>) return null
            val rawGenres = v["g"] as? List<*> ?: return null
            val genres = rawGenres.map { it.toString() }
            val at = (v["at"] as? Number)?.toLong() ?: 0L
            val age = nowMs - at
            val ttlDays = if (genres.isEmpty()) 3L else 30L
            return if (age > ttlDays * DAY_MS) null else genres
        }

        fun write(
            key: String,
            genres: List<String>,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            if (!isBoxOpen(BOX_NAME)) return
            openBoxSafelyBlocking(BOX_NAME).put(
                key,
                linkedMapOf(
                    "g" to genres,
                    "at" to nowMs,
                ),
            )
        }

        fun cached(kind: MediaKind, malId: Int): List<String>? = read(key(kind, malId))

        fun cachedTmdb(tmdbId: Int): List<String>? = read(tmdbKey(tmdbId))
    }
}
