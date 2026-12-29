/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import com.example.core.error.CloudflareRequiredException
import com.example.core.error.ProviderException
import com.example.core.logging.AppLogger
import com.example.core.models.BrowseMore
import com.example.core.models.ChapterText
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.PageImage
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.VideoSource
import com.example.core.provider.BaseProvider
import com.example.core.provider.ReadingProvider
import com.example.core.repository.MihonProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Native exception thrown by the Mihon bridge when Cloudflare blocks a call. */
class MihonBridgePlatformException(
    val code: String,
    override val message: String?,
) : Exception(message ?: code)

/** Native Kotlin contract backing `zangetsu/mihon` runtime calls. */
interface MihonNativeBridge {
    suspend fun invokeString(method: String, args: Map<String, Any?>): String?
    suspend fun invokeVoid(method: String, args: Map<String, Any?>) {}
    suspend fun invokeBool(method: String, args: Map<String, Any?>): Boolean? = null
    suspend fun invokeList(method: String, args: Map<String, Any?>): List<Any?>? = null
    suspend fun invokeStringMap(method: String, args: Map<String, Any?>): Map<String, String>? = null
}

/** Global native bridge registry wired during Android bootstrap. */
object MihonChannelBridge {
    @Volatile
    var bridge: MihonNativeBridge? = null
}

/**
 * Evicts the native OkHttp response cache shared by Mihon and Aniyomi so
 * manual refresh re-fetches from the source. Best-effort.
 */
suspend fun clearMihonHttpCache() {
    try {
        MihonChannelBridge.bridge?.invokeString("clearHttpCache", emptyMap())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        // No bridge or nothing loaded — nothing to clear.
    }
}

/**
 * A single Mihon manga source wrapped as a [BaseProvider], [ReadingProvider],
 * and [MihonProviderBridge].
 */
