/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/bloc/search_bloc.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.mode.filterSourcesForMode
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.playback.SearchHistory
import com.example.core.playback.SearchPrefs
import com.example.core.playback.SearchSourcePrefs
import com.example.core.playback.SourceHealth
import com.example.core.playback.SourceHealthStore
import com.example.core.repository.CatalogueRepository
import com.example.core.repository.LoadedSource
import com.example.core.repository.SearchStatusResult
import com.example.core.repository.SourceOutcome
import com.example.core.search.TitleSuggestionService
import com.example.core.state.ActiveSourceCubit
import com.example.core.stremio.K_STREMIO_SOURCE_ID
import com.example.core.stremio.StremioProvider
import com.example.core.ui.sourceTypeOf
import com.example.core.zmode.MetadataProviderPrefs
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.PreferredProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Search bloc, ported from Dart `SearchBloc` (flutter_bloc) to a
 * [StateFlow]-backed event sink with the same event/state contract.
 *
 * Typing NEVER starts the heavy multi-source search — only
 * [SearchRunRequested] / [SearchSubmitted] do. Results stream in per source
 * as they land; one slow or broken source never blocks the rest.
 */
class SearchBloc(
    private val repo: CatalogueRepository,
    private val history: SearchHistory,
    prefs: SearchPrefs? = null,
    suggestions: TitleSuggestionService? = null,
    /**
     * Overrides [ContentModeCubit.state] for mode source narrowing when set —
     * the tab a caller opened search from, rather than whatever the app's
     * global content mode happens to be. Null keeps today's behaviour.
     */
    val forceMode: ContentMode? = null,
    /**
     * Pins a Home Source Catalogue search to its selected source without
     * changing the app-wide active source or saved search scope.
     */
    val fixedSourceId: String? = null,
    /**
     * Metadata provider this search runs on instead of the saved one (TV
     * search target chip). Only used when [repo] is the metadata catalogue;
     * the saved provider is never changed.
     */
    val metadataPrefer: PreferredProvider? = null,
    /**
     * TV all-sources search: also run the catalogue providers turned on in
     * [SearchSourcePrefs.catalogues], each as its own group shown above the
     * sources.
     */
    val searchCatalogues: Boolean = false,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val prefs: SearchPrefs = prefs ?: sl.getOrNull<SearchPrefs>() ?: SearchPrefs()
    private val suggestionsService: TitleSuggestionService? =
        suggestions ?: sl.getOrNull<TitleSuggestionService>()

    private val _state = MutableStateFlow(
        restoredState(this.prefs).copyWith(
            currentSourceOnly = if (fixedSourceId == null) null else true,
        ),
    )

    /** Current search state; collect from Compose with `collectAsState()`. */
    val stateFlow: StateFlow<SearchState> = _state.asStateFlow()

    /** Latest state snapshot (Dart `bloc.state`). */
    val state: SearchState
        get() = _state.value

    @Volatile
    private var closed = false

    private val emitLock = Any()

    /** Dart `emit`: replace the state, serialised across the fan-out. */
    private fun emit(next: SearchState) {
        if (closed) return
        synchronized(emitLock) {
            _state.value = next
        }
    }

    /** Emit a transform of the CURRENT state (fan-out safe). */
    private fun emitTransform(transform: (SearchState) -> SearchState) {
        if (closed) return
        synchronized(emitLock) {
            _state.value = transform(_state.value)
        }
    }

    init {
        // Results belong to the mode they were fetched in. The Search tab stays
        // alive in the nav shell, so without this a manga search was still on
        // screen after switching to Streaming — stale results from sources this
        // mode doesn't even search.
        // Guarded: tests construct SearchBloc with explicit deps and never
        // register the cubit. Production always has it.
        // The same argument one step over: results belong to the PROVIDER they
        // were fetched from, and switching AniList→MAL (or TMDB→Simkl) leaves the
        // Z Mode source id as 'zm' either way — so nothing else on screen would
        // notice that every zm result now came from a different catalogue.
        scope.launch {
            MetadataProviderPrefs.revision.drop(1).collect {
                if (!closed) add(SearchModeChanged)
            }
        }
        if (sl.isRegistered<ContentModeCubit>()) {
            scope.launch {
                sl<ContentModeCubit>().stateFlow.drop(1).collect {
                    if (!closed) add(SearchModeChanged)
                }
            }
        }
    }

    /**
     * [CatalogueRepository.searchStatus], run on [metadataPrefer] when this is
     * a metadata search with a provider picked for it.
     */
    private suspend fun searchStatus(
        query: String,
        sourceId: String? = null,
        filtersJson: String? = null,
        cache: Boolean = false,
        page: Int = 1,
    ): SearchStatusResult {
        val r = repo
        return if (metadataPrefer != null && r is MetadataRepository) {
            r.searchStatus(
                query,
                sourceId = sourceId,
                filtersJson = filtersJson,
                cache = cache,
                page = page,
                prefer = metadataPrefer,
            )
        } else {
            r.searchStatus(
                query,
                sourceId = sourceId,
                filtersJson = filtersJson,
                cache = cache,
                page = page,
            )
        }
    }

    /**
     * The source a pinned search queries now: the one picked on the search
     * page ([SearchState.switchedSourceId]) or else [fixedSourceId]. Null for
     * an unpinned search.
     */
    val pinnedSourceId: String?
        get() = state.switchedSourceId ?: fixedSourceId

    /**
     * Sources a pinned search can switch to: installed sources for the
     * current content mode (or [forceMode]), the same list Home's Source
     * Catalogue picker offers. Stremio is left out; it is its own catalogue.
     */
    fun switchableSources(): List<LoadedSource> {
        val mode = forceMode
            ?: if (sl.isRegistered<ContentModeCubit>()) {
                sl<ContentModeCubit>().state
            } else {
                null
            }
        return repo.loadedSources.filter { s ->
            s.id != K_STREMIO_SOURCE_ID &&
                (mode == null || sourceIdMatchesContentMode(s.id, mode))
        }
    }

    /**
     * [CatalogueRepository.loadedSources] narrowed to the active content mode
     * (or [forceMode] when a caller set one), so an all-sources search only
     * fans out over sources that mode can actually show.
     */
    private fun modeSources(): List<LoadedSource> {
        val mode = forceMode ?: sl<ContentModeCubit>().state
        return filterSourcesForMode(
            repo.loadedSources.associateBy { it.id },
            mode,
        ) { s -> sourceTypeOf(s.id) }.values.toList()
    }

    /** Debounce job for the LIGHTWEIGHT autocomplete only. */
    private var suggestJob: Job? = null

    /**
     * Bumped per autocomplete fetch so a slow response can't overwrite a newer
     * query's suggestions.
     */
    @Volatile
    private var suggestSeq = 0

    /**
     * The last query an actual search was run for. When the field text drifts
     * away from this, we drop back to the suggestion view so typing after a
     * completed search shows fresh suggestions instead of stale results.
     */
    @Volatile
    private var lastRunQuery = ""

    // Bumped on every runSearch. A run only emits while it's still the latest.
    @Volatile
    private var runGen = 0

    // Bumped on every pinned-source switch, so Top picks, filter re-fetches and
    // filtered browses still loading for the old source drop their results.
    @Volatile
    private var sourceGen = 0

    /** Dispatch an event (Dart `bloc.add`). */
    fun add(event: SearchEvent) {
        if (closed) return
        when (event) {
            is SearchStarted -> scope.launch { onStarted() }
            is SearchQueryChanged -> onQueryChanged(event)
            is SearchSuggestionsUpdated -> onSuggestionsUpdated(event)
            is SearchSortChanged -> onSortChanged(event)
            is SearchScopeChanged -> scope.launch { onScopeChanged(event) }
            is SearchSourceFilterChanged ->
                emitTransform { it.copyWith(sourceFilter = event.sourceId) }
            is SearchEcosystemChanged -> onEcosystemChanged(event)
            is SearchContentFilterChanged -> onContentFilterChanged(event)
            is SearchAudioFilterChanged -> onAudioFilterChanged(event)
            is SearchGenreFilterChanged -> onGenreFilterChanged(event)
            is SearchStatusFilterChanged -> onStatusFilterChanged(event)
            is SearchRunRequested -> scope.launch { onRunRequested(event) }
            is SearchSubmitted -> scope.launch { onSubmitted() }
            is SearchSourceFiltersApplied -> scope.launch { onSourceFiltersApplied(event) }
            is SearchFilteredBrowseMore -> scope.launch { onFilteredBrowseMore() }
            is SearchModeChanged -> onModeChanged()
            is SearchRetryRequested -> scope.launch { onRetryRequested(event) }
            is SearchPinnedSourceChanged -> scope.launch { onPinnedSourceChanged(event) }
        }
    }

    private suspend fun onStarted() {
        if (state.trending.isNotEmpty()) return
        val gen = sourceGen
        try {
            val sections = repo.home(sourceId = pinnedSourceId)
            if (gen != sourceGen) return // source switched while loading
            val items = if (sections.isNotEmpty()) {
                sections.first().items.take(12)
            } else {
                emptyList()
            }
            emitTransform { it.copyWith(trending = items) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            /* trending is best-effort */
        }
    }

    /**
     * Typing ONLY updates the field text and (debounced) fetches lightweight
     * suggestions. It NEVER starts the multi-source provider search — that runs
     * only on an explicit [SearchRunRequested] (Enter / icon / suggestion tap).
     */
    private fun onQueryChanged(event: SearchQueryChanged) {
        val q = event.query
        emitTransform { it.copyWith(query = q) }
        suggestJob?.cancel()

        val trimmed = q.trim()
        if (trimmed.isEmpty()) {
            if (pinnedSourceId == K_STREMIO_SOURCE_ID) {
                runGen++
                suggestSeq++
            }
            // Clearing the field returns to the idle screen and drops suggestions.
            emitTransform {
                it.copyWith(
                    groups = emptyList(),
                    suggestions = emptyList(),
                    status = SearchStatus.IDLE,
                    clearError = true,
                )
            }
            return
        }

        // History matches are instant; show them immediately. If the field has
        // drifted away from the last-searched query, leave the results view (back
        // to idle) so the suggestion list takes over while typing the next query.
        val historyMatches = historyMatches(trimmed)
        val driftedFromResults = state.status == SearchStatus.SUCCESS &&
            trimmed.lowercase(Locale.ROOT) != lastRunQuery.lowercase(Locale.ROOT)
        emitTransform {
            it.copyWith(
                suggestions = historyMatches,
                status = if (driftedFromResults) SearchStatus.IDLE else null,
                groups = if (driftedFromResults) emptyList() else null,
            )
        }

        // Then fetch live title autocomplete (one fast call) and merge it in.
        val service = suggestionsService ?: return
        val seq = ++suggestSeq
        suggestJob = scope.launch {
            delay(250)
            val live = try {
                service.suggest(trimmed)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            if (closed || seq != suggestSeq) return@launch
            add(SearchSuggestionsUpdated(mergeSuggestions(historyMatches, live)))
        }
    }

    private fun onSuggestionsUpdated(event: SearchSuggestionsUpdated) {
        // Drop suggestions once results are on screen (or the field was cleared).
        if (state.query.trim().isEmpty()) return
        emitTransform { it.copyWith(suggestions = event.suggestions) }
    }

    private fun onSortChanged(event: SearchSortChanged) {
        emitTransform { it.copyWith(sort = event.sort) }
        scope.launch { prefs.setSortName(event.sort.wireName) }
    }

    /**
     * Flips the search scope (current-source-only vs all sources), persists it,
     * and re-runs the current query so the new scope takes effect immediately.
     */
    private suspend fun onScopeChanged(event: SearchScopeChanged) {
        if (fixedSourceId != null) return
        if (event.currentSourceOnly == state.currentSourceOnly) return
        // Reset the per-source chip — it's meaningless in current-source mode and
        // stale when switching back to all-sources.
        emitTransform {
            it.copyWith(
                currentSourceOnly = event.currentSourceOnly,
                sourceFilter = K_ALL_SOURCES,
                ecosystem = SearchEcosystem.ALL,
            )
        }
        scope.launch { prefs.setCurrentSourceOnly(event.currentSourceOnly) }
        val q = state.query.trim()
        if (q.isNotEmpty()) runSearch(q)
    }

    /**
     * Switches the ecosystem tab. This is a pure VIEW filter over the loaded
     * groups (no re-search). Switching tabs can hide the source group the
     * per-source chip pointed at, so reset that chip to "all sources".
     */
    private fun onEcosystemChanged(event: SearchEcosystemChanged) {
        emitTransform {
            it.copyWith(ecosystem = event.ecosystem, sourceFilter = K_ALL_SOURCES)
        }
    }

    private fun onContentFilterChanged(event: SearchContentFilterChanged) {
        // Switching content type can hide the active source group; fall back to
        // "All sources" so the user never lands on an empty filtered view.
        emitTransform {
            it.copyWith(contentFilter = event.filter, sourceFilter = K_ALL_SOURCES)
        }
        scope.launch { prefs.setContentFilterName(event.filter.wireName) }
    }

    private fun onAudioFilterChanged(event: SearchAudioFilterChanged) {
        emitTransform {
            it.copyWith(audioFilter = event.filter, sourceFilter = K_ALL_SOURCES)
        }
        scope.launch { prefs.setAudioFilterName(event.filter.wireName) }
    }

    private fun onGenreFilterChanged(event: SearchGenreFilterChanged) {
        emitTransform {
            it.copyWith(
                genreFilter = event.genre,
                clearGenreFilter = event.genre == null,
                sourceFilter = K_ALL_SOURCES,
            )
        }
        scope.launch { prefs.setGenre(event.genre) }
    }

    private fun onStatusFilterChanged(event: SearchStatusFilterChanged) {
        emitTransform {
            it.copyWith(statusFilter = event.filter, sourceFilter = K_ALL_SOURCES)
        }
        scope.launch { prefs.setStatusFilterName(event.filter.wireName) }
    }

    /**
     * The single entry point for the heavy search. Sets the query when provided
     * (suggestion taps), cancels any pending autocomplete, clears suggestions,
     * and runs the cross-source search.
     */
    private suspend fun onRunRequested(event: SearchRunRequested) {
        suggestJob?.cancel()
        val q = (event.query ?: state.query).trim()
        if (q.isEmpty()) return
        // Reset only the per-search source chip + ecosystem tab — the user's
        // remembered sort and content/audio/genre filters persist across searches
        // (and screen opens); a fresh search always lands on the "All" tab.
        emitTransform {
            it.copyWith(
                query = q,
                suggestions = emptyList(),
                sourceFilter = if (pinnedSourceId == K_STREMIO_SOURCE_ID) {
                    it.sourceFilter
                } else {
                    K_ALL_SOURCES
                },
                ecosystem = SearchEcosystem.ALL,
            )
        }
        runSearch(q)
    }

    /**
     * Re-runs the CURRENT query without resetting filters/sort — used by the
     * filter sheet's Apply and the source picker.
     */
    private suspend fun onSubmitted() {
        suggestJob?.cancel()
        val q = state.query.trim()
        if (q.isEmpty()) return
        emitTransform { it.copyWith(suggestions = emptyList()) }
        runSearch(q)
    }

    /**
     * Searches every selected source concurrently and emits each source's
     * results as soon as they arrive (fast sources show first; one slow/broken
     * source never blocks the rest).
     */
    private suspend fun runSearch(q: String) {
        val gen = ++runGen // this run is superseded once a newer one starts
        lastRunQuery = q
        scope.launch { history.add(q) }

        emitTransform {
            it.copyWith(
                status = SearchStatus.LOADING,
                groups = emptyList(),
                respondedSources = emptySet(),
                failedSources = emptyMap(),
                queriedSources = emptySet(),
                clearError = true,
            )
        }

        if (pinnedSourceId == K_STREMIO_SOURCE_ID &&
            sl.isRegistered<StremioProvider>()
        ) {
            val groups = ArrayList<SourceResultGroup>()
            sl<StremioProvider>().searchAddons(q).collect { addon ->
                if (closed || gen != runGen) return@collect
                if (addon.items.isEmpty()) return@collect
                synchronized(emitLock) {
                    groups.add(
                        SourceResultGroup(
                            sourceId = "stremio-addon:${addon.id}",
                            sourceName = addon.category,
                            addonName = addon.name,
                            items = addon.items,
                            arrivalIndex = groups.size,
                        ),
                    )
                    _state.value = _state.value.copyWith(
                        status = SearchStatus.SUCCESS,
                        groups = groups.toList(),
                    )
                }
            }
            if (closed || gen != runGen) return
            emitTransform {
                it.copyWith(status = SearchStatus.SUCCESS, groups = groups.toList())
            }
            return
        }

        // Choose the sources to query. In current-source-only mode that's JUST the
        // active Home source (read live, so a later source switch is picked up). In
        // all-sources mode it's every loaded source EXCEPT the ones the user
        // switched off for search (search-only — doesn't affect Home use).
        var sources: List<LoadedSource>
        val pinned = pinnedSourceId
        when {
            pinned != null -> {
                sources = repo.loadedSources.filter { it.id == pinned }
            }
            state.currentSourceOnly -> {
                val activeId = sl.getOrNull<ActiveSourceCubit>()?.state
                    ?: repo.sourceId
                sources = listOf(LoadedSource(activeId, repo.displayName(activeId)))
            }
            else -> {
                val sourcePrefs = sl.getOrNull<SearchSourcePrefs>()
                    ?: SearchSourcePrefs()
                sources = modeSources().filter { sourcePrefs.isIncluded(it.id) }
            }
        }
        // TV all-sources search: the catalogue providers turned on with the
        // sources run too, each as its own row above them.
        val catalogues = ArrayList<PreferredProvider>()
        if (searchCatalogues &&
            pinned == null &&
            !state.currentSourceOnly &&
            sl.isRegistered<MetadataRepository>()
        ) {
            val names = (sl.getOrNull<SearchSourcePrefs>() ?: SearchSourcePrefs())
                .catalogues
            for (p in PreferredProvider.entries) {
                if (p.name.lowercase(Locale.ROOT) in names) catalogues.add(p)
            }
        }
        if (sources.isEmpty() && catalogues.isEmpty()) {
            // Not a failure — there was nothing to search. Says so, rather than
            // reusing the generic "search failed" copy for a setup problem.
            emitTransform {
                it.copyWith(
                    status = SearchStatus.ERROR,
                    error = "No sources are switched on for search.",
                )
            }
            return
        }

        // Health-aware ordering + skipping (best-effort; never breaks search). In
        // all-sources mode: drop sources with a FRESH "dead" mark (they're retried
        // after the re-check window, never permanently blacklisted) and order the
        // rest healthiest-first so good sources stream their results soonest. In
        // current-source-only mode we always query the one chosen source (never skip
        // it — the user explicitly picked it).
        val health = sl.getOrNull<SourceHealthStore>() ?: SourceHealthStore()
        // Sources the health check drops before they're ever queried. Reported as
        // failures rather than dropped silently.
        val skipped = ArrayList<String>()
        if (!state.currentSourceOnly) {
            val live = sources.filter { !health.isSkippable(it.id) }
            // If EVERY source is currently skippable, rather than show nothing,
            // retry them all.
            if (live.isNotEmpty()) {
                val liveIds = live.mapTo(mutableSetOf()) { it.id }
                skipped.addAll(sources.filter { it.id !in liveIds }.map { it.id })
                sources = live
            }
            fun rank(h: SourceHealth): Int = when (h) {
                SourceHealth.OK -> 0
                SourceHealth.SLOW -> 1
                SourceHealth.DEAD -> 2
            }
            sources = sources.sortedBy { rank(health.statusOf(it.id)) }
        }

        // Wipe the search cache if the loaded-source set changed since last time.
        repo.syncSearchCache()

        // What's genuinely in flight, so the screen's skeletons match reality.
        emitTransform {
            it.copyWith(
                queriedSources = buildSet {
                    for (s in sources) add(s.id)
                    for (p in catalogues) add(catalogueGroupId(p))
                },
                failedSources = skipped.associateWith { SourceOutcome.ERROR },
            )
        }

        val acc = ArrayList<SourceResultGroup>()
        // Which sources broke, and how.
        val failed = LinkedHashMap(state.failedSources)
        // Monotonic arrival counter: the Nth source to return non-empty results
        // gets arrivalIndex N, so sections render fastest-first.
        var arrived = 0

        /** One catalogue provider's search, added as its own group. */
        suspend fun searchCatalogue(p: PreferredProvider) {
            val id = catalogueGroupId(p)
            try {
                val res = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                    sl<MetadataRepository>().searchStatus(q, cache = true, prefer = p)
                } ?: timedOut()
                if (closed || gen != runGen) return
                val responded = res.outcome == SourceOutcome.OK ||
                    res.outcome == SourceOutcome.EMPTY
                synchronized(emitLock) {
                    if (!responded) failed[id] = res.outcome
                    if (res.items.isNotEmpty()) {
                        acc.add(
                            SourceResultGroup(
                                sourceId = id,
                                sourceName = searchProviderName(p),
                                items = res.items,
                                arrivalIndex = arrived++,
                            ),
                        )
                    }
                    _state.value = _state.value.copyWith(
                        status = if (res.items.isNotEmpty()) {
                            SearchStatus.SUCCESS
                        } else {
                            null
                        },
                        groups = if (res.items.isNotEmpty()) acc.toList() else null,
                        respondedSources = _state.value.respondedSources + id,
                        failedSources = failed.toMap(),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                synchronized(emitLock) {
                    failed[id] = SourceOutcome.ERROR
                    if (!closed && gen == runGen) {
                        _state.value = _state.value.copyWith(
                            respondedSources = _state.value.respondedSources + id,
                            failedSources = failed.toMap(),
                        )
                    }
                }
            }
        }

        coroutineScope {
            val jobs = ArrayList<Job>()
            for (p in catalogues) {
                jobs += async { searchCatalogue(p) }
            }
            for (s in sources) {
                jobs += async {
                    val startedAt = System.currentTimeMillis()
                    try {
                        val res = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                            searchStatus(
                                q,
                                sourceId = s.id,
                                filtersJson = state.filterSelectionFor(s.id),
                                cache = true,
                            )
                        } ?: timedOut()
                        val elapsedMs = System.currentTimeMillis() - startedAt
                        if (closed || gen != runGen) return@async
                        // Record health: a response over the slow threshold downgrades
                        // an otherwise-ok outcome to "slow"; error/timeout/blocked mark
                        // it dead (recoverably); empty-without-error stays ok.
                        var outcome = res.outcome
                        val responded = outcome == SourceOutcome.OK ||
                            outcome == SourceOutcome.EMPTY
                        if (responded && elapsedMs > SourceHealthStore.SLOW_THRESHOLD_MS) {
                            outcome = SourceOutcome.SLOW
                        }
                        scope.launch {
                            health.record(s.id, outcome, responseMs = elapsedMs.toInt())
                        }
                        synchronized(emitLock) {
                            if (!responded && outcome != SourceOutcome.SLOW) {
                                failed[s.id] = outcome
                            }
                            if (res.items.isNotEmpty()) {
                                acc.add(
                                    SourceResultGroup(
                                        sourceId = s.id,
                                        sourceName = s.name,
                                        items = res.items,
                                        arrivalIndex = arrived++,
                                    ),
                                )
                                _state.value = _state.value.copyWith(
                                    status = SearchStatus.SUCCESS,
                                    groups = acc.toList(),
                                    respondedSources =
                                        _state.value.respondedSources + s.id,
                                    failedSources = failed.toMap(),
                                )
                            } else {
                                // No results, but the source DID answer — mark it
                                // responded so its pending skeleton clears.
                                _state.value = _state.value.copyWith(
                                    respondedSources =
                                        _state.value.respondedSources + s.id,
                                    failedSources = failed.toMap(),
                                )
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // searchStatus is no-throw, but stay defensive — never let one
                        // source break the fan-out. Still mark it responded.
                        synchronized(emitLock) {
                            failed[s.id] = SourceOutcome.ERROR
                            if (!closed && gen == runGen) {
                                _state.value = _state.value.copyWith(
                                    respondedSources =
                                        _state.value.respondedSources + s.id,
                                    failedSources = failed.toMap(),
                                )
                            }
                        }
                    }
                }
            }
            jobs.joinAll()
        }

        if (closed || gen != runGen) return
        // Finalize: if nothing came back, surface error-or-empty appropriately.
        synchronized(emitLock) {
            _state.value = if (acc.isEmpty()) {
                _state.value.copyWith(
                    status = if (failed.isNotEmpty()) {
                        SearchStatus.ERROR
                    } else {
                        SearchStatus.SUCCESS
                    },
                    groups = emptyList(),
                    failedSources = failed.toMap(),
                )
            } else {
                _state.value.copyWith(
                    status = SearchStatus.SUCCESS,
                    groups = acc.toList(),
                    failedSources = failed.toMap(),
                )
            }
        }
    }

    /**
     * Retries what failed, after clearing the health mark(s) first.
     *
     * That clear matters: a hard error marks a source dead, and [runSearch]
     * skips a freshly-dead source — so without it the retry the user just asked
     * for would silently decline to run.
     *
     * With a [SearchRetryRequested.sourceId] this re-queries that one source and
     * splices the result into the existing groups. Without one it re-runs the
     * search; the short-TTL cache means the sources that worked come back from
     * memory while the failed ones (never cached) go live.
     */
    private suspend fun onRetryRequested(event: SearchRetryRequested) {
        val q = state.query.trim()
        if (q.isEmpty()) return
        val health = sl.getOrNull<SourceHealthStore>() ?: SourceHealthStore()
        val id = event.sourceId

        if (id == null) {
            for (failedId in state.failedSources.keys) {
                health.clear(failedId)
            }
            runSearch(q)
            return
        }

        health.clear(id)
        // Back to "still searching" for this one source: drops the failed row and
        // puts its skeleton back, so the retry is visibly doing something.
        emitTransform {
            it.copyWith(
                respondedSources = it.respondedSources - id,
                failedSources = it.failedSources - id,
            )
        }

        val startedAt = System.currentTimeMillis()
        val res = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            searchStatus(
                q,
                sourceId = id,
                filtersJson = state.filterSelectionFor(id),
                cache = true,
            )
        } ?: timedOut()
        val elapsedMs = System.currentTimeMillis() - startedAt
        if (closed || state.query.trim() != q) return

        var outcome = res.outcome
        val responded = outcome == SourceOutcome.OK || outcome == SourceOutcome.EMPTY
        if (responded && elapsedMs > SourceHealthStore.SLOW_THRESHOLD_MS) {
            outcome = SourceOutcome.SLOW
        }
        scope.launch { health.record(id, outcome, responseMs = elapsedMs.toInt()) }

        synchronized(emitLock) {
            val failed = LinkedHashMap(_state.value.failedSources)
            if (responded || outcome == SourceOutcome.SLOW) {
                failed.remove(id)
            } else {
                failed[id] = outcome
            }

            val groups = _state.value.groups.toMutableList()
            if (res.items.isNotEmpty()) {
                val idx = groups.indexOfFirst { it.sourceId == id }
                val g = SourceResultGroup(
                    sourceId = id,
                    sourceName = repo.displayName(id),
                    items = res.items,
                    arrivalIndex = if (idx >= 0) groups[idx].arrivalIndex else groups.size,
                )
                if (idx >= 0) groups[idx] = g else groups.add(g)
            }

            _state.value = _state.value.copyWith(
                // Mirrors runSearch's finalize: still nothing to show and something
                // still broken means we're back on the error view.
                status = if (groups.isEmpty() && failed.isNotEmpty()) {
                    SearchStatus.ERROR
                } else {
                    SearchStatus.SUCCESS
                },
                groups = groups,
                respondedSources = _state.value.respondedSources + id,
                queriedSources = _state.value.queriedSources + id,
                failedSources = failed,
            )
        }
    }

    /** Past searches that contain [query] (case-insensitive), newest-first. */
    private fun historyMatches(query: String): List<String> {
        val l = query.lowercase(Locale.ROOT)
        return history.recent()
            .filter { e ->
                val el = e.lowercase(Locale.ROOT)
                el != l && el.contains(l)
            }
            .take(4)
    }

    /**
     * History first (already de-duped against itself), then live titles that
     * aren't already present. Capped so the list stays compact.
     */
    private fun mergeSuggestions(
        historyMatches: List<String>,
        live: List<String>,
    ): List<String> {
        val out = ArrayList(historyMatches)
        val seen = historyMatches.mapTo(mutableSetOf()) { it.lowercase(Locale.ROOT) }
        for (t in live) {
            if (seen.add(t.lowercase(Locale.ROOT))) out.add(t)
            if (out.size >= 8) break
        }
        return out
    }

    /**
     * Stores the per-source filter selection (Aniyomi or Mihon, routed by the
     * `mihon:` id prefix) and re-fetches that one source with the updated
     * selection applied.
     *
     * An empty [SearchSourceFiltersApplied.selectionJson] clears the entry,
     * reverting the source to unfiltered results on the next search.
     */
    private suspend fun onSourceFiltersApplied(event: SearchSourceFiltersApplied) {
        val isMihon = event.sourceId.startsWith("mihon:")
        val map = LinkedHashMap(
            if (isMihon) state.mihonFiltersBySource else state.aniFiltersBySource,
        )
        if (event.selectionJson.isEmpty()) {
            map.remove(event.sourceId)
        } else {
            map[event.sourceId] = event.selectionJson
        }
        emitTransform {
            if (isMihon) {
                it.copyWith(mihonFiltersBySource = map)
            } else {
                it.copyWith(aniFiltersBySource = map)
            }
        }
        val q = state.query.trim()
        val gen = sourceGen
        if (q.isEmpty()) {
            // Filters with an empty search box = browse. The idle screen's "Top
            // picks" comes from home(), which takes no filters, so without this the
            // selection was stored and then silently ignored.
            browseWithFilters(event.sourceId, map[event.sourceId])
            return
        }
        val res = searchStatus(
            q,
            sourceId = event.sourceId,
            filtersJson = map[event.sourceId],
        )
        if (closed || state.query.trim() != q || gen != sourceGen) return
        synchronized(emitLock) {
            val groups = _state.value.groups.toMutableList()
            val idx = groups.indexOfFirst { it.sourceId == event.sourceId }
            if (res.items.isEmpty()) {
                if (idx >= 0) groups.removeAt(idx)
            } else {
                val arrival = if (idx >= 0) groups[idx].arrivalIndex else groups.size
                val g = SourceResultGroup(
                    sourceId = event.sourceId,
                    sourceName = repo.displayName(event.sourceId),
                    items = res.items,
                    arrivalIndex = arrival,
                )
                if (idx >= 0) groups[idx] = g else groups.add(g)
            }
            _state.value = _state.value.copyWith(groups = groups)
        }
    }

    /**
     * Runs an empty-query search carrying only [filtersJson] and parks the
     * results in `filteredBrowse`, which the idle screen shows in place of "Top
     * picks". A cleared selection (null/empty) drops straight back to the normal
     * idle view instead of issuing a pointless unfiltered search.
     *
     * Failures clear the browse rather than surfacing an error.
     */
    private suspend fun browseWithFilters(sourceId: String, filtersJson: String?) {
        if (filtersJson.isNullOrEmpty()) {
            emitTransform {
                it.copyWith(
                    filteredBrowse = emptyList(),
                    filteredBrowseSourceId = "",
                    filteredBrowseLoading = false,
                )
            }
            return
        }
        emitTransform { it.copyWith(filteredBrowseLoading = true) }
        val gen = sourceGen
        try {
            val res = searchStatus("", sourceId = sourceId, filtersJson = filtersJson)
            if (closed || state.query.trim().isNotEmpty() || gen != sourceGen) return
            emitTransform {
                it.copyWith(
                    filteredBrowse = res.items,
                    filteredBrowseSourceId = if (res.items.isEmpty()) "" else sourceId,
                    filteredBrowsePage = 1,
                    filteredBrowseLoadingMore = false,
                    filteredBrowseLoading = false,
                    filteredBrowseAtEnd = false,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (closed || gen != sourceGen) return
            emitTransform {
                it.copyWith(
                    filteredBrowse = emptyList(),
                    filteredBrowseSourceId = "",
                    filteredBrowseLoading = false,
                )
            }
        }
    }

    /**
     * Appends the next page of a filters-only browse (infinite scroll).
     *
     * A source that returns nothing, or only titles already on screen, is out of
     * pages — some sources repeat the first page forever rather than 404ing, so
     * the dedupe result decides, not just an empty list.
     */
    private suspend fun onFilteredBrowseMore() {
        if (!state.canLoadMoreFilteredBrowse) return
        val sourceId = state.filteredBrowseSourceId
        val filtersJson = state.filterSelectionFor(sourceId)
        if (sourceId.isEmpty() || filtersJson.isNullOrEmpty()) return

        val nextPage = state.filteredBrowsePage + 1
        emitTransform { it.copyWith(filteredBrowseLoadingMore = true) }
        val gen = sourceGen
        try {
            val res = searchStatus(
                "",
                sourceId = sourceId,
                filtersJson = filtersJson,
                page = nextPage,
            )
            if (closed || gen != sourceGen) return
            emitTransform { current ->
                val seen = current.filteredBrowse.mapTo(mutableSetOf()) { it.url }
                val fresh = res.items.filter { it.url !in seen }
                current.copyWith(
                    filteredBrowse = if (fresh.isEmpty()) {
                        current.filteredBrowse
                    } else {
                        current.filteredBrowse + fresh
                    },
                    filteredBrowsePage = nextPage,
                    filteredBrowseLoadingMore = false,
                    filteredBrowseAtEnd = fresh.isEmpty(),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (closed) return
            // Stop paging on failure rather than retrying on every scroll tick.
            emitTransform {
                it.copyWith(
                    filteredBrowseLoadingMore = false,
                    filteredBrowseAtEnd = true,
                )
            }
        }
    }

    /**
     * Mode switched — drop everything the previous mode fetched. The query text
     * is kept so re-running it in the new mode is one tap, but nothing is
     * searched automatically.
     */
    private fun onModeChanged() {
        runGen++ // orphan any in-flight fan-out from the old mode
        emitTransform {
            it.copyWith(
                status = SearchStatus.IDLE,
                groups = emptyList(),
                respondedSources = emptySet(),
                suggestions = emptyList(),
                sourceFilter = K_ALL_SOURCES,
                ecosystem = SearchEcosystem.ALL,
            )
        }
    }

    /**
     * Switches a pinned search to another installed source for this search
     * page only (Home's catalogue and the active source stay as they are),
     * drops the old source's results and re-runs the current query.
     *
     * Ignored for an unpinned search, an unknown source, or the source
     * already in use; switching back to [fixedSourceId] is always allowed.
     */
    private suspend fun onPinnedSourceChanged(event: SearchPinnedSourceChanged) {
        if (fixedSourceId == null || event.sourceId == pinnedSourceId) return
        // The pinned source itself (Stremio included) is always a way back.
        if (event.sourceId != fixedSourceId &&
            switchableSources().none { it.id == event.sourceId }
        ) {
            return
        }
        runGen++ // orphan the old source's run
        sourceGen++ // and its Top picks, filter re-fetches and browses
        suggestSeq++
        suggestJob?.cancel()
        emitTransform {
            it.copyWith(
                switchedSourceId = event.sourceId,
                status = SearchStatus.IDLE,
                groups = emptyList(),
                respondedSources = emptySet(),
                failedSources = emptyMap(),
                queriedSources = emptySet(),
                suggestions = emptyList(),
                trending = emptyList(),
                sourceFilter = K_ALL_SOURCES,
                ecosystem = SearchEcosystem.ALL,
                filteredBrowse = emptyList(),
                filteredBrowseSourceId = "",
                filteredBrowsePage = 1,
                filteredBrowseLoading = false,
                filteredBrowseLoadingMore = false,
                filteredBrowseAtEnd = false,
                clearError = true,
            )
        }
        val q = state.query.trim()
        if (q.isNotEmpty()) runSearch(q)
    }

    /** Dart `close()`: stop emitting and cancel pending autocomplete. */
    fun close() {
        closed = true
        suggestJob?.cancel()
    }

    companion object {
        /**
         * Hard cap on one source's search.
         *
         * [CatalogueRepository.searchStatus] never throws and has no timeout of its
         * own — a provider that hangs outright (a stuck native bridge, a Cloudflare
         * WebView solve that never resolves) simply never answers. 60s leaves a
         * genuinely slow source room to answer while bounding the skeleton.
         *
         * NOTE: `withTimeoutOrNull` cancels the coroutine; a provider stuck in a
         * non-cancellable native/JS call may keep running in the background, but
         * its result is dropped by the run-generation check either way.
         */
        const val SOURCE_TIMEOUT_MS: Long = 60_000L

        /** What a capped-out search returns — shaped like a normal empty result. */
        private fun timedOut(): SearchStatusResult =
            SearchStatusResult(emptyList(), SourceOutcome.TIMEOUT)

        /**
         * Seeds the bloc with the user's remembered filter/sort choices so they
         * persist across screen opens. Unknown names (e.g. an old 'rating' sort)
         * fall back to defaults.
         */
        private fun restoredState(prefs: SearchPrefs): SearchState = SearchState(
            contentFilter = SearchContentFilter.fromWireName(prefs.contentFilterName),
            sort = SearchSort.fromWireName(prefs.sortName),
            audioFilter = SearchAudioFilter.fromWireName(prefs.audioFilterName),
            genreFilter = prefs.genre,
            statusFilter = SearchStatusFilter.fromWireName(prefs.statusFilterName),
            currentSourceOnly = prefs.currentSourceOnly,
        )
    }
}
