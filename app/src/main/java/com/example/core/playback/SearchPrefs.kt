/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/search_prefs.dart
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

/** How cross-source search results are laid out. */
enum class SearchLayout(
    val wireValue: String,
    val label: String,
) {
    /** Each source's results in a grid under its header. */
    VERTICAL("vertical", "Vertical (grid)"),

    /** Each source's results in a CloudStream-style scrolling row. */
    HORIZONTAL("horizontal", "Horizontal (rows)"),
}

/**
 * Persisted search preferences that outlive a single screen open: layout
 * (grid vs rows) plus remembered filters and sort.
 */
class SearchPrefs {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Classic retains the system keyboard; New uses the compact grid (default). */
    val tvSearchStyle: String
        get() {
            val saved = box[TV_SEARCH_STYLE_KEY]
            if (saved != null) return if (saved == "new") "new" else "classic"
            return if (box[LEGACY_YT_KEYBOARD_KEY] == false) "classic" else "new"
        }

    suspend fun setTvSearchStyle(style: String) {
        val value = if (style == "new") "new" else "classic"
        box.put(TV_SEARCH_STYLE_KEY, value)
        _revision.value += 1
    }

    /** Default is [SearchLayout.VERTICAL]. */
    val layout: SearchLayout
        get() {
            val raw = box[LAYOUT_KEY]
            return SearchLayout.entries.firstOrNull { it.wireValue == raw }
                ?: SearchLayout.VERTICAL
        }

    suspend fun setLayout(layout: SearchLayout) {
        if (layout == this.layout) return
        box.put(LAYOUT_KEY, layout.wireValue)
        _revision.value += 1
    }

    /** When true, search queries only the currently active Home source. Default true. */
    val currentSourceOnly: Boolean
        get() = (box[CURRENT_SOURCE_ONLY_KEY] as? Boolean) ?: true

    suspend fun setCurrentSourceOnly(value: Boolean) {
        if (value == currentSourceOnly) return
        box.put(CURRENT_SOURCE_ONLY_KEY, value)
        _revision.value += 1
    }

    val contentFilterName: String?
        get() = box[CONTENT_FILTER_KEY] as? String

    suspend fun setContentFilterName(name: String) {
        box.put(CONTENT_FILTER_KEY, name)
    }

    val audioFilterName: String?
        get() = box[AUDIO_FILTER_KEY] as? String

    suspend fun setAudioFilterName(name: String) {
        box.put(AUDIO_FILTER_KEY, name)
    }

    val statusFilterName: String?
        get() = box[STATUS_FILTER_KEY] as? String

    suspend fun setStatusFilterName(name: String) {
        box.put(STATUS_FILTER_KEY, name)
    }

    val sortName: String?
        get() = box[SORT_KEY] as? String

    suspend fun setSortName(name: String) {
        box.put(SORT_KEY, name)
    }

    /** A genre keyword (e.g. `"Action"`) or `null` for Any. */
    val genre: String?
        get() {
            val g = box[GENRE_KEY] as? String
            return if (g.isNullOrEmpty()) null else g
        }

    suspend fun setGenre(genre: String?) {
        box.put(GENRE_KEY, genre.orEmpty())
    }

    /** Legacy decade filter value (kept inert for backwards compatibility). */
    val decade: Int?
        get() = (box[DECADE_KEY] as? Number)?.toInt()

    suspend fun setDecade(decade: Int?) {
        if (decade == null) {
            box.delete(DECADE_KEY)
        } else {
            box.put(DECADE_KEY, decade)
        }
    }

    companion object {
        const val BOX_NAME = "search_view_prefs"
        private const val LAYOUT_KEY = "layout"
        private const val CONTENT_FILTER_KEY = "contentFilter"
        private const val AUDIO_FILTER_KEY = "audioFilter"
        private const val STATUS_FILTER_KEY = "statusFilter"
        private const val SORT_KEY = "sort"
        private const val GENRE_KEY = "genre"
        private const val DECADE_KEY = "decade"
        private const val CURRENT_SOURCE_ONLY_KEY = "currentSourceOnly"
        private const val TV_SEARCH_STYLE_KEY = "tvSearchStyle"
        private const val LEGACY_YT_KEYBOARD_KEY = "youtubeTvKeyboard"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
