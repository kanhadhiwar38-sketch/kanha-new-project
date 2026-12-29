/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/source_health_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.repository.SourceOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reliability state of a single source, derived from search/probe outcomes.
 * A `DEAD` mark is recoverable: it expires after [SourceHealthStore.RECHECK_WINDOW_MS].
 */
enum class SourceHealth(val wireValue: String) {
    OK("ok"),
    SLOW("slow"),
    DEAD("dead"),
}

/** One persisted search health record for a source. */
data class SourceHealthRecord(
    val status: SourceHealth,
    val reason: String,
    val checkedAtMs: Long,
    val responseMs: Int? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "status" to status.wireValue,
        "reason" to reason,
        "checkedAtMs" to checkedAtMs,
    ).apply {
        if (responseMs != null) put("responseMs", responseMs)
    }

    companion object {
        fun fromMap(raw: Any?): SourceHealthRecord? {
            if (raw !is Map<*, *>) return null
            val statusStr = raw["status"]?.toString()
            val status = SourceHealth.entries.firstOrNull { it.wireValue == statusStr }
                ?: SourceHealth.OK
            val checkedAtMs = (raw["checkedAtMs"] as? Number)?.toLong() ?: return null
            return SourceHealthRecord(
                status = status,
                reason = (raw["reason"] ?: status.wireValue).toString(),
                checkedAtMs = checkedAtMs,
                responseMs = (raw["responseMs"] as? Number)?.toInt(),
            )
        }
    }
}

/**
 * Tracks per-source search AND playback reliability separately in
 * [SafeBox] `"source_health"`. Uses [SourceOutcome] from `CatalogueRepository`.
 */
class SourceHealthStore(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    /** Current search record for [id], or `null` if never checked. */
    fun recordOf(id: String): SourceHealthRecord? =
        SourceHealthRecord.fromMap(box?.get(id))

    /** Last-known search status for [id]; unknown or expired dead marks read as [SourceHealth.OK]. */
    fun statusOf(id: String): SourceHealth {
        val r = recordOf(id) ?: return SourceHealth.OK
        if (r.status == SourceHealth.DEAD && !isFresh(r)) return SourceHealth.OK
        return r.status
    }

    /** True only while a fresh [SourceHealth.DEAD] mark is within [RECHECK_WINDOW_MS]. */
    fun isSkippable(id: String): Boolean {
        val r = recordOf(id)
        return r != null && r.status == SourceHealth.DEAD && isFresh(r)
    }

    private fun isFresh(r: SourceHealthRecord): Boolean =
        (clockMs() - r.checkedAtMs) < RECHECK_WINDOW_MS

    /**
     * Records a search/probe outcome. Only [SourceOutcome.ERROR] marks a source
     * [SourceHealth.DEAD] (skippable); `EMPTY`, `SLOW`, `TIMEOUT`, and `BLOCKED`
     * leave it alive (`OK`).
     */
    suspend fun record(id: String, outcome: SourceOutcome, responseMs: Int? = null) {
        val b = box ?: return
        val (status, reason) = if (outcome == SourceOutcome.ERROR) {
            SourceHealth.DEAD to "error"
        } else {
            SourceHealth.OK to "ok"
        }
        b.put(
            id,
            SourceHealthRecord(
                status = status,
                reason = reason,
                checkedAtMs = clockMs(),
                responseMs = responseMs,
            ).toMap(),
        )
        _revision.value += 1
    }

    // ── Playback health (separate from search health) ─────────────────────────

    /**
     * Records whether [id] returned playable links for [titleKey].
     * A single `ok = true` clears the record outright; failures are counted per
     * distinct title within [PLAYBACK_WINDOW_MS].
     */
    suspend fun recordPlayback(id: String, titleKey: String, ok: Boolean) {
        val b = box ?: return
        val key = playKey(id)
        if (ok) {
            if (b[key] == null) return
            b.delete(key)
            _revision.value += 1
            return
        }
        val now = clockMs()
        val cutoff = now - PLAYBACK_WINDOW_MS
        val raw = b[key] as? Map<*, *>
        val titles = LinkedHashMap<String, Long>()
        raw?.forEach { (k, v) ->
            val ts = (v as? Number)?.toLong()
            if (k != null && ts != null && ts >= cutoff) {
                titles[k.toString()] = ts
            }
        }
        titles[titleKey] = now
        b.put(key, titles)
        _revision.value += 1
    }

    /** Distinct titles that failed to produce a playable link within [PLAYBACK_WINDOW_MS]. */
    fun playbackFailures(id: String): Int {
        val raw = box?.get(playKey(id)) as? Map<*, *> ?: return 0
        val cutoff = clockMs() - PLAYBACK_WINDOW_MS
        return raw.values.count { (it as? Number)?.toLong()?.let { ts -> ts >= cutoff } == true }
    }

    /** Advisory flag when enough distinct titles failed playback. */
    fun playbackLooksDead(id: String): Boolean =
        playbackFailures(id) >= DEAD_AFTER_TITLES

    /** Forgets playback evidence for [id]. */
    suspend fun clearPlayback(id: String) {
        box?.delete(playKey(id))
        _revision.value += 1
    }

    /** Drops only the search health record, leaving playback evidence intact. */
    suspend fun clear(id: String) {
        box?.delete(id)
        _revision.value += 1
    }

    companion object {
        const val BOX_NAME = "source_health"
        const val RECHECK_WINDOW_MS = 30L * 60L * 1000L
        const val SLOW_THRESHOLD_MS = 4_000L
        const val DEAD_AFTER_TITLES = 6
        const val PLAYBACK_WINDOW_MS = 14L * 24L * 60L * 60L * 1000L

        private fun playKey(id: String): String = "play::$id"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
