/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/my_list.dart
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
import com.example.core.logging.AppLogger
import com.example.core.models.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Return summary of [MyListStore.pushAllLocalToCloud]. */
data class MyListPushResult(
    val pushed: Int,
    val failed: Int,
)

/** Bridge carrier for tracker IDs extracted from a [MediaItem]. */
data class MyListTrackerIds(
    val malId: Int? = null,
    val anilistId: Int? = null,
    val tmdbId: Int? = null,
)

/**
 * Runtime hooks linking [MyListStore] to `ZmodeIds`, `MetadataRepository`, and
 * `trackerIdsFromItem` until `lib/core/zmode/` and `lib/core/tracker/` land.
 */
object MyListHooks {
    /** Returns the catalogue name for a ZMode show URL, or null when not a ZMode item. */
    @Volatile
    var resolveSavedFrom: (MediaItem) -> String? = { null }

    /** Extracts tracker IDs (MAL/AniList/TMDB) from a pulled cloud [MediaItem]. */
    @Volatile
    var trackerIdsFromItem: (MediaItem) -> MyListTrackerIds = { item ->
        MyListTrackerIds(
            malId = item.malId,
            anilistId = item.anilistId,
            tmdbId = item.tmdbId,
        )
    }
}

/**
 * Thin transport seam over the `mylist` / `profile_mylist` cloud table.
 * Implemented once `lib/core/supabase/cloud_postgrest.dart` lands.
 */
interface MyListRemote {
    suspend fun upsert(row: Map<String, Any?>)

    suspend fun deleteRow(
        userKey: String,
        sourceId: String,
        itemId: String,
        profileId: String? = null,
    )

    suspend fun listFor(userKey: String, profileId: String? = null): List<Map<String, Any?>>

    suspend fun currentVersion(userKey: String, profileId: String? = null): Long

    suspend fun changesFor(
        userKey: String,
        profileId: String? = null,
        afterVersion: Long,
        throughVersion: Long,
    ): List<Map<String, Any?>>

    suspend fun deletedKeysFor(userKey: String, profileId: String? = null): Set<String>

    companion object {
        const val PAGE_SIZE = 500
        const val TABLE = "mylist"
        const val TABLE_PROFILE = "profile_mylist"
        const val TABLE_SYNC_CLOCK = "mylist_sync_clock"
        const val TABLE_TOMBSTONES = "mylist_sync_tombstones"
        const val LIST_COLUMNS =
            "sync_id,sync_version,source_id,item_id,title,cover,cover_headers,url," +
                "type,status,added_at"
    }
}

/**
 * My List, backed by [SafeBox] for instant local reads and synced to the cloud
 * when signed in. Supports incremental versioned pulls, tombstones, and
 * persistent offline pending-add / pending-delete retry queues.
 */
