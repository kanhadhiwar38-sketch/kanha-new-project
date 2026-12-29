/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/metadata_repository.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import android.util.Log
import com.example.core.di.sl
import com.example.core.error.CloudflareRequiredException
import com.example.core.logging.AppLogger
import com.example.core.models.BrowseMore
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaItemPage
import com.example.core.models.ProviderType
import com.example.core.models.VideoSource
import com.example.core.models.bestTitleMatch
import com.example.core.models.carryEpisodeDisplayMeta
import com.example.core.models.titleIdentityMatches
import com.example.core.mode.ContentMode
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.SourceHealthStore
import com.example.core.profiles.ViewerProfileStore
import com.example.core.provider.CfSolveNeeded
import com.example.core.repository.CatalogueRepository
import com.example.core.repository.LoadedSource
import com.example.core.repository.PolledSourcesResult
import com.example.core.repository.SearchStatusResult
import com.example.core.repository.SourceOutcome
import com.example.core.repository.SourceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val MR_TAG = "MetadataRepository"

/** Result of resolving streams from a specific predicate in [MetadataRepository.sourcesWhere]. */
data class FilteredStreamsResult(
    val streams: List<VideoSource>,
    val sourceId: String,
)

/**
 * The Zangetsu Mode catalogue: browsing and episode lists come from
 * AniList/MAL/TMDB/Simkl; playback sweeps installed sources at play time via
 * [PlaybackResolver].
 */
