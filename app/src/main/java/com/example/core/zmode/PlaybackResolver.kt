/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/playback_resolver.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import android.util.Log
import com.example.core.di.sl
import com.example.core.models.Episode
import com.example.core.models.VideoSource
import com.example.core.nuvio.isNuvioId
import com.example.core.playback.SourceHealth
import com.example.core.playback.SourceHealthStore
import com.example.core.provider.CfSolveNeeded
import com.example.core.provider.CloudStreamProvider
import com.example.core.provider.JsEngineConfig
import com.example.core.provider.ProviderManager
import com.example.core.provider.withPatientLinks
import com.example.core.repository.LoadedSource
import com.example.core.repository.PolledSourcesResult
import com.example.core.repository.SourceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val PR_TAG = "PlaybackResolver"

/**
 * Why one source did not end the sweep. Recorded for every candidate so a
 * failure can say what actually happened instead of "no source has this".
 */
enum class SweepReason {
    TIMED_OUT,
    CLOUDFLARE,
    UNHEALTHY,
    COOLDOWN,
    FAILED,
    STREAMS_DEAD,
    NO_TITLE_MATCH,
    EPISODE_MISSING,
    NO_STREAMS,
}

/** One candidate's verdict in a sweep. */
data class SweepOutcome(
    val sourceId: String,
    val name: String,
    val reason: SweepReason,
)

/**
 * A short, true sentence about why a sweep found nothing, or `null` when the
 * outcomes say nothing the caller doesn't already know.
 */
fun sweepFailureDetail(outcomes: List<SweepOutcome>): String? {
    fun names(r: SweepReason): String {
        val n = outcomes.filter { it.reason == r }.map { it.name }
        if (n.isEmpty()) return ""
        if (n.size == 1) return n[0]
        if (n.size == 2) return "${n[0]} and ${n[1]}"
        return "${n[0]} and ${n.size - 1} others"
    }

    val slow = names(SweepReason.TIMED_OUT)
    val deadLinks = names(SweepReason.STREAMS_DEAD)
    val cf = names(SweepReason.CLOUDFLARE)
    val cooling = names(SweepReason.COOLDOWN)
    val unwell = names(SweepReason.UNHEALTHY)

    if (slow.isNotEmpty()) return "$slow took too long to answer"
    if (deadLinks.isNotEmpty()) return "$deadLinks gave links that would not open"
    if (cf.isNotEmpty()) return "$cf needs a Cloudflare check"
    if (cooling.isNotEmpty()) return "$cooling was skipped after a recent timeout"
    if (unwell.isNotEmpty()) return "$unwell is not responding"
    return null
}

/**
 * Thrown when no installed source can play this metadata episode — either
 * because no source has the title, the episode is missing everywhere, or
 * every source that has it returned no streams.
 */
class EpisodeNotAvailable(
    val canonical: ZCanonical,
    val episode: Int,
    val hadTitleMatch: Boolean = false,
    val outcomes: List<SweepOutcome> = emptyList(),
    val selectedSourceName: String? = null,
) : Exception(
    if (hadTitleMatch) {
        "Episode $episode is not available on any source for $canonical"
    } else {
        "No installed source has $canonical"
    },
)

/**
 * Thrown when a sweep is abandoned because the viewer left playback.
 */
class PlaybackAborted : Exception("Playback sweep abandoned — the viewer left")

/** Result of a successful play-time resolve for `zm://…/ep/n`. */
data class ResolvedPlayback(
    val match: SourceMatch,
    val episodeUrl: String,
    val streams: List<VideoSource>,
    val show: ZCanonical,
    val episode: Int,
)

/**
 * One emission of [PlaybackResolver.resolveProgressive]: the winner so far
 * plus the streams known to date, in final-list order.
 */
data class ProgressiveResolve(
    val match: SourceMatch,
    val episodeUrl: String,
    val streams: List<VideoSource>,
    val done: Boolean,
)

/** One source's answer while [PlaybackResolver.probeEach] walks the list. */
data class SourceProbe(
    val sourceId: String,
    val name: String,
    val pending: Boolean = false,
    val checking: Boolean = false,
    val skipped: Boolean = false,
    val episodeUrl: String? = null,
    val match: SourceMatch? = null,
) {
    /** This source lists the episode (optimistic pre-stream check). */
    val hasEpisode: Boolean get() = episodeUrl != null
}

data class TitleLookupResult(
    val title: String,
    val alt: String? = null,
    val malId: Int? = null,
)

private data class WinnerEntry(
    val episodeUrl: String,
    val sourceId: String,
    val match: SourceMatch,
)

private data class NoSourceMiss(
    val atMs: Long,
    val hadTitleMatch: Boolean,
)

private data class SweepAttempt(
    val match: SourceMatch,
    val episodeUrl: String,
    val streams: List<VideoSource>,
)

/**
 * Sweeps installed video sources at play time until one can serve streams for
 * a metadata episode. Winner is cached for [polledSources] and next-episode
 * prefetch on the same session.
 */