class MyListStore(
    private val currentUserId: () -> String?,
    private val remote: MyListRemote? = null,
    private val statusOf: ((MediaItem) -> String?)? = null,
    private val onStatusPulled: ((key: String, statusName: String?) -> Unit)? = null,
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

    /** Bumped whenever contents change (toggle / cloud pull / clear). */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private fun itemKey(m: MediaItem, pid: String? = null): String =
        ListStatusStore.profileScopedKey(pid ?: profileId, hiveKey("${m.sourceId}::${m.id}"))

    private fun keyFromIds(sourceId: Any?, itemId: Any?, pid: String): String =
        ListStatusStore.profileScopedKey(pid, hiveKey("$sourceId::$itemId"))

    private fun deleteKey(sourceId: String, itemId: String): String = "$sourceId::$itemId"

    fun contains(m: MediaItem): Boolean = box.containsKey(itemKey(m))

    fun all(): List<MediaItem> = allFor(profileId)

    private fun allFor(pid: String): List<MediaItem> {
        val snapshot = box.toMap()
        val out = mutableListOf<MediaItem>()
        for ((k, v) in snapshot) {
            if (!profileOwnsKey(k, pid)) continue
            val map = v as? Map<*, *> ?: continue
            itemFromHive(map)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Uploads local list items to the cloud under the current account,
     * absent-only (never overwrites existing cloud rows or resurrects tombstones).
     */
    suspend fun pushAllLocalToCloud(): MyListPushResult {
        val r = remote ?: return MyListPushResult(pushed = 0, failed = 0)
        val uid = currentUserId() ?: return MyListPushResult(pushed = 0, failed = 0)
        val pid = profileId
        val cloudKeys = mutableSetOf<String>()
        val deletedKeys = mutableSetOf<String>()
        var readOk = true
        try {
            val remotePid = remoteProfileId(pid)
            for (row in r.listFor(uid, profileId = remotePid)) {
                cloudKeys.add(keyFromIds(row["source_id"], row["item_id"], pid))
            }
            deletedKeys.addAll(r.deletedKeysFor(uid, profileId = remotePid))
        } catch (_: Exception) {
            readOk = false
        }
        if (!readOk) return MyListPushResult(pushed = 0, failed = 1)
        var pushed = 0
        var failed = 0
        val pending = pendingKeys(pid)
        for (m in allFor(pid)) {
            val k = itemKey(m, pid)
            if (k in cloudKeys) continue
            if (deleteKey(m.sourceId, m.id) in deletedKeys && k !in pending) {
                continue
            }
            try {
                r.upsert(cloudRow(uid, m, pid))
                pushed++
            } catch (_: Exception) {
                failed++
            }
        }
        return MyListPushResult(pushed = pushed, failed = failed)
    }

    /**
     * One-time-per-account backfill before the first [pullFromCloud]. Flag is
     * set only when `failed == 0`.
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
     * Ensure [m] is in the list (no-op if already present or signed out).
     */
    suspend fun add(m: MediaItem) {
        if (currentUserId() == null) return
        if (box.containsKey(itemKey(m))) return
        toggle(m)
    }

    /** Records `savedAtMs` and (for ZMode items) `savedFrom` once on the way in. */
    private fun stamped(m: MediaItem): MediaItem {
        val withDate = if (m.savedAtMs != null) {
            m
        } else {
            m.copy(savedAtMs = System.currentTimeMillis())
        }
        if (withDate.savedFrom != null) return withDate
        val name = MyListHooks.resolveSavedFrom(withDate) ?: return withDate
        return withDate.copy(savedFrom = name)
    }

    /** Remove [m] from the list (no-op if absent). */
    suspend fun remove(m: MediaItem) {
        if (!box.containsKey(itemKey(m))) return
        toggle(m)
    }

    suspend fun toggle(m: MediaItem) {
        val pid = profileId
        val k = itemKey(m, pid)
        val adding = !box.containsKey(k)
        val uid = currentUserId()
        if (adding && uid == null) return
        if (adding) {
            box.put(k, stamped(m).toJson())
        } else {
            box.delete(k)
        }
        _revision.value++
        if (uid == null) {
            AppLogger.instance.log(
                "mylist cloud remove skipped: no signed-in account",
                level = "W",
            )
            return
        }
        val r = remote ?: return
        try {
            if (adding) {
                r.upsert(cloudRow(uid, m, pid))
                clearPendingDelete(m.sourceId, m.id, pid)
            } else {
                r.deleteRow(uid, m.sourceId, m.id, profileId = remoteProfileId(pid))
                clearPendingDelete(m.sourceId, m.id, pid)
            }
            clearPending(k, pid)
        } catch (e: Exception) {
            AppLogger.instance.log(
                "mylist cloud ${if (adding) "add" else "remove"} failed: $e",
                level = "E",
            )
            if (adding) {
                markPending(k, pid)
            } else {
                markPendingDelete(m.sourceId, m.id, pid)
            }
        }
    }

    private fun cloudRow(uid: String, m: MediaItem, pid: String): Map<String, Any?> {
        val storedSavedAt =
            ((box[itemKey(m, pid)] as? Map<*, *>)?.get("savedAtMs") as? Number)?.toLong()
        return linkedMapOf<String, Any?>(
            "user_key" to uid,
            "item_id" to m.id,
            "source_id" to m.sourceId,
            "title" to m.title,
            "cover" to m.cover,
            "cover_headers" to m.coverHeaders,
            "url" to m.url,
            "type" to m.type.wireValue,
            "status" to statusOf?.invoke(m),
            "added_at" to (storedSavedAt ?: m.savedAtMs ?: System.currentTimeMillis()),
        ).apply {
            if (pid != DEFAULT_PROFILE_ID) put("profile_id", pid)
        }
    }

    /** Best-effort push of [m]'s current local watch status to its cloud row. */
    suspend fun pushStatus(m: MediaItem) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = profileId
        try {
            r.upsert(cloudRow(uid, m, pid))
        } catch (_: Exception) {
            // best-effort
        }
    }

    // ── pending-sync retry queue ───────────────────────────────────────────────

    private fun metaKey(key: String, pid: String? = null): String =
        ListStatusStore.profileScopedKey(pid ?: profileId, key)

    private fun userSyncMetaKey(key: String, userId: String, pid: String): String =
        ListStatusStore.profileScopedKey(pid, "${metadataKey(key)}:${hiveKey(userId)}")

    private fun cursorKey(userId: String, pid: String): String =
        userSyncMetaKey(SYNC_CURSOR_PREFIX, userId, pid)

    fun pendingKeys(forProfileId: String? = null): Set<String> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptySet()
        val raw = openBoxSafelyBlocking(SYNC_META_BOX)[metaKey(PENDING_KEY, forProfileId)]
        return if (raw is List<*>) raw.map { it.toString() }.toSet() else emptySet()
    }

    private fun markPending(k: String, pid: String? = null) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val mk = metaKey(PENDING_KEY, pid)
        val s = pendingKeys(pid).toMutableSet()
        s.add(k)
        openBoxSafelyBlocking(SYNC_META_BOX).put(mk, s.toList())
    }

    private fun clearPending(k: String, pid: String? = null) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val mk = metaKey(PENDING_KEY, pid)
        val s = pendingKeys(pid).toMutableSet()
        if (s.remove(k)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(mk, s.toList())
        }
    }

    /** `sourceId::itemId` pairs whose cloud DELETE failed. */
    fun pendingDeleteKeys(forProfileId: String? = null): Set<String> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptySet()
        val raw = openBoxSafelyBlocking(SYNC_META_BOX)[metaKey(PENDING_DELETE_KEY, forProfileId)]
        return if (raw is List<*>) raw.map { it.toString() }.toSet() else emptySet()
    }

    private fun markPendingDelete(sourceId: String, itemId: String, pid: String? = null) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val mk = metaKey(PENDING_DELETE_KEY, pid)
        val s = pendingDeleteKeys(pid).toMutableSet()
        s.add(deleteKey(sourceId, itemId))
        openBoxSafelyBlocking(SYNC_META_BOX).put(mk, s.toList())
    }

    private fun clearPendingDelete(sourceId: String, itemId: String, pid: String? = null) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val mk = metaKey(PENDING_DELETE_KEY, pid)
        val s = pendingDeleteKeys(pid).toMutableSet()
        if (s.remove(deleteKey(sourceId, itemId))) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(mk, s.toList())
        }
    }

    /** Retries pending deletes and adds that failed during an earlier outage. */
    suspend fun retryPending() {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = profileId
        val pending = pendingKeys(pid)
        val pendingDeletes = pendingDeleteKeys(pid)
        if (pending.isEmpty() && pendingDeletes.isEmpty()) return

        for (raw in pendingDeletes) {
            val split = raw.indexOf("::")
            if (split <= 0) {
                clearPendingDelete(raw, "", pid)
                continue
            }
            val sourceId = raw.substring(0, split)
            val itemId = raw.substring(split + 2)
            try {
                r.deleteRow(uid, sourceId, itemId, profileId = remoteProfileId(pid))
                clearPendingDelete(sourceId, itemId, pid)
            } catch (_: Exception) {
                // keep pending, retry next launch
            }
        }

        for (k in pending) {
            val raw = box[k] as? Map<*, *>
            if (raw == null) {
                clearPending(k, pid)
                continue
            }
            val m = itemFromHive(raw) ?: continue
            try {
                r.upsert(cloudRow(uid, m, pid))
                clearPending(k, pid)
            } catch (_: Exception) {
                // keep pending, retry next launch
            }
        }
    }

    /**
     * Merges the signed-in user's cloud list into the local cache.
     * Uses incremental cursor sync when available, or full paged snapshot +
     * replay of concurrent changes on first sync / reset clock.
     */
    suspend fun pullFromCloud(forProfileId: String? = null) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = forProfileId ?: profileId
        val remotePid = remoteProfileId(pid)
        try {
            val meta = openBoxSafelyBlocking(SYNC_META_BOX)
            val ck = cursorKey(uid, pid)
            val cursor = (meta[ck] as? Number)?.toLong()
            val currentVersion = r.currentVersion(uid, profileId = remotePid)
            if (cursor != null && cursor <= currentVersion) {
                if (cursor < currentVersion) {
                    val changes = r.changesFor(
                        userKey = uid,
                        profileId = remotePid,
                        afterVersion = cursor,
                        throughVersion = currentVersion,
                    )
                    applyIncrementalChanges(changes, pid)
                    meta.put(ck, currentVersion)
                    _revision.value++
                }
                markPulled(pid, uid)
                return
            }
            // First sync or reset server clock: full snapshot + concurrent change replay.
            val rows = r.listFor(uid, profileId = remotePid)
            val throughVersion = r.currentVersion(uid, profileId = remotePid)
            val changes = r.changesFor(
                userKey = uid,
                profileId = remotePid,
                afterVersion = currentVersion,
                throughVersion = throughVersion,
            )
            val snapshot = mergeSnapshotAndChanges(rows, changes)
            applyFullSnapshot(snapshot, pid, uid)
            meta.put(ck, throughVersion)
            _revision.value++
            markPulled(pid, uid)
        } catch (_: Exception) {
            // keep whatever is local
        }
    }

    private fun mergeSnapshotAndChanges(
        rows: List<Map<String, Any?>>,
        changes: List<Map<String, Any?>>,
    ): Map<String, Map<String, Any?>> {
        val activeRows = LinkedHashMap<String, Map<String, Any?>>()
        val versions = HashMap<String, Long>()
        for (row in rows) {
            val k = deleteKey("${row["source_id"]}", "${row["item_id"]}")
            activeRows[k] = row
            versions[k] = (row["sync_version"] as? Number)?.toLong() ?: 0L
        }
        for (change in changes) {
            val row = change["row"] as? Map<*, *>
            @Suppress("UNCHECKED_CAST")
            val typedRow = row as? Map<String, Any?>
            val sourceId = typedRow?.get("source_id") ?: change["source_id"]
            val itemId = typedRow?.get("item_id") ?: change["item_id"]
            val k = deleteKey("$sourceId", "$itemId")
            val version = (change["sync_version"] as? Number)?.toLong() ?: continue
            if (version <= (versions[k] ?: -1L)) continue
            versions[k] = version
            if (change["deleted"] == true) {
                activeRows.remove(k)
            } else if (typedRow != null) {
                activeRows[k] = typedRow
            }
        }
        return activeRows
    }

    private fun applyFullSnapshot(
        rows: Map<String, Map<String, Any?>>,
        pid: String,
        uid: String,
    ) {
        val pendingDeletes = pendingDeleteKeys(pid)
        val cloudKeys = mutableSetOf<String>()
        for (row in rows.values) {
            cloudKeys.add(keyFromIds(row["source_id"], row["item_id"], pid))
            applyCloudRow(row, pid, pendingDeletes)
        }
        if (!seededFor(uid, pid)) return
        val pending = pendingKeys(pid)
        for (k in box.toMap().keys) {
            if (!profileOwnsKey(k, pid) || k in cloudKeys || k in pending) continue
            box.delete(k)
            onStatusPulled?.invoke(k, null)
        }
    }

    private fun applyIncrementalChanges(
        changes: List<Map<String, Any?>>,
        pid: String,
    ) {
        val pendingDeletes = pendingDeleteKeys(pid)
        val pendingAdds = pendingKeys(pid)
        for (change in changes) {
            @Suppress("UNCHECKED_CAST")
            val row = change["row"] as? Map<String, Any?>
            val sourceId = "${row?.get("source_id") ?: change["source_id"]}"
            val itemId = "${row?.get("item_id") ?: change["item_id"]}"
            if (change["deleted"] == true) {
                val k = keyFromIds(sourceId, itemId, pid)
                if (k !in pendingAdds) {
                    box.delete(k)
                    onStatusPulled?.invoke(k, null)
                }
            } else if (row != null) {
                applyCloudRow(row, pid, pendingDeletes)
            }
        }
    }

    private fun applyCloudRow(
        row: Map<String, Any?>,
        pid: String,
        pendingDeletes: Set<String>,
    ) {
        val sourceId = "${row["source_id"]}"
        val itemId = "${row["item_id"]}"
        if (deleteKey(sourceId, itemId) in pendingDeletes) return
        val coverHeaders = decodeCoverHeaders(row["cover_headers"])
        val existingSavedAt =
            ((box[keyFromIds(row["source_id"], row["item_id"], pid)] as? Map<*, *>)
                ?.get("savedAtMs"))
        val addedAtRaw = (row["added_at"] as? Number)?.toLong()
        val rawItem = linkedMapOf<String, Any?>(
            "id" to row["item_id"],
            "title" to row["title"],
            "cover" to row["cover"],
            "coverHeaders" to coverHeaders,
            "url" to row["url"],
            "type" to row["type"],
            "sourceId" to row["source_id"],
            "savedAtMs" to (existingSavedAt ?: if (addedAtRaw == 0L) null else addedAtRaw),
        )
        val decoded = try {
            MediaItem.fromJson(rawItem)
        } catch (_: Exception) {
            // Keep future/unknown types on disk so a later build can decode them.
            box.put(keyFromIds(row["source_id"], row["item_id"], pid), rawItem)
            return
        }
        val ids = MyListHooks.trackerIdsFromItem(decoded)
        val item = decoded.copy(
            malId = ids.malId,
            anilistId = ids.anilistId,
            tmdbId = ids.tmdbId,
        )
        val k = itemKey(item, pid)
        box.put(k, item.toJson())
        clearPending(k, pid)
        val cloudStatus = row["status"] as? String
        if (cloudStatus != null) {
            onStatusPulled?.invoke(k, cloudStatus)
        } else if (statusOf?.invoke(item) != null) {
            scope.launch { pushStatusForProfile(item, pid) }
        }
    }

    /** Pull from cloud only when the last pull is older than [maxAgeMs]. */
    suspend fun pullFromCloudIfStale(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        val uid = currentUserId() ?: return
        if (remote == null) return
        val pid = profileId
        val last = if (isBoxOpen(SYNC_META_BOX)) {
            (
                openBoxSafelyBlocking(SYNC_META_BOX)[userSyncMetaKey(SYNC_META_KEY, uid, pid)]
                    as? Number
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

    private suspend fun pushStatusForProfile(item: MediaItem, pid: String) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        try {
            r.upsert(cloudRow(uid, item, pid))
        } catch (_: Exception) {
            // best-effort
        }
    }

    private fun seededFor(uid: String, pid: String): Boolean {
        if (!isBoxOpen(SYNC_META_BOX)) return false
        val flag = ListStatusStore.profileScopedKey(pid, metadataKey("$SEED_FLAG_PREFIX$uid"))
        return openBoxSafelyBlocking(SYNC_META_BOX)[flag] == true
    }

    private fun markPulled(pid: String, uid: String) {
        if (isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(
                userSyncMetaKey(SYNC_META_KEY, uid, pid),
                System.currentTimeMillis(),
            )
        }
    }

    /** Wipe the local cache (on logout). */
    fun clearLocal() {
        box.clear()
        if (isBoxOpen(SYNC_META_BOX)) {
            val meta = openBoxSafelyBlocking(SYNC_META_BOX)
            for (k in meta.toMap().keys) {
                if (isMyListSyncMetaKey(k)) {
                    meta.delete(k)
                }
            }
            meta.delete(PENDING_KEY)
            meta.delete(PENDING_DELETE_KEY)
        }
        _revision.value++
    }

    companion object {
        const val BOX_NAME = "my_list"
        const val SYNC_META_BOX = "library_sync_meta"
        private const val SYNC_META_KEY = "mylist_lastPullMs"
        private const val SYNC_CURSOR_PREFIX = "mylist_sync_cursor"
        private const val PENDING_KEY = "mylist_pending"
        private const val PENDING_DELETE_KEY = "mylist_pending_delete"
        private const val SEED_FLAG_PREFIX = "mylist_seeded_"
        private const val DEFAULT_PROFILE_ID = "default"
        const val DEFAULT_MAX_AGE_MS = 12L * 60L * 60L * 1000L

        private fun isMyListSyncMetaKey(key: String): Boolean =
            key.contains(SYNC_META_KEY) || key.contains(SYNC_CURSOR_PREFIX)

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

        /**
         * Tolerant deserialiser for a stored [MediaItem]. Normalises nested
         * `coverHeaders` maps and returns null instead of throwing on unknown
         * future schemas so one row never breaks the entire list.
         */
        fun itemFromHive(raw: Map<*, *>): MediaItem? = try {
            val map = LinkedHashMap<String, Any?>(raw.size)
            for ((k, v) in raw) {
                if (k is String) map[k] = v
            }
            val headers = map["coverHeaders"]
            if (headers is Map<*, *>) {
                map["coverHeaders"] = headers.entries.associate { (k, v) ->
                    k.toString() to v.toString()
                }
            }
            MediaItem.fromJson(map)
        } catch (_: Exception) {
            null
        }

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
            if (!isBoxOpen(SYNC_META_BOX)) {
                openBoxSafely(SYNC_META_BOX)
            }
            // Quarantined box reopened empty: drop pull timestamps & cursors so
            // the next pull actually restores My List from cloud.
            if (BOX_NAME in quarantinedBoxes && isBoxOpen(SYNC_META_BOX)) {
                val meta = openBoxSafelyBlocking(SYNC_META_BOX)
                for (k in meta.toMap().keys) {
                    if (isMyListSyncMetaKey(k)) {
                        meta.delete(k)
                    }
                }
            }
        }
    }
}
