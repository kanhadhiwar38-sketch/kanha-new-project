/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_encode_skew.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.content.Context
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

data class SubtitleSkew(
    val seconds: Double,
    val afterSeconds: Double,
)

data class VttOpeningGap(
    val beforeEnd: Double,
    val afterStart: Double,
)

private val VTT_PAIR_REGEX = Regex(
    """((?:\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3})""",
)

private const val DEFAULT_SUB_UA =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

/**
 * Refine a pack-marker skew using the VTT's real OP gap.
 */
fun refineSubtitleSkewWithVttGap(
    vttText: String,
    playingIntroEnd: Double,
    minAbs: Double = 5.0,
    maxAbs: Double = 45.0,
): SubtitleSkew? {
    val gap = vttOpeningGapSeconds(vttText) ?: return null
    val skew = playingIntroEnd - gap.afterStart
    if (abs(skew) < minAbs || abs(skew) > maxAbs) return null
    return SubtitleSkew(seconds = skew, afterSeconds = gap.afterStart)
}

/**
 * Fallback when the VTT cannot be inspected: `intro.end` delta between packs.
 */
fun subtitleSkewFromPackIntros(
    playingIntroEnd: Double?,
    vttPackIntroEnd: Double?,
    playingOutroStart: Double? = null,
    vttPackOutroStart: Double? = null,
    minAbs: Double = 5.0,
    maxAbs: Double = 45.0,
): SubtitleSkew? {
    var skew: Double? = null
    var after: Double? = null
    if (playingIntroEnd != null && vttPackIntroEnd != null) {
        skew = playingIntroEnd - vttPackIntroEnd
        after = vttPackIntroEnd
    } else if (playingOutroStart != null && vttPackOutroStart != null) {
        skew = playingOutroStart - vttPackOutroStart
        after = vttPackIntroEnd ?: 0.0
    }
    if (skew == null || abs(skew) < minAbs || abs(skew) > maxAbs) return null
    return SubtitleSkew(seconds = skew, afterSeconds = after ?: 0.0)
}

/**
 * Largest >= [minGap] silence in the first [window] seconds of a WebVTT file.
 */
fun vttOpeningGapSeconds(
    vtt: String,
    window: Double = 400.0,
    minGap: Double = 60.0,
): VttOpeningGap? {
    val starts = ArrayList<Double>()
    val ends = ArrayList<Double>()
    for (m in VTT_PAIR_REGEX.findAll(vtt)) {
        val a = parseVttTs(m.groupValues[1])
        val b = parseVttTs(m.groupValues[2])
        if (a == null || b == null || b <= a) continue
        if (a > window) break
        starts.add(a)
        ends.add(b)
    }
    if (starts.size < 4) return null
    var bestI = -1
    var bestGap = 0.0
    for (i in 1 until starts.size) {
        val gap = starts[i] - ends[i - 1]
        if (gap >= minGap && gap > bestGap) {
            bestGap = gap
            bestI = i
        }
    }
    if (bestI < 0) return null
    return VttOpeningGap(beforeEnd = ends[bestI - 1], afterStart = starts[bestI])
}

private fun parseVttTs(raw: String): Double? {
    val parts = raw.replace(',', '.').split(':')
    if (parts.isEmpty()) return null
    val last = parts.last().split('.')
    val sec = last[0].toDoubleOrNull() ?: return null
    val frac = if (last.size > 1) "0.${last[1]}".toDoubleOrNull() ?: 0.0 else 0.0
    return when (parts.size) {
        3 -> {
            val h = parts[0].toDoubleOrNull() ?: return null
            val m = parts[1].toDoubleOrNull() ?: return null
            h * 3600.0 + m * 60.0 + sec + frac
        }
        2 -> {
            val m = parts[0].toDoubleOrNull() ?: return null
            m * 60.0 + sec + frac
        }
        else -> sec + frac
    }
}

/**
 * Shift WebVTT/SRT cue timestamps by [skewSeconds] when cue start >= [afterSeconds].
 */
