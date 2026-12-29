/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/bloc/search_event.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

sealed interface SearchEvent

data class SearchQueryChanged(val query: String) : SearchEvent

data class SearchSortChanged(val sort: SearchSort) : SearchEvent

data object SearchSubmitted : SearchEvent

/**
 * Explicitly runs the full multi-source search NOW (Enter / search icon /
 * suggestion tap). Optionally sets [query] first (used by suggestion taps so
 * the field and the query stay in sync). This is the ONLY trigger for the
 * heavy provider search — typing never starts it.
 */
data class SearchRunRequested(val query: String? = null) : SearchEvent

/**
 * Carries fresh autocomplete suggestions (history + live titles) to display
 * under the field while typing.
 */
data class SearchSuggestionsUpdated(val suggestions: List<String>) : SearchEvent

/**
 * Flips the search SCOPE between "current source only" and "all sources".
 * Persists the choice and re-runs the current query so it takes effect now.
 */
data class SearchScopeChanged(val currentSourceOnly: Boolean) : SearchEvent

/** Switches the active source-filter chip ([K_ALL_SOURCES] or a sourceId). */
data class SearchSourceFilterChanged(val sourceId: String) : SearchEvent

/**
 * Switches the active ecosystem tab (All / Zangetsu / CloudStream / Aniyomi).
 * Purely a view filter over the already-loaded groups — never re-runs search.
 */
data class SearchEcosystemChanged(val ecosystem: SearchEcosystem) : SearchEvent

/** Switches the content-type filter (All / Anime / Movies & Series). */
data class SearchContentFilterChanged(val filter: SearchContentFilter) : SearchEvent

/** Sets (or clears, with null) the best-effort genre keyword filter. */
data class SearchGenreFilterChanged(val genre: String?) : SearchEvent

/** Switches the audio filter (Any / Subbed / Dubbed). Anime mode only. */
data class SearchAudioFilterChanged(val filter: SearchAudioFilter) : SearchEvent

/** Switches the publication-status filter (Any / Ongoing / Completed). */
data class SearchStatusFilterChanged(val filter: SearchStatusFilter) : SearchEvent

/** Fired once on open to load trending titles for the idle screen. */
data object SearchStarted : SearchEvent

/**
 * Applies (or clears, with an empty [selectionJson]) the per-source Aniyomi
 * filter selection for [sourceId], then re-runs just that source's search.
 */
data class SearchSourceFiltersApplied(
    val sourceId: String,
    val selectionJson: String,
) : SearchEvent

/**
 * Requests the next page of a filters-only browse (infinite scroll), matching
 * how Aniyomi keeps paging a filtered browse as you scroll. Ignored when no
 * browse is active, one is already in flight, or the source ran out of pages.
 */
data object SearchFilteredBrowseMore : SearchEvent

/**
 * The app-wide content mode changed (Streaming ⇄ Manga ⇄ Novel). Results only
 * make sense in the mode they were fetched in, so the bloc drops them; the
 * query text stays put, but nothing re-runs on its own.
 */
data object SearchModeChanged : SearchEvent

/**
 * Retries a search that failed. With [sourceId] it retries just that one
 * source in place; with null it retries everything that failed.
 */
data class SearchRetryRequested(val sourceId: String? = null) : SearchEvent

/**
 * Switches a pinned (Home Source Catalogue) search to [sourceId] for this
 * search page only, and re-runs the current query there.
 */
data class SearchPinnedSourceChanged(
    /** Installed source to search from now on. */
    val sourceId: String,
) : SearchEvent
