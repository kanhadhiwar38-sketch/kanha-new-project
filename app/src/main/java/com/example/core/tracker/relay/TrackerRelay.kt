/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/relay/tracker_relay.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker.relay

import com.example.core.tracker.Tracker

/**
 * Packs the phone's connected tracker sessions into a [TrackerBlob] and applies
 * a received blob into local storage. Backend-agnostic and crypto-agnostic.
 */
class TrackerRelay(
    /** Keyed by relay id ('anilist' | 'mal' | 'simkl' | 'mangabaka'). */
    private val trackers: Map<String, Tracker>,
) {
    fun pack(only: Set<String>? = null): TrackerBlob {
        val out = LinkedHashMap<String, Map<String, Any?>>()
        for ((id, tracker) in trackers) {
            if (only != null && id !in only) continue
            val session = tracker.exportSession() ?: continue
            out[id] = session
        }
        return TrackerBlob(version = TrackerBlob.CURRENT_VERSION, trackers = out)
    }

    /** Writes every present, known tracker; returns the ids applied. */
    suspend fun unpack(blob: TrackerBlob): List<String> {
        val applied = ArrayList<String>()
        for ((id, session) in blob.trackers) {
            val tracker = trackers[id] ?: continue
            tracker.importSession(session)
            applied.add(id)
        }
        return applied
    }
}
