/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/bloc/search_state.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import com.example.core.mangayomi.mangayomiContentTypeOf
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.ProviderType
import com.example.core.models.normalizeTitle
import com.example.core.repository.SourceOutcome
import java.util.Calendar
import java.util.Locale

enum class SearchStatus { IDLE, LOADING, SUCCESS, ERROR }

enum class SearchSort(val label: String) {
    BEST_MATCH("Best match"),
    NEWEST("Newest"),
    TITLE_ASC("Title A–Z"),
    TITLE_DESC("Title Z–A"),
    ;

    /** Dart enum name, as persisted by SearchPrefs. */
    val wireName: String
        get() = when (this) {
            BEST_MATCH -> "bestMatch"
            NEWEST -> "newest"
            TITLE_ASC -> "titleAsc"
            TITLE_DESC -> "titleDesc"
        }

    companion object {
        fun fromWireName(name: String?): SearchSort =
            entries.firstOrNull { it.wireName == name } ?: BEST_MATCH
    }
}

/**
 * Content-type filter for results (CloudStream-style). The [MediaItem] model
 * only distinguishes anime vs movie, so "Movies & Series" covers everything
 * non-anime.
 */
enum class SearchContentFilter(val label: String) {
    ALL("All"),
    ANIME("Anime"),
    MOVIES("Movies & Series"),
    ;

    val wireName: String
        get() = when (this) {
            ALL -> "all"
            ANIME -> "anime"
            MOVIES -> "movies"
        }

    /** True when [item] passes this content-type filter. */
    fun matches(item: MediaItem): Boolean = when (this) {
        ALL -> true
        ANIME -> item.type == ProviderType.ANIME
        MOVIES -> item.type == ProviderType.MOVIE
    }

    companion object {
        fun fromWireName(name: String?): SearchContentFilter =
            entries.firstOrNull { it.wireName == name } ?: ALL
    }
}

/**
 * Audio-track filter (anime mode only — see [MediaItem.subCount]/[MediaItem.dubCount],
 * the same real data that already drives the SUB/DUB poster badges).
 */
enum class SearchAudioFilter(val label: String) {
    ANY("Any"),
    SUBBED("Subbed"),
    DUBBED("Dubbed"),
    ;

    val wireName: String
        get() = when (this) {
            ANY -> "any"
            SUBBED -> "subbed"
            DUBBED -> "dubbed"
        }

    /** True when [item] passes this audio filter. */
    fun matches(item: MediaItem): Boolean = when (this) {
        ANY -> true
        SUBBED -> (item.subCount ?: 0) > 0
        DUBBED -> (item.dubCount ?: 0) > 0
    }

    companion object {
        fun fromWireName(name: String?): SearchAudioFilter =
            entries.firstOrNull { it.wireName == name } ?: ANY
    }
}

/**
 * Publication-status filter. Real data: [MediaItem.status], carried from the
 * same Mihon/Aniyomi `status` field already parsed for MediaDetail.status.
 * Not mode-gated: both Mihon (manga) and Aniyomi (anime) sources report it.
 */
enum class SearchStatusFilter(val label: String) {
    ANY("Any"),
    ONGOING("Ongoing"),
    COMPLETED("Completed"),
    ;

    val wireName: String
        get() = when (this) {
            ANY -> "any"
            ONGOING -> "ongoing"
            COMPLETED -> "completed"
        }

    /** True when [item] passes this status filter. */
    fun matches(item: MediaItem): Boolean = when (this) {
        ANY -> true
        ONGOING -> item.status == MediaStatus.ONGOING
        COMPLETED -> item.status == MediaStatus.COMPLETED
    }

    companion object {
        fun fromWireName(name: String?): SearchStatusFilter =
            entries.firstOrNull { it.wireName == name } ?: ANY
    }
}

/**
 * Best-effort metadata helpers for [MediaItem]. [year] parses a release year
 * out of the title text (search results carry no such field) for the Newest
 * sort — [matchesGenre] does NOT parse titles, it compares against the
 * item's real, source-provided [MediaItem.genres]. Year is OPTIONAL: when it
 * can't be parsed, [SearchState]'s Newest sort treats the item as a
 * pass-through rather than dropping it.
 */
