/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.tracker.MediaKind
import com.example.core.tracker.mediaKindFromName

/**
 * Local persistence for the AniList integration: implicit-grant access token
 * + signed-in viewer, auto-sync preference, kind-namespaced MAL->AniList id
 * cache, title->AniList id cache, total episode/chapter cache, high-water
 * scrobble mark, and offline pending scrobble queue. Backed by [SafeBox].
 */
class AniListStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    // ── Session ────────────────────────────────────────────────────────────────

    val token: String?
        get() = box["accessToken"] as? String

    val expiresAt: Long
        get() = (box["expiresAt"] as? Number)?.toLong() ?: 0L

    val hasValidToken: Boolean
        get() {
            val t = token
            if (t.isNullOrEmpty()) return false
            val exp = expiresAt
            return exp == 0L || System.currentTimeMillis() < exp
        }

    val viewerId: Int?
        get() = (box["viewerId"] as? Number)?.toInt()

    val viewerName: String?
        get() = box["viewerName"] as? String

    val viewerAvatar: String?
        get() = box["viewerAvatar"] as? String

    fun saveSession(token: String, expiresAt: Long) {
        box.put("accessToken", token)
        box.put("expiresAt", expiresAt)
    }

    fun saveViewer(id: Int, name: String, avatar: String? = null) {
        box.put("viewerId", id)
        box.put("viewerName", name)
        if (avatar == null) {
            box.delete("viewerAvatar")
        } else {
            box.put("viewerAvatar", avatar)
        }
    }

    /**
     * Forget the session + viewer (on disconnect). Keeps the auto-sync
     * preference and id cache so reconnecting doesn't re-resolve everything.
     */
    fun clearSession() {
        box.deleteAll(listOf("accessToken", "expiresAt", "viewerId", "viewerName", "viewerAvatar"))
    }

    // ── Session export/import (TV relay) ───────────────────────────────────────

    fun exportSession(): Map<String, Any?>? {
        val tok = box["accessToken"] as? String
        val vid = (box["viewerId"] as? Number)?.toInt()
        if (tok.isNullOrEmpty() || vid == null) return null
        return linkedMapOf(
            "accessToken" to tok,
            "expiresAt" to (box["expiresAt"] as? Number)?.toLong(),
            "viewerId" to vid,
            "viewerName" to box["viewerName"],
            "viewerAvatar" to box["viewerAvatar"],
        )
    }

    fun importSession(session: Map<String, Any?>) {
        box.putAll(
            linkedMapOf(
                "accessToken" to session["accessToken"],
                "expiresAt" to session["expiresAt"],
                "viewerId" to session["viewerId"],
                "viewerName" to session["viewerName"],
                "viewerAvatar" to session["viewerAvatar"],
            ),
        )
    }

    // ── Preferences ────────────────────────────────────────────────────────────

    var autoSync: Boolean
        get() = (box["autoSync"] as? Boolean) ?: true
        set(value) = box.put("autoSync", value)

    // ── Last sync diagnostic ───────────────────────────────────────────────────

    val lastSyncInfo: String?
        get() = box["lastSync"] as? String

    fun setLastSync(info: String) {
        box.put("lastSync", info)
    }

    // ── MAL -> AniList media id cache (namespaced by MediaKind) ───────────────

    private fun malMapKey(kind: MediaKind): String =
        if (kind == MediaKind.MANGA) "mal2al_manga" else "mal2al"

    private fun titleMapKey(kind: MediaKind): String =
        if (kind == MediaKind.MANGA) "title2al_manga" else "title2al"

    private fun epsMapKey(kind: MediaKind): String =
        if (kind == MediaKind.MANGA) "mediaEps_manga" else "mediaEps"

    fun cachedMediaId(malId: Int, kind: MediaKind = MediaKind.ANIME): Int? {
        val m = box[malMapKey(kind)] as? Map<*, *> ?: return null
        return (m["$malId"] as? Number)?.toInt()
    }

    fun cacheMediaId(malId: Int, mediaId: Int, kind: MediaKind = MediaKind.ANIME) {
        val key = malMapKey(kind)
        val m = copyStringMap(box[key])
        m["$malId"] = mediaId
        box.put(key, m)
    }

    // ── Title -> AniList media id cache ────────────────────────────────────────

    fun cachedMediaIdByTitle(key: String, kind: MediaKind = MediaKind.ANIME): Int? {
        val m = box[titleMapKey(kind)] as? Map<*, *> ?: return null
        return (m[key] as? Number)?.toInt()
    }

    fun cacheMediaIdByTitle(key: String, mediaId: Int, kind: MediaKind = MediaKind.ANIME) {
        val boxKey = titleMapKey(kind)
        val m = copyStringMap(box[boxKey])
        m[key] = mediaId
        box.put(boxKey, m)
    }

    // ── Total episodes/chapters per AniList media id ───────────────────────────

    fun cachedEpisodes(mediaId: Int, kind: MediaKind = MediaKind.ANIME): Int? {
        val m = box[epsMapKey(kind)] as? Map<*, *> ?: return null
        return (m["$mediaId"] as? Number)?.toInt()
    }

    fun cacheEpisodes(mediaId: Int, episodes: Int, kind: MediaKind = MediaKind.ANIME) {
        val key = epsMapKey(kind)
        val m = copyStringMap(box[key])
        m["$mediaId"] = episodes
        box.put(key, m)
    }

    // ── Scrobble high-water mark ───────────────────────────────────────────────

    fun scrobbledProgress(mediaId: Int): Int {
        val m = box["scrobbled"] as? Map<*, *> ?: return 0
        return (m["$mediaId"] as? Number)?.toInt() ?: 0
    }

    fun setScrobbledProgress(mediaId: Int, progress: Int) {
        val m = copyStringMap(box["scrobbled"])
        m["$mediaId"] = progress
        box.put("scrobbled", m)
    }

    // ── Offline scrobble queue ─────────────────────────────────────────────────

    val pendingScrobbles: List<Map<String, Any?>>
        get() {
            val raw = box["pending"] as? List<*> ?: return emptyList()
            val out = ArrayList<Map<String, Any?>>(raw.size)
            for (item in raw) {
                if (item is Map<*, *>) {
                    out.add(copyStringMap(item))
                }
            }
            return out
        }

    private fun writePending(list: List<Map<String, Any?>>) {
        box.put("pending", list)
    }

    fun queueScrobble(
        malId: Int? = null,
        title: String? = null,
        episode: Int,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ) {
        val key = pendingKey(malId, title, kind, novel)
        val list = pendingScrobbles.toMutableList()
        val idx = list.indexOfFirst { e ->
            pendingKey(
                (e["malId"] as? Number)?.toInt(),
                e["title"] as? String,
                rowKind(e),
                rowNovel(e),
            ) == key
        }
        val entry = linkedMapOf<String, Any?>(
            "malId" to malId,
            "title" to title,
            "episode" to episode,
            "kind" to kind.wireName,
            "novel" to novel,
        )
        if (idx >= 0) {
            val existingEp = (list[idx]["episode"] as? Number)?.toInt() ?: 0
            if (existingEp >= episode) return
            list[idx] = entry
        } else {
            list.add(entry)
        }
        writePending(list)
    }

    fun removePending(
        malId: Int? = null,
        title: String? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ) {
        val key = pendingKey(malId, title, kind, novel)
        val list = pendingScrobbles.toMutableList()
        val removed = list.removeAll { e ->
            pendingKey(
                (e["malId"] as? Number)?.toInt(),
                e["title"] as? String,
                rowKind(e),
                rowNovel(e),
            ) == key
        }
        if (removed) writePending(list)
    }

    companion object {
        const val BOX_NAME = "anilist"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        private fun copyStringMap(raw: Any?): LinkedHashMap<String, Any?> {
            val m = raw as? Map<*, *> ?: return LinkedHashMap()
            val out = LinkedHashMap<String, Any?>(m.size)
            for ((k, v) in m) {
                if (k is String) out[k] = v
            }
            return out
        }

        private fun pendingKey(
            malId: Int?,
            title: String?,
            kind: MediaKind,
            novel: Boolean = false,
        ): String {
            val novelSuffix = if (novel) ":novel" else ""
            val idPart = if (malId != null) {
                "mal:$malId"
            } else {
                "title:${title.orEmpty().lowercase()}"
            }
            return "${kind.wireName}$novelSuffix:$idPart"
        }

        private fun rowKind(e: Map<String, Any?>): MediaKind =
            mediaKindFromName(e["kind"] as? String)

        private fun rowNovel(e: Map<String, Any?>): Boolean =
            (e["novel"] as? Boolean) ?: false
    }
}
