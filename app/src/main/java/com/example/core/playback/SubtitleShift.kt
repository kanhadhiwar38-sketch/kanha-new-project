/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_shift.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

private val STAMP_REGEX = Regex(
    "(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})([.,])(\\d{3})\\s*-->\\s*" +
        "(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})([.,])(\\d{3})",
)

private val DIALOGUE_REGEX = Regex(
    "^(Dialogue:[^,]*,)(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2}),(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})",
    RegexOption.MULTILINE,
)

private const val ASS_MAX_MS: Long = 1L shl 40

/**
 * Moves every cue of a subtitle file by [deltaMs] (positive = later).
 *
 * Handles SRT and WebVTT (`00:01:02,500 --> ...` / `00:01:02.500 --> ...`) and
 * ASS/SSA (`Dialogue:` lines). Anything that isn't a timing line is left alone,
 * and a time pushed before zero stops at zero.
 */
fun shiftSubtitle(content: String, deltaMs: Long): String {
    if (deltaMs == 0L) return content
    return if (content.contains("[Events]")) {
        shiftAss(content, deltaMs)
    } else {
        shiftTimed(content, deltaMs)
    }
}

private fun toMs(h: String?, m: String, s: String, ms: String): Long =
    (((h ?: "0").toLong() * 60L + m.toLong()) * 60L + s.toLong()) * 1000L + ms.toLong()

private fun pad2(v: Long): String = v.toString().padStart(2, '0')

private fun formatTimed(total: Long, sep: String): String {
    val t = if (total < 0L) 0L else total
    val hours = t / 3_600_000L
    val mins = (t / 60_000L) % 60L
    val secs = (t / 1_000L) % 60L
    val millis = t % 1_000L
    return "${pad2(hours)}:${pad2(mins)}:${pad2(secs)}$sep${millis.toString().padStart(3, '0')}"
}

private fun shiftTimed(content: String, deltaMs: Long): String =
    STAMP_REGEX.replace(content) { match ->
        val g = match.groupValues
        val start = toMs(g[1].ifEmpty { null }, g[2], g[3], g[5]) + deltaMs
        val end = toMs(g[6].ifEmpty { null }, g[7], g[8], g[10]) + deltaMs
        "${formatTimed(start, g[4])} --> ${formatTimed(end, g[9])}"
    }

private fun shiftAss(content: String, deltaMs: Long): String =
    DIALOGUE_REGEX.replace(content) { match ->
        val g = match.groupValues
        fun formatAss(h: String, mi: String, s: String, cs: String): String {
            val total = (toMs(h, mi, s, "${cs}0") + deltaMs).coerceIn(0L, ASS_MAX_MS)
            val h2 = total / 3_600_000L
            val mins = (total / 60_000L) % 60L
            val secs = (total / 1_000L) % 60L
            val centis = (total % 1_000L) / 10L
            return "$h2:${pad2(mins)}:${pad2(secs)}.${pad2(centis)}"
        }
        "${g[1]}${formatAss(g[2], g[3], g[4], g[5])},${formatAss(g[6], g[7], g[8], g[9])}"
    }
