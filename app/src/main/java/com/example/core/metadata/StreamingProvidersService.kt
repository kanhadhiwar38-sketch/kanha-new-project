/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/streaming_providers.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/** Function signature matching upstream `TmdbGet` in `tmdb_catalogue.dart`. */
typealias TmdbGet = suspend (path: String, params: Map<String, String>) -> Map<String, Any?>?

/**
 * The streaming services TMDB lists for a country.
 *
 * Merged from the `/movie` and `/tv` endpoints because a service usually
 * appears in both and the browse screen shows one tile per service, not two.
 *
 * Cached in memory for the session rather than on disk: the list is small, one
 * call, and it only changes when the region does.
 */
class StreamingProvidersService(
    private val get: TmdbGet,
) {
    private val cache = ConcurrentHashMap<String, List<StreamingService>>()

    /**
     * Services available in [region] (an ISO 3166-1 alpha-2 code, e.g. `IN`),
     * sorted with major platforms first ([kPopularProviderIds]), then TMDB's
     * regional display priority, then alphabetically. Empty on any failure.
     */
    suspend fun list(region: String): List<StreamingService> {
        cache[region]?.let { return it }
        return try {
            val params = mapOf("watch_region" to region)
            val (tvData, movieData) = coroutineScope {
                val tvDeferred = async { get("/watch/providers/tv", params) }
                val movieDeferred = async { get("/watch/providers/movie", params) }
                tvDeferred.await() to movieDeferred.await()
            }

            val byId = LinkedHashMap<Int, StreamingService>()
            for (data in listOf(tvData, movieData)) {
                val results = data?.get("results") as? List<*> ?: continue
                for (entry in results) {
                    val map = entry as? Map<*, *> ?: continue
                    @Suppress("UNCHECKED_CAST")
                    val service = StreamingService.fromJson(map as Map<String, Any?>) ?: continue
                    if (!isSubscribableService(service.id, service.name)) continue
                    // First endpoint wins; the rows are identical where they overlap.
                    byId.putIfAbsent(service.id, service)
                }
            }

            fun rank(service: StreamingService): Int {
                val i = kPopularProviderIds.indexOf(service.id)
                return if (i < 0) kPopularProviderIds.size else i
            }

            val out = byId.values.sortedWith(
                compareBy<StreamingService>(::rank)
                    .thenBy { it.priority }
                    .thenBy { it.name },
            )

            // Only a real answer is cached — a transient failure must not pin
            // an empty grid for the rest of the session.
            if (out.isNotEmpty()) {
                cache[region] = out
            }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Drop the cache — called when the region changes. */
    fun clearCache() {
        cache.clear()
    }
}
