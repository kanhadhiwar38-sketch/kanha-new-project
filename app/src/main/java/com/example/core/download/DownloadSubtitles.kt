/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_subtitles.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.models.Subtitle
import java.io.File
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One merged HLS WebVTT subtitle track fetched by `HlsDownloader`. */
data class FetchedHlsSubtitleTrack(
    val lang: String,
    val label: String,
    val vtt: String,
    val isDefault: Boolean = false,
)

/**
 * Bridge hooks connecting [downloadSubtitles] to `HlsDownloader.fetchSubtitleTracks`
 * once `lib/core/download/hls_downloader.dart` lands.
 */
object DownloadSubtitlesHooks {
    @Volatile
    var fetchHlsSubtitleTracks: (
        suspend (
            client: OkHttpClient,
            url: String,
            headers: Map<String, String>,
            canceled: () -> Boolean,
        ) -> List<FetchedHlsSubtitleTrack>
    )? = null
}

private val UNSAFE_LANG_REGEX = Regex("""[^A-Za-z0-9_.-]""")
private val KNOWN_SUB_EXTS = listOf(".vtt", ".srt", ".ass", ".ssa", ".sub")

/**
 * Saves provider sidecars and merged HLS subtitle renditions for offline playback.
 */
suspend fun downloadSubtitles(
    client: OkHttpClient,
    directory: File,
    fileStem: String,
    url: String,
    headers: Map<String, String>,
    subtitles: List<Subtitle>,
    fromHls: Boolean,
    canceled: () -> Boolean,
): List<OfflineSubtitle> = withContext(Dispatchers.IO) {
    directory.mkdirs()
    val saved = mutableListOf<OfflineSubtitle>()
    var idx = 0

    for (sub in subtitles) {
        if (canceled()) break
        idx++
        try {
            val fileName = "${fileStem}_${safeLanguage(sub.lang)}_$idx" +
                subtitleExtension(sub.url, sub.format)
            val target = File(directory, fileName)
            val reqBuilder = Request.Builder().url(sub.url).get()
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            val bytes = client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
            if (bytes == null || bytes.isEmpty()) continue
            target.writeBytes(bytes)
            saved.add(
                OfflineSubtitle(
                    lang = sub.lang,
                    label = sub.label,
                    path = target.absolutePath,
                    isDefault = sub.isDefault,
                ),
            )
        } catch (_: Exception) {
            // skip this track
        }
    }

    // HLS renditions, merged into one .vtt each. After sidecars so an explicitly
    // advertised track wins when a stream offers both.
    val hlsFetcher = DownloadSubtitlesHooks.fetchHlsSubtitleTracks
    if (fromHls && !canceled() && hlsFetcher != null) {
        val seen = saved.map { "${it.lang}|${it.label}" }.toMutableSet()
        val tracks = hlsFetcher(client, url, headers, canceled)
        for (t in tracks) {
            if (canceled()) break
            if (!seen.add("${t.lang}|${t.label}")) continue
            idx++
            try {
                val target = File(directory, "${fileStem}_$idx.vtt")
                target.writeText(t.vtt, Charsets.UTF_8)
                saved.add(
                    OfflineSubtitle(
                        lang = t.lang,
                        label = t.label,
                        path = target.absolutePath,
                        isDefault = t.isDefault,
                    ),
                )
            } catch (_: Exception) {
                // skip this track
            }
        }
    }

    saved
}

private fun safeLanguage(language: String): String =
    language.replace(UNSAFE_LANG_REGEX, "_")

/** Subtitle file extension (incl. dot) from the URL, then [format], defaulting to `.vtt`. */
private fun subtitleExtension(url: String, format: String?): String {
    val path = (runCatching { URI(url).path }.getOrNull() ?: url).lowercase(Locale.ROOT)
    for (ext in KNOWN_SUB_EXTS) {
        if (path.endsWith(ext)) return ext
    }
    val f = format.orEmpty().lowercase(Locale.ROOT)
    return when {
        f.contains("srt") -> ".srt"
        f.contains("ass") -> ".ass"
        f.contains("ssa") -> ".ssa"
        else -> ".vtt"
    }
}
