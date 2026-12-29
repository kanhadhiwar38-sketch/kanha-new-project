/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/debrid/torbox_instant_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.debrid

import com.example.core.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class TorboxAvailability {
    CACHED,
    UNCACHED,
    UNKNOWN,
}

enum class TorboxResolutionState {
    RESOLVED,
    NOT_CACHED,
    AUTH_ERROR,
    NETWORK_ERROR,
}

data class TorboxResolution(
    val state: TorboxResolutionState,
    val url: String? = null,
)

data class TorboxStream(
    val hash: String,
    val fileIndex: Int? = null,
    val filenameHint: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

data class TorboxPlaybackRevision(
    val generation: Int,
    val isReady: Boolean,
    val blocksP2p: Boolean,
    val filters: TorboxStreamFilters,
)

class TorboxPreparation {
    private val cancelled = AtomicBoolean(false)
    val isCancelled: Boolean get() = cancelled.get()
    fun cancel() {
        cancelled.set(true)
    }
}

private data class AvailabilityEntry(
    val expiresAtMs: Long,
    val state: TorboxAvailability,
)

private data class CachedLinkEntry(
    val expiresAtMs: Long,
    val url: String,
)

private class ResolutionFlight {
    @Volatile
    var foreground: Boolean = false
    val preparations = CopyOnWriteArraySet<TorboxPreparation>()
    lateinit var result: Deferred<TorboxResolution>

    val wanted: Boolean
        get() = foreground || preparations.any { !it.isCancelled }
}

class TorboxInstantService(
    val prefs: TorboxPrefs,
    val api: TorboxApiClient = TorboxApiClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val lock = Any()
    private val availability = HashMap<String, AvailabilityEntry>()
    private val links = HashMap<TorboxStream, CachedLinkEntry>()
    private val inFlight = HashMap<TorboxStream, ResolutionFlight>()
    private val generation = AtomicInteger(0)

    @Volatile
    var account: TorboxAccount? = null
        private set

    val playbackRevision: TorboxPlaybackRevision
        get() = TorboxPlaybackRevision(
            generation = generation.get(),
            isReady = isReady,
            blocksP2p = blocksP2p,
            filters = prefs.streamFilters,
        )

    val isConnected: Boolean
        get() = prefs.apiKey != null

    val isReady: Boolean
        get() = prefs.enabled && isConnected

    val blocksP2p: Boolean
        get() = prefs.enabled && prefs.excludeUncachedP2p

    fun allowsTorrent(
        allowP2p: Boolean,
        availability: TorboxAvailability,
    ): Boolean =
        (isReady && availability == TorboxAvailability.CACHED) ||
            (allowP2p && !blocksP2p)

    suspend fun connect(input: String): Boolean {
        val key = input.trim()
        if (key.isEmpty()) return false
        val validated = api.validateApiKey(key) ?: return false
        prefs.connect(key)
        clear()
        account = validated
        return true
    }

    suspend fun testConnection(): Boolean {
        val key = prefs.apiKey ?: return false
        val validated = api.validateApiKey(key)
        if (key != prefs.apiKey) return false
        account = validated
        return validated != null
    }

    suspend fun disconnect() {
        prefs.disconnect()
        clear()
        account = null
    }

    private fun clear() {
        generation.incrementAndGet()
        synchronized(lock) {
            availability.clear()
            links.clear()
            inFlight.clear()
        }
    }

    fun availabilityFor(hash: String?): TorboxAvailability {
        if (!isReady) return TorboxAvailability.UNKNOWN
        val key = normalizeTorboxHash(hash) ?: return TorboxAvailability.UNKNOWN
        val now = clockMs()
        val entry = synchronized(lock) { availability[key] }
        return if (entry != null && entry.expiresAtMs > now) entry.state else TorboxAvailability.UNKNOWN
    }

    suspend fun checkAvailability(hashes: Iterable<String?>): Map<String, TorboxAvailability> {
        val normalized = hashes.mapNotNull(::normalizeTorboxHash).distinct()
        val missing = normalized.filter { availabilityFor(it) == TorboxAvailability.UNKNOWN }
        val key = prefs.apiKey
        val gen = generation.get()
        if (isReady && key != null && missing.isNotEmpty()) {
            try {
                val cached = api.checkCached(key, missing)
                if (gen == generation.get() && key == prefs.apiKey && isReady) {
                    val now = clockMs()
                    val exp = now + AVAILABILITY_TTL_MS
                    synchronized(lock) {
                        availability.entries.removeAll { it.value.expiresAtMs <= now }
                        for (hash in missing) {
                            availability[hash] = AvailabilityEntry(
                                expiresAtMs = exp,
                                state = if (hash in cached) {
                                    TorboxAvailability.CACHED
                                } else {
                                    TorboxAvailability.UNCACHED
                                },
                            )
                        }
                    }
                }
            } catch (_: TorboxException) {
                // Unavailable checks stay unknown so the guard continues to block them.
            }
        }
        return normalized.associateWith(::availabilityFor)
    }

    suspend fun resolveStream(
        stream: TorboxStream,
        forceRefresh: Boolean = false,
    ): TorboxResolution = resolveInternal(stream, forceRefresh = forceRefresh, preparation = null)

    private suspend fun resolveInternal(
        stream: TorboxStream,
        forceRefresh: Boolean = false,
        preparation: TorboxPreparation? = null,
    ): TorboxResolution {
        val key = prefs.apiKey
        val hash = normalizeTorboxHash(stream.hash)
        if (!isReady || key == null) return failure(TorboxFailure.AUTH_ERROR)
        if (hash == null) return failure(TorboxFailure.NOT_CACHED)

        val normalized = stream.copy(hash = hash)
        val now = clockMs()
        val flight: ResolutionFlight
        val isOwner: Boolean
        synchronized(lock) {
            links.entries.removeAll { it.value.expiresAtMs <= now }
            if (forceRefresh) links.remove(normalized)
            val cached = links[normalized]
            if (cached != null) {
                return TorboxResolution(state = TorboxResolutionState.RESOLVED, url = cached.url)
            }
            val existing = inFlight[normalized]
            if (existing != null) {
                flight = existing
                isOwner = false
            } else {
                flight = ResolutionFlight()
                inFlight[normalized] = flight
                isOwner = true
            }
            if (preparation == null) {
                flight.foreground = true
            } else {
                flight.preparations.add(preparation)
            }
            if (isOwner) {
                val gen = generation.get()
                flight.result = scope.async { fetchLink(key, normalized, flight, gen) }
            }
        }

        return try {
            flight.result.await()
        } finally {
            if (isOwner) {
                synchronized(lock) {
                    if (inFlight[normalized] === flight) inFlight.remove(normalized)
                }
            }
        }
    }

    private suspend fun fetchLink(
        key: String,
        stream: TorboxStream,
        flight: ResolutionFlight,
        gen: Int,
    ): TorboxResolution {
        fun checkActive() {
            if (gen != generation.get() || key != prefs.apiKey || !isReady) {
                throw TorboxException(TorboxFailure.AUTH_ERROR)
            }
            if (!flight.wanted) throw TorboxException(TorboxFailure.NETWORK_ERROR)
        }

        var stage = "createTorrent"
        return try {
            checkActive()
            val torrentId = api.createTorrent(key, "magnet:?xt=urn:btih:${stream.hash}")
            checkActive()
            stage = "getTorrent"
            val files = api.getTorrent(key, torrentId)
            checkActive()
            stage = "selectFile"
            val file = selectTorboxFile(
                files,
                fileIndex = stream.fileIndex,
                filenameHint = stream.filenameHint,
                season = stream.season,
                episode = stream.episode,
            ) ?: throw TorboxException(TorboxFailure.NETWORK_ERROR)
            stage = "requestdl"
            val url = api.requestDownloadLink(key, torrentId = torrentId, fileId = file.id)
            checkActive()
            synchronized(lock) {
                links[stream] = CachedLinkEntry(expiresAtMs = clockMs() + LINK_TTL_MS, url = url)
            }
            TorboxResolution(state = TorboxResolutionState.RESOLVED, url = url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TorboxException) {
            if (flight.wanted) {
                AppLogger.instance.log("[torbox] $stage: ${e.failure}", level = "W")
            }
            if (e.failure == TorboxFailure.NOT_CACHED && gen == generation.get() && isReady) {
                synchronized(lock) {
                    availability[stream.hash] = AvailabilityEntry(
                        expiresAtMs = clockMs() + AVAILABILITY_TTL_MS,
                        state = TorboxAvailability.UNCACHED,
                    )
                }
            }
            failure(e.failure)
        }
    }

    suspend fun prepareTopCached(
        streams: Iterable<TorboxStream>,
        preparation: TorboxPreparation,
    ) {
        if (preparation.isCancelled || !isReady) return
        val targets = streams
            .distinct()
            .filter { availabilityFor(it.hash) == TorboxAvailability.CACHED }
            .take(prefs.prepareLinksLimit)
        if (targets.isEmpty()) return
        coroutineScope {
            targets.map { stream ->
                async { resolveInternal(stream, preparation = preparation) }
            }.awaitAll()
        }
    }

    private fun failure(failure: TorboxFailure): TorboxResolution = TorboxResolution(
        state = when (failure) {
            TorboxFailure.NOT_CACHED -> TorboxResolutionState.NOT_CACHED
            TorboxFailure.AUTH_ERROR -> TorboxResolutionState.AUTH_ERROR
            TorboxFailure.NETWORK_ERROR -> TorboxResolutionState.NETWORK_ERROR
        },
        url = null,
    )

    companion object {
        const val AVAILABILITY_TTL_MS = 5 * 60_000L
        const val LINK_TTL_MS = 15 * 60_000L
    }
}
