/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/debrid/torbox_stream_formatter.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.debrid

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.truncate

/** Bridge view over a Stremio stream object until `lib/core/stremio/` lands. */
interface TorboxStreamInfoRef {
    val name: String?
    val description: String?
    val fileName: String?
    val videoSize: Long?
}

/** Bridge view over `StremioLinkChoice` until `lib/core/stremio/` lands. */
interface TorboxStreamChoiceRef {
    val streamRef: TorboxStreamInfoRef
    val label: String
}

data class TorboxFormattedStream(
    val title: String? = null,
    val description: String? = null,
)

/**
 * Renders the AIOStreams field, transform, and conditional syntax supported
 * by the TorBox formatter. Values are inserted as text, never as templates.
 */
class TorboxStreamTemplateEngine {
    fun render(template: String, values: Map<String, Any?>): String =
        renderInternal(template, values, depth = 0)

    private fun renderInternal(
        text: String,
        values: Map<String, Any?>,
        depth: Int,
    ): String {
        if (depth >= 32) return text
        val out = StringBuilder()
        var cursor = 0
        while (cursor < text.length) {
            val start = text.indexOf('{', cursor)
            if (start < 0) {
                out.append(text.substring(cursor))
                break
            }
            out.append(text.substring(cursor, start))
            val end = outsideQuotes(text, start + 1)
                .firstOrNull { text[it] == '}' || text[it] == '{' }
            if (end == null || text[end] == '{') {
                out.append(text.substring(start))
                break
            }
            val expression = text.substring(start + 1, end)
            val branch = outsideQuotes(expression, 0, skipParentheses = true)
                .firstOrNull { expression[it] == '[' }
            val trimmedRight = expression.trimEnd()
            if (branch != null && trimmedRight.endsWith(']')) {
                val parts = splitOutside(
                    trimmedRight.substring(branch + 1, trimmedRight.length - 1),
                    "||",
                )
                val index = if (evaluateCondition(expression.substring(0, branch), values)) 0 else 1
                if (index < parts.size) {
                    out.append(renderInternal(unquote(parts[index]), values, depth + 1))
                }
            } else {
                val parts = splitOutside(expression, "::")
                var value = values[parts.first()]
                for (op in parts.drop(1)) {
                    value = applyTransform(value, op)
                }
                out.append(asText(value))
            }
            cursor = end + 1
        }
        return out.toString()
    }

    private fun evaluateCondition(
        expression: String,
        values: Map<String, Any?>,
    ): Boolean {
        val groups = ArrayList<MutableList<Boolean>>().apply { add(ArrayList()) }
        val tokens = splitOutside(expression, "::").filter { it.isNotEmpty() }
        var cursor = 0
        while (cursor < tokens.size) {
            val field = tokens[cursor++]
            if (field == "or") {
                groups.add(ArrayList())
                continue
            }
            if (field == "and") continue
            val value = values[field]
            var result: Boolean? = null
            while (cursor < tokens.size) {
                val op = tokens[cursor]
                val compareMatch = COMPARE_REGEX.find(op)
                when {
                    compareMatch != null -> {
                        result = compareValue(
                            value,
                            compareMatch.value,
                            unquote(op.substring(compareMatch.range.last + 1)),
                        )
                    }
                    op == "exists" -> result = exists(value)
                    op == "istrue" -> if (result == null) result = asBoolean(value) == true
                    op == "isfalse" -> result = if (result == null) asBoolean(value) == false else !result
                    else -> break
                }
                cursor++
            }
            groups.last().add(
                result ?: (asBoolean(value) ?: if (value is Number) value.toDouble() != 0.0 else exists(value)),
            )
        }
        return groups.any { group -> group.isNotEmpty() && group.all { it } }
    }

