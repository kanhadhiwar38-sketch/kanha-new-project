/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/source_selection.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.AudioKind
import com.example.core.models.VideoSource
import com.example.core.repository.PolledSourcesResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs

private val QUALITY_DIGITS_REGEX = Regex("""(\d{3,4})""")

/**
 * Parses a quality label like `"1080p"` into a comparable int (height in px).
 * Unknown/empty -> `-1` so it sorts last.
 */
fun qualityRank(quality: String?): Int {
    if (quality == null) return -1
    val m = QUALITY_DIGITS_REGEX.find(quality) ?: return -1
    return m.groupValues[1].toIntOrNull() ?: -1
}

/**
 * Returns [sources] sorted by quality high->low; unknown qualities last.
 * Stable for equal ranks (preserves input order).
 */
fun sortByQuality(sources: List<VideoSource>): List<VideoSource> =
    sources.withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<VideoSource>> { qualityRank(it.value.quality) }
                .thenBy { it.index },
        )
        .map { it.value }

/** Distinct [AudioKind]s present in [sources], in first-seen order. */
fun availableKinds(sources: List<VideoSource>): List<AudioKind> {
    val seen = ArrayList<AudioKind>()
    for (s in sources) {
        if (!seen.contains(s.kind)) seen.add(s.kind)
    }
    return seen
}

/** Only the sources matching [kind]. */
fun sourcesForKind(sources: List<VideoSource>, kind: AudioKind): List<VideoSource> =
    sources.filter { it.kind == kind }

/**
 * Approximate vertical resolution (px) named by a quality label. Handles 4K/2K/FHD
 * shorthand as well as bare numbers. `null` when no resolution is named.
 */
fun resolutionPx(label: String?): Int? {
    if (label == null) return null
    val l = label.lowercase(Locale.ROOT)
    if (l.contains("2160") || l.contains("4k") || l.contains("uhd")) return 2160
    if (l.contains("1440") || l.contains("2k")) return 1440
    if (l.contains("1080") || l.contains("fhd")) return 1080
    if (l.contains("720")) return 720
    if (l.contains("480")) return 480
    if (l.contains("360")) return 360
    if (l.contains("240")) return 240
    return QUALITY_DIGITS_REGEX.find(l)?.groupValues?.get(1)?.toIntOrNull()
}

/**
 * Best default source: highest quality of [prefer]; if none of that kind,
 * highest quality overall. When [preferQuality] names a resolution, picks the
 * closest stream (ties favour the higher one). `null` only when empty.
 */
fun pickDefault(
    sources: List<VideoSource>,
    prefer: AudioKind = AudioKind.SUB,
    preferQuality: String? = null,
): VideoSource? {
    if (sources.isEmpty()) return null
    val preferred = sortByQuality(sourcesForKind(sources, prefer))
    val pool = preferred.ifEmpty { sortByQuality(sources) }
    val want = resolutionPx(preferQuality)
    if (want != null) {
        var best: VideoSource? = null
        var bestDiff = 1 shl 30
        for (s in pool) {
            val px = resolutionPx(s.quality) ?: continue
            val d = abs(px - want)
            // Pool is sorted high->low, so strict < keeps the higher resolution on a tie.
            if (d < bestDiff) {
                bestDiff = d
                best = s
            }
        }
        if (best != null) return best
    }
    return pool.first()
}

/**
 * Gives late CloudStream links a short chance to include [preferredQuality]
 * before [pickDefault] chooses the initial stream.
 */
suspend fun waitForPreferredQuality(
    initial: List<VideoSource>,
    preferredQuality: String,
    preferredKind: AudioKind,
    poll: suspend () -> PolledSourcesResult,
    isStillCurrent: (() -> Boolean)? = null,
    maxWaitMs: Long = 2_000L,
    pollIntervalMs: Long = 250L,
    clockMs: () -> Long = { System.currentTimeMillis() },
): List<VideoSource> {
    if (initial.isEmpty() || preferredQuality == "auto" || maxWaitMs <= 0L) {
        return initial
    }
    val target = resolutionPx(preferredQuality)
    val collected = initial.toMutableList()
    val seen = initial.mapTo(HashSet()) { it.url }
    val startMs = clockMs()

    fun preferredQualityAvailable(): Boolean {
        if (preferredQuality == "highest") return false
        if (target == null) return true
        val inPreferredKind = if (preferredKind == AudioKind.UNKNOWN) {
            collected
        } else {
            sourcesForKind(collected, preferredKind)
        }
        if (preferredKind != AudioKind.UNKNOWN && inPreferredKind.isEmpty()) {
            return false
        }
        return inPreferredKind.any { resolutionPx(it.quality) == target }
    }

    while ((clockMs() - startMs) < maxWaitMs) {
        if (isStillCurrent != null && !isStillCurrent()) return collected
        if (preferredQualityAvailable()) return collected
        val remaining = maxWaitMs - (clockMs() - startMs)
        if (remaining <= 0L) break
        val result = try {
            withTimeoutOrNull(remaining) { poll() }
                ?: PolledSourcesResult(sources = emptyList(), done = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return collected
        }
        for (s in result.sources) {
            if (seen.add(s.url)) collected.add(s)
        }
        if (preferredQualityAvailable() || result.done) return collected
        val pause = maxWaitMs - (clockMs() - startMs)
        if (pause <= 0L) break
        delay(minOf(pollIntervalMs, pause))
    }
    return collected
}

/**
 * Awaits a lookup other callers may share. Failure counts as "no links" so the
 * caller resolves fresh instead of inheriting someone else's error.
 */
suspend fun awaitOrEmpty(lookup: suspend () -> List<VideoSource>): List<VideoSource> = try {
    lookup()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    emptyList()
}
