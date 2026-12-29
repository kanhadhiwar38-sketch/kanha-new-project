/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/meta_filter_options.dart
 * (label helpers from lib/features/search/meta_filter_dialog_tv.dart)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import com.example.core.locale.AppStrings
import com.example.core.zmode.MetaFilters
import com.example.core.zmode.MetaFormat
import com.example.core.zmode.MetaSeason
import com.example.core.zmode.MetaSort
import com.example.core.zmode.MetaStatus
import com.example.core.zmode.ZKind
import com.example.core.zmode.metaGenresFor
import java.util.Calendar

/** Years offered in the Year filter, newest first. */
fun metaFilterYears(): List<Int> {
    val now = Calendar.getInstance().get(Calendar.YEAR)
    return (now downTo now - 24).toList()
}

/** Whether [kind] is a movie / TV catalogue (no seasons, two formats). */
fun metaKindIsVideo(kind: ZKind): Boolean = kind == ZKind.MOVIE || kind == ZKind.TV

/** Formats [kind]'s catalogue can filter by. */
fun metaFormatsFor(kind: ZKind): List<MetaFormat> {
    if (metaKindIsVideo(kind)) return listOf(MetaFormat.TV, MetaFormat.MOVIE)
    if (kind == ZKind.ANIME) {
        return listOf(
            MetaFormat.TV,
            MetaFormat.MOVIE,
            MetaFormat.OVA,
            MetaFormat.SPECIAL,
        )
    }
    return emptyList()
}

/** Minimum scores offered in the score filter. */
val META_FILTER_SCORES: List<Int> = listOf(50, 60, 70, 80, 90)

/** One choice inside a [MetaFilterGroup]. */
data class MetaFilterChoice(
    /** Choice [id] (enum name, year or genre) shown as [label]. */
    val id: String,
    /** Text shown for it. */
    val label: String,
    /** Whether it is picked now. */
    val on: Boolean,
) {
    /** Wire form for the phone remote. */
    fun toJson(): Map<String, Any?> = mapOf("id" to id, "label" to label, "on" to on)
}

/** One titled filter row (Genres, Sort, Format...). */
data class MetaFilterGroup(
    /** Stable key the phone sends back (`genres`, `sort`, `format`...). */
    val key: String,
    /** Row title. */
    val title: String,
    /** The choices in display order. */
    val choices: List<MetaFilterChoice>,
    /** True when several choices can be on together. */
    val multi: Boolean = false,
) {
    /** Wire form for the phone remote. */
    fun toJson(): Map<String, Any?> = mapOf(
        "key" to key,
        "title" to title,
        "multi" to multi,
        "choices" to choices.map { it.toJson() },
    )
}

/** Label for a sort order. */
fun metaSortLabel(l10n: AppStrings, s: MetaSort): String = when (s) {
    MetaSort.POPULARITY -> l10n.sortPopularity
    MetaSort.SCORE -> l10n.sortScore
    MetaSort.TRENDING -> l10n.sortTrending
    MetaSort.NEWEST -> l10n.sortNewest
    MetaSort.TITLE -> l10n.sortTitle
}

/** Label for an anime season. */
fun metaSeasonLabel(s: MetaSeason): String = when (s) {
    MetaSeason.WINTER -> "Winter"
    MetaSeason.SPRING -> "Spring"
    MetaSeason.SUMMER -> "Summer"
    MetaSeason.FALL -> "Fall"
}

/** Label for a format. */
fun metaFormatLabel(f: MetaFormat): String = when (f) {
    MetaFormat.TV -> "TV"
    MetaFormat.MOVIE -> "Movie"
    MetaFormat.OVA -> "OVA"
    MetaFormat.SPECIAL -> "Special"
    MetaFormat.MANGA -> "Manga"
    MetaFormat.NOVEL -> "Novel"
    MetaFormat.ONE_SHOT -> "One shot"
}

/** Label for a release status. */
fun metaStatusLabel(s: MetaStatus): String = when (s) {
    MetaStatus.RELEASING -> "Airing"
    MetaStatus.FINISHED -> "Finished"
    MetaStatus.NOT_YET_RELEASED -> "Upcoming"
    MetaStatus.CANCELLED -> "Cancelled"
}

