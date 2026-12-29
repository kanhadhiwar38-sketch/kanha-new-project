/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/home_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import android.util.Log
import com.example.core.anilist.aniListRateLimitOf
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.error.CloudflareRequiredException
import com.example.core.error.isOfflineErrorConfirmed
import com.example.core.lnreader.NovelCloudflare
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.models.HomeRow
import com.example.core.models.HomeSection
import com.example.core.models.MediaItem
import com.example.core.repository.CatalogueRepository
import com.example.core.state.ActiveSourceCubit
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerListItem
import com.example.core.ui.HomeRowsPrefs
import com.example.core.zmode.AnimeProvider
import com.example.core.zmode.MetadataProviderPrefs
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.StreamKind
import com.example.core.zmode.VideoProvider
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZModePrefs
import com.example.core.zmode.ZmodeIds
import com.example.core.zmode.browseKindFor
import com.example.core.zmode.layoutTrackerName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "HomeCubit"

data class HomeState(
    val sections: List<HomeSection>? = null,
    val loading: Boolean = false,
    val cloudflareUrl: String? = null,
    val offline: Boolean = false,
    val rateLimitedSeconds: Int? = null,
    val rows: List<HomeRow>? = null,
) {
    val heroItems: List<MediaItem>
        get() {
            val s = sections
            if (s.isNullOrEmpty()) return emptyList()
            if (s.first().more?.sourceId == "stremio") return stremioHeroItems(s)
            for (section in s) {
                if (section.title.startsWith("Trending")) return section.items
            }
            return s.first().items
        }
}