    private fun compareValue(value: Any?, op: String, target: String): Boolean {
        if (op == "=" || op == "~" || op == "~=") {
            val entries = if (value is Iterable<*>) value.toList() else listOf(value)
            val wanted = target.lowercase(Locale.ROOT)
            return entries.any { entry ->
                val candidate = asText(entry).trim().lowercase(Locale.ROOT)
                if (op == "=") candidate == wanted else wanted in candidate
            }
        }
        val left = asNumber(value)
        val right = asNumber(target)
        if (left == null || right == null) return false
        return when (op) {
            ">" -> left > right
            ">=" -> left >= right
            "<" -> left < right
            "<=" -> left <= right
            else -> false
        }
    }

    private fun applyTransform(value: Any?, op: String): Any? {
        when (op) {
            "title" -> return TITLE_WORD_REGEX.replace(asText(value).lowercase(Locale.ROOT)) { m ->
                "${m.groupValues[1]}${m.groupValues[2].uppercase(Locale.ROOT)}"
            }
            "lower" -> return asText(value).lowercase(Locale.ROOT)
            "upper" -> return asText(value).uppercase(Locale.ROOT)
            "bytes" -> return formatBytes(asNumber(value))
            "time" -> {
                val seconds = asNumber(value)?.toInt()
                if (seconds == null || seconds < 0) return ""
                return when {
                    seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
                    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
                    else -> "${seconds}s"
                }
            }
        }
        if (!op.endsWith(')')) return value
        if (op.startsWith("join(") && value is Iterable<*>) {
            val separator = if (op == "join()") {
                ", "
            } else {
                unquote(splitOutside(op.substring(5, op.length - 1), ",").first())
            }
            return value.map(::asText).filter { it.trim().isNotEmpty() }.joinToString(separator)
        }
        if (op.startsWith("replace(")) {
            val args = splitOutside(op.substring(8, op.length - 1), ",")
            if (args.size == 2) {
                val from = unquote(args.first())
                if (from.isNotEmpty()) {
                    return asText(value).replace(from, unquote(args.last()))
                }
            }
        }
        return value
    }

    private fun outsideQuotes(
        text: String,
        start: Int,
        skipParentheses: Boolean = false,
    ): Sequence<Int> = sequence {
        var quote: Char? = null
        var parentheses = 0
        var i = start
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') {
                    i++
                } else if (ch == quote) {
                    quote = null
                }
            } else if (ch == '"' || ch == '\'') {
                quote = ch
            } else if (skipParentheses && ch == '(') {
                parentheses++
            } else if (skipParentheses && ch == ')' && parentheses > 0) {
                parentheses--
            } else if (parentheses == 0) {
                yield(i)
            }
            i++
        }
    }

    private fun splitOutside(text: String, delimiter: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        for (index in outsideQuotes(text, 0, skipParentheses = true)) {
            if (index >= start && text.startsWith(delimiter, index)) {
                parts.add(text.substring(start, index).trim())
                start = index + delimiter.length
            }
        }
        parts.add(text.substring(start).trim())
        return parts
    }

    private fun unquote(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length < 2) return trimmed
        val quote = trimmed.first()
        if ((quote != '"' && quote != '\'') || !trimmed.endsWith(quote)) return trimmed
        return ESCAPES_REGEX.replace(trimmed.substring(1, trimmed.length - 1)) { m ->
            if (m.groupValues[1] == "n") "\n" else m.groupValues[1]
        }
    }

    private fun exists(value: Any?): Boolean = when (value) {
        null -> false
        is String -> value.trim().isNotEmpty()
        is Iterable<*> -> value.iterator().hasNext()
        else -> true
    }

    private fun asBoolean(value: Any?): Boolean? = when (asText(value).lowercase(Locale.ROOT)) {
        "true" -> true
        "false" -> false
        else -> null
    }

    private fun asNumber(value: Any?): Double? {
        val n = (value as? Number)?.toDouble() ?: asText(value).toDoubleOrNull()
        return if (n != null && n.isFinite()) n else null
    }

    private fun asText(value: Any?): String = when (value) {
        null -> ""
        is Iterable<*> -> value.map(::asText).filter { it.trim().isNotEmpty() }.joinToString(", ")
        else -> value.toString()
    }

    private fun formatBytes(value: Double?): String {
        if (value == null) return ""
        var size = value
        var unit = 0
        while (abs(size) >= 1024 && unit < BYTE_UNITS.lastIndex) {
            size /= 1024.0
            unit++
        }
        val rounded = if (unit == 0 || abs(size) >= 10) {
            truncate(size)
        } else {
            String.format(Locale.US, "%.1f", size).toDouble()
        }
        val formatted = if (rounded == truncate(rounded)) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
        return "$formatted ${BYTE_UNITS[unit]}"
    }

    companion object {
        private val COMPARE_REGEX = Regex("^(~=|>=|<=|=|~|>|<)")
        private val TITLE_WORD_REGEX = Regex("(^|\\s)(\\S)")
        private val ESCAPES_REGEX = Regex("\\\\([n\"'\\\\])")
        private val BYTE_UNITS = listOf("B", "KB", "MB", "GB", "TB")
    }
}

