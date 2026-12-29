/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/filler_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.Episode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A provider flag stays usable when the metadata lookup is unavailable. */
fun isFillerEpisode(
    episode: Episode,
    fillerEps: Set<Int>,
    fallbackNumber: Int? = null,
): Boolean {
    if (episode.filler) return true
    val num = episode.number
    return if (num != null) {
        val asInt = num.toInt()
        num == asInt.toDouble() && fillerEps.contains(asInt)
    } else {
        fallbackNumber != null && fillerEps.contains(fallbackNumber)
    }
}

/**
 * Next episode index when advancing. When [autoSkipFiller] is on, skips
 * consecutive fillers without stranding the user or skipping into unavailable
 * episodes. Returns `null` when there is no next episode.
 */
fun nextAutoplayIndex(
    currentIndex: Int,
    episodes: List<Episode>,
    fillerEps: Set<Int>,
    autoSkipFiller: Boolean,
): Int? {
    val immediate = currentIndex + 1
    if (immediate >= episodes.size) return null
    if (!episodes[immediate].available) return null
    if (!autoSkipFiller) return immediate
    var target = immediate
    while (target < episodes.size && isFillerEpisode(episodes[target], fillerEps)) {
        target++
    }
    if (target >= episodes.size || !episodes[target].available) {
        return immediate
    }
    return target
}

/** Fetches filler episode numbers by MyAnimeList ID from Tenrai. */
class FillerService(
    private val client: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val lock = Any()
    private val cache = ConcurrentHashMap<Int, Set<Int>>()
    private val inflight = HashMap<Int, Deferred<Set<Int>>>()

    /** Returns known filler episode numbers. Only complete responses are cached. */
    suspend fun fillerEpisodes(malId: Int): Set<Int> {
        cache[malId]?.let { return it }
        val deferred: Deferred<Set<Int>>
        val owner: Boolean
        synchronized(lock) {
            val existing = inflight[malId]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                owner = true
                deferred = scope.async { fetch(malId) }
                inflight[malId] = deferred
            }
        }
        return try {
            deferred.await()
        } finally {
            if (owner) {
                synchronized(lock) {
                    if (inflight[malId] === deferred) inflight.remove(malId)
                }
            }
        }
    }

    /** Warm the in-memory cache without a network call (tests). */
    fun debugSeedCache(malId: Int, fillers: Set<Int>) {
        cache[malId] = fillers.toSet()
    }

    /** Drop the in-memory cache (tests). */
    fun debugClearCache() {
        cache.clear()
        synchronized(lock) { inflight.clear() }
    }

    /** Synchronous peek of a warm cache entry (`null` if not fetched yet). */
    fun peekCache(malId: Int): Set<Int>? = cache[malId]

    private suspend fun fetch(malId: Int): Set<Int> = withContext(Dispatchers.IO) {
        val fillers = LinkedHashSet<Int>()
        try {
            var page = 1
            while (page <= MAX_PAGES) {
                val url = "https://api.tenrai.org/v1/anime/$malId/episodes".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("page", page.toString())
                    ?.addQueryParameter("filler", "true")
                    ?.build()
                    ?: break
                val req = Request.Builder().url(url).build()
                val body = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                } ?: break
                val json = JSONObject(body)
                val data = json.optJSONArray("data") ?: break
                val pagination = json.optJSONObject("pagination") ?: break
                if (!pagination.has("last_visible_page")) break
                val last = pagination.optInt("last_visible_page", -1)
                if (last < 0) break

                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    if (item.optBoolean("filler", false) && item.has("mal_id")) {
                        val n = item.optInt("mal_id", Int.MIN_VALUE)
                        if (n != Int.MIN_VALUE) fillers.add(n)
                    }
                }
                if (page >= last) {
                    val frozen = fillers.toSet()
                    cache[malId] = frozen
                    return@withContext frozen
                }
                page++
                // Space pages to stay within Tenrai's public per-minute limit.
                delay(PAGE_DELAY_MS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Partial results help this view without hiding the failure in cache.
        }
        fillers
    }

    companion object {
        private const val MAX_PAGES = 20
        private const val PAGE_DELAY_MS = 550L

        val instance: FillerService by lazy { FillerService() }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
