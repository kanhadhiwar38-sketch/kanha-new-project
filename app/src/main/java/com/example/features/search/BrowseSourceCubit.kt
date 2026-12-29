/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/cubit/browse_source_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import com.example.core.models.HomeSection
import com.example.core.models.MediaItem
import com.example.core.repository.CatalogueRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class BrowseSourceState(
    val sections: List<HomeSection> = emptyList(),
    val loading: Boolean = true,
    /**
     * The source threw. Distinct from "returned nothing" — an empty catalogue
     * is a legitimate answer and must not be dressed up as a failure.
     */
    val failed: Boolean = false,
    /** A search request is in flight. */
    val searching: Boolean = false,
    /**
     * The search itself threw. Distinct from [searchResults] coming back
     * empty, same reasoning as [failed] vs. an empty catalogue.
     */
    val searchFailed: Boolean = false,
    /**
     * Non-null once a search has completed — the screen shows these instead
     * of [sections] until the query is cleared. Null means "browsing", not
     * "searched and found nothing" (that's an empty, non-null list).
     */
    val searchResults: List<MediaItem>? = null,
    /**
     * The source's own filter selection currently applied, as selection JSON.
     * Empty means unfiltered.
     */
    val filtersJson: String = "",
    /** The query behind [searchResults], kept so the next page can ask for it. */
    val query: String = "",
    /** Last page fetched. The first request is page 1. */
    val page: Int = 1,
    val loadingMore: Boolean = false,
    /**
     * No more pages: an empty page, or one whose items we already had. Sources
     * rarely report a total, so the end is something you discover.
     */
    val atEnd: Boolean = false,
) {
    /**
     * Whether the screen should be showing search results/spinner/failure
     * instead of the catalogue rows.
     */
    val isSearchActive: Boolean
        get() = searching || searchFailed || searchResults != null
}

/**
 * One source's own catalogue. Deliberately holds a [CatalogueRepository] and
 * is constructed with SourceRepository, never the Z Mode router: this screen
 * browses a real source by definition.
 */
