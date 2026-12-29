/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/home_layouts.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

/**
 * One way Home can be composed: a metadata provider paired with a browse kind.
 */
data class HomeLayout(
    val key: String,
    val provider: String,
    val kind: ZKind,
    val sectionTitles: List<String>,
) {
    val sectionIds: List<String>
        get() = sectionTitles.map { "section:$it" }
}

private val METADATA_KINDS = listOf(ZKind.ANIME, ZKind.MANGA, ZKind.NOVEL)

fun allHomeLayouts(): List<HomeLayout> = buildList {
    for (kind in METADATA_KINDS) {
        add(
            HomeLayout(
                key = ZModeUiHooks.layoutKeyFor("", true, kind, false, false),
                provider = "AniList",
                kind = kind,
                sectionTitles = AniListCatalogue.rowTitles(kind),
            ),
        )
        add(
            HomeLayout(
                key = ZModeUiHooks.layoutKeyFor("", true, kind, true, false),
                provider = "MyAnimeList",
                kind = kind,
                sectionTitles = MalCatalogue.rowTitles(kind),
            ),
        )
    }
    add(
        HomeLayout(
            key = ZModeUiHooks.layoutKeyFor("", true, ZKind.MOVIE, false, false),
            provider = "TMDB",
            kind = ZKind.MOVIE,
            sectionTitles = TmdbCatalogue.rowTitles(),
        ),
    )
    add(
        HomeLayout(
            key = ZModeUiHooks.layoutKeyFor("", true, ZKind.MOVIE, false, true),
            provider = "Simkl",
            kind = ZKind.MOVIE,
            sectionTitles = SimklCatalogue.rowTitles(),
        ),
    )
}

fun homeLayoutFor(key: String): HomeLayout? =
    allHomeLayouts().firstOrNull { it.key == key }

fun layoutTrackerName(layoutKey: String): String? =
    homeLayoutFor(layoutKey)?.provider
