/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stats/activity_log.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stats

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.profiles.kDefaultProfileId
import com.example.core.profiles.profileOwnsKey
import com.example.core.profiles.profileScopedKey
import java.util.Calendar

/** Parts of the day, used for the "when do you watch" insight. */
enum class DayPart {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT,
}

fun dayPartOf(hour: Int): DayPart = when {
    hour in 5 until 12 -> DayPart.MORNING
    hour in 12 until 17 -> DayPart.AFTERNOON
    hour in 17 until 22 -> DayPart.EVENING
    else -> DayPart.NIGHT
}

/** What happened on one calendar day. */
data class DayActivity(
    /** Local midnight epoch milliseconds of the day. */
    val dayMs: Long,
    val episodes: Int = 0,
    val chapters: Int = 0,
    val watchedMs: Long = 0L,
    val episodeParts: List<Int> = listOf(0, 0, 0, 0),
    val chapterParts: List<Int> = listOf(0, 0, 0, 0),
)

/** Seed row for [StatsActivityLog.backfillOnce]. */
data class BackfillEpisodeEvent(
    val atMs: Long,
    val ms: Long,
)

/**
 * A compact per-day tally of what the profile finished, kept locally in [SafeBox].
 * One row per day so it stays small for years.
 */
class StatsActivityLog(
    private val currentProfileId: (() -> String?)? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val profileId: String
        get() = currentProfileId?.invoke() ?: kDefaultProfileId

    private fun key(dayNumber: Int): String = profileScopedKey(profileId, "d:$dayNumber")

    /** Notes one finished episode ([ms] long) or chapter, right now (or at [atMs]). */
    suspend fun record(
        episode: Boolean,
        ms: Long = 0L,
        atMs: Long? = null,
    ) {
        if (!isBoxOpen(BOX_NAME)) return
        val timestamp = atMs ?: nowMs()
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        val n = dayNumber(cal)
        val box = openBoxSafelyBlocking(BOX_NAME)
        val k = key(n)
        val prev = box[k] as? Map<*, *>

        fun parts(field: String): MutableList<Int> {
            val raw = prev?.get(field) as? List<*> ?: return mutableListOf(0, 0, 0, 0)
            val list = raw.map { (it as? Number)?.toInt() ?: 0 }.toMutableList()
            while (list.size < 4) list.add(0)
            return list
        }

        val ep = parts("ep")
        val cp = parts("cp")
        val partIdx = dayPartOf(cal.get(Calendar.HOUR_OF_DAY)).ordinal
        if (episode) {
            ep[partIdx] = ep[partIdx] + 1
        } else {
            cp[partIdx] = cp[partIdx] + 1
        }

        val prevE = (prev?.get("e") as? Number)?.toInt() ?: 0
        val prevC = (prev?.get("c") as? Number)?.toInt() ?: 0
        val prevMs = (prev?.get("ms") as? Number)?.toLong() ?: 0L

        box.put(
            k,
            linkedMapOf<String, Any?>(
                "day" to n,
                "e" to (prevE + if (episode) 1 else 0),
                "c" to (prevC + if (episode) 0 else 1),
                "ms" to (prevMs + if (episode) ms else 0L),
                "ep" to ep,
                "cp" to cp,
            ),
        )
    }

    /**
     * One time per profile (`true` when it ran): seeds the log from what the app
     * already knows so the page isn't empty on day one.
     */
    suspend fun backfillOnce(
        episodes: Iterable<BackfillEpisodeEvent>,
        chaptersMs: Iterable<Long>,
    ): Boolean {
        if (!isBoxOpen(BOX_NAME)) return false
        val flag = profileScopedKey(profileId, "backfilled")
        val box = openBoxSafelyBlocking(BOX_NAME)
        if (box[flag] == true) return false
        box.put(flag, true)
        for (e in episodes) {
            record(episode = true, ms = e.ms, atMs = e.atMs)
        }
        for (c in chaptersMs) {
            record(episode = false, atMs = c)
        }
        return true
    }

    /** Every recorded day for the active profile, oldest first. */
    fun all(): List<DayActivity> {
        if (!isBoxOpen(BOX_NAME)) return emptyList()
        val box = openBoxSafelyBlocking(BOX_NAME)
        val out = ArrayList<DayActivity>()
        for (k in box.keys) {
            if (!profileOwnsKey(k, profileId)) continue
            val v = box[k] as? Map<*, *> ?: continue
            val dayNum = (v["day"] as? Number)?.toInt() ?: continue

            fun parts(field: String): List<Int> {
                val raw = v[field] as? List<*> ?: return listOf(0, 0, 0, 0)
                return raw.map { (it as? Number)?.toInt() ?: 0 }
            }

            out.add(
                DayActivity(
                    dayMs = dayFromNumber(dayNum),
                    episodes = (v["e"] as? Number)?.toInt() ?: 0,
                    chapters = (v["c"] as? Number)?.toInt() ?: 0,
                    watchedMs = (v["ms"] as? Number)?.toLong() ?: 0L,
                    episodeParts = parts("ep"),
                    chapterParts = parts("cp"),
                ),
            )
        }
        out.sortBy { it.dayMs }
        return out
    }

    companion object {
        const val BOX_NAME: String = "stats_activity"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        private fun dayNumber(cal: Calendar): Int =
            cal.get(Calendar.YEAR) * 10000 +
                (cal.get(Calendar.MONTH) + 1) * 100 +
                cal.get(Calendar.DAY_OF_MONTH)

        private fun dayFromNumber(n: Int): Long {
            val y = n / 10000
            val m = (n / 100) % 100
            val d = n % 100
            return Calendar.getInstance().apply {
                clear()
                set(y, m - 1, d, 0, 0, 0)
            }.timeInMillis
        }
    }
}
