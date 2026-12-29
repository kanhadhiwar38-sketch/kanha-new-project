/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/search_meta_filter_helpers.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import android.content.Context
import com.example.core.di.sl
import com.example.core.locale.AppStrings
import com.example.core.mode.ContentModeCubit
import com.example.core.playback.SearchScope
import com.example.core.ui.showAppToast
import com.example.core.zmode.MetaFilters
import com.example.core.zmode.MetaSort
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZModePrefs
import com.example.core.zmode.ZmodeIds
import com.example.core.zmode.browseKindFor

/** Hint text for the search field — scope- and mode-aware. */
fun searchHintForScope(l10n: AppStrings, scope: SearchScope): String {
    if (scope == SearchScope.SOURCES) return l10n.search2
    if (!sl.isRegistered<ContentModeCubit>()) {
        return l10n.searchAnime
    }
    return when (browseKindFor(sl<ContentModeCubit>().state, ZModePrefs.streamKind)) {
        ZKind.ANIME -> l10n.searchAnime
        ZKind.MOVIE, ZKind.TV -> l10n.searchMoviesTv
        ZKind.MANGA -> l10n.searchManga
        ZKind.NOVEL -> l10n.searchNovels
    }
}

/** How many metadata filters are non-default (for badge counts). */
fun metaFilterActiveCount(filters: MetaFilters): Int =
    (if (filters.genres.isNotEmpty()) 1 else 0) +
        (if (filters.year != null) 1 else 0) +
        (if (filters.season != null) 1 else 0) +
        (if (filters.format != null) 1 else 0) +
        (if (filters.status != null) 1 else 0) +
        (if (filters.minScore != null) 1 else 0) +
        (if (filters.sort != MetaSort.POPULARITY) 1 else 0)

/** Push metadata filters into [bloc] and re-run/browse. */
fun applyMetaFilters(bloc: SearchBloc, filters: MetaFilters) {
    bloc.add(
        SearchSourceFiltersApplied(
            ZmodeIds.SOURCE_ID,
            if (filters.isEmpty) "" else filters.toJson(),
        ),
    )
}

/**
 * The catalogue kind the filters apply to now (anime, movies, TV...), or
 * null before the content mode is set up.
 */
fun currentMetaFilterKind(): ZKind? {
    if (!sl.isRegistered<ContentModeCubit>()) return null
    return browseKindFor(sl<ContentModeCubit>().state, ZModePrefs.streamKind)
}

/**
 * Whether the metadata catalogue filter picker can open right now. When it
 * cannot because the saved provider has no filter support, shows the same
 * toast Dart's `pickMetaFilters` showed and returns false; the caller then
 * renders [MetaFilterSheet] itself (Compose has no `Future`-returning
 * sheet). [canFilter] lets a search run on another provider than the saved
 * one (TV search target) say whether its filters will apply.
 */
fun metaFiltersCanOpen(
    context: Context?,
    l10n: AppStrings,
    canFilter: Boolean? = null,
): Boolean {
    val kind = currentMetaFilterKind() ?: return false
    val supported = canFilter
        ?: sl.getOrNull<MetadataRepository>()?.supportsFilters
        ?: false
    if (!supported) {
        val needed = if (kind == ZKind.MOVIE || kind == ZKind.TV) "TMDB" else "AniList"
        showAppToast(context, l10n.filtersNeedProvider(needed))
        return false
    }
    return true
}
