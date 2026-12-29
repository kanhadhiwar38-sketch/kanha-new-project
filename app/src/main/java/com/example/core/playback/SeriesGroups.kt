/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/series_groups.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import java.security.SecureRandom
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How a series group picks its grid cover. */
enum class SeriesCoverMode {
    AUTO,
    ENTRY,
    CUSTOM;

    val wireName: String
        get() = name.lowercase(Locale.ROOT)
}

private fun coverModeFromString(raw: Any?): SeriesCoverMode = when (raw) {
    "entry" -> SeriesCoverMode.ENTRY
    "custom" -> SeriesCoverMode.CUSTOM
    else -> SeriesCoverMode.AUTO
}

/**
 * A user-made group of My List titles ("Fate" seasons 1-5 as one card).
 * Membership is exclusive: a title key lives in at most one group — see
 * [SeriesGroupStore.addMember].
 */
data class SeriesGroup(
    val id: String,
    val title: String,
    val position: Int,
    /** Title keys (`sourceId::id`) in hand-set order. */
    val memberKeys: List<String> = emptyList(),
    val coverMode: SeriesCoverMode = SeriesCoverMode.AUTO,
    /** Set only when [coverMode] is [SeriesCoverMode.ENTRY]. */
    val coverMemberKey: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "position" to position,
        "member_keys" to memberKeys,
        "cover_mode" to coverMode.wireName,
        "cover_member_key" to coverMemberKey,
    )

    companion object {
        fun fromMap(raw: Any?): SeriesGroup? {
            if (raw !is Map<*, *>) return null
            val id = raw["id"]
            val title = raw["title"]
            if (id !is String || title !is String || id.isEmpty() || title.isEmpty()) {
                return null
            }
            val membersRaw = raw["member_keys"]
            val members = if (membersRaw is List<*>) {
                membersRaw.filterIsInstance<String>()
            } else {
                emptyList()
            }
            return SeriesGroup(
                id = id,
                title = title,
                position = (raw["position"] as? Number)?.toInt() ?: 0,
                memberKeys = members,
                coverMode = coverModeFromString(raw["cover_mode"]),
                coverMemberKey = raw["cover_member_key"] as? String,
            )
        }
    }
}

private val SERIES_GROUP_RANDOM = SecureRandom()

/** Random RFC 4122 v4 UUID matching Dart `_uuidV4`. */
private fun uuidV4(): String {
    val b = ByteArray(16)
    SERIES_GROUP_RANDOM.nextBytes(b)
    b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
    b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
    fun hex(start: Int, end: Int): String = buildString((end - start) * 2) {
        for (i in start until end) {
            append(String.format(Locale.ROOT, "%02x", b[i].toInt() and 0xFF))
        }
    }
    return "${hex(0, 4)}-${hex(4, 6)}-${hex(6, 8)}-${hex(8, 10)}-${hex(10, 16)}"
}

/**
 * Bridge contract for the cloud table that backs series groups.
 * Implemented once `lib/core/supabase/cloud_postgrest.dart` lands.
 */
interface SeriesGroupRemote {
    suspend fun groupsFor(uid: String): List<Map<String, Any?>>
    suspend fun upsertGroup(row: Map<String, Any?>)
    suspend fun deleteGroup(uid: String, id: String)

    companion object {
        /**
         * Not `series_groups`: versions up to 2.3.9-beta.2 ask for that name and
         * replace the phone's groups with whatever comes back, so an empty table
         * under it would delete them all. The server must keep answering 404 there.
         */
        const val TABLE = "mylist_series_groups"
    }
}

/**
 * The user's series groups for My List. The local [SafeBox] is the read source
 * and every write bumps [revision]. Changes are saved locally first, then sent
 * to the account and retried until they succeed.
 */
