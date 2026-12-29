/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/genre_catalog.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * AniList's own genre list, cached with the built-in list as floor.
 * Deliberately synchronous to read so UI chips never wait on a round trip.
 */
object GenreCatalog {
    const val BOX_NAME: String = "genre_catalog"
    private const val K_GENRES = "anilist_genres"
    private const val K_FETCHED_AT = "fetched_at"

    const val MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
    }

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    val cached: List<String>
        get() {
            val raw = box?.get(K_GENRES) as? List<*> ?: return emptyList()
            return raw.map { it.toString() }
        }

    val isStale: Boolean
        get() {
            val at = (box?.get(K_FETCHED_AT) as? Number)?.toLong() ?: return true
            val age = System.currentTimeMillis() - at
            return age < 0L || age > MAX_AGE_MS
        }

    /** Replaces cache, ignoring empty answers so a hiccup never wipes good data. */
    fun save(genres: List<String>) {
        if (genres.isEmpty()) return
        val b = box ?: return
        b.put(K_GENRES, genres)
        b.put(K_FETCHED_AT, System.currentTimeMillis())
    }

    fun genresFor(kind: ZKind, adult: Boolean = false): List<String> {
        if (kind == ZKind.MOVIE || kind == ZKind.TV) {
            return metaGenresFor(kind, adult = adult)
        }
        val live = cached
        if (live.isEmpty()) return metaGenresFor(kind, adult = adult)
        return live.filter { adult || it != K_ADULT_GENRE }.sorted()
    }
}