@OptIn(FlowPreview::class)
class HomeCubit(
    private val repo: CatalogueRepository,
    private val trackerHub: TrackerHub? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val hubOrNull: TrackerHub?
        get() = trackerHub ?: sl.getOrNull<TrackerHub>()

    private var gen = 0
    private var trackerCache: Pair<String, List<TrackerListItem>>? = null
    private val trackerConnected = LinkedHashMap<String, Boolean>()
    private var watchingTrackers = false
    private val trackerListeners = ArrayList<Pair<Tracker, () -> Unit>>()

    private val _streamCatalogRevision = MutableStateFlow(0)
    val streamCatalogRevision: StateFlow<Int> = _streamCatalogRevision.asStateFlow()
    private val streamKindCache = LinkedHashMap<StreamKind, List<HomeSection>>()

    /** Session cache per browse kind (anime/movie/manga/novel), Dart parity:
     *  a kind visited once this session swaps back instantly, no refetch. */
    private val kindCache = LinkedHashMap<ZKind, List<HomeSection>>()

    /** Kind the currently displayed sections belong to (null = none yet). */
    private var displayedKind: ZKind? = null
    private var displayedSourceId: String? = null
    private var lastBrowseKind: ZKind? = null
    private var readingPrefetchStarted = false

    init {
        lastBrowseKind = browseKind
        // Mode/stream-kind changes reload Home. Previously nothing called
        // loadForStreamKindChange, so sections stayed on the old mode until
        // a restart/tab-return forced a skeleton + network load.
        val modeCubit = sl.getOrNull<ContentModeCubit>()
        if (modeCubit != null) {
            scope.launch {
                // Debounce coalesces pickMode's setStreamKind + setMode pair
                // into one kind change instead of an intermediate load.
                combine(modeCubit.stateFlow, ZModePrefs.revision) { _, _ -> browseKind }
                    .drop(1)
                    .debounce(60L)
                    .collect { kind ->
                        if (isClosed) return@collect
                        if (kind == lastBrowseKind) return@collect
                        lastBrowseKind = kind
                        loadForKindChange(kind)
                    }
            }
        } else {
            scope.launch {
                ZModePrefs.revision.drop(1).collect {
                    if (isClosed) return@collect
                    val kind = browseKind
                    if (kind == lastBrowseKind) return@collect
                    lastBrowseKind = kind
                    loadForKindChange(kind)
                }
            }
        }
        // Anime/movie rows landing in MetadataRepository's cache (including
        // its background counterpart prefetch) feed the per-kind cache here.
        sl.getOrNull<MetadataRepository>()?.onStreamHomeCached = { kind, rows ->
            rememberKindRows(kind, rows)
        }
    }

    @Volatile
    var isClosed: Boolean = false
        private set

    private fun watchTrackersOnce(hub: TrackerHub) {
        if (watchingTrackers) return
        watchingTrackers = true
        for (t in hub.trackers) {
            trackerConnected[t.displayName] = t.isConnected
            val listener = {
                val now = t.isConnected
                if (trackerConnected[t.displayName] != now) {
                    trackerConnected[t.displayName] = now
                    trackerCache = null
                    scope.launch { load(reset = false) }
                }
            }
            t.addListener(listener)
            trackerListeners.add(t to listener)
        }
    }

    private val browseKind: ZKind?
        get() {
            if (!ZModePrefs.enabled) return null
            val mode = sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
            return browseKindFor(mode, ZModePrefs.streamKind)
        }

    private val layoutKey: String
        get() {
            val kind = browseKind
            val providerPrefs = sl.getOrNull<MetadataProviderPrefs>()
            return layoutKeyFor(
                sourceId = repo.sourceId,
                zModeOn = kind != null,
                browseKind = kind,
                malPreferred = providerPrefs?.anime == AnimeProvider.MAL,
                simklPreferred = providerPrefs?.video == VideoProvider.SIMKL,
            )
        }

    /** Cached sections for [kind]: session cache, then MetadataRepository's
     *  memory cache, then the persisted HomeCache. [fromMemory] is false only
     *  for a disk hit, which still gets a silent refresh underneath. */
    private fun cachedSectionsFor(kind: ZKind?, sourceId: String): Pair<List<HomeSection>, Boolean>? {
        if (kind != null) {
            kindCache[kind]?.takeIf { it.isNotEmpty() }?.let { return it to true }
            val meta = sl.getOrNull<MetadataRepository>()
            meta?.peekHomeCache(kind)?.takeIf { it.isNotEmpty() }?.let {
                kindCache[kind] = it
                return it to true
            }
        }
        val disk = HomeCache.read(sourceId, kind?.wireName ?: "all")
        return disk?.takeIf { it.isNotEmpty() }?.let { it to false }
    }

    private fun trackerFor(kind: ZKind?): Tracker? {
        if (kind == null) return null
        val hub = hubOrNull ?: return null
        watchTrackersOnce(hub)
        return pickHomeTracker(hub, kind, preferred = layoutTrackerName(layoutKey))
    }

    private fun cachedLibraryFor(tracker: Tracker?): List<TrackerListItem>? {
        val cached = trackerCache ?: return null
        return if (tracker != null && cached.first == tracker.displayName) cached.second else null
    }

    /** Swap in cached sections for [kind] with no loading state. */
    private fun showCached(kind: ZKind?, sections: List<HomeSection>) {
        ++gen // discard any in-flight load for the previous kind
        displayedKind = kind
        displayedSourceId = repo.sourceId
        val tracker = trackerFor(kind)
        _state.value = HomeState(
            sections = sections,
            loading = false,
            rows = mergedRows(sections, kind, cachedLibraryFor(tracker), tracker),
        )
        fetchTrackerAsync(kind, tracker, gen)
    }

    /** Tracker rows arrive after sections are already on screen; the fetch
     *  (up to 12s) must never hold up the sections emit. */
    private fun fetchTrackerAsync(kind: ZKind?, tracker: Tracker?, forGen: Int) {
        if (kind == null || tracker == null) return
        if (cachedLibraryFor(tracker) != null) return
        scope.launch(Dispatchers.IO) {
            val library = withTimeoutOrNull(12_000L) {
                runCatching { tracker.fetchList() }.getOrDefault(emptyList())
            }.orEmpty()
            if (isClosed) return@launch
            trackerCache = tracker.displayName to library
            if (forGen != gen || displayedKind != kind) return@launch
            val sections = _state.value.sections ?: return@launch
            _state.value = _state.value.copy(
                rows = mergedRows(sections, kind, library, tracker),
            )
        }
    }

    /** Mode/stream-kind switch: memory-cache hit swaps instantly with no
     *  refetch (Dart anime<->movie and visited manga/novel); a miss keeps
     *  the previous sections visible while loading instead of a skeleton. */
    suspend fun loadForKindChange(kind: ZKind?) {
        val sourceId = repo.sourceId
        val cached = cachedSectionsFor(kind, sourceId)
        if (cached != null && cached.second) {
            showCached(kind, cached.first)
            return
        }
        load(reset = false)
    }

    suspend fun load(reset: Boolean = false) {
        val currentGen = ++gen
        if (reset) trackerCache = null
        val sourceId = repo.sourceId
        val kind = browseKind
        val cacheKey = kind?.wireName ?: "all"

        // What can be shown right now: this kind's cache when the displayed
        // sections belong to another kind/source, otherwise what is already
        // on screen. Never blank to a skeleton when either exists — the
        // skeleton is only for a genuinely empty first load.
        val kindChanged = displayedKind != kind || displayedSourceId != sourceId
        val remembered = if (kindChanged || _state.value.sections.isNullOrEmpty()) {
            cachedSectionsFor(kind, sourceId)?.first
        } else {
            null
        }
        val visible = remembered ?: _state.value.sections
        if (remembered != null) {
            displayedKind = kind
            displayedSourceId = sourceId
        }
        _state.value = _state.value.copy(
            loading = true,
            sections = visible,
            rows = if (remembered != null) {
                val t = trackerFor(kind)
                mergedRows(remembered, kind, cachedLibraryFor(t), t)
            } else {
                _state.value.rows
            },
            cloudflareUrl = null,
            offline = false,
            rateLimitedSeconds = null,
        )

        if (sl.getOrNull<ActiveSourceCubit>()?.restoring == true) {
            if (!visible.isNullOrEmpty()) {
                _state.value = _state.value.copy(loading = false)
            }
            return
        }

        var sections: List<HomeSection> = emptyList()
        var cloudflareUrl: String? = null
        var offline = false
        var limitedSeconds: Int? = null
        try {
            sections = repo.home()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudflareRequiredException) {
            Log.d(TAG, "[home] load needs Cloudflare \u00b7 source=$sourceId")
            sections = emptyList()
            cloudflareUrl = e.url
        } catch (e: Throwable) {
            Log.e(TAG, "[home] load failed \u00b7 source=$sourceId", e)
            sections = emptyList()
            limitedSeconds = aniListRateLimitOf(e)?.seconds
            offline = limitedSeconds == null && isOfflineErrorConfirmed(e)
        }

        if (cloudflareUrl == null && sections.isEmpty()) {
            cloudflareUrl = NovelCloudflare.pendingUrl
        }
        if (sections.isNotEmpty()) {
            NovelCloudflare.clear()
        }

        if (isClosed || currentGen != gen) return
        if (sections.isNotEmpty()) {
            if (kind != null) rememberKindRows(kind, sections)
            scope.launch(Dispatchers.IO) {
                HomeCache.write(sourceId, cacheKey, sections)
            }
        }
        // A failed/empty refresh keeps the sections already on screen
        // instead of replacing them with an empty state.
        val shown = if (sections.isNotEmpty()) sections else visible.orEmpty()
        displayedKind = kind
        displayedSourceId = sourceId
        val tracker = trackerFor(kind)
        _state.value = HomeState(
            sections = shown,
            loading = false,
            cloudflareUrl = cloudflareUrl,
            offline = offline && shown.isEmpty(),
            rateLimitedSeconds = limitedSeconds,
            rows = mergedRows(shown, kind, cachedLibraryFor(tracker), tracker),
        )
        fetchTrackerAsync(kind, tracker, currentGen)
        prefetchReadingKindsOnce()
    }

    /** Warm manga/novel home rows in the background (staggered, sequential)
     *  so the first reading-mode switch is a cache hit like anime<->movie. */
    private fun prefetchReadingKindsOnce() {
        if (readingPrefetchStarted || !ZModePrefs.enabled) return
        val meta = sl.getOrNull<MetadataRepository>() ?: return
        readingPrefetchStarted = true
        scope.launch(Dispatchers.IO) {
            for (kind in listOf(ZKind.MANGA, ZKind.NOVEL)) {
                if (isClosed) return@launch
                if (kindCache.containsKey(kind) || meta.peekHomeCache(kind) != null) continue
                delay(3_000L)
                runCatching { meta.ensureHomeCached(kind) }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { rememberKindRows(kind, it) }
            }
        }
    }

    fun rememberKindRows(kind: ZKind, sections: List<HomeSection>) {
        if (sections.isEmpty()) return
        kindCache[kind] = sections
        when (kind) {
            ZKind.ANIME -> streamKindCache[StreamKind.ANIME] = sections
            ZKind.MOVIE -> streamKindCache[StreamKind.MOVIE] = sections
            else -> Unit
        }
        _streamCatalogRevision.value++
    }

    fun relayout() {
        val sections = _state.value.sections ?: return
        val kind = browseKind
        var tracker: Tracker? = null
        var library: List<TrackerListItem>? = null
        if (kind != null) {
            val hub = hubOrNull
            if (hub != null) {
                tracker = pickHomeTracker(
                    hub,
                    kind,
                    preferred = layoutTrackerName(layoutKey),
                )
                val cached = trackerCache
                if (tracker != null && cached != null && cached.first == tracker.displayName) {
                    library = cached.second
                }
            }
        }
        _state.value = _state.value.copy(rows = mergedRows(sections, kind, library, tracker))
    }

    private fun mergedRows(
        sections: List<HomeSection>,
        kind: ZKind?,
        library: List<TrackerListItem>?,
        tracker: Tracker?,
    ): List<HomeRow> {
        val isTv = sl.getOrNull<InjectorAppMode>()?.isTv ?: false
        val rowSections = providerRowSections(sections, isTv = isTv)
        val withTrackerRows = kind != null
        val key = layoutKey
        val withRail = streamingRailForLayout(key)
        val available = availableRowIds(
            rowSections = rowSections,
            withTrackerRows = withTrackerRows,
            kind = kind,
            withStreamingRail = withRail,
        )
        val saved = HomeRowsPrefs.savedFor(key)
        val layout = sanitizeLayout(
            stored = saved ?: defaultLayout(
                sectionIds = rowSections.map { "section:${it.title}" },
                withTrackerRows = withTrackerRows,
                kind = kind,
                withStreamingRail = withRail,
            ),
            available = available,
        )
        val trackerRows = if (library != null && tracker != null && kind != null) {
            buildTrackerHomeRows(
                trackerName = tracker.displayName,
                library = library,
                kind = kind,
            )
        } else {
            emptyList()
        }
        return mergeHomeRows(
            layout = layout,
            rowSections = rowSections,
            trackerRows = trackerRows,
        )
    }

    fun clearStreamKindCache() {
        streamKindCache.clear()
        kindCache.clear()
        readingPrefetchStarted = false
        sl.getOrNull<MetadataRepository>()?.clearHomeCache()
    }

    suspend fun reloadAfterAdultMetadataChange() {
        val zModeEnabled = ZModePrefs.enabled
        if (zModeEnabled) {
            ++gen
            displayedKind = null
            _state.value = HomeState(loading = true)
        }
        clearStreamKindCache()
        HomeCache.clearSource(ZmodeIds.SOURCE_ID)
        if (zModeEnabled) load()
    }

    suspend fun reloadAfterProfileChange() {
        clearStreamKindCache()
        HomeCache.clearSource(ZmodeIds.SOURCE_ID)
        displayedKind = null
        _state.value = HomeState(loading = true)
        load()
    }

    fun rememberStreamKindRows(kind: StreamKind, sections: List<HomeSection>) {
        rememberKindRows(browseKindFor(ContentMode.ANIME, kind), sections)
        applyMetadataCacheIfEmpty()
    }

    fun primeStreamKindCacheFromMetadata() {
        val meta = sl.getOrNull<MetadataRepository>() ?: return
        var changed = false
        for (kind in ZKind.entries) {
            val rows = meta.peekHomeCache(kind)
            if (!rows.isNullOrEmpty()) {
                kindCache[kind] = rows
                changed = true
            }
        }
        if (changed) {
            _streamCatalogRevision.value++
            applyMetadataCacheIfEmpty()
        }
    }

    fun applyMetadataCacheIfEmpty() {
        if (!ZModePrefs.enabled || isClosed) return
        if (_state.value.loading) return
        if (!_state.value.sections.isNullOrEmpty()) return
        val kind = browseKind ?: return
        val rows = kindCache[kind]?.takeIf { it.isNotEmpty() } ?: return
        showCached(kind, rows)
    }

    val showsEmptyHome: Boolean
        get() {
            if (_state.value.loading) return false
            if (!_state.value.sections.isNullOrEmpty()) return false
            if (ZModePrefs.enabled) {
                val cached = browseKind?.let { kindCache[it] }
                if (!cached.isNullOrEmpty()) return false
            }
            val s = _state.value.sections
            return s != null && s.isEmpty()
        }

    suspend fun loadForStreamKindChange() {
        loadForKindChange(browseKind)
    }

    fun sectionsFor(kind: StreamKind): List<HomeSection>? = cachedRowsForStreamKind(kind)

    private fun cachedRowsForStreamKind(kind: StreamKind): List<HomeSection>? {
        streamKindCache[kind]?.let { return it }
        val zKind = browseKindFor(ContentMode.ANIME, kind)
        kindCache[zKind]?.let { return it }
        val meta = sl.getOrNull<MetadataRepository>() ?: return null
        val rows = meta.peekHomeCache(zKind)
        if (!rows.isNullOrEmpty()) rememberKindRows(zKind, rows)
        return rows
    }

    fun close() {
        if (isClosed) return
        isClosed = true
        trackerListeners.forEach { (t, l) -> t.removeListener(l) }
        trackerListeners.clear()
        scope.cancel()
    }
}
