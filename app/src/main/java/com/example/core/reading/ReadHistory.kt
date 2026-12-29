/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/read_history.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.hive.quarantinedBoxes
import com.example.core.models.ProviderType
import com.example.core.playback.ListStatusStore
import com.example.core.privacy.IncognitoMode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val CANONICAL_MAL_ID_REGEX = Regex("^mal:(\\d+)$")
private val CANONICAL_ZMODE_ID_REGEX = Regex("^(?:al|mal):\\d+$")

/**
 * Parse a persisted [ReadEntry.type] name. Legacy fieldless rows default to
 * [ProviderType.NOVEL] to preserve original routing behavior.
 */
fun readEntryTypeFromName(name: String?): ProviderType =
    if (name == ProviderType.MANGA.wireValue || name == ProviderType.MANGA.name) {
        ProviderType.MANGA
    } else {
        ProviderType.NOVEL
    }

/**
 * Pluggable `zmode` ID helpers wired once `lib/core/zmode/zmode_ids.dart` lands.
 */
object ReadHistoryZmodeHooks {
    @Volatile
    var isZUrl: (String) -> Boolean = { it.startsWith("zm://") }

    @Volatile
    var canonicalShowUrl: (type: ProviderType, canonicalId: String) -> String =
        { type, canonicalId -> "zm://${type.wireValue}/$canonicalId" }
}

/**
 * Show URL written onto new reading-history rows. Prefers the metadata (`zm://`)
 * URL so Continue Reading cards reopen metadata detail when available.
 */
fun preferredHistoryUrl(
    type: ProviderType,
    malId: Int? = null,
    showId: String? = null,
    showUrl: String? = null,
): String {
    if (!showUrl.isNullOrEmpty() && ReadHistoryZmodeHooks.isZUrl(showUrl)) {
        return showUrl
    }
    if (type == ProviderType.MANGA || type == ProviderType.NOVEL) {
        if (malId != null) {
            return ReadHistoryZmodeHooks.canonicalShowUrl(type, "mal:$malId")
        }
        if (showId != null && CANONICAL_ZMODE_ID_REGEX.matches(showId)) {
            return ReadHistoryZmodeHooks.canonicalShowUrl(type, showId)
        }
    }
    return showUrl ?: showId ?: ""
}

/** One Continue Reading / Reading History entry. */
data class ReadEntry(
    val sourceId: String,
    val showId: String,
    val showUrl: String? = null,
    val title: String,
    val cover: String? = null,
    val chapterId: String,
    val chapterNumber: Double? = null,
    val chapterUrl: String,
    val pos: Int,
    val total: Int,
    val updatedMs: Long,
    val type: ProviderType,
    val malId: Int? = null,
) {
    /** [malId], else the id inside a canonical `mal:N` [showId]. */
    val commentMalId: Int?
        get() = malId ?: CANONICAL_MAL_ID_REGEX.matchEntire(showId)?.groupValues?.get(1)?.toIntOrNull()

    /** URL used to reopen the title's detail page (recovering canonical `zm://` when missing). */
    val detailUrl: String
        get() {
            if (!showUrl.isNullOrEmpty()) return showUrl
            if ((type == ProviderType.MANGA || type == ProviderType.NOVEL) &&
                CANONICAL_ZMODE_ID_REGEX.matches(showId)
            ) {
                return ReadHistoryZmodeHooks.canonicalShowUrl(type, showId)
            }
            return showId
        }

    /** Same finished rule as [ReadStore]. */
    val finished: Boolean
        get() = total > 0 && if (total == 1000) pos >= 950 else pos >= total - 1

    /**
     * Reconstructs native image marker headers (`x-mihon-src` / `x-ani-src`) from
     * [sourceId] so Continue Reading covers resolve through native extensions.
     */
    val coverHeaders: Map<String, String>?
        get() = when {
            sourceId.startsWith("mihon:") -> mapOf("x-mihon-src" to sourceId.substring(6))
            sourceId.startsWith("ani:") -> mapOf("x-ani-src" to sourceId.substring(4))
            else -> null
        }

    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "sourceId" to sourceId,
        "showId" to showId,
        "showUrl" to detailUrl,
        "title" to title,
        "cover" to cover,
        "chapterId" to chapterId,
        "chapterNumber" to chapterNumber,
        "chapterUrl" to chapterUrl,
        "pos" to pos,
        "total" to total,
        "updatedMs" to updatedMs,
        "type" to type.wireValue,
    ).apply {
        if (malId != null) put("malId", malId)
    }

    companion object {
        fun fromJson(m: Map<*, *>): ReadEntry = ReadEntry(
            sourceId = m["sourceId"]?.toString().orEmpty(),
            showId = m["showId"]?.toString().orEmpty(),
            showUrl = m["showUrl"] as? String,
            title = m["title"] as? String ?: "",
            cover = m["cover"] as? String,
            chapterId = m["chapterId"] as? String ?: "",
            chapterNumber = (m["chapterNumber"] as? Number)?.toDouble(),
            chapterUrl = m["chapterUrl"] as? String ?: "",
            pos = (m["pos"] as? Number)?.toInt() ?: 0,
            total = (m["total"] as? Number)?.toInt() ?: 0,
            updatedMs = (m["updatedMs"] as? Number)?.toLong() ?: 0L,
            type = readEntryTypeFromName(m["type"] as? String),
            malId = (m["malId"] as? Number)?.toInt(),
        )
    }
}

