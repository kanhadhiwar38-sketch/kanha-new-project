/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/hls.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.logging.AppLogger
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One selectable quality from an HLS master playlist. */
data class HlsVariant(
    /** Quality label, e.g. `"1080p"`, `"2500k"`, or `"auto"`. */
    override val quality: String,
    val url: String,
    /**
     * The variant's `BANDWIDTH` (bits/s), 0 when the master omits it. Used to
     * pin the quality via mpv's `hls-bitrate` while keeping the master open
     * (so separately-muxed audio renditions aren't lost).
     */
    val bandwidth: Int = 0,
) : HlsVariantRef

/** Resolves [ref] (which may be relative) against the directory of [base]. */
private fun resolveHlsUri(ref: String, base: String): String {
    if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
    return runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)
}

private val HLS_LINE_SPLIT = Regex("""\r?\n""")
private val HLS_RES_REGEX = Regex("""RESOLUTION=(\d+)x(\d+)""")
private val HLS_BW_REGEX = Regex("""BANDWIDTH=(\d+)""")
private val HLS_AUDIO_CODEC_REGEX = Regex(
    """mp4a|ac-3|ec-3|opus|flac|vorbis""",
    RegexOption.IGNORE_CASE,
)

private class RankedVariant(
    val variant: HlsVariant,
    val rank: Int,
)

/**
 * Parses an HLS master playlist into its variant streams, sorted highest
 * resolution first. Returns an empty list if [playlist] has no
 * `#EXT-X-STREAM-INF` (i.e. it's a media playlist, not a master).
 */
fun parseHlsMaster(playlist: String, masterUrl: String): List<HlsVariant> {
    val lines = playlist.split(HLS_LINE_SPLIT)
    val out = mutableListOf<RankedVariant>()
    for (i in lines.indices) {
        val line = lines[i].trim()
        if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
        var uri: String? = null
        for (j in (i + 1) until lines.size) {
            val cand = lines[j].trim()
            if (cand.isEmpty() || cand.startsWith("#")) continue
            uri = cand
            break
        }
        if (uri == null) continue
        val res = HLS_RES_REGEX.find(line)
        val bwMatch = HLS_BW_REGEX.find(line)
        val bandwidth = bwMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val quality: String
        val rank: Int
        if (res != null) {
            val h = res.groupValues[2].toIntOrNull() ?: 0
            quality = "${h}p"
            rank = h
        } else {
            val kbps = bandwidth / 1000
            quality = if (kbps > 0) "${kbps}k" else "auto"
            rank = kbps
        }
        out.add(
            RankedVariant(
                variant = HlsVariant(
                    quality = quality,
                    url = resolveHlsUri(uri, masterUrl),
                    bandwidth = bandwidth,
                ),
                rank = rank,
            ),
        )
    }
    out.sortByDescending { it.rank }
    return out.map { it.variant }
}

/** One alternate audio rendition (`#EXT-X-MEDIA:TYPE=AUDIO`) from a master. */
data class HlsAudioRendition(
    val uri: String,
    val lang: String,
    val name: String,
    val isDefault: Boolean,
    /**
     * The master's own `CHANNELS` attribute, a count as text (`"2"`, `"6"`).
     * Empty when the playlist doesn't say.
     */
    val channels: String = "",
)

/** Value of [key] in an `#EXT-X-...` attribute list, quoted or bare. */
fun hlsAttr(line: String, key: String): String? {
    val m = Regex("""${Regex.escape(key)}=(?:"([^"]*)"|([^,]*))""").find(line) ?: return null
    return m.groups[1]?.value ?: m.groups[2]?.value
}

/**
 * Alternate audio tracks named by a master playlist, in file order.
 *
 * Parsing them up front lets us hand the player a master with one audio track
 * and attach the rest on demand without probing every rendition.
 */