/**
 * Every filter row for [kind] with what [f] has picked, in the same order
 * as the TV Filters & Genres page.
 */
fun metaFilterGroups(
    l10n: AppStrings,
    kind: ZKind,
    f: MetaFilters,
    showStatus: Boolean = true,
): List<MetaFilterGroup> {
    val formats = metaFormatsFor(kind)
    return buildList {
        add(
            MetaFilterGroup(
                "genres",
                l10n.genres,
                metaGenresFor(kind, adult = f.adult).map { g ->
                    MetaFilterChoice(g, g, on = g in f.genres)
                },
                multi = true,
            ),
        )
        add(
            MetaFilterGroup(
                "sort",
                l10n.sortBy,
                MetaSort.entries.map { s ->
                    MetaFilterChoice(s.wireName, metaSortLabel(l10n, s), on = f.sort == s)
                },
            ),
        )
        if (formats.isNotEmpty()) {
            add(
                MetaFilterGroup(
                    "format",
                    l10n.format,
                    formats.map { v ->
                        MetaFilterChoice(v.wireName, metaFormatLabel(v), on = f.format == v)
                    },
                ),
            )
        }
        if (showStatus) {
            add(
                MetaFilterGroup(
                    "status",
                    l10n.status,
                    MetaStatus.entries.map { v ->
                        MetaFilterChoice(v.wireName, metaStatusLabel(v), on = f.status == v)
                    },
                ),
            )
        }
        if (!metaKindIsVideo(kind)) {
            add(
                MetaFilterGroup(
                    "season",
                    l10n.season,
                    MetaSeason.entries.map { v ->
                        MetaFilterChoice(v.wireName, metaSeasonLabel(v), on = f.season == v)
                    },
                ),
            )
        }
        add(
            MetaFilterGroup(
                "year",
                l10n.year,
                metaFilterYears().map { y ->
                    MetaFilterChoice("$y", "$y", on = f.year == y)
                },
            ),
        )
        add(
            MetaFilterGroup(
                "score",
                l10n.minimumScore,
                META_FILTER_SCORES.map { s ->
                    MetaFilterChoice("$s", "$s+", on = f.minScore == s)
                },
            ),
        )
    }
}

/**
 * [f] with choice [id] of group [key] flipped, the way the TV page does
 * it: a genre toggles; any other choice turns on, or back to Any when it
 * was already on (sort stays on its pick). Null for an unknown key or id,
 * or a genre not in [genres] (the catalogue's list) when that is given.
 */
fun metaFilterToggled(
    f: MetaFilters,
    key: String,
    id: String,
    genres: List<String>? = null,
): MetaFilters? = when (key) {
    "genres" -> {
        if (genres != null && id !in genres && id !in f.genres) {
            null
        } else {
            val next = f.genres.toMutableList()
            if (id in next) next.remove(id) else next.add(id)
            f.copy(genres = next)
        }
    }
    "sort" -> {
        val v = MetaSort.entries.firstOrNull { it.wireName == id }
        if (v == null) null else f.copy(sort = v)
    }
    "format" -> {
        val v = MetaFormat.entries.firstOrNull { it.wireName == id }
        when {
            v == null -> null
            f.format == v -> f.copy(format = null)
            else -> f.copy(format = v)
        }
    }
    "status" -> {
        val v = MetaStatus.entries.firstOrNull { it.wireName == id }
        when {
            v == null -> null
            f.status == v -> f.copy(status = null)
            else -> f.copy(status = v)
        }
    }
    "season" -> {
        val v = MetaSeason.entries.firstOrNull { it.wireName == id }
        when {
            v == null -> null
            f.season == v -> f.copy(season = null)
            else -> f.copy(season = v)
        }
    }
    "year" -> {
        val v = id.toIntOrNull()
        when {
            v == null -> null
            f.year == v -> f.copy(year = null)
            else -> f.copy(year = v)
        }
    }
    "score" -> {
        val v = id.toIntOrNull()
        when {
            v == null -> null
            f.minScore == v -> f.copy(minScore = null)
            else -> f.copy(minScore = v)
        }
    }
    else -> null
}
