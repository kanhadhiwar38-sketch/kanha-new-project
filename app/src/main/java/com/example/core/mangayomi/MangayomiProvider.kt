/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mangayomi/mangayomi_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mangayomi

import com.example.core.mihon.MihonChannelBridge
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
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.provider.BaseProvider
import com.example.core.provider.ReadingProvider
import com.example.core.repository.MangayomiProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * Wraps an installed Mangayomi source as a [BaseProvider], [ReadingProvider],
 * and [MangayomiProviderBridge].
 */
class MangayomiProvider(
    private val manager: MangayomiManager,
    val installed: InstalledMangayomiSource,
) : BaseProvider, ReadingProvider, MangayomiProviderBridge {

    private val chapterNames = ConcurrentHashMap<String, String>()

    override val source: MangayomiSource
        get() = installed.source

    override val sourceId: String
        get() = source.key

    override val displayName: String
        get() = source.name

    val type: ProviderType
        get() = when (source.contentType) {
            MangayomiContentType.MANGA -> ProviderType.MANGA
            MangayomiContentType.VIDEO -> ProviderType.ANIME
            MangayomiContentType.NOVEL -> ProviderType.NOVEL
        }

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = source.name,
        lang = source.language,
        baseUrl = source.baseUrl.toString(),
        logo = source.iconUrl?.toString(),
        type = type,
        version = source.version.ifEmpty { null },
    )

    override suspend fun getHome(category: String): List<HomeSection>? = coroutineScope {
        var popularFailure: Throwable? = null
        val popJob = async {
            try {
                popular()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                popularFailure = e
                emptyList()
            }
        }
        val latestJob = async {
            try {
                latest()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        val items = popJob.await()
        val updates = latestJob.await()
        if (items.isEmpty() && updates.isEmpty() && popularFailure != null) {
            throw popularFailure!!
        }
        buildList {
            if (items.isNotEmpty()) {
                add(
                    HomeSection(
                        title = "Popular",
                        items = items,
                        more = BrowseMore(sourceId = sourceId, kind = "mg_popular"),
                    ),
                )
            }
            if (updates.isNotEmpty()) {
                add(
                    HomeSection(
                        title = "Latest",
                        items = updates,
                        more = BrowseMore(sourceId = sourceId, kind = "mg_latest"),
                    ),
                )
            }
        }
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> = manager.run(sourceId) { worker ->
        val result = worker.getPopular(page)
        result.list.mapNotNull { manga ->
            if (manga.link.isNullOrEmpty()) null
            else MangayomiMapping.item(source, manga, type)
        }
    }

    override suspend fun latest(page: Int): List<MediaItem> = manager.run(sourceId) { worker ->
        val result = worker.getLatestUpdates(page)
        result.list.mapNotNull { manga ->
            if (manga.link.isNullOrEmpty()) null
            else MangayomiMapping.item(source, manga, type)
        }
    }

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
    ): List<MediaItem> = manager.run(sourceId) { worker ->
        val filters: List<Any?> = if (filtersJson.isNullOrEmpty()) {
            emptyList()
        } else {
            val arr = JSONArray(filtersJson)
            List(arr.length()) { idx -> unwrapJson(arr.opt(idx)) }
        }
        val result = worker.search(query, page, filters)
        result.list.mapNotNull { manga ->
            if (manga.link.isNullOrEmpty()) null
            else MangayomiMapping.item(source, manga, type)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun getFilters(): List<Map<String, Any?>> = manager.run(sourceId) { worker ->
        worker.getFilterList().mapNotNull { item ->
            (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }
        }
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail =
        manager.run(sourceId) { worker ->
            val manga = worker.getDetail(url)
            val chapters = manga.chapters.orEmpty()
            val episodes = MangayomiMapping.episodes(source, chapters)
            rememberChapters(chapters)
            MangayomiMapping.detail(source, manga, type, url, episodes)
        }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> =
        manager.run(sourceId) { worker ->
            val manga = worker.getDetail(url)
            val chapters = manga.chapters.orEmpty()
            val episodes = MangayomiMapping.episodes(source, chapters)
            rememberChapters(chapters)
            episodes
        }

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> = manager.run(sourceId) { worker ->
        val videos = worker.getVideoList(episodeUrl)
        val headersByHost = cloudflareHeadersByHost(videos.map { it.url })
        val out = ArrayList<VideoSource>(videos.size)
        for (video in videos) {
            if (video.url.isEmpty()) continue
            val host = video.url.toHttpUrlOrNull()?.host
            val cfHeaders = if (host != null) headersByHost[host].orEmpty() else emptyMap()
            out.add(
                MangayomiMapping.video(
                    source = source,
                    video = video,
                    headers = mergeHeaders(video.headers, cfHeaders),
                ),
            )
        }
        out
    }

    override suspend fun getPages(chapterUrl: String): List<PageImage> =
        manager.run(sourceId) { worker ->
            val pages = worker.getPageList(chapterUrl)
            val mapped = pages.mapNotNull { page ->
                if (page.url.isEmpty()) null else MangayomiMapping.page(source, page)
            }
            val headersByHost = cloudflareHeadersByHost(mapped.map { it.url })
            mapped.map { page ->
                val host = page.url.toHttpUrlOrNull()?.host
                val cfHeaders = if (host != null) headersByHost[host].orEmpty() else emptyMap()
                PageImage(
                    url = page.url,
                    headers = mergeHeaders(page.headers, cfHeaders),
                )
            }
        }

    private suspend fun cloudflareHeadersByHost(
        urls: Iterable<String>,
    ): Map<String, Map<String, String>> = coroutineScope {
        if (!source.hasCloudflare) return@coroutineScope emptyMap()
        val urlsByHost = LinkedHashMap<String, String>()
        for (url in urls) {
            val httpUrl = url.toHttpUrlOrNull() ?: continue
            if (httpUrl.host.isEmpty()) continue
            urlsByHost.putIfAbsent(httpUrl.host, url)
        }
        urlsByHost.entries.map { (host, url) ->
            async { host to cloudflareHeaders(url) }
        }.awaitAll().toMap()
    }

    private suspend fun cloudflareHeaders(url: String): Map<String, String> {
        if (!source.hasCloudflare) return emptyMap()
        val httpUrl = url.toHttpUrlOrNull() ?: return emptyMap()
        if (httpUrl.host.isEmpty()) return emptyMap()
        return try {
            val result = MihonChannelBridge.bridge?.invokeStringMap(
                "imageCookie",
                mapOf("url" to url),
            ) ?: return emptyMap()
            if (result["Cookie"].isNullOrEmpty()) emptyMap() else result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun mergeHeaders(
        extensionHeaders: Map<String, String>?,
        cloudflareHeaders: Map<String, String>,
    ): Map<String, String>? {
        if (cloudflareHeaders.isEmpty()) return extensionHeaders
        val headers = LinkedHashMap<String, String>()
        if (extensionHeaders != null) headers.putAll(extensionHeaders)

        fun existingKey(name: String): String? =
            headers.keys.firstOrNull { it.equals(name, ignoreCase = true) }

        val cookieKey = existingKey("cookie")
        val existingCookie = if (cookieKey != null) headers.remove(cookieKey) else null
        val clearance = cloudflareHeaders["Cookie"] ?: ""
        headers["Cookie"] = if (existingCookie.isNullOrEmpty()) {
            clearance
        } else {
            "$clearance; $existingCookie"
        }
        if (existingKey("user-agent") == null) {
            val ua = cloudflareHeaders["User-Agent"]
            if (ua != null) headers["User-Agent"] = ua
        }
        return headers
    }

    override suspend fun getText(chapterUrl: String): ChapterText =
        manager.run(sourceId) { worker ->
            val html = worker.getHtmlContent(
                chapterNames[chapterUrl] ?: "",
                chapterUrl,
            )
            ChapterText(html = html)
        }

    private fun rememberChapters(chapters: List<MChapter>) {
        for (chapter in chapters) {
            val url = chapter.url
            if (!url.isNullOrEmpty()) {
                chapterNames[url] = chapter.name ?: ""
            }
        }
    }

    private fun unwrapJson(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> v.keys().asSequence().associateWith { k -> unwrapJson(v.opt(k)) }
        is JSONArray -> List(v.length()) { idx -> unwrapJson(v.opt(idx)) }
        else -> v
    }
}

object MangayomiMapping {

    private val NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")

    fun item(
        source: MangayomiSource,
        manga: MManga,
        type: ProviderType,
    ): MediaItem {
        val url = manga.link ?: ""
        return MediaItem(
            id = url,
            title = manga.name ?: "",
            cover = resolveNullable(source, manga.imageUrl),
            url = url,
            type = type,
            sourceId = source.key,
            genres = manga.genre.orEmpty(),
            status = status(manga.status),
        )
    }

    fun detail(
        source: MangayomiSource,
        manga: MManga,
        type: ProviderType,
        requestedUrl: String,
        episodes: List<Episode>,
    ): MediaDetail = MediaDetail(
        id = manga.link ?: requestedUrl,
        title = manga.name ?: "",
        cover = resolveNullable(source, manga.imageUrl),
        url = manga.link ?: requestedUrl,
        description = manga.description,
        status = status(manga.status) ?: MediaStatus.UNKNOWN,
        genres = manga.genre.orEmpty(),
        studios = buildList {
            val author = manga.author
            if (!author.isNullOrEmpty()) add(author)
            val artist = manga.artist
            if (!artist.isNullOrEmpty() && artist != author) add(artist)
        },
        episodes = episodes,
        type = type,
        sourceId = source.key,
    )

    fun episodes(
        source: MangayomiSource,
        chapters: List<MChapter>,
    ): List<Episode> {
        val episodes = ArrayList<Episode>()
        chapters.forEachIndexed { index, ch ->
            val chUrl = ch.url
            if (!chUrl.isNullOrEmpty()) {
                episodes.add(
                    Episode(
                        id = chUrl,
                        title = ch.name ?: "Chapter ${index + 1}",
                        number = number(ch.name),
                        url = chUrl,
                        date = uploadDate(ch.dateUpload),
                        thumbnail = resolveNullable(source, ch.thumbnailUrl),
                        filler = ch.isFiller ?: false,
                        scanlator = ch.scanlator,
                    ),
                )
            }
        }
        if (episodes.size < 2 || episodes.any { it.number == null }) return episodes
        return episodes.sortedBy { it.number!! }
    }

    private fun uploadDate(value: String?): String? {
        if (value == null) return null
        val timestamp = value.trim().toLongOrNull()
        if (timestamp == null || timestamp < 100_000_000L) return value
        val milliseconds = if (timestamp < 100_000_000_000L) timestamp * 1000L else timestamp
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            fmt.format(Date(milliseconds))
        } catch (_: Throwable) {
            value
        }
    }

    fun page(source: MangayomiSource, page: MPage): PageImage =
        PageImage(url = resolve(source, page.url), headers = page.headers)

    fun video(
        source: MangayomiSource,
        video: MVideo,
        headers: Map<String, String>? = null,
    ): VideoSource {
        val url = video.url
        return VideoSource(
            url = url,
            quality = video.quality.ifEmpty { null },
            label = video.quality.ifEmpty { null },
            container = container(url),
            headers = headers ?: video.headers,
            subtitles = video.subtitles.orEmpty().mapNotNull { track ->
                val f = track.file
                if (f.isNullOrEmpty()) null
                else Subtitle(
                    url = resolve(source, f),
                    lang = track.label ?: "",
                    label = track.label,
                    format = extension(f),
                )
            },
        )
    }

    private fun resolve(source: MangayomiSource, value: String): String {
        if (value.isEmpty()) return value
        return try {
            val uri = URI(value)
            if (uri.isAbsolute) value else source.baseUrl.resolve(uri).toString()
        } catch (_: Throwable) {
            value
        }
    }

    private fun resolveNullable(source: MangayomiSource, value: String?): String? =
        if (value.isNullOrEmpty()) null else resolve(source, value)

    private fun status(status: MStatus?): MediaStatus? = when (status) {
        MStatus.ONGOING -> MediaStatus.ONGOING
        MStatus.COMPLETED, MStatus.PUBLISHING_FINISHED -> MediaStatus.COMPLETED
        MStatus.CANCELED -> MediaStatus.CANCELLED
        MStatus.ON_HIATUS -> MediaStatus.HIATUS
        MStatus.UNKNOWN, null -> null
    }

    private fun number(name: String?): Double? =
        NUMBER_REGEX.find(name ?: "")?.value?.toDoubleOrNull()

    private fun container(url: String): SourceContainer {
        val lowerTrim = url.trim().lowercase(Locale.ROOT)
        if (lowerTrim.startsWith("magnet:") || lowerTrim.endsWith(".torrent")) {
            return SourceContainer.TORRENT
        }
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase(Locale.ROOT) ?: lowerTrim
        return when {
            path.endsWith(".m3u8") -> SourceContainer.HLS
            path.endsWith(".mp4") -> SourceContainer.MP4
            path.endsWith(".torrent") -> SourceContainer.TORRENT
            else -> SourceContainer.UNKNOWN
        }
    }

    private fun extension(url: String): String? {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: url
        val dot = path.lastIndexOf('.')
        return if (dot < 0) null else path.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