object SearchMeta {

    /**
     * Pulls a 4-digit release year out of a title (e.g. "Dune (2021)",
     * "Some Show 2019"). Only accepts a plausible film/TV range so a stray
     * number in a title (e.g. "Power Rangers 3000") doesn't masquerade as a year.
     */
    private val yearPattern = Regex("(?:19|20)\\d{2}")

    /**
     * [maxYear] caps plausible years (default current year + 1).
     * Callers sorting a whole list should compute it ONCE outside the loop
     * instead of letting every call hit the system clock.
     */
    fun year(item: MediaItem, maxYear: Int? = null): Int? {
        val cap = maxYear ?: (Calendar.getInstance().get(Calendar.YEAR) + 1)
        var best: Int? = null
        for (m in yearPattern.findAll(item.title)) {
            val y = m.value.toIntOrNull() ?: continue
            if (y < 1950 || y > cap) continue
            // Prefer the latest plausible year if a title carries more than one.
            if (best == null || y > best) best = y
        }
        return best
    }

    /**
     * True when [item] carries [genre] among its real (source-provided)
     * genres, case-insensitively and trimmed. Used only when a genre filter is
     * active. Items with no genre data never match a specific genre — that's
     * what filtering means — see [SearchState.hasItemsWithoutGenre] for the
     * UI's disclosure of that gap.
     */
    fun matchesGenre(item: MediaItem, genre: String): Boolean {
        val wanted = genre.trim().lowercase(Locale.ROOT)
        return item.genres.any { it.trim().lowercase(Locale.ROOT) == wanted }
    }
}

/** Results from one source (provider), for grouped cross-source search. */
data class SourceResultGroup(
    val sourceId: String,
    val sourceName: String,
    val items: List<MediaItem>,
    /**
     * Monotonic rank of WHEN this source's results landed (0 = arrived first).
     * Drives CloudStream-style section ordering — fast/non-empty sources float to
     * the top, slow ones sink — independently of the in-section item sort.
     */
    val arrivalIndex: Int = 0,
    val addonName: String? = null,
) {
    fun withItems(items: List<MediaItem>): SourceResultGroup = copy(items = items)
}

/** Sentinel source-filter value meaning "all sources". */
const val K_ALL_SOURCES: String = "__all__"

/**
 * The provider ecosystem a source belongs to. Drives the phone Search
 * ecosystem tab strip (All · Zangetsu · CloudStream · Aniyomi). [ALL] is the
 * default "no filter" tab, not a real ecosystem.
 */
enum class SearchEcosystem(val label: String) {
    ALL("All"),
    ZANGETSU("Zangetsu"),
    CLOUDSTREAM("CloudStream"),
    ANIYOMI("Aniyomi"),
    MIHON("Mihon"),
    LNREADER("LNReader"),
    MANGAYOMI("Mangayomi"),
}

/**
 * Maps a [sourceId] to its ecosystem from the id prefix: `ani:` → Aniyomi,
 * `cs:` → CloudStream, anything else → Zangetsu (the app's own JS providers).
 * Never returns [SearchEcosystem.ALL] — that's the "no filter" tab.
 */
fun ecosystemOf(sourceId: String): SearchEcosystem {
    if (sourceId.startsWith("ani:")) return SearchEcosystem.ANIYOMI
    if (sourceId.startsWith("cs:")) return SearchEcosystem.CLOUDSTREAM
    // Manga and novel extensions carry their own prefixes and belong to their own
    // ecosystems. Without these they fell through to Zangetsu, so a MangaDex
    // result sat under a tab labelled "Zangetsu" and no Mihon tab ever appeared.
    if (sourceId.startsWith("mihon:")) return SearchEcosystem.MIHON
    if (sourceId.startsWith("lnr:")) return SearchEcosystem.LNREADER
    if (mangayomiContentTypeOf(sourceId) != null) {
        return SearchEcosystem.MANGAYOMI
    }
    return SearchEcosystem.ZANGETSU
}

/**
 * The ecosystem tabs to offer for the given installed [sourceIds]. Always
 * leads with [SearchEcosystem.ALL]; each real ecosystem is included only when
 * at least one installed source belongs to it — so e.g. the Aniyomi tab never
 * appears until an Aniyomi source is installed.
 */
