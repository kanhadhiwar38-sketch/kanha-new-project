/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/cubit/detail_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import com.example.core.anilist.aniListRateLimitOf
import com.example.core.di.sl
import com.example.core.error.CloudflareRequiredException
import com.example.core.error.isOfflineErrorConfirmed
import com.example.core.metadata.EnrichmentSeasonEntry
import com.example.core.metadata.EpisodeMetadataService
import com.example.core.metadata.MetadataEnrichment
import com.example.core.metadata.TitleBadges
import com.example.core.models.CastMember
import com.example.core.models.Episode
import com.example.core.models.MediaDetail
import com.example.core.models.MediaRelation
import com.example.core.models.MediaStatus
import com.example.core.models.ProviderType
import com.example.core.models.carryEpisodeDisplayMeta
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.TitlePrefsStore
import com.example.core.repository.CatalogueRepository
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lifecycle of the detail load. Mirrors Dart `DetailStatus`
 * (no `initial` — the cubit starts in [LOADING] since load fires immediately).
 */
enum class DetailStatus { LOADING, SUCCESS, ERROR }

/**
 * Immutable view-state for the Detail screen: the fetched [MediaDetail], the
 * sub/dub [category], the selected season, and the description-expanded flag.
 */
data class DetailState(
    val status: DetailStatus = DetailStatus.LOADING,
    val detail: MediaDetail? = null,
    /** 'sub' | 'dub'. Drives the Sub/Dub toggle. */
    val category: String = "sub",
    val selectedSeason: Int = 1,
    val descExpanded: Boolean = false,
    val error: String? = null,
    /** Cast + related titles, fetched async from a metadata API after load. */
    val cast: List<CastMember> = emptyList(),
    val relations: List<MediaRelation> = emptyList(),
    /** The franchise's seasons in order, when it has more than one. */
    val seasons: List<EnrichmentSeasonEntry> = emptyList(),
    /** URL to open in the visible WebView Cloudflare solve, when blocked. */
    val cloudflareUrl: String? = null,
    /**
     * True between the metadata landing and the episode list arriving. The
     * screen is usable in that window; only the episode list is still coming.
     */
    val episodesLoading: Boolean = false,
    val extrasLoading: Boolean = false,
    /**
     * True once the first enrichment cycle has fully settled (cast /
     * relations / seasons / badges / episode meta all landed or missed).
     * The Overview reveals those sections with a fade only while this is
     * false (Dart `_Reveal(animate: loading)`); afterwards — tab switches,
     * scroll back, refresh — they are simply there, never re-animated and
     * never behind a loading toggle again.
     */
    val extrasSettled: Boolean = false,
    /** Age tag + IMDb score for the Overview's top row. */
    val badges: TitleBadges? = null,
)

/**
 * Detail loader/state holder — Kotlin port of Dart `DetailCubit`.
 *
 * Not ported here (documented, not faked): the tracker-preferred metadata
 * repository override (`prefer`), the novel-Cloudflare latch, and the
 * movie→anime promotion future the player awaited — the player does not
 * exist yet, so [DetailScreen] hands episodes to its callback instead.
 * Enrichment still resolves MAL/TMDB ids and patches them into state.
 */