fun parseHlsAudioRenditions(
    playlist: String,
    masterUrl: String,
): List<HlsAudioRendition> {
    val out = mutableListOf<HlsAudioRendition>()
    for (raw in playlist.split(HLS_LINE_SPLIT)) {
        val line = raw.trim()
        if (!line.startsWith("#EXT-X-MEDIA:")) continue
        if (hlsAttr(line, "TYPE") != "AUDIO") continue
        val uri = hlsAttr(line, "URI")
        if (uri.isNullOrEmpty()) continue
        out.add(
            HlsAudioRendition(
                uri = resolveHlsUri(uri, masterUrl),
                lang = hlsAttr(line, "LANGUAGE").orEmpty(),
                name = hlsAttr(line, "NAME").orEmpty(),
                channels = hlsAttr(line, "CHANNELS").orEmpty(),
                isDefault = hlsAttr(line, "DEFAULT").orEmpty().uppercase(Locale.ROOT) == "YES",
            ),
        )
    }
    return out
}

/** Resolved separate audio rendition paired with a video variant. */
data class HlsAudioForVariant(
    val uri: String,
    val videoOnly: Boolean,
)

/**
 * The separate audio track a master offers for the variant at [variantUrl], or
 * null when that variant carries its own sound (no `AUDIO` group, or a group
 * with no `URI` — the audio is then inside the video segments).
 *
 * [HlsAudioForVariant.videoOnly] is true when the variant's `CODECS` names no
 * audio codec at all, settling that the video cannot be played without this
 * track. A master that omits `CODECS` leaves it false.
 */
fun hlsAudioForVariant(
    playlist: String,
    masterUrl: String,
    variantUrl: String,
): HlsAudioForVariant? {
    val lines = playlist.split(HLS_LINE_SPLIT)
    var group: String? = null
    var codecs: String? = null
    for (i in lines.indices) {
        val line = lines[i].trim()
        if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
        var uri: String? = null
        for (j in (i + 1) until lines.size) {
            val cand = lines[j].trim()
            if (cand.isEmpty() || cand.startsWith("#")) continue
            uri = cand
            break
        }
        if (uri == null || resolveHlsUri(uri, masterUrl) != variantUrl) continue
        group = hlsAttr(line, "AUDIO")
        codecs = hlsAttr(line, "CODECS")
        break
    }
    if (group.isNullOrEmpty()) return null
    var pick: String? = null
    for (raw in lines) {
        val line = raw.trim()
        if (!line.startsWith("#EXT-X-MEDIA:")) continue
        if (hlsAttr(line, "TYPE") != "AUDIO" || hlsAttr(line, "GROUP-ID") != group) {
            continue
        }
        val uri = hlsAttr(line, "URI")
        if (uri.isNullOrEmpty()) continue
        val resolved = resolveHlsUri(uri, masterUrl)
        val isDefault = hlsAttr(line, "DEFAULT").orEmpty().uppercase(Locale.ROOT) == "YES"
        if (isDefault) {
            pick = resolved
            break
        }
        if (pick == null) pick = resolved
    }
    if (pick == null) return null
    val hasAudioCodec = codecs != null && HLS_AUDIO_CODEC_REGEX.containsMatchIn(codecs)
    return HlsAudioForVariant(uri = pick, videoOnly = codecs != null && !hasAudioCodec)
}

/**
 * [playlist] rewritten to keep every video variant but only the audio
 * rendition whose resolved URI is [keepUri]. All URIs are made absolute so the
 * result plays from a local file. Returns null if [keepUri] isn't in there.
 */
