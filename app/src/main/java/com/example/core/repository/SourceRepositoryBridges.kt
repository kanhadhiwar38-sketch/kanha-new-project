/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Bridge contracts for: lib/core/repository/source_repository.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import com.example.core.aniyomi.AniyomiSourceInfo
import com.example.core.mangayomi.MangayomiSource
import com.example.core.mihon.MihonSourceInfo
import com.example.core.models.ChapterText
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.PageImage
import com.example.core.models.VideoSource
import com.example.core.state.ActiveSourceCubit
import java.io.File

/**
 * Clean bridge contracts connecting [SourceRepository] to provider ecosystems,
 * extension managers, prefs, and download stores that have not yet been
 * migrated. Replaced directly as each target folder lands.
 */

interface BaseProviderBridge {
    val sourceId: String
    val displayName: String

    suspend fun getHome(category: String = "sub"): List<HomeSection>? = null

    suspend fun popular(
        category: String = "sub",
        dateRange: Int = 7,
        page: Int = 1,
    ): List<MediaItem> = emptyList()

    suspend fun search(
        query: String,
        page: Int = 1,
        category: String = "sub",
    ): List<MediaItem> = emptyList()

    suspend fun getDetail(
        url: String,
        category: String = "sub",
    ): MediaDetail

    suspend fun getEpisodes(
        url: String,
        category: String = "sub",
    ): List<Episode>

    suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean = false,
    ): List<VideoSource> = emptyList()
}

/**
 * Deliberately separate from [BaseProviderBridge], mirroring upstream
 * `ReadingProvider` (Task 3) so non-reading ecosystems fail explicitly.
 */
interface ReadingProviderBridge {
    suspend fun getPages(chapterUrl: String): List<PageImage>
    suspend fun getText(chapterUrl: String): ChapterText
}

interface JsProviderBridge : BaseProviderBridge {
    suspend fun getHomePage(rowId: String, page: Int): List<MediaItem> = emptyList()

    suspend fun getDetail(
        url: String,
        category: String = "sub",
        abandoned: (() -> Boolean)? = null,
    ): MediaDetail = getDetail(url, category)
}

data class CloudStreamSearchResult(
    val items: List<MediaItem>,
    val error: String? = null,
)

interface CloudStreamProviderBridge : BaseProviderBridge {
    val mainUrl: String
    val hostKey: String

    suspend fun browseMainPage(categoryId: String, page: Int): List<MediaItem> = emptyList()

    suspend fun searchWithStatus(query: String): CloudStreamSearchResult

    suspend fun pollVideoSources(episodeUrl: String): PolledSourcesResult =
        PolledSourcesResult(sources = emptyList(), done = true)
}

interface AniyomiProviderBridge : BaseProviderBridge {
    val info: AniyomiSourceInfo

    suspend fun latest(page: Int = 1): List<MediaItem> = emptyList()

    suspend fun search(
        query: String,
        page: Int = 1,
        category: String = "sub",
        filtersJson: String? = null,
    ): List<MediaItem> = search(query, page, category)

    suspend fun getFilters(): List<Any> = emptyList()
}

interface MihonProviderBridge : BaseProviderBridge, ReadingProviderBridge {
    val info: MihonSourceInfo

    suspend fun latest(page: Int = 1): List<MediaItem> = emptyList()

    suspend fun search(
        query: String,
        page: Int = 1,
        category: String = "sub",
        filtersJson: String? = null,
    ): List<MediaItem> = search(query, page, category)

    suspend fun getFilters(): List<Any> = emptyList()
}

data class LnReaderSourceMeta(
    val id: String,
    val name: String,
)

interface LnReaderProviderBridge : BaseProviderBridge, ReadingProviderBridge {
    val site: String
}

interface MangayomiProviderBridge : BaseProviderBridge, ReadingProviderBridge {
    val source: MangayomiSource

    suspend fun latest(page: Int = 1): List<MediaItem> = emptyList()

    suspend fun search(
        query: String,
        page: Int = 1,
        category: String = "sub",
        filtersJson: String? = null,
    ): List<MediaItem> = search(query, page, category)

    suspend fun getFilters(): List<Map<String, Any?>> = emptyList()
}

