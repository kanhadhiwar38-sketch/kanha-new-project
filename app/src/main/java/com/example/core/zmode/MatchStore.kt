/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/match_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/** Which source show a metadata title plays through. */
data class SourceMatch(
    val sourceId: String,
    val showUrl: String,
    val showId: String,
    val showTitle: String,
    /** Set by the user through "Wrong title?". A pinned match is never replaced by a guess. */
    val pinned: Boolean,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "sourceId" to sourceId,
        "showUrl" to showUrl,
        "showId" to showId,
        "showTitle" to showTitle,
        "pinned" to pinned,
    )

    companion object {
        fun fromMap(raw: Any?): SourceMatch? {
            if (raw !is Map<*, *>) return null
            val sourceId = raw["sourceId"] as? String ?: return null
            val showUrl = raw["showUrl"] as? String ?: return null
            return SourceMatch(
                sourceId = sourceId,
                showUrl = showUrl,
                showId = raw["showId"] as? String ?: "",
                showTitle = raw["showTitle"] as? String ?: "",
                pinned = raw["pinned"] == true,
            )
        }
    }
}

/**
 * Per-title, per-source matches backed by [SafeBox] `"zmode_matches"`.
 */
class MatchStore private constructor(
    private val box: SafeBox,
) {
    companion object {
        const val BOX_NAME: String = "zmode_matches"
        private const val LAST_PREFIX = "last:"

        suspend fun open(): MatchStore = MatchStore(openBoxSafely(BOX_NAME))

        fun openBlocking(): MatchStore = MatchStore(openBoxSafelyBlocking(BOX_NAME))
    }

    private fun key(c: ZCanonical, sourceId: String): String = "${c.key}@$sourceId"

    private fun lastKey(c: ZCanonical): String = "$LAST_PREFIX${c.key}"

    fun get(c: ZCanonical, sourceId: String): SourceMatch? =
        SourceMatch.fromMap(box[key(c, sourceId)])

    /** Saves a guess for [m.sourceId]; no-ops if that source is already pinned. */
    fun save(c: ZCanonical, m: SourceMatch) {
        if (get(c, m.sourceId)?.pinned == true) return
        box.put(key(c, m.sourceId), m.toMap())
    }

    /** Pins [m.sourceId] exclusively for [c], demoting any other source's pin. */
    fun pin(c: ZCanonical, m: SourceMatch) {
        unpinAll(c, except = m.sourceId)
        box.put(
            key(c, m.sourceId),
            m.copy(pinned = true).toMap(),
        )
    }

    fun unpinAll(c: ZCanonical, except: String? = null) {
        val prefix = "${c.key}@"
        for (k in box.keys.toList()) {
            if (!k.startsWith(prefix)) continue
            if (except != null && k == key(c, except)) continue
            val m = SourceMatch.fromMap(box[k]) ?: continue
            if (!m.pinned) continue
            box.put(k, m.copy(pinned = false).toMap())
        }
    }

    fun pinnedFor(c: ZCanonical): SourceMatch? {
        val prefix = "${c.key}@"
        for (k in box.keys) {
            if (!k.startsWith(prefix)) continue
            val m = SourceMatch.fromMap(box[k])
            if (m != null && m.pinned) return m
        }
        return null
    }

    fun bestFor(c: ZCanonical): SourceMatch? {
        val prefix = "${c.key}@"
        val last = lastPlayed(c)
        var played: SourceMatch? = null
        var any: SourceMatch? = null
        for (k in box.keys) {
            if (!k.startsWith(prefix)) continue
            val m = SourceMatch.fromMap(box[k]) ?: continue
            if (m.pinned) return m
            if (last != null && m.sourceId == last && played == null) played = m
            if (any == null) any = m
        }
        return played ?: any
    }

    fun forget(c: ZCanonical, sourceId: String) {
        box.delete(key(c, sourceId))
    }

    fun lastPlayed(c: ZCanonical): String? {
        val m = box[lastKey(c)] as? Map<*, *> ?: return null
        val v = m["sourceId"] as? String
        return if (v.isNullOrEmpty()) null else v
    }

    fun clearLastPlayed(c: ZCanonical) {
        box.delete(lastKey(c))
    }

    fun rememberLastPlayed(c: ZCanonical, sourceId: String) {
        box.put(
            lastKey(c),
            linkedMapOf(
                "sourceId" to sourceId,
                "at" to System.currentTimeMillis(),
            ),
        )
    }
}