fun applySubtitleSkewToText(
    raw: String,
    skewSeconds: Double,
    afterSeconds: Double = 0.0,
): String {
    if (abs(skewSeconds) < 0.05) return raw
    return VTT_PAIR_REGEX.replace(raw) { m ->
        val a = parseVttTs(m.groupValues[1])
        val b = parseVttTs(m.groupValues[2])
        if (a == null || b == null || a < afterSeconds) return@replace m.value
        val comma = m.groupValues[1].contains(',')
        "${formatTs(a + skewSeconds, comma)} --> ${formatTs(b + skewSeconds, comma)}"
    }
}

private fun formatTs(rawT: Double, comma: Boolean): String {
    val t = if (rawT < 0.0) 0.0 else rawT
    val h = (t / 3600.0).toInt()
    val m = ((t % 3600.0) / 60.0).toInt()
    val s = t % 60.0
    val whole = floor(s).toInt()
    val ms = ((s - whole) * 1000.0).roundToInt().coerceIn(0, 999)
    val sep = if (comma) "," else "."
    val body = "${m.toString().padStart(2, '0')}:${whole.toString().padStart(2, '0')}$sep" +
        ms.toString().padStart(3, '0')
    return if (h > 0) "${h.toString().padStart(2, '0')}:$body" else "00:$body"
}

/**
 * Download provider softsubs, bake [VideoSource.subtitleSkewSeconds] into local
 * temp files under `cacheDir/zangetsu_sub_skew`, and clear the skew fields so
 * players do not double-apply.
 */
suspend fun materializeSkewedSubtitles(
    context: Context,
    src: VideoSource,
    client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
): VideoSource = withContext(Dispatchers.IO) {
    val baseSkew = src.subtitleSkewSeconds ?: 0.0
    if (abs(baseSkew) < 0.05 || src.subtitles.isEmpty()) return@withContext src
    val baseAfter = src.subtitleSkewAfterSeconds ?: 0.0
    val playingIntroEnd = baseAfter + baseSkew
    val dir = File(context.applicationContext.cacheDir, "zangetsu_sub_skew")
    if (!dir.exists()) dir.mkdirs()

    val out = ArrayList<Subtitle>(src.subtitles.size)
    for (i in src.subtitles.indices) {
        val s = src.subtitles[i]
        try {
            val reqBuilder = Request.Builder()
                .url(s.url)
                .header("User-Agent", DEFAULT_SUB_UA)
            src.headers?.forEach { (k, v) -> reqBuilder.header(k, v) }
            val text = client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
            if (text.isNullOrBlank()) {
                out.add(s)
                continue
            }
            var skew = baseSkew
            val gapOnly = refineSubtitleSkewWithVttGap(
                vttText = text,
                playingIntroEnd = playingIntroEnd,
            )
            if (gapOnly != null) {
                skew = (baseSkew + gapOnly.seconds) / 2.0
            }
            val skewed = applySubtitleSkewToText(
                raw = text,
                skewSeconds = skew,
                afterSeconds = baseAfter,
            )
            val ext = if (s.format == "srt" || s.url.lowercase(Locale.ROOT).contains(".srt")) {
                "srt"
            } else {
                "vtt"
            }
            val file = File(dir, "s${abs(src.url.hashCode())}_$i.$ext")
            file.writeText(skewed, Charsets.UTF_8)
            out.add(
                Subtitle(
                    url = file.absolutePath,
                    lang = s.lang,
                    label = s.label,
                    format = s.format ?: ext,
                    isDefault = s.isDefault,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            out.add(s)
        }
    }
    VideoSource(
        url = src.url,
        quality = src.quality,
        label = src.label,
        container = src.container,
        headers = src.headers,
        kind = src.kind,
        audioLang = src.audioLang,
        subtitles = out,
        proxyUrl = src.proxyUrl,
        drmKid = src.drmKid,
        drmKey = src.drmKey,
    )
}
