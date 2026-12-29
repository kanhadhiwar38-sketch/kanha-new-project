/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_translate_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.util.Log
import com.example.core.translation.PlainTextTranslationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "SubtitleTranslate"

/**
 * Translates an SRT/WebVTT subtitle file into a target language using Google's
 * keyless translate endpoint via [PlainTextTranslationService]. Deduplicates
 * unique lines, caches across calls, and runs with bounded concurrency (6).
 * Best-effort per line so playback never loses subtitles.
 */
class SubtitleTranslateService(
    private val translationService: PlainTextTranslationService = PlainTextTranslationService(),
) {
    private val cache = ConcurrentHashMap<String, String>()

    /**
     * Translate SRT/VTT [content] to [targetIso] (ISO-639-1, e.g. `"es"`).
     * Reports `0..1` progress. Throws [IllegalArgumentException] if no cues exist.
     */
    suspend fun translate(
        content: String,
        targetIso: String,
        onProgress: ((Double) -> Unit)? = null,
    ): String {
        val cues = parse(content)
        if (cues.isEmpty()) {
            throw IllegalArgumentException("No SRT/VTT cues found to translate")
        }
        val unique = ArrayList<String>()
        val seen = HashSet<String>()
        for (c in cues) {
            if (seen.add(c.text)) unique.add(c.text)
        }
        val result = ConcurrentHashMap<String, String>()
        val done = AtomicInteger(0)
        val next = AtomicInteger(0)

        coroutineScope {
            List(CONCURRENCY) {
                async {
                    while (true) {
                        val idx = next.getAndIncrement()
                        if (idx >= unique.size) break
                        val text = unique[idx]
                        result[text] = translateLine(text, targetIso)
                        val count = done.incrementAndGet()
                        onProgress?.invoke(count.toDouble() / unique.size.toDouble())
                    }
                }
            }.awaitAll()
        }

        return buildString {
            for (i in cues.indices) {
                val c = cues[i]
                appendLine(i + 1)
                appendLine("${c.start} --> ${c.end}")
                appendLine(result[c.text] ?: c.text)
                appendLine()
            }
        }
    }

    private suspend fun translateLine(text: String, tl: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return text
        val key = "$tl $trimmed"
        cache[key]?.let { return it }
        return try {
            val translated = translationService.translate(
                text = trimmed,
                sourceLanguage = "auto",
                targetLanguage = tl,
            )
            cache[key] = translated
            translated
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            Log.w(TAG, "[translate] unparseable response for \"$tl\" — blocked?")
            text
        } catch (_: Throwable) {
            text
        }
    }

    private fun parse(content: String): List<Cue> {
        val lines = content
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split('\n')
        val cues = ArrayList<Cue>()
        var i = 0
        while (i < lines.size) {
            val m = TS_PAIR_REGEX.find(lines[i])
            if (m == null) {
                i++
                continue
            }
            val start = normTs(m.groupValues[1])
            val end = normTs(m.groupValues[2])
            i++
            val buf = ArrayList<String>()
            while (i < lines.size && lines[i].trim().isNotEmpty()) {
                buf.add(lines[i])
                i++
            }
            val clean = buf.joinToString("\n")
                .replace(ASS_TAG_REGEX, "")
                .replace(HTML_TAG_REGEX, "")
                .trim()
            if (clean.isNotEmpty()) cues.add(Cue(start, end, clean))
        }
        return cues
    }

    private fun normTs(ts: String): String {
        val t = ts.trim().replace('.', ',')
        val parts = t.split(',')
        var hms = parts[0]
        var ms = if (parts.size > 1) parts[1] else "000"
        if (hms.split(':').size == 2) hms = "00:$hms"
        ms = ms.padEnd(3, '0').substring(0, 3)
        return "$hms,$ms"
    }

    private data class Cue(
        val start: String,
        val end: String,
        val text: String,
    )

    companion object {
        private const val CONCURRENCY = 6
        private val HTML_TAG_REGEX = Regex("<[^>]*>")
        private val ASS_TAG_REGEX = Regex("""\{[^}]*\}""")
        private val TS_PAIR_REGEX = Regex(
            """(\d{1,2}:\d{2}:\d{2}[.,]\d{1,3}|\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*""" +
                """(\d{1,2}:\d{2}:\d{2}[.,]\d{1,3}|\d{1,2}:\d{2}[.,]\d{1,3})""",
        )

        val instance: SubtitleTranslateService by lazy { SubtitleTranslateService() }

        /** Exposed for tests verifying response parsing parity. */
        fun parseTranslatedBody(body: String?): String? =
            PlainTextTranslationService.parseTranslatedBody(body)
    }
}
