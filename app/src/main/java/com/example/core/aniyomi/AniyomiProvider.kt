/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import com.example.core.error.CloudflareRequiredException
import com.example.core.logging.AppLogger
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.VideoSource
import com.example.core.provider.AniyomiProviderMetaRef
import com.example.core.provider.BaseProvider
import com.example.core.repository.AniyomiProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/** Native exception thrown by the Aniyomi extension bridge when Cloudflare blocks a call. */
class AniyomiBridgePlatformException(
    val code: String,
    override val message: String?,
) : Exception(message ?: code)

/** Native Kotlin contract backing `zangetsu/aniyomi` runtime calls. */
interface AniyomiNativeBridge {
    suspend fun invokeString(method: String, args: Map<String, Any?>): String?
    suspend fun invokeVoid(method: String, args: Map<String, Any?>) {}
    suspend fun invokeBool(method: String, args: Map<String, Any?>): Boolean? = null
    suspend fun invokeList(method: String, args: Map<String, Any?>): List<Any?>? = null
}

/** Global native bridge registry wired during Android bootstrap. */
object AniyomiChannelBridge {
    @Volatile
    var bridge: AniyomiNativeBridge? = null
}

/**
 * A single Aniyomi anime source wrapped as a [BaseProvider], [AniyomiProviderBridge],
 * and [AniyomiProviderMetaRef].
 */
