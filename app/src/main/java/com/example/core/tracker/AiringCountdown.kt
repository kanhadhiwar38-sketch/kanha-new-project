/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/airing_countdown.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

/**
 * How long until [airingAtMs]: `2d 3h` compact, or `2 days 3 hours` when [long].
 */
fun airsIn(
    airingAtMs: Long,
    long: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val diffMs = airingAtMs - nowMs
    if (diffMs < 0L) return "now"
    val totalMinutes = diffMs / 60_000L
    val totalHours = totalMinutes / 60L
    val days = totalHours / 24L
    val hours = totalHours % 24L
    val mins = totalMinutes % 60L
    if (!long) {
        if (days > 0L) return "${days}d ${hours}h"
        if (hours > 0L) return "${hours}h ${mins}m"
        return "${mins}m"
    }
    if (days > 0L) return "${pluralUnit(days, "day")} ${pluralUnit(hours, "hour")}"
    if (hours > 0L) return "${pluralUnit(hours, "hour")} ${pluralUnit(mins, "minute")}"
    return pluralUnit(mins, "minute")
}

private fun pluralUnit(n: Long, noun: String): String =
    "$n $noun${if (n == 1L) "" else "s"}"