class MihonProvider(
    override val info: MihonSourceInfo,
) : BaseProvider, ReadingProvider, MihonProviderBridge {

    override val sourceId: String
        get() = "mihon:${info.id}"

    override val displayName: String
        get() = info.name

    val pkg: String
        get() = info.pkg

    val version: String
        get() = info.version

    val versionCode: Int
        get() = info.versionCode

    private val coverHeaders: Map<String, String>?
        get() {
            val h = LinkedHashMap<String, String>(info.headers)
            val hasReferer = h.keys.any { it.equals("referer", ignoreCase = true) }
            if (!hasReferer && info.baseUrl.isNotEmpty()) {
                h["Referer"] = info.baseUrl
            }
            return h.ifEmpty { null }
        }

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = info.name,
        lang = info.lang,
        baseUrl = info.baseUrl,
        type = ProviderType.MANGA,
    )

    override suspend fun getHome(category: String): List<HomeSection>? = coroutineScope {
        val popJob = async { popular() }
        val latJob = async { fetchLatest() }
        val popularItems = popJob.await()
        val latestItems = latJob.await()
        val sections = buildList {
            if (popularItems.isNotEmpty()) {
                add(
                    HomeSection(
                        title = "Popular",
                        items = popularItems,
                        more = BrowseMore(sourceId = sourceId, kind = "mihon_popular"),
                    ),
                )
            }
            if (latestItems.isNotEmpty()) {
                add(
                    HomeSection(
                        title = "Latest",
                        items = latestItems,
                        more = BrowseMore(sourceId = sourceId, kind = "mihon_latest"),
                    ),
                )
            }
        }
        sections.ifEmpty { null }
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> = invokeMangaList(
        method = "getPopular",
        args = mapOf("sourceId" to info.id, "page" to page),
    )

    override suspend fun latest(page: Int): List<MediaItem> = fetchLatest(page = page)

    private suspend fun fetchLatest(page: Int = 1): List<MediaItem> = invokeMangaList(
        method = "getLatest",
        args = mapOf("sourceId" to info.id, "page" to page),
    )

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> = search(query, page, category, filtersJson = null)

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
        filtersJson: String?,
    ): List<MediaItem> {
        val args = linkedMapOf<String, Any?>(
            "sourceId" to info.id,
            "query" to query,
            "page" to page,
        )
        if (!filtersJson.isNullOrEmpty()) {
            args["filters"] = filtersJson
        }
        return invokeMangaList("search", args)
    }

    override suspend fun getFilters(): List<MihonFilter> {
        val raw = safeInvoke("getFilterList", mapOf("sourceId" to info.id))
        if (raw.isNullOrEmpty()) return emptyList()
        return MihonFilters.parse(raw)
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail = coroutineScope {
        val fallback = MediaDetail(
            id = url,
            title = "",
            url = url,
            type = ProviderType.MANGA,
            sourceId = sourceId,
        )
        val detailJob = async {
            safeInvoke("getDetails", mapOf("sourceId" to info.id, "url" to url))
        }
        val chaptersJob = async {
            safeInvoke("getChapters", mapOf("sourceId" to info.id, "url" to url))
        }
        val detailRaw = detailJob.await()
        val chapters = parseChapterList(chaptersJob.await())
        if (detailRaw.isNullOrEmpty()) {
            return@coroutineScope fallback.copy(episodes = chapters)
        }
        try {
            val j = jsonObjToMap(JSONObject(detailRaw))
            mediaDetailFromSManga(
                j = j,
                chapters = chapters,
                sourceId = sourceId,
                headers = coverHeaders,
            )
        } catch (e: Throwable) {
            AppLogger.instance.log("[mihon] getDetail parse failed for $url: $e", level = "E")
            fallback.copy(episodes = chapters)
        }
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        val raw = safeInvoke("getChapters", mapOf("sourceId" to info.id, "url" to url))
        return parseChapterList(raw)
    }

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> = emptyList()

    override suspend fun getPages(chapterUrl: String): List<PageImage> {
        val raw = safeInvoke("getPages", mapOf("sourceId" to info.id, "url" to chapterUrl))
            ?: throw ProviderException("getPages failed for $chapterUrl")
        if (raw.isEmpty()) return emptyList()
        val pages = try {
            val decoded = JSONTokener(raw).nextValue()
            pagesFromJson(if (decoded is JSONArray) jsonArrToList(decoded) else null)
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[mihon] getPages parse failed for $chapterUrl: $e",
                level = "E",
            )
            throw ProviderException("getPages returned unreadable data: $e")
        }
        if (pages.isEmpty()) return pages

        return try {
            val cookieHeaders = imageCookieHeaders(pages.first().url)
            if (cookieHeaders.isEmpty()) {
                pages
            } else {
                pages.map { p ->
                    val merged = LinkedHashMap<String, String>()
                    p.headers?.let { merged.putAll(it) }
                    merged.putAll(cookieHeaders)
                    PageImage(url = p.url, headers = merged)
                }
            }
        } catch (e: Throwable) {
            AppLogger.instance.log("[mihon] cookie headers failed for $chapterUrl: $e", level = "W")
            pages
        }
    }

    private suspend fun imageCookieHeaders(url: String): Map<String, String> = try {
        MihonChannelBridge.bridge?.invokeStringMap(
            "imageCookie",
            mapOf("url" to url),
        ) ?: emptyMap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyMap()
    }

    override suspend fun getText(chapterUrl: String): ChapterText {
        throw UnsupportedOperationException(
            "MihonProvider is manga-only; it has no text chapters ($chapterUrl).",
        )
    }

    private suspend fun safeInvoke(
        method: String,
        args: Map<String, Any?>,
        surfaceCloudflare: Boolean = false,
    ): String? {
        val nativeBridge = MihonChannelBridge.bridge ?: return null
        return try {
            nativeBridge.invokeString(method, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MihonBridgePlatformException) {
            if (surfaceCloudflare && e.code == "CLOUDFLARE") {
                val msg = e.message
                throw CloudflareRequiredException(if (!msg.isNullOrEmpty()) msg else info.baseUrl)
            }
            AppLogger.instance.log("[mihon] $method(sourceId=${info.id}) failed: $e", level = "W")
            null
        } catch (e: Throwable) {
            AppLogger.instance.log("[mihon] $method(sourceId=${info.id}) failed: $e", level = "W")
            null
        }
    }

    private suspend fun invokeMangaList(
        method: String,
        args: Map<String, Any?>,
    ): List<MediaItem> {
        val raw = safeInvoke(method, args, surfaceCloudflare = true)
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<MediaItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    mediaItemFromSManga(
                        j = jsonObjToMap(obj),
                        sourceId = sourceId,
                        headers = coverHeaders,
                    ),
                )
            }
            out
        } catch (e: Throwable) {
            AppLogger.instance.log("[mihon] $method parse failed: $e", level = "E")
            emptyList()
        }
    }

    private fun parseChapterList(raw: String?): List<Episode> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val chapters = ArrayList<Episode>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                chapters.add(episodeFromSChapter(jsonObjToMap(obj)))
            }
            sortChaptersAscending(chapters)
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

/** Normalizes newest-first Mihon chapter lists to chronological (1 -> N) order. */
fun sortChaptersAscending(chapters: List<Episode>): List<Episode> {
    if (chapters.size < 2) return chapters
    if (chapters.all { it.number != null }) {
        return chapters.sortedBy { it.number!! }
    }
    return chapters.reversed()
}

internal fun jsonObjToMap(obj: JSONObject): Map<String, Any?> {
    val map = LinkedHashMap<String, Any?>(obj.length())
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = unwrapMihonJson(obj.opt(k))
    }
    return map
}

internal fun jsonArrToList(arr: JSONArray): List<Any?> =
    List(arr.length()) { idx -> unwrapMihonJson(arr.opt(idx)) }

private fun unwrapMihonJson(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjToMap(v)
    is JSONArray -> jsonArrToList(v)
    else -> v
}
