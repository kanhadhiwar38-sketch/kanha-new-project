/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/search_source_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which sources are turned OFF for search. Default: none — every source is
 * searched. Search-only and independent of global enable/disable.
 */
class SearchSourcePrefs {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Source ids excluded from search. */
    val excluded: Set<String>
        get() {
            val raw = box[EXCLUDED_KEY]
            if (raw is List<*>) return raw.mapTo(LinkedHashSet()) { "$it" }
            return emptySet()
        }

    /** True when [id] participates in search (default for any unknown id). */
    fun isIncluded(id: String): Boolean = !excluded.contains(id)

    /** Turn one source on/off for search. */
    suspend fun setIncluded(id: String, included: Boolean) {
        val set = excluded.toMutableSet()
        val changed = if (included) set.remove(id) else set.add(id)
        if (changed) {
            box.put(EXCLUDED_KEY, set.toList())
            _revision.value += 1
        }
    }

    /** Turn many sources on/off for search at once (per-category select all/none). */
    suspend fun setManyIncluded(ids: Iterable<String>, included: Boolean) {
        val set = excluded.toMutableSet()
        var changed = false
        for (id in ids) {
            val did = if (included) set.remove(id) else set.add(id)
            changed = did || changed
        }
        if (changed) {
            box.put(EXCLUDED_KEY, set.toList())
            _revision.value += 1
        }
    }

    /**
     * Catalogue providers (`PreferredProvider` names, e.g. `anilist`) the TV
     * all-sources search also runs on, each as its own row above the sources.
     */
    val catalogues: Set<String>
        get() {
            val raw = box[CATALOGUES_KEY]
            if (raw is List<*>) return raw.mapTo(LinkedHashSet()) { "$it" }
            return emptySet()
        }

    /** Sets the catalogue providers the TV all-sources search runs on. */
    suspend fun setCatalogues(names: Set<String>) {
        val now = catalogues
        if (now.size == names.size && now.containsAll(names)) return
        box.put(CATALOGUES_KEY, names.toList())
        _revision.value += 1
    }

    companion object {
        const val BOX_NAME = "search_prefs"
        private const val EXCLUDED_KEY = "excludedSources"
        private const val CATALOGUES_KEY = "tvSearchCatalogues"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
