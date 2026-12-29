/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/category_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import com.example.core.models.MediaItem
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One user-made category ("Persona", "Gym"). [id] is stable and never shown —
 * renaming changes [name] only, so assignments survive a rename.
 */
data class ListCategory(
    val id: String,
    val name: String,
    val position: Int,
    /**
     * Which mode this was made in (`ContentMode.name`), or null for categories
     * created before categories remembered their mode.
     *
     * Device-local on purpose: the cloud table has no such column.
     */
    val kind: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "id" to id,
        "name" to name,
        "position" to position,
    ).apply {
        if (kind != null) put("kind", kind)
    }

    companion object {
        fun fromMap(raw: Any?): ListCategory? {
            if (raw !is Map<*, *>) return null
            val id = raw["id"]
            val name = raw["name"]
            if (id !is String || name !is String || id.isEmpty() || name.isEmpty()) {
                return null
            }
            val kindRaw = raw["kind"]
            return ListCategory(
                id = id,
                name = name,
                position = (raw["position"] as? Number)?.toInt() ?: 0,
                kind = if (kindRaw is String && kindRaw.isNotEmpty()) kindRaw else null,
            )
        }
    }
}

/**
 * Bridge contract for the two cloud tables backing categories.
 * Implemented once `lib/core/supabase/cloud_postgrest.dart` lands.
 */
interface CategoryRemote {
    suspend fun categoriesFor(uid: String, profileId: String? = null): List<Map<String, Any?>>
    suspend fun assignmentsFor(uid: String, profileId: String? = null): List<Map<String, Any?>>
    suspend fun upsertCategory(row: Map<String, Any?>)
    suspend fun deleteCategory(uid: String, id: String, profileId: String? = null)
    suspend fun addAssignment(row: Map<String, Any?>)
    suspend fun removeAssignment(
        uid: String,
        sourceId: String,
        itemId: String,
        categoryId: String,
        profileId: String? = null,
    )

    companion object {
        const val TABLE_CATEGORIES = "list_categories"
        const val TABLE_PROFILE_CATEGORIES = "profile_list_categories"
        const val TABLE_ASSIGNMENTS = "mylist_categories"
        const val TABLE_PROFILE_ASSIGNMENTS = "profile_mylist_categories"
    }
}

/**
 * The user's own categories for My List, and which titles are in them.
 *
 * Stored in a separate box from `MyListStore` so a cloud pull on the list box
 * never wipes category labels. A title can belong to several categories at once.
 */
