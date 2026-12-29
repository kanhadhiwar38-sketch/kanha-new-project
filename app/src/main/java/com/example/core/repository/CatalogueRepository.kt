/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/repository/catalogue_repository.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.VideoSource

/**
 * Exact match for `SourceOutcome` in `lib/core/playback/source_health_store.dart`.
 */
enum class SourceOutcome {
    OK, // responded with results
    EMPTY, // responded with 0 results, no error -> still alive
    SLOW, // responded (with or without results) but over the slow threshold
    TIMEOUT, // the probe/search capped out
    BLOCKED, // a Cloudflare / WAF block
    ERROR, // any other thrown failure
}

/** Source display identity pair returned by [CatalogueRepository.loadedSources]. */
data class LoadedSource(
    val id: String,
    val name: String,
)

/** Result of [CatalogueRepository.searchStatus]. */
data class SearchStatusResult(
    val items: List<MediaItem>,
    val outcome: SourceOutcome,
)

/** Result of [CatalogueRepository.polledSources]. */
data class PolledSourcesResult(
    val sources: List<VideoSource>,
    val done: Boolean,
)

/**
 * What the catalogue screens (Home, Detail, Search) need from whatever is
 * feeding them. `SourceRepository` and `MetadataRepository` both satisfy this
 * contract.
 */
interface CatalogueRepository {
    val sourceId: String
    val loadedSources: List<LoadedSource>
    fun hasSource(sourceId: String): Boolean
    fun displayName(sourceId: String): String
    fun syncSearchCache()

    suspend fun home(
        category: String = "sub",
        sourceId: String? = null,
    ): List<HomeSection>

    suspend fun search(
        query: String,
        category: String = "sub",
        sourceId: String? = null,
    ): List<MediaItem>

    suspend fun searchStatus(
        query: String,
        category: String = "sub",
        sourceId: String? = null,
        filtersJson: String? = null,
        cache: Boolean = false,
        page: Int = 1,
    ): SearchStatusResult

    /**
     * [onPartial], when supplied, may be called ONCE with a usable but
     * incomplete detail before returning (metadata in, episode list pending).
     * [abandoned] lets callers cancel queued work after navigating away.
     */
    suspend fun detail(
        url: String,
        category: String = "sub",
        sourceId: String? = null,
        onPartial: ((MediaDetail) -> Unit)? = null,
        abandoned: (() -> Boolean)? = null,
    ): MediaDetail

    suspend fun clearHttpCache()

    suspend fun episodes(
        url: String,
        category: String = "sub",
        sourceId: String? = null,
    ): List<Episode>

    suspend fun sources(
        episodeUrl: String,
        sourceId: String? = null,
        fast: Boolean = false,
    ): List<VideoSource>

    suspend fun polledSources(
        episodeUrl: String,
        sourceId: String? = null,
    ): PolledSourcesResult
}
