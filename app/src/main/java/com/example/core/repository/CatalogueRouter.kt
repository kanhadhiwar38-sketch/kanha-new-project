/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/repository/catalogue_router.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import android.util.Log
import com.example.core.logging.AppLogger
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.VideoSource

/**
 * Decides per call whether a catalogue request goes to sources or metadata:
 * - Anything that browses (`home`, `search`, `loadedSources`, …) follows the
 *   [enabled] toggle.
 * - Anything that names a title (`detail`, `episodes`, `sources`, …) follows
 *   the URL (`zm://` -> metadata, everything else -> source).
 *
 * One instance lives in the service locator; toggling never re-registers.
 */
class CatalogueRouter(
    private val source: CatalogueRepository,
    private val metadata: CatalogueRepository,
    private val enabled: () -> Boolean,
    private val isZmodeUrl: (String) -> Boolean = { it.startsWith("zm://") },
    private val zmodeSourceId: String = "zmode",
) : CatalogueRepository {

    private val browse: CatalogueRepository
        get() = if (enabled()) metadata else source

    private fun forUrl(url: String): CatalogueRepository =
        if (isZmodeUrl(url)) metadata else source

    override val sourceId: String
        get() = browse.sourceId

    override val loadedSources: List<LoadedSource>
        get() = browse.loadedSources

    override fun hasSource(sourceId: String): Boolean =
        if (sourceId == zmodeSourceId) enabled() else source.hasSource(sourceId)

    override fun displayName(sourceId: String): String =
        if (sourceId == zmodeSourceId) metadata.displayName(sourceId) else source.displayName(sourceId)

    override fun syncSearchCache() {
        source.syncSearchCache()
    }

    override suspend fun home(category: String, sourceId: String?): List<HomeSection> =
        browse.home(category = category, sourceId = sourceId)

    override suspend fun search(
        query: String,
        category: String,
        sourceId: String?,
    ): List<MediaItem> = browse.search(query, category = category, sourceId = sourceId)

    override suspend fun searchStatus(
        query: String,
        category: String,
        sourceId: String?,
        filtersJson: String?,
        cache: Boolean,
        page: Int,
    ): SearchStatusResult = browse.searchStatus(
        query = query,
        category = category,
        sourceId = sourceId,
        filtersJson = filtersJson,
        cache = cache,
        page = page,
    )

    override suspend fun detail(
        url: String,
        category: String,
        sourceId: String?,
        onPartial: ((MediaDetail) -> Unit)?,
        abandoned: (() -> Boolean)?,
    ): MediaDetail {
        val via = if (isZmodeUrl(url)) "metadata" else "source"
        AppLogger.instance.log("[detail] route $via url=$url sourceId=$sourceId")
        return forUrl(url).detail(
            url = url,
            category = category,
            sourceId = sourceId,
            onPartial = onPartial,
            abandoned = abandoned,
        )
    }

    override suspend fun clearHttpCache() {
        source.clearHttpCache()
    }

    override suspend fun episodes(
        url: String,
        category: String,
        sourceId: String?,
    ): List<Episode> = forUrl(url).episodes(url = url, category = category, sourceId = sourceId)

    override suspend fun sources(
        episodeUrl: String,
        sourceId: String?,
        fast: Boolean,
    ): List<VideoSource> {
        val via = if (isZmodeUrl(episodeUrl)) "metadata" else "source"
        Log.d(
            TAG,
            "[catalogue-router] sources · via=$via url=$episodeUrl sourceId=$sourceId fast=$fast",
        )
        return forUrl(episodeUrl).sources(
            episodeUrl = episodeUrl,
            sourceId = sourceId,
            fast = fast,
        )
    }

    override suspend fun polledSources(
        episodeUrl: String,
        sourceId: String?,
    ): PolledSourcesResult = forUrl(episodeUrl).polledSources(
        episodeUrl = episodeUrl,
        sourceId = sourceId,
    )

    private companion object {
        const val TAG = "CatalogueRouter"
    }
}