interface StremioProviderBridge : BaseProviderBridge {
    suspend fun catalogPage(
        installationId: String,
        type: String,
        catalogId: String,
        page: Int,
    ): List<MediaItem> = emptyList()
}

interface NuvioProviderBridge {
    val displayName: String
    fun forSource(sourceId: String): BaseProviderBridge?
}

interface ProviderManagerBridge {
    val all: List<BaseProviderBridge>
    fun get(sourceId: String): BaseProviderBridge?
}

interface CloudStreamManagerBridge {
    val enabled: List<BaseProviderBridge>
    fun get(sourceId: String): BaseProviderBridge?
    fun resolveCompatible(sourceId: String): BaseProviderBridge? = get(sourceId)
}

interface AniyomiManagerBridge {
    val all: List<BaseProviderBridge>
    fun get(sourceId: String): BaseProviderBridge?
}

interface MihonManagerBridge {
    val all: List<MihonProviderBridge>
    fun get(sourceId: String): MihonProviderBridge?

    companion object {
        val Empty: MihonManagerBridge = object : MihonManagerBridge {
            override val all: List<MihonProviderBridge> = emptyList()
            override fun get(sourceId: String): MihonProviderBridge? = null
        }
    }
}

interface LnReaderManagerBridge {
    val installedSources: List<LnReaderSourceMeta>
    fun get(sourceId: String): LnReaderProviderBridge?
}

interface MangayomiManagerBridge {
    val all: List<MangayomiProviderBridge>
    val revision: Int
    fun get(sourceId: String): MangayomiProviderBridge?
}

interface StremioManagerBridge {
    val enabled: List<Any>
    val revision: Int
}

interface NuvioManagerBridge {
    val hasEnabledScrapers: Boolean
    val revision: Int
    fun targetName(sourceId: String): String?
    fun hasTarget(sourceId: String): Boolean
}

data class ProviderRegistryEntry(
    val name: String,
    val displayName: String,
    val enabled: Boolean,
)

interface ProviderRegistryBridge {
    val revision: Int
    fun getAll(): List<ProviderRegistryEntry>
    fun entryFor(sourceId: String): ProviderRegistryEntry?
    suspend fun ensureRuntimeLoaded(sourceId: String): Boolean
}

interface SourceRepoPlaybackPrefs {
    val showNsfwAniyomi: Boolean
    val nsfwSources: Boolean
}

enum class ChapterDownloadStatusBridge {
    QUEUED,
    DOWNLOADING,
    DONE,
    FAILED,
}

data class ChapterDownloadRecord(
    val id: String,
    val status: ChapterDownloadStatusBridge,
    val textPath: String? = null,
)

interface ChapterDownloadStoreBridge {
    fun get(id: String): ChapterDownloadRecord?
    suspend fun localPages(record: ChapterDownloadRecord): List<String>
    suspend fun localText(record: ChapterDownloadRecord): String?
    suspend fun dirFor(record: ChapterDownloadRecord): File
}

/**
 * Hooks for standalone top-level helpers from folders not yet migrated.
 * Wire each directly as `nuvio/`, `stremio/`, `aniyomi/`, `provider/`,
 * `mihon/`, and `download/` land.
 */
object SourceRepositoryHooks {
    var stremioSourceId: String = "stremio"
    var nuvioSourceId: String = "nuvio"

    var isNuvioId: (String) -> Boolean = { id -> ActiveSourceCubit.nuvioIdMatcher(id) }

    var aniyomiNsfwVisible: (provider: BaseProviderBridge, showNsfwAniyomi: Boolean) -> Boolean =
        { provider, showNsfw ->
            if (provider is AniyomiProviderBridge) {
                !provider.info.isNsfw || showNsfw
            } else {
                true
            }
        }

    var cfSolveUrlFor: (String) -> String? = { com.example.core.provider.CfSolveNeeded.urlFor(it) }

    var csPluginLiveMainUrl: suspend (String) -> String? =
        { com.example.core.provider.csPluginLiveMainUrl(it) }

    var clearMihonHttpCache: suspend () -> Unit = { com.example.core.mihon.clearMihonHttpCache() }

    var chapterDownloadIdFor: (sourceId: String, chapterUrl: String) -> String =
        { sourceId, chapterUrl -> "$sourceId|$chapterUrl" }
}