class SeriesGroupStore(
    private val remote: SeriesGroupRemote? = null,
    private val currentUserId: (() -> String?)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val uid: String?
        get() = currentUserId?.invoke()

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Bumped on every local change so a pull can tell its answer is outdated. */
    @Volatile
    private var edits: Int = 0

    private val flushLock = Any()
    private var flushing: Deferred<Unit>? = null

    /** Changes the account doesn't have yet: group id to timestamp (microseconds). */
    private val pending: Map<String, Long>
        get() {
            val raw = box[PENDING_KEY] ?: return emptyMap()
            if (raw !is Map<*, *>) return emptyMap()
            val out = LinkedHashMap<String, Long>(raw.size)
            for ((k, v) in raw) {
                if (k is String && v is Number) {
                    out[k] = v.toLong()
                }
            }
            return out
        }

    /** Records that group [id] changed locally and schedules a cloud push. */
    private fun changed(id: String) {
        val next = LinkedHashMap(pending)
        next[id] = nowMicros()
        box.put(PENDING_KEY, next)
        scope.launch { flush() }
    }

    /**
     * Sends pending changes one at a time so quick edits can't arrive out of
     * order. A group that no longer exists locally is deleted from the account.
     */
    private suspend fun flush() {
        val r = remote ?: return
        val currentUid = uid ?: return
        val job = synchronized(flushLock) {
            flushing ?: scope.async {
                try {
                    runFlush(r, currentUid)
                } finally {
                    synchronized(flushLock) { flushing = null }
                }
            }.also { flushing = it }
        }
        job.await()
    }

    private suspend fun runFlush(r: SeriesGroupRemote, targetUid: String) {
        adopt(targetUid)
        val tried = mutableSetOf<String>()
        while (uid == targetUid) {
            val next = pending.entries.firstOrNull { it.key !in tried } ?: return
            val id = next.key
            val stamp = next.value
            val group = byId(all(), id)
            try {
                if (group == null) {
                    r.deleteGroup(targetUid, id)
                } else {
                    r.upsertGroup(rowFor(targetUid, group))
                }
            } catch (e: Exception) {
                AppLogger.instance.log("[series_groups] cloud push failed: $e")
                tried.add(id)
                continue
            }
            // Changed again while being sent: keep the newer mark to push too.
            val now = pending
            if (now[id] == stamp) {
                val updated = LinkedHashMap(now)
                updated.remove(id)
                box.put(PENDING_KEY, updated)
            }
        }
    }

    /**
     * Ties local groups to the signed-in account. Groups created before sign-in
     * are uploaded; another account's groups are dropped, never uploaded here.
     */
    private fun adopt(targetUid: String) {
        val owner = box[OWNER_KEY]
        if (owner == targetUid) return
        if (owner == null) {
            val now = nowMicros()
            val merged = LinkedHashMap<String, Long>()
            for (g in all()) merged[g.id] = now
            merged.putAll(pending)
            box.put(PENDING_KEY, merged)
        } else {
            clearInternal()
        }
        box.put(OWNER_KEY, targetUid)
    }

    /**
     * Signing out: groups leave with the account, like My List does. Kept when
     * the account doesn't have them all yet, as this is the only copy.
     */
    fun forgetUser() {
        if (box[OWNER_KEY] == null || pending.isNotEmpty()) return
        clearInternal()
    }

    private fun clearInternal() {
        edits++
        box.clear()
        if (isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).delete(LAST_PULL_KEY)
        }
        _revision.value++
    }

    fun all(): List<SeriesGroup> {
        val raw = box[GROUPS_KEY]
        if (raw !is List<*>) return emptyList()
        return raw.mapNotNull { SeriesGroup.fromMap(it) }.sortedWith(
            compareBy<SeriesGroup> { it.position }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    private fun writeAll(groups: List<SeriesGroup>) {
        edits++
        box.put(GROUPS_KEY, groups.map { it.toMap() })
        _revision.value++
    }

    private fun byId(groups: List<SeriesGroup>, id: String): SeriesGroup? =
        groups.firstOrNull { it.id == id }

    /** The group containing [key], or null when it's not grouped. */
    fun groupOf(key: String): SeriesGroup? =
        all().firstOrNull { key in it.memberKeys }

    fun create(title: String): SeriesGroup? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null
        val groups = all()
        val group = SeriesGroup(
            id = uuidV4(),
            title = trimmed,
            position = if (groups.isEmpty()) 0 else groups.last().position + 1,
        )
        writeAll(groups + group)
        changed(group.id)
        return group
    }

    fun rename(id: String, title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return false
        val groups = all()
        val existing = byId(groups, id) ?: return false
        val renamed = existing.copy(title = trimmed)
        writeAll(groups.map { if (it.id == id) renamed else it })
        changed(renamed.id)
        return true
    }

    /**
     * Removes the group. Titles are untouched — deleting a group loses the
     * grouping, never anything from My List.
     */
    fun delete(id: String) {
        val groups = all()
        if (byId(groups, id) == null) return
        writeAll(groups.filter { it.id != id })
        changed(id)
    }

    /**
     * Adds [key] to [groupId], first removing it from whichever other group
     * holds it (membership is exclusive). Dup-into-same-group is a no-op.
     */
    fun addMember(groupId: String, key: String) {
        var groups = all()
        val target = byId(groups, groupId) ?: return
        if (key in target.memberKeys) return
        val stripped = mutableListOf<SeriesGroup>()
        groups = groups.map { g ->
            if (g.id != groupId && key in g.memberKeys) {
                withoutMember(g, key, into = stripped)
            } else {
                g
            }
        }
        val updatedTarget = byId(groups, groupId) ?: return
        val withMember = updatedTarget.copy(memberKeys = updatedTarget.memberKeys + key)
        writeAll(groups.map { if (it.id == groupId) withMember else it })
        changed(withMember.id)
        for (g in stripped) {
            changed(g.id)
        }
    }

    private fun withoutMember(
        g: SeriesGroup,
        key: String,
        into: MutableList<SeriesGroup>,
    ): SeriesGroup {
        val updated = g.copy(
            memberKeys = g.memberKeys.filter { it != key },
            coverMemberKey = if (g.coverMemberKey == key) null else g.coverMemberKey,
        )
        into.add(updated)
        return updated
    }

    fun removeMember(groupId: String, key: String) {
        val groups = all()
        val group = byId(groups, groupId) ?: return
        if (key !in group.memberKeys) return
        val updated = group.copy(
            memberKeys = group.memberKeys.filter { it != key },
            coverMemberKey = if (group.coverMemberKey == key) null else group.coverMemberKey,
        )
        writeAll(groups.map { if (it.id == groupId) updated else it })
        changed(updated.id)
    }

    fun moveMember(groupId: String, key: String, toIndex: Int) {
        val groups = all()
        val group = byId(groups, groupId) ?: return
        if (key !in group.memberKeys) return
        val members = group.memberKeys.filter { it != key }.toMutableList()
        members.add(toIndex.coerceIn(0, members.size), key)
        val updated = group.copy(memberKeys = members)
        writeAll(groups.map { if (it.id == groupId) updated else it })
        changed(updated.id)
    }

    fun setCoverAuto(groupId: String) {
        val groups = all()
        val group = byId(groups, groupId) ?: return
        val updated = group.copy(
            coverMode = SeriesCoverMode.AUTO,
            coverMemberKey = null,
        )
        writeAll(groups.map { if (it.id == groupId) updated else it })
        changed(updated.id)
    }

    fun setCoverEntry(groupId: String, key: String) {
        val groups = all()
        val group = byId(groups, groupId) ?: return
        if (key !in group.memberKeys) return
        val updated = group.copy(
            coverMode = SeriesCoverMode.ENTRY,
            coverMemberKey = key,
        )
        writeAll(groups.map { if (it.id == groupId) updated else it })
        changed(updated.id)
    }

    /**
     * Drops [key] from whichever group holds it. A group left at 0 members is
     * deleted outright; one left at 1+ members stays as-is.
     */
    fun purgeTitle(key: String) {
        val groups = all()
        val group = groups.firstOrNull { key in it.memberKeys } ?: return
        val remaining = group.memberKeys.filter { it != key }
        if (remaining.isEmpty()) {
            delete(group.id)
            return
        }
        val updated = group.copy(
            memberKeys = remaining,
            coverMemberKey = if (group.coverMemberKey == key) null else group.coverMemberKey,
        )
        writeAll(groups.map { if (it.id == group.id) updated else it })
        changed(updated.id)
    }

    // ── cloud ───────────────────────────────────────────────────────────────

    /**
     * Sends what the account is missing, then takes its copy. Changes that
     * could not be sent keep their local version.
     */
    suspend fun pullFromCloud() {
        val r = remote ?: return
        val targetUid = uid ?: return
        flush()
        val startEdits = edits
        val rows = try {
            r.groupsFor(targetUid)
        } catch (e: Exception) {
            AppLogger.instance.log("[series_groups] cloud pull failed: $e")
            return
        }
        // Something changed while waiting; the next sync asks again.
        if (uid != targetUid || box[OWNER_KEY] != targetUid || edits != startEdits) return
        val currentPending = pending
        val local = all()
        val merged = buildList {
            for (row in rows) {
                val g = SeriesGroup.fromMap(row) ?: continue
                if (g.id !in currentPending) add(g)
            }
            for (g in local) {
                if (g.id in currentPending) add(g)
            }
        }
        writeAll(merged)
        if (isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(LAST_PULL_KEY, System.currentTimeMillis())
        }
    }

    suspend fun pullFromCloudIfStale(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        if (remote == null || uid == null) return
        if (isBoxOpen(SYNC_META_BOX)) {
            val last = (openBoxSafelyBlocking(SYNC_META_BOX)[LAST_PULL_KEY] as? Number)?.toLong()
            if (last != null) {
                val age = System.currentTimeMillis() - last
                if (age in 0 until maxAgeMs) {
                    flush() // still fresh; only retry what didn't get through
                    return
                }
            }
        }
        pullFromCloud()
    }

    companion object {
        const val BOX_NAME = "my_list_series_groups"
        const val SYNC_META_BOX = "library_sync_meta"
        private const val GROUPS_KEY = "__series_groups__"
        private const val PENDING_KEY = "__pending__"
        private const val OWNER_KEY = "__owner__"
        private const val LAST_PULL_KEY = "series_groups_last_pull"
        const val DEFAULT_MAX_AGE_MS = 12L * 60L * 60L * 1000L

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        private fun rowFor(uid: String, g: SeriesGroup): Map<String, Any?> = linkedMapOf(
            "id" to g.id,
            "user_key" to uid,
            "title" to g.title,
            "position" to g.position,
            "member_keys" to g.memberKeys,
            "cover_mode" to g.coverMode.wireName,
            "cover_member_key" to g.coverMemberKey,
        )

        private fun nowMicros(): Long = System.currentTimeMillis() * 1000L
    }
}
