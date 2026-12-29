/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/watch_history.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.hive.quarantinedBoxes
import com.example.core.playback.ListStatusStore
import com.example.core.poster_source.CustomPosterHistoryRef
import com.example.core.privacy.IncognitoMode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One Continue Watching / Watch History entry. */
data class HistoryEntry(
    val sourceId: String,
    override val showId: String,
    val showTitle: String,
    val cover: String? = null,
    val coverHeaders: Map<String, String>? = null,
    /**
     * Landscape episode thumbnail (16:9) for the Continue Watching card.
     * Local only (not cloud-synced).
     */
    val thumbnail: String? = null,
    override val showUrl: String,
    val category: String,
    val episodeId: String,
    val episodeNumber: Double?,
    val episodeUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    /** MyAnimeList id (anime), carried for AniList auto-scrobble on resume. */
    override val malId: Int? = null,
) : CustomPosterHistoryRef {
    val finished: Boolean
        get() = durationMs > 0L && positionMs >= durationMs * 0.92

    val progress: Double
        get() = if (durationMs == 0L) {
            0.0
        } else {
            (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        }
}

/** Return summary of [WatchHistory.pushAllLocalToCloud]. */
data class HistoryPushResult(
    val pushed: Int,
    val failed: Int,
)

/**
 * Thin transport seam over the cloud `history` / `profile_history` table.
 * Implemented once `lib/core/supabase/cloud_postgrest.dart` lands.
 */
interface HistoryRemote {
    suspend fun upsert(row: Map<String, Any?>)

    suspend fun getFor(
        userKey: String,
        profileId: String? = null,
        sourceId: String,
        showId: String,
    ): Map<String, Any?>?

    suspend fun deleteRow(
        userKey: String,
        sourceId: String,
        showId: String,
        profileId: String? = null,
    )

    /** Delete every history row for [userKey] — used by "Clear history". */
    suspend fun deleteAllFor(userKey: String, profileId: String? = null)

    suspend fun listFor(userKey: String, profileId: String? = null): List<Map<String, Any?>>

    suspend fun pageFor(
        userKey: String,
        profileId: String? = null,
        offset: Int,
    ): List<Map<String, Any?>>

    companion object {
        const val PAGE_SIZE = 200
        const val SEED_PAGE_SIZE = 1000
        const val HISTORY_COLUMNS =
            "source_id,show_id,show_title,cover,cover_headers,show_url,category," +
                "episode_id,episode_number,episode_url,position_ms,duration_ms," +
                "updated_at,mal_id"
    }
}

/**
 * Continue Watching & Watch History, backed by [SafeBox] for instant local
 * reads and synced to the cloud when signed in. Cloud writes are throttled
 * per show (2 min) unless `flush = true`.
 */
class WatchHistory(
    private val currentUserId: () -> String?,
    private val remote: HistoryRemote? = null,
    private val currentProfileId: (() -> String?)? = null,
    private val backendNamespace: String = "",
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private fun metadataKey(key: String): String =
        if (backendNamespace.isEmpty()) key else "${key}_$backendNamespace"

    private val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private fun remoteProfileId(id: String): String? =
        if (id == DEFAULT_PROFILE_ID) null else id

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val lastCloudPush = ConcurrentHashMap<String, Long>()
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun key(sourceId: String, showId: String, pid: String? = null): String =
        ListStatusStore.profileScopedKey(pid ?: profileId, hiveKey("$sourceId::$showId"))

    private fun cloudPageKey(userId: String, pid: String): String {
        val ns = if (backendNamespace.isEmpty()) "" else "vps:"
        return ListStatusStore.profileScopedKey(pid, "$CLOUD_PAGE_PREFIX$ns${hiveKey(userId)}")
    }

    private fun pendingMetaKey(pid: String? = null): String =
        ListStatusStore.profileScopedKey(pid ?: profileId, PENDING_KEY)

    fun pendingKeys(forProfileId: String? = null): Set<String> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptySet()
        val raw = openBoxSafelyBlocking(SYNC_META_BOX)[pendingMetaKey(forProfileId)]
        return if (raw is List<*>) raw.map { it.toString() }.toSet() else emptySet()
    }

    private fun markPending(entryKey: String, pid: String) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val pending = pendingKeys(pid).toMutableSet()
        pending.add(entryKey)
        openBoxSafelyBlocking(SYNC_META_BOX).put(pendingMetaKey(pid), pending.toList())
    }

    private fun clearPending(entryKey: String, pid: String) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val pending = pendingKeys(pid).toMutableSet()
        if (pending.remove(entryKey)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(pendingMetaKey(pid), pending.toList())
        }
    }

    private fun cloudPageState(userId: String, pid: String): Map<*, *> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptyMap<Any?, Any?>()
        val state = openBoxSafelyBlocking(SYNC_META_BOX)[cloudPageKey(userId, pid)]
        return state as? Map<*, *> ?: emptyMap<Any?, Any?>()
    }

    fun hasMoreCloudPages(forProfileId: String? = null): Boolean {
        val uid = currentUserId() ?: return false
        val pid = forProfileId ?: profileId
        return cloudPageState(uid, pid)["hasMore"] as? Boolean ?: true
    }

    private fun saveCloudPageState(
        userId: String,
        pid: String,
        offset: Int,
        hasMore: Boolean,
    ) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        openBoxSafelyBlocking(SYNC_META_BOX).put(
            cloudPageKey(userId, pid),
            linkedMapOf("offset" to offset, "hasMore" to hasMore),
        )
    }

    /**
     * Persist progress. Local write is immediate (instant resume); cloud push
     * is throttled unless [flush] is true (pause, stop, episode change, close).
     */
    suspend fun save(e: HistoryEntry, flush: Boolean = false) {
        if (IncognitoMode.on) return
        val pid = profileId
        val entryKey = key(e.sourceId, e.showId, pid)
        box.put(
            entryKey,
            linkedMapOf<String, Any?>(
                "sourceId" to e.sourceId,
                "showId" to e.showId,
                "showTitle" to e.showTitle,
                "cover" to e.cover,
                "coverHeaders" to e.coverHeaders,
                "thumbnail" to e.thumbnail,
                "showUrl" to e.showUrl,
                "category" to e.category,
                "episodeId" to e.episodeId,
                "episodeNumber" to e.episodeNumber,
                "episodeUrl" to e.episodeUrl,
                "positionMs" to e.positionMs,
                "durationMs" to e.durationMs,
                "updatedAt" to e.updatedAt,
                "malId" to e.malId,
            ),
        )
        _revision.value += 1
        if (flush) {
            pushToCloud(entryKey, e, pid, force = true)
        } else {
            scope.launch { pushToCloud(entryKey, e, pid, force = false) }
        }
    }

    private fun rowFor(uid: String, e: HistoryEntry, pid: String): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "user_key" to uid,
            "source_id" to e.sourceId,
            "show_id" to e.showId,
            "show_title" to e.showTitle,
            "cover" to e.cover,
            "cover_headers" to e.coverHeaders,
            "show_url" to e.showUrl,
            "category" to e.category,
            "episode_id" to e.episodeId,
            "episode_number" to e.episodeNumber,
            "episode_url" to e.episodeUrl,
            "position_ms" to e.positionMs,
            "duration_ms" to e.durationMs,
            "updated_at" to e.updatedAt,
            "mal_id" to e.malId?.toString(),
        ).apply {
            if (pid != DEFAULT_PROFILE_ID) put("profile_id", pid)
        }

    private suspend fun pushToCloud(
        entryKey: String,
        e: HistoryEntry,
        pid: String,
        force: Boolean = false,
    ) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val now = System.currentTimeMillis()
        val last = lastCloudPush[entryKey] ?: 0L
        if (!force && now - last < CLOUD_THROTTLE_MS) return
        lastCloudPush[entryKey] = now
        markPending(entryKey, pid)
        try {
            coroutineScope {
                r.upsert(rowFor(uid, e, pid))
            }
            if (matchesLocalEntry(entryKey, e)) clearPending(entryKey, pid)
        } catch (_: Exception) {
            // best-effort; kept pending for retryPending()
        }
    }

    private fun matchesLocalEntry(entryKey: String, entry: HistoryEntry): Boolean {
        val raw = box[entryKey] as? Map<*, *> ?: return false
        return (raw["updatedAt"] as? Number)?.toLong() == entry.updatedAt &&
            raw["episodeId"] == entry.episodeId &&
            (raw["positionMs"] as? Number)?.toLong() == entry.positionMs &&
            (raw["durationMs"] as? Number)?.toLong() == entry.durationMs
    }

    /**
     * Retry only rows whose last cloud upsert failed. The local box row is the
     * payload source so repeated saves collapse to the newest progress.
     */
    suspend fun retryPending() {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = profileId
        for (entryKey in pendingKeys(pid)) {
            val raw = box[entryKey] as? Map<*, *>
            if (raw == null) {
                clearPending(entryKey, pid)
                continue
            }
            try {
                val entry = fromMap(raw) ?: continue
                val cloud = r.getFor(
                    userKey = uid,
                    profileId = remoteProfileId(pid),
                    sourceId = entry.sourceId,
                    showId = entry.showId,
                )
                val cloudUpdated = (cloud?.get("updated_at") as? Number)?.toLong() ?: -1L
                if (cloud != null && cloudUpdated > entry.updatedAt) {
                    mergeCloudRows(listOf(cloud), pid)
                    val currentUpdated =
                        ((box[entryKey] as? Map<*, *>)?.get("updatedAt") as? Number)?.toLong()
                            ?: -1L
                    if (currentUpdated == cloudUpdated) {
                        clearPending(entryKey, pid)
                    }
                    continue
                }
                r.upsert(rowFor(uid, entry, pid))
                if (matchesLocalEntry(entryKey, entry)) clearPending(entryKey, pid)
            } catch (_: Exception) {
                // keep pending for a later attempt
            }
        }
    }

    private fun fromMap(raw: Map<*, *>): HistoryEntry? {
        val sourceId = raw["sourceId"] as? String ?: return null
        val showId = raw["showId"] as? String ?: return null
        val headersRaw = raw["coverHeaders"]
        val headers = if (headersRaw is Map<*, *>) {
            headersRaw.entries.associate { (k, v) -> k.toString() to v.toString() }
        } else {
            null
        }
        return HistoryEntry(
            sourceId = sourceId,
            showId = showId,
            showTitle = raw["showTitle"] as? String ?: "",
            cover = raw["cover"] as? String,
            coverHeaders = headers,
            thumbnail = raw["thumbnail"] as? String,
            showUrl = raw["showUrl"] as? String ?: "",
            category = raw["category"] as? String ?: "sub",
            episodeId = raw["episodeId"] as? String ?: "",
            episodeNumber = (raw["episodeNumber"] as? Number)?.toDouble(),
            episodeUrl = raw["episodeUrl"] as? String ?: "",
            positionMs = (raw["positionMs"] as? Number)?.toLong() ?: 0L,
            durationMs = (raw["durationMs"] as? Number)?.toLong() ?: 0L,
            updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: 0L,
            malId = (raw["malId"] as? Number)?.toInt(),
        )
    }

    /** Newest-first, excluding finished episodes (the Continue Watching feed). */
    fun recent(limit: Int = 20): List<HistoryEntry> =
        entriesFor(profileId)
            .filter { !it.finished }
            .sortedByDescending { it.updatedAt }
            .take(limit)

    /** Every watched show, newest-first, including finished ones. */
    fun all(): List<HistoryEntry> =
        entriesFor(profileId).sortedByDescending { it.updatedAt }

    private fun entriesFor(pid: String): List<HistoryEntry> {
        val snapshot = box.toMap()
        val out = mutableListOf<HistoryEntry>()
        for ((k, v) in snapshot) {
            if (!profileOwnsKey(k, pid)) continue
            val map = v as? Map<*, *> ?: continue
            fromMap(map)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Uploads local history to the cloud under the current account, newest-wins.
     * Additive — deletes nothing. Returns counts of pushed and failed rows.
     */
    suspend fun pushAllLocalToCloud(): HistoryPushResult {
        val r = remote ?: return HistoryPushResult(pushed = 0, failed = 0)
        val uid = currentUserId() ?: return HistoryPushResult(pushed = 0, failed = 0)
        val pid = profileId
        val cloudTimes = HashMap<String, Long>()
        var readOk = true
        try {
            for (m in r.listFor(uid, profileId = remoteProfileId(pid))) {
                val entryKey = key("${m["source_id"]}", "${m["show_id"]}", pid)
                cloudTimes[entryKey] = (m["updated_at"] as? Number)?.toLong() ?: 0L
            }
        } catch (_: Exception) {
            readOk = false
        }
        var pushed = 0
        var failed = 0
        for (e in entriesFor(pid)) {
            val entryKey = key(e.sourceId, e.showId, pid)
            val cloudT = cloudTimes[entryKey]
            if (cloudT != null && cloudT >= e.updatedAt) continue
            try {
                r.upsert(rowFor(uid, e, pid))
                pushed++
                if (matchesLocalEntry(entryKey, e)) clearPending(entryKey, pid)
            } catch (_: Exception) {
                failed++
            }
        }
        if (!readOk) failed++
        return HistoryPushResult(pushed = pushed, failed = failed)
    }

    /**
     * One-time-per-account backfill before the first [pullFromCloud]. Guarded
     * by a per-account flag in [SYNC_META_BOX]; set only when `failed == 0`.
     */
    suspend fun seedCloudIfNeeded() {
        val uid = currentUserId() ?: return
        if (!isBoxOpen(SYNC_META_BOX)) return
        val meta = openBoxSafelyBlocking(SYNC_META_BOX)
        val pid = profileId
        val flag = ListStatusStore.profileScopedKey(pid, metadataKey("$SEED_FLAG_PREFIX$uid"))
        if (meta[flag] == true) return
        val result = pushAllLocalToCloud()
        if (result.failed == 0) meta.put(flag, true)
    }

    /**
     * Merges the signed-in user's cloud history into the local cache,
     * newest-wins and non-destructive.
     */
    suspend fun pullFromCloud(forProfileId: String? = null) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = forProfileId ?: profileId
        try {
            val rows = r.pageFor(
                userKey = uid,
                profileId = remoteProfileId(pid),
                offset = 0,
            )
            mergeCloudRows(rows, pid)
            val pageState = cloudPageState(uid, pid)
            val oldOffset = (pageState["offset"] as? Number)?.toInt() ?: 0
            saveCloudPageState(
                userId = uid,
                pid = pid,
                offset = if (oldOffset < rows.size) rows.size else oldOffset,
                hasMore = rows.size == HistoryRemote.PAGE_SIZE,
            )
            markPulled(pid)
        } catch (_: Exception) {
            // keep local
        }
    }

    suspend fun loadMoreFromCloud(forProfileId: String? = null): Boolean {
        val r = remote ?: return false
        val uid = currentUserId() ?: return false
        val pid = forProfileId ?: profileId
        val state = cloudPageState(uid, pid)
        if (state["hasMore"] == false) return false
        val offset = (state["offset"] as? Number)?.toInt() ?: 0
        return try {
            val rows = r.pageFor(
                userKey = uid,
                profileId = remoteProfileId(pid),
                offset = offset,
            )
            mergeCloudRows(rows, pid)
            saveCloudPageState(
                userId = uid,
                pid = pid,
                offset = offset + rows.size,
                hasMore = rows.size == HistoryRemote.PAGE_SIZE,
            )
            rows.size == HistoryRemote.PAGE_SIZE
        } catch (_: Exception) {
            true // Keep cursor so next scroll retries.
        }
    }

    private fun mergeCloudRows(rows: List<Map<String, Any?>>, pid: String) {
        for (m in rows) {
            val entryKey = key("${m["source_id"]}", "${m["show_id"]}", pid)
            val cloudUpdated = (m["updated_at"] as? Number)?.toLong() ?: 0L
            val localUpdated =
                ((box[entryKey] as? Map<*, *>)?.get("updatedAt") as? Number)?.toLong() ?: -1L
            if (cloudUpdated <= localUpdated) continue
            val headers = decodeCoverHeaders(m["cover_headers"])
            box.put(
                entryKey,
                linkedMapOf<String, Any?>(
                    "sourceId" to m["source_id"],
                    "showId" to m["show_id"],
                    "showTitle" to m["show_title"],
                    "cover" to m["cover"],
                    "coverHeaders" to headers,
                    "showUrl" to m["show_url"],
                    "category" to m["category"],
                    "episodeId" to m["episode_id"],
                    "episodeNumber" to m["episode_number"],
                    "episodeUrl" to m["episode_url"],
                    "positionMs" to m["position_ms"],
                    "durationMs" to m["duration_ms"],
                    "updatedAt" to m["updated_at"],
                    "malId" to m["mal_id"]?.toString()?.toIntOrNull(),
                ),
            )
            clearPending(entryKey, pid)
        }
        if (rows.isNotEmpty()) _revision.value += 1
    }

    /** Removes a single show locally and (when signed in) from the cloud. */
    suspend fun remove(sourceId: String, showId: String) {
        val pid = profileId
        val entryKey = key(sourceId, showId, pid)
        box.delete(entryKey)
        lastCloudPush.remove(entryKey)
        clearPending(entryKey, pid)
        _revision.value += 1
        val r = remote ?: return
        val uid = currentUserId() ?: return
        try {
            r.deleteRow(uid, sourceId, showId, profileId = remoteProfileId(pid))
        } catch (_: Exception) {
            // best-effort
        }
    }

    /** Pulls from cloud only when the last pull is older than [maxAgeMs]. */
    suspend fun pullFromCloudIfStale(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        if (currentUserId() == null || remote == null) return
        val pid = profileId
        val last = if (isBoxOpen(SYNC_META_BOX)) {
            (
                openBoxSafelyBlocking(SYNC_META_BOX)[
                    ListStatusStore.profileScopedKey(pid, metadataKey(SYNC_META_KEY)),
                ] as? Number
                )?.toLong()
        } else {
            null
        }
        if (last != null) {
            val age = System.currentTimeMillis() - last
            if (age in 0 until maxAgeMs) return
        }
        pullFromCloud(forProfileId = pid)
    }

    private fun markPulled(pid: String) {
        if (isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(
                ListStatusStore.profileScopedKey(pid, metadataKey(SYNC_META_KEY)),
                System.currentTimeMillis(),
            )
        }
    }

    /** Drops local cache only (logout). Cloud copy survives. */
    fun clearLocal() {
        box.clear()
        if (isBoxOpen(SYNC_META_BOX)) {
            val meta = openBoxSafelyBlocking(SYNC_META_BOX)
            meta.delete(SYNC_META_KEY)
            for (k in meta.toMap().keys) {
                if (k.startsWith("p:") ||
                    k.contains(CLOUD_PAGE_PREFIX) ||
                    k.contains(PENDING_KEY)
                ) {
                    meta.delete(k)
                }
            }
        }
    }

    /** User-initiated "Clear history": deletes cloud rows first, then local. */
    suspend fun clearAll() {
        val uid = currentUserId()
        val pid = profileId
        if (uid != null && remote != null) {
            try {
                remote.deleteAllFor(uid, profileId = remoteProfileId(pid))
            } catch (_: Exception) {
                // best-effort — local still clears
            }
        }
        lastCloudPush.clear()
        for (k in box.toMap().keys) {
            if (profileOwnsKey(k, pid)) box.delete(k)
        }
        if (isBoxOpen(SYNC_META_BOX)) {
            val meta = openBoxSafelyBlocking(SYNC_META_BOX)
            meta.delete(ListStatusStore.profileScopedKey(pid, metadataKey(SYNC_META_KEY)))
            meta.delete(pendingMetaKey(pid))
            if (uid != null) {
                meta.delete(cloudPageKey(uid, pid))
            }
        }
        _revision.value += 1
    }

    companion object {
        const val BOX_NAME = "watch_history"
        const val SYNC_META_BOX = "library_sync_meta"
        private const val CLOUD_THROTTLE_MS = 120_000L
        private const val SYNC_META_KEY = "history_lastPullMs"
        private const val CLOUD_PAGE_PREFIX = "watch_history_page:"
        private const val PENDING_KEY = "watch_history_pending"
        private const val SEED_FLAG_PREFIX = "history_seeded_"
        private const val DEFAULT_PROFILE_ID = "default"
        const val DEFAULT_MAX_AGE_MS = 12L * 60L * 60L * 1000L

        private fun profileScopePrefix(profileId: String): String =
            "p:${hiveKey(profileId, maxBytes = 96)}::"

        private fun profileOwnsKey(key: String, profileId: String): Boolean =
            if (profileId == DEFAULT_PROFILE_ID) {
                !key.startsWith("p:")
            } else {
                key.startsWith(profileScopePrefix(profileId))
            }

        private fun decodeCoverHeaders(raw: Any?): Map<String, String>? = when (raw) {
            is Map<*, *> -> raw.entries.associate { (k, v) -> k.toString() to v.toString() }
            is String -> runCatching {
                val obj = JSONObject(raw)
                val out = LinkedHashMap<String, String>(obj.length())
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    out[k] = obj.opt(k)?.toString().orEmpty()
                }
                out
            }.getOrNull()
            else -> null
        }

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
            if (!isBoxOpen(SYNC_META_BOX)) {
                openBoxSafely(SYNC_META_BOX)
            }
            // If watch_history was quarantined & reopened empty, clear pull throttle
            // so the next cloud pull restores history instead of skipping.
            if (BOX_NAME in quarantinedBoxes && isBoxOpen(SYNC_META_BOX)) {
                val meta = openBoxSafelyBlocking(SYNC_META_BOX)
                meta.delete(SYNC_META_KEY)
                for (k in meta.toMap().keys) {
                    if (k.contains(CLOUD_PAGE_PREFIX) ||
                        k.contains(PENDING_KEY) ||
                        k.contains(SYNC_META_KEY)
                    ) {
                        meta.delete(k)
                    }
                }
            }
        }
    }
}
