/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stats/stats_model.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stats

import java.util.Calendar
import java.util.TreeMap
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Everything the Stats page shows for ONE track (watching or reading), worked
 * out from plain inputs so it can be tested without any storage.
 */
data class StatsInputs(
    /** False = watching (episodes), true = reading (chapters). */
    val reading: Boolean,
    /** Episodes finished or chapters read, all time. */
    val total: Int,
    /** Runtime in ms of the finished episodes (watching only). */
    val watchedMs: Long,
    val titlesStarted: Int,
    val titlesFinished: Int,
    /** The activity log for this profile (any order). */
    val days: List<DayActivity>,
    /** Current reference local timestamp in epoch ms. */
    val todayMs: Long,
    /** Genre name -> how many titles carry it, and how many titles had genres. */
    val genreCounts: Map<String, Int> = emptyMap(),
    val genreTitles: Int = 0,
    /** Series / movies, or manga / novels. */
    val balanceA: Int = 0,
    val balanceB: Int = 0,
)

data class GenreShare(
    val name: String,
    val percent: Int,
)

data class TrackStats(
    val total: Int,
    val watchedMs: Long,
    val titlesStarted: Int,
    val titlesFinished: Int,
    val thisMonth: Int,
    val lastMonth: Int,
    /** Finished per week for the last 12 weeks, oldest first. */
    val weeks: List<Int>,
    /**
     * 12 columns (weeks, oldest first) x 7 rows (Mon..Sun): 0 = nothing, 1..4 =
     * how busy, -1 = a day that hasn't happened yet.
     */
    val grid: List<List<Int>>,
    val streak: Int,
    val bestStreak: Int,
    val activeDays: Int,
    val thisWeek: Int,
    /** Finished per weekday (Mon..Sun) and the busiest one (null with no data). */
    val weekdays: List<Int>,
    val busiestWeekday: Int?,
    /** Finished per part of the day, in [DayPart] order, and the busiest. */
    val parts: List<Int>,
    val busiestPart: DayPart?,
    val genres: List<GenreShare>,
    val genreTitles: Int,
    val titlesStartedForGenres: Int,
    val balanceA: Int,
    val balanceB: Int,
    val chips: List<String>,
    val perActiveDay: Double,
    val perTitle: Double,
    val avgEpisodeMs: Long,
    /** False until the log has recorded anything. */
    val hasActivity: Boolean,
)

private const val DAY_MS: Long = 24L * 60L * 60L * 1000L

private fun dayKeyCal(epochMs: Long): Calendar = Calendar.getInstance().apply {
    timeInMillis = epochMs
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}

/** Stable YYYYMMDD day key (immune to DST hour offsets). */
private fun ymdKey(epochMs: Long): Int {
    val c = Calendar.getInstance().apply { timeInMillis = epochMs }
    return c.get(Calendar.YEAR) * 10000 +
        (c.get(Calendar.MONTH) + 1) * 100 +
        c.get(Calendar.DAY_OF_MONTH)
}

private fun addDays(ymd: Int, deltaDays: Int): Int {
    val y = ymd / 10000
    val m = (ymd / 100) % 100
    val d = ymd % 100
    val c = Calendar.getInstance().apply {
        clear()
        set(y, m - 1, d, 12, 0, 0)
        add(Calendar.DAY_OF_YEAR, deltaDays)
    }
    return ymdKey(c.timeInMillis)
}

/** 0 = Mon .. 6 = Sun, matching Dart `DateTime.weekday - 1`. */
private fun weekdayMon0(epochMs: Long): Int {
    val c = Calendar.getInstance().apply { timeInMillis = epochMs }
    return when (c.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        else -> 6
    }
}

private fun ymdFromDate(y: Int, m: Int, d: Int): Int = y * 10000 + m * 100 + d

private fun daysBetweenYmd(earlierYmd: Int, laterYmd: Int): Int {
    fun toUtcDay(ymd: Int): Long {
        val c = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(ymd / 10000, (ymd / 100) % 100 - 1, ymd % 100, 0, 0, 0)
        }
        return c.timeInMillis / DAY_MS
    }
    return (toUtcDay(laterYmd) - toUtcDay(earlierYmd)).toInt()
}

