/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/trailer/trailer_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.trailer

import android.content.Context
import com.example.core.anilist.AniListGraphql
import com.example.core.logging.AppLogger
import com.example.core.metadata.Tmdb
import com.example.core.models.ProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class HdTrailerStreams(
    val video: String,
    val audio: String,
)

/**
 * Resolves a YouTube trailer id for a title from AniList (anime) or TMDB
 * (movies/TV), and extracts playable HLS / adaptive / muxed stream URLs.
 */
class TrailerService(
    private val client: OkHttpClient,
    private val cacheDirProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    constructor(client: OkHttpClient, context: Context) : this(
        client = client,
        cacheDirProvider = { context.applicationContext.cacheDir },
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class CachedHls(
        val fetchedAtMs: Long,
        val deferred: Deferred<YoutubeHls?>,
    )

    private val hlsCache = ConcurrentHashMap<String, CachedHls>()

    /** Returns a YouTube video id for the title, or null. Cheap + best-effort. */
    suspend fun youtubeId(
        title: String,
        englishTitle: String? = null,
        type: ProviderType,
        year: String? = null,
    ): String? {
        val id = when (type) {
            ProviderType.ANIME -> anilistTrailer(title = title, englishTitle = englishTitle)
            ProviderType.MOVIE -> tmdbTrailer(title = title, englishTitle = englishTitle, year = year)
            ProviderType.MANGA, ProviderType.NOVEL -> null
        }
        if (type == ProviderType.ANIME || type == ProviderType.MOVIE) {
            AppLogger.instance.log(
                "[trailer] lookup \"$title\" (${type.name.lowercase()}) → " +
                    (if (id == null) "no trailer found" else "id $id"),
            )
        }
        return id
    }

    /**
     * Resolves [youtubeId] to a stream URL playable natively (HLS master or
     * low-bandwidth single-variant playlist, with InnerTube Android/iOS adaptive
     * muxed fallback). Never persist returned URLs.
     */
    suspend fun streamUrl(youtubeId: String, low: Boolean = false): String? {
        val hls = hls(youtubeId)
        val viaHls = if (low) lowPlaylist(youtubeId, hls) else hls?.master
        if (viaHls != null) return viaHls
        return try {
            resolveInnerTubeMuxed(youtubeId, low)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * HD variant of [streamUrl]: video-only <=1080p plus best audio-only stream.
     */
    suspend fun streamUrlHd(youtubeId: String): HdTrailerStreams? {
        val hls = hls(youtubeId)
        val video = hls?.hdVideo
        val audio = hls?.audio
        if (video != null && audio != null) {
            return HdTrailerStreams(video = video, audio = audio)
        }
        return try {
            resolveInnerTubeHd(youtubeId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun lowPlaylist(youtubeId: String, hls: YoutubeHls?): String? {
        val text = hls?.lowMasterText
        if (text != null) {
            try {
                val file = withContext(Dispatchers.IO) {
                    File(cacheDirProvider(), "trailer_$youtubeId.m3u8").apply {
                        parentFile?.mkdirs()
                        writeText(text, Charsets.UTF_8)
                    }
                }
                return file.toURI().toString()
            } catch (_: Throwable) {
            }
        }
        return hls?.lowVideo
    }

    private suspend fun hls(youtubeId: String): YoutubeHls? {
        val now = clockMs()
        val hit = hlsCache[youtubeId]
        if (hit != null && (now - hit.fetchedAtMs) < HLS_CACHE_TTL_MS) {
            return hit.deferred.await()
        }
        val startedMs = System.nanoTime() / 1_000_000L
        val deferred = scope.async {
            try {
                val hls = YoutubeHls.fetch(youtubeId, client)
                val elapsed = (System.nanoTime() / 1_000_000L) - startedMs
                AppLogger.instance.log(
                    "[trailer] $youtubeId hls ok ${elapsed}ms ${hls.variants.size} renditions",
                )
                hls
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                val elapsed = (System.nanoTime() / 1_000_000L) - startedMs
                AppLogger.instance.log(
                    "[trailer] $youtubeId hls failed ${elapsed}ms: $e",
                    level = "W",
                )
                hlsCache.remove(youtubeId)
                null
            }
        }
        hlsCache[youtubeId] = CachedHls(fetchedAtMs = now, deferred = deferred)
        return deferred.await()
    }

    /** Fallback to YouTube ANDROID_VR InnerTube player API for direct muxed/adaptive streams. */
    private suspend fun fetchInnerTubePlayer(youtubeId: String): JSONObject? =
        withContext(Dispatchers.IO) {
            val watchReq = Request.Builder()
                .url("https://www.youtube.com/watch?v=$youtubeId&hl=en")
                .header("User-Agent", ANDROID_VR_UA)
                .get()
                .build()
            val watchHtml = client.newCall(watchReq).execute().use { res ->
                if (!res.isSuccessful) return@use null
                res.body?.string()
            } ?: return@withContext null

            val apiKey = API_KEY_RE.find(watchHtml)?.groupValues?.get(1) ?: return@withContext null
            val payload = JSONObject().apply {
                put("videoId", youtubeId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "ANDROID_VR")
                            put("clientVersion", "1.60.19")
                            put("deviceMake", "Oculus")
                            put("deviceModel", "Quest 3")
                            put("osName", "Android")
                            put("osVersion", "12L")
                            put("hl", "en")
                            put("gl", "US")
                        },
                    ),
                )
            }.toString()

            val playerReq = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?key=$apiKey")
                .header("Content-Type", "application/json")
                .header("User-Agent", ANDROID_VR_UA)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(playerReq).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val body = res.body?.string().orEmpty()
                if (body.isEmpty()) return@use null
                JSONObject(body)
            }
        }

    private suspend fun resolveInnerTubeMuxed(youtubeId: String, low: Boolean): String? {
        val player = fetchInnerTubePlayer(youtubeId) ?: return null
        val formats = player.optJSONObject("streamingData")?.optJSONArray("formats") ?: return null
        data class MuxedFormat(val url: String, val height: Int, val bitrate: Int)
        val candidates = ArrayList<MuxedFormat>(formats.length())
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            if (url.isEmpty()) continue
            candidates.add(
                MuxedFormat(
                    url = url,
                    height = f.optInt("height", 0),
                    bitrate = f.optInt("bitrate", 0),
                ),
            )
        }
        if (candidates.isEmpty()) return null
        return if (low) {
            candidates.minByOrNull { it.height }?.url
        } else {
            candidates.maxByOrNull { it.bitrate }?.url
        }
    }

    private suspend fun resolveInnerTubeHd(youtubeId: String): HdTrailerStreams? {
        val player = fetchInnerTubePlayer(youtubeId) ?: return null
        val adaptive = player.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
            ?: return null
        data class FormatStream(val url: String, val height: Int, val bitrate: Int)
        val videoOnly = ArrayList<FormatStream>()
        val audioOnly = ArrayList<FormatStream>()
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            if (url.isEmpty()) continue
            val mime = f.optString("mimeType", "")
            val bitrate = f.optInt("bitrate", 0)
            val height = f.optInt("height", 0)
            when {
                mime.startsWith("video/") -> videoOnly.add(FormatStream(url, height, bitrate))
                mime.startsWith("audio/") -> audioOnly.add(FormatStream(url, 0, bitrate))
            }
        }
        if (videoOnly.isEmpty() || audioOnly.isEmpty()) return null
        val sortedVideo = videoOnly.sortedByDescending { it.height }
        val video = sortedVideo.firstOrNull { it.height <= 1080 } ?: sortedVideo.last()
        val audio = audioOnly.maxByOrNull { it.bitrate } ?: return null
        return HdTrailerStreams(video = video.url, audio = audio.url)
    }

    // ── Anime: AniList GraphQL ───────────────────────────────────────────────

    private suspend fun anilistTrailer(
        title: String,
        englishTitle: String?,
    ): String? = withContext(Dispatchers.IO) {
        val search = if (!englishTitle.isNullOrEmpty()) englishTitle else title
        try {
            val payload = JSONObject().apply {
                put("query", ANILIST_QUERY)
                put("variables", JSONObject().put("search", search))
            }.toString()
            val req = Request.Builder()
                .url(AniListGraphql.ENDPOINT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (body.isEmpty()) return@use null
                val trailer = JSONObject(body)
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
                    ?.optJSONObject("trailer")
                    ?: return@use null
                val site = trailer.optString("site", "").lowercase()
                val id = trailer.optString("id", "")
                if (site == "youtube" && id.isNotEmpty()) id else null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    // ── Movie/TV: TMDB ───────────────────────────────────────────────────────

    private suspend fun tmdbTrailer(
        title: String,
        englishTitle: String?,
        year: String?,
    ): String? = withContext(Dispatchers.IO) {
        val query = if (!englishTitle.isNullOrEmpty()) englishTitle else title
        try {
            val searchUrl = "${Tmdb.BASE}/search/multi".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .build()
                .toString()
            val candidates = client.newCall(Request.Builder().url(searchUrl).get().build()).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (body.isEmpty()) return@use emptyList<JSONObject>()
                val arr = JSONObject(body).optJSONArray("results") ?: return@use emptyList<JSONObject>()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val mt = obj.optString("media_type", "")
                        if (mt == "movie" || mt == "tv") add(obj)
                    }
                }
            }
            if (candidates.isEmpty()) return@withContext null
            var picked = candidates.first()
            if (!year.isNullOrEmpty()) {
                for (r in candidates) {
                    if (tmdbYear(r) == year) {
                        picked = r
                        break
                    }
                }
            }
            val mediaType = picked.optString("media_type", "")
            val id = picked.opt("id")?.toString().orEmpty()
            if (id.isEmpty() || mediaType.isEmpty()) return@withContext null

            val videosReq = Request.Builder()
                .url("${Tmdb.BASE}/$mediaType/$id/videos")
                .get()
                .build()
            client.newCall(videosReq).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (body.isEmpty()) return@use null
                val arr = JSONObject(body).optJSONArray("results") ?: return@use null
                val ytVids = buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optJSONObject(i) ?: continue
                        if (v.optString("site", "") == "YouTube") add(v)
                    }
                }
                if (ytVids.isEmpty()) return@use null
                val best = ytVids.firstOrNull { it.optString("type", "") == "Trailer" }
                    ?: ytVids.firstOrNull { it.optString("type", "") == "Teaser" }
                    ?: ytVids.first()
                best.optString("key", "").ifEmpty { null }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val HLS_CACHE_TTL_MS = 5L * 60L * 1000L
        private const val ANILIST_QUERY =
            "query(\$search:String){ Media(search:\$search, type:ANIME){ " +
                "id title{romaji english} trailer{ id site } } }"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val API_KEY_RE = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"")
        private const val ANDROID_VR_UA =
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

        private fun tmdbYear(r: JSONObject): String? {
            val date = r.optString("release_date", "").ifEmpty { r.optString("first_air_date", "") }
            return if (date.length >= 4) date.substring(0, 4) else null
        }
    }
}