fun buildTrimmedMaster(playlist: String, masterUrl: String, keepUri: String): String? {
    val lines = playlist.split(HLS_LINE_SPLIT)
    val out = mutableListOf<String>()
    var kept = false
    for (raw in lines) {
        val line = raw.trim()
        if (line.startsWith("#EXT-X-MEDIA:")) {
            if (hlsAttr(line, "TYPE") == "AUDIO") {
                val uri = hlsAttr(line, "URI") ?: continue
                val abs = resolveHlsUri(uri, masterUrl)
                if (abs != keepUri) continue
                out.add(line.replaceFirst("""URI="$uri"""", """URI="$abs""""))
                kept = true
            } else {
                // Keep SUBTITLES / VIDEO / CLOSED-CAPTIONS renditions intact with
                // absolutised URIs so file:// trimmed playlists still resolve them.
                out.add(absolutizeUriAttr(line, masterUrl))
            }
            continue
        }
        if (line.startsWith("#EXT-X-I-FRAME-STREAM-INF:")) {
            out.add(absolutizeUriAttr(line, masterUrl))
            continue
        }
        // A bare line after a STREAM-INF is a variant URI — absolutise it.
        if (line.isNotEmpty() && !line.startsWith("#")) {
            out.add(resolveHlsUri(line, masterUrl))
            continue
        }
        out.add(raw)
    }
    if (!kept) return null
    return out.joinToString("\n")
}

private fun absolutizeUriAttr(line: String, masterUrl: String): String {
    val uri = hlsAttr(line, "URI")
    if (uri.isNullOrEmpty()) return line
    val abs = resolveHlsUri(uri, masterUrl)
    return line.replaceFirst("""URI="$uri"""", """URI="$abs"""")
}

/**
 * Whether [url] names a playlist by its path. Query-aware: plenty of CDNs
 * hang `?token=...` off the end, and a few put `.m3u8` in a query value only,
 * which doesn't count.
 */
fun looksLikeHlsUrl(url: String): Boolean {
    val path = runCatching { URI(url).path }.getOrNull()?.lowercase(Locale.ROOT)
        ?: url.lowercase(Locale.ROOT)
    return path.contains(".m3u8")
}

/**
 * Fetches [masterUrl] and parses it into variants. Returns an empty list on any
 * error or if it's not a master playlist.
 *
 * [sniff] is for a source only suspected to be HLS — asks for the first 64 KB
 * instead of the whole body and insists on the `#EXTM3U` signature before
 * parsing. Left false for a source already known to be HLS so no `Range`
 * header is sent to CDNs that answer it with 416.
 */
suspend fun fetchHlsVariants(
    masterUrl: String,
    headers: Map<String, String>?,
    client: OkHttpClient,
    sniff: Boolean = false,
): List<HlsVariant> = withContext(Dispatchers.IO) {
    try {
        val reqClient = client.newBuilder()
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val reqBuilder = Request.Builder().url(masterUrl).get()
        headers?.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (sniff) {
            reqBuilder.header("Range", "bytes=0-65535")
        }
        reqClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code >= 500) {
                AppLogger.instance.log("[quality] fetch status=${resp.code} len=0")
                return@withContext emptyList()
            }
            val body = resp.body?.string().orEmpty()
            AppLogger.instance.log("[quality] fetch status=${resp.code} len=${body.length}")
            if (sniff && !body.trimStart().startsWith("#EXTM3U")) {
                return@withContext emptyList()
            }
            parseHlsMaster(body, masterUrl)
        }
    } catch (e: Exception) {
        AppLogger.instance.log("[quality] fetch failed: $e")
        emptyList()
    }
}

/** A subtitle rendition named by an HLS master playlist (`#EXT-X-MEDIA:TYPE=SUBTITLES`). */
data class HlsSubtitleTrack(
    /** The rendition's own playlist (absolute), itself a list of `.vtt` segments. */
    val url: String,
    val lang: String,
    val label: String,
    val isDefault: Boolean = false,
)

private fun hlsSubtitleAttr(line: String, name: String): String? =
    hlsAttr(line, name)?.trim()

/**
 * The subtitle renditions a master playlist offers, in playlist order.
 *
 * Returns an empty list for a media playlist, a master with no subtitles, or
 * any entry missing a URI.
 */
fun parseHlsSubtitles(playlist: String, masterUrl: String): List<HlsSubtitleTrack> {
    val out = mutableListOf<HlsSubtitleTrack>()
    for (raw in playlist.split(HLS_LINE_SPLIT)) {
        val line = raw.trim()
        if (!line.startsWith("#EXT-X-MEDIA:")) continue
        if (hlsSubtitleAttr(line, "TYPE") != "SUBTITLES") continue
        val uri = hlsSubtitleAttr(line, "URI")
        if (uri.isNullOrEmpty()) continue
        val lang = hlsSubtitleAttr(line, "LANGUAGE").orEmpty()
        val name = hlsSubtitleAttr(line, "NAME").orEmpty()
        out.add(
            HlsSubtitleTrack(
                url = resolveHlsUri(uri, masterUrl),
                lang = lang,
                // NAME is what the site shows a viewer; fall back to the language code
                // so a track is never nameless in the picker.
                label = name.ifEmpty { lang },
                isDefault = hlsSubtitleAttr(line, "DEFAULT")
                    .orEmpty()
                    .uppercase(Locale.ROOT) == "YES",
            ),
        )
    }
    return out
}