fun computeTrackStats(i: StatsInputs): TrackStats {
    val todayCal = dayKeyCal(i.todayMs)
    val todayYmd = ymdKey(todayCal.timeInMillis)
    val todayYear = todayCal.get(Calendar.YEAR)
    val todayMonth = todayCal.get(Calendar.MONTH) + 1

    val lastMonthCal = (todayCal.clone() as Calendar).apply {
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, -1)
    }
    val lastMonthYear = lastMonthCal.get(Calendar.YEAR)
    val lastMonth = lastMonthCal.get(Calendar.MONTH) + 1

    val perDay = TreeMap<Int, Int>()
    val partsTotals = IntArray(4)
    val weekdayTotals = IntArray(7)
    var monthCount = 0
    var lastMonthCount = 0

    for (d in i.days) {
        val n = if (i.reading) d.chapters else d.episodes
        if (n <= 0) continue
        val dayCal = dayKeyCal(d.dayMs)
        val dayYmd = ymdKey(dayCal.timeInMillis)
        perDay[dayYmd] = (perDay[dayYmd] ?: 0) + n
        val parts = if (i.reading) d.chapterParts else d.episodeParts
        for (p in 0 until minOf(4, parts.size)) {
            partsTotals[p] += parts[p]
        }
        weekdayTotals[weekdayMon0(dayCal.timeInMillis)] += n
        val dy = dayCal.get(Calendar.YEAR)
        val dm = dayCal.get(Calendar.MONTH) + 1
        if (dy == todayYear && dm == todayMonth) monthCount += n
        if (dy == lastMonthYear && dm == lastMonth) lastMonthCount += n
    }

    // 12 weeks ending with the current one.
    val weekStartOffset = weekdayMon0(todayCal.timeInMillis)
    val firstWeekStartYmd = addDays(todayYmd, -(weekStartOffset + 7 * 11))
    val weeks = IntArray(12)
    val grid = Array(12) { IntArray(7) }
    var maxDay = 1
    for (n in perDay.values) {
        if (n > maxDay) maxDay = n
    }

    for (w in 0 until 12) {
        for (r in 0 until 7) {
            val dayYmd = addDays(firstWeekStartYmd, w * 7 + r)
            if (dayYmd > todayYmd) {
                grid[w][r] = -1
                continue
            }
            val n = perDay[dayYmd] ?: 0
            weeks[w] += n
            grid[w][r] = if (n == 0) {
                0
            } else {
                1 + ceil(n * 3.0 / maxDay).toInt().coerceIn(0, 3)
            }
        }
    }

    // Streak: consecutive active days ending today (or yesterday, if today is empty).
    var streak = 0
    var cursor = todayYmd
    if ((perDay[cursor] ?: 0) == 0) {
        cursor = addDays(cursor, -1)
    }
    while ((perDay[cursor] ?: 0) > 0) {
        streak++
        cursor = addDays(cursor, -1)
    }

    var best = 0
    var run = 0
    var prevYmd: Int? = null
    for (dayYmd in perDay.keys) {
        run = if (prevYmd != null && daysBetweenYmd(prevYmd, dayYmd) == 1) run + 1 else 1
        if (run > best) best = run
        prevYmd = dayYmd
    }

    fun argMax(values: IntArray): Int? {
        var bi = -1
        var bv = 0
        for (k in values.indices) {
            if (values[k] > bv) {
                bv = values[k]
                bi = k
            }
        }
        return if (bi < 0) null else bi
    }

    val partIdx = argMax(partsTotals)
    val bestDay = perDay.values.maxOrNull() ?: 0

    // Genres: top four, the rest as "Others".
    val tags = i.genreCounts.values.sum()
    val sorted = i.genreCounts.entries.sortedByDescending { it.value }
    val genres = ArrayList<GenreShare>()
    if (tags > 0) {
        var used = 0
        for (e in sorted.take(4)) {
            val pct = (e.value * 100.0 / tags).roundToInt()
            genres.add(GenreShare(e.key, pct))
            used += pct
        }
        val rest = 100 - used
        if (sorted.size > 4 && rest > 0) {
            genres.add(GenreShare("Others", rest))
        }
    }

    val chips = ArrayList<String>()
    if (bestDay >= if (i.reading) 10 else 3) {
        chips.add(if (i.reading) "Marathon reader" else "Binge-ready")
    }
    if (i.titlesStarted >= 5 && i.titlesFinished * 2 >= i.titlesStarted) {
        chips.add("Finisher")
    }
    if (perDay.size >= 30) {
        chips.add("Very active")
    }

    return TrackStats(
        total = i.total,
        watchedMs = i.watchedMs,
        titlesStarted = i.titlesStarted,
        titlesFinished = i.titlesFinished,
        thisMonth = monthCount,
        lastMonth = lastMonthCount,
        weeks = weeks.toList(),
        grid = grid.map { it.toList() },
        streak = streak,
        bestStreak = best,
        activeDays = perDay.size,
        thisWeek = weeks.last(),
        weekdays = weekdayTotals.toList(),
        busiestWeekday = argMax(weekdayTotals),
        parts = partsTotals.toList(),
        busiestPart = partIdx?.let { DayPart.entries[it] },
        genres = genres,
        genreTitles = i.genreTitles,
        titlesStartedForGenres = i.titlesStarted,
        balanceA = i.balanceA,
        balanceB = i.balanceB,
        chips = chips,
        perActiveDay = if (perDay.isEmpty()) 0.0 else i.total.toDouble() / perDay.size,
        perTitle = if (i.titlesStarted == 0) 0.0 else i.total.toDouble() / i.titlesStarted,
        avgEpisodeMs = if (i.total == 0) 0L else (i.watchedMs.toDouble() / i.total).roundToInt().toLong(),
        hasActivity = perDay.isNotEmpty(),
    )
}

/** `"3 days and 7 hours"`, `"7 hours and 20 minutes"`, `"40 minutes"`. */
fun watchTimeText(ms: Long): String {
    val minutes = ms / 60_000L
    val days = minutes / 1440L
    val hours = (minutes % 1440L) / 60L
    val mins = minutes % 60L
    fun unit(n: Long, word: String): String = "$n $word${if (n == 1L) "" else "s"}"
    if (days > 0L) {
        return if (hours > 0L) {
            "${unit(days, "day")} and ${unit(hours, "hour")}"
        } else {
            unit(days, "day")
        }
    }
    if (hours > 0L) {
        return if (mins > 0L) {
            "${unit(hours, "hour")} and ${unit(mins, "minute")}"
        } else {
            unit(hours, "hour")
        }
    }
    return unit(mins, "minute")
}
