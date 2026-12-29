/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/episode_number.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.models.Episode
import java.util.Locale

private val bracketedTagRegex = Regex("""\[[^\]]*]|\([^)]*\)""")
private val noiseMarkersRegex = Regex("""\b\d+\s*p\b|\bv\d+\b|\b(?:season|s)\s*\d+\b|\bhi10p?\b""")
private val explicitEpisodeRegex = Regex("""(?:\bepisode|\bep|\be)\s*\.?\s*(\d+(?:\.\d+)?)""")
private val bareNumberRegex = Regex("""(?<![\d.])(\d+(?:\.\d+)?)(?![\d.])""")

/**
 * The number a source is reporting for [e], or null when it isn't saying.
 */
fun sourceEpisodeNumber(e: Episode): Double? {
    val n = e.number
    if (n != null && n > 0.0) return n
    return parseEpisodeNumber(e.title)
}

/**
 * The episode number written in a source's episode title, or null.
 * Strips release-group brackets, resolutions (`1080p`), version tags (`v2`),
 * and season markers (`S2`) before matching.
 */
fun parseEpisodeNumber(raw: String): Double? {
    var s = raw.lowercase(Locale.ROOT)
    s = s.replace(bracketedTagRegex, " ")
    s = s.replace(noiseMarkersRegex, " ")

    val marked = explicitEpisodeRegex.find(s)
    if (marked != null) {
        return marked.groupValues[1].toDoubleOrNull()
    }

    val bare = bareNumberRegex.find(s)
    return bare?.groupValues?.get(1)?.toDoubleOrNull()
}

/**
 * Whether [numbers] can be trusted to identify episodes: every episode must
 * state a positive number strictly increasing across the list.
 */
fun episodeNumbersAreReliable(numbers: List<Double?>): Boolean {
    if (numbers.size < 2) return false
    var previous: Double? = null
    for (n in numbers) {
        if (n == null || n <= 0.0) return false
        if (previous != null && n <= previous) return false
        previous = n
    }
    return true
}

/**
 * Which index of [eps] the canonical [wanted] number refers to, or `wanted - 1`
 * position fallback when source numbering isn't reliable or lacks [wanted].
 */
fun resolveEpisodeIndex(eps: List<Episode>, wanted: Int): Int {
    val numbers = eps.map { sourceEpisodeNumber(it) }
    if (episodeNumbersAreReliable(numbers)) {
        val idx = numbers.indexOf(wanted.toDouble())
        if (idx >= 0) return idx
    }
    return wanted - 1
}
