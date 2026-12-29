/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_download_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.content.Context
import com.example.core.metadata.Tmdb
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** A resolved subtitle hit (language code and direct URL or local extracted path). */
data class SubtitleSearchHit(
    val lang: String,
    val url: String,
)

/**
 * Runtime hooks linking [SubtitleDownloadService] to `PlaybackPrefs`, the
 * shared TMDB-key-injecting `OkHttpClient`, and optional cache dir overrides.
 */
object SubtitleDownloadHooks {
    /** Wired to `PlaybackPrefs.subDlApiKey` once `playback_prefs.dart` lands. */
    @Volatile
    var ownSubDlKeyProvider: () -> String = { "" }

    /**
     * Optional build-time SubDL key (matches `--dart-define=SUBDL_API_KEY`).
     * Never hardcoded in source; empty when unset disables the built-in tier.
     */
    @Volatile
    var builtInSubDlKey: String = ""

    /** Wired to the app's shared `OkHttpClient` with TMDB `api_key` interceptor. */
    @Volatile
    var tmdbClientProvider: (() -> OkHttpClient)? = null

    /** Optional override for temp extraction directory (tests). */
    @Volatile
    var cacheDirProvider: (() -> File)? = null
}

/**
 * Online subtitle lookup for the auto-download feature, in two tiers:
 *
 * 1. **Stremio OpenSubtitles v3 addon** (`https://opensubtitles-v3.strem.io`)
 *    — keyless, great for English/European languages. Tried first.
 * 2. **SubDL** (`https://api.subdl.com`) — fallback for languages the Stremio
 *    addon omits (Hindi, Tamil, Telugu, Bengali, Urdu, Malayalam...). Needs a
 *    SubDL API key via [SubtitleDownloadHooks]; when empty the SubDL tier is
 *    skipped entirely.
 *
 * Never throws — returns an empty list on no-match or any network/parse error.
 */
