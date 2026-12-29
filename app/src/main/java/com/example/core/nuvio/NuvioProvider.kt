/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.models.seasonEpisodeOf
import com.example.core.provider.BaseProvider
import com.example.core.repository.BaseProviderBridge
import com.example.core.repository.NuvioProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import java.net.URI
import java.util.Locale

private data class ScraperSuccess(
    val elapsedMs: Long,
    val atMs: Long,
)

class NuvioProvider(
    private val manager: NuvioManager,
    private val runtime: NuvioRuntime,
    private val tvEpisodes: suspend (tmdbId: String) -> List<Episode>,
    private val tmdbApiKey: (() -> String?)? = null,
    private val animeLookup: NuvioAnimeLookup? = null,
    override val sourceId: String = K_NUVIO_SOURCE_ID,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : BaseProvider, NuvioProviderBridge {

    private val lock = Any()
    private val recentSuccess = LinkedHashMap<String, ScraperSuccess>()

    override fun forSource(sourceId: String): BaseProviderBridge {
        val target = if (sourceId == this.sourceId) {
            this
        } else {
            NuvioProvider(
                manager = manager,
                runtime = runtime,
                tvEpisodes = tvEpisodes,
                tmdbApiKey = tmdbApiKey,
                animeLookup = animeLookup,
                sourceId = sourceId,
                clockMs = clockMs,
            )
        }
        return NuvioProviderBridgeAdapter(target)
    }

    override val displayName: String
        get() = "Nuvio Plugins"

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = displayName,
        lang = "",
        baseUrl = "",
        type = ProviderType.MOVIE,
    )

    override suspend fun getHome(category: String): List<HomeSection>? = null

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> = emptyList()

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> = emptyList()

    override suspend fun getDetail(url: String, category: String): MediaDetail {
        if (url.startsWith(ANIME_PREFIX)) {
            val id = url.substring(ANIME_PREFIX.length)
            if (isNuvioAnimeId(id)) {
                return MediaDetail(
                    id = id,
                    title = "",
                    url = url,
                    type = ProviderType.ANIME,
                    sourceId = sourceId,
                    episodes = getEpisodes(url, category = category),
                )
            }
        }
        // A pinned movie or show: the catalogue owns the title and artwork, so
        // hand back just the episode list and let Detail merge it in.
        val query = parseRef(url)
        if (query != null && query.episode == null) {
            return MediaDetail(
                id = query.tmdbId,
                title = "",
                url = url,
                type = ProviderType.MOVIE,
                sourceId = sourceId,
                episodes = getEpisodes(url, category = category),
            )
        }
        throw UnsupportedOperationException("Nuvio uses catalogue metadata.")
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        if (url.startsWith(ANIME_PREFIX)) {
            return animeEpisodes(url.substring(ANIME_PREFIX.length))
        }
        val query = parseRef(url)
        if (query == null || query.episode != null) return emptyList()
        val id = query.tmdbId
        if (query.mediaType == "movie") {
            return listOf(Episode(id = id, title = "", number = 1.0, url = movieRef(id)))
        }
        val episodes = tvEpisodes(id)
        val out = ArrayList<Episode>(episodes.size)
        for (ep in episodes) {
            val withinSeason = seasonEpisodeOf(episodes, ep) ?: continue
            val s = ep.season ?: continue
            out.add(
                Episode(
                    id = ep.id,
                    title = ep.title,
                    number = ep.number,
                    url = episodeRef(id, s, withinSeason),
                    date = ep.date,
                    thumbnail = ep.thumbnail,
                    filler = ep.filler,
                    season = ep.season,
                    description = ep.description,
                    metaTitle = ep.metaTitle,
                    scanlator = ep.scanlator,
                    rating = ep.rating,
                    runtimeMinutes = ep.runtimeMinutes,
                    unavailable = ep.unavailable,
                ),
            )
        }
        return out
    }

    private suspend fun animeEpisodes(id: String): List<Episode> {
        val lookup = animeLookup ?: return emptyList()
        val data = loadNuvioAnimeMapping(id, lookup)
        val movie = parseNuvioAnimeMapping(data, flatEpisode = null)
        if (movie != null) return getEpisodes(movieRef(movie.tmdbId))
        if (data !is Map<*, *>) return emptyList()
        val episodes = data["episodes"] as? Map<*, *> ?: return emptyList()
        var last = 0
        for (rawKey in episodes.keys) {
            val number = rawKey?.toString()?.toIntOrNull()
            if (number != null &&
                number > last &&
                number <= 10_000 &&
                parseNuvioAnimeMapping(data, flatEpisode = number) != null
            ) {
                last = number
            }
        }
        return List(last) { index ->
            val number = index + 1
            val query = parseNuvioAnimeMapping(data, flatEpisode = number)
            Episode(
                id = number.toString(),
                title = "Episode $number",
                number = number.toDouble(),
                url = if (query == null) {
                    ""
                } else {
                    episodeRef(query.tmdbId, query.season!!, query.episode!!)
                },
                unavailable = if (query == null) "No Nuvio episode mapping" else null,
            )
        }
    }

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> = coroutineScope {
        val query = parseRef(episodeUrl)
        if (query == null || (query.mediaType == "tv" && query.episode == null)) {
            return@coroutineScope emptyList()
        }
        val scrapers = orderScrapers(manager.targetScrapersFor(query.mediaType, sourceId))
        if (scrapers.isEmpty()) return@coroutineScope emptyList()
        val cancel = if (fast) NuvioCancelToken() else null
        val winner = CompletableDeferred<List<VideoSource>>()
        val allJob = async {
            scrapers.map { scraper ->
                async {
                    val links = scrape(scraper, query, cancel)
                    if (fast && links.isNotEmpty() && !winner.isCompleted) {
                        winner.complete(links)
                        cancel?.cancel()
                    }
                    links
                }
            }.awaitAll().flatten()
        }
        if (fast) {
            val first = select<List<VideoSource>> {
                winner.onAwait { it }
                allJob.onAwait { it }
            }
            dedupe(first)
        } else {
            dedupe(allJob.await())
        }
    }

    suspend fun getLinkSheetSources(
        query: NuvioQuery,
        cancel: NuvioCancelToken,
        target: String? = null,
    ): List<VideoSource> = coroutineScope {
        val scrapers = orderScrapers(manager.targetScrapersFor(query.mediaType, target ?: sourceId))
        val groups = scrapers.map { scraper ->
            async {
                try {
                    scrape(scraper, query, cancel, reportFailure = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }.awaitAll()
        if (cancel.isCancelled) return@coroutineScope emptyList()
        val links = dedupe(groups.filterNotNull().flatten())
        if (links.isEmpty() && groups.any { it == null }) {
            throw IllegalStateException("Plugin scrape failed")
        }
        links
    }

    /**
     * Scrapers that delivered recently go first, fastest first; the rest keep
     * manifest order. Entries expire after ten minutes and the map is bounded.
     */
    fun orderScrapers(scrapers: List<NuvioScraper>): List<NuvioScraper> {
        val cutoff = clockMs() - RECENT_SUCCESS_TTL_MS
        val snapshot = synchronized(lock) {
            recentSuccess.entries.removeAll { it.value.atMs < cutoff }
            HashMap(recentSuccess)
        }
        val firstIndex = scrapers.withIndex().associate { (i, s) -> s.uid to i }
        return scrapers.sortedWith { a, b ->
            val x = snapshot[a.uid]
            val y = snapshot[b.uid]
            when {
                x != null && y == null -> -1
                x == null && y != null -> 1
                x != null && y != null -> {
                    val cmp = x.elapsedMs.compareTo(y.elapsedMs)
                    if (cmp != 0) cmp else firstIndex.getValue(a.uid).compareTo(firstIndex.getValue(b.uid))
                }
                else -> firstIndex.getValue(a.uid).compareTo(firstIndex.getValue(b.uid))
            }
        }
    }

    private fun recordSuccess(uid: String, elapsedMs: Long) {
        synchronized(lock) {
            recentSuccess.remove(uid)
            recentSuccess[uid] = ScraperSuccess(elapsedMs = elapsedMs, atMs = clockMs())
            while (recentSuccess.size > 128) {
                val oldest = recentSuccess.keys.firstOrNull() ?: break
                recentSuccess.remove(oldest)
            }
        }
    }

    private suspend fun scrape(
        scraper: NuvioScraper,
        query: NuvioQuery,
        cancel: NuvioCancelToken?,
        reportFailure: Boolean = false,
    ): List<VideoSource> {
        return try {
            val code = manager.scriptOf(scraper.uid)
            if (cancel?.isCancelled == true) return emptyList()
            if (code == null) throw IllegalStateException("Plugin script unavailable")
            val started = clockMs()
            val streams = if (reportFailure) {
                runtime.runForLinkSheet(
                    code = code,
                    scraperUid = scraper.uid,
                    query = query,
                    declaredTypes = scraper.supportedTypes,
                    settings = manager.settingsOf(scraper.uid),
                    tmdbApiKey = tmdbApiKey?.invoke(),
                    cancel = cancel,
                )
            } else {
                runtime.run(
                    code = code,
                    scraperUid = scraper.uid,
                    query = query,
                    declaredTypes = scraper.supportedTypes,
                    settings = manager.settingsOf(scraper.uid),
                    tmdbApiKey = tmdbApiKey?.invoke(),
                    cancel = cancel,
                )
            }
            if (streams == null) throw IllegalStateException("Plugin scrape failed")
            if (streams.isNotEmpty()) {
                recordSuccess(scraper.uid, (clockMs() - started).coerceAtLeast(0L))
            }
            streams.map { nuvioToVideoSource(it, scraperName = scraper.name) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (reportFailure) throw t
            emptyList()
        }
    }

    private fun dedupe(links: List<VideoSource>): List<VideoSource> {
        val byUrl = HashMap<String, MutableList<VideoSource>>()
        val result = ArrayList<VideoSource>(links.size)
        for (link in links) {
            val matches = byUrl.getOrPut(link.url) { ArrayList() }
            if (matches.any { it.headers == link.headers }) continue
            matches.add(link)
            result.add(link)
        }
        return result
    }

    companion object {
        private const val ANIME_PREFIX = "nuvio://anime/"
        private const val RECENT_SUCCESS_TTL_MS = 10 * 60_000L
        private val REF_REGEX = Regex(
            "^nuvio://(movie|tv)/([1-9][0-9]*)(?:/([0-9]+)/([1-9][0-9]*))?$",
        )

        fun animeRef(id: String): String = "$ANIME_PREFIX$id"
        fun movieRef(tmdbId: String): String = "nuvio://movie/$tmdbId"
        fun showRef(tmdbId: String): String = "nuvio://tv/$tmdbId"
        fun episodeRef(tmdbId: String, season: Int, episode: Int): String =
            "${showRef(tmdbId)}/$season/$episode"

        fun parseRef(url: String): NuvioQuery? {
            val match = REF_REGEX.matchEntire(url) ?: return null
            val type = match.groupValues[1]
            val tmdbId = match.groupValues[2]
            val rawSeason = match.groupValues[3]
            if (rawSeason.isEmpty()) {
                return NuvioQuery(tmdbId = tmdbId, mediaType = type)
            }
            val season = rawSeason.toIntOrNull()
            val episode = match.groupValues[4].toIntOrNull()
            if (type != "tv" || season == null || episode == null) return null
            return NuvioQuery(
                tmdbId = tmdbId,
                mediaType = type,
                season = season,
                episode = episode,
            )
        }
    }
}

fun nuvioToVideoSource(
    s: NuvioStream,
    scraperName: String,
): VideoSource {
    val path = runCatching { URI(s.url).path }.getOrNull()?.lowercase(Locale.ROOT) ?: ""
    val label = listOfNotNull(scraperName, s.quality, s.size, s.language)
        .filter { it.isNotEmpty() }
        .joinToString(" • ")
    val container = when {
        path.endsWith(".m3u8") -> SourceContainer.HLS
        path.endsWith(".mp4") -> SourceContainer.MP4
        else -> SourceContainer.UNKNOWN
    }
    return VideoSource(
        url = s.url,
        quality = s.quality,
        label = label.ifEmpty { null },
        headers = s.headers,
        container = container,
        subtitles = s.subtitles.map { sub ->
            Subtitle(
                url = sub.url,
                lang = sub.language,
                label = sub.name ?: sub.language,
                providerName = scraperName,
            )
        },
    )
}

private class NuvioProviderBridgeAdapter(
    private val delegate: NuvioProvider,
) : BaseProviderBridge {
    override val sourceId: String get() = delegate.sourceId
    override val displayName: String get() = delegate.displayName
    override suspend fun getHome(category: String): List<HomeSection>? = delegate.getHome(category)
    override suspend fun popular(category: String, dateRange: Int, page: Int): List<MediaItem> =
        delegate.popular(category, dateRange, page)
    override suspend fun search(query: String, page: Int, category: String): List<MediaItem> =
        delegate.search(query, page, category)
    override suspend fun getDetail(url: String, category: String): MediaDetail =
        delegate.getDetail(url, category)
    override suspend fun getEpisodes(url: String, category: String): List<Episode> =
        delegate.getEpisodes(url, category)
    override suspend fun getVideoSources(episodeUrl: String, fast: Boolean): List<VideoSource> =
        delegate.getVideoSources(episodeUrl, fast)
}
