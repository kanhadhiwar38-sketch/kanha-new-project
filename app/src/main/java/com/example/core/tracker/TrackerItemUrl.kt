/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/tracker_item_url.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.playback.MyListHooks
import com.example.core.playback.MyListTrackerIds

/** Mirror of `ZKind` until `lib/core/zmode/zmode_ids.dart` lands. */
enum class TrackerZKind(val wireName: String) {
    ANIME("anime"),
    MOVIE("movie"),
    TV("tv"),
    MANGA("manga"),
    NOVEL("novel"),
}

/** Mirror of `ZCanonical` until `lib/core/zmode/zmode_ids.dart` lands. */
data class TrackerCanonical(
    val kind: TrackerZKind,
    val id: String,
) {
    val key: String get() = "${kind.wireName}:$id"
    override fun toString(): String = key
}

data class TrackerItemIds(
    val malId: Int? = null,
    val anilistId: Int? = null,
    val tmdbId: Int? = null,
    val tmdbIsTv: Boolean = false,
)

/**
 * Hooks allowing `ZmodeIds` to register its canonical parser here once
 * `lib/core/zmode/` lands; defaults implement the exact `zm://<kind>/<id>`
 * format matching `ZmodeIds`.
 */
object TrackerItemUrlHooks {
    const val ZM_SOURCE_ID = "zm"
    private const val ZM_SCHEME = "zm://"

    @Volatile
    var parseShow: (String) -> TrackerCanonical? = { url ->
        if (!url.startsWith(ZM_SCHEME)) {
            null
        } else {
            val parts = url.substring(ZM_SCHEME.length).split('/')
            if (parts.size < 2 || parts[1].isEmpty()) {
                null
            } else {
                val kind = TrackerZKind.entries.firstOrNull { it.wireName == parts[0] }
                kind?.let { TrackerCanonical(it, parts[1]) }
            }
        }
    }

    @Volatile
    var showUrl: (TrackerCanonical) -> String = { c ->
        "$ZM_SCHEME${c.kind.wireName}/${c.id}"
    }

    fun wireMyListHook() {
        MyListHooks.trackerIdsFromItem = { item ->
            val ids = trackerIdsFromItem(item)
            MyListTrackerIds(
                malId = ids.malId,
                anilistId = ids.anilistId,
                tmdbId = ids.tmdbId,
            )
        }
    }
}

/** The metadata identity of a tracker stub, or null when it has none. */
fun trackerCanonical(stub: MediaItem): TrackerCanonical? {
    val mal = stub.malId
    if (mal != null) {
        val kind = when (stub.type) {
            ProviderType.MANGA -> TrackerZKind.MANGA
            ProviderType.NOVEL -> TrackerZKind.NOVEL
            else -> TrackerZKind.ANIME
        }
        return TrackerCanonical(kind, "mal:$mal")
    }
    val tmdb = stub.tmdbId
    if (tmdb != null) {
        return TrackerCanonical(if (stub.tmdbIsTv) TrackerZKind.TV else TrackerZKind.MOVIE, "tmdb:$tmdb")
    }
    val al = stub.anilistId
    if (al != null) {
        val kind = when (stub.type) {
            ProviderType.MANGA -> TrackerZKind.MANGA
            ProviderType.NOVEL -> TrackerZKind.NOVEL
            else -> TrackerZKind.ANIME
        }
        return TrackerCanonical(kind, "al:$al")
    }
    return null
}

/**
 * Recover MAL / AniList / TMDB ids from a saved title (including `zm://` URLs
 * or `zm` pseudo-provider IDs).
 */
fun trackerIdsFromItem(item: MediaItem): TrackerItemIds {
    var mal = item.malId
    var al = item.anilistId
    var tmdb = item.tmdbId
    var isTv = item.tmdbIsTv
    val z = if (item.url.isNotEmpty()) TrackerItemUrlHooks.parseShow(item.url) else null
    val raw = z?.id ?: if (item.sourceId == TrackerItemUrlHooks.ZM_SOURCE_ID) item.id else null
    if (raw != null) {
        when {
            raw.startsWith("mal:") -> mal = mal ?: raw.substring(4).toIntOrNull()
            raw.startsWith("al:") -> al = al ?: raw.substring(3).toIntOrNull()
            raw.startsWith("tmdb:") -> tmdb = tmdb ?: raw.substring(5).toIntOrNull()
        }
        if (z != null) isTv = z.kind == TrackerZKind.TV
    }
    return TrackerItemIds(malId = mal, anilistId = al, tmdbId = tmdb, tmdbIsTv = isTv)
}

/**
 * A tracker stub re-keyed to its metadata identity so a tap opens its Detail
 * page. Null when the stub has no id to go on.
 */
fun playableTrackerItem(stub: MediaItem, savedFrom: String? = null): MediaItem? {
    val c = trackerCanonical(stub) ?: return null
    return MediaItem(
        id = c.id,
        title = stub.title,
        englishTitle = stub.englishTitle,
        cover = stub.cover,
        url = TrackerItemUrlHooks.showUrl(c),
        type = stub.type,
        sourceId = TrackerItemUrlHooks.ZM_SOURCE_ID,
        malId = stub.malId,
        anilistId = stub.anilistId,
        tmdbId = stub.tmdbId,
        tmdbIsTv = stub.tmdbIsTv,
        savedFrom = savedFrom,
    )
}