class PlaybackResolver(
    private val matcher: SourceMatcher,
    private val sources: SourceRepository,
    private val store: MatchStore,
    private val prefs: ZSourcePrefs,
    private val health: SourceHealthStore,
    private val candidates: (ZKind) -> List<LoadedSource>,
    perSourceBudgetMs: Long? = null,
    chosenBudgetMs: Long? = null,
    relaxedBudgetMs: Long? = null,
    private val scores: SourceScoreStore? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    companion object {
        const val DEFAULT_PER_SOURCE_BUDGET_MS: Long = 8_000L
        const val RELAXED_PER_SOURCE_BUDGET_MS: Long = 20_000L
        const val CHOSEN_SOURCE_BUDGET_MS: Long = 60_000L
        const val PROBE_BUDGET_MS: Long = 5_000L
        const val OVER_BUDGET_COOLDOWN_MS: Long = 10L * 60L * 1000L
        const val NO_SOURCE_COOLDOWN_MS: Long = 5L * 60L * 1000L
        const val SWEEP_WAVE_SIZE: Int = 3

        private fun winKey(zmEpisodeUrl: String, category: String): String =
            "$zmEpisodeUrl|$category"

        private fun episodeAtIndex(eps: List<Episode>, n: Int): Episode? {
            val i = n - 1
            if (i < 0 || i >= eps.size) return null
            return eps[i]
        }

        private fun isNativeSource(id: String): Boolean =
            id.startsWith("cs:") ||
                id.startsWith("ani:") ||
                id.startsWith("mihon:") ||
                id.startsWith("lnr:")
    }

    private val budgetMs: Long = perSourceBudgetMs ?: DEFAULT_PER_SOURCE_BUDGET_MS
    private val chosenBudgetMs: Long = chosenBudgetMs ?: CHOSEN_SOURCE_BUDGET_MS
    private val relaxedBudgetMs: Long =
        relaxedBudgetMs ?: perSourceBudgetMs ?: RELAXED_PER_SOURCE_BUDGET_MS

    private var titleLookup: (suspend (ZCanonical) -> TitleLookupResult)? = null

    /** Wired by [MetadataRepository] after construction to break the cycle. */
    fun bindTitleLookup(fn: suspend (ZCanonical) -> TitleLookupResult) {
        titleLookup = fn
    }

    private suspend fun lookupTitle(c: ZCanonical): TitleLookupResult =
        titleLookup?.invoke(c)
            ?: throw IllegalStateException("titleLookup not bound on PlaybackResolver")

    private val winners = ConcurrentHashMap<String, WinnerEntry>()
    private val inFlight = ConcurrentHashMap<String, Deferred<ResolvedPlayback>>()
    private val overBudget = ConcurrentHashMap<String, Long>()
    private val unplayable = ConcurrentHashMap<String, MutableSet<String>>()
    private val noSource = ConcurrentHashMap<String, NoSourceMiss>()

    private val sweepGen = AtomicInteger(0)

    @Volatile
    private var abortSignal: CompletableDeferred<Unit> = CompletableDeferred()

    private fun playbackWinner(key: String): WinnerEntry? {
        val hit = winners[key] ?: return null
        if (isNuvioId(hit.sourceId) && !sources.hasSource(hit.sourceId)) {
            winners.remove(key)
            return null
        }
        return hit
    }

    private fun budgetFor(sourceId: String, chosen: Set<String>): Long {
        if (!JsEngineConfig.runsOffUiIsolate) return budgetMs
        return if (chosen.contains(sourceId)) chosenBudgetMs else relaxedBudgetMs
    }

    private fun chosenSources(c: ZCanonical): Set<String> = buildSet {
        matcher.pinnedSource(c)?.let(::add)
        prefs.get(c.kind)?.let(::add)
    }

    /** Records that [sourceId]'s links did not play for this episode. */
    fun markSourceUnplayable(
        zmEpisodeUrl: String,
        sourceId: String,
        category: String = "sub",
    ) {
        val key = winKey(zmEpisodeUrl, category)
        val set = unplayable.getOrPut(key) { ConcurrentHashMap.newKeySet() }
        set.add(sourceId)
        winners.remove(key)
        noSource.remove(key)
        Log.d(
            PR_TAG,
            "[playback] markSourceUnplayable · $sourceId for $zmEpisodeUrl ($category) — ${set.size} now excluded",
        )
    }

    fun unplayableCount(zmEpisodeUrl: String, category: String = "sub"): Int =
        unplayable[winKey(zmEpisodeUrl, category)]?.size ?: 0

    /** Stop the playback sweeps running right now, at their next candidate or mid-wait. */
    fun abortSweeps() {
        sweepGen.incrementAndGet()
        val current = abortSignal
        if (!current.isCompleted) current.complete(Unit)
        abortSignal = CompletableDeferred()
        scope.launch {
            try {
                CloudStreamProvider.cancelInFlightLinks()
            } catch (_: Throwable) {
            }
        }
    }

    private fun recentlyOverBudget(id: String): Boolean {
        val at = overBudget[id] ?: return false
        if ((clockMs() - at) < OVER_BUDGET_COOLDOWN_MS) return true
        overBudget.remove(id, at)
        return false
    }

    /** Resolves [zmEpisodeUrl] to playable streams, trying sources in priority order. */
    suspend fun resolveForPlayback(
        zmEpisodeUrl: String,
        fast: Boolean = false,
        category: String = "sub",
        accept: ((List<VideoSource>) -> Boolean)? = null,
    ): ResolvedPlayback {
        val flightKey = winKey(zmEpisodeUrl, category)
        if (accept == null) {
            inFlight[flightKey]?.let { return it.await() }
        }

        val miss = noSource[flightKey]
        if (miss != null) {
            if ((clockMs() - miss.atMs) < NO_SOURCE_COOLDOWN_MS) {
                Log.d(
                    PR_TAG,
                    "[playback] resolveForPlayback · $zmEpisodeUrl -> no source (remembered, skipping the sweep)",
                )
                val p = ZmodeIds.parseEpisode(zmEpisodeUrl)
                throw if (p == null || !miss.hadTitleMatch) {
                    NoSourceMatch(p?.show ?: ZCanonical(ZKind.ANIME, ""))
                } else {
                    EpisodeNotAvailable(p.show, p.episode, hadTitleMatch = true)
                }
            }
            noSource.remove(flightKey, miss)
        }

        if (accept != null) {
            return resolveInternal(
                zmEpisodeUrl = zmEpisodeUrl,
                fast = fast,
                category = category,
                accept = accept,
            )
        }

        val holder = CompletableDeferred<ResolvedPlayback>()
        val raced = inFlight.putIfAbsent(flightKey, holder)
        if (raced != null) return raced.await()

        try {
            val result = resolveInternal(
                zmEpisodeUrl = zmEpisodeUrl,
                fast = fast,
                category = category,
                accept = null,
            )
            holder.complete(result)
            return result
        } catch (e: Throwable) {
            holder.completeExceptionally(e)
            throw e
        } finally {
            inFlight.remove(flightKey, holder)
        }
    }

    /**
     * Progressive twin of [resolveForPlayback]: yields the first genuine hit
     * without awaiting the rest of the sweep, then keeps yielding late
     * arrivals in candidate order until every wave settles or the viewer leaves.
     */
    fun resolveProgressive(
        zmEpisodeUrl: String,
        category: String = "sub",
        stopAfterFirstWave: Boolean = false,
    ): Flow<ProgressiveResolve> = flow {
        val gen = sweepGen.get()
        val signal = abortSignal
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl)
            ?: throw IllegalArgumentException("not a metadata episode url: $zmEpisodeUrl")

        val flightKey = winKey(zmEpisodeUrl, category)
        val miss = noSource[flightKey]
        if (miss != null) {
            if ((clockMs() - miss.atMs) < NO_SOURCE_COOLDOWN_MS) {
                throw if (!miss.hadTitleMatch) {
                    NoSourceMatch(p.show)
                } else {
                    EpisodeNotAvailable(p.show, p.episode, hadTitleMatch = true)
                }
            }
            noSource.remove(flightKey, miss)
        }

        val hit = playbackWinner(flightKey)
        if (hit != null) {
            val streams = raceWithAbort(signal) {
                sources.sources(hit.episodeUrl, sourceId = hit.sourceId, fast = true)
            }
            if (gen != sweepGen.get()) throw PlaybackAborted()
            if (streams.isNotEmpty()) {
                emit(
                    ProgressiveResolve(
                        match = hit.match,
                        episodeUrl = hit.episodeUrl,
                        streams = streams,
                        done = true,
                    ),
                )
                return@flow
            }
            winners.remove(flightKey)
        }

        val t = lookupTitle(p.show)
        val selectedSource = matcher.sourceForTitle(p.show)
        val ordered = orderedCandidatesFor(p.show)
        if (ordered.isEmpty()) {
            throw NoSourceMatch(p.show)
        }

        val chosen = chosenSources(p.show)
        val dead = unplayable[winKey(zmEpisodeUrl, category)] ?: emptySet()
        val outcomes = mutableListOf<SweepOutcome>()
        fun note(sourceId: String, reason: SweepReason) {
            outcomes.add(SweepOutcome(sourceId, sources.displayName(sourceId), reason))
        }

        var hadTitleMatch = false

        suspend fun ask(sourceId: String): SweepAttempt? {
            val budget = budgetFor(sourceId, chosen)
            val attemptDeferred = scope.async {
                withTimeout(budget) {
                    withPatientLinks(patient = chosen.contains(sourceId)) {
                        tryCandidate(
                            p = p,
                            sourceId = sourceId,
                            t = t,
                            fast = true,
                            category = category,
                            onTitleMatch = { hadTitleMatch = true },
                            onMiss = { reason -> note(sourceId, reason) },
                        )
                    }
                }
            }
            return try {
                select {
                    attemptDeferred.onAwait { it }
                    signal.onAwait { null }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: TimeoutCancellationException) {
                overBudget[sourceId] = clockMs()
                note(sourceId, SweepReason.TIMED_OUT)
                null
            } catch (_: Throwable) {
                note(sourceId, SweepReason.FAILED)
                null
            }
        }

        val acc = ArrayList<VideoSource>()
        val seenUrls = HashSet<String>()
        var firstHit: SweepAttempt? = null
        var winnerWritten = false

        fun recordHit(attempt: SweepAttempt): ProgressiveResolve {
            if (!winnerWritten) {
                winnerWritten = true
                firstHit = attempt
                winners[winKey(zmEpisodeUrl, category)] = WinnerEntry(
                    episodeUrl = attempt.episodeUrl,
                    sourceId = attempt.match.sourceId,
                    match = attempt.match,
                )
                if (!attempt.match.pinned) {
                    store.rememberLastPlayed(p.show, attempt.match.sourceId)
                    scores?.bump(attempt.match.sourceId)
                }
            }
            for (s in attempt.streams) {
                if (seenUrls.add(s.url)) acc.add(s)
            }
            return ProgressiveResolve(
                match = attempt.match,
                episodeUrl = attempt.episodeUrl,
                streams = acc.toList(),
                done = false,
            )
        }

        if (selectedSource != null) {
            val attempt = ask(selectedSource)
            if (gen != sweepGen.get()) throw PlaybackAborted()
            if (attempt != null) {
                val event = recordHit(attempt)
                emit(
                    ProgressiveResolve(
                        match = event.match,
                        episodeUrl = event.episodeUrl,
                        streams = event.streams,
                        done = true,
                    ),
                )
                return@flow
            }
        }

        val remembered = if (selectedSource == null) {
            rememberedPlaybackSource(p.show, ordered)
        } else {
            null
        }
        val waves = candidateWaves(
            ordered = if (selectedSource == null) ordered else emptyList(),
            firstAlone = remembered != null,
        )

        for (candidates in waves) {
            if (gen != sweepGen.get()) throw PlaybackAborted()

            val wave = ArrayList<String>()
            for (sourceId in candidates) {
                if (dead.contains(sourceId)) {
                    note(sourceId, SweepReason.STREAMS_DEAD)
                    continue
                }
                if (CfSolveNeeded.sourceFlagged(sourceId)) {
                    note(sourceId, SweepReason.CLOUDFLARE)
                    continue
                }
                if (health.isSkippable(sourceId)) {
                    note(sourceId, SweepReason.UNHEALTHY)
                    continue
                }
                if (sourceId != matcher.pinnedSource(p.show) && recentlyOverBudget(sourceId)) {
                    note(sourceId, SweepReason.COOLDOWN)
                    continue
                }
                wave.add(sourceId)
            }
            if (wave.isEmpty()) continue

            val landingChannel = Channel<Pair<String, SweepAttempt?>>(wave.size)
            coroutineScope {
                for (id in wave) {
                    launch {
                        val a = ask(id)
                        landingChannel.send(id to a)
                    }
                }
                val verdicts = HashMap<String, SweepAttempt?>(wave.size)
                var cursor = 0
                while (verdicts.size < wave.size) {
                    val (landedId, landedAttempt) = landingChannel.receive()
                    verdicts[landedId] = landedAttempt
                    if (gen != sweepGen.get()) throw PlaybackAborted()
                    while (cursor < wave.size && verdicts.containsKey(wave[cursor])) {
                        val id = wave[cursor++]
                        val attempt = verdicts[id] ?: continue
                        emit(recordHit(attempt))
                    }
                }
            }

            if (firstHit != null &&
                (stopAfterFirstWave || (remembered != null && candidates.singleOrNull() == remembered))
            ) {
                break
            }
        }

        val done = firstHit
        if (done == null) {
            val blocked = matcher.cfBlockedUrl(p.show.kind)
            if (blocked != null && !hadTitleMatch) {
                Log.d(
                    PR_TAG,
                    "[playback] resolveProgressive · CF blocked for kind=${p.show.kind} url=$blocked",
                )
            }
            if (selectedSource == null || !isNuvioId(selectedSource)) {
                noSource[winKey(zmEpisodeUrl, category)] = NoSourceMiss(
                    atMs = clockMs(),
                    hadTitleMatch = hadTitleMatch,
                )
            }
            val selName = selectedSource?.let { sources.displayName(it) }
            if (hadTitleMatch) {
                throw EpisodeNotAvailable(
                    canonical = p.show,
                    episode = p.episode,
                    hadTitleMatch = true,
                    outcomes = outcomes,
                    selectedSourceName = selName,
                )
            }
            throw NoSourceMatch(
                canonical = p.show,
                outcomes = outcomes,
                selectedSourceName = selName,
            )
        }

        emit(
            ProgressiveResolve(
                match = done.match,
                episodeUrl = done.episodeUrl,
                streams = acc.toList(),
                done = true,
            ),
        )
    }

    private suspend fun <T> raceWithAbort(
        signal: CompletableDeferred<Unit>,
        block: suspend () -> T,
    ): T {
        val call = scope.async { block() }
        return select {
            call.onAwait { it }
            signal.onAwait { throw PlaybackAborted() }
        }
    }

    private suspend fun resolveInternal(
        zmEpisodeUrl: String,
        fast: Boolean,
        category: String,
        accept: ((List<VideoSource>) -> Boolean)?,
    ): ResolvedPlayback {
        val gen = sweepGen.get()
        val signal = abortSignal
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl)
            ?: throw IllegalArgumentException("not a metadata episode url: $zmEpisodeUrl")

        Log.d(
            PR_TAG,
            "[playback] _resolve · url=$zmEpisodeUrl episode=${p.episode} show=${p.show.kind}/${p.show.id} fast=$fast",
        )
        val t = lookupTitle(p.show)
        Log.d(
            PR_TAG,
            "[playback] _resolve · titleLookup -> \"${t.title}\" (alt=\"${t.alt}\" malId=${t.malId})",
        )

        val pinned = matcher.pinnedSource(p.show)
        val ordered = orderedCandidatesFor(p.show, playback = accept == null)
        Log.d(
            PR_TAG,
            "[playback] _resolve · ${ordered.size} ordered candidates (${ordered.joinToString(", ")})",
        )
        if (ordered.isEmpty()) {
            Log.d(PR_TAG, "[playback] _resolve -> NoSourceMatch (no candidates)")
            throw NoSourceMatch(p.show)
        }

        val chosen = chosenSources(p.show)
        val dead = unplayable[winKey(zmEpisodeUrl, category)] ?: emptySet()
        val outcomes = mutableListOf<SweepOutcome>()
        fun note(sourceId: String, reason: SweepReason) {
            outcomes.add(SweepOutcome(sourceId, sources.displayName(sourceId), reason))
        }

        var hadTitleMatch = false

        suspend fun ask(sourceId: String): SweepAttempt? {
            Log.d(PR_TAG, "[playback] _resolve · trying $sourceId")
            val budget = budgetFor(sourceId, chosen)
            val attemptDeferred = scope.async {
                withTimeout(budget) {
                    withPatientLinks(patient = chosen.contains(sourceId)) {
                        tryCandidate(
                            p = p,
                            sourceId = sourceId,
                            t = t,
                            fast = fast,
                            category = category,
                            onTitleMatch = { hadTitleMatch = true },
                            onMiss = { reason -> note(sourceId, reason) },
                        )
                    }
                }
            }
            return try {
                if (accept == null) {
                    select {
                        attemptDeferred.onAwait { it }
                        signal.onAwait { null }
                    }
                } else {
                    attemptDeferred.await()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: TimeoutCancellationException) {
                overBudget[sourceId] = clockMs()
                note(sourceId, SweepReason.TIMED_OUT)
                Log.d(
                    PR_TAG,
                    "[playback] _resolve · $sourceId -> over ${budget / 1000}s budget, skipping it for ${OVER_BUDGET_COOLDOWN_MS / 60000}m",
                )
                null
            } catch (e: Throwable) {
                note(sourceId, SweepReason.FAILED)
                Log.d(PR_TAG, "[playback] _resolve · $sourceId -> error during resolution: $e")
                null
            }
        }

        val remembered = if (accept == null) {
            rememberedPlaybackSource(p.show, ordered)
        } else {
            null
        }
        val waves = candidateWaves(ordered, firstAlone = remembered != null)

        outer@ for (candidates in waves) {
            if (accept == null && gen != sweepGen.get()) {
                Log.d(PR_TAG, "[playback] _resolve · abandoned before source wave — the viewer left")
                throw PlaybackAborted()
            }

            val wave = ArrayList<String>()
            for (sourceId in candidates) {
                if (dead.contains(sourceId)) {
                    Log.d(PR_TAG, "[playback] _resolve · skip $sourceId (its links did not play)")
                    note(sourceId, SweepReason.STREAMS_DEAD)
                    continue
                }
                if (CfSolveNeeded.sourceFlagged(sourceId)) {
                    Log.d(PR_TAG, "[playback] _resolve · skip $sourceId (CF blocked)")
                    note(sourceId, SweepReason.CLOUDFLARE)
                    continue
                }
                if (health.isSkippable(sourceId)) {
                    Log.d(PR_TAG, "[playback] _resolve · skip $sourceId (unhealthy)")
                    note(sourceId, SweepReason.UNHEALTHY)
                    continue
                }
                if (sourceId != matcher.pinnedSource(p.show) && recentlyOverBudget(sourceId)) {
                    Log.d(PR_TAG, "[playback] _resolve · skip $sourceId (over budget recently)")
                    note(sourceId, SweepReason.COOLDOWN)
                    continue
                }
                wave.add(sourceId)
            }
            if (wave.isEmpty()) continue

            val answers = coroutineScope {
                wave.map { id -> async { ask(id) } }.awaitAll()
            }

            if (accept == null && gen != sweepGen.get()) {
                Log.d(PR_TAG, "[playback] _resolve · abandoned mid source wave — the viewer left")
                throw PlaybackAborted()
            }

            for (i in wave.indices) {
                val sourceId = wave[i]
                val attempt = answers[i]
                if (attempt == null) {
                    if (accept == null && sourceId == pinned && gen == sweepGen.get()) {
                        Log.d(
                            PR_TAG,
                            "[playback] _resolve · $sourceId was pinned by hand and did not answer — not substituting another source",
                        )
                        break@outer
                    }
                    continue
                }

                if (accept != null && !accept(attempt.streams)) {
                    Log.d(
                        PR_TAG,
                        "[playback] _resolve · ${attempt.match.sourceId} answered but the caller rejected its streams — next candidate",
                    )
                    continue
                }

                if (accept != null) {
                    return ResolvedPlayback(
                        match = attempt.match,
                        episodeUrl = attempt.episodeUrl,
                        streams = attempt.streams,
                        show = p.show,
                        episode = p.episode,
                    )
                }

                winners[winKey(zmEpisodeUrl, category)] = WinnerEntry(
                    episodeUrl = attempt.episodeUrl,
                    sourceId = attempt.match.sourceId,
                    match = attempt.match,
                )
                if (!attempt.match.pinned) {
                    store.rememberLastPlayed(p.show, attempt.match.sourceId)
                    scores?.bump(attempt.match.sourceId)
                }
                Log.d(
                    PR_TAG,
                    "[playback] $zmEpisodeUrl -> ${attempt.match.sourceId} (${attempt.streams.size} streams)",
                )
                return ResolvedPlayback(
                    match = attempt.match,
                    episodeUrl = attempt.episodeUrl,
                    streams = attempt.streams,
                    show = p.show,
                    episode = p.episode,
                )
            }
        }

        val blocked = matcher.cfBlockedUrl(p.show.kind)
        if (blocked != null && !hadTitleMatch) {
            Log.d(PR_TAG, "[playback] _resolve · CF blocked for kind=${p.show.kind} url=$blocked")
        }

        if (pinned == null || !isNuvioId(pinned) || accept != null) {
            noSource[winKey(zmEpisodeUrl, category)] = NoSourceMiss(
                atMs = clockMs(),
                hadTitleMatch = hadTitleMatch,
            )
        }
        if (hadTitleMatch) {
            Log.d(
                PR_TAG,
                "[playback] _resolve -> EpisodeNotAvailable (hadTitleMatch=true, episode=${p.episode})",
            )
            throw EpisodeNotAvailable(
                canonical = p.show,
                episode = p.episode,
                hadTitleMatch = true,
                outcomes = outcomes,
            )
        }
        Log.d(
            PR_TAG,
            "[playback] _resolve -> NoSourceMatch · ${sweepFailureDetail(outcomes) ?: "every source answered"}",
        )
        throw NoSourceMatch(p.show, outcomes = outcomes)
    }

    /** Returns streams for [zmEpisodeUrl], sweeping sources when needed. */
    suspend fun sources(
        zmEpisodeUrl: String,
        fast: Boolean = false,
        category: String = "sub",
    ): List<VideoSource> {
        val hit = playbackWinner(winKey(zmEpisodeUrl, category))
        if (hit != null) {
            return sources.sources(hit.episodeUrl, sourceId = hit.sourceId, fast = fast)
        }
        return resolveForPlayback(zmEpisodeUrl, fast = fast, category = category).streams
    }

    suspend fun polledSources(
        zmEpisodeUrl: String,
        category: String = "sub",
    ): PolledSourcesResult {
        val key = winKey(zmEpisodeUrl, category)
        var winner = playbackWinner(key)
        if (winner == null) {
            resolveForPlayback(zmEpisodeUrl, category = category)
            winner = playbackWinner(key)
        }
        if (winner == null) {
            return PolledSourcesResult(sources = emptyList(), done = true)
        }
        return sources.polledSources(winner.episodeUrl, sourceId = winner.sourceId)
    }

    /** The source that last resolved [zmEpisodeUrl], if any this session. */
    fun resolvedSourceId(zmEpisodeUrl: String, category: String = "sub"): String? =
        winners[winKey(zmEpisodeUrl, category)]?.sourceId

    /** Drop the cached winner and misses for [zmEpisodeUrl]. */
    fun invalidateWinner(zmEpisodeUrl: String) {
        fun mine(k: String): Boolean = k == zmEpisodeUrl || k.startsWith("$zmEpisodeUrl|")
        val wKeys = winners.keys.filter(::mine)
        val mKeys = noSource.keys.filter(::mine)
        val uKeys = unplayable.keys.filter(::mine)
        wKeys.forEach { winners.remove(it) }
        mKeys.forEach { noSource.remove(it) }
        uKeys.forEach { unplayable.remove(it) }
        val clearedBudget = overBudget.isNotEmpty()
        if (clearedBudget) overBudget.clear()
        if (wKeys.isNotEmpty() || mKeys.isNotEmpty() || clearedBudget) {
            Log.d(
                PR_TAG,
                "[playback] invalidateWinner · $zmEpisodeUrl (${wKeys.size} winner(s), ${mKeys.size} miss(es)${if (clearedBudget) ", over-budget cleared" else ""})",
            )
        }
    }

    /** Drop every cached winner for [c] — the whole show, not one episode. */
    fun invalidateShow(c: ZCanonical) {
        val prefix = "${ZmodeIds.showUrl(c)}/ep/"
        val wKeys = winners.keys.filter { it.startsWith(prefix) }
        val mKeys = noSource.keys.filter { it.startsWith(prefix) }
        val fKeys = inFlight.keys.filter { it.startsWith(prefix) }
        wKeys.forEach { winners.remove(it) }
        mKeys.forEach { noSource.remove(it) }
        fKeys.forEach { inFlight.remove(it) }
        val clearedBudget = overBudget.isNotEmpty()
        if (clearedBudget) overBudget.clear()
        if (wKeys.isNotEmpty() || mKeys.isNotEmpty() || fKeys.isNotEmpty() || clearedBudget) {
            Log.d(
                PR_TAG,
                "[playback] invalidateShow · $prefix (${wKeys.size} winner(s), ${mKeys.size} miss(es)${if (clearedBudget) ", over-budget cleared" else ""})",
            )
        }
    }

    /** Every source [probeEach] is going to ask, in the order it will ask them. */
    fun candidatesForEpisode(zmEpisodeUrl: String): List<LoadedSource> {
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl) ?: return emptyList()
        return orderedCandidatesFor(p.show).map { id ->
            LoadedSource(id = id, name = sources.displayName(id))
        }
    }

    /**
     * Surveys installed sources in parallel lanes (up to 5 native workers +
     * 1 serialized JS lane) to report which ones list this episode.
     */
    fun probeEach(
        zmEpisodeUrl: String,
        wallClockMs: Long = 20_000L,
        skip: Set<String> = emptySet(),
    ): Flow<SourceProbe> = callbackFlow {
        val startMs = clockMs()
        fun full(): Boolean = isClosedForSend || (clockMs() - startMs) > wallClockMs

        val p = ZmodeIds.parseEpisode(zmEpisodeUrl)
        if (p == null) {
            close()
            return@callbackFlow
        }

        val t = lookupTitle(p.show)
        val all = orderedCandidatesFor(p.show).filter { !skip.contains(it) }
        Log.d(PR_TAG, "[probe] -- pass start · ${all.size} to ask · up to ${wallClockMs / 1000}s")

        suspend fun probeOne(sourceId: String): Boolean {
            if (full()) return false
            val name = sources.displayName(sourceId)
            if (CfSolveNeeded.sourceFlagged(sourceId) ||
                health.isSkippable(sourceId) ||
                recentlyOverBudget(sourceId)
            ) {
                trySend(SourceProbe(sourceId = sourceId, name = name, skipped = true))
                return false
            }
            if (full()) return false
            trySend(SourceProbe(sourceId = sourceId, name = name, checking = true))

            var srcEp: Episode? = null
            var match: SourceMatch? = null
            val t0 = clockMs()
            var how = "no"
            try {
                val res = withTimeout(PROBE_BUDGET_MS) {
                    passively { hasEpisode(p, sourceId, t) }
                }
                match = res.first
                srcEp = res.second
                how = if (srcEp != null) "HAS" else "no"
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: TimeoutCancellationException) {
                overBudget[sourceId] = clockMs()
                how = "timeout"
            } catch (e: Throwable) {
                how = "error: $e"
            }
            Log.d(PR_TAG, "[probe] $sourceId -> $how (${clockMs() - t0}ms)")
            trySend(
                SourceProbe(
                    sourceId = sourceId,
                    name = name,
                    episodeUrl = srcEp?.url,
                    match = match,
                ),
            )
            return how == "timeout"
        }

        val native = ArrayList<String>()
        val js = ArrayList<String>()
        for (id in all) {
            if (isNativeSource(id)) native.add(id) else js.add(id)
        }

        val nextIdx = AtomicInteger(0)
        coroutineScope {
            val nativeJobs = List(5) {
                launch {
                    while (!full()) {
                        val idx = nextIdx.getAndIncrement()
                        if (idx >= native.size) return@launch
                        probeOne(native[idx])
                        yield()
                    }
                }
            }
            val jsJob = launch {
                for (id in js) {
                    if (full()) return@launch
                    val timedOut = probeOne(id)
                    if (timedOut) {
                        Log.d(PR_TAG, "[probe] JS lane stopped — runtime busy after $id timed out")
                        return@launch
                    }
                    yield()
                }
            }
            nativeJobs.forEach { it.join() }
            jsJob.join()
        }
        close()
    }

    /** Streams for [zmEpisodeUrl] from EXACTLY [sourceId] — no sweep, no remembered winner. */
    suspend fun sourcesFrom(
        zmEpisodeUrl: String,
        sourceId: String,
        fast: Boolean = false,
        category: String = "sub",
    ): List<VideoSource> {
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl) ?: return emptyList()
        val t = lookupTitle(p.show)
        val (match, ep) = hasEpisode(p, sourceId, t, category = category)
        if (match == null || ep == null) {
            Log.d(PR_TAG, "[playback] sourcesFrom · $sourceId has no ep ${p.episode}")
            return emptyList()
        }
        return sources.sources(ep.url, sourceId = match.sourceId, fast = fast)
    }

    /** Warms Continue Watching from the source already remembered for this title. */
    suspend fun prewarmRememberedSource(
        zmEpisodeUrl: String,
        category: String = "sub",
    ): List<VideoSource> {
        val parsed = ZmodeIds.parseEpisode(zmEpisodeUrl) ?: return emptyList()
        val remembered = store.bestFor(parsed.show) ?: return emptyList()
        val title = lookupTitle(parsed.show)
        hasEpisode(parsed, remembered.sourceId, title, category = category)
        return emptyList()
    }

    private suspend fun <T> passively(body: suspend () -> T): T {
        val pm = sl.getOrNull<ProviderManager>()
        return pm?.asPassiveSweep(body) ?: body()
    }

    private suspend fun hasEpisode(
        p: ZEpisodeRef,
        sourceId: String,
        t: TitleLookupResult,
        category: String = "sub",
    ): Pair<SourceMatch?, Episode?> {
        val match = matcher.matchOn(
            c = p.show,
            sourceId = sourceId,
            title = t.title,
            altTitle = t.alt,
            malId = t.malId,
        ) ?: return null to null
        val eps = sources.episodes(
            match.showUrl,
            sourceId = match.sourceId,
            category = category,
        )
        return match to episodeAtIndex(eps, p.episode)
    }

    /** Make [sourceId]'s already-probed result the one playback uses. */
    fun useProbed(zmEpisodeUrl: String, probe: SourceProbe) {
        val url = probe.episodeUrl ?: return
        val m = probe.match ?: return
        noSource.remove(zmEpisodeUrl)
        winners[zmEpisodeUrl] = WinnerEntry(
            episodeUrl = url,
            sourceId = m.sourceId,
            match = m,
        )
        val p = ZmodeIds.parseEpisode(zmEpisodeUrl)
        if (p != null && !m.pinned) {
            store.rememberLastPlayed(p.show, m.sourceId)
            scores?.bump(m.sourceId)
        }
    }

    private suspend fun tryCandidate(
        p: ZEpisodeRef,
        sourceId: String,
        t: TitleLookupResult,
        fast: Boolean,
        onTitleMatch: () -> Unit,
        onMiss: (SweepReason) -> Unit,
        category: String = "sub",
    ): SweepAttempt? {
        val match = matcher.matchOn(
            c = p.show,
            sourceId = sourceId,
            title = t.title,
            altTitle = t.alt,
            malId = t.malId,
        )
        if (match == null) {
            Log.d(PR_TAG, "[playback] _resolve · $sourceId -> no title match")
            onMiss(SweepReason.NO_TITLE_MATCH)
            return null
        }
        if (!isNuvioId(sourceId)) onTitleMatch()
        val srcEp = episodeAtIndex(
            sources.episodes(match.showUrl, sourceId = match.sourceId, category = category),
            p.episode,
        )
        if (srcEp == null || (isNuvioId(sourceId) && !srcEp.available)) {
            Log.d(PR_TAG, "[playback] _resolve · $sourceId -> episode ${p.episode} not found")
            onMiss(SweepReason.EPISODE_MISSING)
            return null
        }
        val streams = sources.sources(srcEp.url, sourceId = match.sourceId, fast = fast)
        if (streams.isEmpty()) {
            Log.d(PR_TAG, "[playback] _resolve · $sourceId -> 0 streams for ep ${p.episode}")
            onMiss(SweepReason.NO_STREAMS)
            return null
        }
        return SweepAttempt(match = match, episodeUrl = srcEp.url, streams = streams)
    }

    private fun rememberedPlaybackSource(c: ZCanonical, ordered: List<String>): String? {
        if (ordered.isEmpty() ||
            c.kind == ZKind.MANGA ||
            c.kind == ZKind.NOVEL ||
            matcher.sourceForTitle(c) != null
        ) {
            return null
        }
        val last = store.lastPlayed(c)
        if (last == null || ordered.first() != last) return null
        val match = store.get(c, last)
        return if (match != null && match.showUrl.isNotEmpty()) last else null
    }

    private fun candidateWaves(
        ordered: List<String>,
        firstAlone: Boolean = false,
    ): List<List<String>> {
        if (ordered.isEmpty()) return emptyList()
        val waves = ArrayList<List<String>>()
        var start = 0
        if (firstAlone) {
            waves.add(listOf(ordered.first()))
            start = 1
        }
        while (start < ordered.size) {
            val end = minOf(start + SWEEP_WAVE_SIZE, ordered.size)
            waves.add(ordered.subList(start, end))
            start = end
        }
        return waves
    }

    private fun orderedCandidatesFor(c: ZCanonical, playback: Boolean = true): List<String> {
        val pinned = matcher.pinnedSource(c)
        if (playback && pinned != null && isNuvioId(pinned)) return listOf(pinned)
        val all = candidates(c.kind)
        if (all.isEmpty()) return emptyList()
        val ids = all.filter { !isNuvioId(it.id) }.map { it.id }
        val last = store.lastPlayed(c)
        val preferred = prefs.get(c.kind)

        fun rank(id: String): Int = when (id) {
            pinned -> 0
            last -> 1
            preferred -> 2
            else -> 3 + healthRank(id)
        }

        val position = HashMap<String, Int>(ids.size)
        for (i in ids.indices) position[ids[i]] = i

        val sorted = ids.sortedWith { a, b ->
            val byRank = rank(a).compareTo(rank(b))
            if (byRank != 0) byRank else (position[a] ?: 0).compareTo(position[b] ?: 0)
        }
        return sorted.take(sweepCap(c.kind))
    }

    private fun sweepCap(kind: ZKind): Int =
        sl.getOrNull<SourceOrderPrefs>()?.cap(kind) ?: (1 shl 30)

    private fun healthRank(id: String): Int = when (health.statusOf(id)) {
        SourceHealth.OK -> 0
        SourceHealth.SLOW -> 1
        SourceHealth.DEAD -> 2
    }
}
