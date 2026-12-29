/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.debrid.TorboxAvailability
import com.example.core.debrid.TorboxInstantService
import com.example.core.debrid.TorboxPlaybackRevision
import com.example.core.debrid.normalizeTorboxHash
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import com.example.core.provider.BaseProvider
import com.example.core.repository.StremioProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class StremioSearchAddonResult(
    val id: String,
    val name: String,
    val category: String,
    val items: List<MediaItem>,
)

/**
 * Retains only catalogues that failed, while accepting genuinely empty results.
 */
fun retainFailedStremioRows(
    fresh: List<HomeSection>,
    previous: List<HomeSection>,
    failed: Set<String>,
): List<HomeSection> {
    if (failed.isEmpty() || previous.isEmpty()) return fresh
    val pending = LinkedHashMap<String, HomeSection>(fresh.size).apply {
        for (row in fresh) {
            put(row.more?.categoryId ?: row.title, row)
        }
    }
    val rows = ArrayList<HomeSection>()
    for (row in previous) {
        val key = row.more?.categoryId ?: row.title
        val updated = pending.remove(key)
        if (updated != null) {
            rows.add(updated)
        } else if (key in failed) {
            rows.add(row)
        }
    }
    rows.addAll(pending.values)
    return rows
}

private data class PrefetchedSources(
    val url: String,
    val allowTorrent: Boolean,
    val revision: Int,
    val torboxRevision: TorboxPlaybackRevision?,
    val atMs: Long,
    val sources: Deferred<List<VideoSource>>,
)

/**
 * The one provider the app registers for Stremio. It owns every enabled addon
 * internally so saved titles use one source id and one external id.
 */
