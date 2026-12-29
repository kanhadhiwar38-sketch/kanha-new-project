/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/lnreader_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

import com.example.core.logging.AppLogger
import com.example.core.models.BrowseMore
import com.example.core.models.ChapterText
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.PageImage
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.VideoSource
import com.example.core.models.scanlatorLabel
import com.example.core.provider.BaseProvider
import com.example.core.provider.ReadingProvider
import com.example.core.repository.LnReaderProviderBridge
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.util.Locale

/**
 * A single LNReader plugin wrapped as a [BaseProvider], [ReadingProvider],
 * and [LnReaderProviderBridge]. Lazy until the first data call touches it.
 */
class LnReaderProvider(
    private val manager: LnReaderManager,
    val meta: LnReaderPluginMeta,
) : BaseProvider, ReadingProvider, LnReaderProviderBridge {

    override val sourceId: String
        get() = "lnr:${meta.id}"

    override val displayName: String
        get() = meta.name

    override val site: String
        get() = meta.site

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = meta.name,
        lang = meta.lang.ifEmpty { "en" },
        baseUrl = meta.site,
        type = ProviderType.NOVEL,
        version = meta.version.ifEmpty { null },
    )

    override suspend fun getHome(category: String): List<HomeSection>? {
        val items = popular()
        return if (items.isEmpty()) {
            null
        } else {
            listOf(
                HomeSection(
                    title = "Popular",
                    items = items,
                    more = BrowseMore(sourceId = sourceId, kind = "lnr_popular"),
                ),
            )
        }
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> {
        manager.ensureLoaded(meta.id)
        val filters = manager.filtersFor(meta.id)
        return fetchNovelList(
            "popularNovels",
            listOf(
                page,
                mapOf("showLatestNovels" to false, "filters" to filters),
            ),
        )
    }

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> {
        manager.ensureLoaded(meta.id)
        return fetchNovelList("searchNovels", listOf(query, page))
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail {
        val fallback = MediaDetail(
            id = url,
            title = "",
            url = url,
            type = ProviderType.NOVEL,
            sourceId = sourceId,
        )
        manager.ensureLoaded(meta.id)
        val raw = safeCall("parseNovel", listOf(url)) as? Map<*, *> ?: return fallback
        @Suppress("UNCHECKED_CAST")
        val j = raw as Map<String, Any?>
        val rawGenres = (j["genres"] as? List<*>)?.map { it.toString() } ?: emptyList()
        val author = j["author"] as? String
        return MediaDetail(
            id = url,
            title = j["name"] as? String ?: "",
            cover = resolve(j["cover"] as? String),
            url = url,
            description = j["summary"] as? String,
            status = statusFromString(j["status"] as? String),
            genres = rawGenres,
            studios = if (!author.isNullOrEmpty()) listOf(author) else emptyList(),
            episodes = chaptersFromNovel(j),
            type = ProviderType.NOVEL,
            sourceId = sourceId,
        )
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        manager.ensureLoaded(meta.id)
        val raw = safeCall("parseNovel", listOf(url)) as? Map<*, *> ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        return chaptersFromNovel(raw as Map<String, Any?>)
    }

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> = emptyList()

    override suspend fun getPages(chapterUrl: String): List<PageImage> {
        throw UnsupportedOperationException(
            "LnReaderProvider is novel-only; it has no page images ($chapterUrl).",
        )
    }

    override suspend fun getText(chapterUrl: String): ChapterText {
        manager.ensureLoaded(meta.id)
        val raw = safeCall("parseChapter", listOf(chapterUrl))
        if (raw !is String) {
            throw IllegalStateException("Could not load this chapter from ${meta.name}.")
        }
        return ChapterText(html = raw)
    }

    private suspend fun safeCall(method: String, args: List<Any?>): Any? = try {
        manager.callPlugin(meta.id, method, args)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log("[lnreader] $method(${meta.id}) failed: $e", level = "W")
        null
    }

    private suspend fun fetchNovelList(
        method: String,
        args: List<Any?>,
    ): List<MediaItem> {
        val raw = safeCall(method, args)
        if (raw !is List<*>) return emptyList()
        val out = ArrayList<MediaItem>(raw.size)
        for (entry in raw) {
            if (entry is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                out.add(mediaItemFromNovel(entry as Map<String, Any?>))
            }
        }
        return out
    }

    private fun mediaItemFromNovel(j: Map<String, Any?>): MediaItem {
        val path = j["path"] as? String ?: ""
        return MediaItem(
            id = path,
            title = j["name"] as? String ?: "",
            cover = resolve(j["cover"] as? String),
            url = path,
            type = ProviderType.NOVEL,
            sourceId = sourceId,
        )
    }

    private fun chaptersFromNovel(j: Map<String, Any?>): List<Episode> {
        val chaptersRaw = j["chapters"] as? List<*> ?: return emptyList()
        val out = ArrayList<Episode>(chaptersRaw.size)
        chaptersRaw.forEachIndexed { idx, entry ->
            if (entry is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                out.add(episodeFromChapter(entry as Map<String, Any?>, idx))
            }
        }
        return out
    }

    private fun episodeFromChapter(j: Map<String, Any?>, index: Int): Episode {
        val path = j["path"] as? String ?: ""
        val chapterNumber = (j["chapterNumber"] as? Number)?.toDouble()
        val releaseTime = j["releaseTime"]
        val scanlator = scanlatorLabel(j["scanlator"] as? String)
        return Episode(
            id = path.ifEmpty { "ch-$index" },
            title = j["name"] as? String ?: "",
            number = chapterNumber ?: (index + 1).toDouble(),
            url = path,
            date = if (releaseTime is String && releaseTime.isNotEmpty()) releaseTime else null,
            scanlator = scanlator,
        )
    }

    private fun resolve(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        if (site.isEmpty()) return path
        return try {
            URI(site).resolve(path).toString()
        } catch (_: Throwable) {
            path
        }
    }
}

private fun statusFromString(s: String?): MediaStatus = when (s?.lowercase(Locale.ROOT)?.trim()) {
    "ongoing" -> MediaStatus.ONGOING
    "completed", "publishing finished" -> MediaStatus.COMPLETED
    "on hiatus", "hiatus" -> MediaStatus.HIATUS
    "cancelled", "canceled" -> MediaStatus.CANCELLED
    else -> MediaStatus.UNKNOWN
}