class AniyomiProvider(
    override val info: AniyomiSourceInfo,
) : BaseProvider, AniyomiProviderBridge, AniyomiProviderMetaRef {

    override val sourceId: String
        get() = "ani:${info.id}"

    override val displayName: String
        get() = info.name

    override val pkg: String
        get() = info.pkg

    val version: String
        get() = info.version

    override val versionCode: Int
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
        type = ProviderType.ANIME,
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
                        more = BrowseMore(sourceId = sourceId, kind = "ani_popular"),
                    ),
                )
            }
            if (latestItems.isNotEmpty()) {
                add(
                    HomeSection(
                        title = "Latest",
                        items = latestItems,
                        more = BrowseMore(sourceId = sourceId, kind = "ani_latest"),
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
    ): List<MediaItem> = invokeAnimeList(
        method = "getPopular",
        args = mapOf("sourceId" to info.id, "page" to page),
        surfaceCloudflare = true,
    )

    override suspend fun latest(page: Int): List<MediaItem> = fetchLatest(page = page)

    private suspend fun fetchLatest(page: Int = 1): List<MediaItem> = invokeAnimeList(
        method = "getLatest",
        args = mapOf("sourceId" to info.id, "page" to page),
        surfaceCloudflare = true,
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
        return invokeAnimeList("search", args)
    }

    override suspend fun getFilters(): List<AniyomiFilter> {
        val raw = safeInvoke("getFilterList", mapOf("sourceId" to info.id))
        if (raw.isNullOrEmpty()) return emptyList()
        return AniyomiFilters.parse(raw)
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail = coroutineScope {
        val fallback = MediaDetail(
            id = url,
            title = "",
            url = url,
            type = ProviderType.ANIME,
            sourceId = sourceId,
        )
        val detailJob = async {
            safeInvoke("getDetails", mapOf("sourceId" to info.id, "url" to url))
        }
        val episodesJob = async {
            safeInvoke("getEpisodes", mapOf("sourceId" to info.id, "url" to url))
        }
        val detailRaw = detailJob.await()
        val episodes = parseEpisodeList(episodesJob.await())
        if (detailRaw.isNullOrEmpty()) {
            return@coroutineScope fallback.copy(episodes = episodes)
        }
        try {
            val j = jsonObjectToMap(JSONObject(detailRaw))
            mediaDetailFromSAnime(
                j = j,
                episodes = episodes,
                sourceId = sourceId,
                headers = coverHeaders,
            )
        } catch (e: Throwable) {
            AppLogger.instance.log("[aniyomi] getDetail parse failed for $url: $e", level = "E")
            fallback.copy(episodes = episodes)
        }
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        val raw = safeInvoke("getEpisodes", mapOf("sourceId" to info.id, "url" to url))
        return parseEpisodeList(raw)
    }

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> {
        val raw = safeInvoke("getVideoList", mapOf("sourceId" to info.id, "url" to episodeUrl))
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val maps = ArrayList<Map<String, Any?>>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                maps.add(jsonObjectToMap(obj))
            }
            val fallback = fallbackAudioKind(maps.map { it["videoTitle"] as? String })
            maps.map { videoSourceFromVideo(it, fallbackKind = fallback) }
                .filter { it.url.isNotEmpty() }
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[aniyomi] getVideoList parse failed for $episodeUrl: $e",
                level = "E",
            )
            emptyList()
        }
    }

    suspend fun getEpisodeUpdate(
        url: String,
        fetchDetails: Boolean = true,
        fetchEpisodes: Boolean = true,
    ): List<Episode> {
        val raw = safeInvoke(
            "getAnimeEpisodeUpdate",
            mapOf(
                "sourceId" to info.id,
                "url" to url,
                "fetchDetails" to fetchDetails,
                "fetchEpisodes" to fetchEpisodes,
            ),
        )
        return parseEpisodeList(raw)
    }

    suspend fun getSeasonUpdate(
        url: String,
        fetchDetails: Boolean = true,
        fetchSeasons: Boolean = true,
    ): List<MediaItem> = invokeAnimeList(
        "getAnimeSeasonUpdate",
        mapOf(
            "sourceId" to info.id,
            "url" to url,
            "fetchDetails" to fetchDetails,
            "fetchSeasons" to fetchSeasons,
        ),
    )

    private suspend fun safeInvoke(
        method: String,
        args: Map<String, Any?>,
        surfaceCloudflare: Boolean = false,
    ): String? {
        val nativeBridge = AniyomiChannelBridge.bridge ?: return null
        return try {
            nativeBridge.invokeString(method, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AniyomiBridgePlatformException) {
            if (surfaceCloudflare && e.code == "CLOUDFLARE") {
                val msg = e.message
                throw CloudflareRequiredException(if (!msg.isNullOrEmpty()) msg else info.baseUrl)
            }
            AppLogger.instance.log("[aniyomi] $method(sourceId=${info.id}) failed: $e", level = "W")
            null
        } catch (e: Throwable) {
            AppLogger.instance.log("[aniyomi] $method(sourceId=${info.id}) failed: $e", level = "W")
            null
        }
    }

    private suspend fun invokeAnimeList(
        method: String,
        args: Map<String, Any?>,
        surfaceCloudflare: Boolean = false,
    ): List<MediaItem> {
        val raw = safeInvoke(method, args, surfaceCloudflare = surfaceCloudflare)
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<MediaItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    mediaItemFromSAnime(
                        j = jsonObjectToMap(obj),
                        sourceId = sourceId,
                        headers = coverHeaders,
                    ),
                )
            }
            out
        } catch (e: Throwable) {
            AppLogger.instance.log("[aniyomi] $method parse failed: $e", level = "E")
            emptyList()
        }
    }

    private fun parseEpisodeList(raw: String?): List<Episode> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val eps = ArrayList<Episode>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                eps.add(episodeFromSEpisode(jsonObjectToMap(obj)))
            }
            sortEpisodesAscending(eps)
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

/** Normalizes newest-first Aniyomi episode lists to chronological (1 -> N) order. */
fun sortEpisodesAscending(eps: List<Episode>): List<Episode> {
    if (eps.size < 2) return eps
    if (eps.all { it.number != null }) {
        return eps.sortedBy { it.number!! }
    }
    return eps.reversed()
}

internal fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
    val map = LinkedHashMap<String, Any?>(obj.length())
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = unwrapJsonValue(obj.opt(k))
    }
    return map
}

internal fun jsonArrayToList(arr: JSONArray): List<Any?> =
    List(arr.length()) { idx -> unwrapJsonValue(arr.opt(idx)) }

private fun unwrapJsonValue(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjectToMap(v)
    is JSONArray -> jsonArrayToList(v)
    else -> v
}
