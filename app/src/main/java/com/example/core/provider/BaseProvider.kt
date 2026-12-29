/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/base_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderInfo
import com.example.core.models.VideoSource

/**
 * Kotlin mirror of the JS provider contract. Every JS provider in
 * `providers/<name>.js` exports:
 *   - getInfo()
 *   - popular(opts)
 *   - search(query, page, opts)
 *   - getDetail(url, opts)
 *   - getEpisodes(url, opts)
 *   - getVideoSources(episodeUrl)
 */
interface BaseProvider {
    val sourceId: String

    /**
     * Human-friendly label for the source picker / labelling. Falls back to
     * [sourceId] when a provider has no nicer name.
     */
    val displayName: String

    suspend fun getInfo(): ProviderInfo

    /**
     * CloudStream-style Home rows. Returns the provider's own named sections,
     * or `null` when the provider can't supply them (the repository then
     * synthesizes default rows from [popular]).
     */
    suspend fun getHome(category: String = "sub"): List<HomeSection>?

    /**
     * Returns the popular/trending feed. [category] is `"sub"` or `"dub"`.
     * [dateRange] is the trending window in days; [page] for pagination.
     */
    suspend fun popular(
        category: String = "sub",
        dateRange: Int = 7,
        page: Int = 1,
    ): List<MediaItem>

    /** [category] is an optional listing hint (e.g. `"sub"`, `"dub"`). */
    suspend fun search(
        query: String,
        page: Int,
        category: String = "",
    ): List<MediaItem>

    /** [category] is `"sub"` or `"dub"` — controls which episode list is fetched. */
    suspend fun getDetail(
        url: String,
        category: String = "sub",
    ): MediaDetail

    /** [category] is `"sub"` or `"dub"`. */
    suspend fun getEpisodes(
        url: String,
        category: String = "sub",
    ): List<Episode>

    /**
     * The video leaf — returns one or more playable [VideoSource]s for an
     * episode (the UI filters by kind/quality/lang).
     *
     * [fast] (playback only) asks the provider to return as soon as the first
     * playable link(s) are ready instead of waiting for every mirror.
     * Downloads leave it `false` to get all servers.
     */
    suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean = false,
    ): List<VideoSource>
}
