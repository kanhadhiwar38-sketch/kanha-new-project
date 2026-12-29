/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/poster_source/custom_poster_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.poster_source

import androidx.annotation.VisibleForTesting
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where a custom poster may be applied. Each maps to a real Zangetsu surface,
 * so a user can keep RPDB-style art on Home without replacing the covers in
 * Search or My List.
 */
enum class CustomPosterSurface(val key: String) {
    HOME("home"),
    CONTINUE_WATCHING("continue_watching"),
    COLLECTIONS("collections"),
    LIBRARY("library"),
    SEARCH("search"),
    DETAILS("details"),
    ;

    companion object {
        fun fromKey(key: String): CustomPosterSurface? =
            entries.firstOrNull { it.key == key }
    }
}

/**
 * Persisted Custom Poster Source settings.
 *
 * One trimmed URL pattern, an on/off switch, and a per-surface allow-list that
 * defaults to every surface. Reads are synchronous and revision-cached because
 * poster cards resolve during Compose recomposition. Box-guarded so unit tests
 * and first-frame callers fall back to an in-memory copy cleanly.
 */
object CustomPosterPrefs {
    const val BOX_NAME = "custom_poster_source"
    private const val PATTERN_KEY = "pattern"
    private const val ENABLED_KEY = "enabled"
    private const val SURFACES_KEY = "enabledSurfaces"
    private const val HIDE_LABELS_KEY = "hideLabelsOnCustom"

    private val lock = Any()

    private val _revision = MutableStateFlow(0)

    /**
     * Bumped on every write. Poster cards observe so changing or clearing the
     * pattern updates art already on screen without a restart.
     */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private var memoryPattern: String? = null
    private var memoryEnabled: Boolean = true
    private var memorySurfaces: Set<CustomPosterSurface>? = null
    private var memoryHideLabels: Boolean? = null

