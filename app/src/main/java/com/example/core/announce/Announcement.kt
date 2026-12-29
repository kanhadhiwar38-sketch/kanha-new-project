/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/announce/announcement.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.announce

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.mode.ContentMode
import java.util.Locale

/**
 * Exact Kotlin port of `Announcement` from
 * `lib/core/announce/announcement.dart`.
 *
 * A developer announcement fetched from the app's public `announcements.json`.
 * Read-only content: everything is rendered as plain text, and [actionUrl]
 * (if any) only honours `http://` or `https://`. No code is ever executed.
 */
data class Announcement(
    /** Unique, stable id. Drives "show once" — never reuse an id for new content. */
    val id: String,
    val title: String,
    val body: String,
    /** `'info'` | `'warning'` | `'update'` (or `'episode'` for new-episode alerts). */
    val type: String = "info",
    /** Optional call-to-action label and browser URL (`http`/`https`). */
    val actionLabel: String? = null,
    val actionUrl: String? = null,
    /** Publish date string from the JSON (display only). */
    val date: String? = null,
    /** Optional image — shown full-width in the sheet and as list thumbnail. */
    val imageUrl: String? = null,
    /** Episode-alert-only metadata (`type == "episode"`). */
    val sourceId: String? = null,
    val showUrl: String? = null,
    val mode: String? = null,
    val imageHeaders: Map<String, String>? = null,
) {
    val isEpisodeAlert: Boolean
        get() = type == "episode" && !sourceId.isNullOrEmpty() && !showUrl.isNullOrEmpty()

    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        put("id", id)
        put("title", title)
        put("body", body)
        put("type", type)
        put("actionLabel", actionLabel)
        put("actionUrl", actionUrl)
        put("date", date)
        put("imageUrl", imageUrl)
        if (sourceId != null) put("sourceId", sourceId)
        if (showUrl != null) put("showUrl", showUrl)
        if (mode != null) put("mode", mode)
        if (imageHeaders != null) put("imageHeaders", imageHeaders)
    }

    companion object {
        /**
         * Parses one entry from the fetched JSON. Returns `null` when missing
         * required `id`/`title`. Malformed or non-http(s) actions are dropped.
         */
        fun fromJson(m: Map<*, *>): Announcement? {
            val id = (m["id"] ?: "").toString().trim()
            val title = (m["title"] ?: "").toString().trim()
            if (id.isEmpty() || title.isEmpty()) return null

            var label: String? = null
            var url: String? = null
            val action = m["action"]
            if (action is Map<*, *>) {
                val l = (action["label"] ?: "").toString().trim()
                val u = (action["url"] ?: "").toString().trim()
                if (l.isNotEmpty() && (u.startsWith("http://") || u.startsWith("https://"))) {
                    label = l
                    url = u
                }
            }
            val img = (m["imageUrl"] ?: m["image"] ?: "").toString().trim()
            return Announcement(
                id = id,
                title = title,
                body = (m["body"] ?: "").toString().trim(),
                type = (m["type"] ?: "info").toString().trim().lowercase(Locale.ROOT),
                actionLabel = label,
                actionUrl = url,
                date = (m["date"] as? String)?.trim(),
                imageUrl = img.ifEmpty { null },
            )
        }

        fun fromMap(m: Map<*, *>): Announcement {
            val headers = (m["imageHeaders"] as? Map<*, *>)?.entries?.associate { (k, v) ->
                k.toString() to v.toString()
            }
            return Announcement(
                id = (m["id"] ?: "").toString(),
                title = (m["title"] ?: "").toString(),
                body = (m["body"] ?: "").toString(),
                type = (m["type"] ?: "info").toString(),
                actionLabel = m["actionLabel"] as? String,
                actionUrl = m["actionUrl"] as? String,
                date = m["date"] as? String,
                imageUrl = m["imageUrl"] as? String,
                sourceId = m["sourceId"] as? String,
                showUrl = m["showUrl"] as? String,
                mode = m["mode"] as? String,
                imageHeaders = headers,
            )
        }
    }
}

/**
 * Exact Kotlin port of `AnnouncementStore` from
 * `lib/core/announce/announcement.dart`.
 *
 * Local, device-only store of received announcements backed by [SafeBox]. Keeps
 * history shown in the Notifications screen, per-id `seen` flags, and
 * `[id, timestamp]` tombstones so deleted notifications never resurrect.
 */
class AnnouncementStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _changes = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 64)
    val changes: kotlinx.coroutines.flow.SharedFlow<String> = _changes

    fun getRaw(boxKey: String): Any? = box[boxKey]

    private fun tombstone(id: String): String = hiveKey("deleted:$id")

    private fun key(id: String): String = hiveKey(id)

    fun isDeleted(id: String): Boolean = box.containsKey(tombstone(id))

    /** True when the id is stored OR was deleted ("already dealt with"). */
    fun has(id: String): Boolean = box.containsKey(key(id)) || isDeleted(id)

    fun saveNew(a: Announcement, receivedAt: Long) {
        if (has(a.id)) return
        val row = LinkedHashMap<String, Any?>(a.toMap())
        row["seen"] = false
        row["receivedAt"] = receivedAt
        val k = key(a.id)
        box.put(k, row)
        _changes.tryEmit(k)
    }

    private fun bury(id: String) {
        val tk = tombstone(id)
        box.put(tk, listOf(id, System.currentTimeMillis()))
        _changes.tryEmit(tk)
    }

    /** Deletes one notification for good. Returns the removed row for Undo. */
    fun remove(id: String): Map<String, Any?>? {
        val raw = box[key(id)]
        box.delete(key(id))
        bury(id)
        return (raw as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }
    }

    /** Deletes every notification. Returns them for Undo. */
    fun clearAll(): List<Map<String, Any?>> {
        val removed = ArrayList<Map<String, Any?>>()
        for (k in box.keys) {
            val raw = box[k] as? Map<*, *> ?: continue
            val id = (raw["id"] ?: k).toString()
            removed.add(raw.entries.associate { (ek, ev) -> ek.toString() to ev })
            box.delete(k)
            bury(id)
        }
        return removed
    }

    /** Undo: puts [raw] back and removes its tombstone. */
    fun putBack(raw: Map<*, *>) {
        val id = (raw["id"] ?: "").toString()
        if (id.isEmpty()) return
        val tk = tombstone(id)
        val k = key(id)
        box.delete(tk)
        box.put(k, raw.entries.associate { (ek, ev) -> ek.toString() to ev })
        _changes.tryEmit(tk)
        _changes.tryEmit(k)
    }

    fun markSeen(id: String) {
        val k = key(id)
        val raw = box[k] as? Map<*, *> ?: return
        if (raw["seen"] != true) {
            val updated = LinkedHashMap<String, Any?>()
            raw.forEach { (ek, ev) -> updated[ek.toString()] = ev }
            updated["seen"] = true
            box.put(k, updated)
            _changes.tryEmit(k)
        }
    }

    fun markAllSeen() {
        for (k in box.keys) {
            val raw = box[k] as? Map<*, *> ?: continue
            if (raw["seen"] != true) {
                val updated = LinkedHashMap<String, Any?>()
                raw.forEach { (ek, ev) -> updated[ek.toString()] = ev }
                updated["seen"] = true
                box.put(k, updated)
                _changes.tryEmit(k)
            }
        }
    }

    /** Received announcements, newest first (by `receivedAt`). */
    fun all(): List<Announcement> {
        val rows = box.values.filterIsInstance<Map<*, *>>()
            .sortedByDescending { (it["receivedAt"] as? Number)?.toLong() ?: 0L }
        return rows.map { Announcement.fromMap(it) }
    }

    fun isUnseen(id: String): Boolean {
        val raw = box[key(id)] as? Map<*, *> ?: return false
        return raw["seen"] != true
    }

    fun unseenCount(): Int =
        box.values.count { it is Map<*, *> && it["seen"] != true }

    // ── for backup ───────────────────────────────────────────────────────────

    fun rows(): List<Map<String, Any?>> =
        box.values.filterIsInstance<Map<*, *>>().map { raw ->
            raw.entries.associate { (k, v) -> k.toString() to v }
        }

    fun deletedIds(): List<String> =
        box.values.mapNotNull { raw ->
            if (raw is List<*> && raw.isNotEmpty() && raw[0] is String) raw[0] as String else null
        }

    fun restoreRow(row: Map<*, *>): Boolean {
        val clean = cleanRow(row)
        val id = clean["id"] as String
        val title = clean["title"] as String
        if (id.isEmpty() || title.isEmpty() || has(id)) return false
        val k = key(id)
        box.put(k, clean)
        _changes.tryEmit(k)
        return true
    }

    fun applyDeleted(id: String) {
        if (id.isEmpty() || isDeleted(id)) return
        box.delete(key(id))
        bury(id)
    }

    fun deletions(): List<Pair<String, Long>> =
        box.values.mapNotNull { raw ->
            if (raw is List<*> && raw.size >= 2 && raw[0] is String) {
                (raw[0] as String) to ((raw[1] as? Number)?.toLong() ?: 0L)
            } else {
                null
            }
        }

    fun applyDeletedAt(id: String, at: Long) {
        if (id.isEmpty()) return
        box.delete(key(id))
        val tk = tombstone(id)
        box.put(tk, listOf(id, at))
        _changes.tryEmit(tk)
    }

    fun clearLocal() = box.clear()

    companion object {
        const val BOX_NAME = "announcements"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        /** Sanitizes a backup or cloud row to known fields and safe types. */
        fun cleanRow(raw: Map<*, *>): Map<String, Any?> {
            fun str(k: String): String? {
                val v = raw[k]
                return if (v is String && v.isNotEmpty()) v else null
            }

            fun web(u: String?): String? =
                if (u != null && (u.startsWith("http://") || u.startsWith("https://"))) u else null

            val modeValue = raw["mode"] as? String
            val headers = raw["imageHeaders"]
            return linkedMapOf<String, Any?>().apply {
                put("id", (raw["id"] ?: "").toString())
                put("title", (raw["title"] ?: "").toString())
                put("body", (raw["body"] ?: "").toString())
                put("type", (raw["type"] ?: "info").toString())
                put("actionLabel", str("actionLabel"))
                put("actionUrl", web(str("actionUrl")))
                put("date", str("date"))
                put("imageUrl", str("imageUrl"))
                str("sourceId")?.let { put("sourceId", it) }
                str("showUrl")?.let { put("showUrl", it) }
                if (modeValue != null && ContentMode.entries.any { it.wireName == modeValue }) {
                    put("mode", modeValue)
                }
                if (headers is Map<*, *>) {
                    put(
                        "imageHeaders",
                        headers.entries.associate { (k, v) -> k.toString() to v.toString() },
                    )
                }
                put("seen", raw["seen"] == true)
                put("receivedAt", (raw["receivedAt"] as? Number)?.toLong() ?: 0L)
            }
        }
    }
}
