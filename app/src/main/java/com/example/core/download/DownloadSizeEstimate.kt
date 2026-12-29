/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_size_estimate.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One variant entry parsed from an HLS master playlist for size estimation. */
data class DownloadHlsVariant(
    val bandwidth: Long,
    val height: Int?,
)

/** Estimate plus confidence flag (`solid = false` means assumed bitrate). */
data class SizeEstimate(
    val bytes: Long,
    val solid: Boolean,
)

private val BW_ATTR_REGEX = Regex("""(?:^|[:,])BANDWIDTH=(\d+)""")
private val RES_HEIGHT_REGEX = Regex("""RESOLUTION=\d+x(\d+)""")
private val QUALITY_DIGITS_REGEX = Regex("""(\d{3,4})""")
private val EXTINF_DURATION_REGEX = Regex("""#EXTINF:([\d.]+)""")
private const val MAX_ESTIMATE_PLAYLIST_BYTES = 1024 * 1024

/** Variants listed in an HLS master playlist, fastest first. */
fun parseDownloadHlsVariants(manifest: String): List<DownloadHlsVariant> {
    val out = mutableListOf<DownloadHlsVariant>()
    for (raw in manifest.split('\n')) {
        val line = raw.trim()
        if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
        val bw = BW_ATTR_REGEX.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: continue
        val height = RES_HEIGHT_REGEX.find(line)?.groupValues?.get(1)?.toIntOrNull()
        out.add(DownloadHlsVariant(bandwidth = bw, height = height))
    }
    out.sortByDescending { it.bandwidth }
    return out
}

/** Height parsed from a quality label like `"1080p"` or `"720p60"`, else null. */
fun downloadQualityHeight(quality: String?): Int? {
    if (quality == null) return null
    return QUALITY_DIGITS_REGEX.find(quality)?.groupValues?.get(1)?.toIntOrNull()
}

/**
 * Total seconds stated by an HLS *media* playlist (`#EXTINF` segments), or
 * null when the body isn't a media playlist at all.
 */
fun parseHlsMediaDurationSec(manifest: String): Int? {
    if (!manifest.contains("#EXTM3U") || !manifest.contains("#EXTINF")) {
        return null
    }
    var total = 0.0
    var found = false
    for (raw in manifest.split('\n')) {
        val m = EXTINF_DURATION_REGEX.find(raw.trim()) ?: continue
        total += m.groupValues[1].toDoubleOrNull() ?: 0.0
        found = true
    }
    return if (found && total > 0.0) total.roundToInt() else null
}

/** Assumed bits/s per height used ONLY for media playlists with no bitrate. */
fun assumedBitrateForHeight(height: Int?): Long? = when {
    height == null -> null
    height >= 1080 -> 8_000_000L
    height >= 720 -> 4_000_000L
    height >= 480 -> 2_000_000L
    else -> 1_000_000L
}

/** Bytes for one episode at the wanted variant, or null when unknowable. */
fun hlsVariantBytes(
    variants: List<DownloadHlsVariant>,
    wantedHeight: Int? = null,
    runtimeSec: Int,
): Long? {
    if (variants.isEmpty() || runtimeSec <= 0) return null
    val pick = if (wantedHeight != null) {
        variants.firstOrNull { it.height == wantedHeight } ?: variants.first()
    } else {
        variants.first()
    }
    return (pick.bandwidth / 8L) * runtimeSec.toLong()
}

fun formatApproxBytes(bytes: Long): String = when {
    bytes >= (1L shl 30) -> String.format(Locale.ROOT, "~%.1f GB", bytes.toDouble() / (1L shl 30))
    bytes >= (1L shl 20) -> String.format(Locale.ROOT, "~%.0f MB", bytes.toDouble() / (1L shl 20))
    bytes >= (1L shl 10) -> String.format(Locale.ROOT, "~%.0f KB", bytes.toDouble() / (1L shl 10))
    else -> "~$bytes B"
}

/**
 * Estimated bytes of one episode from [source], plus whether the estimate is
 * solid enough to trigger a low-storage warning. Returns null when unknowable.
 */
suspend fun estimateEpisodeBytes(
    source: VideoSource,
    runtimeMinutes: Int? = null,
    client: OkHttpClient? = null,
): SizeEstimate? = withContext(Dispatchers.IO) {
    val url = source.url.trim()
    if (url.isEmpty()) return@withContext null
    val uri = runCatching { URI(url) }.getOrNull() ?: return@withContext null
    if (uri.scheme.isNullOrEmpty()) return@withContext null
    if (url.contains(".mpd")) return@withContext null

    val isHls = source.container == SourceContainer.HLS || url.contains(".m3u8")
    val baseClient = client ?: OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    try {
        val headers = source.headers.orEmpty()
        if (!isHls) {
            val headClient = baseClient.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
            val reqBuilder = Request.Builder().url(url).head()
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            return@withContext headClient.newCall(reqBuilder.build()).execute().use { res ->
                if (res.code != 200) return@use null
                val len = res.header("Content-Length")?.toLongOrNull() ?: -1L
                if (len > 0L) SizeEstimate(bytes = len, solid = true) else null
            }
        }

        val getClient = baseClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val body = getClient.newCall(reqBuilder.build()).execute().use { res ->
            if (res.code !in 200..399) return@withContext null
            val stream = res.body?.byteStream() ?: return@withContext null
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                if (out.size() + n > MAX_ESTIMATE_PLAYLIST_BYTES) {
                    throw IllegalStateException("Playlist too large for a size estimate")
                }
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }

        val runtimeSec = (runtimeMinutes ?: 0) * 60
        val fromVariants = hlsVariantBytes(
            variants = parseDownloadHlsVariants(body),
            wantedHeight = downloadQualityHeight(source.quality),
            runtimeSec = runtimeSec,
        )
        if (fromVariants != null) {
            return@withContext SizeEstimate(bytes = fromVariants, solid = true)
        }
        val mediaSec = parseHlsMediaDurationSec(body)
        val assumed = assumedBitrateForHeight(downloadQualityHeight(source.quality))
        if (mediaSec == null || assumed == null) return@withContext null
        SizeEstimate(bytes = (assumed / 8L) * mediaSec.toLong(), solid = false)
    } catch (_: Exception) {
        null
    }
}
