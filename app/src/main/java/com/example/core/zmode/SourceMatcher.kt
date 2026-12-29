/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/zmode/source_matcher.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import android.util.Log
import com.example.core.error.CloudflareRequiredException
import com.example.core.models.MediaItem
import com.example.core.models.bestTitleMatch
import com.example.core.models.normalizeTitle
import com.example.core.models.titleMatches
import com.example.core.nuvio.K_NUVIO_SOURCE_ID
import com.example.core.nuvio.NuvioProvider
import com.example.core.nuvio.isNuvioAnimeId
import com.example.core.nuvio.isNuvioId
import com.example.core.provider.CfSolveNeeded
import com.example.core.repository.LoadedSource
import com.example.core.repository.SourceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

private const val SM_TAG = "SourceMatcher"

/** Thrown by playback when a metadata title has no source at all. */
class NoSourceMatch(
    val canonical: ZCanonical,
    val outcomes: List<SweepOutcome> = emptyList(),
    val selectedSourceName: String? = null,
) : Exception("No installed source has $canonical")

/** Thrown when a title's matched source has no episode with this number. */
class EpisodeNotOnSource(
    val canonical: ZCanonical,
    val episode: Int,
) : Exception("Episode $episode is not on the source for $canonical")

private data class ResolveProgress(
    val sourceName: String,
    val current: Int,
    val total: Int,
)

private class ResolveToken {
    @Volatile
    var cancelled: Boolean = false
}

/**
 * Finds the source show behind a metadata title, one source at a time.
 */