class DetailCubit(
    private val repo: CatalogueRepository,
    private val url: String,
    private val sourceId: String? = null,
    private val prefs: TitlePrefsStore? = sl.getOrNull<TitlePrefsStore>(),
    seedMalId: Int? = null,
    seedType: ProviderType? = null,
    /** Tapped item's title, for title-search recovery if detail fails. */
    private val seedTitle: String? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var closed = false
    private var categoryRevision = 0
    private var switchingCategory = false
    private var enrichJob: Job? = null
    private var enrichingForEpisodes: List<Episode>? = null
    private var extrasRetried = false

    /**
     * Identity (`url|sourceId`) whose full enrichment has already been
     * attempted on this page. The partial-detail enrich and the
     * final-detail enrich are the same load, not two: the second one only
     * tops up episode metadata. Without this guard an empty extras result
     * was refetched on every cycle (partial → final → Overview retry),
     * each toggling [DetailState.extrasLoading] and recomposing the page.
     */
    private var extrasAttemptedIdentity: String? = null

    /** Identity whose franchise-season walk has already been attempted. */
    private var seasonsAttemptedIdentity: String? = null

    /** Episode list instance episode-meta enrichment already ran for. */
    private var episodeMetaAttemptedFor: List<Episode>? = null

    private fun identityOf(detail: MediaDetail): String =
        "${detail.url}|${detail.sourceId}"

    private val _state = MutableStateFlow(
        DetailState(
            // Seed the initial category from the per-title remembered choice,
            // else Settings › Default audio, else 'sub' (Dart constructor).
            category = prefs?.category(sourceId ?: "", url)
                ?: sl.getOrNull<PlaybackPrefs>()?.defaultCategory
                ?: "sub",
        ),
    )
    val state: StateFlow<DetailState> = _state.asStateFlow()

    init {
        // Prefetch episode metadata from the tapped item's MAL id so the
        // AniZip call overlaps the detail fetch (Dart constructor).
        if (seedType == ProviderType.ANIME && seedMalId != null) {
            scope.launch {
                runCatching {
                    sl.getOrNull<EpisodeMetadataService>()?.animeEpisodeMeta(seedMalId)
                }
            }
        }
    }

    fun close() {
        closed = true
        scope.cancel()
    }

    /** True for zm:// anime/movie/tv — catalogue episodes land in one shot. */
    private val zmVideoDetail: Boolean
        get() {
            val c = ZmodeIds.parseShow(url) ?: return false
            return c.kind != ZKind.MANGA && c.kind != ZKind.NOVEL
        }

    private suspend fun fetchDetail(
        category: String,
        onPartial: ((MediaDetail) -> Unit)? = null,
        detailUrl: String = url,
    ): MediaDetail = repo.detail(
        url = detailUrl,
        category = category,
        sourceId = sourceId,
        onPartial = onPartial,
        abandoned = { closed },
    )

    private suspend fun recoverUrlByTitle(): String? {
        val title = seedTitle?.trim().orEmpty()
        if (title.isEmpty() || !url.startsWith("zm://")) return null
        return try {
            val results = repo.search(title)
            val hit = results.firstOrNull {
                it.url.startsWith("zm://") &&
                    it.title.equals(title, ignoreCase = true)
            } ?: results.firstOrNull { it.url.startsWith("zm://") }
            hit?.url
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Initial fetch: loading, then success/error for the current category. */
    fun load() {
        scope.launch {
            _state.update {
                it.copy(status = DetailStatus.LOADING, cloudflareUrl = null)
            }
            try {
                val onPartial: (MediaDetail) -> Unit = { partial ->
                    if (!closed && _state.value.status == DetailStatus.LOADING) {
                        _state.update {
                            it.copy(
                                status = DetailStatus.SUCCESS,
                                detail = partial,
                                episodesLoading = !zmVideoDetail,
                            )
                        }
                        enrich(partial)
                    }
                }
                val detail = try {
                    fetchDetail(
                        category = _state.value.category,
                        onPartial = onPartial,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: CloudflareRequiredException) {
                    throw e
                } catch (firstError: Exception) {
                    // Title-search recovery: the tapped item's id/kind may
                    // be stale or mismatched (cached rows, provider
                    // switch). Search the title and retry detail under
                    // the best metadata hit before showing an error.
                    val recoveredUrl = recoverUrlByTitle()
                    if (recoveredUrl == null || recoveredUrl == url) throw firstError
                    fetchDetail(
                        category = _state.value.category,
                        onPartial = onPartial,
                        detailUrl = recoveredUrl,
                    )
                }
                if (closed) return@launch
                // Keep AniZip/TMDB episode names that already painted on the
                // catalogue partial.
                val carried = detail.copy(
                    episodes = carryEpisodeDisplayMeta(
                        _state.value.detail?.episodes,
                        detail.episodes,
                    ),
                )
                _state.update {
                    it.copy(
                        status = DetailStatus.SUCCESS,
                        detail = carried,
                        episodesLoading = false,
                    )
                }
                enrich(carried)
            } catch (e: CloudflareRequiredException) {
                if (closed) return@launch
                _state.update {
                    it.copy(
                        status = DetailStatus.ERROR,
                        cloudflareUrl = e.url,
                        episodesLoading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val limited = aniListRateLimitOf(e)
                val offline = limited == null && isOfflineErrorConfirmed(e)
                if (closed) return@launch
                _state.update {
                    it.copy(
                        status = DetailStatus.ERROR,
                        error = when {
                            limited != null -> "rate_limited:${limited.seconds}"
                            offline -> "offline"
                            else -> "load_failed"
                        },
                        episodesLoading = false,
                    )
                }
            }
        }
    }

    /**
     * Re-fetch. Drops the source's HTTP cache first (unless [dropCache] is
     * false, e.g. a source change) and keeps current content on screen; a
     * failed refresh leaves the page as-is rather than wiping it.
     */
    fun refresh(dropCache: Boolean = true) {
        if (closed) return
        val revision = ++categoryRevision
        fun stale() = closed || revision != categoryRevision
        scope.launch {
            if (dropCache) runCatching { repo.clearHttpCache() }
            if (stale()) return@launch
            val previous = _state.value.detail
            try {
                val fresh = fetchDetail(
                    category = _state.value.category,
                    onPartial = { partial ->
                        if (stale() || _state.value.status != DetailStatus.SUCCESS) {
                            return@fetchDetail
                        }
                        _state.update {
                            it.copy(
                                detail = partial.copy(
                                    malId = partial.malId ?: previous?.malId,
                                    tmdbId = partial.tmdbId ?: previous?.tmdbId,
                                ),
                                episodesLoading = !zmVideoDetail,
                            )
                        }
                    },
                )
                if (stale()) return@launch
                val merged = fresh.copy(
                    malId = fresh.malId ?: previous?.malId,
                    tmdbId = fresh.tmdbId ?: previous?.tmdbId,
                    episodes = carryEpisodeDisplayMeta(
                        previous?.episodes,
                        fresh.episodes,
                    ),
                )
                _state.update {
                    it.copy(
                        status = DetailStatus.SUCCESS,
                        detail = merged,
                        cloudflareUrl = null,
                        episodesLoading = false,
                    )
                }
                enrich(merged, force = true)
            } catch (e: CloudflareRequiredException) {
                if (stale()) return@launch
                _state.update {
                    it.copy(cloudflareUrl = e.url, episodesLoading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (stale()) return@launch
                if (_state.value.status != DetailStatus.ERROR) {
                    _state.update { it.copy(episodesLoading = false) }
                    return@launch
                }
                val limited = aniListRateLimitOf(e)
                val offline = limited == null && isOfflineErrorConfirmed(e)
                if (stale()) return@launch
                _state.update {
                    it.copy(
                        error = when {
                            limited != null -> "rate_limited:${limited.seconds}"
                            offline -> "offline"
                            else -> "load_failed"
                        },
                        episodesLoading = false,
                    )
                }
            }
        }
    }

    /**
     * Fetch Cast + Relations in the background and merge into state.
     * Best-effort — failures leave the tabs in their empty state.
     *
     * One full cycle per detail identity per page (see
     * [extrasAttemptedIdentity]): the partial and final detail of the same
     * load, a category switch, and a match-change refresh all reuse the
     * first cycle's result and only top up episode metadata. [force] (pull
     * refresh) is the deliberate exception — it invalidates the session
     * caches and runs the cycle again. Emissions are kept to one per
     * section landing, in place; nothing toggles back to a loading state
     * once content is on screen.
     */
    private fun enrich(detail: MediaDetail, force: Boolean = false) {
        if (closed) return
        val identity = identityOf(detail)
        if (!force && extrasAttemptedIdentity == identity) {
            // Already attempted for this title (empty result included):
            // only the episode list may be new.
            val running = enrichJob
            scope.launch {
                running?.join()
                if (!closed) enrichEpisodesOnly(detail)
            }
            return
        }
        val running = enrichJob
        if (!force && running != null && running.isActive) {
            scope.launch {
                running.join()
                val current = _state.value.detail
                if (!closed && current != null &&
                    current.episodes !== enrichingForEpisodes
                ) {
                    enrichEpisodesOnly(current)
                }
            }
            return
        }
        extrasAttemptedIdentity = identity
        if (force) {
            seasonsAttemptedIdentity = null
            extrasRetried = false
            sl.getOrNull<MetadataEnrichment>()?.invalidate(detail)
        }
        enrichingForEpisodes = detail.episodes
        enrichJob = scope.launch {
            // One opening emission: the loading flag and any cast/relations
            // the source itself supplied paint together, not in two passes.
            // Once settled, a refresh cycle does not toggle the flag again.
            _state.update { s ->
                var next = s
                if (!s.extrasSettled) next = next.copy(extrasLoading = true)
                if (!force && s.cast.isEmpty() && s.relations.isEmpty() &&
                    (detail.castMembers.isNotEmpty() || detail.relations.isNotEmpty())
                ) {
                    next = next.copy(
                        cast = detail.castMembers,
                        relations = detail.relations,
                    )
                }
                next
            }
            try {
                enrichInner(detail, force)
            } finally {
                if (!closed) {
                    _state.update {
                        it.copy(extrasLoading = false, extrasSettled = true)
                    }
                }
            }
        }
    }

    private suspend fun enrichEpisodesOnly(detail: MediaDetail) {
        if (detail.episodes.isEmpty()) return
        if (episodeMetaAttemptedFor === detail.episodes) return
        episodeMetaAttemptedFor = detail.episodes
        val service = sl.getOrNull<EpisodeMetadataService>() ?: return
        val enriched = runCatching {
            service.enrich(
                episodes = detail.episodes,
                type = detail.type,
                malId = detail.malId,
                tmdbId = detail.tmdbId,
                tmdbIsTv = detail.tmdbIsTv,
            )
        }.getOrNull() ?: return
        if (closed) return
        val onScreen = _state.value.detail?.episodes
        if (enriched !== detail.episodes && onScreen != null && onScreen === detail.episodes) {
            patchDetail { it.copy(episodes = enriched) }
        }
    }

    /** Applies a result to whatever detail is on screen right now. */
    private fun patchDetail(apply: (MediaDetail) -> MediaDetail) {
        val current = _state.value.detail ?: return
        val next = apply(current)
        if (next != current) {
            _state.update { it.copy(detail = next) }
        }
    }

    private suspend fun enrichInner(detail: MediaDetail, force: Boolean) {
        val enrichment = sl.getOrNull<MetadataEnrichment>()
        var d = detail

        if (enrichment != null) {
            // Resolve any missing ids first, then patch them into state in
            // ONE emission (each resolver used to emit on its own).
            var resolvedMalId: Int? = null
            var resolvedTmdbId: Int? = null
            var promotedToAnime = false
            // TMDB fallback for an id-less movie/series. Gated to MOVIE
            // explicitly — manga/novel must never resolve a video id.
            if (d.malId == null && d.tmdbId == null &&
                d.imdbId.isNullOrEmpty() && d.type == ProviderType.MOVIE
            ) {
                val id = runCatching {
                    enrichment.resolveTmdbId(d.title, d.year, d.tmdbIsTv)
                }.getOrNull()
                if (closed) return
                if (id != null) {
                    resolvedTmdbId = id
                    d = d.copy(tmdbId = id)
                }
            }
            // Id-less anime: resolve the MAL id from title via AniList.
            if (d.malId == null && d.type == ProviderType.ANIME) {
                val resolved = runCatching { enrichment.resolveMalId(d) }.getOrNull()
                if (closed) return
                if (resolved != null) {
                    resolvedMalId = resolved
                    d = d.copy(malId = resolved)
                }
            }
            // Movie-typed title from a mixed source that is really anime:
            // promote only on a strict AniList match.
            if (d.malId == null && d.type == ProviderType.MOVIE) {
                val mal = runCatching {
                    enrichment.promoteMovieToAnimeMalId(d)
                }.getOrNull()
                if (closed) return
                if (mal != null) {
                    resolvedMalId = mal
                    promotedToAnime = true
                    d = d.copy(malId = mal, type = ProviderType.ANIME)
                }
            }
            if (resolvedMalId != null || resolvedTmdbId != null) {
                patchDetail { cur ->
                    cur.copy(
                        malId = resolvedMalId ?: cur.malId,
                        tmdbId = resolvedTmdbId ?: cur.tmdbId,
                        type = if (promotedToAnime) ProviderType.ANIME else cur.type,
                    )
                }
            }
        }

        val wantsExtras = d.malId != null || d.tmdbId != null ||
            d.type == ProviderType.ANIME || d.type == ProviderType.MANGA ||
            d.type == ProviderType.NOVEL
        // Cast/relations, badges and episode meta run side by side; each
        // emits once, in place, when it lands. Seasons start after extras
        // (Dart: the walk is a request per hop and nobody is waiting on
        // it) but are awaited here so the settle emission comes last.
        val extrasJob = if (wantsExtras && enrichment != null) {
            scope.launch { fetchExtras(enrichment, d) }
        } else {
            null
        }
        val badgesJob = if (wantsBadges(d) && enrichment != null) {
            scope.launch { fetchBadges(enrichment, d) }
        } else {
            null
        }
        val episodeJob = scope.launch { enrichEpisodesOnly(d) }

        extrasJob?.join()
        if (closed) return
        // Seasons load even when Cast/Relations came back empty: the
        // Episodes-tab season pill reads the franchise chain, and an
        // extras miss must not leave it stuck on the episode-only label.
        // Once per identity; the service caches the walk itself.
        val seasonsJob = if (enrichment != null &&
            seasonsAttemptedIdentity != identityOf(d)
        ) {
            seasonsAttemptedIdentity = identityOf(d)
            scope.launch { loadSeasons(enrichment, d) }
        } else {
            null
        }
        badgesJob?.join()
        episodeJob.join()
        seasonsJob?.join()
        if (closed) return

        // Prefer the AniList/TMDB answer; fall back to what the source
        // supplied only when enrichment showed nothing.
        val s = _state.value
        if (s.cast.isEmpty() && s.relations.isEmpty() &&
            (detail.castMembers.isNotEmpty() || detail.relations.isNotEmpty())
        ) {
            _state.update {
                it.copy(cast = detail.castMembers, relations = detail.relations)
            }
        }
    }

    /** Returns true when it had something to show. Never throws. */
    private suspend fun fetchExtras(
        enrichment: MetadataEnrichment,
        d: MediaDetail,
    ): Boolean {
        val extras = runCatching { enrichment.fetch(d) }.getOrNull()
        if (closed) return false
        if (extras == null ||
            (extras.cast.isEmpty() && extras.relations.isEmpty())
        ) {
            return false
        }
        val s = _state.value
        if (s.cast != extras.cast || s.relations != extras.relations) {
            _state.update { it.copy(cast = extras.cast, relations = extras.relations) }
        }
        return true
    }

    /**
     * One more try at cast/relations when the first cycle settled empty
     * (Dart `retryExtras`, asked once by the Overview). Invalidates the
     * attempted-empty cache entry so this really refetches; no loading
     * toggle — content is already on screen and stays put.
     */
    fun retryExtras() {
        val d = _state.value.detail ?: return
        if (extrasRetried || closed || !_state.value.extrasSettled ||
            _state.value.cast.isNotEmpty() || _state.value.relations.isNotEmpty()
        ) {
            return
        }
        val wantsExtras = d.malId != null || d.tmdbId != null ||
            d.type == ProviderType.ANIME || d.type == ProviderType.MANGA ||
            d.type == ProviderType.NOVEL
        val enrichment = sl.getOrNull<MetadataEnrichment>() ?: return
        if (!wantsExtras) return
        extrasRetried = true
        enrichment.invalidate(d)
        scope.launch { fetchExtras(enrichment, d) }
    }

    private fun wantsBadges(d: MediaDetail): Boolean =
        d.type != ProviderType.MANGA && d.type != ProviderType.NOVEL &&
            (d.tmdbId != null || d.imdbId != null ||
                (d.type == ProviderType.ANIME && d.malId != null))

    private suspend fun fetchBadges(enrichment: MetadataEnrichment, d: MediaDetail) {
        // Capped so a slow service never holds the page (Dart: 3s timeout).
        val found = withTimeoutOrNull(3_000L) {
            runCatching { enrichment.badges(d) }.getOrNull()
        }
        if (closed || found == null || found.isEmpty) return
        if (_state.value.badges != found) {
            _state.update { it.copy(badges = found) }
        }
    }

    private suspend fun loadSeasons(enrichment: MetadataEnrichment, d: MediaDetail) {
        val seasons = runCatching { enrichment.seasons(d) }.getOrNull().orEmpty()
        if (closed || seasons.isEmpty()) return
        if (_state.value.detail?.url != d.url) return
        if (_state.value.seasons != seasons) {
            _state.update { it.copy(seasons = seasons) }
        }
    }

    /** Keep the current list usable until the other version is ready. */
    fun setCategory(cat: String, onResult: (Boolean) -> Unit = {}) {
        val s = _state.value
        if (closed || switchingCategory || s.status != DetailStatus.SUCCESS ||
            s.episodesLoading || cat == s.category
        ) {
            onResult(true)
            return
        }
        switchingCategory = true
        val revision = ++categoryRevision
        fun stale() = closed || revision != categoryRevision
        scope.launch {
            try {
                val detail = fetchDetail(category = cat)
                if (stale()) {
                    onResult(true)
                    return@launch
                }
                runCatching { prefs?.setCategory(sourceId ?: "", url, cat) }
                if (stale()) {
                    onResult(true)
                    return@launch
                }
                _state.update {
                    it.copy(category = cat, detail = detail, selectedSeason = 1)
                }
                onResult(true)
                enrich(detail)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onResult(stale())
            } finally {
                switchingCategory = false
            }
        }
    }

    fun selectSeason(season: Int) {
        if (season == _state.value.selectedSeason) return
        _state.update { it.copy(selectedSeason = season) }
    }

    fun toggleDesc() {
        _state.update { it.copy(descExpanded = !it.descExpanded) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Pure helpers — top-level, shared by the cubit and the view (Dart parity).
// ─────────────────────────────────────────────────────────────────────────────

fun statusLabel(status: MediaStatus): String = when (status) {
    MediaStatus.ONGOING -> "Ongoing"
    MediaStatus.COMPLETED -> "Completed"
    MediaStatus.HIATUS -> "Hiatus"
    MediaStatus.CANCELLED -> "Cancelled"
    MediaStatus.UNKNOWN -> ""
}

/**
 * Parse the season number from the start of an episode title.
 * E.g. "S1 E3 - Attack" gives 1; "Episode 5" gives null.
 */
fun parseSeason(title: String): Int? {
    val m = Regex("^S(\\d+)").find(title.trim()) ?: return null
    return m.groupValues[1].toIntOrNull()
}

/** The season an episode belongs to: source field, else `S<n>` title prefix. */
fun seasonOf(ep: Episode): Int? = ep.season ?: parseSeason(ep.title)

/**
 * Derive the set of seasons present. An episode that reports no season
 * counts as season 1 (see Dart `seasonsOf` for why skipping it was wrong).
 */
fun seasonsOf(eps: List<Episode>): Set<Int> =
    eps.mapTo(LinkedHashSet()) { seasonOf(it) ?: 1 }

/** The episodes in [season], counting a missing season as 1. */
fun episodesInSeason(eps: List<Episode>, season: Int): List<Episode> =
    eps.filter { (seasonOf(it) ?: 1) == season }

/** Whether this anime offers both episode versions. */
fun showSubDubFor(detail: MediaDetail): Boolean =
    detail.type == ProviderType.ANIME &&
        (detail.subCount ?: 0) > 0 &&
        (detail.dubCount ?: 0) > 0
