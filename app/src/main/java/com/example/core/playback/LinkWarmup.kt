/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/link_warmup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WarmupTarget(
    val url: String,
    val headers: Map<String, String>,
)

/**
 * A light early start for players that load the video themselves (mpv): a tiny
 * request to the link the next episode will use, so DNS, TLS, and the server's
 * cache are ready when it opens. Changes nothing about what plays and never throws.
 */
object LinkWarmup {
    private const val PLAYLIST_BYTE_LIMIT = 64 * 1024
    private const val FILE_BYTE_LIMIT = 1024

    /**
     * The link and headers worth warming for [pick], or `null` when there is
     * nothing to gain: nothing picked, DRM/torrent stream, or non-HTTP(S) URL.
     */
    fun targetFor(pick: VideoSource?): WarmupTarget? {
        if (pick == null || pick.isDrm || pick.container == SourceContainer.TORRENT) {
            return null
        }
        val scheme = try {
            URI(pick.url).scheme?.lowercase(Locale.ROOT)
        } catch (_: Throwable) {
            null
        }
        if (scheme != "http" && scheme != "https") return null
        return WarmupTarget(
            url = pick.url,
            headers = pick.headers ?: emptyMap(),
        )
    }

    /**
     * Reads at most a few KB of [url]: a playlist (first 64 KB) or the first
     * byte range of a file. Gives up after [timeoutMs]. Returns `true` if the
     * server answered with a 2xx–3xx status.
     */
    suspend fun warm(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long = 8_000L,
        clientFactory: (() -> OkHttpClient)? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val baseClient = clientFactory?.invoke() ?: OkHttpClient.Builder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        try {
            withTimeoutOrNull(timeoutMs) {
                fetch(baseClient, url, headers)
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun fetch(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
    ): Boolean {
        val isPlaylist = try {
            URI(url).path?.lowercase(Locale.ROOT)?.contains(".m3u8") == true
        } catch (_: Throwable) {
            false
        }
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (!isPlaylist) reqBuilder.header("Range", "bytes=0-1023")
        val limit = if (isPlaylist) PLAYLIST_BYTE_LIMIT else FILE_BYTE_LIMIT

        return client.newCall(reqBuilder.build()).execute().use { response ->
            val stream = response.body?.byteStream()
            if (stream != null) {
                val buf = ByteArray(4096)
                var readTotal = 0
                while (readTotal < limit) {
                    val remaining = minOf(buf.size, limit - readTotal)
                    val n = stream.read(buf, 0, remaining)
                    if (n <= 0) break
                    readTotal += n
                }
            }
            response.code in 200..399
        }
    }
}