fun ecosystemTabsFor(sourceIds: Iterable<String>): List<SearchEcosystem> {
    val present = sourceIds.mapTo(mutableSetOf()) { ecosystemOf(it) }
    return buildList {
        add(SearchEcosystem.ALL)
        for (e in listOf(
            SearchEcosystem.ZANGETSU,
            SearchEcosystem.CLOUDSTREAM,
            SearchEcosystem.ANIYOMI,
            SearchEcosystem.MIHON,
            SearchEcosystem.LNREADER,
            SearchEcosystem.MANGAYOMI,
        )) {
            if (e in present) add(e)
        }
    }
}

data class SearchState(
    val status: SearchStatus = SearchStatus.IDLE,
    val query: String = "",
    /** Per-source result groups (cross-source search). */
    val groups: List<SourceResultGroup> = emptyList(),
    /** Active source-filter chip: [K_ALL_SOURCES] or a specific sourceId. */
    val sourceFilter: String = K_ALL_SOURCES,
    /**
     * Active ecosystem tab (phone Search). [SearchEcosystem.ALL] (default) shows
     * every ecosystem's groups together; any other value narrows the rendered
     * groups to that one ecosystem.
     */
    val ecosystem: SearchEcosystem = SearchEcosystem.ALL,
    /**
     * When true the search is scoped to ONLY the active Home source (the heavy
     * search never fans out). When false the legacy multi-source search runs.
     */
    val currentSourceOnly: Boolean = true,
    val sort: SearchSort = SearchSort.BEST_MATCH,
    /**
     * Active content-type filter (All / Anime / Movies & Series). Only
     * meaningful — and only shown — in anime mode.
     */
    val contentFilter: SearchContentFilter = SearchContentFilter.ALL,
    /** Active audio filter (Any / Subbed / Dubbed). Anime mode only. */
    val audioFilter: SearchAudioFilter = SearchAudioFilter.ANY,
    /**
     * Active genre filter, or null for "Any". Matched against
     * [MediaItem.genres] — see [SearchMeta.matchesGenre].
     */
    val genreFilter: String? = null,
    /** Active publication-status filter (Any / Ongoing / Completed). */
    val statusFilter: SearchStatusFilter = SearchStatusFilter.ANY,
    val error: String? = null,
    /** Trending titles for the idle screen (loaded once). */
    val trending: List<MediaItem> = emptyList(),
    /** Live title/history autocomplete shown under the field while typing. */
    val suggestions: List<String> = emptyList(),
    /**
     * Per-source Aniyomi filter selections: maps `ani:` source ids to a
     * selection JSON string produced by AniyomiFilters.toSelectionJson.
     */
    val aniFiltersBySource: Map<String, String> = emptyMap(),
    /**
     * Mihon twin of [aniFiltersBySource]: maps `mihon:` source ids to a
     * selection JSON string produced by MihonFilters.toSelectionJson. Kept as
     * a SEPARATE map so a stored selection is always parsed back with the
     * matching ecosystem's parser.
     */
    val mihonFiltersBySource: Map<String, String> = emptyMap(),
    /**
     * Ids of sources that have FINISHED responding for the current search run
     * (ok, empty, or error) — independent of whether they actually produced a
     * [SourceResultGroup]. Reset at the start of every run. Drives the
     * "still loading" skeletons: pending = queried − responded.
     */
    val respondedSources: Set<String> = emptySet(),
    /**
     * Sources that FAILED this run, mapped to why (timeout / blocked / error).
     * Reset at the start of every run, same as [respondedSources].
     */
    val failedSources: Map<String, SourceOutcome> = emptyMap(),
    /**
     * The sources this run actually QUERIED. Reset at the start of every run.
     * Publishing the real list makes pending = queried − responded, which
     * can't drift from what the bloc did.
     */
    val queriedSources: Set<String> = emptySet(),
    /**
     * Results of a filters-only browse — source filters applied with an empty
     * search box. Empty means no filtered browse is active and the idle view
     * renders exactly as it always has.
     */
    val filteredBrowse: List<MediaItem> = emptyList(),
    /** Source the [filteredBrowse] results came from; '' when inactive. */
    val filteredBrowseSourceId: String = "",
    /** Last page fetched for [filteredBrowse]; paging appends from here. */
    val filteredBrowsePage: Int = 1,
    /** A next page is in flight — stops the scroll listener firing repeatedly. */
    val filteredBrowseLoadingMore: Boolean = false,
    /**
     * The FIRST page of a filters-only browse is in flight. [status] stays
     * [SearchStatus.IDLE] throughout one of these.
     */
    val filteredBrowseLoading: Boolean = false,
    /** The source returned nothing more, so paging stops asking. */
    val filteredBrowseAtEnd: Boolean = false,
    /**
     * Source picked on the search page for a pinned (Home Source Catalogue)
     * search, replacing the pinned one for this search page only; null keeps
     * the pinned source.
     */
    val switchedSourceId: String? = null,
) {
    /** Whether a filters-only browse is currently showing. */
    val hasFilteredBrowse: Boolean
        get() = filteredBrowse.isNotEmpty()

    /** Whether another page is worth requesting. */
    val canLoadMoreFilteredBrowse: Boolean
        get() = hasFilteredBrowse && !filteredBrowseLoadingMore && !filteredBrowseAtEnd

    /**
     * True when any client-side filter narrows the results (drives the active
     * tint on the filter button and the "no results — clear filters" hint).
     * Deliberately excludes [sort] — a sort choice reorders, never narrows.
     */
    val hasActiveFilter: Boolean
        get() = contentFilter != SearchContentFilter.ALL ||
            audioFilter != SearchAudioFilter.ANY ||
            genreFilter != null ||
            statusFilter != SearchStatusFilter.ANY

    /**
     * Count of non-default selections across the whole merged Filters sheet —
     * [sort] included, unlike [hasActiveFilter] — for the sheet header/toolbar
     * badge.
     */
    val activeFilterCount: Int
        get() = (if (sort != SearchSort.BEST_MATCH) 1 else 0) +
            (if (contentFilter != SearchContentFilter.ALL) 1 else 0) +
            (if (audioFilter != SearchAudioFilter.ANY) 1 else 0) +
            (if (genreFilter != null) 1 else 0) +
            (if (statusFilter != SearchStatusFilter.ANY) 1 else 0)

    /** Applies the content-type + audio + genre + status filters to [item]. */
    private fun passes(item: MediaItem): Boolean {
        if (!contentFilter.matches(item)) return false
        if (!audioFilter.matches(item)) return false
        val genre = genreFilter
        if (genre != null && !SearchMeta.matchesGenre(item, genre)) return false
        if (!statusFilter.matches(item)) return false
        return true
    }

    /**
     * True when [sourceId]'s ecosystem matches the active tab. The default "All"
     * tab matches every ecosystem, so nothing is filtered.
     */
    private fun inEcosystem(sourceId: String): Boolean =
        ecosystem == SearchEcosystem.ALL || ecosystemOf(sourceId) == ecosystem

    /**
     * Total results across every source in the active ecosystem, honouring all
     * client-side filters.
     */
    val totalCount: Int
        get() = groups.sumOf { g ->
            if (inEcosystem(g.sourceId)) g.items.count { passes(it) } else 0
        }

    /** Result count for one source group under the active filters. */
    fun countFor(g: SourceResultGroup): Int = g.items.count { passes(it) }

    /**
     * Genre pills to offer in the filter sheet, derived from the actual result
     * set. De-duplicated case-insensitively (first-seen capitalisation wins),
     * sorted alphabetically, capped at 20.
     */
    val availableGenres: List<String>
        get() {
            val byLower = LinkedHashMap<String, String>()
            for (g in groups) {
                for (item in g.items) {
                    for (genre in item.genres) {
                        val trimmed = genre.trim()
                        if (trimmed.isEmpty()) continue
                        byLower.putIfAbsent(trimmed.lowercase(Locale.ROOT), trimmed)
                    }
                }
            }
            return byLower.values
                .sortedBy { it.lowercase(Locale.ROOT) }
                .take(20)
        }

    /**
     * True when at least one result across all groups has no genre data.
     * Drives a small disclosure under the genre pills when a genre filter is
     * active.
     */
    val hasItemsWithoutGenre: Boolean
        get() = groups.any { g -> g.items.any { it.genres.isEmpty() } }

    /**
     * True when at least one result across all groups carries a (real, source-
     * reported) publication status. Drives whether the filter sheet's Status
     * group shows at all.
     */
    val hasAnyStatus: Boolean
        get() = groups.any { g -> g.items.any { it.status != null } }

    /** True when at least one result reports a sub or dub count. */
    val hasAnyAudio: Boolean
        get() = groups.any { g ->
            g.items.any { (it.subCount ?: 0) > 0 || (it.dubCount ?: 0) > 0 }
        }

    /**
     * Result groups (in the active ecosystem) that have at least one item under
     * the active filters.
     */
    val visibleGroups: List<SourceResultGroup>
        get() = groups.filter { inEcosystem(it.sourceId) && countFor(it) > 0 }

    /**
     * Groups in the active ecosystem whose SOURCE returned at least one result,
     * IGNORING the content/audio/genre filters. Drives the source-filter chip
     * row so it stays put even when a filter empties the current view.
     *
     * Whenever there's a query, chips are ordered best-matching-source first —
     * the SAME order as [sortedVisibleGroups]. Ties keep arrival order; an
     * empty query keeps pure arrival order.
     */
    val sourceChipGroups: List<SourceResultGroup>
        get() {
            val raw = groups.filter { inEcosystem(it.sourceId) && it.items.isNotEmpty() }
            if (query.trim().isEmpty()) return raw
            val m = queryMatch
            val score = raw.associate { it.sourceId to bestScore(it.items, m) }
            // Decorate with the original (arrival) index so equal scores stay put.
            return raw.withIndex()
                .sortedWith { a, b ->
                    val first = catalogueFirst(a.value, b.value)
                    if (first != 0) return@sortedWith first
                    val c = (score[b.value.sourceId] ?: 0.0)
                        .compareTo(score[a.value.sourceId] ?: 0.0)
                    if (c != 0) c else a.index.compareTo(b.index)
                }
                .map { it.value }
        }

    /**
     * Per-source groups, each already filtered + sorted. With a query, SECTION
     * order leads with the best-matching source; with an empty query it's
     * CloudStream-style ARRIVAL order. Honours the active source-filter chip.
     */
    val sortedVisibleGroups: List<SourceResultGroup>
        get() {
            val out = ArrayList<SourceResultGroup>()
            for (g in groups) {
                if (!inEcosystem(g.sourceId)) continue
                if (sourceFilter != K_ALL_SOURCES && g.sourceId != sourceFilter) continue
                val items = sortItems(g.items.filter { passes(it) })
                if (items.isEmpty()) continue
                out.add(g.withItems(items))
            }
            // Section order. Whenever there's a query, lead with the source whose
            // best result most closely matches it (relevance-first), and fall back
            // to arrival order for sources that match equally well.
            if (query.trim().isNotEmpty()) {
                val m = queryMatch
                val score = out.associate { it.sourceId to bestScore(it.items, m) }
                out.sortWith { a, b ->
                    val c = catalogueFirst(a, b)
                    if (c != 0) return@sortWith c
                    val ra = score[a.sourceId] ?: 0.0
                    val rb = score[b.sourceId] ?: 0.0
                    if (ra != rb) {
                        rb.compareTo(ra) // better-matching source first
                    } else {
                        a.arrivalIndex.compareTo(b.arrivalIndex) // else fastest first
                    }
                }
            } else {
                out.sortWith { a, b ->
                    val c = catalogueFirst(a, b)
                    if (c != 0) c else a.arrivalIndex.compareTo(b.arrivalIndex)
                }
            }
            return out
        }

    /**
     * Flat results for the selected source + filters, with the current sort
     * applied. Used by the legacy flat grid path.
     */
    val visibleResults: List<MediaItem>
        get() {
            val base = ArrayList<MediaItem>()
            for (g in groups) {
                if (!inEcosystem(g.sourceId)) continue
                if (sourceFilter != K_ALL_SOURCES && g.sourceId != sourceFilter) continue
                for (item in g.items) {
                    if (passes(item)) base.add(item)
                }
            }
            return sortItems(base)
        }

    /** The query normalised for exact/prefix/substring checks plus its tokens. */
    private val queryMatch: Pair<String, List<String>>
        get() = normalizeTitle(query) to query
            .lowercase(Locale.ROOT)
            .split(WORD_SPLIT)
            .filter { it.isNotEmpty() }

    /**
     * Memo of [scoreItem] results for this SearchState instance, keyed on
     * (sourceId, url). Safe to scope to the instance: SearchState is immutable
     * and rebuilt on every emission, and `query` never changes on an existing
     * instance, so a score cached here can't go stale under it.
     */
    private val scoreCache = HashMap<Pair<String, String>, Double>()

    /**
     * Relevance of [item] to a precomputed query match [m], 0–100 (higher =
     * better). Scores against BOTH the source title and the English title and
     * keeps the best.
     */
    private fun scoreItem(item: MediaItem, m: Pair<String, List<String>>): Double =
        scoreCache.getOrPut(item.sourceId to item.url) { scoreItemUncached(item, m) }

    private fun scoreItemUncached(
        item: MediaItem,
        m: Pair<String, List<String>>,
    ): Double {
        val (q, tokens) = m
        if (q.isEmpty()) return 0.0
        fun scoreOf(cand: String?): Double {
            if (cand == null) return 0.0
            val t = normalizeTitle(cand)
            if (t.isEmpty()) return 0.0
            if (t == q) return 100.0 // exact
            if (t.startsWith(q)) return 80.0 // prefix
            if (t.contains(q)) return 60.0 // substring
            if (tokens.isEmpty()) return 0.0
            val matched = tokens.count { t.contains(it) }
            if (matched == tokens.size) return 40.0 // all words present
            return matched.toDouble() / tokens.size * 30.0 // partial word overlap
        }
        val a = scoreOf(item.title)
        val b = scoreOf(item.englishTitle)
        return if (a > b) a else b
    }

    /** A section's relevance = the best [scoreItem] among its items. */
    private fun bestScore(
        items: List<MediaItem>,
        m: Pair<String, List<String>>,
    ): Double {
        var best = 0.0
        for (e in items) {
            val s = scoreItem(e, m)
            if (s > best) best = s
        }
        return best
    }

    /**
     * Applies [sort] to a list of items. Best-match ranks by query relevance;
     * newest falls back to title order for items lacking a parseable year.
     */
    private fun sortItems(items: List<MediaItem>): List<MediaItem> = when (sort) {
        SearchSort.BEST_MATCH -> {
            // Rank by how well each title matches the query, keeping the source's
            // own order on ties. An empty query leaves the list untouched.
            if (query.trim().isEmpty()) {
                items
            } else {
                val m = queryMatch
                items.withIndex()
                    .map { Triple(it.value, it.index, scoreItem(it.value, m)) }
                    .sortedWith { a, b ->
                        val c = b.third.compareTo(a.third)
                        if (c != 0) c else a.second.compareTo(b.second)
                    }
                    .map { it.first }
            }
        }
        SearchSort.TITLE_ASC ->
            items.sortedBy { it.title.lowercase(Locale.ROOT) }
        SearchSort.TITLE_DESC ->
            items.sortedByDescending { it.title.lowercase(Locale.ROOT) }
        SearchSort.NEWEST -> {
            val maxYear = Calendar.getInstance().get(Calendar.YEAR) + 1
            items.sortedWith { a, b ->
                val ya = SearchMeta.year(a, maxYear)
                val yb = SearchMeta.year(b, maxYear)
                when {
                    ya == null && yb == null ->
                        a.title.lowercase(Locale.ROOT)
                            .compareTo(b.title.lowercase(Locale.ROOT))
                    ya == null -> 1 // unknown years sink to the bottom
                    yb == null -> -1
                    else -> yb.compareTo(ya)
                }
            }
        }
    }

    /**
     * Stored per-source filter selection JSON for [sourceId], regardless of
     * ecosystem — looks in [mihonFiltersBySource] for `mihon:` ids and
     * [aniFiltersBySource] for everything else.
     */
    fun filterSelectionFor(sourceId: String): String? =
        if (sourceId.startsWith("mihon:")) {
            mihonFiltersBySource[sourceId]
        } else {
            aniFiltersBySource[sourceId]
        }

    /**
     * Dart `copyWith` semantics: a null argument keeps the current value;
     * [clearGenreFilter] / [clearError] explicitly null those fields. (The
     * generated data-class `copy` also exists but cannot distinguish
     * "keep" from "set null" the way the Dart call sites rely on.)
     */
    fun copyWith(
        status: SearchStatus? = null,
        query: String? = null,
        groups: List<SourceResultGroup>? = null,
        sourceFilter: String? = null,
        ecosystem: SearchEcosystem? = null,
        currentSourceOnly: Boolean? = null,
        sort: SearchSort? = null,
        contentFilter: SearchContentFilter? = null,
        audioFilter: SearchAudioFilter? = null,
        genreFilter: String? = null,
        clearGenreFilter: Boolean = false,
        statusFilter: SearchStatusFilter? = null,
        error: String? = null,
        clearError: Boolean = false,
        trending: List<MediaItem>? = null,
        suggestions: List<String>? = null,
        aniFiltersBySource: Map<String, String>? = null,
        mihonFiltersBySource: Map<String, String>? = null,
        respondedSources: Set<String>? = null,
        failedSources: Map<String, SourceOutcome>? = null,
        queriedSources: Set<String>? = null,
        filteredBrowse: List<MediaItem>? = null,
        filteredBrowseSourceId: String? = null,
        filteredBrowsePage: Int? = null,
        filteredBrowseLoadingMore: Boolean? = null,
        filteredBrowseLoading: Boolean? = null,
        filteredBrowseAtEnd: Boolean? = null,
        switchedSourceId: String? = null,
    ): SearchState = SearchState(
        status = status ?: this.status,
        query = query ?: this.query,
        groups = groups ?: this.groups,
        sourceFilter = sourceFilter ?: this.sourceFilter,
        ecosystem = ecosystem ?: this.ecosystem,
        currentSourceOnly = currentSourceOnly ?: this.currentSourceOnly,
        sort = sort ?: this.sort,
        contentFilter = contentFilter ?: this.contentFilter,
        audioFilter = audioFilter ?: this.audioFilter,
        genreFilter = if (clearGenreFilter) null else (genreFilter ?: this.genreFilter),
        statusFilter = statusFilter ?: this.statusFilter,
        error = if (clearError) null else (error ?: this.error),
        trending = trending ?: this.trending,
        suggestions = suggestions ?: this.suggestions,
        aniFiltersBySource = aniFiltersBySource ?: this.aniFiltersBySource,
        mihonFiltersBySource = mihonFiltersBySource ?: this.mihonFiltersBySource,
        respondedSources = respondedSources ?: this.respondedSources,
        failedSources = failedSources ?: this.failedSources,
        queriedSources = queriedSources ?: this.queriedSources,
        filteredBrowse = filteredBrowse ?: this.filteredBrowse,
        filteredBrowseSourceId = filteredBrowseSourceId ?: this.filteredBrowseSourceId,
        filteredBrowsePage = filteredBrowsePage ?: this.filteredBrowsePage,
        filteredBrowseLoadingMore =
            filteredBrowseLoadingMore ?: this.filteredBrowseLoadingMore,
        filteredBrowseLoading = filteredBrowseLoading ?: this.filteredBrowseLoading,
        filteredBrowseAtEnd = filteredBrowseAtEnd ?: this.filteredBrowseAtEnd,
        switchedSourceId = switchedSourceId ?: this.switchedSourceId,
    )

    private companion object {
        val WORD_SPLIT = Regex("[^a-z0-9]+")

        /**
         * Catalogue providers' rows (TV all-sources search, ids `meta:…`) lead,
         * above every source's row.
         */
        fun catalogueFirst(a: SourceResultGroup, b: SourceResultGroup): Int {
            val ca = a.sourceId.startsWith("meta:")
            val cb = b.sourceId.startsWith("meta:")
            return if (ca == cb) 0 else if (ca) -1 else 1
        }
    }
}
