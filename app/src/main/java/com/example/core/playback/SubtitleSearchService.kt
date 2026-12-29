/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_search_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Where a subtitle search hit comes from. */
enum class SubtitleSource {
    OPEN_SUBTITLES,
    SUB_DL,
}

/**
 * One subtitle hit from an OpenSubtitles or SubDL search.
 * [fileId] is what OpenSubtitles `/download` needs to mint a one-time link.
 */
data class SubtitleSearchResult(
    val id: String,
    /** Display name — release/movie name, falling back to the file name. */
    val name: String,
    /** 2-letter language code as returned by the API. */
    val language: String,
    /** `data[].attributes.files[0].file_id` (OpenSubtitles only). */
    val fileId: Int,
    /** File extension reported by the API (`srt`/`vtt`), when known. */
    val format: String? = null,
    /** Which site the hit came from; decides how it is downloaded. */
    val source: SubtitleSource = SubtitleSource.OPEN_SUBTITLES,
    /** SubDL only: the subtitle's ZIP (relative to SubDL's CDN). */
    val zipUrl: String? = null,
    /** Download count (OpenSubtitles only) — rough quality signal. */
    val downloads: Int? = null,
    /** Subtitles that also describe sounds (`[HI]`). */
    val hearingImpaired: Boolean = false,
    /** Machine/AI translated, so likely lower quality. */
    val aiTranslated: Boolean = false,
)

/**
 * Thrown for any user-actionable OpenSubtitles/SubDL failure so the UI can
 * surface a readable message (missing key, quota exhausted, network error).
 */
class SubtitleSearchException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = message
}

/**
 * Runtime hooks linking [SubtitleSearchService] to `PlaybackPrefs` and
 * optional temp-dir overrides.
 */
object SubtitleSearchHooks {
    /** Wired to `PlaybackPrefs.subtitleApiKey` once `playback_prefs.dart` lands. */
    @Volatile
    var openSubtitlesApiKeyProvider: () -> String = { "" }

    /** Optional override for downloaded subtitle temp directory (tests). */
    @Volatile
    var cacheDirProvider: (() -> File)? = null
}

/**
 * Online subtitle search + download via the OpenSubtitles REST API
 * (`https://api.opensubtitles.com/api/v1`) and SubDL (`https://api.subdl.com/api/v1`).
 * Requires user-provided API keys in Settings (never hardcoded).
 */
