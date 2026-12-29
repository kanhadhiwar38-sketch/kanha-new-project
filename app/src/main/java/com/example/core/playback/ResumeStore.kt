/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/resume_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.util.Log
import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.privacy.IncognitoMode

private const val TAG = "ResumeStore"

/** A saved playback position for one episode. */
data class ResumeMark(
    val positionMs: Long,
    val durationMs: Long,
    /** Set by hand from the episode list rather than inferred from playback. */
    val markedWatched: Boolean = false,
) {
    /** Treat as watched when manually marked or within the last ~8% of runtime. */
    val finished: Boolean
        get() = markedWatched || (durationMs > 0L && positionMs >= durationMs * 0.92)
}

/** Aggregated finished-episode stats for a single profile. */
data class FinishedSummary(
    val count: Int,
    val totalMs: Long,
    val shows: Set<String>,
)

/**
 * Local per-`(sourceId, showId, episodeId)` resume positions backed by
 * [SafeBox] `"resume_positions"`.
 */
class ResumeStore(
    private val currentProfileId: (() -> String?)? = null,
    /** Called once when an episode first plays through to the end (not hand-marked). */
    val onEpisodeFinished: ((durationMs: Long) -> Unit)? = null,
) {
    private val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    // Key includes showId because providers like 4khdhub reuse 'S1E3' across titles.
    private fun keyOf(sourceId: String, showId: String, episodeId: String): String =
        ListStatusStore.profileScopedKey(profileId, hiveKey("$sourceId::$showId::$episodeId"))

    suspend fun save(
        sourceId: String,
        showId: String,
        episodeId: String,
        positionMs: Long,
        durationMs: Long,
    ) {
        if (IncognitoMode.on) return
        val key = keyOf(sourceId, showId, episodeId)
        val prev = box[key] as? Map<*, *>
        val manuallyWatched = prev?.get("markedWatched") == true
        val prevPos = (prev?.get("positionMs") as? Number)?.toLong() ?: 0L
        val prevDur = (prev?.get("durationMs") as? Number)?.toLong() ?: 0L
        val wasFinished = playedThrough(prevPos, prevDur)

        val payload = linkedMapOf<String, Any?>(
            "positionMs" to positionMs,
            "durationMs" to durationMs,
        ).apply {
            if (manuallyWatched) put("markedWatched", true)
        }
        box.put(key, payload)

        if (!manuallyWatched && !wasFinished && playedThrough(positionMs, durationMs)) {
            onEpisodeFinished?.invoke(durationMs)
        }
        Log.d(
            TAG,
            "[resume] saved ${positionMs / 1000L}s/${durationMs / 1000L}s · $sourceId $episodeId",
        )
    }

    /**
     * One pass over this profile's marks: played-to-end episode count, total
     * runtime in ms, and `sourceId::showId` keys. Hand-marked rows excluded.
     */
    fun finishedSummary(): FinishedSummary {
        if (!isBoxOpen(BOX_NAME)) return FinishedSummary(0, 0L, emptySet())
        val prefix = if (profileId == DEFAULT_PROFILE_ID) "" else profileScopePrefix(profileId)
        var count = 0
        var totalMs = 0L
        val shows = LinkedHashSet<String>()
        for (key in box.keys) {
            if (!profileOwnsKey(key, profileId)) continue
            val m = box[key] as? Map<*, *> ?: continue
            if (m["markedWatched"] == true) continue
            val dur = (m["durationMs"] as? Number)?.toLong() ?: 0L
            val pos = (m["positionMs"] as? Number)?.toLong() ?: 0L
            if (!playedThrough(pos, dur)) continue
            count++
            totalMs += dur
            val parts = key.substring(prefix.length).split("::")
            if (parts.size >= 3) shows.add("${parts[0]}::${parts[1]}")
        }
        return FinishedSummary(count = count, totalMs = totalMs, shows = shows)
    }

    fun get(sourceId: String, showId: String, episodeId: String): ResumeMark? {
        val raw = box[keyOf(sourceId, showId, episodeId)] as? Map<*, *> ?: return null
        return ResumeMark(
            positionMs = (raw["positionMs"] as? Number)?.toLong() ?: 0L,
            durationMs = (raw["durationMs"] as? Number)?.toLong() ?: 0L,
            markedWatched = raw["markedWatched"] == true,
        )
    }

    /** Mark or unmark an episode watched by hand from the episode list. */
    suspend fun setWatched(
        sourceId: String,
        showId: String,
        episodeId: String,
        watched: Boolean,
    ) {
        val key = keyOf(sourceId, showId, episodeId)
        if (!watched) {
            box.delete(key)
            return
        }
        val raw = box[key] as? Map<*, *>
        box.put(
            key,
            linkedMapOf<String, Any?>(
                "positionMs" to ((raw?.get("positionMs") as? Number)?.toLong() ?: 0L),
                "durationMs" to ((raw?.get("durationMs") as? Number)?.toLong() ?: 0L),
                "markedWatched" to true,
            ),
        )
    }

    companion object {
        const val BOX_NAME = "resume_positions"
        private const val DEFAULT_PROFILE_ID = "default"
        private const val MIN_DURATION_MS = 60_000L

        /** 1-minute floor prevents bogus 1ms durations from counting as finished. */
        private fun playedThrough(posMs: Long, durMs: Long): Boolean =
            durMs >= MIN_DURATION_MS && posMs >= durMs * 0.92

        private fun profileScopePrefix(profileId: String): String =
            "p:${hiveKey(profileId, maxBytes = 96)}::"

        private fun profileOwnsKey(key: String, profileId: String): Boolean =
            if (profileId == DEFAULT_PROFILE_ID) {
                !key.startsWith("p:")
            } else {
                key.startsWith(profileScopePrefix(profileId))
            }

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
