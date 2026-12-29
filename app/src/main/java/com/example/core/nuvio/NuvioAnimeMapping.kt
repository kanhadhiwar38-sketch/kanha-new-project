/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_anime_mapping.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import com.example.core.metadata.EpisodeMetadataService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

typealias NuvioAnimeLookup = suspend (parameter: String, id: Int) -> Any?

private val ANIME_ID_REGEX = Regex("^(mal|kitsu|anilist|al):([1-9][0-9]*)$")

fun isNuvioAnimeId(id: String): Boolean = ANIME_ID_REGEX.matches(id)

suspend fun loadNuvioAnimeMapping(
    id: String,
    lookup: NuvioAnimeLookup,
): Any? {
    val match = ANIME_ID_REGEX.matchEntire(id) ?: return null
    val number = match.groupValues[2].toIntOrNull() ?: return null
    val parameter = when (match.groupValues[1]) {
        "mal" -> "mal_id"
        "kitsu" -> "kitsu_id"
        else -> "anilist_id"
    }
    return try {
        lookup(parameter, number)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
}

fun nuvioAnimeLookup(
    http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build(),
): NuvioAnimeLookup = { parameter, id ->
    withTimeout(6_000L) {
        withContext(Dispatchers.IO) {
            val url = "https://api.ani.zip/mappings".toHttpUrl().newBuilder()
                .addQueryParameter(parameter, id.toString())
                .build()
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val parsed = runCatching { JSONTokener(body).nextValue() }.getOrNull()
                nuvioJsonValueToKotlin(parsed)
            }
        }
    }
}

suspend fun resolveAnimeTmdbMapping(
    id: String,
    flatEpisode: Int?,
    lookup: NuvioAnimeLookup,
): NuvioQuery? = parseNuvioAnimeMapping(
    loadNuvioAnimeMapping(id, lookup),
    flatEpisode = flatEpisode,
)

fun parseNuvioAnimeMapping(
    data: Any?,
    flatEpisode: Int?,
): NuvioQuery? {
    if (data !is Map<*, *>) return null
    val id = EpisodeMetadataService.parseAniZipTmdbId(data) ?: return null
    if (id <= 0) return null
    val mappings = data["mappings"] as? Map<*, *> ?: return null
    val type = mappings["type"] ?: data["type"]
    if (type is String && type.equals("MOVIE", ignoreCase = true)) {
        return NuvioQuery(tmdbId = id.toString(), mediaType = "movie")
    }
    if (flatEpisode == null || flatEpisode < 1) return null
    val episodes = data["episodes"] as? Map<*, *> ?: return null
    val row = (episodes["$flatEpisode"] ?: episodes[flatEpisode]) as? Map<*, *> ?: return null
    val season = row["seasonNumber"]?.toString()?.toIntOrNull()
    val episode = row["episodeNumber"]?.toString()?.toIntOrNull()
    if (season == null || season < 1 || episode == null || episode < 1) return null
    return NuvioQuery(
        tmdbId = id.toString(),
        mediaType = "tv",
        season = season,
        episode = episode,
    )
}
