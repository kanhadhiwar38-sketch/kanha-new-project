/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/webvtt_merge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import java.util.Locale

/** One fetched WebVTT segment of an HLS subtitle rendition. */
data class VttSegment(
    val text: String,
    /**
     * Where this segment begins on the media timeline, summed from the
     * playlist's `#EXTINF` durations.
     */
    val startSeconds: Double,
)

private val VTT_CUE_LINE = Regex(
    """^((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})(.*)$""",
)
private val VTT_LINE_SPLIT = Regex("""\r?\n""")

/** Seconds for a `HH:MM:SS.mmm` / `MM:SS.mmm` timestamp, or null if unparseable. */
fun parseVttTimestamp(s: String): Double? {
    val parts = s.trim().replace(',', '.').split(':')
    if (parts.size < 2 || parts.size > 3) return null
    val secs = parts.last().toDoubleOrNull() ?: return null
    val mins = parts[parts.size - 2].toIntOrNull() ?: return null
    val hours = if (parts.size == 3) parts[0].toIntOrNull() ?: return null else 0
    return hours * 3600.0 + mins * 60.0 + secs
}

private fun formatVttTime(t: Double): String {
    val clamped = if (t < 0.0) 0.0 else t
    val h = (clamped / 3600.0).toInt()
    val m = ((clamped % 3600.0) / 60.0).toInt()
    val s = clamped % 60.0
    val ss = String.format(Locale.ROOT, "%06.3f", s)
    return String.format(Locale.ROOT, "%02d:%02d:%s", h, m, ss)
}

/**
 * Joins HLS WebVTT segments into one playable file.
 *
 * Strips each segment's own `WEBVTT` header and `X-TIMESTAMP-MAP`, and
 * detects per segment whether cues are already on the media timeline or
 * relative to [VttSegment.startSeconds].
 */
fun mergeWebVtt(segments: List<VttSegment>): String {
    val out = StringBuilder("WEBVTT\n")
    for (seg in segments) {
        val lines = seg.text.split(VTT_LINE_SPLIT)
        var earliest = Double.POSITIVE_INFINITY
        for (line in lines) {
            val m = VTT_CUE_LINE.find(line.trim()) ?: continue
            val t = parseVttTimestamp(m.groupValues[1])
            if (t != null && t < earliest) earliest = t
        }
        val relative = earliest.isFinite() && earliest + 1.0 < seg.startSeconds
        val offset = if (relative) seg.startSeconds else 0.0
        var wroteAnything = false
        for (raw in lines) {
            val line = raw.trimEnd()
            val t = line.trim()
            if (t.startsWith("WEBVTT")) continue
            if (t.startsWith("X-TIMESTAMP-MAP")) continue
            val m = VTT_CUE_LINE.find(t)
            if (m != null) {
                val start = parseVttTimestamp(m.groupValues[1])
                val end = parseVttTimestamp(m.groupValues[2])
                if (start == null || end == null) continue
                if (!wroteAnything) out.append('\n')
                wroteAnything = true
                out.append(formatVttTime(start + offset))
                    .append(" --> ")
                    .append(formatVttTime(end + offset))
                    .append(m.groupValues[3])
                    .append('\n')
                continue
            }
            if (t.isEmpty() && !wroteAnything) continue
            if (wroteAnything) out.append(line).append('\n')
        }
    }
    return out.toString()
}
