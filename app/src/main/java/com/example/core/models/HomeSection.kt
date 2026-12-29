/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/home_section.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Temporary bridge contract for `MediaItem` (migrated shortly in `media_item.dart`).
 * Will be replaced directly by `MediaItem` when `media_item.dart` lands.
 */
interface HomeSectionMediaItemRef

/**
 * Exact Kotlin port of `lib/core/models/home_section.dart`.
 *
 * One named row on the Home screen, CloudStream-style: the provider decides
 * what sections exist and what they are called (e.g. "Trending Now",
 * "Action & Adventure"), and the UI renders whatever it returns.
 */
data class HomeSection(
    val title: String,
    val items: List<MediaItem>,
    /**
     * Optional paging descriptor. When non-null the "See all" grid for this row
     * can fetch further pages (infinite scroll) via `SourceRepository.browseMore`.
     * Null means the row is NOT paginable.
     */
    val more: BrowseMore? = null,
    /**
     * True for JS provider rows that have no server-side paging descriptor.
     * See All reveals their already-loaded items in batches instead of dumping
     * the whole row at once.
     */
    val lazyFallback: Boolean = false,
)

/**
 * Describes how to fetch the NEXT page of a paginable [HomeSection], so the
 * "See all" browse grid can append more items as the user scrolls.
 *
 * Known [kind] endpoints:
 * - `ani_popular`   — Aniyomi popular feed
 * - `ani_latest`    — Aniyomi latest feed
 * - `mihon_popular` — Mihon manga popular feed
 * - `mihon_latest`  — Mihon manga latest feed
 * - `cs_mainpage`   — a CloudStream `mainPage` category
 */
data class BrowseMore(
    /** The provider that owns this row (e.g. `ani:<id>` or `cs:<name>`). */
    val sourceId: String,
    /** Which paging endpoint to call. */
    val kind: String,
    /**
     * For `cs_mainpage`: the packed mainPage category (`"<name> <data>"`).
     * Null for the Aniyomi/Mihon kinds, which need no extra identifier.
     */
    val categoryId: String? = null,
)