/** Return summary of [ReadHistory.pushAllLocalToCloud]. */
data class ReadHistoryPushResult(
    val pushed: Int,
    val failed: Int,
)

/**
 * Thin transport seam over the cloud `reading_history` / `profile_reading_history`
 * table. Implemented once `lib/core/supabase/cloud_postgrest.dart` lands.
 */
interface ReadingHistoryRemote {
    suspend fun upsert(row: Map<String, Any?>)

    suspend fun listFor(userKey: String, profileId: String? = null): List<Map<String, Any?>>

    suspend fun pageFor(
        userKey: String,
        profileId: String? = null,
        type: ProviderType,
        offset: Int,
    ): List<Map<String, Any?>>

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

    suspend fun deleteAllForType(
        userKey: String,
        typeName: String,
        profileId: String? = null,
    )

    companion object {
        const val PAGE_SIZE = 200
        const val SEED_PAGE_SIZE = 1000
        const val READING_COLUMNS =
            "source_id,show_id,title,cover,chapter_id,chapter_number,chapter_url," +
                "pos,total,updated_ms,type"
    }
}

/**
 * Continue Reading & Reading History, backed by [SafeBox] for instant local
 * reads and synced to the cloud when signed in. Cloud pushes are throttled to
 * 2 minutes per title unless `flush = true`.
 */
