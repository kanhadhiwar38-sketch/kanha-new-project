/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/tracker_binding_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Persists the user's manual "this show = that tracker entry" corrections
 * (the match-fixer), keyed by `sourceId|showUrl`. The value maps each
 * tracker's `displayName` to the chosen tracker-native id.
 */
class TrackerBindingStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    /** The pinned `{trackerName: id}` map for a show, or empty when none set. */
    fun get(key: String): Map<String, String> {
        val raw = box[key] as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in raw) {
            if (k is String && v is String) {
                out[k] = v
            }
        }
        return out
    }

    /** Pin [trackerName] -> [id] for a show, merged with any existing pins. */
    fun set(key: String, trackerName: String, id: String) {
        val next = LinkedHashMap(get(key))
        next[trackerName] = id
        box.put(key, next)
    }

    /**
     * Drop only [trackerName]'s pin for a show, leaving the other trackers'
     * pins in place.
     */
    fun remove(key: String, trackerName: String) {
        val next = LinkedHashMap(get(key))
        if (next.remove(trackerName) == null) return
        if (next.isEmpty()) {
            box.delete(key)
        } else {
            box.put(key, next)
        }
    }

    fun clear(key: String) {
        box.delete(key)
    }

    companion object {
        const val BOX_NAME = "tracker_bindings"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        fun keyOf(sourceId: String, showUrl: String): String = "$sourceId|$showUrl"
    }
}
