/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/search_history.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.privacy.IncognitoMode
import java.util.Locale

/**
 * Recent search terms, newest-first, stored locally. Lightweight and
 * device-only (no cloud sync needed for search history).
 */
class SearchHistory {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    fun recent(): List<String> {
        val raw = box[KEY]
        if (raw is List<*>) {
            return raw.map { "$it" }.filter { it.isNotEmpty() }
        }
        return emptyList()
    }

    suspend fun add(query: String) {
        if (IncognitoMode.on) return // incognito: don't record searches
        val q = query.trim()
        if (q.isEmpty()) return
        val lower = q.lowercase(Locale.ROOT)
        val list = recent().toMutableList()
        // De-dupe case-insensitively, move the new term to the front.
        list.removeAll { it.lowercase(Locale.ROOT) == lower }
        list.add(0, q)
        if (list.size > MAX_ITEMS) {
            list.subList(MAX_ITEMS, list.size).clear()
        }
        box.put(KEY, list)
    }

    suspend fun remove(query: String) {
        val target = query.trim().lowercase(Locale.ROOT)
        val list = recent().filterNot { it.lowercase(Locale.ROOT) == target }
        box.put(KEY, list)
    }

    suspend fun clear() {
        box.delete(KEY)
    }

    companion object {
        const val BOX_NAME = "search_history"
        private const val KEY = "queries"
        private const val MAX_ITEMS = 12

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