class BrowseSourceCubit(
    private val repo: CatalogueRepository,
    val sourceId: String,
    /**
     * How long a source gets before the screen gives up on it.
     *
     * A source that never answers used to leave the spinner turning forever
     * with nothing to act on. Generous on purpose: a first visit to a
     * Cloudflare host pays for the challenge solve before the real request
     * even starts.
     */
    val timeoutMs: Long = 40_000L,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow(BrowseSourceState())
    val stateFlow: StateFlow<BrowseSourceState> = _state.asStateFlow()

    val state: BrowseSourceState
        get() = _state.value

    @Volatile
    private var closed = false

    private fun emit(next: BrowseSourceState) {
        if (!closed) _state.value = next
    }

    fun load() {
        scope.launch { loadNow() }
    }

    private suspend fun loadNow() {
        emit(BrowseSourceState())
        try {
            val sections = withTimeout(timeoutMs) { repo.home(sourceId = sourceId) }
            if (closed) return
            emit(BrowseSourceState(sections = sections, loading = false))
        } catch (ce: CancellationException) {
            // Timeout surfaces as CancellationException from withTimeout; only
            // rethrow when the cubit itself was closed.
            if (closed) throw ce
            emit(BrowseSourceState(loading = false, failed = true))
        } catch (_: Throwable) {
            if (closed) return
            emit(BrowseSourceState(loading = false, failed = true))
        }
    }

    /**
     * Runs a search scoped to [sourceId]. An empty/blank [query] just clears
     * back to the catalogue, same as [clearSearch].
     */
    fun search(query: String) {
        scope.launch { searchNow(query) }
    }

    private suspend fun searchNow(query: String) {
        val q = query.trim()
        val filters = state.filtersJson
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        emit(
            BrowseSourceState(
                sections = state.sections,
                loading = false,
                searching = true,
                filtersJson = state.filtersJson,
                query = q,
            ),
        )
        try {
            val results = if (filters.isNotEmpty() && sourceId.startsWith("mg:")) {
                withTimeout(timeoutMs) {
                    repo.searchStatus(q, sourceId = sourceId, filtersJson = filters)
                }.items
            } else {
                withTimeout(timeoutMs) { repo.search(q, sourceId = sourceId) }
            }
            if (closed) return
            emit(
                BrowseSourceState(
                    sections = state.sections,
                    loading = false,
                    searchResults = results,
                    filtersJson = filters,
                    query = q,
                ),
            )
        } catch (ce: CancellationException) {
            if (closed) throw ce
            emitSearchFailed(filters, q)
        } catch (_: Throwable) {
            if (closed) return
            emitSearchFailed(filters, q)
        }
    }

    private fun emitSearchFailed(filters: String, q: String) {
        emit(
            BrowseSourceState(
                sections = state.sections,
                loading = false,
                searchFailed = true,
                filtersJson = filters,
                query = q,
            ),
        )
    }

    /**
     * Applies the source's own filters (genre, sort, status) with no query.
     *
     * `home` takes no filters, so a filtered browse has to go through search.
     * That isn't a workaround: the extensions treat no-query-plus-filters as an
     * ordinary search and implement it that way, so we ask for the same thing.
     */
    fun applyFilters(filtersJson: String) {
        scope.launch { applyFiltersNow(filtersJson) }
    }

    private suspend fun applyFiltersNow(filtersJson: String) {
        if (filtersJson.isEmpty()) {
            clearSearch()
            return
        }
        emit(
            BrowseSourceState(
                sections = state.sections,
                loading = false,
                searching = true,
                filtersJson = filtersJson,
            ),
        )
        try {
            val res = repo.searchStatus(
                "",
                sourceId = sourceId,
                filtersJson = filtersJson,
            )
            if (closed) return
            emit(
                BrowseSourceState(
                    sections = state.sections,
                    loading = false,
                    searchResults = res.items,
                    filtersJson = filtersJson,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (closed) return
            emit(
                BrowseSourceState(
                    sections = state.sections,
                    loading = false,
                    searchFailed = true,
                    filtersJson = filtersJson,
                ),
            )
        }
    }

    /**
     * Appends the next page of whatever is on screen — a filtered browse or a
     * text search, both of which the source pages the same way.
     *
     * Stops on an empty page OR one that adds nothing new: sources rarely say
     * how many pages exist, and several answer an out-of-range page with the
     * first one again, which would otherwise scroll forever.
     */
    fun loadMore() {
        scope.launch { loadMoreNow() }
    }

    private suspend fun loadMoreNow() {
        if (state.loadingMore || state.atEnd || !state.isSearchActive) return
        val current = state.searchResults ?: emptyList()
        emit(copyState(loadingMore = true))
        try {
            val res = repo.searchStatus(
                state.query,
                sourceId = sourceId,
                filtersJson = state.filtersJson.ifEmpty { null },
                page = state.page + 1,
            )
            if (closed) return
            val seen = current.mapTo(mutableSetOf()) { it.url }
            val fresh = res.items.filter { seen.add(it.url) }
            emit(
                copyState(
                    searchResults = current + fresh,
                    page = state.page + 1,
                    loadingMore = false,
                    atEnd = fresh.isEmpty(),
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (closed) return
            // A failed page is not the end — the next scroll may work.
            emit(copyState(loadingMore = false))
        }
    }

    private fun copyState(
        searchResults: List<MediaItem>? = null,
        page: Int? = null,
        loadingMore: Boolean? = null,
        atEnd: Boolean? = null,
    ): BrowseSourceState = BrowseSourceState(
        sections = state.sections,
        loading = false,
        searchResults = searchResults ?: state.searchResults,
        filtersJson = state.filtersJson,
        query = state.query,
        page = page ?: state.page,
        loadingMore = loadingMore ?: state.loadingMore,
        atEnd = atEnd ?: state.atEnd,
    )

    /**
     * Drops the search results and returns to the already-loaded catalogue
     * rows — never re-fetches home.
     */
    fun clearSearch() {
        emit(
            BrowseSourceState(
                sections = state.sections,
                loading = state.loading,
                failed = state.failed,
            ),
        )
    }

    fun close() {
        closed = true
    }
}
