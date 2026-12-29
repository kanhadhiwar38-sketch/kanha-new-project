/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/read_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.playback.ListStatusStore
import com.example.core.privacy.IncognitoMode

data class ReadMark(
    val pos: Int,
    val total: Int,
)

data class FinishedReadSummary(
    val count: Int,
    val shows: Set<String>,
)

/**
 * Local per-`(sourceId, showId, chapterId)` reading positions and bookmarks.
 *
 * Convention:
 * - manga: `pos` = page index, `total` = page count.
 * - novel: `pos` = scroll permille (`0..1000`), `total` = `1000`.
 */
class ReadStore(
    private val currentProfileId: (() -> String?)? = null,
    var onChapterFinished: (() -> Unit)? = null,
) {
    private val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    // Key includes SHOW because chapter ids can repeat across titles.
    private fun key(sourceId: String, showId: String, chapterId: String): String =
        ListStatusStore.profileScopedKey(profileId, hiveKey("$sourceId::$showId::$chapterId"))

    private fun bookmarkKey(sourceId: String, showId: String, chapterId: String): String =
        ListStatusStore.profileScopedKey(
            profileId,
            "bookmark:${hiveKey("$sourceId::$showId::$chapterId", maxBytes = 0)}",
        )

    fun isBookmarked(sourceId: String, showId: String, chapterId: String): Boolean =
        isBoxOpen(BOX_NAME) && box.containsKey(bookmarkKey(sourceId, showId, chapterId))

    fun setBookmarked(
        sourceId: String,
        showId: String,
        chapterId: String,
        bookmarked: Boolean,
    ) {
        val k = bookmarkKey(sourceId, showId, chapterId)
        if (bookmarked) {
            box.put(k, emptyMap<String, Any?>())
        } else {
            box.delete(k)
        }
    }

    fun save(
        sourceId: String,
        showId: String,
        chapterId: String,
        pos: Int,
        total: Int,
        sentenceIndex: Int? = null,
    ) {
        if (IncognitoMode.on) return
        val k = key(sourceId, showId, chapterId)
        val prev = box[k] as? Map<*, *>
        val wasMarkedRead = prev?.get("read") == true
        val wasFinished = countsAsRead(
            (prev?.get("pos") as? Number)?.toInt() ?: 0,
            (prev?.get("total") as? Number)?.toInt() ?: 0,
        )
        val sentence = sentenceIndex ?: (prev?.get("sentenceIndex") as? Number)?.toInt()
        val map = linkedMapOf<String, Any?>(
            "pos" to pos,
            "total" to total,
        )
        if (wasMarkedRead) map["read"] = true
        if (sentence != null) map["sentenceIndex"] = sentence
        box.put(k, map)
        if (!wasMarkedRead && !wasFinished && countsAsRead(pos, total)) {
            onChapterFinished?.invoke()
        }
    }

    fun get(sourceId: String, showId: String, chapterId: String): ReadMark? {
        val raw = box[key(sourceId, showId, chapterId)] as? Map<*, *> ?: return null
        return ReadMark(
            pos = (raw["pos"] as? Number)?.toInt() ?: 0,
            total = (raw["total"] as? Number)?.toInt() ?: 0,
        )
    }

    fun sentenceIndex(sourceId: String, showId: String, chapterId: String): Int? =
        ((box[key(sourceId, showId, chapterId)] as? Map<*, *>)?.get("sentenceIndex") as? Number)
            ?.toInt()

    /**
     * Hand-marks a chapter read/unread from the chapter list's long-press menu.
     * Runs even in incognito because it is an explicit user action.
     */
    fun setRead(
        sourceId: String,
        showId: String,
        chapterId: String,
        read: Boolean,
    ) {
        val k = key(sourceId, showId, chapterId)
        val raw = box[k] as? Map<*, *>
        val m = LinkedHashMap<String, Any?>()
        if (raw != null) {
            for ((ek, ev) in raw) {
                if (ek is String) m[ek] = ev
            }
        }
        if (read) {
            m["read"] = true
        } else {
            m.remove("read")
            m.remove("sentenceIndex")
            m["pos"] = 0
        }
        box.put(k, m)
    }

    fun finished(sourceId: String, showId: String, chapterId: String): Boolean {
        val raw = box[key(sourceId, showId, chapterId)] as? Map<*, *>
        if (raw != null && raw["read"] == true) return true
        val mark = get(sourceId, showId, chapterId) ?: return false
        return readByPosition(mark.pos, mark.total)
    }

    /**
     * One pass over this profile's positions: how many chapters were read to
     * the end (excluding hand-marked ones) and `sourceId::showId` for every
     * title with at least one finished chapter.
     */
    fun finishedSummary(): FinishedReadSummary {
        if (!isBoxOpen(BOX_NAME)) return FinishedReadSummary(0, emptySet())
        val pid = profileId
        val prefix = if (pid == DEFAULT_PROFILE_ID) "" else profileScopePrefix(pid)
        var count = 0
        val shows = LinkedHashSet<String>()
        for (k in box.keys) {
            if (!profileOwnsKey(k, pid)) continue
            val m = box[k] as? Map<*, *> ?: continue
            if (m["read"] == true) continue
            val pos = (m["pos"] as? Number)?.toInt() ?: 0
            val total = (m["total"] as? Number)?.toInt() ?: 0
            if (!countsAsRead(pos, total)) continue
            count++
            val parts = k.substring(prefix.length).split("::")
            if (parts.size >= 3) {
                shows.add("${parts[0]}::${parts[1]}")
            }
        }
        return FinishedReadSummary(count = count, shows = shows)
    }

    companion object {
        const val BOX_NAME = "read_positions"
        private const val DEFAULT_PROFILE_ID = "default"

        private fun profileScopePrefix(profileId: String): String =
            "p:${hiveKey(profileId, maxBytes = 96)}::"

        private fun profileOwnsKey(key: String, profileId: String): Boolean =
            if (profileId == DEFAULT_PROFILE_ID) {
                !key.startsWith("p:")
            } else {
                key.startsWith(profileScopePrefix(profileId))
            }

        /** A 1-page chapter is finished on open — skip for read stats. */
        internal fun countsAsRead(pos: Int, total: Int): Boolean =
            total >= 2 && readByPosition(pos, total)

        internal fun readByPosition(pos: Int, total: Int): Boolean {
            if (total <= 0) return false
            if (total == 1000) return pos >= 950
            val last = total - 1
            return pos >= last || pos >= last * 0.95
        }

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
