/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/source_order_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.playback.SourceHealth
import com.example.core.repository.LoadedSource

const val AUTO_RESOLVE_DEFAULT_CAP: Int = 10
const val AUTO_RESOLVE_CAP: Int = 20
const val PROVEN_PLAYS: Int = 5

data class SourceRecord(
    val plays: Int,
    val health: SourceHealth,
    val responseMs: Int? = null,
)

/**
 * The user's preferred sweep order of installed sources, per content type.
 */
class SourceOrderPrefs private constructor(
    private val box: SafeBox,
) {
    companion object {
        const val BOX_NAME: String = "zmode_source_order"
        const val MIN_CAP: Int = 3
        private val LEGACY_VIDEO_KEYS = listOf("anime", "movie")

        suspend fun open(): SourceOrderPrefs =
            SourceOrderPrefs(openBoxSafely(BOX_NAME))

        fun openBlocking(): SourceOrderPrefs =
            SourceOrderPrefs(openBoxSafelyBlocking(BOX_NAME))

        fun bucketOf(kind: ZKind): String = when (kind) {
            ZKind.MANGA -> "manga"
            ZKind.NOVEL -> "novel"
            else -> "video"
        }

        private fun capKey(kind: ZKind): String = "${bucketOf(kind)}:cap"
        private fun offKey(kind: ZKind): String = "${bucketOf(kind)}:off"
    }

    private fun rawFor(key: String, video: Boolean, suffix: String = ""): List<*>? {
        val direct = box["$key$suffix"] as? List<*>
        if (direct != null || !video) return direct
        for (legacy in LEGACY_VIDEO_KEYS) {
            val old = box["$legacy$suffix"] as? List<*>
            if (old != null) return old
        }
        return null
    }

    fun get(kind: ZKind): List<String> {
        val bucket = bucketOf(kind)
        val raw = rawFor(bucket, video = bucket == "video") ?: return emptyList()
        return raw.filterIsInstance<String>()
    }

    fun set(kind: ZKind, orderedIds: List<String>) {
        box.put(bucketOf(kind), orderedIds)
    }

    fun clear(kind: ZKind) {
        box.delete(bucketOf(kind))
    }

    fun cap(kind: ZKind): Int {
        val raw = box[capKey(kind)] as? List<*>
        val first = raw?.firstOrNull()
        val n = (first as? Number)?.toInt() ?: first?.toString()?.toIntOrNull()
        return (n ?: AUTO_RESOLVE_DEFAULT_CAP).coerceIn(MIN_CAP, AUTO_RESOLVE_CAP)
    }

    fun setCap(kind: ZKind, n: Int) {
        box.put(capKey(kind), listOf(n.coerceIn(MIN_CAP, AUTO_RESOLVE_CAP)))
    }

    fun excluded(kind: ZKind): Set<String> {
        val bucket = bucketOf(kind)
        val raw = rawFor(bucket, video = bucket == "video", suffix = ":off") ?: return emptySet()
        return raw.filterIsInstance<String>().toSet()
    }

    fun setExcluded(kind: ZKind, ids: Set<String>) {
        box.put(offKey(kind), ids.toList())
    }

    fun exclude(kind: ZKind, id: String) {
        setExcluded(kind, excluded(kind) + id)
    }

    fun include(kind: ZKind, id: String) {
        setExcluded(kind, excluded(kind) - id)
    }
}

fun applySourceOrder(
    candidates: List<LoadedSource>,
    order: List<String>,
): List<LoadedSource> {
    if (order.isEmpty()) {
        val seen = HashSet<String>()
        return candidates.filter { seen.add(it.id) }
    }
    val byId = LinkedHashMap<String, LoadedSource>(candidates.size)
    for (c in candidates) {
        byId.putIfAbsent(c.id, c)
    }
    val ordered = ArrayList<LoadedSource>(byId.size)
    for (id in order) {
        byId.remove(id)?.let { ordered.add(it) }
    }
    ordered.addAll(byId.values)
    return ordered
}

fun activeSources(
    ordered: List<LoadedSource>,
    excluded: Set<String>,
): List<LoadedSource> = ordered.filter { it.id !in excluded }

fun rankByRecord(
    pool: List<LoadedSource>,
    recordOf: (String) -> SourceRecord,
    trialSlots: Int = 1,
    cap: Int = AUTO_RESOLVE_DEFAULT_CAP,
): List<LoadedSource> {
    data class Indexed(val at: Int, val s: LoadedSource, val r: SourceRecord)

    val indexed = pool.mapIndexed { i, s -> Indexed(i, s, recordOf(s.id)) }
    val sorted = indexed.sortedWith { a, b ->
        val aDead = a.r.health == SourceHealth.DEAD
        val bDead = b.r.health == SourceHealth.DEAD
        if (aDead != bDead) return@sortedWith if (aDead) 1 else -1

        val ap = a.r.plays.coerceIn(0, PROVEN_PLAYS)
        val bp = b.r.plays.coerceIn(0, PROVEN_PLAYS)
        if (ap != bp) return@sortedWith bp.compareTo(ap)

        val am = a.r.responseMs
        val bm = b.r.responseMs
        if (am != bm) {
            if (am == null) return@sortedWith 1
            if (bm == null) return@sortedWith -1
            return@sortedWith am.compareTo(bm)
        }
        a.at.compareTo(b.at)
    }

    val ranked = sorted.mapTo(ArrayList(sorted.size)) { it.s }
    if (trialSlots <= 0 || cap < 2 || ranked.size <= cap) return ranked

    val inCap = ranked.take(cap)
    if (inCap.any { recordOf(it.id).plays == 0 }) return ranked

    val promote = ranked.drop(cap).firstOrNull { s ->
        val r = recordOf(s.id)
        r.plays == 0 && r.health != SourceHealth.DEAD
    } ?: return ranked

    ranked.remove(promote)
    ranked.add(cap - 1, promote)
    return ranked
}