    private var cacheRevision: Int = -1
    private var cachedPattern: String = ""
    private var cachedEnabled: Boolean = true
    private var cachedHideLabels: Boolean = true
    private var cachedSurfaces: Set<CustomPosterSurface> = emptySet()

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    private fun refreshCacheLocked() {
        val currentRev = _revision.value
        if (cacheRevision == currentRev) return
        cacheRevision = currentRev
        cachedPattern = readPatternLocked()
        cachedEnabled = readEnabledLocked()
        cachedHideLabels = readHideLabelsLocked()
        cachedSurfaces = readSurfacesLocked()
    }

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) {
            openBoxSafely(BOX_NAME)
        }
        // The box just became readable: drop anything cached from before it.
        bumpRevision()
    }

    /** The saved pattern, trimmed. Empty means "not configured". */
    val pattern: String
        get() = synchronized(lock) {
            refreshCacheLocked()
            cachedPattern
        }

    private fun readPatternLocked(): String {
        val stored = box?.get(PATTERN_KEY)
        val value = (stored as? String) ?: memoryPattern
        return value.orEmpty().trim()
    }

    /** Master switch. Defaults to on (a saved pattern is active). */
    val enabled: Boolean
        get() = synchronized(lock) {
            refreshCacheLocked()
            cachedEnabled
        }

    private fun readEnabledLocked(): Boolean {
        val stored = box?.get(ENABLED_KEY)
        return (stored as? Boolean) ?: memoryEnabled
    }

    /** Surfaces the pattern applies to. Defaults to all of them. */
    val enabledSurfaces: Set<CustomPosterSurface>
        get() = synchronized(lock) {
            refreshCacheLocked()
            LinkedHashSet(cachedSurfaces)
        }

    private fun readSurfacesLocked(): Set<CustomPosterSurface> {
        val stored = box?.get(SURFACES_KEY)
        val raw: List<*>? = when {
            stored is List<*> -> stored
            else -> memorySurfaces?.map { it.key }
        }
        if (raw == null) return CustomPosterSurface.entries.toCollection(LinkedHashSet())
        val result = LinkedHashSet<CustomPosterSurface>()
        for (key in raw) {
            val surface = CustomPosterSurface.fromKey(key?.toString().orEmpty())
            if (surface != null) result.add(surface)
        }
        return result
    }

    /**
     * Hide Zangetsu's own badges/inside-title when a custom poster is shown.
     *
     * Services such as RPDB bake ratings and logos into their artwork, so the
     * usual quality / score / sub-dub / progress tags would overlap it. On by
     * default.
     */
    val hideLabelsOnCustom: Boolean
        get() = synchronized(lock) {
            refreshCacheLocked()
            cachedHideLabels
        }

    private fun readHideLabelsLocked(): Boolean {
        val stored = box?.get(HIDE_LABELS_KEY)
        return (stored as? Boolean) ?: (memoryHideLabels ?: true)
    }

    fun setHideLabelsOnCustom(value: Boolean) {
        synchronized(lock) {
            val activeBox = box
            if (activeBox != null) {
                activeBox.put(HIDE_LABELS_KEY, value)
            } else {
                memoryHideLabels = value
            }
        }
        bumpRevision()
    }

    fun isSurfaceEnabled(surface: CustomPosterSurface): Boolean = synchronized(lock) {
        refreshCacheLocked()
        cachedSurfaces.contains(surface)
    }

    /**
     * The pattern a surface should use, or an empty string when the feature,
     * that surface, or the pattern itself is off. Resolvers short-circuit on
     * empty, so no network request is made for a disabled surface.
     */
    fun patternForSurface(surface: CustomPosterSurface): String = synchronized(lock) {
        refreshCacheLocked()
        if (!cachedEnabled || !cachedSurfaces.contains(surface)) "" else cachedPattern
    }

    fun setPattern(value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            clearPattern()
            return
        }
        synchronized(lock) {
            val activeBox = box
            if (activeBox != null) {
                activeBox.put(PATTERN_KEY, trimmed)
            } else {
                memoryPattern = trimmed
            }
        }
        bumpRevision()
    }

    fun clearPattern() {
        synchronized(lock) {
            val activeBox = box
            if (activeBox != null) {
                activeBox.delete(PATTERN_KEY)
            } else {
                memoryPattern = null
            }
        }
        bumpRevision()
    }

    fun setEnabled(value: Boolean) {
        synchronized(lock) {
            val activeBox = box
            if (activeBox != null) {
                activeBox.put(ENABLED_KEY, value)
            } else {
                memoryEnabled = value
            }
        }
        bumpRevision()
    }

    fun setSurfaceEnabled(surface: CustomPosterSurface, value: Boolean) {
        synchronized(lock) {
            refreshCacheLocked()
            val updated = LinkedHashSet(cachedSurfaces)
            if (value) {
                updated.add(surface)
            } else {
                updated.remove(surface)
            }
            val keys = updated.map { it.key }
            val activeBox = box
            if (activeBox != null) {
                activeBox.put(SURFACES_KEY, keys)
            } else {
                memorySurfaces = updated
            }
        }
        bumpRevision()
    }

    /**
     * Clear the pattern and restore every surface. Used by the section's Reset
     * action, and by tests for isolation.
     */
    fun reset() {
        synchronized(lock) {
            val activeBox = box
            if (activeBox != null) {
                activeBox.delete(PATTERN_KEY)
                activeBox.delete(ENABLED_KEY)
                activeBox.delete(SURFACES_KEY)
                activeBox.delete(HIDE_LABELS_KEY)
            }
            memoryPattern = null
            memoryEnabled = true
            memorySurfaces = null
            memoryHideLabels = null
        }
        bumpRevision()
    }

    /** Test-only: drop the in-memory copy without touching [SafeBox]. */
    @VisibleForTesting
    fun resetMemoryForTest() {
        synchronized(lock) {
            memoryPattern = null
            memoryEnabled = true
            memorySurfaces = null
            memoryHideLabels = null
        }
        bumpRevision()
    }

    private fun bumpRevision() {
        _revision.value = _revision.value + 1
    }
}
