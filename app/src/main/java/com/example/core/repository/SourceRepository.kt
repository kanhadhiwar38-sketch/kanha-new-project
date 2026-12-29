/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/repository/source_repository.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import android.util.Log
import com.example.core.di.sl
import com.example.core.i18n.defaultSourceLangs
import com.example.core.i18n.sourceLangVisible
import com.example.core.logging.AppLogger
import com.example.core.models.BrowseMore
import com.example.core.models.ChapterText
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.PageImage
import com.example.core.models.VideoSource
import com.example.core.prefs.AnimeLangPrefs
import com.example.core.prefs.LangPrefs
import com.example.core.prefs.MangaLangPrefs
import com.example.core.state.ActiveSourceCubit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.Objects
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "SourceRepository"

private data class RawSourceEntry(
    val id: String,
    val name: String,
    val lang: String? = null,
)

private data class TimedPrefetch(
    val atMs: Long,
    val deferred: Deferred<List<VideoSource>>,
)

private data class TimedResolvedSources(
    val atMs: Long,
    val sources: List<VideoSource>,
)

private data class TimedSearchEntry(
    val atMs: Long,
    val items: List<MediaItem>,
    val outcome: SourceOutcome,
)

/**
 * One chapter's page list plus when it was fetched — see [SourceRepository.pageListCache]
 * for why it expires after 10 minutes.
 */
private class CachedPages(
    val pages: List<PageImage>,
    val atMs: Long,
) {
    fun isStale(nowMs: Long): Boolean = (nowMs - atMs) > SourceRepository.PAGE_CACHE_TTL_MS
}

/**
 * Facade over the active provider runtime for the UI layer.
 * The active source is driven by [activeSource] so callers can switch at
 * runtime without recreating the repository.
 */
