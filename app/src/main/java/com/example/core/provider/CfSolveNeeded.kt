/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cf_solve_needed.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import java.util.concurrent.ConcurrentHashMap

data class CfSolveEntry(
    val sourceId: String?,
    val url: String,
)

/**
 * Remembers which JS-provider hosts hit a Cloudflare challenge while a solve
 * was deliberately suppressed (e.g. during passive multi-source search sweeps).
 *
 * In-memory only on purpose: this is a transient signal, never persisted.
 */
object CfSolveNeeded {
    private val hosts = ConcurrentHashMap<String, CfSolveEntry>()

    fun needsSolve(host: String, url: String, sourceId: String? = null) {
        hosts[host] = CfSolveEntry(sourceId = sourceId, url = url)
    }

    /** Clears the flag for [host] — call once a solve for it succeeds. */
    fun clear(host: String) {
        hosts.remove(host)
    }

    fun hostFlagged(host: String): Boolean = hosts.containsKey(host)

    fun sourceFlagged(sourceId: String): Boolean =
        hosts.values.any { it.sourceId == sourceId }

    /** The challenge url recorded for [sourceId], or null when it isn't flagged. */
    fun urlFor(sourceId: String): String? {
        for (v in hosts.values) {
            if (v.sourceId == sourceId) return v.url
        }
        return null
    }

    /** The challenge url for the first of [sourceIds] that's flagged, or null. */
    fun urlForAny(sourceIds: Iterable<String>): String? {
        for (id in sourceIds) {
            val u = urlFor(id)
            if (u != null) return u
        }
        return null
    }
}