class SourceMatcher(
    private val sources: SourceRepository,
    private val store: MatchStore,
    private val prefs: ZSourcePrefs,
    private val candidates: (ZKind) -> List<LoadedSource>,
    sweepCandidates: ((ZKind) -> List<LoadedSource>)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val sweepCandidatesFn: (ZKind) -> List<LoadedSource> = sweepCandidates ?: candidates

    private var onSourceChanged: ((ZCanonical) -> Unit)? = null

    private val inFlight = ConcurrentHashMap<String, Deferred<SourceMatch?>>()
    private val resolveProgress = ConcurrentHashMap<String, ResolveProgress>()
    private val resolveProgressListeners =
        ConcurrentHashMap<String, MutableSet<(String, Int, Int) -> Unit>>()
    private val cancelInFlight = ConcurrentHashMap<String, ResolveToken>()

    fun bindSourceChanged(fn: (ZCanonical) -> Unit) {
        onSourceChanged = fn
    }

    private fun sourceChanged(c: ZCanonical) {
        onSourceChanged?.invoke(c)
    }

    fun saved(c: ZCanonical): SourceMatch? {
        val sel = sourceForTitle(c) ?: return null
        return store.get(c, sel)
    }

    suspend fun resolveOn(
        c: ZCanonical,
        sourceId: String,
        title: String,
        altTitle: String? = null,
        metadataAliases: List<String> = emptyList(),
        malId: Int? = null,
        abandoned: (() -> Boolean)? = null,
    ): SourceMatch? {
        val loaded = sources.ensureSourceLoaded(sourceId)
        if (!loaded) {
            Log.d(SM_TAG, "[source-matcher] resolveOn · $sourceId -> null (ensureSourceLoaded failed)")
            return null
        }

        suspend fun searchFor(q: String): List<MediaItem>? {
            if (abandoned?.invoke() == true) return null
            return try {
                val res = sources.search(q, sourceId = sourceId)
                if (abandoned?.invoke() == true) null else res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e is CloudflareRequiredException) {
                    val host = e.url.toHttpUrlOrNull()?.host.orEmpty()
                    if (host.isNotEmpty()) {
                        CfSolveNeeded.needsSolve(host, e.url, sourceId = sourceId)
                    }
                }
                Log.d(SM_TAG, "[zmode] $sourceId search THREW for \"$q\": $e")
                null
            }
        }

        var results = searchFor(title) ?: return null
        Log.d(SM_TAG, "[zmode] $sourceId -> ${results.size} results for \"$title\"")

        var hit = bestTitleMatch(
            results = results,
            wanted = title,
            altTitle = altTitle,
            metadataAliases = metadataAliases,
            wantedMalId = malId,
        )
        var matched = hit != null && titleMatches(
            m = hit,
            wanted = title,
            altTitle = altTitle,
            metadataAliases = metadataAliases,
            wantedMalId = malId,
        )

        if (!matched) {
            for (alias in alternateSearchQueries(title, altTitle, metadataAliases)) {
                if (abandoned?.invoke() == true) return null
                Log.d(SM_TAG, "[zmode] $sourceId · nothing for \"$title\", trying \"$alias\"")
                val altResults = searchFor(alias) ?: continue
                Log.d(SM_TAG, "[zmode] $sourceId -> ${altResults.size} results for \"$alias\"")
                val altHit = bestTitleMatch(
                    results = altResults,
                    wanted = title,
                    altTitle = altTitle,
                    metadataAliases = metadataAliases,
                    wantedMalId = malId,
                )
                if (altHit != null && titleMatches(
                        m = altHit,
                        wanted = title,
                        altTitle = altTitle,
                        metadataAliases = metadataAliases,
                        wantedMalId = malId,
                    )
                ) {
                    results = altResults
                    hit = altHit
                    matched = true
                    break
                }
                if (altHit != null) hit = altHit
            }
        }

        if (!matched || hit == null) {
            val suffix = if (results.isEmpty()) {
                " (no results — blocked or genuinely absent)"
            } else {
                " (best was: ${hit?.title ?: "none"})"
            }
            Log.d(SM_TAG, "[zmode] $sourceId REJECTED \"$title\"$suffix")
            return null
        }

        Log.d(SM_TAG, "[zmode] $sourceId MATCHED \"$title\" -> \"${hit.title}\"")
        val match = SourceMatch(
            sourceId = hit.sourceId,
            showUrl = hit.url,
            showId = hit.id,
            showTitle = hit.title,
            pinned = false,
        )
        if (abandoned?.invoke() == true) return null
        store.save(c, match)
        return match
    }

    suspend fun matchOn(
        c: ZCanonical,
        sourceId: String,
        title: String,
        altTitle: String? = null,
        metadataAliases: List<String> = emptyList(),
        malId: Int? = null,
        abandoned: (() -> Boolean)? = null,
    ): SourceMatch? {
        if (abandoned?.invoke() == true) return null
        val savedMatch = store.get(c, sourceId)
        if (isNuvioId(sourceId)) {
            val ref = nuvioRef(c)
            if (ref == null || !sources.hasSource(sourceId)) return null
            return SourceMatch(
                sourceId = sourceId,
                showUrl = ref,
                showId = c.id,
                showTitle = title,
                pinned = savedMatch?.pinned ?: false,
            )
        }

        val savedIsMatch = savedMatch != null && savedMatch.showUrl.isNotEmpty()
        if (savedIsMatch && (savedMatch!!.pinned || sources.hasSource(sourceId))) {
            val loaded = sources.ensureSourceLoaded(sourceId)
            if (abandoned?.invoke() == true) return null
            Log.d(
                SM_TAG,
                "[source-matcher] matchOn · \"$sourceId\" -> cached (pinned=${savedMatch.pinned} loaded=$loaded)",
            )
            return if (loaded) savedMatch else null
        }

        if (!sources.hasSource(sourceId)) {
            Log.d(SM_TAG, "[source-matcher] matchOn · \"$sourceId\" -> null (not installed)")
            return null
        }

        Log.d(SM_TAG, "[source-matcher] matchOn · \"$sourceId\" -> fresh search for \"$title\"")
        return resolveOn(
            c = c,
            sourceId = sourceId,
            title = title,
            altTitle = altTitle,
            metadataAliases = metadataAliases,
            malId = malId,
            abandoned = abandoned,
        )
    }

    private fun publishProgress(
        key: String,
        sourceName: String,
        current: Int,
        total: Int,
    ) {
        resolveProgress[key] = ResolveProgress(sourceName, current, total)
        val listeners = resolveProgressListeners[key]?.toList() ?: return
        for (listener in listeners) {
            listener(sourceName, current, total)
        }
    }

    fun cancelResolve(c: ZCanonical) {
        cancelInFlight[c.key]?.cancelled = true
    }

    suspend fun resolve(
        c: ZCanonical,
        title: String,
        altTitle: String? = null,
        metadataAliases: List<String> = emptyList(),
        malId: Int? = null,
        abandoned: (() -> Boolean)? = null,
        onProgress: ((sourceName: String, current: Int, total: Int) -> Unit)? = null,
    ): SourceMatch? {
        if (onProgress != null) {
            val set = resolveProgressListeners.getOrPut(c.key) {
                Collections.synchronizedSet(LinkedHashSet())
            }
            set.add(onProgress)
            resolveProgress[c.key]?.let { p ->
                onProgress(p.sourceName, p.current, p.total)
            }
        }

        val existing = inFlight[c.key]
        if (existing != null) {
            return try {
                existing.await()
            } finally {
                if (onProgress != null) {
                    resolveProgressListeners[c.key]?.remove(onProgress)
                }
            }
        }

        val token = ResolveToken()
        cancelInFlight[c.key] = token
        val gone: () -> Boolean = { token.cancelled || (abandoned?.invoke() == true) }

        val holder = CompletableDeferred<SourceMatch?>()
        val raced = inFlight.putIfAbsent(c.key, holder)
        if (raced != null) {
            return try {
                raced.await()
            } finally {
                if (onProgress != null) {
                    resolveProgressListeners[c.key]?.remove(onProgress)
                }
            }
        }

        val job = scope.async {
            try {
                val res = resolveInternal(
                    c = c,
                    title = title,
                    altTitle = altTitle,
                    metadataAliases = metadataAliases,
                    malId = malId,
                    abandoned = gone,
                    onProgress = { name, cur, total -> publishProgress(c.key, name, cur, total) },
                )
                holder.complete(res)
                res
            } catch (e: Throwable) {
                holder.completeExceptionally(e)
                throw e
            } finally {
                inFlight.remove(c.key, holder)
                resolveProgress.remove(c.key)
                resolveProgressListeners.remove(c.key)
                if (cancelInFlight[c.key] === token) {
                    cancelInFlight.remove(c.key, token)
                }
            }
        }
        return job.await()
    }

    private suspend fun resolveInternal(
        c: ZCanonical,
        title: String,
        altTitle: String?,
        metadataAliases: List<String>,
        malId: Int?,
        abandoned: () -> Boolean,
        onProgress: (String, Int, Int) -> Unit,
    ): SourceMatch? {
        if (abandoned()) {
            Log.d(SM_TAG, "[source-matcher] _resolve · abandoned before source selection")
            return null
        }

        val pool = candidates(c.kind)
        val pinned = pinnedSource(c)
        if (pinned != null) {
            Log.d(SM_TAG, "[source-matcher] _resolve · kind=${c.kind} title=\"$title\" pinned=$pinned")
            return matchOn(
                c = c,
                sourceId = pinned,
                title = title,
                altTitle = altTitle,
                metadataAliases = metadataAliases,
                malId = malId,
                abandoned = abandoned,
            )
        }

        val selId = prefs.get(c.kind)
        if (selId != null && pool.any { it.id == selId }) {
            Log.d(SM_TAG, "[source-matcher] _resolve · kind=${c.kind} title=\"$title\" kind default=$selId")
            return matchOn(
                c = c,
                sourceId = selId,
                title = title,
                altTitle = altTitle,
                metadataAliases = metadataAliases,
                malId = malId,
                abandoned = abandoned,
            )
        }

        val sweep = sweepCandidatesFn(c.kind)
        val isReading = c.kind == ZKind.MANGA || c.kind == ZKind.NOVEL
        val remembered = if (isReading) prefs.lastGood(c.kind) else null
        if (remembered != null && sweep.any { it.id == remembered }) {
            Log.d(SM_TAG, "[source-matcher] _resolve · kind=${c.kind} title=\"$title\" reading source=$remembered")
            return matchOn(
                c = c,
                sourceId = remembered,
                title = title,
                altTitle = altTitle,
                metadataAliases = metadataAliases,
                malId = malId,
            )
        }

        val preview = sweep.take(5).joinToString(",") { it.id } + if (sweep.size > 5) "…" else ""
        Log.d(
            SM_TAG,
            "[source-matcher] _resolve · kind=${c.kind} title=\"$title\" AUTO — sweeping ${sweep.size} candidates ($preview)",
        )
        for (i in sweep.indices) {
            val s = sweep[i]
            if (abandoned()) {
                Log.d(SM_TAG, "[source-matcher] _resolve · abandoned before \"${s.id}\", viewer left")
                return null
            }
            onProgress(s.name, i + 1, sweep.size)
            val m = matchOn(
                c = c,
                sourceId = s.id,
                title = title,
                altTitle = altTitle,
                metadataAliases = metadataAliases,
                malId = malId,
                abandoned = abandoned,
            )
            if (abandoned()) return null
            if (m != null) {
                Log.d(SM_TAG, "[source-matcher] _resolve · AUTO -> ${s.id}")
                if (isReading) prefs.rememberLastGood(c.kind, s.id)
                return m
            }
        }
        Log.d(SM_TAG, "[source-matcher] _resolve · AUTO -> null (no candidate matched)")
        return null
    }

    private fun nuvioRef(c: ZCanonical): String? {
        if (c.kind == ZKind.ANIME && isNuvioAnimeId(c.id)) {
            return NuvioProvider.animeRef(c.id)
        }
        if (!c.id.startsWith("tmdb:")) return null
        val id = c.id.substringAfter("tmdb:")
        val ref = when (c.kind) {
            ZKind.MOVIE -> NuvioProvider.movieRef(id)
            ZKind.TV -> NuvioProvider.showRef(id)
            else -> null
        } ?: return null
        return if (NuvioProvider.parseRef(ref) != null) ref else null
    }

    fun pinnedSource(c: ZCanonical): String? {
        val explicit = store.pinnedFor(c)?.sourceId
        if (explicit != null &&
            explicit != K_NUVIO_SOURCE_ID &&
            isNuvioId(explicit) &&
            nuvioRef(c) != null
        ) {
            return explicit
        }
        if (store.get(c, K_NUVIO_SOURCE_ID)?.pinned == true &&
            nuvioRef(c) != null &&
            sources.hasSource(K_NUVIO_SOURCE_ID)
        ) {
            return K_NUVIO_SOURCE_ID
        }
        for (s in candidates(c.kind)) {
            if (isNuvioId(s.id)) continue
            if (store.get(c, s.id)?.pinned == true) return s.id
        }
        return null
    }

    fun selectedFor(kind: ZKind): String? {
        val list = candidates(kind)
        val saved = prefs.get(kind)
        if (saved != null && list.any { it.id == saved }) {
            Log.d(SM_TAG, "[source-matcher] selectedFor($kind) -> \"$saved\" (saved, still valid)")
            return saved
        }
        Log.d(SM_TAG, "[source-matcher] selectedFor($kind) -> null (no kind default)")
        return null
    }

    fun sourceForTitle(c: ZCanonical): String? {
        val chosen = pinnedSource(c) ?: selectedFor(c.kind)
        if (chosen != null) return chosen
        if (c.kind != ZKind.MANGA && c.kind != ZKind.NOVEL) return null
        val remembered = prefs.lastGood(c.kind) ?: return null
        return if (sweepCandidatesFn(c.kind).any { it.id == remembered }) remembered else null
    }

    fun selectSource(kind: ZKind, sourceId: String) {
        prefs.set(kind, sourceId)
    }

    fun chooseSource(c: ZCanonical, sourceId: String) {
        clearTitlePin(c)
        selectSource(c.kind, sourceId)
    }

    suspend fun pinTitleToSource(
        c: ZCanonical,
        sourceId: String,
        title: String,
        altTitle: String? = null,
        metadataAliases: List<String> = emptyList(),
        malId: Int? = null,
    ): SourceMatch? {
        val m = matchOn(
            c = c,
            sourceId = sourceId,
            title = title,
            altTitle = altTitle,
            metadataAliases = metadataAliases,
            malId = malId,
        )
        if (m == null) {
            store.pin(
                c,
                SourceMatch(
                    sourceId = sourceId,
                    showUrl = "",
                    showId = "",
                    showTitle = "",
                    pinned = true,
                ),
            )
            sourceChanged(c)
            return null
        }
        val pin = m.copy(pinned = true)
        store.pin(c, pin)
        sourceChanged(c)
        return pin
    }

    fun clearTitlePin(c: ZCanonical) {
        store.unpinAll(c)
        sourceChanged(c)
    }

    fun clearAuto(c: ZCanonical) {
        clearTitlePin(c)
        prefs.clear(c.kind)
        prefs.clearLastGood(c.kind)
        store.clearLastPlayed(c)
    }

    fun cfBlockedUrl(kind: ZKind): String? =
        CfSolveNeeded.urlForAny(candidates(kind).map { it.id })

    fun pinManual(c: ZCanonical, picked: MediaItem): SourceMatch {
        val m = SourceMatch(
            sourceId = picked.sourceId,
            showUrl = picked.url,
            showId = picked.id,
            showTitle = picked.title,
            pinned = true,
        )
        store.pin(c, m)
        sourceChanged(c)
        return m
    }

    fun pinForTitle(c: ZCanonical, picked: MediaItem): SourceMatch {
        val m = SourceMatch(
            sourceId = picked.sourceId,
            showUrl = picked.url,
            showId = picked.id,
            showTitle = picked.title,
            pinned = true,
        )
        store.pin(c, m)
        return m
    }

    companion object {
        private fun alternateSearchQueries(
            title: String,
            altTitle: String?,
            metadataAliases: List<String>,
        ): List<String> {
            val seen = HashSet<String>().apply { add(normalizeTitle(title)) }
            val queries = ArrayList<String>(3)
            val candidates = buildList {
                if (!altTitle.isNullOrEmpty()) add(altTitle)
                addAll(metadataAliases)
            }
            for (candidate in candidates) {
                val query = candidate.trim()
                val key = normalizeTitle(query)
                if (query.isEmpty() || key.isEmpty() || !seen.add(key)) continue
                queries.add(query)
                if (queries.size == 3) break
            }
            return queries
        }
    }
}