class SubtitleDownloadService(
    private val context: Context? = null,
    private val client: OkHttpClient = defaultClient(),
) {
    /** HTTP status of the last failed [fetchSubDl] (e.g. 404 = file is gone). */
    @Volatile
    var lastDownloadStatus: Int? = null

    /**
     * Finds subtitles for a title in the given language.
     *
     * [iso2] is the ISO-639-2 code (e.g. `"hin"`) used by the Stremio tier;
     * [iso1] is the ISO-639-1 code (e.g. `"hi"`) used (uppercased) by SubDL.
     *
     * Resolution order for the id: [imdbId] -> TMDB `external_ids` for [tmdbId]
     * -> TMDB title search for [title]. Never throws.
     */
    suspend fun find(
        imdbId: String? = null,
        tmdbId: Int? = null,
        isTv: Boolean = false,
        season: Int? = null,
        episode: Int? = null,
        title: String? = null,
        year: Int? = null,
        iso2: String,
        iso1: String = "",
    ): List<SubtitleSearchHit> {
        val resolvedImdb = resolveImdbId(
            imdbId = imdbId,
            tmdbId = tmdbId,
            isTv = isTv,
            title = title,
            year = year,
        )
        // 1. Keyless Stremio tier (needs an IMDb id).
        if (!resolvedImdb.isNullOrEmpty()) {
            val stremio = findStremio(resolvedImdb, isTv, season, episode, iso2)
            if (stremio.isNotEmpty()) return stremio
        }
        // 2. SubDL fallback (covers languages Stremio omits). Only when keyed.
        if (activeSubDlKey.isNotEmpty() && iso1.trim().isNotEmpty()) {
            return findSubDl(
                imdbId = resolvedImdb,
                tmdbId = tmdbId,
                isTv = isTv,
                season = season,
                episode = episode,
                title = title,
                iso1Upper = iso1.trim().uppercase(Locale.ROOT),
            )
        }
        return emptyList()
    }

    /** Stremio OpenSubtitles v3 addon lookup. Filters by ISO-639-2 [iso2]. */
    private suspend fun findStremio(
        imdb: String,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        iso2: String,
    ): List<SubtitleSearchHit> = withContext(Dispatchers.IO) {
        try {
            val resourcePath = if (isTv && season != null && episode != null) {
                "$STREMIO_BASE/subtitles/series/$imdb:$season:$episode.json"
            } else {
                "$STREMIO_BASE/subtitles/movie/$imdb.json"
            }
            val body = getString(client, resourcePath) ?: return@withContext emptyList()
            val subtitlesList = JSONObject(body).optJSONArray("subtitles")
                ?: return@withContext emptyList()
            val filter = iso2.trim().lowercase(Locale.ROOT)
            val out = mutableListOf<SubtitleSearchHit>()
            for (i in 0 until subtitlesList.length()) {
                val item = subtitlesList.optJSONObject(i) ?: continue
                val lang = item.optString("lang", "").trim()
                val url = item.optString("url", "").trim()
                if (url.isEmpty()) continue
                if (lang.lowercase(Locale.ROOT) == filter) {
                    out.add(SubtitleSearchHit(lang = lang, url = url))
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * SubDL lookup, filtered to [iso1Upper] (uppercase ISO-639-1, e.g. `"HI"`).
     * Uses `unpack=1` and `subs_per_page=30`. Identifier preference:
     * `imdb_id` -> `tmdb_id` -> `film_name`.
     */
    private suspend fun findSubDl(
        imdbId: String?,
        tmdbId: Int?,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        title: String?,
        iso1Upper: String,
    ): List<SubtitleSearchHit> = withContext(Dispatchers.IO) {
        val key = activeSubDlKey
        if (key.isEmpty()) return@withContext emptyList()
        try {
            val urlBuilder = "$SUBDL_API/subtitles".toHttpUrl().newBuilder()
                .addQueryParameter("api_key", key)
                .addQueryParameter("languages", iso1Upper)
                .addQueryParameter("type", if (isTv) "tv" else "movie")
                .addQueryParameter("unpack", "1")
                .addQueryParameter("subs_per_page", "30")
            val imdb = imdbId?.trim().orEmpty()
            when {
                imdb.isNotEmpty() -> urlBuilder.addQueryParameter("imdb_id", imdb)
                tmdbId != null -> urlBuilder.addQueryParameter("tmdb_id", tmdbId.toString())
                !title.isNullOrBlank() -> urlBuilder.addQueryParameter("film_name", title.trim())
                else -> return@withContext emptyList()
            }
            if (isTv && season != null) {
                urlBuilder.addQueryParameter("season_number", season.toString())
            }
            if (isTv && episode != null) {
                urlBuilder.addQueryParameter("episode_number", episode.toString())
            }
            val body = getString(client, urlBuilder.build().toString())
                ?: return@withContext emptyList()
            val subs = JSONObject(body).optJSONArray("subtitles")
                ?: return@withContext emptyList()
            // Download + extract the first candidate whose archive yields a usable subtitle
            // file, write it to a temp file, and return that local path.
            for (i in 0 until subs.length()) {
                val item = subs.optJSONObject(i) ?: continue
                val lang = item.optString("language", "").trim()
                    .ifEmpty { item.optString("lang", "").trim() }
                    .ifEmpty { iso1Upper }
                val rel = item.optString("url", "").trim()
                if (rel.isEmpty()) continue
                val path = downloadAndExtractSub(subDlUrl(rel))
                if (path != null) return@withContext listOf(SubtitleSearchHit(lang = lang, url = path))
            }
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Downloads a SubDL subtitle (a ZIP at [url], relative to SubDL's CDN or
     * absolute) and returns the extracted subtitle file's local path, or null.
     *
     * [name] (the release name) becomes the file's name so the player's track
     * list shows it instead of a hash.
     */
    suspend fun fetchSubDl(url: String, name: String? = null): String? =
        downloadAndExtractSub(subDlUrl(url), name = name)

    /** Absolute SubDL download URL ([u] is relative to the SubDL CDN). */
    private fun subDlUrl(u: String): String =
        if (u.startsWith("http")) u else "$SUBDL_CDN${if (u.startsWith("/")) "" else "/"}$u"

    /**
     * Downloads a SubDL subtitle ZIP and extracts the first subtitle file to a
     * temp file, returning its path (or null on any failure).
     */
    private suspend fun downloadAndExtractSub(
        zipUrl: String,
        name: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        lastDownloadStatus = null
        try {
            val req = Request.Builder().url(zipUrl).get().build()
            val bytes = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastDownloadStatus = resp.code
                    return@withContext null
                }
                resp.body?.bytes()
            }
            if (bytes == null || bytes.isEmpty()) return@withContext null

            val known = KNOWN_SUB_EXTS
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val entryName = entry.name.lowercase(Locale.ROOT)
                    val dot = entryName.lastIndexOf('.')
                    var ext = if (dot >= 0) entryName.substring(dot) else ""
                    val content = zis.readBytes()
                    zis.closeEntry()
                    if (!known.contains(ext)) {
                        // Some uploads are an SRT named .txt. Take it when it really is one.
                        if (ext != ".txt" || !looksLikeSrt(content)) continue
                        ext = ".srt"
                    }
                    val segs = runCatching {
                        URI(zipUrl).path.orEmpty().split('/').filter { it.isNotEmpty() }
                    }.getOrDefault(emptyList())
                    val token = (segs.lastOrNull() ?: "sub").replace(NON_TOKEN_REGEX, "")
                    val tmp = resolveTempDir()
                    val dir = File(tmp, "subdl-$token").apply { mkdirs() }
                    val base = name.orEmpty()
                        .replace(UNSAFE_FILENAME_REGEX, " ")
                        .replace(WHITESPACE_REGEX, " ")
                        .trim()
                    val fileName = "${base.ifEmpty { "SubDL" }}$ext"
                    val out = File(dir, fileName)
                    if (!out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                        continue
                    }
                    out.writeBytes(content)
                    return@withContext out.absolutePath
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveTempDir(): File {
        SubtitleDownloadHooks.cacheDirProvider?.invoke()?.let { return it }
        context?.applicationContext?.cacheDir?.let { return it }
        return File(System.getProperty("java.io.tmpdir") ?: ".")
    }

    /**
     * Resolves the IMDb id from [imdbId] (preferred) or via a TMDB `external_ids`
     * lookup for [tmdbId], falling back to a TMDB title search for [title].
     */
    private suspend fun resolveImdbId(
        imdbId: String?,
        tmdbId: Int?,
        isTv: Boolean,
        title: String?,
        year: Int?,
    ): String? = withContext(Dispatchers.IO) {
        val trimmed = imdbId?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return@withContext trimmed
        var resolvedTmdbId = tmdbId
        if (resolvedTmdbId == null) {
            val t = title?.trim().orEmpty()
            if (t.isEmpty()) return@withContext null
            resolvedTmdbId = searchTmdbId(t, isTv = isTv, year = year) ?: return@withContext null
        }
        try {
            val tmdbClient = SubtitleDownloadHooks.tmdbClientProvider?.invoke() ?: client
            val path = if (isTv) {
                "${Tmdb.BASE}/tv/$resolvedTmdbId/external_ids"
            } else {
                "${Tmdb.BASE}/movie/$resolvedTmdbId/external_ids"
            }
            val body = getString(tmdbClient, path) ?: return@withContext null
            val id = JSONObject(body).optString("imdb_id", "").trim()
            id.ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    /** Searches TMDB for [title] and returns the first result's id, or null. */
    private suspend fun searchTmdbId(
        title: String,
        isTv: Boolean = false,
        year: Int? = null,
    ): Int? = withContext(Dispatchers.IO) {
        try {
            val tmdbClient = SubtitleDownloadHooks.tmdbClientProvider?.invoke() ?: client
            val kind = if (isTv) "tv" else "movie"
            val urlBuilder = "${Tmdb.BASE}/search/$kind".toHttpUrl().newBuilder()
                .addQueryParameter("query", title)
            if (year != null) {
                urlBuilder.addQueryParameter(
                    if (isTv) "first_air_date_year" else "year",
                    year.toString(),
                )
            }
            val body = getString(tmdbClient, urlBuilder.build().toString())
                ?: return@withContext null
            val results = JSONObject(body).optJSONArray("results")
                ?: return@withContext null
            if (results.length() == 0) return@withContext null
            val first = results.optJSONObject(0) ?: return@withContext null
            if (first.has("id") && !first.isNull("id")) first.optInt("id") else null
        } catch (_: Exception) {
            null
        }
    }

    private fun getString(httpClient: OkHttpClient, url: String): String? {
        val req = Request.Builder().url(url).get().build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    companion object {
        private const val STREMIO_BASE = "https://opensubtitles-v3.strem.io"
        private const val SUBDL_API = "https://api.subdl.com/api/v1"
        private const val SUBDL_CDN = "https://dl.subdl.com"

        private val KNOWN_SUB_EXTS = setOf(".srt", ".ssa", ".ass", ".vtt", ".sub")
        private val NON_TOKEN_REGEX = Regex("""[^A-Za-z0-9_-]""")
        private val UNSAFE_FILENAME_REGEX = Regex("""[\\/:*?"<>|\x00-\x1f]""")
        private val WHITESPACE_REGEX = Regex("""\s+""")

        /** Build-time SubDL key (empty when unset). */
        val subDlApiKey: String
            get() = SubtitleDownloadHooks.builtInSubDlKey

        /** Only the user's own key (Settings). Manual search uses this. */
        val ownSubDlKey: String
            get() = try {
                SubtitleDownloadHooks.ownSubDlKeyProvider().trim()
            } catch (_: Exception) {
                ""
            }

        /** The key actually used: user's own (Settings) wins over built-in. */
        val activeSubDlKey: String
            get() {
                val own = ownSubDlKey
                if (own.isNotEmpty()) return own
                return subDlApiKey
            }

        /** True when the first 4 KB of [bytes] (ASCII/Latin-1 filtered) contain `-->`. */
        fun looksLikeSrt(bytes: ByteArray): Boolean {
            val limit = minOf(bytes.size, 4096)
            val sb = StringBuilder(limit)
            for (i in 0 until limit) {
                val c = bytes[i].toInt() and 0xFF
                if (c < 128 || c > 159) sb.append(c.toChar())
            }
            return sb.contains("-->")
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }
}
