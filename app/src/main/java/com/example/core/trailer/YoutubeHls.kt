/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/trailer/youtube_hls.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.trailer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** One video rendition from a YouTube HLS master playlist. */
data class YoutubeHlsVariant(
    val url: String,
    val height: Int,
    val bandwidth: Int,
    /** H.264, which every phone decodes in hardware. */
    val avc: Boolean,
    /** The variant's own `#EXT-X-STREAM-INF` line, kept so a smaller playlist can be written out. */
    val info: String = "",
    /** The `AUDIO="..."` group this variant plays with. */
    val audioGroup: String? = null,
)

/**
 * A trailer's HLS playlist: the master, the individual video renditions, and
 * one audio rendition.
 */
data class YoutubeHls(
    val master: String,
    val variants: List<YoutubeHlsVariant>,
    val audio: String?,
    /** Audio `#EXT-X-MEDIA` lines (absolute URIs) by their GROUP-ID. */
    val audioLines: Map<String, String> = emptyMap(),
) {
    private val pool: List<YoutubeHlsVariant>
        get() {
            val avc = variants.filter { it.avc }
            return (if (avc.isNotEmpty()) avc else variants).sortedBy { it.height }
        }

    /** Light video-only rendition for the muted, cover-fitted banner (>=360p else lowest). */
    val lowVideo: String?
        get() {
            val p = pool
            if (p.isEmpty()) return null
            return (p.firstOrNull { it.height >= 360 } ?: p.first()).url
        }

    /** One-variant master playlist pairing [lowVideo] with its matching audio group. */
    val lowMasterText: String?
        get() {
            val p = pool
            if (p.isEmpty()) return null
            val v = p.firstOrNull { it.height >= 360 } ?: p.first()
            val a = v.audioGroup?.let { audioLines[it] }
            if (v.info.isEmpty() || a == null) return null
            return "#EXTM3U\n$a\n${v.info}\n${v.url}\n"
        }

    /** Best video-only rendition up to 1080p. */
    val hdVideo: String?
        get() {
            val p = pool
            if (p.isEmpty()) return null
            val fit = p.filter { it.height <= 1080 }
            return (if (fit.isNotEmpty()) fit.last() else p.first()).url
        }

    companion object {
        private val RESOLUTION_RE = Regex("^(\\d+)x(\\d+)$")
        private val ATTR_RE = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)")
        private val API_KEY_RE = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"")
        private val VISITOR_RE = Regex("\"visitorData\":\"([^\"]+)\"")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val WATCH_UA =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private const val CLIENT_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/26.0 Safari/605.1.15"

        private val dedicatedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .build()
        }

        /** Parses a master playlist. Relative URIs are resolved against [baseUrl]. */
        fun parse(
            body: String,
            baseUrl: String,
            master: String,
        ): YoutubeHls? {
            val base = baseUrl.toHttpUrl()
            val lines = body.lines()
            val variants = ArrayList<YoutubeHlsVariant>()
            var audio: String? = null
            val audioLines = LinkedHashMap<String, String>()

            for (i in lines.indices) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                    val attrs = parseAttrs(line)
                    val uri = attrs["URI"]
                    if (uri != null && (audio == null || attrs["DEFAULT"] == "YES")) {
                        val resolved = base.resolve(uri)?.toString() ?: uri
                        audio = resolved
                        val group = attrs["GROUP-ID"]
                        if (group != null &&
                            (attrs["DEFAULT"] == "YES" || !audioLines.containsKey(group))
                        ) {
                            audioLines[group] = line.replaceFirst(uri, resolved)
                        }
                    }
                } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val next = if (i + 1 < lines.size) lines[i + 1].trim() else ""
                    if (next.isEmpty() || next.startsWith("#")) continue
                    val attrs = parseAttrs(line)
                    val res = RESOLUTION_RE.matchEntire(attrs["RESOLUTION"].orEmpty()) ?: continue
                    val resolved = base.resolve(next)?.toString() ?: next
                    variants.add(
                        YoutubeHlsVariant(
                            url = resolved,
                            height = res.groupValues[2].toInt(),
                            bandwidth = attrs["BANDWIDTH"]?.toIntOrNull() ?: 0,
                            avc = (attrs["CODECS"] ?: "").contains("avc1"),
                            info = line,
                            audioGroup = attrs["AUDIO"],
                        ),
                    )
                }
            }
            if (variants.isEmpty()) return null
            return YoutubeHls(
                master = master,
                variants = variants,
                audio = audio,
                audioLines = audioLines,
            )
        }

        private fun parseAttrs(line: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            val colon = line.indexOf(':')
            if (colon < 0) return out
            val rest = line.substring(colon + 1)
            for (m in ATTR_RE.findAll(rest)) {
                var v = m.groupValues[2]
                if (v.startsWith('"') && v.endsWith('"') && v.length >= 2) {
                    v = v.substring(1, v.length - 1)
                }
                out[m.groupValues[1]] = v
            }
            return out
        }

        /** Resolves [videoId] to its HLS playlist using the visionOS InnerTube client. */
        suspend fun fetch(
            videoId: String,
            client: OkHttpClient = dedicatedHttpClient,
        ): YoutubeHls = withContext(Dispatchers.IO) {
            val watch = send(
                client = client,
                method = "GET",
                url = "https://www.youtube.com/watch?v=$videoId&hl=en",
                headers = mapOf(
                    "User-Agent" to WATCH_UA,
                    "Accept-Language" to "en-US,en;q=0.9",
                ),
            )
            val key = API_KEY_RE.find(watch)?.groupValues?.get(1)
                ?: throw IllegalStateException("no API key on the watch page")
            val visitor = VISITOR_RE.find(watch)?.groupValues?.get(1)

            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "VISIONOS")
                            put("clientVersion", "1.02")
                            put("deviceMake", "Apple")
                            put("deviceModel", "RealityDevice17,1")
                            put("osName", "visionOS")
                            put("osVersion", "26.5.23O471")
                            put("hl", "en")
                            put("gl", "US")
                        },
                    ),
                )
                put(
                    "playbackContext",
                    JSONObject().put(
                        "contentPlaybackContext",
                        JSONObject().put("html5Preference", "HTML5_PREF_WANTS"),
                    ),
                )
            }.toString()

            val headers = LinkedHashMap<String, String>().apply {
                put("Content-Type", "application/json")
                put("Origin", "https://www.youtube.com")
                put("X-YouTube-Client-Name", "101")
                put("X-YouTube-Client-Version", "1.02")
                put("User-Agent", CLIENT_UA)
                if (!visitor.isNullOrEmpty()) {
                    put("X-Goog-Visitor-Id", visitor)
                }
            }

            val playerText = send(
                client = client,
                method = "POST",
                url = "https://www.youtube.com/youtubei/v1/player?key=$key",
                headers = headers,
                body = payload,
            )

            val json = JSONObject(playerText)
            val status = json.optJSONObject("playabilityStatus")?.optString("status")
            val master = json.optJSONObject("streamingData")?.optString("hlsManifestUrl")
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("no HLS playlist (playability: $status)")

            val playlistBody = send(
                client = client,
                method = "GET",
                url = master,
                headers = mapOf("User-Agent" to WATCH_UA),
            )
            parse(playlistBody, master, master = master)
                ?: throw IllegalStateException("HLS playlist had no video renditions")
        }

        private fun send(
            client: OkHttpClient,
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String? = null,
        ): String {
            val builder = Request.Builder().url(url)
            for ((k, v) in headers) {
                builder.header(k, v)
            }
            if (method == "POST") {
                builder.post((body ?: "").toRequestBody(JSON_MEDIA_TYPE))
            } else {
                builder.get()
            }
            client.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (res.code != 200) {
                    throw IllegalStateException("HTTP ${res.code} from ${res.request.url.host}")
                }
                return text
            }
        }
    }
}
