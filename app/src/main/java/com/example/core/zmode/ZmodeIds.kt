/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/zmode_ids.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.models.FilmZKind
import com.example.core.models.zmKindResolver
import com.example.core.share.OpenLinkHooks
import java.util.Locale

/**
 * What a metadata title is, which decides both the catalogue that serves it
 * (AniList/MAL vs TMDB/Simkl) and which sources may play it.
 */
enum class ZKind {
    ANIME,
    MOVIE,
    TV,
    MANGA,
    NOVEL,
    ;

    val wireName: String
        get() = name.lowercase(Locale.ROOT)
}

/**
 * The identity of a metadata title, independent of any source.
 * [id] is `mal:<n>` or `al:<n>` for AniList/MAL titles, `tmdb:<n>` for TMDB/Simkl.
 */
data class ZCanonical(
    val kind: ZKind,
    val id: String,
) {
    /** Storage key for the match store. */
    val key: String
        get() = "${kind.wireName}:$id"

    override fun toString(): String = key
}

data class ZEpisodeRef(
    val show: ZCanonical,
    val episode: Int,
)

/**
 * Metadata titles carry `zm://` urls so the router can tell them from source
 * urls without a lookup: `zm://<kind>/<id>` and `zm://<kind>/<id>/ep/<n>`.
 */
object ZmodeIds {
    /** The pseudo source id every metadata MediaItem carries. */
    const val SOURCE_ID: String = "zm"
    private const val SCHEME = "zm://"

    /** Connect ZMode identity seams prepared in core/models and core/share. */
    fun bindCoreHooks() {
        OpenLinkHooks.zmodeSourceId = SOURCE_ID
        zmKindResolver = { url ->
            when (parseShow(url)?.kind) {
                ZKind.MOVIE -> FilmZKind.MOVIE
                ZKind.TV -> FilmZKind.TV
                ZKind.ANIME -> FilmZKind.ANIME
                else -> null
            }
        }
    }

    fun isZ(url: String): Boolean = url.startsWith(SCHEME)

    fun showUrl(c: ZCanonical): String = "$SCHEME${c.kind.wireName}/${c.id}"

    fun episodeUrl(c: ZCanonical, n: Int): String = "${showUrl(c)}/ep/$n"

    fun parseShow(url: String): ZCanonical? {
        if (!isZ(url)) return null
        val parts = url.substring(SCHEME.length).split('/')
        if (parts.size < 2) return null
        val kind = ZKind.entries.firstOrNull { it.wireName == parts[0] } ?: return null
        if (parts[1].isEmpty()) return null
        return ZCanonical(kind, parts[1])
    }

    fun parseEpisode(url: String): ZEpisodeRef? {
        val show = parseShow(url) ?: return null
        val parts = url.substring(SCHEME.length).split('/')
        if (parts.size != 4 || parts[2] != "ep") return null
        val n = parts[3].toIntOrNull() ?: return null
        return ZEpisodeRef(show = show, episode = n)
    }
}