class ReadHistory(
    private val currentUserId: () -> String?,
    private val remote: ReadingHistoryRemote? = null,
    private val currentProfileId: (() -> String?)? = null,
    private val backendNamespace: String = "",
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastCloudPush = ConcurrentHashMap<String, Long>()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private fun remoteProfileId(id: String): String? =
        if (id == DEFAULT_PROFILE_ID) null else id

    private fun metadataKey(key: String): String =
        if (backendNamespace.isEmpty()) key else "${key}_$backendNamespace"

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private fun key(sourceId: String, showId: String, pid: String = profileId): String =
        ListStatusStore.profileScopedKey(pid, hiveKey("$sourceId::$showId"))

    private fun pendingMetaKey(pid: String = profileId): String =
        ListStatusStore.profileScopedKey(pid, PENDING_KEY)

    fun pendingKeys(pid: String = profileId): Set<String> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptySet()
        val raw = openBoxSafelyBlocking(SYNC_META_BOX)[pendingMetaKey(pid)]
        return (raw as? List<*>)?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
    }

    private fun markPending(entryKey: String, pid: String) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val meta = openBoxSafelyBlocking(SYNC_META_BOX)
        val pending = pendingKeys(pid).toMutableSet().apply { add(entryKey) }
        meta.put(pendingMetaKey(pid), pending.toList())
    }

    private fun clearPending(entryKey: String, pid: String) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        val meta = openBoxSafelyBlocking(SYNC_META_BOX)
        val pending = pendingKeys(pid).toMutableSet()
        if (pending.remove(entryKey)) {
            meta.put(pendingMetaKey(pid), pending.toList())
        }
    }

    private fun cloudPageKey(userId: String, pid: String, type: ProviderType): String =
        ListStatusStore.profileScopedKey(
            pid,
            metadataKey("$CLOUD_PAGE_PREFIX${hiveKey(userId)}:${type.wireValue}"),
        )

    private fun cloudPageState(userId: String, pid: String, type: ProviderType): Map<*, *> {
        if (!isBoxOpen(SYNC_META_BOX)) return emptyMap<Any?, Any?>()
        val state = openBoxSafelyBlocking(SYNC_META_BOX)[cloudPageKey(userId, pid, type)]
        return state as? Map<*, *> ?: emptyMap<Any?, Any?>()
    }

    fun hasMoreCloudPages(type: ProviderType, forProfileId: String? = null): Boolean {
        val uid = currentUserId() ?: return false
        val pid = forProfileId ?: profileId
        return cloudPageState(uid, pid, type)["hasMore"] as? Boolean ?: true
    }

    private fun saveCloudPageState(
        userId: String,
        pid: String,
        type: ProviderType,
        offset: Int,
        hasMore: Boolean,
    ) {
        if (!isBoxOpen(SYNC_META_BOX)) return
        openBoxSafelyBlocking(SYNC_META_BOX).put(
            cloudPageKey(userId, pid, type),
            linkedMapOf("offset" to offset, "hasMore" to hasMore),
        )
    }

    /**
     * Persist progress. Local write is immediate; cloud push is throttled unless
     * [flush] is true.
     */
    suspend fun save(e: ReadEntry, flush: Boolean = false) {
        if (IncognitoMode.on) return
        val pid = profileId
        val entryKey = key(e.sourceId, e.showId, pid)
        box.put(entryKey, e.toJson())
        _revision.value += 1
        if (flush) {
            pushToCloud(entryKey, e, pid, force = true)
        } else {
            scope.launch { pushToCloud(entryKey, e, pid, force = false) }
        }
    }

    private fun rowFor(uid: String, e: ReadEntry, pid: String): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "user_key" to uid,
            "source_id" to e.sourceId,
            "show_id" to e.showId,
            "title" to e.title,
            "cover" to e.cover,
            "chapter_id" to e.chapterId,
            "chapter_number" to e.chapterNumber,
            "chapter_url" to e.chapterUrl,
            "pos" to e.pos,
            "total" to e.total,
            "updated_ms" to e.updatedMs,
            "type" to e.type.wireValue,
        ).apply {
            if (pid != DEFAULT_PROFILE_ID) put("profile_id", pid)
        }

    private suspend fun pushToCloud(
        entryKey: String,
        e: ReadEntry,
        pid: String,
        force: Boolean,
    ) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val now = System.currentTimeMillis()
        val last = lastCloudPush[entryKey] ?: 0L
        if (!force && now - last < CLOUD_THROTTLE_MS) return
        lastCloudPush[entryKey] = now
        markPending(entryKey, pid)
        try {
            r.upsert(rowFor(uid, e, pid))
            if (matchesLocalEntry(entryKey, e)) {
                clearPending(entryKey, pid)
            }
        } catch (_: Exception) {
            // best-effort — offline degrades silently
        }
    }

    private fun matchesLocalEntry(entryKey: String, entry: ReadEntry): Boolean {
        val raw = box[entryKey] as? Map<*, *> ?: return false
        return (raw["updatedMs"] as? Number)?.toLong() == entry.updatedMs &&
            raw["chapterId"] == entry.chapterId &&
            (raw["pos"] as? Number)?.toInt() == entry.pos &&
            (raw["total"] as? Number)?.toInt() == entry.total
    }

    /** Retry only progress rows whose last cloud upsert failed. */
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
                val entry = ReadEntry.fromJson(raw)
                val cloud = r.getFor(
                    uid,
                    profileId = remoteProfileId(pid),
                    sourceId = entry.sourceId,
                    showId = entry.showId,
                )
                val cloudUpdated = (cloud?.get("updated_ms") as? Number)?.toLong() ?: -1L
                if (cloud != null && cloudUpdated > entry.updatedMs) {
                    mergeCloudRows(listOf(cloud), pid)
                    val currentUpdated =
                        ((box[entryKey] as? Map<*, *>)?.get("updatedMs") as? Number)?.toLong()
                            ?: -1L
                    if (currentUpdated == cloudUpdated) {
                        clearPending(entryKey, pid)
                    }
                    continue
                }
                r.upsert(rowFor(uid, entry, pid))
                if (matchesLocalEntry(entryKey, entry)) {
                    clearPending(entryKey, pid)
                }
            } catch (_: Exception) {
                // keep pending for next retry
            }
        }
    }

    /** Newest-first, excluding finished chapters (Continue Reading feed). */
    fun recent(limit: Int = 20, type: ProviderType? = null): List<ReadEntry> =
        entriesFor(profileId)
            .filter { !it.finished && (type == null || it.type == type) }
            .sortedByDescending { it.updatedMs }
            .take(limit)

    /** Every read title, newest-first, including finished ones. */
    fun all(): List<ReadEntry> =
        entriesFor(profileId).sortedByDescending { it.updatedMs }

    private fun entriesFor(pid: String): List<ReadEntry> = buildList {
        for (k in box.keys) {
            if (!profileOwnsKey(k, pid)) continue
            val raw = box[k] as? Map<*, *> ?: continue
            add(ReadEntry.fromJson(raw))
        }
    }

    /** Uploads local reading history to the cloud, newest-wins. Additive only. */
    suspend fun pushAllLocalToCloud(): ReadHistoryPushResult {
        val r = remote ?: return ReadHistoryPushResult(0, 0)
        val uid = currentUserId() ?: return ReadHistoryPushResult(0, 0)
        val pid = profileId
        val cloudTimes = HashMap<String, Long>()
        var readOk = true
        try {
            for (m in r.listFor(uid, profileId = remoteProfileId(pid))) {
                cloudTimes[key("${m["source_id"]}", "${m["show_id"]}", pid)] =
                    (m["updated_ms"] as? Number)?.toLong() ?: 0L
            }
        } catch (_: Exception) {
            readOk = false
        }
        var pushed = 0
        var failed = 0
        for (e in entriesFor(pid)) {
            val k = key(e.sourceId, e.showId, pid)
            val cloudT = cloudTimes[k]
            if (cloudT != null && cloudT >= e.updatedMs) continue
            try {
                r.upsert(rowFor(uid, e, pid))
                pushed++
                if (matchesLocalEntry(k, e)) clearPending(k, pid)
            } catch (_: Exception) {
                failed++
            }
        }
        if (!readOk) failed++
        return ReadHistoryPushResult(pushed = pushed, failed = failed)
    }

    /** One-time-per-account backfill before the first merge pull. */
    suspend fun seedCloudIfNeeded() {
        val uid = currentUserId() ?: return
        if (!isBoxOpen(SYNC_META_BOX)) return
        val meta = openBoxSafelyBlocking(SYNC_META_BOX)
        val pid = profileId
        val flag = ListStatusStore.profileScopedKey(pid, metadataKey("$SEED_FLAG_PREFIX$uid"))
        if (meta[flag] == true) return
        val r = pushAllLocalToCloud()
        if (r.failed == 0) meta.put(flag, true)
    }

    /** Merges cloud reading history into local cache, newest-wins, non-destructive. */
    suspend fun pullFromCloud(forProfileId: String? = null) {
        val r = remote ?: return
        val uid = currentUserId() ?: return
        val pid = forProfileId ?: profileId
        try {
            val profile = remoteProfileId(pid)
            val (mangaRows, novelRows) = coroutineScope {
                val mangaDef = async {
                    r.pageFor(uid, profileId = profile, type = ProviderType.MANGA, offset = 0)
                }
                val novelDef = async {
                    r.pageFor(uid, profileId = profile, type = ProviderType.NOVEL, offset = 0)
                }
                mangaDef.await() to novelDef.await()
            }
            mergeCloudRows(mangaRows + novelRows, pid)
            for ((type, rows) in listOf(
                ProviderType.MANGA to mangaRows,
                ProviderType.NOVEL to novelRows,
            )) {
                val pageState = cloudPageState(uid, pid, type)
                val oldOffset = (pageState["offset"] as? Number)?.toInt() ?: 0
                saveCloudPageState(
                    uid,
                    pid,
                    type,
                    offset = if (oldOffset < rows.size) rows.size else oldOffset,
                    hasMore = rows.size == ReadingHistoryRemote.PAGE_SIZE,
                )
            }
            markPulled(pid)
        } catch (_: Exception) {
            // keep local — offline degrades silently
        }
    }

    suspend fun loadMoreFromCloud(type: ProviderType, forProfileId: String? = null): Boolean {
        val r = remote ?: return false
        val uid = currentUserId() ?: return false
        val pid = forProfileId ?: profileId
        val state = cloudPageState(uid, pid, type)
        if (state["hasMore"] == false) return false
        val offset = (state["offset"] as? Number)?.toInt() ?: 0
        return try {
            val rows = r.pageFor(
                uid,
                profileId = remoteProfileId(pid),
                type = type,
                offset = offset,
            )
            mergeCloudRows(rows, pid)
            val hasMore = rows.size == ReadingHistoryRemote.PAGE_SIZE
            saveCloudPageState(uid, pid, type, offset = offset + rows.size, hasMore = hasMore)
            hasMore
        } catch (_: Exception) {
            true
        }
    }

    private fun mergeCloudRows(rows: List<Map<String, Any?>>, pid: String) {
        var changed = false
        for (m in rows) {
            val entryKey = key("${m["source_id"]}", "${m["show_id"]}", pid)
            val cloudUpdated = (m["updated_ms"] as? Number)?.toLong() ?: 0L
            val localUpdated =
                ((box[entryKey] as? Map<*, *>)?.get("updatedMs") as? Number)?.toLong() ?: -1L
            if (cloudUpdated <= localUpdated) continue
            box.put(
                entryKey,
                linkedMapOf<String, Any?>(
                    "sourceId" to m["source_id"],
                    "showId" to m["show_id"],
                    "title" to m["title"],
                    "cover" to m["cover"],
                    "chapterId" to m["chapter_id"],
                    "chapterNumber" to m["chapter_number"],
                    "chapterUrl" to m["chapter_url"],
                    "pos" to m["pos"],
                    "total" to m["total"],
                    "updatedMs" to m["updated_ms"],
                    "type" to m["type"],
                ),
            )
            clearPending(entryKey, pid)
            changed = true
        }
        if (changed) {
            _revision.value += 1
        }
    }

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

    fun get(sourceId: String, showId: String): ReadEntry? {
        val raw = box[key(sourceId, showId)] as? Map<*, *> ?: return null
        return ReadEntry.fromJson(raw)
    }

    suspend fun refreshFromCloud(sourceId: String, showId: String): ReadEntry? {
        val r = remote ?: return get(sourceId, showId)
        val uid = currentUserId() ?: return get(sourceId, showId)
        try {
            val row = r.getFor(
                uid,
                profileId = remoteProfileId(profileId),
                sourceId = sourceId,
                showId = showId,
            )
            if (row != null) mergeCloudRows(listOf(row), profileId)
        } catch (_: Exception) {
            // missing row or offline stays local-only
        }
        return get(sourceId, showId)
    }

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

    /** Wipes rows of ONE [type] (manga or novel) locally and on cloud. */
    suspend fun clearType(type: ProviderType) {
        val uid = currentUserId()
        val pid = profileId
        if (uid != null && remote != null) {
            try {
                remote.deleteAllForType(uid, type.wireValue, profileId = remoteProfileId(pid))
            } catch (_: Exception) {
                // best-effort — local still clears
            }
        }
        val toRemove = box.keys.filter { k ->
            if (!profileOwnsKey(k, pid)) return@filter false
            val raw = box[k] as? Map<*, *> ?: return@filter false
            readEntryTypeFromName(raw["type"] as? String) == type
        }
        for (k in toRemove) {
            box.delete(k)
            lastCloudPush.remove(k)
            clearPending(k, pid)
        }
        if (toRemove.isNotEmpty()) {
            _revision.value += 1
        }
        if (uid != null && isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).delete(cloudPageKey(uid, pid, type))
        }
    }

    /** Drops local cache only — cloud copy survives. */
    fun clearLocal() {
        box.clear()
        _revision.value += 1
        if (isBoxOpen(SYNC_META_BOX)) {
            val meta = openBoxSafelyBlocking(SYNC_META_BOX)
            val syncKey = metadataKey(SYNC_META_KEY)
            for (k in meta.keys) {
                if (k == syncKey ||
                    k.startsWith("p:") ||
                    k.contains(CLOUD_PAGE_PREFIX) ||
                    k.contains(PENDING_KEY)
                ) {
                    meta.delete(k)
                }
            }
        }
    }

    companion object {
        const val BOX_NAME = "read_history"
        const val SYNC_META_BOX = "library_sync_meta"
        private const val CLOUD_THROTTLE_MS = 120_000L
        private const val SYNC_META_KEY = "reading_history_lastPullMs"
        private const val SEED_FLAG_PREFIX = "reading_history_seeded_"
        private const val CLOUD_PAGE_PREFIX = "reading_history_page:"
        private const val PENDING_KEY = "reading_history_pending"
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

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
            if (!isBoxOpen(SYNC_META_BOX)) {
                openBoxSafely(SYNC_META_BOX)
            }
            if (BOX_NAME in quarantinedBoxes && isBoxOpen(SYNC_META_BOX)) {
                val meta = openBoxSafelyBlocking(SYNC_META_BOX)
                for (k in meta.keys) {
                    if (k.contains(SYNC_META_KEY) ||
                        k.contains(CLOUD_PAGE_PREFIX) ||
                        k.contains(PENDING_KEY)
                    ) {
                        meta.delete(k)
                    }
                }
            }
        }
    }
}
