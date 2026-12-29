/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/library_backup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Backs up the user's library — My List, watch history, manga/novel reading
 * progress, episode positions, tracker match fixes, per-title reader settings
 * and daily stats — and merges it back on restore (`lib/core/backup/library_backup.dart`).
 */
class LibraryBackup {
    fun build(): Map<String, Any?> = linkedMapOf(
        "myList" to dump(MY_LIST_BOX),
        "history" to dump(HISTORY_BOX),
        "profileMyList" to dumpProfileRows(MY_LIST_BOX),
        "profileHistory" to dumpProfileRows(HISTORY_BOX),
        "readHistory" to dumpKeyed(READ_HISTORY_BOX),
        "readPositions" to dumpKeyed(READ_POSITIONS_BOX),
        "listStatus" to dumpKeyed(LIST_STATUS_BOX),
        "resumePositions" to dumpKeyed(RESUME_BOX),
        "trackerBindings" to dumpKeyed(TRACKER_BINDINGS_BOX),
        "readerOverrides" to dumpKeyed(READER_OVERRIDES_BOX),
        "statsActivity" to dumpKeyed(STATS_BOX),
    )

    private fun dump(boxName: String): List<Map<String, Any?>> {
        if (!isBoxOpen(boxName)) return emptyList()
        val b = openBoxSafelyBlocking(boxName)
        val out = ArrayList<Map<String, Any?>>()
        for (key in b.keys) {
            if (!key.startsWith("p:")) {
                val raw = b[key] as? Map<*, *> ?: continue
                out.add(raw.entries.associate { (k, v) -> k.toString() to v })
            }
        }
        return out
    }

    private fun dumpProfileRows(boxName: String): Map<String, Map<String, Any?>> {
        if (!isBoxOpen(boxName)) return emptyMap()
        val b = openBoxSafelyBlocking(boxName)
        val out = LinkedHashMap<String, Map<String, Any?>>()
        for (key in b.keys) {
            if (key.startsWith("p:")) {
                val raw = b[key] as? Map<*, *> ?: continue
                out[key] = raw.entries.associate { (k, v) -> k.toString() to v }
            }
        }
        return out
    }

    private fun dumpKeyed(boxName: String): Map<String, Any?> {
        if (!isBoxOpen(boxName)) return emptyMap()
        val b = openBoxSafelyBlocking(boxName)
        val out = LinkedHashMap<String, Any?>()
        for (key in b.keys) {
            val value = b[key]
            out[key] = if (value is Map<*, *>) {
                value.entries.associate { (k, v) -> k.toString() to v }
            } else {
                value
            }
        }
        return out
    }

    suspend fun merge(data: Map<String, Any?>) {
        if (isBoxOpen(MY_LIST_BOX)) {
            val box = openBoxSafelyBlocking(MY_LIST_BOX)
            val rows = data["myList"] as? List<*> ?: emptyList<Any?>()
            for (raw in rows) {
                val rawMap = raw as? Map<*, *> ?: continue
                val m = rawMap.entries.associate { (k, v) -> k.toString() to v }
                val key = hiveKey("${m["sourceId"]}::${m["id"]}")
                if (!box.containsKey(key)) {
                    box.put(key, m)
                }
            }
        }
        if (isBoxOpen(HISTORY_BOX)) {
            val box = openBoxSafelyBlocking(HISTORY_BOX)
            val rows = data["history"] as? List<*> ?: emptyList<Any?>()
            for (raw in rows) {
                val rawMap = raw as? Map<*, *> ?: continue
                val h = rawMap.entries.associate { (k, v) -> k.toString() to v }
                val key = hiveKey("${h["sourceId"]}::${h["showId"]}")
                val cur = box[key] as? Map<*, *>
                val curTs = if (cur == null) -1L else (cur["updatedAt"] as? Number)?.toLong() ?: -1L
                val newTs = (h["updatedAt"] as? Number)?.toLong() ?: 0L
                if (newTs > curTs) {
                    box.put(key, h)
                }
            }
        }
        mergeProfileRows(MY_LIST_BOX, data["profileMyList"], keepNewer = false)
        mergeProfileRows(HISTORY_BOX, data["profileHistory"], keepNewer = true)
        mergeKeyed(READ_HISTORY_BOX, data["readHistory"], asMap = true)
        mergeKeyed(READ_POSITIONS_BOX, data["readPositions"], asMap = true)
        mergeKeyed(LIST_STATUS_BOX, data["listStatus"], asMap = false)
        mergeKeyed(RESUME_BOX, data["resumePositions"], asMap = true)
        mergeKeyed(TRACKER_BINDINGS_BOX, data["trackerBindings"], asMap = false)
        mergeKeyed(READER_OVERRIDES_BOX, data["readerOverrides"], asMap = false)
        mergeStats(data["statsActivity"])
    }

    private fun mergeStats(raw: Any?) {
        if (!isBoxOpen(STATS_BOX) || raw !is Map<*, *>) return
        val box = openBoxSafelyBlocking(STATS_BOX)
        fun finished(row: Any?): Long {
            val m = row as? Map<*, *> ?: return -1L
            val e = (m["e"] as? Number)?.toLong() ?: 0L
            val c = (m["c"] as? Number)?.toLong() ?: 0L
            return e + c
        }
        for ((k, v) in raw) {
            if (k == null) continue
            val key = hiveKey(k.toString())
            if (box.containsKey(key) && finished(v) <= finished(box[key])) {
                continue
            }
            box.put(key, v)
        }
    }

    private fun mergeProfileRows(
        boxName: String,
        raw: Any?,
        keepNewer: Boolean,
    ) {
        if (!isBoxOpen(boxName) || raw !is Map<*, *>) return
        val box = openBoxSafelyBlocking(boxName)
        for ((k, v) in raw) {
            if (k == null || v !is Map<*, *>) continue
            val key = hiveKey(k.toString())
            val row = v.entries.associate { (rk, rv) -> rk.toString() to rv }
            val current = box[key] as? Map<*, *>
            if (current != null) {
                if (!keepNewer) continue
                val currentMs = (current["updatedAt"] as? Number)?.toLong() ?: -1L
                val incomingMs = (row["updatedAt"] as? Number)?.toLong() ?: 0L
                if (incomingMs <= currentMs) continue
            }
            box.put(key, row)
        }
    }

    private fun mergeKeyed(boxName: String, raw: Any?, asMap: Boolean) {
        if (!isBoxOpen(boxName) || raw !is Map<*, *>) return
        val b = openBoxSafelyBlocking(boxName)
        for ((k, v) in raw) {
            if (k == null) continue
            val key = hiveKey(k.toString())
            if (b.containsKey(key)) continue
            if (asMap) {
                if (v is Map<*, *>) {
                    b.put(key, v.entries.associate { (mk, mv) -> mk.toString() to mv })
                }
            } else {
                b.put(key, v)
            }
        }
    }

    companion object {
        private const val MY_LIST_BOX = "my_list"
        private const val HISTORY_BOX = "watch_history"
        private const val READ_HISTORY_BOX = "read_history"
        private const val READ_POSITIONS_BOX = "read_positions"
        private const val LIST_STATUS_BOX = "list_status"
        private const val RESUME_BOX = "resume_positions"
        private const val TRACKER_BINDINGS_BOX = "tracker_bindings"
        private const val READER_OVERRIDES_BOX = "reader_overrides"
        private const val STATS_BOX = "stats_activity"
    }
}
