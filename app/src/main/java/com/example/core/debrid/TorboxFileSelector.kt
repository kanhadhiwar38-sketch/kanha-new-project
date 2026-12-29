/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/debrid/torbox_file_selector.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.debrid

import java.util.Locale

private val VIDEO_EXT_REGEX = Regex(
    "\\.(mkv|mp4|m4v|webm|mov|avi|ts|m2ts)$",
    RegexOption.IGNORE_CASE,
)
private val BONUS_REGEX = Regex(
    "(?:^|[^a-z0-9])(?:samples?|trailers?|extras?)(?:[^a-z0-9]|$)",
    RegexOption.IGNORE_CASE,
)
private val PATH_SPLIT_REGEX = Regex("[/\\\\]")
private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\u0080-\\uffff]+")
private val AND_WORD_REGEX = Regex("\\band\\b")
private val SEASON_EPISODE_REGEX = Regex(
    "(?:^|[^a-z0-9])(?:s(\\d+)\\s*e(\\d+)|(\\d+)x(\\d+))(?!\\d)",
    RegexOption.IGNORE_CASE,
)

private fun basename(path: String): String = path.split(PATH_SPLIT_REGEX).last()

private fun normalizedName(path: String): String =
    basename(path)
        .lowercase(Locale.ROOT)
        .replace(VIDEO_EXT_REGEX, "")
        .replace(AND_WORD_REGEX, "")
        .replace(NON_ALNUM_REGEX, "")

private fun matchesEpisode(name: String, season: Int?, episode: Int): Boolean {
    val matches = SEASON_EPISODE_REGEX.findAll(name).toList()
    if (matches.isNotEmpty()) {
        return matches.any { match ->
            val s = (match.groups[1]?.value ?: match.groups[3]?.value)!!.toInt()
            val e = (match.groups[2]?.value ?: match.groups[4]?.value)!!.toInt()
            (season == null || s == season) && e == episode
        }
    }
    if (season != null && season > 1) return false
    val number = "0*$episode"
    val epRegex = Regex(
        "(?:^|[^a-z0-9])(?:ep(?:isode)?[ ._-]*|e[ ._-]*)$number(?:v[0-9]+)?(?![a-z0-9])" +
            "|(?:^|[ ._\\[-])$number(?:v[0-9]+)?(?=\\s*\\[|[ ._\\])]|$)",
        RegexOption.IGNORE_CASE,
    )
    return epRegex.containsMatchIn(name)
}

fun selectTorboxFile(
    files: List<TorboxFile>,
    fileIndex: Int? = null,
    filenameHint: String? = null,
    season: Int? = null,
    episode: Int? = null,
): TorboxFile? {
    val videos = files.filter { file ->
        file.id >= 0 && (
            VIDEO_EXT_REGEX.containsMatchIn(file.name) ||
                VIDEO_EXT_REGEX.containsMatchIn(file.shortName ?: "")
            )
    }
    if (videos.isEmpty()) return null

    val main = videos.filter { file ->
        !BONUS_REGEX.containsMatchIn(file.name) &&
            !BONUS_REGEX.containsMatchIn(file.shortName ?: "")
    }
    val candidates = main.ifEmpty { videos }

    if (fileIndex != null && fileIndex >= 0 && fileIndex < files.size) {
        val indexed = files[fileIndex]
        if (indexed in candidates) return indexed
    }

    fun names(file: TorboxFile): List<String> = buildList(2) {
        add(basename(file.name))
        if (file.shortName != null) add(basename(file.shortName))
    }

    if (!filenameHint.isNullOrBlank()) {
        val exact = basename(filenameHint.trim()).lowercase(Locale.ROOT)
        for (file in candidates) {
            if (names(file).any { it.lowercase(Locale.ROOT) == exact }) return file
        }
        val normalized = normalizedName(exact)
        if (normalized.isNotEmpty()) {
            for (file in candidates) {
                if (names(file).any { normalizedName(it) == normalized }) return file
            }
        }
    }

    if (episode != null && episode >= 0) {
        val matching = candidates.filter { file ->
            names(file).any { matchesEpisode(it, season, episode) }
        }
        if (matching.isNotEmpty()) {
            return matching.reduce { a, b -> if (a.size >= b.size) a else b }
        }
    }

    return candidates.reduce { a, b -> if (a.size >= b.size) a else b }
}
