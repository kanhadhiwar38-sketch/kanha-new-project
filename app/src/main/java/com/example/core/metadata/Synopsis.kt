/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/synopsis.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

private val SYNOPSIS_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val SYNOPSIS_P_REGEX = Regex("</?p\\s*/?>", RegexOption.IGNORE_CASE)
private val SYNOPSIS_TAG_REGEX = Regex("<[^>]+>")
private val SYNOPSIS_SPOILER_REGEX = Regex("~\\||!~")
private val SYNOPSIS_MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

private val SYNOPSIS_ENTITIES: Map<String, String> = linkedMapOf(
    "&amp;" to "&",
    "&lt;" to "<",
    "&gt;" to ">",
    "&quot;" to "\"",
    "&#039;" to "'",
    "&apos;" to "'",
    "&nbsp;" to " ",
    "&mdash;" to "—",
    "&ndash;" to "–",
    "&hellip;" to "…",
)

/**
 * Turns a provider's synopsis into something a person can read.
 *
 * AniList's `description(asHtml:false)` can still include `<br>` tags alongside
 * real newlines, `__bold__` / `~!spoiler!~` markup, and HTML entities.
 * Paragraphs are preserved (unlike single-line card cleaners) so long synopses
 * remain readable.
 */
fun cleanSynopsis(raw: String?): String? {
    if (raw.isNullOrBlank()) return null

    var text = raw
        .replace("\r\n", "\n")
        // Tags first, and to a newline rather than a space: they ARE the
        // paragraph breaks in AniList's copy.
        .replace(SYNOPSIS_BR_REGEX, "\n")
        .replace(SYNOPSIS_P_REGEX, "\n\n")
        .replace(SYNOPSIS_TAG_REGEX, "")

    for ((entity, replacement) in SYNOPSIS_ENTITIES) {
        text = text.replace(entity, replacement)
    }

    text = text
        // AniList's own markup. The markers go, the words stay.
        .replace(SYNOPSIS_SPOILER_REGEX, "")
        .replace("__", "")
        // Trailing spaces on a line become a visible ragged edge once the
        // paragraph breaks are real.
        .split('\n')
        .joinToString("\n") { it.trimEnd() }
        // Three or more newlines is the <br><br>-plus-real-newlines case.
        .replace(SYNOPSIS_MULTI_NEWLINE_REGEX, "\n\n")
        .trim()

    return text.ifEmpty { null }
}