class MetadataRepository(
    private val anilist: AniListCatalogue,
    private val tmdb: TmdbCatalogue,
    private val sources: SourceRepository,
    private val matcher: SourceMatcher,
    matchStore: MatchStore,
    sourcePrefs: ZSourcePrefs,
    private val browseKind: () -> ZKind,
    searchCandidates: ((ZKind) -> List<LoadedSource>)? = null,
    private val mal: MalCatalogue? = null,
    private val simkl: SimklCatalogue? = null,
    private val providerPrefs: MetadataProviderPrefs? = null,
    private val onProviderFallback: ((String) -> Unit)? = null,
    health: SourceHealthStore? = null,
    candidates: ((ZKind) -> List<LoadedSource>)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : CatalogueRepository {

    companion object {
        private val MONTHS = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
        )

        private fun defaultCandidates(sources: SourceRepository): (ZKind) -> List<LoadedSource> = { kind ->
            val mode = when (kind) {
                ZKind.MANGA -> ContentMode.MANGA
                ZKind.NOVEL -> ContentMode.NOVEL
                else -> ContentMode.ANIME
            }
            sources.pickableSources.filter { sourceIdMatchesContentMode(it.id, mode) }
        }

        private fun isTmdb(k: ZKind): Boolean = k == ZKind.MOVIE || k == ZKind.TV

        private fun homeFailed(rows: List<HomeSection>): Boolean = rows.isEmpty()

        private fun fallbackName(c: AnimeCatalogue): String =
            if (c is MalCatalogue) "MyAnimeList" else "AniList"

        private fun videoFallbackName(c: VideoCatalogue): String =
            if (c is SimklCatalogue) "Simkl" else "TMDB"

        internal fun parseIsoDateMs(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val patterns = arrayOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd",
            )
            for (p in patterns) {
                try {
                    val fmt = SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = fmt.parse(raw.trim())
                    if (parsed != null) return parsed.time
                } catch (_: Throwable) {
                }
            }
            return null
        }

        internal fun shortDateFromIso(raw: String?): String? {
            val ms = parseIsoDateMs(raw) ?: return null
            val cal = java.util.Calendar.getInstance().apply { time = Date(ms) }
            val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
            val month = MONTHS[cal.get(java.util.Calendar.MONTH).coerceIn(0, 11)]
            return "$day $month"
        }

        internal fun whyMissing(
            n: Int,
            firstUnaired: Int?,
            airsAtIso: String?,
            checkedSource: String?,
        ): String {
            if (firstUnaired != null && n >= firstUnaired) {
                if (n == firstUnaired) {
                    val short = shortDateFromIso(airsAtIso)
                    if (short != null) return "Airs $short"
                }
                return "Not out yet"
            }
            return if (checkedSource == null) "Not available" else "Not on $checkedSource"
        }

        private fun canonicalize(
            e: Episode,
            c: ZCanonical,
            n: Int,
            catalogue: Episode? = null,
        ): Episode {
            val playable = Episode(
                id = "$n",
                title = e.title,
                number = n.toDouble(),
                url = ZmodeIds.episodeUrl(c, n),
                date = e.date,
                thumbnail = e.thumbnail,
                filler = e.filler,
                season = e.season,
                scanlator = e.scanlator,
                description = e.description,
                metaTitle = e.metaTitle,
                rating = e.rating,
                runtimeMinutes = e.runtimeMinutes,
            )
            if (catalogue == null) return playable
            return carryEpisodeDisplayMeta(listOf(catalogue), listOf(playable)).first()
        }
    }

    private val searchCandidatesFn: (ZKind) -> List<LoadedSource> =
        searchCandidates ?: candidates ?: defaultCandidates(sources)

    val playbackResolver: PlaybackResolver = PlaybackResolver(
        matcher = matcher,
        sources = sources,
        store = matchStore,
        prefs = sourcePrefs,
        health = health ?: sl.getOrNull<SourceHealthStore>() ?: SourceHealthStore(),
        candidates = candidates ?: defaultCandidates(sources),
        scores = sl.getOrNull<SourceScoreStore>(),
    ).also { resolver ->
        resolver.bindTitleLookup(::titleFor)
    }

    private val homeCache = ConcurrentHashMap<ZKind, List<HomeSection>>()
    private val homeCacheGen = AtomicInteger(0)
    private val homeInFlight = ConcurrentHashMap<ZKind, Deferred<List<HomeSection>>>()

    /** Optional hook when anime/movie home rows land in [homeCache]. */
    var onStreamHomeCached: ((ZKind, List<HomeSection>) -> Unit)? = null

    private val titles = ConcurrentHashMap<String, TitleLookupResult>()
    private val cuts = ConcurrentHashMap<String, String>()

    override val sourceId: String
        get() = ZmodeIds.SOURCE_ID

    override val loadedSources: List<LoadedSource>
        get() = sources.loadedSources

    override fun hasSource(sourceId: String): Boolean =
        sourceId == ZmodeIds.SOURCE_ID || sources.hasSource(sourceId)

    override fun displayName(sourceId: String): String =
        if (sourceId == ZmodeIds.SOURCE_ID) "Catalogue" else sources.displayName(sourceId)

    /** Resolves a source item to its AniList/MAL/TMDB canonical item when matched. */
    suspend fun resolveCanonical(sourceItem: MediaItem): MediaItem? {
        if (ZmodeIds.isZ(sourceItem.url)) return sourceItem
        val k = when (sourceItem.type) {
            ProviderType.MANGA -> ZKind.MANGA
            ProviderType.NOVEL -> ZKind.NOVEL
            ProviderType.MOVIE -> ZKind.MOVIE
            else -> ZKind.ANIME
        }
        val title = sourceItem.title.trim()
        if (title.isEmpty()) return null
        return try {
            val results = if (isTmdb(k)) {
                viaVideo { it.search(title) }
            } else {
                viaAnime { it.search(title, k) }
            }
            var hit: MediaItem? = null
            if (sourceItem.malId != null) {
                for (m in results) {
                    if (m.malId != null && m.malId == sourceItem.malId) {
                        hit = m
                        break
                    }
                }
            }
            if (hit == null) {
                for (m in results) {
                    if (titleIdentityMatches(m, title)) {
                        hit = m
                        break
                    }
                }
            }
            hit?.also(::rememberItem)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    override fun syncSearchCache() {}

    override suspend fun clearHttpCache() {}

    fun clearHomeCache() {
        homeCacheGen.incrementAndGet()
        homeCache.clear()
        homeInFlight.clear()
    }

    fun peekHomeCache(kind: ZKind): List<HomeSection>? = homeCache[kind]

    suspend fun ensureHomeCached(kind: ZKind): List<HomeSection> {
        homeCache[kind]?.let { return it }
        val gen = homeCacheGen.get()
        val t0 = System.currentTimeMillis()
        Log.d(MR_TAG, "[metadata] warm · kind=$kind · fetch")
        val rows = homeForKind(kind)
        if (gen == homeCacheGen.get()) {
            if (!homeFailed(rows)) homeCache[kind] = rows
            syncHomeStreamCache(kind, rows)
        }
        Log.d(MR_TAG, "[metadata] warm · kind=$kind · ${rows.size} rows · ${System.currentTimeMillis() - t0}ms")
        return rows
    }

    private fun syncHomeStreamCache(kind: ZKind, rows: List<HomeSection>) {
        if (rows.isEmpty()) return
        if (kind != ZKind.ANIME && kind != ZKind.MOVIE) return
        onStreamHomeCached?.invoke(kind, rows)
    }

    override suspend fun home(
        category: String,
        sourceId: String?,
    ): List<HomeSection> {
        val k = browseKind()
        homeCache[k]?.let { cached ->
            Log.d(MR_TAG, "[metadata] home · kind=$k · cache (${cached.size} rows)")
            return cached
        }
        homeInFlight[k]?.let { running ->
            Log.d(MR_TAG, "[metadata] home · kind=$k · joined the load already running")
            return running.await()
        }
        val gen = homeCacheGen.get()
        val deferred = CompletableDeferred<List<HomeSection>>()
        val raced = homeInFlight.putIfAbsent(k, deferred)
        if (raced != null) return raced.await()

        try {
            val rows = loadHome(k, gen)
            deferred.complete(rows)
            return rows
        } catch (e: Throwable) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            if (gen == homeCacheGen.get()) homeInFlight.remove(k, deferred)
        }
    }

    private suspend fun loadHome(k: ZKind, gen: Int): List<HomeSection> {
        val t0 = System.currentTimeMillis()
        Log.d(MR_TAG, "[metadata] home · kind=$k · fetch")
        val rows = homeForKind(k)
        if (gen == homeCacheGen.get()) {
            if (!homeFailed(rows)) homeCache[k] = rows
            syncHomeStreamCache(k, rows)
            prefetchStreamingCounterpart(k, gen)
        }
        Log.d(MR_TAG, "[metadata] home · kind=$k · ${rows.size} rows · ${System.currentTimeMillis() - t0}ms")
        return rows
    }

    private suspend fun homeForKind(k: ZKind): List<HomeSection> {
        val rows = if (isTmdb(k)) {
            viaVideo(treatAsFailure = ::homeFailed) { it.home() }
        } else {
            viaAnime(treatAsFailure = ::homeFailed) { it.home(k) }
        }
        for (r in rows) {
            r.items.forEach(::rememberItem)
        }
        return rows
    }

    private fun prefetchStreamingCounterpart(loaded: ZKind, gen: Int) {
        if (gen != homeCacheGen.get()) return
        val other = when (loaded) {
            ZKind.ANIME -> ZKind.MOVIE
            ZKind.MOVIE -> ZKind.ANIME
            else -> null
        } ?: return
        if (homeCache.containsKey(other)) return

        scope.launch {
            val t0 = System.currentTimeMillis()
            try {
                val rows = homeForKind(other)
                if (gen != homeCacheGen.get()) return@launch
                if (!homeFailed(rows)) homeCache[other] = rows
                syncHomeStreamCache(other, rows)
                Log.d(
                    MR_TAG,
                    "[metadata] prefetch · kind=$other · ${rows.size} rows · ${System.currentTimeMillis() - t0}ms",
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Log.d(MR_TAG, "[metadata] prefetch · kind=$other · failed · $e")
            }
        }
    }

    private fun adultAllowed(): Boolean {
        val playback = sl.getOrNull<PlaybackPrefs>() ?: return false
        if (!playback.adultMetadata) return false
        val profile = sl.getOrNull<ViewerProfileStore>()
        return profile == null || profile.adultMetadataAllowed
    }

    val supportsFilters: Boolean
        get() = supportsFiltersFor(null)

    fun supportsFiltersFor(prefer: PreferredProvider?): Boolean {
        if (isTmdb(browseKind())) {
            val forced = when (prefer) {
                PreferredProvider.TMDB -> tmdb
                PreferredProvider.SIMKL -> simkl
                else -> null
            }
            return (forced ?: videoChain().first).supportsFilters
        }
        val forced = when (prefer) {
            PreferredProvider.ANILIST -> anilist
            PreferredProvider.MAL -> mal
            else -> null
        }
        return (forced ?: animeChain().first).supportsFilters
    }

    fun allSearchProviders(): List<PreferredProvider> {
        val first = searchProviders()
        val k = browseKind()
        if (k == ZKind.MANGA || k == ZKind.NOVEL) return first
        val all = buildList {
            add(PreferredProvider.ANILIST)
            if (mal != null) add(PreferredProvider.MAL)
            add(PreferredProvider.TMDB)
            if (simkl != null) add(PreferredProvider.SIMKL)
        }
        return first + all.filter { it !in first }
    }

    fun searchProviders(): List<PreferredProvider> {
        if (isTmdb(browseKind())) {
            val hasSimkl = simkl != null
            val savedSimkl = hasSimkl && providerPrefs?.video == VideoProvider.SIMKL
            return buildList {
                if (savedSimkl) add(PreferredProvider.SIMKL)
                add(PreferredProvider.TMDB)
                if (hasSimkl && !savedSimkl) add(PreferredProvider.SIMKL)
            }
        }
        val hasMal = mal != null
        val savedMal = hasMal && providerPrefs?.anime == AnimeProvider.MAL
        return buildList {
            if (savedMal) add(PreferredProvider.MAL)
            add(PreferredProvider.ANILIST)
            if (hasMal && !savedMal) add(PreferredProvider.MAL)
        }
    }

    private fun cutFor(zmEpisodeUrl: String): String {
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl) ?: return "sub"
        return cuts[p.show.key] ?: "sub"
    }

    private fun kindFor(prefer: PreferredProvider?): ZKind {
        val k = browseKind()
        if (prefer == null) return k
        val animeProvider = prefer == PreferredProvider.ANILIST || prefer == PreferredProvider.MAL
        if (animeProvider && isTmdb(k)) return ZKind.ANIME
        if (!animeProvider && !isTmdb(k)) return ZKind.MOVIE
        return k
    }

    private fun animeChain(): Pair<AnimeCatalogue, AnimeCatalogue?> {
        val m = mal ?: return anilist to null
        return if (providerPrefs?.anime == AnimeProvider.MAL) (m to anilist) else (anilist to m)
    }

    private fun videoChain(): Pair<VideoCatalogue, VideoCatalogue?> {
        val s = simkl ?: return tmdb to null
        return if (providerPrefs?.video == VideoProvider.SIMKL) (s to tmdb) else (tmdb to s)
    }

    private suspend fun <T> viaAnime(
        treatAsFailure: ((T) -> Boolean)? = null,
        prefer: PreferredProvider? = null,
        requestTimeoutMs: Long? = null,
        op: suspend (AnimeCatalogue) -> T,
    ): T {
        var (primary, backup) = animeChain()
        val forced = when (prefer) {
            PreferredProvider.ANILIST -> anilist
            PreferredProvider.MAL -> mal
            else -> null
        }
        if (forced != null && forced !== primary) {
            backup = primary
            primary = forced
        }
        val chosen = primary
        val standIn = backup
        return withProviderFallback(
            primary = {
                if (requestTimeoutMs != null) {
                    withTimeout(requestTimeoutMs) { op(chosen) }
                } else {
                    op(chosen)
                }
            },
            backup = standIn?.let { s -> { op(s) } },
            fallbackLabel = standIn?.let(::fallbackName) ?: "",
            treatAsFailure = treatAsFailure,
        )
    }

    private suspend fun <T> viaVideo(
        treatAsFailure: ((T) -> Boolean)? = null,
        prefer: PreferredProvider? = null,
        op: suspend (VideoCatalogue) -> T,
    ): T {
        var (primary, backup) = videoChain()
        val forced = when (prefer) {
            PreferredProvider.TMDB -> tmdb
            PreferredProvider.SIMKL -> simkl
            else -> null
        }
        if (forced != null && forced !== primary) {
            backup = primary
            primary = forced
        }
        val chosen = primary
        val standIn = backup
        return withProviderFallback(
            primary = { op(chosen) },
            backup = standIn?.let { s -> { op(s) } },
            fallbackLabel = standIn?.let(::videoFallbackName) ?: "",
            treatAsFailure = treatAsFailure,
        )
    }

    private suspend fun <T> withProviderFallback(
        primary: suspend () -> T,
        backup: (suspend () -> T)?,
        fallbackLabel: String,
        treatAsFailure: ((T) -> Boolean)?,
    ): T {
        return try {
            val result = primary()
            if (backup != null && treatAsFailure != null && treatAsFailure(result)) {
                try {
                    val out = backup()
                    if (!treatAsFailure(out)) {
                        onProviderFallback?.invoke(fallbackLabel)
                        return out
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
            }
            result
        } catch (ce: CancellationException) {
            throw ce
        } catch (primaryError: Throwable) {
            if (backup == null) throw primaryError
            try {
                val out = backup()
                onProviderFallback?.invoke(fallbackLabel)
                out
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                throw primaryError
            }
        }
    }

    private suspend fun searchWithContingency(
        query: String,
        kind: ZKind,
        metadata: suspend () -> List<MediaItem>,
    ): List<MediaItem> {
        return try {
            withTimeout(6_000L) { metadata() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
            if (query.trim().isEmpty()) throw error
            val candidates = searchCandidatesFn(kind).take(3)
            val results = coroutineScope {
                candidates.map { source ->
                    async {
                        try {
                            val r = withTimeout(8_000L) {
                                sources.searchStatus(query, sourceId = source.id, cache = true)
                            }
                            source to r
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            source to SearchStatusResult(emptyList(), SourceOutcome.ERROR)
                        }
                    }
                }.awaitAll()
            }
            val available = results.filter { (_, r) ->
                r.outcome == SourceOutcome.OK || r.outcome == SourceOutcome.EMPTY
            }
            if (available.isEmpty()) throw error
            onProviderFallback?.invoke(
                "source catalogue: ${available.joinToString(", ") { it.first.name }}",
            )
            val seen = HashSet<String>()
            val out = ArrayList<MediaItem>()
            for ((_, res) in available) {
                for (item in res.items) {
                    if (seen.add("${item.sourceId}:${item.id}")) out.add(item)
                }
            }
            out
        }
    }

    suspend fun searchFiltered(
        query: String,
        filters: MetaFilters? = null,
        page: Int = 1,
        prefer: PreferredProvider? = null,
    ): List<MediaItem> {
        val k = kindFor(prefer)
        var effectiveFilters = filters
        if (effectiveFilters != null && effectiveFilters.adult && !adultAllowed()) {
            effectiveFilters = effectiveFilters.copy(adult = false)
        }
        var effectivePrefer = prefer
        if (effectivePrefer != null &&
            effectiveFilters?.narrowsCatalogue == true &&
            !supportsFiltersFor(effectivePrefer)
        ) {
            effectivePrefer = if (isTmdb(k)) PreferredProvider.TMDB else PreferredProvider.ANILIST
        }
        val items = if (isTmdb(k)) {
            viaVideo(prefer = effectivePrefer) { it.searchFiltered(query, filters = effectiveFilters, page = page) }
        } else {
            viaAnime(prefer = effectivePrefer) { it.searchFiltered(query, k, filters = effectiveFilters, page = page) }
        }
        items.forEach(::rememberItem)
        return items
    }

    suspend fun tvSearchWithSourceRecovery(
        query: String,
        filters: MetaFilters? = null,
        prefer: PreferredProvider? = null,
    ): List<MediaItem> {
        if (query.trim().isEmpty() ||
            filters?.isNotEmpty == true ||
            searchCandidatesFn(kindFor(prefer)).isEmpty()
        ) {
            return searchFiltered(query, filters = filters, prefer = prefer)
        }
        val kind = kindFor(prefer)
        val items = searchWithContingency(query, kind) {
            val metadata = if (isTmdb(kind)) {
                viaVideo(prefer = prefer) { it.searchFiltered(query) }
            } else {
                viaAnime(
                    treatAsFailure = { it.isEmpty() },
                    prefer = prefer,
                    requestTimeoutMs = 4_000L,
                ) { it.searchFiltered(query, kind) }
            }
            if (metadata.isEmpty()) throw IllegalStateException("No metadata results")
            metadata
        }
        items.forEach(::rememberItem)
        return items
    }

    suspend fun browseMore(more: BrowseMore, page: Int): List<MediaItem> {
        val rowId = more.categoryId
        if (rowId.isNullOrEmpty()) return emptyList()
        val items = when (more.kind) {
            "zm_video" -> viaVideo { it.browseRow(rowId, page) }
            "zm_anime" -> viaAnime { it.browseRow(ZKind.ANIME, rowId, page) }
            "zm_manga" -> viaAnime { it.browseRow(ZKind.MANGA, rowId, page) }
            "zm_novel" -> viaAnime { it.browseRow(ZKind.NOVEL, rowId, page) }
            else -> emptyList()
        }
        items.forEach(::rememberItem)
        return items
    }

    suspend fun streamingServicePage(
        providerId: Int,
        query: String = "",
        filters: MetaFilters = MetaFilters(),
        page: Int = 1,
    ): MediaItemPage {
        val safeFilters = if (filters.adult && !adultAllowed()) {
            filters.copy(adult = false)
        } else {
            filters
        }
        val pageResult = if (query.trim().isEmpty()) {
            tmdb.browseProvider(providerId, page, filters = safeFilters)
        } else {
            tmdb.searchProvider(providerId, query, filters = safeFilters, page = page)
        }
        pageResult.items.forEach(::rememberItem)
        return pageResult
    }

    override suspend fun search(
        query: String,
        category: String,
        sourceId: String?,
    ): List<MediaItem> = search(query, category = category, sourceId = sourceId, prefer = null)

    suspend fun search(
        query: String,
        category: String = "sub",
        sourceId: String? = null,
        prefer: PreferredProvider? = null,
    ): List<MediaItem> {
        val k = kindFor(prefer)
        val items = if (isTmdb(k)) {
            viaVideo(prefer = prefer) { it.search(query) }
        } else {
            viaAnime(prefer = prefer) { it.search(query, k) }
        }
        items.forEach(::rememberItem)
        return items
    }

    override suspend fun searchStatus(
        query: String,
        category: String,
        sourceId: String?,
        filtersJson: String?,
        cache: Boolean,
        page: Int,
    ): SearchStatusResult = searchStatus(
        query = query,
        category = category,
        sourceId = sourceId,
        filtersJson = filtersJson,
        cache = cache,
        page = page,
        prefer = null,
    )

    suspend fun searchStatus(
        query: String,
        category: String = "sub",
        sourceId: String? = null,
        filtersJson: String? = null,
        cache: Boolean = false,
        page: Int = 1,
        prefer: PreferredProvider? = null,
    ): SearchStatusResult {
        val filters = MetaFilters.fromJson(filtersJson)
        if (filters == null && page > 1) {
            return SearchStatusResult(emptyList(), SourceOutcome.OK)
        }
        return try {
            val items = if (filters == null) {
                search(query, prefer = prefer)
            } else {
                searchFiltered(query, filters = filters, page = page, prefer = prefer)
            }
            SearchStatusResult(items, SourceOutcome.OK)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            SearchStatusResult(emptyList(), SourceOutcome.ERROR)
        }
    }

    override suspend fun detail(
        url: String,
        category: String,
        sourceId: String?,
        onPartial: ((MediaDetail) -> Unit)?,
        abandoned: (() -> Boolean)?,
    ): MediaDetail = detail(
        url = url,
        category = category,
        sourceId = sourceId,
        onPartial = onPartial,
        prefer = null,
        abandoned = abandoned,
    )

    suspend fun detail(
        url: String,
        category: String = "sub",
        sourceId: String? = null,
        onPartial: ((MediaDetail) -> Unit)? = null,
        prefer: PreferredProvider? = null,
        abandoned: (() -> Boolean)? = null,
    ): MediaDetail {
        val c = ZmodeIds.parseShow(url)
            ?: throw IllegalArgumentException("not a metadata url: $url")
        val t0 = System.currentTimeMillis()
        val via = if (isTmdb(c.kind)) "video" else "anime"
        AppLogger.instance.log("[metadata] detail start kind=${c.kind} via=$via key=${c.key}")

        val d = if (isTmdb(c.kind)) {
            try {
                viaVideo(prefer = prefer, treatAsFailure = { it.title.isBlank() }) { it.detail(c) }
            } catch (e: CancellationException) {
                throw e
            } catch (primaryError: Throwable) {
                // Kind/id mismatch recovery: a TV id opened as movie (or
                // the reverse) 404s on both providers under the wrong
                // kind. Retry once under the opposite kind before giving
                // up — the id namespaces are distinct, so a hit there is
                // the same title the user tapped.
                val flipped = ZCanonical(
                    if (c.kind == ZKind.TV) ZKind.MOVIE else ZKind.TV,
                    c.id,
                )
                try {
                    val recovered = viaVideo(
                        prefer = prefer,
                        treatAsFailure = { it.title.isBlank() },
                    ) { it.detail(flipped) }
                    AppLogger.instance.log(
                        "[metadata] detail recovered under ${flipped.kind} for ${c.key}",
                        level = "W",
                    )
                    recovered
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    throw primaryError
                }
            }
        } else {
            viaAnime(prefer = prefer) { it.detail(c) }
        }
        val metadataAliases = buildList {
            d.nativeTitle?.let(::add)
            addAll(d.synonyms)
        }
        titles[c.key] = TitleLookupResult(title = d.title, alt = d.englishTitle, malId = d.malId)
        AppLogger.instance.log(
            "[metadata] detail catalogue title=\"${d.title}\" eps=${d.episodes.size} ${System.currentTimeMillis() - t0}ms",
        )

        val partial = if (c.kind == ZKind.MANGA || c.kind == ZKind.NOVEL) {
            d.copy(episodes = emptyList())
        } else {
            d
        }
        if (onPartial != null) {
            onPartial(partial)
            AppLogger.instance.log(
                "[metadata] detail onPartial eps=${partial.episodes.size} ${System.currentTimeMillis() - t0}ms",
            )
        }

        if (c.kind == ZKind.MANGA || c.kind == ZKind.NOVEL) {
            AppLogger.instance.log("[metadata] detail matching source…")
            val m = matcher.resolve(
                c = c,
                title = d.title,
                altTitle = d.englishTitle,
                metadataAliases = metadataAliases,
                malId = d.malId,
                abandoned = abandoned,
            )
            if (m == null) {
                val reading = matcher.sourceForTitle(c)
                val blocked = reading?.let { CfSolveNeeded.urlFor(it) }
                if (blocked != null) throw CloudflareRequiredException(blocked)
                AppLogger.instance.log(
                    "[metadata] detail no source match ${System.currentTimeMillis() - t0}ms",
                    level = "W",
                )
                return d.copy(episodes = emptyList())
            }
            val chapters = sources.episodes(m.showUrl, sourceId = m.sourceId)
            AppLogger.instance.log(
                "[metadata] detail matched ${m.sourceId} chapters=${chapters.size} ${System.currentTimeMillis() - t0}ms",
            )
            return d.copy(id = m.showId, episodes = chapters, sourceId = m.sourceId)
        }

        // The catalogue partial is already on screen; a source-side
        // failure from here must never wipe the page into an error.
        val m = try {
            matcher.resolve(
                c = c,
                title = d.title,
                altTitle = d.englishTitle,
                metadataAliases = metadataAliases,
                malId = d.malId,
                abandoned = abandoned,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[metadata] detail video matcher failed, keeping catalogue: $e",
                level = "W",
            )
            return d
        }
        if (m == null) {
            AppLogger.instance.log(
                "[metadata] detail video no source match, keeping catalogue eps ${System.currentTimeMillis() - t0}ms",
            )
            return d
        }

        cuts[c.key] = category
        val srcDetail = try {
            sources.detail(
                url = m.showUrl,
                sourceId = m.sourceId,
                category = category,
                abandoned = abandoned,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[metadata] detail video source detail failed, keeping catalogue: $e",
                level = "W",
            )
            return d
        }
        val srcEpisodes = srcDetail.episodes
        AppLogger.instance.log(
            "[metadata] detail video ${m.sourceId} eps=${srcEpisodes.size} (catalogue said ${d.episodes.size}) ${System.currentTimeMillis() - t0}ms",
        )
        if (srcEpisodes.isEmpty()) return d

        val count = maxOf(d.episodes.size, srcEpisodes.size)
        val checked = if (count > srcEpisodes.size) sources.displayName(m.sourceId) else null
        val firstUnaired = d.nextEpisode
        val airsAt = d.airingAt

        val mergedEpisodes = List(count) { i ->
            if (i < srcEpisodes.size) {
                canonicalize(
                    e = srcEpisodes[i],
                    c = c,
                    n = i + 1,
                    catalogue = d.episodes.getOrNull(i),
                )
            } else {
                d.episodes[i].copy(
                    unavailable = whyMissing(
                        n = i + 1,
                        firstUnaired = firstUnaired,
                        airsAtIso = airsAt,
                        checkedSource = checked,
                    ),
                )
            }
        }

        return d.copy(
            subCount = srcDetail.subCount,
            dubCount = srcDetail.dubCount,
            episodes = mergedEpisodes,
        )
    }

    override suspend fun episodes(
        url: String,
        category: String,
        sourceId: String?,
    ): List<Episode> = detail(url, category = category).episodes

    override suspend fun sources(
        episodeUrl: String,
        sourceId: String?,
        fast: Boolean,
    ): List<VideoSource> {
        val cut = cutFor(episodeUrl)
        if (!sourceId.isNullOrEmpty() && sourceId != ZmodeIds.SOURCE_ID) {
            val named = playbackResolver.sourcesFrom(
                zmEpisodeUrl = episodeUrl,
                sourceId = sourceId,
                fast = fast,
                category = cut,
            )
            val parsed = ZmodeIds.parseEpisode(episodeUrl)
            val explicitlySelected = parsed != null && matcher.sourceForTitle(parsed.show) == sourceId
            if (named.isNotEmpty() || explicitlySelected) return named
        }
        return playbackResolver.sources(episodeUrl, fast = fast, category = cut)
    }

    suspend fun sourcesWhere(
        episodeUrl: String,
        accept: (List<VideoSource>) -> Boolean,
    ): FilteredStreamsResult {
        val r = playbackResolver.resolveForPlayback(
            zmEpisodeUrl = episodeUrl,
            accept = accept,
            category = cutFor(episodeUrl),
        )
        return FilteredStreamsResult(streams = r.streams, sourceId = r.match.sourceId)
    }

    override suspend fun polledSources(
        episodeUrl: String,
        sourceId: String?,
    ): PolledSourcesResult = playbackResolver.polledSources(
        zmEpisodeUrl = episodeUrl,
        category = cutFor(episodeUrl),
    )

    suspend fun titleFor(c: ZCanonical): TitleLookupResult {
        titles[c.key]?.let { return it }
        val d = if (isTmdb(c.kind)) {
            viaVideo(treatAsFailure = { it.title.isBlank() }) { it.detail(c) }
        } else {
            viaAnime { it.detail(c) }
        }
        val t = TitleLookupResult(title = d.title, alt = d.englishTitle, malId = d.malId)
        titles[c.key] = t
        return t
    }

    private fun rememberItem(i: MediaItem) {
        val c = ZmodeIds.parseShow(i.url) ?: return
        titles[c.key] = TitleLookupResult(title = i.title, alt = i.englishTitle, malId = i.malId)
    }
}
