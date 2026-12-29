/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mangayomi/mangayomi_source_id.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mangayomi

import com.example.core.mode.MangayomiContentKind
import java.io.File
import java.net.URI

/**
 * Content classification encoded in `mg:<repo>:<type>:<lang>:<id>` source keys.
 * Ordinal order MUST remain `MANGA (0), VIDEO (1), NOVEL (2)` to match upstream
 * `MangayomiContentType`.
 */
enum class MangayomiContentType {
    MANGA,
    VIDEO,
    NOVEL,
    ;

    fun toContentKind(): MangayomiContentKind = when (this) {
        MANGA -> MangayomiContentKind.MANGA
        VIDEO -> MangayomiContentKind.VIDEO
        NOVEL -> MangayomiContentKind.NOVEL
    }
}

/**
 * Parses `mg:<repoHash>:<typeOrdinal>:<langFlag>:<id>` into [MangayomiContentType],
 * or `null` when [sourceId] is not a valid Mangayomi key.
 */
fun mangayomiContentTypeOf(sourceId: String): MangayomiContentType? {
    val parts = sourceId.split(':')
    if (parts.size != 5 || parts[0] != "mg" || parts[1].isEmpty()) return null
    val type = parts[2].toIntOrNull()
    val language = parts[3].toIntOrNull()
    val id = parts[4].toLongOrNull()
    if (type == null || type < 0 || type >= MangayomiContentType.entries.size) {
        return null
    }
    if (language == null || language < 0 || language > 1 || id == null || id == 0L) {
        return null
    }
    return MangayomiContentType.entries[type]
}

// ── Mangayomi Bridge Domain Models (replaces Dart `zangetsu_source_bridge`) ──

enum class MStatus {
    ONGOING,
    COMPLETED,
    PUBLISHING_FINISHED,
    CANCELED,
    ON_HIATUS,
    UNKNOWN,
}

data class MTrack(
    val file: String? = null,
    val label: String? = null,
)

data class MChapter(
    val name: String? = null,
    val url: String? = null,
    val dateUpload: String? = null,
    val thumbnailUrl: String? = null,
    val isFiller: Boolean? = null,
    val scanlator: String? = null,
)

data class MManga(
    val name: String? = null,
    val link: String? = null,
    val imageUrl: String? = null,
    val description: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val genre: List<String>? = null,
    val status: MStatus? = null,
    val chapters: List<MChapter>? = null,
)

data class MPagedList(
    val list: List<MManga> = emptyList(),
    val hasNextPage: Boolean = false,
)

data class MPage(
    val url: String,
    val headers: Map<String, String>? = null,
)

data class MVideo(
    val url: String,
    val quality: String = "",
    val headers: Map<String, String>? = null,
    val subtitles: List<MTrack>? = null,
)

data class MangayomiSource(
    val key: String,
    val name: String,
    val language: String,
    val baseUrl: URI,
    val contentType: MangayomiContentType,
    val version: String = "",
    val iconUrl: URI? = null,
    val codeLanguage: String = "js",
    val isNsfw: Boolean = false,
    val hasCloudflare: Boolean = false,
    val sourceCodeUrl: String = "",
    val apiUrl: String = "",
    val appMinVerReq: String = "",
    val additionalParams: String = "",
)

data class InstalledMangayomiSource(
    val source: MangayomiSource,
    val codeFile: File,
)

/**
 * Per-source runtime worker executing Mangayomi JS/Dart-eval extension methods.
 */
interface MangayomiRuntimeWorker {
    suspend fun getPopular(page: Int): MPagedList
    suspend fun getLatestUpdates(page: Int): MPagedList
    suspend fun search(query: String, page: Int, filters: List<Any?>): MPagedList
    suspend fun getFilterList(): List<Any?>
    suspend fun getDetail(url: String): MManga
    suspend fun getVideoList(episodeUrl: String): List<MVideo>
    suspend fun getPageList(chapterUrl: String): List<MPage>
    suspend fun getHtmlContent(chapterName: String, chapterUrl: String): String
    suspend fun getSourcePreferences(): List<Any?>
    suspend fun dispose() {}
}

/**
 * Extension catalogue + local installation store for Mangayomi sources.
 */
interface MangayomiExtensionService {
    suspend fun repositories(): List<URI>
    suspend fun installed(): List<InstalledMangayomiSource>
    suspend fun addRepository(url: URI): List<MangayomiSource>
    suspend fun refreshRepository(url: URI): List<MangayomiSource>
    suspend fun removeRepository(url: URI)
    suspend fun install(source: MangayomiSource): InstalledMangayomiSource
    suspend fun uninstall(sourceId: String)
    suspend fun createWorker(
        source: MangayomiSource,
        code: String,
        preferences: Map<String, Any?>,
    ): MangayomiRuntimeWorker
    fun dispose() {}
}