open class SourceRepository(
    private val manager: ProviderManagerBridge,
    private val csManager: CloudStreamManagerBridge,
    private val aniManager: AniyomiManagerBridge,
    private val activeSource: ActiveSourceCubit,
    private val prefs: SourceRepoPlaybackPrefs,
    private val mihonManager: MihonManagerBridge = MihonManagerBridge.Empty,
    private val lnrManager: LnReaderManagerBridge? = null,
    private val mangayomiManager: MangayomiManagerBridge? = null,
    private val mangaLangs: MangaLangPrefs? = null,
    private val animeLangs: AnimeLangPrefs? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : CatalogueRepository {

    private val lock = Any()

    /**
     * Prefetch cache: `sourceId|episodeUrl` -> an in-flight/complete fast
     * resolution started on the detail screen, so "tap Play" reuses work already
     * done. Consumed once per key by the next fast [sources] call; never used by
     * downloads (`fast = false`).
     */
    private val prefetchCache = HashMap<String, TimedPrefetch>()

    /**
     * Resolved-source cache: `sourceId|episodeUrl` -> fast-resolved sources +
     * timestamp. Persists across re-opens for [RESOLVED_TTL_MS] (mirrors
     * CloudStream's 20-minute link cache). Cleared by [invalidateSources].
     */
    private val resolvedCache = HashMap<String, TimedResolvedSources>()

    /**
     * Fast lookups running right now, so a second caller for the same episode
     * waits for the first instead of starting a duplicate.
     */
    private val fastLookups = HashMap<String, Deferred<List<VideoSource>>>()

    /**
     * How long a caller waits on someone else's lookup before doing its own.
     * Bounds the cost when that lookup is slow or never answers.
     */
    var fastJoinWaitMs: Long = DEFAULT_FAST_JOIN_WAIT_MS

    /**
     * Bumped by every [invalidateSources], so a caller waiting on a lookup when
     * a reload happened knows its answer predates the reload.
     */
    private val reloads = AtomicInteger(0)

    /**
     * Search result cache (opt-in via [searchStatus]'s `cache` flag) + in-flight
     * dedup. Only successful outcomes ([SourceOutcome.OK] / [SourceOutcome.EMPTY])
     * are cached.
     */
    private val searchCache = HashMap<String, TimedSearchEntry>()
    private val searchInflight = HashMap<String, Deferred<SearchStatusResult>>()
    private var searchSourcesSig: String = ""

    /** Cached answer for [pickableSources] and the fingerprint it was built from. */
    private var pickableCache: List<LoadedSource>? = null
    private var pickableKey: Int? = null

    /**
     * In-memory short-lived page lists (max [PAGE_CACHE_MAX], TTL [PAGE_CACHE_TTL_MS])
     * plus in-flight dedup for concurrent chapter fetches.
     */
    private val pageFetches = HashMap<String, Deferred<List<PageImage>>>()
    private val pageListCache = LinkedHashMap<String, CachedPages>()

    private fun prefetchKey(url: String, sourceId: String?): String =
        "${sourceId ?: activeSource.state}|$url"

    private fun searchKey(
        sourceId: String,
        query: String,
        category: String,
        filtersJson: String?,
        page: Int,
    ): String =
        "$sourceId|${query.trim().lowercase(Locale.ROOT)}|$category|${filtersJson ?: ""}|$page"

    /**
     * Drop the search cache when the set of loaded sources changed since the last
     * call (added, removed, or enabled/disabled). Cheap; call once before a search batch.
     */
    override fun syncSearchCache() {
        val sig = loadedSources.joinToString(",") { it.id }
        synchronized(lock) {
            if (sig != searchSourcesSig) {
                searchCache.clear()
                searchInflight.clear()
                searchSourcesSig = sig
            }
        }
    }

    /** The currently-active source identifier. */
    override val sourceId: String
        get() = activeSource.state

    private val hasNuvio: Boolean
        get() = sl.isRegistered<NuvioProviderBridge>() &&
            sl.isRegistered<NuvioManagerBridge>() &&
            sl.get<NuvioManagerBridge>().hasEnabledScrapers

    /**
     * Everything [pickableSources] reads, hashed cheaply without building records
     * or walking registry storage.
     */
    private val pickableFingerprint: Int
        get() {
            val parts = ArrayList<Any>(12)
            parts.add(manager.all.map { it.sourceId }.hashCode())
            parts.add(csManager.enabled.map { it.sourceId }.hashCode())
            parts.add(aniManager.all.map { it.sourceId }.hashCode())
            parts.add(mihonManager.all.map { it.sourceId }.hashCode())
            parts.add((lnrManager?.installedSources?.map { it.id } ?: emptyList()).hashCode())
            parts.add(mangayomiManager?.revision ?: 0)
            if (hasNuvio) {
                parts.add(sl.get<NuvioManagerBridge>().revision)
            }
            parts.add(if (sl.isRegistered<StremioManagerBridge>()) sl.get<StremioManagerBridge>().revision else 0)
            parts.add(prefs.showNsfwAniyomi)
            parts.add(prefs.nsfwSources)
            parts.add(if (sl.isRegistered<ProviderRegistryBridge>()) sl.get<ProviderRegistryBridge>().revision else 0)
            return Objects.hash(*parts.toTypedArray())
        }

    /**
     * Every installed, enabled, non-hidden source — including ones the language
     * preference narrows out of [loadedSources]. For explicit per-title pickers
     * only; browse and search must keep using [loadedSources].
     */
    val pickableSources: List<LoadedSource>
        get() {
            val key = pickableFingerprint
            synchronized(lock) {
                val hit = pickableCache
                if (hit != null && key == pickableKey) return hit
            }

            val raw = rawSources(narrowByLang = false)
            val seenIds = raw.mapTo(HashSet()) { it.id }
            val registryOnly = ArrayList<RawSourceEntry>()
            if (sl.isRegistered<ProviderRegistryBridge>()) {
                for (entry in sl.get<ProviderRegistryBridge>().getAll()) {
                    if (entry.enabled && seenIds.add(entry.name)) {
                        registryOnly.add(
                            RawSourceEntry(
                                id = entry.name,
                                name = entry.displayName.ifEmpty { entry.name },
                                lang = null,
                            ),
                        )
                    }
                }
            }

            val named = disambiguateNames(raw + registryOnly).toMutableList()
            if (hasNuvio && named.none { SourceRepositoryHooks.isNuvioId(it.id) }) {
                named.add(
                    LoadedSource(
                        id = SourceRepositoryHooks.nuvioSourceId,
                        name = sl.get<NuvioProviderBridge>().displayName,
                    ),
                )
            }

            Log.d(
                TAG,
                "[source-repo] pickableSources · js=${manager.all.size} " +
                    "cs=${csManager.enabled.size} ani=${aniManager.all.size} " +
                    "mihon=${mihonManager.all.size} " +
                    "lnr=${lnrManager?.installedSources?.size ?: 0} " +
                    "registrySupplement=${registryOnly.size} -> ${named.size} pickable (rebuilt)",
            )

            val result = named.toList()
            synchronized(lock) {
                pickableKey = key
                pickableCache = result
            }
            return result
        }

    override val loadedSources: List<LoadedSource>
        get() = disambiguateNames(rawSources(narrowByLang = true))

    /**
     * Disambiguates same-named sources by appending their language code, and
     * collapses duplicate ids (first wins).
     */
    private fun disambiguateNames(raw: List<RawSourceEntry>): List<LoadedSource> {
        val counts = HashMap<String, Int>()
        for (s in raw) {
            counts[s.name] = (counts[s.name] ?: 0) + 1
        }
        val seen = HashSet<String>()
        val out = ArrayList<LoadedSource>(raw.size)
        for (s in raw) {
            if (!seen.add(s.id)) continue
            val lang = s.lang
            val label = if ((counts[s.name] ?: 0) > 1 && !lang.isNullOrEmpty()) {
                "${s.name} (${lang.uppercase(Locale.ROOT)})"
            } else {
                s.name
            }
            out.add(LoadedSource(id = s.id, name = label))
        }
        return out
    }

    /**
     * The language set to filter by: an unset preference falls back to
     * [defaultSourceLangs], not "no filtering". Returns `null` only when [prefs]
     * itself is absent.
     */
    private fun langsFor(langPrefs: LangPrefs?): Set<String>? {
        if (langPrefs == null) return null
        val set = langPrefs.enabled
        if (set != null) return set
        return try {
            defaultSourceLangs()
        } catch (_: Throwable) {
            setOf("en")
        }
    }

    private fun langOk(lang: String?, enabled: Set<String>?): Boolean =
        enabled == null || sourceLangVisible(lang ?: "", enabled)

    private fun rawSources(narrowByLang: Boolean): List<RawSourceEntry> {
        val out = ArrayList<RawSourceEntry>()
        if (sl.isRegistered<StremioManagerBridge>() &&
            sl.get<StremioManagerBridge>().enabled.isNotEmpty()
        ) {
            out.add(RawSourceEntry(id = SourceRepositoryHooks.stremioSourceId, name = "Stremio"))
        }
        for (p in manager.all) {
            out.add(RawSourceEntry(id = p.sourceId, name = p.displayName))
        }
        for (p in csManager.enabled) {
            out.add(RawSourceEntry(id = p.sourceId, name = p.displayName))
        }
        val animeEnabledLangs = if (narrowByLang) langsFor(animeLangs) else null
        for (p in aniManager.all) {
            if (!SourceRepositoryHooks.aniyomiNsfwVisible(p, prefs.showNsfwAniyomi)) continue
            val lang = if (p is AniyomiProviderBridge) p.info.lang else null
            if (narrowByLang && !langOk(lang, animeEnabledLangs)) continue
            out.add(RawSourceEntry(id = p.sourceId, name = p.displayName, lang = lang))
        }
        val mangaEnabledLangs = if (narrowByLang) langsFor(mangaLangs) else null
        for (p in mihonManager.all) {
            if (p.info.nsfw && !prefs.nsfwSources) continue
            if (narrowByLang && !langOk(p.info.lang, mangaEnabledLangs)) continue
            out.add(RawSourceEntry(id = p.sourceId, name = p.displayName, lang = p.info.lang))
        }
        if (lnrManager != null) {
            for (s in lnrManager.installedSources) {
                out.add(RawSourceEntry(id = s.id, name = s.name))
            }
        }
        if (mangayomiManager != null) {
            for (p in mangayomiManager.all) {
                if (p.source.isNsfw && !prefs.nsfwSources) continue
                out.add(
                    RawSourceEntry(
                        id = p.sourceId,
                        name = p.displayName,
                        lang = p.source.language,
                    ),
                )
            }
        }
        return out
    }

    /**
     * Base site URL for a source. For Mihon/Aniyomi/LNReader/Mangayomi this
     * turns a relative item URL into an absolute web link; for CloudStream/JS it
     * powers Cloudflare-solve and open-in-browser actions.
     */
    fun baseUrlFor(sourceId: String): String {
        val override = domainOverride(sourceId)
        if (override != null) return override
        val m = mihonManager.get(sourceId)
        if (m != null) return m.info.baseUrl
        val l = lnrManager?.get(sourceId)
        if (l != null) return l.site
        val mg = mangayomiManager?.get(sourceId)
        if (mg != null) return mg.source.baseUrl.toString()
        val a = aniManager.get(sourceId)
        if (a is AniyomiProviderBridge) return a.info.baseUrl
        val c = csManager.get(sourceId)
        return if (c is CloudStreamProviderBridge) c.mainUrl else ""
    }

    /**
     * URL to target when solving Cloudflare for [sourceId]:
     * 1. User domain override (`SourceDomainOverrides`).
     * 2. Host flagged by `CfSolveNeeded`.
     * 3. Live CloudStream `MainAPI.mainUrl`.
     * 4. Cached [baseUrlFor] value.
     */
    suspend fun cfSolveTargetFor(sourceId: String): String? {
        val override = domainOverride(sourceId)
        if (override != null) return override
        val flagged = SourceRepositoryHooks.cfSolveUrlFor(sourceId)
        if (!flagged.isNullOrEmpty()) return flagged
        val c = csManager.get(sourceId)
        if (c is CloudStreamProviderBridge) {
            val live = SourceRepositoryHooks.csPluginLiveMainUrl(c.hostKey)
            if (!live.isNullOrEmpty()) return live
        }
        val cached = baseUrlFor(sourceId)
        return cached.ifEmpty { null }
    }

    private fun domainOverride(sourceId: String): String? =
        if (sl.isRegistered<SourceDomainOverrides>()) {
            sl.get<SourceDomainOverrides>().get(sourceId)
        } else {
            null
        }

    /**
     * Best-effort language code for display only (never used for filtering).
     */
    fun languageFor(sourceId: String): String? {
        val a = aniManager.get(sourceId)
        if (a is AniyomiProviderBridge) return a.info.lang.ifEmpty { null }
        val m = mihonManager.get(sourceId)
        if (m != null) return m.info.lang.ifEmpty { null }
        val mg = mangayomiManager?.get(sourceId)
        if (mg != null) return mg.source.language.ifEmpty { null }
        return null
    }

    /** Human-friendly name for a source id (falls back to the id itself). */
    override fun displayName(sourceId: String): String {
        if (SourceRepositoryHooks.isNuvioId(sourceId) && sl.isRegistered<NuvioManagerBridge>()) {
            return sl.get<NuvioManagerBridge>().targetName(sourceId) ?: sourceId
        }
        if (isCloudStream(sourceId)) return csManager.get(sourceId)?.displayName ?: sourceId
        if (isAniyomi(sourceId)) return aniManager.get(sourceId)?.displayName ?: sourceId
        if (isMihon(sourceId)) return mihonManager.get(sourceId)?.displayName ?: sourceId
        if (isLnReader(sourceId)) return lnrManager?.get(sourceId)?.displayName ?: sourceId
        if (isMangayomi(sourceId)) return mangayomiManager?.get(sourceId)?.displayName ?: sourceId
        if (isStremio(sourceId)) return "Stremio"
        return manager.get(sourceId)?.displayName ?: sourceId
    }

    /**
     * True when [sourceId] resolves to an installed/enabled provider on this device.
     * For JS providers also checks [ProviderRegistryBridge] (TV may skip eager loadAll).
     */
    override fun hasSource(sourceId: String): Boolean {
        if (SourceRepositoryHooks.isNuvioId(sourceId)) {
            return hasNuvio && sl.get<NuvioManagerBridge>().hasTarget(sourceId)
        }
        if (isCloudStream(sourceId)) return csManager.resolveCompatible(sourceId) != null
        if (isAniyomi(sourceId)) return aniManager.get(sourceId) != null
        if (isMihon(sourceId)) return mihonManager.get(sourceId) != null
        if (isLnReader(sourceId)) return lnrManager?.get(sourceId) != null
        if (isMangayomi(sourceId)) return mangayomiManager?.get(sourceId) != null
        if (isStremio(sourceId)) {
            return sl.isRegistered<StremioProviderBridge>() &&
                sl.isRegistered<StremioManagerBridge>() &&
                sl.get<StremioManagerBridge>().enabled.isNotEmpty()
        }
        if (manager.get(sourceId) != null) return true
        if (sl.isRegistered<ProviderRegistryBridge>()) {
            val entry = sl.get<ProviderRegistryBridge>().entryFor(sourceId)
            if (entry != null && entry.enabled) return true
        }
        return false
    }

    /**
     * Loads an installed JS provider on demand when its runtime isn't ready.
     * Non-JS sources return `true` immediately.
     */
    suspend fun ensureSourceLoaded(sourceId: String): Boolean {
        if (SourceRepositoryHooks.isNuvioId(sourceId)) return hasSource(sourceId)
        if (isCloudStream(sourceId) ||
            isAniyomi(sourceId) ||
            isMihon(sourceId) ||
            isLnReader(sourceId) ||
            isMangayomi(sourceId) ||
            isStremio(sourceId)
        ) {
            return true
        }
        if (manager.get(sourceId) != null) return true
        if (!sl.isRegistered<ProviderRegistryBridge>()) return false
        return try {
            sl.get<ProviderRegistryBridge>().ensureRuntimeLoaded(sourceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[source-repo] ensureSourceLoaded failed for $sourceId: ${e.message}")
            false
        }
    }

    private fun providerFor(id: String?): BaseProviderBridge {
        val resolved = id ?: activeSource.state
        val p: BaseProviderBridge? = when {
            SourceRepositoryHooks.isNuvioId(resolved) ->
                if (hasSource(resolved)) sl.get<NuvioProviderBridge>().forSource(resolved) else null
            isCloudStream(resolved) -> csManager.resolveCompatible(resolved)
            isAniyomi(resolved) -> aniManager.get(resolved)
            isMihon(resolved) -> mihonManager.get(resolved)
            isLnReader(resolved) -> lnrManager?.get(resolved)
            isMangayomi(resolved) -> mangayomiManager?.get(resolved)
            isStremio(resolved) ->
                if (sl.isRegistered<StremioProviderBridge>()) sl.get<StremioProviderBridge>() else null
            else -> manager.get(resolved)
        }
        return p ?: throw IllegalStateException("Provider not loaded: $resolved")
    }

    private suspend fun providerReady(id: String?): BaseProviderBridge {
        val resolved = id ?: activeSource.state
        ensureSourceLoaded(resolved)
        return providerFor(resolved)
    }

    suspend fun popular(
        category: String = "sub",
        dateRange: Int = 7,
        page: Int = 1,
        sourceId: String? = null,
    ): List<MediaItem> = providerReady(sourceId).popular(category, dateRange, page)

    /**
     * CloudStream-style Home: returns provider's named rows (empty rows dropped),
     * or synthesizes the legacy three rows from [popular] when `getHome` returns null.
     */
    override suspend fun home(
        category: String,
        sourceId: String?,
    ): List<HomeSection> {
        val provider = providerReady(sourceId)
        val sections = provider.getHome(category)
        if (sections != null) {
            return sections.filter { it.items.isNotEmpty() }
        }
        val results = coroutineScope {
            listOf(
                async { safePopular(provider, category, dateRange = 1) },
                async { safePopular(provider, category, dateRange = 30) },
                async { safePopular(provider, category, dateRange = 0) },
            ).awaitAll()
        }
        return listOf(
            HomeSection(title = "Trending Now", items = results[0]),
            HomeSection(title = "Popular This Month", items = results[1]),
            HomeSection(title = "All-Time Favorites", items = results[2]),
        ).filter { it.items.isNotEmpty() }
    }

    private suspend fun safePopular(
        provider: BaseProviderBridge,
        category: String,
        dateRange: Int,
    ): List<MediaItem> = try {
        provider.popular(category = category, dateRange = dateRange)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }

    /**
     * Fetches the next [page] of a paginable Home row, routing on [BrowseMore.kind].
     * Never throws — failures degrade to an empty list so scroll stops cleanly.
     */
    suspend fun browseMore(more: BrowseMore, page: Int): List<MediaItem> = try {
        if (more.kind == "stremio_catalog") {
            if (!sl.isRegistered<StremioProviderBridge>()) return emptyList()
            val raw = more.categoryId ?: return emptyList()
            val handle = JSONObject(raw)
            sl.get<StremioProviderBridge>().catalogPage(
                installationId = handle.getString("i"),
                type = handle.getString("t"),
                catalogId = handle.getString("c"),
                page = page,
            )
        } else {
            val p = providerReady(more.sourceId)
            when (more.kind) {
                "ani_popular" -> p.popular(page = page)
                "ani_latest" -> if (p is AniyomiProviderBridge) p.latest(page) else emptyList()
                "mihon_popular" -> p.popular(page = page)
                "mihon_latest" -> if (p is MihonProviderBridge) p.latest(page) else emptyList()
                "lnr_popular" -> p.popular(page = page)
                "mg_popular" -> p.popular(page = page)
                "mg_latest" -> if (p is MangayomiProviderBridge) p.latest(page) else emptyList()
                "cs_mainpage" -> if (p is CloudStreamProviderBridge && more.categoryId != null) {
                    p.browseMainPage(more.categoryId, page)
                } else {
                    emptyList()
                }
                "js_home" -> if (p is JsProviderBridge && more.categoryId != null) {
                    p.getHomePage(more.categoryId, page)
                } else {
                    emptyList()
                }
                else -> emptyList()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }

    override suspend fun search(
        query: String,
        category: String,
        sourceId: String?,
    ): List<MediaItem> = providerReady(sourceId).search(query, 1, category)

    /**
     * Status-reporting search for source health and cross-source search.
     * Never throws — maps failures into [SourceOutcome]. When [cache] is true,
     * uses [SEARCH_TTL_MS] cache + in-flight dedup (caching OK/EMPTY only).
     */
    override suspend fun searchStatus(
        query: String,
        category: String,
        sourceId: String?,
        filtersJson: String?,
        cache: Boolean,
        page: Int,
    ): SearchStatusResult {
        val resolved = sourceId ?: activeSource.state
        if (!cache) {
            return searchStatusUncached(query, category, resolved, filtersJson, page)
        }
        val key = searchKey(resolved, query, category, filtersJson, page)
        val deferred: Deferred<SearchStatusResult>
        val owner: Boolean
        synchronized(lock) {
            val hit = searchCache[key]
            if (hit != null && (clockMs() - hit.atMs) < SEARCH_TTL_MS) {
                return SearchStatusResult(items = hit.items, outcome = hit.outcome)
            }
            val existing = searchInflight[key]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                owner = true
                deferred = scope.async {
                    val res = searchStatusUncached(query, category, resolved, filtersJson, page)
                    if (res.outcome == SourceOutcome.OK || res.outcome == SourceOutcome.EMPTY) {
                        synchronized(lock) {
                            searchCache[key] = TimedSearchEntry(
                                atMs = clockMs(),
                                items = res.items,
                                outcome = res.outcome,
                            )
                        }
                    }
                    res
                }
                searchInflight[key] = deferred
            }
        }
        return try {
            deferred.await()
        } finally {
            if (owner) {
                synchronized(lock) {
                    if (searchInflight[key] === deferred) searchInflight.remove(key)
                }
            }
        }
    }

    private suspend fun searchStatusUncached(
        query: String,
        category: String,
        sourceId: String,
        filtersJson: String?,
        page: Int,
    ): SearchStatusResult = try {
        if (isCloudStream(sourceId)) {
            val p = csManager.get(sourceId)
            if (p !is CloudStreamProviderBridge) {
                SearchStatusResult(emptyList(), SourceOutcome.ERROR)
            } else {
                val r = p.searchWithStatus(query)
                if (r.error != null) {
                    SearchStatusResult(r.items, outcomeFromError(r.error))
                } else {
                    SearchStatusResult(
                        items = r.items,
                        outcome = if (r.items.isEmpty()) SourceOutcome.EMPTY else SourceOutcome.OK,
                    )
                }
            }
        } else {
            val provider = providerReady(sourceId)
            val items = when {
                isAniyomi(sourceId) && provider is AniyomiProviderBridge ->
                    provider.search(query, page, category, filtersJson)
                isMihon(sourceId) && provider is MihonProviderBridge ->
                    provider.search(query, page, category, filtersJson)
                isMangayomi(sourceId) && provider is MangayomiProviderBridge ->
                    provider.search(query, page, category, filtersJson)
                else -> provider.search(query, page, category)
            }
            SearchStatusResult(
                items = items,
                outcome = if (items.isEmpty()) SourceOutcome.EMPTY else SourceOutcome.OK,
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        SearchStatusResult(emptyList(), outcomeFromError(e.toString()))
    }

    suspend fun aniFilters(sourceId: String): List<Any> {
        if (!isAniyomi(sourceId)) return emptyList()
        val p = providerFor(sourceId)
        return if (p is AniyomiProviderBridge) p.getFilters() else emptyList()
    }

    suspend fun mangayomiFilters(sourceId: String): List<Map<String, Any?>> {
        val provider = mangayomiManager?.get(sourceId) ?: return emptyList()
        return try {
            provider.getFilters()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun mihonFilters(sourceId: String): List<Any> {
        if (!isMihon(sourceId)) return emptyList()
        val p = providerFor(sourceId)
        return if (p is MihonProviderBridge) p.getFilters() else emptyList()
    }

    override suspend fun detail(
        url: String,
        category: String,
        sourceId: String?,
        onPartial: ((MediaDetail) -> Unit)?,
        abandoned: (() -> Boolean)?,
    ): MediaDetail {
        val startMs = clockMs()
        val sid = sourceId ?: activeSource.state
        AppLogger.instance.log("[detail] source fetch start sourceId=$sid url=$url")
        return try {
            val p = providerReady(sourceId)
            val d = if (p is JsProviderBridge) {
                p.getDetail(url, category = category, abandoned = abandoned)
            } else {
                p.getDetail(url, category = category)
            }
            AppLogger.instance.log(
                "[detail] source fetch done title=\"${d.title}\" " +
                    "eps=${d.episodes.size} ${clockMs() - startMs}ms",
            )
            val ordered = normalizeEpisodeOrder(d.episodes)
            if (ordered === d.episodes) d else d.copy(episodes = ordered)
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[detail] source fetch failed ${clockMs() - startMs}ms: $e",
                level = "E",
            )
            AppLogger.instance.logError(e)
            throw e
        }
    }

    override suspend fun clearHttpCache() {
        SourceRepositoryHooks.clearMihonHttpCache()
    }

    override suspend fun episodes(
        url: String,
        category: String,
        sourceId: String?,
    ): List<Episode> = normalizeEpisodeOrder(providerReady(sourceId).getEpisodes(url, category))

    /**
     * Links resolved so far for [episodeUrl], plus whether more may arrive.
     * CloudStream sources only — others report `done = true` immediately.
     */
    override suspend fun polledSources(
        episodeUrl: String,
        sourceId: String?,
    ): PolledSourcesResult {
        val provider = providerFor(sourceId)
        if (provider !is CloudStreamProviderBridge) {
            return PolledSourcesResult(emptyList(), done = true)
        }
        return try {
            provider.pollVideoSources(episodeUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            PolledSourcesResult(emptyList(), done = true)
        }
    }

    /**
     * Resolve playable sources. When [fast] is true (playback), checks:
     * 1. One-shot prefetch started on the detail screen ([PREFETCH_TTL_MS]).
     * 2. Persistent TTL cache ([RESOLVED_TTL_MS]).
     * 3. Any in-flight fast lookup (waits up to [fastJoinWaitMs]).
     * 4. Fresh resolve (stored back into [resolvedCache] if not invalidated).
     */
    override suspend fun sources(
        episodeUrl: String,
        sourceId: String?,
        fast: Boolean,
    ): List<VideoSource> {
        if (!fast) {
            return providerReady(sourceId).getVideoSources(episodeUrl, fast = false)
        }

        val key = prefetchKey(episodeUrl, sourceId)

        // 1. One-shot prefetch started on the detail screen.
        val prefetched = synchronized(lock) { prefetchCache.remove(key) }
        if (prefetched != null && (clockMs() - prefetched.atMs) < PREFETCH_TTL_MS) {
            val cached = try {
                prefetched.deferred.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            if (cached.isNotEmpty()) {
                synchronized(lock) {
                    resolvedCache[key] = TimedResolvedSources(clockMs(), cached)
                }
                return cached
            }
        }

        // 2. Persistent TTL cache -> instant re-open of a recent episode.
        synchronized(lock) {
            val hit = resolvedCache[key]
            if (hit != null && hit.sources.isNotEmpty() && (clockMs() - hit.atMs) < RESOLVED_TTL_MS) {
                return hit.sources
            }
        }

        // 3. Resolve provider before checking/registering in-flight lookup.
        val provider = providerReady(sourceId)
        val running = synchronized(lock) { fastLookups[key] }
        if (running != null) {
            val reloadsSnapshot = reloads.get()
            val joined = withTimeoutOrNull(fastJoinWaitMs) {
                try {
                    running.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            } ?: emptyList()
            if (joined.isNotEmpty() && reloadsSnapshot == reloads.get()) {
                return joined
            }
        }

        // 4. Fresh resolve -> cache if not overtaken by invalidateSources().
        val deferred = scope.async { provider.getVideoSources(episodeUrl, fast = true) }
        synchronized(lock) { fastLookups[key] = deferred }
        return try {
            val fresh = deferred.await()
            synchronized(lock) {
                if (fresh.isNotEmpty() && fastLookups[key] === deferred) {
                    resolvedCache[key] = TimedResolvedSources(clockMs(), fresh)
                }
            }
            fresh
        } finally {
            synchronized(lock) {
                if (fastLookups[key] === deferred) fastLookups.remove(key)
            }
        }
    }

    /**
     * Manga leaf — ordered page images for [chapterUrl]. Prefers a completed
     * local download, then the 10-minute in-memory LRU cache, then shares any
     * in-flight fetch before calling [ReadingProviderBridge.getPages].
     */
    suspend fun pages(chapterUrl: String, sourceId: String? = null): List<PageImage> {
        val local = localPages(chapterUrl, sourceId)
        if (local != null) return local

        val key = "${sourceId ?: activeSource.state}|$chapterUrl"
        val now = clockMs()
        synchronized(lock) {
            val hit = pageListCache[key]
            if (hit != null && !hit.isStale(now)) return hit.pages
        }

        val p = providerReady(sourceId)
        val existing: Deferred<List<PageImage>>
        val owner: Boolean
        synchronized(lock) {
            val inFlight = pageFetches[key]
            if (inFlight != null) {
                existing = inFlight
                owner = false
            } else {
                if (p !is ReadingProviderBridge) {
                    throw UnsupportedOperationException("${p.sourceId} does not support reading content")
                }
                owner = true
                existing = scope.async { fetchPages(p, key, chapterUrl) }
                pageFetches[key] = existing
            }
        }
        return try {
            existing.await()
        } finally {
            if (owner) {
                synchronized(lock) {
                    if (pageFetches[key] === existing) pageFetches.remove(key)
                }
            }
        }
    }

    private suspend fun fetchPages(
        p: ReadingProviderBridge,
        key: String,
        chapterUrl: String,
    ): List<PageImage> {
        val started = clockMs()
        val fetched = p.getPages(chapterUrl)
        val ms = clockMs() - started
        Log.d(TAG, "[reader] ${fetched.size} pages in ${ms}ms · $chapterUrl")
        if (fetched.isNotEmpty()) rememberPages(key, fetched)
        return fetched
    }

    private fun rememberPages(key: String, pages: List<PageImage>) {
        synchronized(lock) {
            pageListCache.remove(key)
            pageListCache[key] = CachedPages(pages, clockMs())
            while (pageListCache.size > PAGE_CACHE_MAX) {
                val oldest = pageListCache.keys.firstOrNull() ?: break
                pageListCache.remove(oldest)
            }
        }
    }

    /**
     * Fetches a chapter's pages into the cache silently (next-chapter prewarm).
     */
    suspend fun warmPages(chapterUrl: String, sourceId: String? = null) {
        val key = "${sourceId ?: activeSource.state}|$chapterUrl"
        val now = clockMs()
        synchronized(lock) {
            val hit = pageListCache[key]
            if (hit != null && !hit.isStale(now)) return
        }
        try {
            pages(chapterUrl, sourceId = sourceId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private suspend fun localPages(
        chapterUrl: String,
        sourceId: String?,
    ): List<PageImage>? {
        if (!sl.isRegistered<ChapterDownloadStoreBridge>()) return null
        return try {
            val store = sl.get<ChapterDownloadStoreBridge>()
            val rec = store.get(
                SourceRepositoryHooks.chapterDownloadIdFor(sourceId ?: activeSource.state, chapterUrl),
            ) ?: return null
            if (rec.status != ChapterDownloadStatusBridge.DONE) return null
            val paths = store.localPages(rec)
            if (paths.isEmpty()) null else paths.map { PageImage(url = it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Novel leaf — chapter HTML text for [chapterUrl]. Prefers a completed local
     * download (returning its folder for relative `<img>` resolution).
     */
    suspend fun chapterText(chapterUrl: String, sourceId: String? = null): ChapterText {
        if (sl.isRegistered<ChapterDownloadStoreBridge>()) {
            try {
                val store = sl.get<ChapterDownloadStoreBridge>()
                val rec = store.get(
                    SourceRepositoryHooks.chapterDownloadIdFor(
                        sourceId ?: activeSource.state,
                        chapterUrl,
                    ),
                )
                if (rec != null && rec.status == ChapterDownloadStatusBridge.DONE) {
                    val html = store.localText(rec)
                    if (!html.isNullOrEmpty()) {
                        val folder = rec.textPath?.let { File(it).parent }
                            ?: store.dirFor(rec).path
                        return ChapterText(html = html, folder = folder)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // fall through to network
            }
        }
        val p = providerReady(sourceId)
        if (p !is ReadingProviderBridge) {
            throw UnsupportedOperationException("${p.sourceId} does not support reading content")
        }
        return p.getText(chapterUrl)
    }

    /**
     * Drop cached fast-resolution for an episode so the next [sources] call
     * re-scrapes fresh links.
     */
    fun invalidateSources(
        episodeUrl: String,
        sourceId: String? = null,
        includePrefetch: Boolean = false,
    ) {
        val key = prefetchKey(episodeUrl, sourceId)
        val hadResolved: Boolean
        val hadPrefetch: Boolean
        synchronized(lock) {
            hadResolved = resolvedCache.remove(key) != null
            fastLookups.remove(key)
            reloads.incrementAndGet()
            hadPrefetch = includePrefetch && prefetchCache.remove(key) != null
        }
        val prefetchLabel = when {
            hadPrefetch -> "cleared"
            includePrefetch -> "none"
            else -> "kept"
        }
        AppLogger.instance.log(
            "[links] invalidate ${shortUrl(episodeUrl)} " +
                "resolved=${if (hadResolved) "cleared" else "none"} prefetch=$prefetchLabel",
        )
    }

    /**
     * Fire-and-forget background resolution for [episodeUrl] deduped within [PREFETCH_TTL_MS].
     */
    fun prefetch(episodeUrl: String, sourceId: String? = null) {
        val key = prefetchKey(episodeUrl, sourceId)
        val now = clockMs()
        synchronized(lock) {
            val existing = prefetchCache[key]
            if (existing != null && (now - existing.atMs) < PREFETCH_TTL_MS) return
        }
        val provider = try {
            providerFor(sourceId)
        } catch (_: Throwable) {
            return
        }
        val deferred = scope.async {
            try {
                provider.getVideoSources(episodeUrl, fast = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        synchronized(lock) {
            prefetchCache[key] = TimedPrefetch(atMs = now, deferred = deferred)
        }
    }

    companion object {
        const val PREFETCH_TTL_MS = 2 * 60_000L
        const val RESOLVED_TTL_MS = 20 * 60_000L
        const val DEFAULT_FAST_JOIN_WAIT_MS = 6_000L
        const val SEARCH_TTL_MS = 3 * 60_000L
        const val PAGE_CACHE_TTL_MS = 10 * 60_000L
        const val PAGE_CACHE_MAX = 12

        fun isCloudStream(id: String): Boolean = id.startsWith("cs:")
        fun isAniyomi(id: String): Boolean = id.startsWith("ani:")
        fun isMihon(id: String): Boolean = id.startsWith("mihon:")
        fun isLnReader(id: String): Boolean = id.startsWith("lnr:")
        fun isMangayomi(id: String): Boolean = id.startsWith("mg:")
        fun isStremio(id: String): Boolean = id == SourceRepositoryHooks.stremioSourceId

        /** Ecosystem tag prefix matching the source picker; null for default JS providers. */
        fun ecosystemTag(id: String): String? = when {
            isCloudStream(id) -> "CS"
            isAniyomi(id) -> "Ani"
            isMihon(id) -> "Mihon"
            isLnReader(id) -> "LNReader"
            isMangayomi(id) -> "Mangayomi"
            else -> null
        }

        private fun outcomeFromError(message: String): SourceOutcome {
            val m = message.lowercase(Locale.ROOT)
            if (m.contains("timed out") || m.contains("timeout") || m.contains("deadline")) {
                return SourceOutcome.TIMEOUT
            }
            if (m.contains("cloudflare") ||
                m.contains("cf_clearance") ||
                m.contains("challenge") ||
                m.contains("403") ||
                m.contains("forbidden") ||
                m.contains("blocked") ||
                m.contains("captcha")
            ) {
                return SourceOutcome.BLOCKED
            }
            return SourceOutcome.ERROR
        }

        private fun shortUrl(url: String): String {
            val path = url.substringBefore('?')
            return if (path.length <= 42) path else "…${path.substring(path.length - 42)}"
        }
    }
}

/**
 * [SourceRepository.displayName] prefixed with its ecosystem tag, e.g. `"Ani · AniKoto"`.
 */
fun SourceRepository.taggedName(sourceId: String): String {
    val name = displayName(sourceId)
    val tag = SourceRepository.ecosystemTag(sourceId)
    return if (tag == null) name else "$tag · $name"
}

/**
 * Chronological episode order (1 -> N) regardless of which provider served the list.
 * Sorts by `(season, number)` when every episode is numbered; leaves already-ordered
 * or unnumbered lists untouched.
 */
fun normalizeEpisodeOrder(eps: List<Episode>): List<Episode> {
    if (eps.size < 2 || eps.any { it.number == null }) return eps
    var ordered = true
    for (i in 1 until eps.size) {
        val p = eps[i - 1]
        val c = eps[i]
        val ps = p.season ?: 0
        val cs = c.season ?: 0
        if (cs < ps || (cs == ps && c.number!! < p.number!!)) {
            ordered = false
            break
        }
    }
    if (ordered) return eps
    return eps.sortedWith(
        compareBy<Episode>({ it.season ?: 0 }, { it.number!! }),
    )
}
