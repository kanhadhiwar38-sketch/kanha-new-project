/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_overrides.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Per-series reading overrides for the manga reader — the "this title always
 * reads this way, regardless of my global default" escape hatch.
 */
class ReaderOverrideStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private fun key(sourceId: String, showId: String): String =
        hiveKey("$sourceId:$showId")

    private fun entry(sourceId: String, showId: String): MutableMap<String, Any?> {
        val raw = box[key(sourceId, showId)]
        if (raw is Map<*, *>) {
            val copy = LinkedHashMap<String, Any?>(raw.size)
            for ((k, v) in raw) {
                if (k is String) copy[k] = v
            }
            return copy
        }
        return LinkedHashMap()
    }

    private fun putField(sourceId: String, showId: String, field: String, value: String?) {
        val map = entry(sourceId, showId)
        if (value == null) {
            map.remove(field)
        } else {
            map[field] = value
        }
        val k = key(sourceId, showId)
        if (map.isEmpty()) {
            box.delete(k)
        } else {
            box.put(k, map)
        }
    }

    /** Series reading-direction override (`'ltr' | 'rtl' | 'vertical'`), or `null`. */
    fun modeOverride(sourceId: String, showId: String): String? =
        entry(sourceId, showId)["mode"] as? String

    fun setModeOverride(sourceId: String, showId: String, value: String?) =
        putField(sourceId, showId, "mode", value)

    /** Series fit override (`ReaderPrefs.fitMode` values), or `null`. */
    fun fitOverride(sourceId: String, showId: String): String? =
        entry(sourceId, showId)["fit"] as? String

    fun setFitOverride(sourceId: String, showId: String, value: String?) =
        putField(sourceId, showId, "fit", value)

    /** Direction this series actually reads with: override else global [prefs]. */
    fun effectiveMode(sourceId: String, showId: String, prefs: ReaderPrefs): String =
        modeOverride(sourceId, showId) ?: prefs.direction

    /** Fit this series actually renders with: override else global [prefs]. */
    fun effectiveFit(sourceId: String, showId: String, prefs: ReaderPrefs): String =
        fitOverride(sourceId, showId) ?: prefs.fitMode

    companion object {
        const val BOX_NAME = "reader_overrides"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