class TorboxStreamFormatter {
    fun formatChoice(
        choice: TorboxStreamChoiceRef,
        addonName: String,
        cached: Boolean,
        nameTemplate: String,
        descriptionTemplate: String,
    ): TorboxFormattedStream {
        if (nameTemplate.trim().isEmpty() && descriptionTemplate.trim().isEmpty()) {
            return TorboxFormattedStream(title = null, description = null)
        }
        val values = valuesFor(choice, addonName = addonName, cached = cached)
        return TorboxFormattedStream(
            title = renderTemplate(nameTemplate, values, singleLine = true),
            description = renderTemplate(descriptionTemplate, values),
        )
    }

    fun valuesFor(
        choice: TorboxStreamChoiceRef,
        addonName: String,
        cached: Boolean,
    ): Map<String, Any?> {
        val stream = choice.streamRef
        val description = stream.description?.trim() ?: ""
        val name = stream.name?.trim() ?: ""
        val filename = stream.fileName?.trim()
        val release = filename?.split(PATH_SPLIT_REGEX)?.last()
        val stem = release?.replaceFirst(VIDEO_EXT_REGEX, "")
        val facts = listOfNotNull(stem, name, description).joinToString("\n").replace('_', ' ')
        val releaseTitle = stem
            ?.split(TITLE_END_REGEX)
            ?.firstOrNull()
            ?.replace(DOT_UNDERSCORE_REGEX, " ")
            ?.trim()
        val detectedSize = SIZE_REGEX.find(facts)
        val amount = detectedSize?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
        val sizeInBytes = amount?.times(
            when (detectedSize?.groupValues?.getOrNull(2)?.lowercase(Locale.ROOT)) {
                "tb", "tib" -> 1099511627776L
                "gb", "gib" -> 1073741824L
                "mb", "mib" -> 1048576L
                else -> 1024L
            },
        )
        val resolution = lookup(facts, RESOLUTIONS)
        val quality = lookup(facts, QUALITIES)
        val languages = LinkedHashSet<String>().apply {
            LANGUAGES_LABEL_REGEX.find(description)?.groupValues?.getOrNull(1)
                ?.split(LANG_SPLIT_REGEX)
                ?.forEach(::add)
            addAll(tags(facts, LANGUAGE_TAGS))
            removeAll { it.trim().isEmpty() }
        }
        return linkedMapOf(
            "stream.title" to if (!releaseTitle.isNullOrEmpty()) releaseTitle else name.ifEmpty { choice.label },
            "stream.year" to YEAR_REGEX.find(stem ?: facts)?.value?.toIntOrNull(),
            "stream.resolution" to resolution,
            "stream.quality" to quality,
            "stream.visualTags" to tags(facts, VISUAL),
            "stream.encode" to lookup(facts, ENCODES),
            "stream.audioTags" to tags(facts, AUDIO),
            "stream.audioChannels" to tags(facts, CHANNELS),
            "stream.languages" to languages.toList(),
            "stream.size" to if ((stream.videoSize ?: 0L) > 0L) {
                stream.videoSize
            } else if (sizeInBytes != null && sizeInBytes.isFinite()) {
                sizeInBytes.roundToLong()
            } else {
                null
            },
            "stream.releaseGroup" to (
                GROUP_LABEL_REGEX.find(description)?.groupValues?.getOrNull(1)?.trim()
                    ?: GROUP_SUFFIX_REGEX.find(stem ?: "")?.groupValues?.getOrNull(1)
                ),
            "stream.indexer" to INDEXER_REGEX.find(description)?.groupValues?.getOrNull(1)?.trim(),
            "stream.filename" to release,
            "stream.type" to if (cached) "Debrid" else "p2p",
            "service.cached" to cached,
            "service.shortName" to "TB",
            "service.name" to "TorBox",
            "addon.name" to addonName,
        )
    }