class StremioProvider(
    val manager: StremioManager,
    private val torboxProvider: (() -> TorboxInstantService)? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : BaseProvider, StremioProviderBridge {

    private var prefetched: PrefetchedSources? = null

    suspend fun prefetchVideoSources(
        url: String,
        allowTorrent: Boolean = false,
    ) = coroutineScope {
        val torboxRevision = torboxProvider?.invoke()?.playbackRevision
        val previous = prefetched
        if (previous != null &&
            previous.url == url &&
            previous.allowTorrent == allowTorrent &&
            previous.revision == manager.revision &&
            previous.torboxRevision == torboxRevision &&
            clockMs() - previous.atMs < PREFETCH_TTL_MS
        ) {
            previous.sources.await()
            return@coroutineScope
        }
        val deferred = async {
            try {
                getVideoSources(url, allowTorrent = allowTorrent)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        prefetched = PrefetchedSources(
            url = url,
            allowTorrent = allowTorrent,
            revision = manager.revision,
            torboxRevision = torboxRevision,
            atMs = clockMs(),
            sources = deferred,
        )
        deferred.await()
    }

    override val sourceId: String = K_STREMIO_SOURCE_ID
    override val displayName: String = "Stremio"

    private val enabledAddons: List<StremioInstallation>
        get() = manager.enabled

    suspend fun titleLogoFor(item: MediaItem): String? =
        metadataFor(StremioRef.parse(item.url))?.logo

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = "Stremio",
        lang = "en",
        baseUrl = "",
        type = ProviderType.MOVIE,
        version = "1.0.0",
    )

    override suspend fun getHome(category: String): List<HomeSection>? =
        getHomeWithProgress(category = category)

    suspend fun getHomeWithProgress(
        category: String = "sub",
        onSections: ((List<HomeSection>) -> Unit)? = null,
        forceRefresh: Boolean = false,
        onFailure: ((categoryId: String) -> Unit)? = null,
    ): List<HomeSection> = coroutineScope {
        val jobs = ArrayList<Pair<StremioInstallation, StremioCatalog>>()
        for (installation in enabledAddons) {
            if (!installation.supports("catalog")) continue
            var catalogs = installation.catalogs
            if (installation.id == StremioManager.DEFAULT_METADATA_ID) {
                try {
                    catalogs = manager.manifest(installation.id).catalogs
                } catch (_: StremioFailure) {
                    // Keep the startup snapshot available during a manifest outage.
                } catch (_: StremioInstallException) {
                    // The installed snapshot remains usable if secure storage is unavailable.
                }
            }
            for (catalog in catalogs) {
                if (catalog.extras.none { it.isRequired } &&
                    installation.isCatalogVisible(catalog.type, catalog.id)
                ) {
                    jobs.add(installation to catalog)
                }
            }
        }
        val rows = arrayOfNulls<HomeSection>(jobs.size)
        val next = AtomicInteger(0)
        val workerCount = jobs.size.coerceIn(0, 4)

        val workers = List(workerCount) {
            launch {
                while (true) {
                    val index = next.getAndIncrement()
                    if (index >= jobs.size) break
                    val (installation, catalog) = jobs[index]
                    val categoryId = JSONObject(
                        mapOf("i" to installation.id, "t" to catalog.type, "c" to catalog.id),
                    ).toString()
                    val items = loadCatalog(
                        installation = installation,
                        catalog = catalog,
                        search = null,
                        skip = 0,
                        forceRefresh = forceRefresh,
                        onFailure = { onFailure?.invoke(categoryId) },
                    )
                    if (items.isEmpty()) continue
                    val duplicateName = jobs.count {
                        it.first.id == installation.id && it.second.name == catalog.name
                    } > 1
                    rows[index] = HomeSection(
                        title = if (duplicateName) {
                            val kindLabel = if (catalog.type == "series") "Series" else "Movies"
                            "${catalog.name} · $kindLabel"
                        } else {
                            catalog.name
                        },
                        items = items,
                        more = BrowseMore(
                            sourceId = K_STREMIO_SOURCE_ID,
                            kind = "stremio_catalog",
                            categoryId = categoryId,
                        ),
                    )
                    onSections?.invoke(rows.filterNotNull())
                }
            }
        }
        workers.forEach { it.join() }
        rows.filterNotNull()
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> {
        val items = ArrayList<MediaItem>()
        for (installation in enabledAddons) {
            for (catalog in installation.catalogs) {
                items.addAll(
                    loadCatalog(
                        installation = installation,
                        catalog = catalog,
                        search = null,
                        skip = if (page <= 1) 0 else (page - 1) * 100,
                    ),
                )
            }
        }
        return distinct(items)
    }

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> {
        val items = ArrayList<MediaItem>()
        for (installation in enabledAddons) {
            for (catalog in installation.catalogs) {
                if (!catalog.isSearchable) continue
                if (page > 1 && !catalog.isPaged) continue
                items.addAll(
                    loadCatalog(
                        installation = installation,
                        catalog = catalog,
                        search = query,
                        skip = if (page <= 1) 0 else (page - 1) * 100,
                    ),
                )
            }
        }
        return distinct(items)
    }

    suspend fun browseCatalog(
        installationId: String,
        type: String,
        catalogId: String,
        page: Int,
        genre: String? = null,
    ): List<MediaItem> {
        val addon = manager.byId(installationId)
        if (addon == null || !addon.enabled) {
            throw StremioInstallException("Addon is no longer available")
        }
        val catalog = addon.catalogs.firstOrNull { it.type == type && it.id == catalogId }
        if (catalog == null || !supportsBrowseCatalog(catalog)) {
            throw StremioInstallException("Catalogue is no longer available")
        }
        if (page > 1 && !catalog.isPaged) return emptyList()
        val extra = catalog.extras.firstOrNull { it.name == "genre" }
        if (genre != null && !(extra?.options?.contains(genre) ?: false)) {
            throw StremioInstallException("Genre is no longer available")
        }
        val selectedGenre = genre ?: if (extra?.isRequired == true) {
            extra.options.first { it.isNotEmpty() }
        } else {
            null
        }
        val result = manager.catalog(
            id = addon.id,
            type = catalog.type,
            catalogId = catalog.id,
            genre = selectedGenre,
            skip = if (page > 1) (page - 1) * 100 else null,
        )
        val current = manager.byId(addon.id)
        if (current == null || !current.enabled || current.revision != addon.revision) {
            throw StremioInstallException("Addon changed while loading")
        }
        return distinct(result.metas.map { toMediaItem(addon, catalog, it) })
    }

    fun searchAddons(query: String): Flow<StremioSearchAddonResult> = flow {
        val jobs = ArrayList<Pair<StremioInstallation, StremioCatalog>>()
        for (addon in enabledAddons) {
            for (catalog in addon.catalogs) {
                if (supportsSearchCatalog(catalog)) {
                    jobs.add(addon to catalog)
                }
            }
        }
        for (start in jobs.indices step 4) {
            val batch = jobs.subList(start, minOf(start + 4, jobs.size))
            val results = coroutineScope {
                batch.map { (addon, catalog) ->
                    async {
                        val duplicateName = addon.catalogs.any { other ->
                            supportsSearchCatalog(other) &&
                                other.type != catalog.type &&
                                other.name.trim().equals(catalog.name.trim(), ignoreCase = true)
                        }
                        val typeName = when (catalog.type) {
                            "movie" -> "Movies"
                            "series" -> "Series"
                            else -> catalog.type
                        }
                        val category = if (duplicateName && typeName.isNotEmpty()) {
                            "${catalog.name} · $typeName"
                        } else {
                            catalog.name
                        }
                        val items = withTimeoutOrNull(12_000L) {
                            loadCatalog(addon, catalog, search = query, skip = 0)
                        } ?: emptyList()
                        StremioSearchAddonResult(
                            id = addon.id,
                            name = addon.name,
                            category = category,
                            items = distinct(items),
                        )
                    }
                }.awaitAll()
            }
            for (result in results) {
                if (manager.byId(result.id)?.enabled == true) {
                    emit(result)
                }
            }
        }
    }

    override suspend fun catalogPage(
        installationId: String,
        type: String,
        catalogId: String,
        page: Int,
    ): List<MediaItem> {
        val installation = manager.byId(installationId) ?: return emptyList()
        val catalog = installation.catalogs.firstOrNull { it.id == catalogId && it.type == type }
            ?: StremioCatalog(type = type, id = catalogId, name = catalogId)
        return loadCatalog(
            installation = installation,
            catalog = catalog,
            search = null,
            skip = if (page <= 1) 0 else (page - 1) * 100,
        )
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail {
        val ref = StremioRef.parse(url)
        val meta = metadataFor(ref) ?: throw StremioInstallException("title is unavailable")
        val mediaType = meta.type.ifEmpty { ref.type }
        return MediaDetail(
            id = stremioMediaId(
                type = mediaType,
                itemId = ref.itemId,
                installationId = ref.installationId,
            ),
            title = meta.name,
            cover = meta.poster,
            banner = meta.background,
            url = url,
            description = meta.description,
            genres = meta.genres,
            episodes = buildEpisodes(ref, meta),
            year = yearOf(meta.releaseInfo),
            type = ProviderType.MOVIE,
            sourceId = K_STREMIO_SOURCE_ID,
            malId = meta.externalId("mal")?.toIntOrNull(),
            tmdbId = meta.externalId("tmdb")?.toIntOrNull(),
            tmdbIsTv = !isStremioMovieType(mediaType),
            imdbId = meta.externalId("imdb"),
            hasScheduledVideos = meta.hasScheduledVideos,
            isLive = isStremioChannelType(mediaType) || isStremioChannelType(ref.type),
        )
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        val ref = StremioRef.parse(url)
        val meta = metadataFor(ref) ?: return emptyList()
        return buildEpisodes(ref, meta)
    }

    override suspend fun getVideoSources(episodeUrl: String, fast: Boolean): List<VideoSource> =
        getVideoSources(episodeUrl, fast = fast, allowTorrent = false)

    suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean = false,
        allowTorrent: Boolean = false,
    ): List<VideoSource> {
        val ref = StremioRef.parse(episodeUrl)
        if (!manager.canOpen(ref)) {
            throw StremioInstallException("addon is not installed")
        }
        val warmed = prefetched
        val torbox = torboxProvider?.invoke()
        if (fast && warmed != null && warmed.url == episodeUrl && warmed.allowTorrent == allowTorrent) {
            prefetched = null
            if (warmed.revision == manager.revision &&
                warmed.torboxRevision == torbox?.playbackRevision &&
                clockMs() - warmed.atMs < PREFETCH_TTL_MS
            ) {
                val cached = warmed.sources.await()
                if (warmed.revision == manager.revision &&
                    warmed.torboxRevision == torbox?.playbackRevision &&
                    cached.isNotEmpty()
                ) {
                    return cached
                }
            }
        }

        val session = manager.openLinks(ref)
        return try {
            session.awaitDone()
            val sources = ArrayList<VideoSource>()
            val seen = LinkedHashSet<String>()
            val groups = session.currentGroups()
            val torrentHashes = groups.flatMap { group ->
                group.choices.mapNotNull { choice ->
                    if (choice.stream.kind == StremioStreamKind.TORRENT) choice.stream.infoHash else null
                }
            }
            val availability = torbox?.checkAvailability(torrentHashes)

            fun isCached(choice: StremioLinkChoice): Boolean =
                choice.stream.kind == StremioStreamKind.TORRENT &&
                    torbox?.isReady == true &&
                    availability?.get(normalizeTorboxHash(choice.stream.infoHash)) == TorboxAvailability.CACHED

            val playable = groups.flatMap { group ->
                playableChoices(
                    group = group,
                    torbox = torbox,
                    allowTorrent = allowTorrent,
                    cached = ::isCached,
                    isCurrent = session::isCurrent,
                ).map { choice -> group to choice }
            }

            val choices = playable.filter { isCached(it.second) } + playable.filterNot { isCached(it.second) }
            val configured = torbox?.prefs?.prepareLinksLimit ?: 1
            val resolveLimit = configured.coerceAtLeast(1)
            var cachedKept = 0
            val limited = choices.filter { entry ->
                !isCached(entry.second) || cachedKept++ < resolveLimit
            }

            suspend fun resolve(group: StremioLinkGroup, choice: StremioLinkChoice): VideoSource? {
                if (!session.isCurrent(choice)) return null
                var torboxUrl: String? = null
                if (isCached(choice)) {
                    val stream = stremioTorboxStream(choice) ?: return null
                    torboxUrl = torbox!!.resolveStream(stream).url
                    if (!session.isCurrent(choice) || torboxUrl == null) return null
                }
                return stremioVideoSource(
                    choice = choice,
                    streamAddonName = group.installation.name,
                    allowTorrent = allowTorrent && torbox?.blocksP2p != true,
                    torboxUrl = torboxUrl,
                )
            }

            val concurrency = 4
            for (offset in limited.indices step concurrency) {
                val batch = limited.subList(offset, minOf(offset + concurrency, limited.size))
                val resolved = coroutineScope {
                    batch.map { (group, choice) -> async { resolve(group, choice) } }.awaitAll()
                }
                for (index in batch.indices) {
                    val choice = batch[index].second
                    val source = resolved[index]
                    if (session.isCurrent(choice) && source != null && seen.add(source.url)) {
                        manager.rememberSubtitleStream(ref, source.url, choice.stream)
                        sources.add(source)
                    }
                }
            }

            if (torbox?.blocksP2p == true) {
                sources.filter { it.container != SourceContainer.TORRENT }
            } else {
                sources
            }
        } finally {
            session.dispose()
        }
    }

    private fun playableChoices(
        group: StremioLinkGroup,
        torbox: TorboxInstantService?,
        allowTorrent: Boolean,
        cached: (StremioLinkChoice) -> Boolean,
        isCurrent: (StremioLinkChoice) -> Boolean,
    ): List<StremioLinkChoice> {
        val choices = group.choices.filter { choice ->
            isCurrent(choice) && (
                choice.stream.kind == StremioStreamKind.DIRECT ||
                    (choice.stream.kind == StremioStreamKind.TORRENT &&
                        (cached(choice) || (allowTorrent && torbox?.blocksP2p != true)))
                )
        }
        if (torbox == null || !torbox.isReady) return choices
        return rankTorboxStreams(choices, torbox.prefs.streamFilters, isCached = cached)
    }

    private suspend fun metadataFor(ref: StremioRef): StremioMeta? {
        val origin = manager.byId(ref.installationId)
        val sharedId = isVerifiedStremioId(ref.itemId)
        if (origin == null && !sharedId) {
            throw StremioInstallException("addon is not installed")
        }

        fun compatible(installation: StremioInstallation): Boolean {
            val resource = installation.resource("meta")
            return installation.enabled &&
                resource != null &&
                (installation.types.isEmpty() || installation.types.contains(ref.type)) &&
                (installation.idPrefixes.isEmpty() || installation.idPrefixes.any { ref.itemId.startsWith(it) }) &&
                resource.acceptsType(ref.type) &&
                resource.acceptsId(ref.itemId)
        }

        val candidates = buildList {
            if (origin != null && compatible(origin)) add(origin)
            if (sharedId) {
                for (installation in enabledAddons) {
                    if (installation.id != origin?.id && compatible(installation)) {
                        add(installation)
                    }
                }
            }
        }

        var failure: Exception? = null
        for (offset in candidates.indices step 4) {
            val batch = candidates.subList(offset, minOf(offset + 4, candidates.size))
            val results = coroutineScope {
                batch.map { installation ->
                    async {
                        try {
                            Result.success(
                                manager.meta(
                                    id = installation.id,
                                    type = ref.type,
                                    itemId = ref.itemId,
                                ),
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            Result.failure<StremioMeta?>(t)
                        }
                    }
                }.awaitAll()
            }
            for (result in results) {
                val meta = result.getOrNull()
                if (meta != null) return meta
                val err = result.exceptionOrNull()
                if (err is StremioFailure || err is StremioInstallException) {
                    failure = err as Exception
                } else if (err != null) {
                    throw err
                }
            }
        }
        if (failure != null) throw failure
        return null
    }

    private suspend fun loadCatalog(
        installation: StremioInstallation,
        catalog: StremioCatalog,
        search: String?,
        skip: Int,
        forceRefresh: Boolean = false,
        onFailure: (() -> Unit)? = null,
    ): List<MediaItem> = try {
        val page = manager.catalog(
            id = installation.id,
            type = catalog.type,
            catalogId = catalog.id,
            search = search,
            genre = catalog.extras
                .firstOrNull { it.name == "genre" && it.isRequired && it.options.isNotEmpty() }
                ?.options
                ?.firstOrNull(),
            skip = if (skip > 0) skip else null,
            forceRefresh = forceRefresh,
        )
        page.metas.map { toMediaItem(installation, catalog, it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        onFailure?.invoke()
        emptyList()
    }

    private fun toMediaItem(
        installation: StremioInstallation,
        catalog: StremioCatalog,
        meta: StremioMetaPreview,
    ): MediaItem {
        val type = meta.type.ifEmpty { catalog.type }
        return MediaItem(
            id = stremioMediaId(
                type = type,
                itemId = meta.id,
                installationId = installation.id,
            ),
            title = meta.name,
            cover = meta.poster,
            banner = meta.background,
            titleLogo = meta.logo,
            posterShape = meta.posterShape,
            landscapePoster = meta.landscapePoster,
            url = StremioRef(
                installationId = installation.id,
                type = type,
                itemId = meta.id,
            ).encode(),
            type = ProviderType.MOVIE,
            sourceId = K_STREMIO_SOURCE_ID,
            imdbId = if (IMDB_ID_REGEX.matches(meta.id)) meta.id else null,
            tmdbId = TMDB_ID_REGEX.matchEntire(meta.id)?.groupValues?.getOrNull(1)?.toIntOrNull(),
        )
    }

    private fun buildEpisodes(ref: StremioRef, meta: StremioMeta): List<Episode> {
        if (meta.videos.isNotEmpty()) {
            return meta.videos.map { toEpisode(ref, it) }
        }
        val fallback = meta.defaultVideoId
        if (!fallback.isNullOrEmpty()) {
            return listOf(
                toEpisode(
                    ref,
                    StremioVideo(id = fallback, title = meta.name, season = 0, episode = 1),
                ),
            )
        }
        if (isStremioMovieType(meta.type) || isStremioMovieType(ref.type)) {
            return listOf(
                Episode(
                    id = stremioEpisodeId(
                        itemId = ref.itemId,
                        videoId = ref.itemId,
                        installationId = ref.installationId,
                    ),
                    title = meta.name,
                    number = 1.0,
                    url = StremioRef(
                        installationId = ref.installationId,
                        type = ref.type,
                        itemId = ref.itemId,
                    ).encode(),
                ),
            )
        }
        if (isStremioChannelType(meta.type) || isStremioChannelType(ref.type)) {
            return listOf(
                Episode(
                    id = stremioEpisodeId(
                        itemId = ref.itemId,
                        videoId = ref.itemId,
                        installationId = ref.installationId,
                    ),
                    title = meta.name,
                    number = 1.0,
                    url = StremioRef(
                        installationId = ref.installationId,
                        type = ref.type,
                        itemId = ref.itemId,
                    ).encode(),
                ),
            )
        }
        return emptyList()
    }

    private fun toEpisode(ref: StremioRef, video: StremioVideo): Episode = Episode(
        id = stremioEpisodeId(
            itemId = ref.itemId,
            videoId = video.id,
            installationId = ref.installationId,
        ),
        title = video.title ?: "Episode ${video.episode ?: ""}".trim(),
        number = video.episode?.toDouble(),
        url = StremioRef(
            installationId = ref.installationId,
            type = ref.type,
            itemId = ref.itemId,
            videoId = video.id,
        ).encode(),
        date = video.released,
        thumbnail = video.thumbnail,
        season = video.season,
        description = video.overview,
        metaTitle = video.title,
    )

    companion object {
        private const val PREFETCH_TTL_MS = 2L * 60_000L
        private val IMDB_ID_REGEX = Regex("^tt\\d+$")
        private val TMDB_ID_REGEX = Regex("^tmdb:(\\d+)$")
        private val YEAR_REGEX = Regex("\\d{4}")

        fun supportsSearchCatalog(catalog: StremioCatalog): Boolean =
            catalog.isSearchable &&
                catalog.extras.none { extra ->
                    extra.isRequired &&
                        extra.name != "search" &&
                        (extra.name != "genre" || extra.options.isEmpty())
                }

        fun supportsBrowseCatalog(catalog: StremioCatalog): Boolean =
            catalog.extras.none { extra ->
                extra.isRequired &&
                    (extra.name != "genre" || extra.options.all { it.isEmpty() })
            }

        private fun distinct(items: List<MediaItem>): List<MediaItem> {
            val seen = LinkedHashSet<String>(items.size)
            return items.filter { seen.add(it.id) }
        }

        private fun yearOf(releaseInfo: String?): String? =
            if (releaseInfo == null) null else YEAR_REGEX.find(releaseInfo)?.value
    }
}