class SubtitleSearchService(
    private val context: Context? = null,
    private val client: OkHttpClient = defaultClient(),
    private val subDlFetcher: SubtitleDownloadService = SubtitleDownloadService(
        context = context,
        client = client,
    ),
) {
    private val apiKey: String
        get() {
            val key = SubtitleSearchHooks.openSubtitlesApiKeyProvider().trim()
            if (key.isEmpty()) {
                throw SubtitleSearchException("Add an OpenSubtitles API key in Settings")
            }
            return key
        }

    private fun osHeaders(): Map<String, String> = mapOf(
        "Api-Key" to apiKey,
        "User-Agent" to USER_AGENT,
        "Accept" to "application/json",
    )

    /**
     * Searches OpenSubtitles and SubDL together and returns one interleaved list.
     *
     * [language] is a 2-letter code (default `"en"`); pass an empty string for
     * all languages. A source without a key is skipped; one that fails does not
     * hide the other's results. Throws only when nothing could be searched, or
     * every source failed and nothing was found.
     */
    suspend fun search(
        query: String,
        language: String = "en",
        imdbId: String? = null,
        tmdbId: Int? = null,
        isTv: Boolean = false,
        season: Int? = null,
        episode: Int? = null,
        sources: Set<SubtitleSource>? = null,
    ): List<SubtitleSearchResult> {
        val q = query.trim()
        val hasId = !imdbId.isNullOrBlank() || tmdbId != null
        if (q.isEmpty() && !hasId) return emptyList()

        // sources == null means both.
        val wantOs = sources == null || SubtitleSource.OPEN_SUBTITLES in sources
        val wantSubDl = sources == null || SubtitleSource.SUB_DL in sources
        val osKey = if (wantOs) SubtitleSearchHooks.openSubtitlesApiKeyProvider().trim() else ""
        val subDlKey = if (wantSubDl) SubtitleDownloadService.ownSubDlKey else ""

        if (osKey.isEmpty() && subDlKey.isEmpty()) {
            throw SubtitleSearchException(
                when {
                    sources == null -> "Add an OpenSubtitles or SubDL API key in Settings"
                    wantOs -> "Add an OpenSubtitles API key in Settings"
                    else -> "Add your SubDL API key in Settings"
                },
            )
        }

        val errorLock = Any()
        var firstError: Throwable? = null
        fun recordError(t: Throwable) {
            synchronized(errorLock) {
                if (firstError == null) firstError = t
            }
        }

        val lists = coroutineScope {
            val jobs = buildList {
                if (osKey.isNotEmpty()) {
                    add(
                        async {
                            try {
                                searchOpenSubtitles(
                                    q = q,
                                    language = language,
                                    imdbId = imdbId,
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                )
                            } catch (e: Throwable) {
                                recordError(e)
                                emptyList()
                            }
                        },
                    )
                }
                if (subDlKey.isNotEmpty()) {
                    add(
                        async {
                            try {
                                searchSubDl(
                                    key = subDlKey,
                                    q = q,
                                    language = language,
                                    imdbId = imdbId,
                                    tmdbId = tmdbId,
                                    isTv = isTv,
                                    season = season,
                                    episode = episode,
                                )
                            } catch (e: Throwable) {
                                recordError(e)
                                emptyList()
                            }
                        },
                    )
                }
            }
            jobs.awaitAll()
        }

        val merged = interleave(lists)
        val err = synchronized(errorLock) { firstError }
        if (merged.isEmpty() && err != null) {
            throw if (err is SubtitleSearchException) {
                err
            } else {
                SubtitleSearchException("Subtitle search failed: $err")
            }
        }
        return merged
    }

    private suspend fun searchOpenSubtitles(
        q: String,
        language: String,
        imdbId: String?,
        tmdbId: Int?,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
    ): List<SubtitleSearchResult> {
        val lang = language.trim()
        val base = linkedMapOf<String, String>(
            "order_by" to "download_count",
            "order_direction" to "desc",
        )
        if (lang.isNotEmpty()) base["languages"] = lang

        val imdb = imdbDigits(imdbId)
        // 1. By id (most exact). For a series the ids are the show's parent_* ids.
        if (imdb != null || tmdbId != null) {
            val byId = LinkedHashMap(base)
            if (isTv) {
                if (imdb != null) {
                    byId["parent_imdb_id"] = imdb
                } else {
                    byId["parent_tmdb_id"] = tmdbId.toString()
                }
                if (season != null) byId["season_number"] = season.toString()
                if (episode != null) byId["episode_number"] = episode.toString()
                byId["type"] = "episode"
            } else {
                if (imdb != null) {
                    byId["imdb_id"] = imdb
                } else {
                    byId["tmdb_id"] = tmdbId.toString()
                }
                byId["type"] = "movie"
            }
            val r = osQuery(byId, language = lang)
            if (r.isNotEmpty()) return r
        }

        // 2. By title (when ids found nothing or were absent).
        if (q.isEmpty()) return emptyList()
        if (isTv && (season != null || episode != null)) {
            val byTitleEp = LinkedHashMap(base)
            byTitleEp["query"] = q
            if (season != null) byTitleEp["season_number"] = season.toString()
            if (episode != null) byTitleEp["episode_number"] = episode.toString()
            val r = osQuery(byTitleEp, language = lang)
            if (r.isNotEmpty()) return r
        }

        // 3. Plain title search.
        val byTitle = LinkedHashMap(base)
        byTitle["query"] = q
        return osQuery(byTitle, language = lang)
    }

    private suspend fun osQuery(
        params: Map<String, String>,
        language: String,
    ): List<SubtitleSearchResult> = withContext(Dispatchers.IO) {
        val headers = osHeaders()
        try {
            val urlBuilder = "$BASE_URL/subtitles".toHttpUrl().newBuilder()
            params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val reqBuilder = Request.Builder().url(urlBuilder.build()).get()
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            val body = client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw SubtitleSearchException(httpMessage(resp.code, "search"))
                }
                resp.body?.string().orEmpty()
            }
            val data = JSONObject(body).optJSONArray("data") ?: return@withContext emptyList()
            val out = mutableListOf<SubtitleSearchResult>()
            val seen = mutableSetOf<Int>()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val attrs = item.optJSONObject("attributes") ?: continue
                val files = attrs.optJSONArray("files") ?: continue
                if (files.length() == 0) continue
                val first = files.optJSONObject(0) ?: continue
                if (!first.has("file_id") || first.isNull("file_id")) continue
                val fileId = first.optInt("file_id", -1)
                if (fileId < 0 || !seen.add(fileId)) continue
                val fileName = first.optString("file_name", "").trim()
                val release = attrs.optString("release", "").trim()
                val name = release.ifEmpty { fileName.ifEmpty { "Subtitle" } }
                val rawId = if (item.has("id") && !item.isNull("id")) {
                    item.opt("id")?.toString() ?: fileId.toString()
                } else {
                    fileId.toString()
                }
                val downloads = if (attrs.has("download_count") && !attrs.isNull("download_count")) {
                    attrs.optInt("download_count")
                } else {
                    null
                }
                val format = if (attrs.has("format") && !attrs.isNull("format")) {
                    attrs.optString("format", "").trim().ifEmpty { null }
                } else {
                    null
                }
                out.add(
                    SubtitleSearchResult(
                        id = rawId,
                        name = name,
                        language = attrs.optString("language", "").trim().ifEmpty { language },
                        fileId = fileId,
                        format = format,
                        downloads = downloads,
                        hearingImpaired = attrs.optBoolean("hearing_impaired", false),
                        aiTranslated = attrs.optBoolean("ai_translated", false) ||
                            attrs.optBoolean("machine_translated", false),
                    ),
                )
            }
            // Machine translations last; API already ordered by downloads.
            out.filter { !it.aiTranslated } + out.filter { it.aiTranslated }
        } catch (e: SubtitleSearchException) {
            throw e
        } catch (e: IOException) {
            throw SubtitleSearchException(ioMessage(e, "search"))
        }
    }

    private suspend fun searchSubDl(
        key: String,
        q: String,
        language: String,
        imdbId: String?,
        tmdbId: Int?,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
    ): List<SubtitleSearchResult> {
        val lang = language.trim().uppercase(Locale.ROOT)
        val digits = imdbDigits(imdbId)

        suspend fun run(ids: Map<String, String>): List<SubtitleSearchResult> =
            withContext(Dispatchers.IO) {
                try {
                    val urlBuilder = SUBDL_SEARCH_URL.toHttpUrl().newBuilder()
                        .addQueryParameter("api_key", key)
                        .addQueryParameter("type", if (isTv) "tv" else "movie")
                        .addQueryParameter("subs_per_page", "30")
                    if (lang.isNotEmpty()) urlBuilder.addQueryParameter("languages", lang)
                    ids.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
                    if (isTv && season != null) {
                        urlBuilder.addQueryParameter("season_number", season.toString())
                    }
                    if (isTv && episode != null) {
                        urlBuilder.addQueryParameter("episode_number", episode.toString())
                    }
                    val req = Request.Builder().url(urlBuilder.build()).get().build()
                    val body = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            if (resp.code == 401 || resp.code == 403) {
                                throw SubtitleSearchException(
                                    "SubDL rejected the API key. Check it in Settings.",
                                )
                            }
                            throw SubtitleSearchException(httpMessage(resp.code, "search"))
                        }
                        resp.body?.string().orEmpty()
                    }
                    val subs = JSONObject(body).optJSONArray("subtitles")
                        ?: return@withContext emptyList()
                    val out = mutableListOf<SubtitleSearchResult>()
                    val seen = mutableSetOf<String>()
                    for (i in 0 until subs.length()) {
                        val item = subs.optJSONObject(i) ?: continue
                        val url = item.optString("url", "").trim()
                        if (url.isEmpty() || !seen.add(url)) continue
                        // A season pack's ZIP holds every episode; skip it for episode lookups.
                        if (isTv && episode != null) {
                            if (item.optBoolean("full_season", false)) continue
                            if (item.has("episode") && !item.isNull("episode")) {
                                val ep = item.optInt("episode", 0)
                                if (ep > 0 && ep != episode) continue
                            }
                        }
                        val rawLang = item.optString("language", "").trim()
                            .ifEmpty { item.optString("lang", "").trim() }
                            .ifEmpty { null }
                        val rawName = item.optString("release_name", "").trim()
                            .ifEmpty { item.optString("name", "").trim() }
                        val resolvedLang = when {
                            rawLang != null && rawLang.length == 2 -> rawLang.lowercase(Locale.ROOT)
                            language.trim().isNotEmpty() -> language.trim()
                            else -> rawLang.orEmpty()
                        }
                        out.add(
                            SubtitleSearchResult(
                                id = url,
                                name = rawName.ifEmpty { "Subtitle" },
                                language = resolvedLang,
                                fileId = 0,
                                source = SubtitleSource.SUB_DL,
                                zipUrl = url,
                                hearingImpaired = item.optBoolean("hi", false),
                            ),
                        )
                    }
                    out
                } catch (e: SubtitleSearchException) {
                    throw e
                } catch (e: IOException) {
                    throw SubtitleSearchException(ioMessage(e, "search"))
                }
            }

        if (digits != null || tmdbId != null) {
            val ids = if (digits != null) {
                mapOf("imdb_id" to "tt$digits")
            } else {
                mapOf("tmdb_id" to tmdbId.toString())
            }
            val r = run(ids)
            if (r.isNotEmpty()) return r
        }
        if (q.isEmpty()) return emptyList()
        return run(mapOf("film_name" to q))
    }

    /**
     * Resolves a temporary download link for [result] via `POST /download`
     * (or downloads/extracts the ZIP for SubDL), saves it to the app's cache
     * directory, and returns the local file path.
     */
    suspend fun download(result: SubtitleSearchResult): String {
        if (result.source == SubtitleSource.SUB_DL) {
            val path = subDlFetcher.fetchSubDl(result.zipUrl.orEmpty(), name = result.name)
            if (path == null) {
                throw SubtitleSearchException(
                    if (subDlFetcher.lastDownloadStatus == 404) {
                        "That subtitle is no longer on SubDL. Try another one"
                    } else {
                        "Couldn't download that subtitle from SubDL"
                    },
                )
            }
            return path
        }

        val headers = osHeaders() // throws early if no key
        return withContext(Dispatchers.IO) {
            val link = try {
                val payload = JSONObject().put("file_id", result.fileId).toString()
                val reqBuilder = Request.Builder()
                    .url("$BASE_URL/download")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                val body = client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw SubtitleSearchException(httpMessage(resp.code, "download"))
                    }
                    resp.body?.string().orEmpty()
                }
                val url = JSONObject(body).optString("link", "")
                if (url.isEmpty()) {
                    throw SubtitleSearchException("No download link returned")
                }
                url
            } catch (e: SubtitleSearchException) {
                throw e
            } catch (e: IOException) {
                throw SubtitleSearchException(ioMessage(e, "download"))
            }

            try {
                val ext = result.format.orEmpty()
                    .ifEmpty { "srt" }
                    .replace(".", "")
                    .replace("/", "")
                    .replace("\\", "")
                    .ifEmpty { "srt" }
                val dir = resolveTempDir()
                val outFile = File(dir, "os_sub_${result.fileId}.$ext")
                val req = Request.Builder()
                    .url(link)
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw SubtitleSearchException(httpMessage(resp.code, "download"))
                    }
                    resp.body?.bytes()
                }
                if (body == null || body.isEmpty()) {
                    throw SubtitleSearchException("Downloaded subtitle was empty")
                }
                outFile.writeBytes(body)
                outFile.absolutePath
            } catch (e: SubtitleSearchException) {
                throw e
            } catch (e: IOException) {
                throw SubtitleSearchException(ioMessage(e, "download"))
            } catch (e: Exception) {
                throw SubtitleSearchException("Could not save subtitle: $e")
            }
        }
    }

    private fun resolveTempDir(): File {
        SubtitleSearchHooks.cacheDirProvider?.invoke()?.let { return it }
        context?.applicationContext?.cacheDir?.let { return it }
        return File(System.getProperty("java.io.tmpdir") ?: ".")
    }

    private fun httpMessage(code: Int, phase: String): String = when (code) {
        401, 403 -> "OpenSubtitles rejected the API key. Check it in Settings."
        406, 429 -> "OpenSubtitles download limit reached — try again later."
        else -> "Subtitle $phase failed ($code)."
    }

    private fun ioMessage(e: IOException, phase: String): String = when (e) {
        is SocketTimeoutException, is UnknownHostException ->
            "Network error — check your connection and try again."
        else -> "Subtitle $phase failed."
    }

    companion object {
        private const val BASE_URL = "https://api.opensubtitles.com/api/v1"
        private const val SUBDL_SEARCH_URL = "https://api.subdl.com/api/v1/subtitles"
        private const val USER_AGENT = "Zangetsu v1.0.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val NON_DIGITS = Regex("""\D""")

        /** Takes one hit from each source in turn so neither buries the other. */
        fun interleave(lists: List<List<SubtitleSearchResult>>): List<SubtitleSearchResult> {
            val out = mutableListOf<SubtitleSearchResult>()
            val longest = lists.maxOfOrNull { it.size } ?: 0
            for (i in 0 until longest) {
                for (l in lists) {
                    if (i < l.size) out.add(l[i])
                }
            }
            return out
        }

        /** IMDb id as OpenSubtitles wants it: digits only (no `tt`), or null. */
        fun imdbDigits(imdbId: String?): String? {
            val d = imdbId.orEmpty().replace(NON_DIGITS, "")
            return d.ifEmpty { null }
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }
}