    companion object {
        private val engine = TorboxStreamTemplateEngine()
        const val DEFAULT_NAME_TEMPLATE = ""
        const val COMPACT_NAME_TEMPLATE =
            "{stream.resolution::exists[\"{stream.resolution} \"||\"\"]}{service.shortName} Instant"
        const val DETAILED_DESCRIPTION_TEMPLATE =
            "{stream.quality}{stream.visualTags::join(' | ')}{stream.encode}{stream.audioTags::join(' | ')} {stream.audioChannels::join(' | ')}{stream.size::bytes}{stream.releaseGroup}{stream.indexer}{stream.filename}"

        val samplePreviewValues: Map<String, Any?> = linkedMapOf(
            "stream.title" to "Example Film",
            "stream.year" to 2024,
            "stream.resolution" to "2160p",
            "stream.quality" to "BluRay REMUX",
            "stream.visualTags" to listOf("DV", "HDR10+", "10bit"),
            "stream.encode" to "HEVC",
            "stream.audioTags" to listOf("Atmos", "TrueHD"),
            "stream.audioChannels" to listOf("7.1"),
            "stream.languages" to listOf("English"),
            "stream.size" to 64L * 1024L * 1024L * 1024L,
            "stream.releaseGroup" to "EXAMPLE",
            "stream.indexer" to "Example Indexer",
            "stream.filename" to "Example.Film.2024.2160p.BluRay.REMUX.DV.HEVC-EXAMPLE.mkv",
            "stream.type" to "Debrid",
            "service.cached" to true,
            "service.shortName" to "TB",
            "service.name" to "TorBox",
            "addon.name" to "Example Addon",
        )

        fun renderTemplate(
            template: String,
            values: Map<String, Any?>,
            singleLine: Boolean = false,
        ): String? {
            if (template.trim().isEmpty()) return null
            val rendered = engine.render(template, values)
            val text = if (singleLine) {
                MULTI_WS_REGEX.replace(rendered, " ").trim()
            } else {
                rendered.split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
            }
            return text.ifEmpty { null }
        }

        private fun ci(pattern: String): Regex = Regex(pattern, RegexOption.IGNORE_CASE)

        private val PATH_SPLIT_REGEX = Regex("[/\\\\]")
        private val DOT_UNDERSCORE_REGEX = Regex("[._]+")
        private val LANG_SPLIT_REGEX = Regex("\\s*[,/|]\\s*")
        private val MULTI_WS_REGEX = Regex("\\s+")
        private val VIDEO_EXT_REGEX = ci("\\.(mkv|mp4|m4v|webm|mov|avi|ts|m2ts)$")
        private val YEAR_REGEX = ci("\\b(?:19|20)\\d{2}\\b")
        private val TITLE_END_REGEX = ci(
            "(?:[ ._-]+|\\s*\\()(?:19\\d{2}|20\\d{2}|[sS]\\d{2}[eE]\\d{2}|2160p|4k|1080p|720p)\\b",
        )
        private val SIZE_REGEX = ci("\\b(\\d+(?:[.,]\\d+)?)\\s*(tib|tb|gib|gb|mib|mb|kib|kb)\\b")
        private val GROUP_SUFFIX_REGEX = ci("-([a-z0-9][a-z0-9._]*)$")
        private val GROUP_LABEL_REGEX = ci("(?:^|\\n)\\s*(?:release group|group)\\s*:\\s*([^\\n]+)")
        private val INDEXER_REGEX = ci("(?:^|\\n)\\s*(?:indexer|tracker)\\s*:\\s*([^\\n]+)")
        private val LANGUAGES_LABEL_REGEX = ci("(?:^|\\n)\\s*(?:audio languages?|languages?)\\s*:\\s*([^\\n]+)")

        private val RESOLUTIONS = linkedMapOf(
            "2160p" to ci("\\b(?:2160p|4k)\\b"),
            "1080p" to ci("\\b1080p\\b"),
            "720p" to ci("\\b720p\\b"),
        )
        private val QUALITIES = linkedMapOf(
            "BluRay REMUX" to ci("\\bremux\\b"),
            "WEB-DL" to ci("\\bweb[ .-]*dl\\b"),
            "BluRay" to ci("\\b(?:blu[ .-]*ray|bdrip)\\b"),
            "WEBRip" to ci("\\bweb[ .-]*rip\\b"),
        )
        private val VISUAL = linkedMapOf(
            "DV" to ci("\\b(?:dv|dovi|dolby[ .-]*vision)\\b"),
            "HDR10+" to ci("\\bhdr10\\+|\\bhdr10[ .-]*plus\\b"),
            "HDR" to ci("\\bhdr(?:10(?!\\+|[ .-]*plus\\b))?\\b"),
            "10bit" to ci("\\b(?:10[ .-]*bit|hi10p)\\b"),
        )
        private val ENCODES = linkedMapOf(
            "HEVC" to ci("\\b(?:hevc|[xh][ .-]?265)\\b"),
            "AVC" to ci("\\b(?:avc|[xh][ .-]?264)\\b"),
            "AV1" to ci("\\bav1\\b"),
        )
        private val AUDIO = linkedMapOf(
            "Atmos" to ci("\\batmos\\b"),
            "TrueHD" to ci("\\btrue[ .-]*hd\\b"),
            "DTS-HD MA" to ci("\\bdts[ .-]*hd[ .-]*ma\\b"),
            "DDP" to ci("\\b(?:ddp|dd\\+|e[ .-]*ac[ .-]*3)(?=\\b|[^a-z0-9]|$)"),
            "AAC" to ci("\\baac(?:2(?=\\.0))?\\b"),
            "FLAC" to ci("\\bflac\\b"),
        )
        private val CHANNELS = linkedMapOf(
            "7.1" to ci("(?<!\\d)7[ .]1(?!\\d)"),
            "5.1" to ci("(?<!\\d)5[ .]1(?!\\d)"),
            "2.0" to ci("(?<!\\d)2[ .]0(?!\\d)"),
        )
        private val LANGUAGE_TAGS = listOf(
            "English",
            "Japanese",
            "Spanish",
            "French",
            "German",
            "Italian",
            "Portuguese",
            "Arabic",
            "Hindi",
            "Chinese",
            "Korean",
            "Turkish",
            "Indonesian",
            "Russian",
        ).associateWith { ci("\\b$it\\b") }

        private fun tags(text: String, patterns: Map<String, Regex>): List<String> =
            patterns.entries.filter { it.value.containsMatchIn(text) }.map { it.key }

        private fun lookup(text: String, patterns: Map<String, Regex>): String? =
            patterns.entries.firstOrNull { it.value.containsMatchIn(text) }?.key
    }
}