class CategoryStore(
    private val remote: CategoryRemote? = null,
    private val currentUserId: (() -> String?)? = null,
    private val currentProfileId: (() -> String?)? = null,
    private val backendNamespace: String = "",
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    /** Scope of the current category reads, including derived UI caches. */
    val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private fun remoteProfileId(id: String): String? =
        if (id == DEFAULT_PROFILE_ID) null else id

    private fun categoriesKey(pid: String? = null): String =
        ListStatusStore.profileScopedKey(pid ?: profileId, CATS_KEY)

    private fun metaKey(pid: String? = null): String {
        val base = if (backendNamespace.isEmpty()) {
            SYNC_META_KEY
        } else {
            "${SYNC_META_KEY}_$backendNamespace"
        }
        return ListStatusStore.profileScopedKey(pid ?: profileId, base)
    }

    /** The signed-in user, or null when logged out / not wired up. */
    private val uid: String?
        get() = currentUserId?.invoke()

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    /** Bumped on every change so My List rebuilds. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /**
     * Cloud writes are best-effort and never block the UI: the local box is
     * the read source.
     */
    private fun push(op: suspend (CategoryRemote, String) -> Unit) {
        val r = remote ?: return
        val currentUid = uid ?: return
        scope.launch {
            try {
                op(r, currentUid)
            } catch (e: Exception) {
                AppLogger.instance.log("[categories] cloud push failed: $e")
            }
        }
    }

    /** Same key shape as [ListStatusStore] so the two line up per title. */
    fun keyOf(m: MediaItem): String =
        ListStatusStore.profileScopedKey(profileId, hiveKey("${m.sourceId}::${m.id}"))

    // ── the categories themselves ────────────────────────────────────────────

    /** In display order. Ties fall back to name so the order is never arbitrary. */
    fun all(): List<ListCategory> = allFor(profileId)

    private fun allFor(pid: String): List<ListCategory> {
        val raw = box[categoriesKey(pid)]
        if (raw !is List<*>) return emptyList()
        return raw.mapNotNull { ListCategory.fromMap(it) }.sortedWith(
            compareBy<ListCategory> { it.position }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )
    }

    private fun writeAll(cats: List<ListCategory>, pid: String? = null) {
        box.put(categoriesKey(pid), cats.map { it.toMap() })
        _revision.value++
    }

    /**
     * Creates a category and returns it, or null when [name] is blank or
     * already taken (case-insensitive).
     */
    fun create(name: String, kind: String? = null): ListCategory? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val pid = profileId
        val cats = allFor(pid)
        if (cats.any { it.name.equals(trimmed, ignoreCase = true) }) {
            return null
        }
        val cat = ListCategory(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            position = if (cats.isEmpty()) 0 else cats.last().position + 1,
            kind = kind,
        )
        writeAll(cats + cat, pid)
        push { r, u ->
            val row = linkedMapOf<String, Any?>(
                "id" to cat.id,
                "user_key" to u,
                "name" to cat.name,
                "position" to cat.position,
            )
            if (pid != DEFAULT_PROFILE_ID) row["profile_id"] = pid
            r.upsertCategory(row)
        }
        return cat
    }

    /** Renames in place. Assignments are keyed by id, so they all survive. */
    fun rename(id: String, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val pid = profileId
        val cats = allFor(pid)
        if (cats.any { it.id != id && it.name.equals(trimmed, ignoreCase = true) }) {
            return false
        }
        val existing = cats.firstOrNull { it.id == id } ?: return false
        writeAll(
            cats.map { if (it.id == id) it.copy(name = trimmed) else it },
            pid,
        )
        push { r, u ->
            val row = linkedMapOf<String, Any?>(
                "id" to id,
                "user_key" to u,
                "name" to trimmed,
                "position" to existing.position,
            )
            if (pid != DEFAULT_PROFILE_ID) row["profile_id"] = pid
            r.upsertCategory(row)
        }
        return true
    }

    /**
     * Removes the category and every assignment to it. Titles are untouched —
     * deleting a category loses the label, never anything from the list.
     */
    fun delete(id: String) {
        val pid = profileId
        writeAll(allFor(pid).filter { it.id != id }, pid)
        val catsKey = categoriesKey(pid)
        for (key in box.toMap().keys) {
            if (!profileOwnsKey(key, pid) || key == catsKey) continue
            val ids = idsFor(key).toMutableSet()
            if (!ids.remove(id)) continue
            if (ids.isEmpty()) {
                box.delete(key)
            } else {
                box.put(key, ids.toList())
            }
        }
        _revision.value++
        // The cloud cascades the assignments itself (foreign key on delete).
        push { r, u ->
            r.deleteCategory(u, id, profileId = remoteProfileId(pid))
        }
    }

    /** Persists a new order. [orderedIds] is the full list, first to last. */
    fun reorder(orderedIds: List<String>) {
        val pid = profileId
        val byId = LinkedHashMap<String, ListCategory>()
        for (c in allFor(pid)) byId[c.id] = c
        val out = mutableListOf<ListCategory>()
        var i = 0
        for (id in orderedIds) {
            val c = byId.remove(id) ?: continue
            out.add(c.copy(position = i++))
        }
        // Anything not named keeps its relative order at the end.
        for (c in byId.values) {
            out.add(c.copy(position = i++))
        }
        writeAll(out, pid)
        for (c in out) {
            push { r, u ->
                val row = linkedMapOf<String, Any?>(
                    "id" to c.id,
                    "user_key" to u,
                    "name" to c.name,
                    "position" to c.position,
                )
                if (pid != DEFAULT_PROFILE_ID) row["profile_id"] = pid
                r.upsertCategory(row)
            }
        }
    }

    // ── assignments ─────────────────────────────────────────────────────────

    private fun idsFor(key: String): Set<String> {
        val raw = box[key]
        if (raw !is List<*>) return emptySet()
        return raw.filterIsInstance<String>().toSet()
    }

    /** Category ids this title belongs to. */
    fun categoriesOf(m: MediaItem): Set<String> = idsFor(keyOf(m))

    fun isIn(m: MediaItem, categoryId: String): Boolean =
        categoryId in idsFor(keyOf(m))

    fun setMembership(m: MediaItem, categoryId: String, member: Boolean) {
        val pid = profileId
        val key = keyOf(m)
        val ids = idsFor(key).toMutableSet()
        val changed = if (member) ids.add(categoryId) else ids.remove(categoryId)
        if (!changed) return
        if (ids.isEmpty()) {
            box.delete(key)
        } else {
            box.put(key, ids.toList())
        }
        _revision.value++
        push { r, u ->
            if (member) {
                val row = linkedMapOf<String, Any?>(
                    "user_key" to u,
                    "source_id" to m.sourceId,
                    "item_id" to m.id,
                    "category_id" to categoryId,
                )
                if (pid != DEFAULT_PROFILE_ID) row["profile_id"] = pid
                r.addAssignment(row)
            } else {
                r.removeAssignment(
                    u,
                    m.sourceId,
                    m.id,
                    categoryId,
                    profileId = remoteProfileId(pid),
                )
            }
        }
    }

    /** Drops every assignment for a title — for when it leaves My List entirely. */
    fun clearFor(m: MediaItem) {
        val key = keyOf(m)
        if (box.containsKey(key)) {
            box.delete(key)
            _revision.value++
        }
    }

    // ── cloud ───────────────────────────────────────────────────────────────

    /**
     * Replaces the local copy with what the cloud holds.
     *
     * A pull that fails leaves the device untouched. New state is written
     * before stale keys are removed to avoid empty-tab flicker on launch.
     */
    suspend fun pullFromCloud() {
        val pid = profileId
        val r = remote ?: return
        val currentUid = uid ?: return
        val catRows: List<Map<String, Any?>>
        val linkRows: List<Map<String, Any?>>
        try {
            val remotePid = remoteProfileId(pid)
            catRows = r.categoriesFor(currentUid, profileId = remotePid)
            linkRows = r.assignmentsFor(currentUid, profileId = remotePid)
        } catch (e: Exception) {
            AppLogger.instance.log("[categories] cloud pull failed: $e")
            return
        }

        val localKinds = allFor(pid).associate { it.id to it.kind }
        val cats = mutableListOf<ListCategory>()
        for (row in catRows) {
            val id = row["id"]
            val name = row["name"]
            if (id !is String || name !is String) continue
            cats.add(
                ListCategory(
                    id = id,
                    name = name,
                    position = (row["position"] as? Number)?.toInt() ?: 0,
                    kind = localKinds[id],
                ),
            )
        }

        val byKey = LinkedHashMap<String, MutableSet<String>>()
        val knownIds = cats.map { it.id }.toSet()
        for (row in linkRows) {
            val src = row["source_id"]
            val item = row["item_id"]
            val cat = row["category_id"]
            if (src !is String || item !is String || cat !is String) continue
            // Ignore links to deleted categories so half-deleted rows never create phantom tabs.
            if (cat !in knownIds) continue
            val scoped = ListStatusStore.profileScopedKey(pid, hiveKey("$src::$item"))
            byKey.getOrPut(scoped) { mutableSetOf() }.add(cat)
        }

        if (sameAsLocal(cats, byKey, pid)) {
            markPulled(pid)
            return
        }

        // Write new state BEFORE removing anything.
        for ((key, value) in byKey) {
            box.put(key, value.toList())
        }
        val catsKey = categoriesKey(pid)
        for (key in box.toMap().keys) {
            if (!profileOwnsKey(key, pid) || key == catsKey) continue
            if (key !in byKey) box.delete(key)
        }
        writeAll(cats, pid)
        markPulled(pid)
    }

    /** Pull from cloud only when the last successful pull is older than [maxAgeMs]. */
    suspend fun pullFromCloudIfStale(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        if (uid == null || remote == null) return
        val pid = profileId
        val last = if (isBoxOpen(SYNC_META_BOX)) {
            (openBoxSafelyBlocking(SYNC_META_BOX)[metaKey(pid)] as? Number)?.toLong()
        } else {
            null
        }
        if (last != null) {
            val age = System.currentTimeMillis() - last
            if (age in 0 until maxAgeMs) return
        }
        if (profileId == pid) pullFromCloud()
    }

    private fun markPulled(pid: String) {
        if (isBoxOpen(SYNC_META_BOX)) {
            openBoxSafelyBlocking(SYNC_META_BOX).put(metaKey(pid), System.currentTimeMillis())
        }
    }

    private fun sameAsLocal(
        cats: List<ListCategory>,
        byKey: Map<String, Set<String>>,
        pid: String,
    ): Boolean {
        val local = allFor(pid)
        if (local.size != cats.size) return false
        for (i in local.indices) {
            if (local[i].id != cats[i].id || local[i].name != cats[i].name) {
                return false
            }
        }
        for ((key, value) in byKey) {
            if (idsFor(key) != value) return false
        }
        return true
    }

    /**
     * How many titles are in a category, counted from assignments so an empty
     * category honestly reads 0.
     */
    fun countIn(categoryId: String): Int {
        var n = 0
        val pid = profileId
        val catsKey = categoriesKey(pid)
        for (key in box.toMap().keys) {
            if (!profileOwnsKey(key, pid) || key == catsKey) continue
            if (categoryId in idsFor(key)) n++
        }
        return n
    }

    companion object {
        const val BOX_NAME = "list_categories"
        const val SYNC_META_BOX = "library_sync_meta"
        private const val CATS_KEY = "__categories__"
        private const val SYNC_META_KEY = "categories_lastPullMs"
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
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
            if (!isBoxOpen(SYNC_META_BOX)) openBoxSafely(SYNC_META_BOX)
        }
    }
}
