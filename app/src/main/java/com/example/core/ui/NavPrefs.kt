/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/nav_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A tab the phone dock can show. */
enum class DockTab(
    val wireName: String,
    val label: String,
) {
    HOME("home", "Home"),
    MY_LIST("myList", "My List"),
    DOWNLOADS("downloads", "Downloads"),
    HISTORY("history", "History"),
    SOURCES("sources", "Sources"),
    SEARCH("search", "Search"),
    PROFILE("profile", "Profile"),
    ;

    val isPinned: Boolean
        get() = this == PROFILE
}

enum class NavBarStyle(val wireName: String) {
    DOCK("dock"),
    LIQUID("liquid"),
}

enum class GlassQuality(val wireName: String) {
    STANDARD("standard"),
    PREMIUM("premium"),
}

/**
 * Which tabs the phone dock shows, and in what order, plus navigation glass
 * styling preferences.
 */
class NavPrefs {
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    val tabs: List<DockTab>
        get() {
            val raw = box?.get(TABS_KEY) as? List<*> ?: return DEFAULT_TABS
            if (raw.isEmpty()) return DEFAULT_TABS
            val out = ArrayList<DockTab>()
            for (name in raw) {
                val tab = DockTab.entries.firstOrNull { it.wireName == name }
                if (tab != null && tab !in out) out.add(tab)
            }
            return sanitize(out)
        }

    fun setTabs(tabs: List<DockTab>) {
        val clean = sanitize(tabs)
        box?.put(TABS_KEY, clean.map { it.wireName })
        _revision.value += 1
    }

    val startTab: DockTab
        get() {
            val shown = tabs
            val savedName = box?.getString(START_KEY)
            val saved = DockTab.entries.firstOrNull { it.wireName == savedName }
            return if (saved != null && saved in shown) saved else shown.first()
        }

    fun setStartTab(tab: DockTab) {
        box?.put(START_KEY, tab.wireName)
        _revision.value += 1
    }

    val keepDockExpanded: Boolean
        get() = (box?.get(KEEP_DOCK_EXPANDED_KEY) as? Boolean) == true

    fun setKeepDockExpanded(value: Boolean) {
        box?.put(KEEP_DOCK_EXPANDED_KEY, value)
        _revision.value += 1
    }

    val style: NavBarStyle
        get() {
            val saved = box?.getString(STYLE_KEY)
            return NavBarStyle.entries.firstOrNull { it.wireName == saved } ?: NavBarStyle.LIQUID
        }

    fun setStyle(value: NavBarStyle) {
        box?.put(STYLE_KEY, value.wireName)
        _revision.value += 1
    }

    val glassTint: Double
        get() {
            val v = box?.get(GLASS_TINT_KEY) as? Number
            return v?.toDouble()?.coerceIn(0.0, 1.0) ?: DEFAULT_GLASS_TINT
        }

    fun setGlassTint(value: Double) {
        box?.put(GLASS_TINT_KEY, value.coerceIn(0.0, 1.0))
        _revision.value += 1
    }

    val glassQuality: GlassQuality
        get() = if (box?.getString(GLASS_QUALITY_KEY) == GlassQuality.STANDARD.wireName) {
            GlassQuality.STANDARD
        } else {
            DEFAULT_GLASS_QUALITY
        }

    fun setGlassQuality(value: GlassQuality) {
        box?.put(
            GLASS_QUALITY_KEY,
            if (value == GlassQuality.STANDARD) value.wireName else DEFAULT_GLASS_QUALITY.wireName,
        )
        _revision.value += 1
    }

    val glassBlurEnabled: Boolean
        get() = (box?.get(GLASS_BLUR_KEY) as? Boolean) != false

    fun setGlassBlurEnabled(value: Boolean) {
        box?.put(GLASS_BLUR_KEY, value)
        _revision.value += 1
    }

    val glassVisibility: Double
        get() {
            val v = (box?.get(GLASS_VISIBILITY_KEY) as? Number)?.toDouble()
            return if (v != null && v.isFinite()) v.coerceIn(0.0, 1.0) else 0.0
        }

    fun setGlassVisibility(value: Double) {
        val clean = if (value.isFinite()) value.coerceIn(0.0, 1.0) else 0.0
        box?.put(GLASS_VISIBILITY_KEY, clean)
        _revision.value += 1
    }

    fun reset() {
        box?.deleteAll(
            listOf(
                TABS_KEY,
                START_KEY,
                KEEP_DOCK_EXPANDED_KEY,
                STYLE_KEY,
                GLASS_TINT_KEY,
                GLASS_QUALITY_KEY,
                GLASS_BLUR_KEY,
                GLASS_VISIBILITY_KEY,
            ),
        )
        _revision.value += 1
    }

    val isDefault: Boolean
        get() = tabs == DEFAULT_TABS &&
            startTab == DEFAULT_TABS.first() &&
            !keepDockExpanded &&
            style == NavBarStyle.LIQUID &&
            glassTint == DEFAULT_GLASS_TINT &&
            glassQuality == DEFAULT_GLASS_QUALITY &&
            glassBlurEnabled &&
            glassVisibility == 0.0

    companion object {
        const val BOX_NAME = "nav_prefs"
        private const val TABS_KEY = "tabs"
        private const val START_KEY = "start"
        private const val KEEP_DOCK_EXPANDED_KEY = "keepDockExpanded"
        private const val STYLE_KEY = "style"
        private const val GLASS_TINT_KEY = "glassTint"
        private const val GLASS_QUALITY_KEY = "glassQuality"
        private const val GLASS_BLUR_KEY = "glassBlur"
        private const val GLASS_VISIBILITY_KEY = "glassVisibility"

        const val DEFAULT_GLASS_TINT = 0.82
        val DEFAULT_GLASS_QUALITY = GlassQuality.PREMIUM
        const val MIN_TABS = 3
        const val MAX_TABS = 4

        val DEFAULT_TABS: List<DockTab> = listOf(
            DockTab.HOME,
            DockTab.MY_LIST,
            DockTab.SOURCES,
            DockTab.PROFILE,
        )

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        fun sanitizeForTest(tabs: List<DockTab>): List<DockTab> = sanitize(tabs)

        private fun sanitize(tabs: List<DockTab>): List<DockTab> {
            val seen = HashSet<DockTab>()
            val out = ArrayList<DockTab>()
            for (t in tabs) {
                if (seen.add(t)) out.add(t)
            }
            for (pinned in DockTab.entries) {
                if (pinned.isPinned && pinned !in out) out.add(pinned)
            }
            while (out.size > MAX_TABS) {
                val victimIdx = out.indexOfLast { !it.isPinned }
                if (victimIdx >= 0) out.removeAt(victimIdx) else out.removeAt(out.lastIndex)
            }
            if (out.size < MIN_TABS) return DEFAULT_TABS
            return out.toList()
        }
    }
}
