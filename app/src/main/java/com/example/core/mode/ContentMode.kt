/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mode/content_mode.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mode

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.core.models.ProviderType

/**
 * Temporary bridge for `MangayomiContentType` until
 * `lib/core/mangayomi/mangayomi_source_id.dart` is migrated.
 */
enum class MangayomiContentKind {
    VIDEO,
    MANGA,
    NOVEL,
}

/**
 * Hook wired to `mangayomiContentTypeOf` in `com.example.core.mangayomi`.
 */
var mangayomiContentTypeResolver: (String) -> MangayomiContentKind? = { id ->
    com.example.core.mangayomi.mangayomiContentTypeOf(id)?.toContentKind()
}

/**
 * Exact Kotlin port of `ContentMode` from `lib/core/mode/content_mode.dart`.
 *
 * The app-wide content mode. `ANIME` is the default and covers the whole
 * video app (anime + movie sources); `MANGA` and `NOVEL` are reading modes.
 */
enum class ContentMode(
    val wireName: String,
    /**
     * "Streaming", not "Anime": this mode covers all video — anime, movies and
     * series — so the switcher/history read "Streaming" rather than the
     * narrower "Anime". The enum name stays `ANIME` / `"anime"`.
     */
    val label: String,
    val icon: ImageVector,
) {
    ANIME(
        wireName = "anime",
        label = "Streaming",
        icon = Icons.Rounded.PlayCircleOutline,
    ),
    MANGA(
        wireName = "manga",
        label = "Manga",
        icon = Icons.Outlined.AutoStories,
    ),
    NOVEL(
        wireName = "novel",
        label = "Novel",
        icon = Icons.Outlined.MenuBook,
    ),
    ;

    val isReading: Boolean
        get() = this != ANIME

    /**
     * Which provider types belong to this mode. Anime mode keeps both video
     * types so the mixed anime/movie source list is unchanged.
     */
    fun matchesProvider(t: ProviderType): Boolean = when (this) {
        ANIME -> t == ProviderType.ANIME || t == ProviderType.MOVIE
        MANGA -> t == ProviderType.MANGA
        NOVEL -> t == ProviderType.NOVEL
    }
}

fun sourceIdMatchesContentMode(sourceId: String, mode: ContentMode): Boolean {
    val mangayomiType = mangayomiContentTypeResolver(sourceId)
    if (mangayomiType != null) {
        return when (mode) {
            ContentMode.ANIME -> mangayomiType == MangayomiContentKind.VIDEO
            ContentMode.MANGA -> mangayomiType == MangayomiContentKind.MANGA
            ContentMode.NOVEL -> mangayomiType == MangayomiContentKind.NOVEL
        }
    }
    return when (mode) {
        ContentMode.ANIME -> !sourceId.startsWith("mihon:") && !sourceId.startsWith("lnr:")
        ContentMode.MANGA -> sourceId.startsWith("mihon:")
        ContentMode.NOVEL -> sourceId.startsWith("lnr:")
    }
}

/**
 * Filters a source map to the entries visible in [mode]. In anime mode this
 * is a no-op over an anime/movie-only source set — the hard requirement that
 * the anime-mode source list never changes.
 */
fun <T> filterSourcesForMode(
    sources: Map<String, T>,
    mode: ContentMode,
    typeOf: (T) -> ProviderType,
): Map<String, T> = sources.filterValues { mode.matchesProvider(typeOf(it)) }
