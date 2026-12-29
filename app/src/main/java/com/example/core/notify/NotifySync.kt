/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/notify_sync.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import android.util.Log
import com.example.core.announce.AnnouncementStore
import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.mode.ContentMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * The wire to the two cloud tables (`subscriptions`, `notifications`).
 */
interface NotifyRemote {
    suspend fun subscriptions(uid: String): List<Map<String, Any?>>
    suspend fun notifications(uid: String): List<Map<String, Any?>>
    suspend fun upsertSubscriptions(rows: List<Map<String, Any?>>)
    suspend fun upsertNotifications(rows: List<Map<String, Any?>>)
}

/**
 * Thin cloud Postgrest query bridge wired once `lib/core/supabase` is
 * initialized.
 */
interface NotifyCloudQueryBridge {
    suspend fun selectPaged(table: String, uid: String, from: Int, to: Int): List<Map<String, Any?>>
    suspend fun upsert(table: String, rows: List<Map<String, Any?>>)
}

class CloudNotifyRemote(
    private val bridgeProvider: () -> NotifyCloudQueryBridge?,
) : NotifyRemote {
    private suspend fun all(table: String, uid: String): List<Map<String, Any?>> {
        val bridge = bridgeProvider() ?: return emptyList()
        val out = ArrayList<Map<String, Any?>>()
        var from = 0
        while (true) {
            val rows = bridge.selectPaged(table, uid, from, from + PAGE_SIZE - 1)
            out.addAll(rows)
            if (rows.size < PAGE_SIZE) return out
            from += PAGE_SIZE
        }
    }

    override suspend fun subscriptions(uid: String): List<Map<String, Any?>> =
        all("subscriptions", uid)

    override suspend fun notifications(uid: String): List<Map<String, Any?>> =
        all("notifications", uid)

    override suspend fun upsertSubscriptions(rows: List<Map<String, Any?>>) {
        bridgeProvider()?.upsert("subscriptions", rows)
    }

    override suspend fun upsertNotifications(rows: List<Map<String, Any?>>) {
        bridgeProvider()?.upsert("notifications", rows)
    }

    companion object {
        private const val PAGE_SIZE = 500
    }
}

/**
 * Exact Kotlin port of `NotifySync` from
 * `lib/core/notify/notify_sync.dart`.
 *
 * Keeps subscribed shows and the Notifications list in sync with the signed-in
 * account using timestamped `deleted_at` tombstones.
 */
class NotifySync(
    private val remote: NotifyRemote,
    private val subscriptions: SubscriptionStore,
    private val announcements: AnnouncementStore,
    private val currentUserId: () -> String?,
    private val onSubscriptionsChanged: (suspend (List<Subscription>) -> Unit)? = null,
    private val sourceName: ((String) -> String?)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pushDelayMs: Long = 2_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var running: Boolean = false

    private val dirtySubs = ConcurrentHashMap.newKeySet<String>()
    private val dirtyNotes = ConcurrentHashMap.newKeySet<String>()
    private var timerJob: Job? = null
    private val watchJobs = mutableListOf<Job>()

    private fun metaBox(): SafeBox? =
        if (isBoxOpen(META_BOX)) openBoxSafelyBlocking(META_BOX) else null

    // ── account changes ──────────────────────────────────────────────────────

    suspend fun adoptUser(uid: String) {
        val meta = metaBox()
        val last = meta?.get(USER_KEY) as? String
        if (last != null && last != uid) {
            subscriptions.clearLocal()
            announcements.clearLocal()
            meta.delete(LAST_SYNC_KEY)
            notifyChanged()
        }
        meta?.put(USER_KEY, uid)
    }

    suspend fun forgetUser() {
        val meta = metaBox()
        if (meta?.get(USER_KEY) == null) return
        if (meta[LAST_SYNC_KEY] == null) return
        subscriptions.clearLocal()
        announcements.clearLocal()
        meta.delete(USER_KEY)
        meta.delete(LAST_SYNC_KEY)
        notifyChanged()
    }

    // ── reconcile ────────────────────────────────────────────────────────────

    suspend fun reconcileIfStale(maxAgeMs: Long = 6L * 3600L * 1000L) {
        val meta = metaBox()
        val last = (meta?.get(LAST_SYNC_KEY) as? Number)?.toLong()
        if (last != null) {
            val age = clock() - last
            if (age in 0 until maxAgeMs) return
        }
        reconcile()
    }

    suspend fun reconcile() {
        val uid = currentUserId()
        if (uid == null || running) return
        running = true
        try {
            val subRows = remote.subscriptions(uid)
            val noteRows = remote.notifications(uid)
            val subPush = mergeSubscriptions(uid, subRows)
            val notePush = mergeNotifications(uid, noteRows)
            pushSubscriptions(subPush)
            pushNotifications(notePush)
            metaBox()?.put(LAST_SYNC_KEY, clock())
        } catch (t: Throwable) {
            Log.d(TAG, "[notify_sync] reconcile failed: ${t.message}")
        } finally {
            running = false
        }
    }

    private suspend fun notifyChanged() {
        runCatching { onSubscriptionsChanged?.invoke(subscriptions.all()) }
    }

    // ── subscriptions ────────────────────────────────────────────────────────

    private suspend fun mergeSubscriptions(
        uid: String,
        cloud: List<Map<String, Any?>>,
    ): List<Map<String, Any?>> {
        val push = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        var changed = false

        for (row in cloud) {
            val sourceId = (row["source_id"] ?: "").toString()
            val url = (row["url"] ?: "").toString()
            if (sourceId.isEmpty() || url.isEmpty()) continue
            seen.add(subId(sourceId, url))

            val local = findLocal(sourceId, url)
            val removedLocally = subscriptions.removedAt(sourceId, url)
            val deletedAt = parseIsoMs(row["deleted_at"])
            val cloudAt = parseIsoMs(row["updated_at"]) ?: 0L

            if (deletedAt != null) {
                if (local != null && (local.updatedAt ?: 0L) > deletedAt) {
                    push.add(subRow(uid, local))
                } else {
                    if (local != null) changed = true
                    if (local != null || removedLocally == null) {
                        subscriptions.applyRemovedAt(sourceId, url, deletedAt)
                    }
                }
                continue
            }

            if (removedLocally != null && removedLocally >= cloudAt) {
                push.add(removedRow(uid, sourceId, url, removedLocally))
            } else if (local == null) {
                if (removedLocally != null) subscriptions.clearRemoval(sourceId, url)
                subscriptions.put(fromRow(row))
                changed = true
            } else {
                val cloudCount = (row["last_count"] as? Number)?.toInt() ?: 0
                if (cloudCount > local.lastCount) {
                    subscriptions.setCount(sourceId, url, cloudCount)
                    changed = true
                } else if (local.lastCount > cloudCount) {
                    push.add(subRow(uid, local))
                }
            }
        }

        for (s in subscriptions.all()) {
            if (!seen.contains(subId(s.sourceId, s.url))) {
                push.add(subRow(uid, s))
            }
        }
        for (r in subscriptions.removals()) {
            if (!seen.contains(subId(r.sourceId, r.url))) {
                push.add(removedRow(uid, r.sourceId, r.url, r.at))
            }
        }
        if (changed) notifyChanged()
        return push
    }

    private fun findLocal(sourceId: String, url: String): Subscription? =
        subscriptions.all().firstOrNull { it.sourceId == sourceId && it.url == url }

    private fun subRow(uid: String, s: Subscription): Map<String, Any?> = linkedMapOf(
        "user_key" to uid,
        "profile_id" to "",
        "id" to subId(s.sourceId, s.url),
        "source_id" to s.sourceId,
        "source_name" to (
            s.sourceName
                ?: sourceName?.invoke(s.sourceId)
                ?: if (s.sourceId.startsWith("cs:")) s.sourceId.substring(3) else ""
            ),
        "url" to s.url,
        "title" to s.title,
        "cover" to s.cover,
        "cover_headers" to s.coverHeaders,
        "last_count" to s.lastCount,
        "mode" to s.mode.wireName,
        "updated_at" to iso(s.updatedAt),
        "deleted_at" to null,
    )

    private fun removedRow(
        uid: String,
        sourceId: String,
        url: String,
        at: Long,
    ): Map<String, Any?> = linkedMapOf(
        "user_key" to uid,
        "profile_id" to "",
        "id" to subId(sourceId, url),
        "source_id" to sourceId,
        "url" to url,
        "title" to "",
        "updated_at" to iso(at),
        "deleted_at" to iso(at),
    )

    private fun fromRow(row: Map<String, Any?>): Subscription {
        val rawHeaders = row["cover_headers"] as? Map<*, *>
        val headers = rawHeaders?.entries?.associate { (k, v) -> k.toString() to v.toString() }
        val modeRaw = row["mode"]?.toString()
        val mode = ContentMode.entries.firstOrNull { it.wireName == modeRaw } ?: ContentMode.ANIME
        val sName = row["source_name"] as? String
        return Subscription(
            sourceId = (row["source_id"] ?: "").toString(),
            url = (row["url"] ?: "").toString(),
            title = (row["title"] ?: "").toString(),
            cover = row["cover"] as? String,
            coverHeaders = headers,
            lastCount = (row["last_count"] as? Number)?.toInt() ?: 0,
            mode = mode,
            updatedAt = parseIsoMs(row["updated_at"]),
            sourceName = sName?.takeIf { it.isNotEmpty() },
        )
    }

    // ── notifications ────────────────────────────────────────────────────────

    private fun mergeNotifications(
        uid: String,
        cloud: List<Map<String, Any?>>,
    ): List<Map<String, Any?>> {
        val push = ArrayList<Map<String, Any?>>()
        val seen = HashSet<String>()
        val localRows = announcements.rows().associateBy { (it["id"] ?: "").toString() }

        for (row in cloud) {
            val refId = (row["ref_id"] ?: "").toString()
            if (refId.isEmpty()) continue
            seen.add(refId)
            val deletedAt = parseIsoMs(row["deleted_at"])
            if (deletedAt != null) {
                if (!announcements.isDeleted(refId) || localRows.containsKey(refId)) {
                    announcements.applyDeletedAt(refId, deletedAt)
                }
                continue
            }
            if (announcements.isDeleted(refId)) {
                push.add(noteRemovedRow(uid, refId, deletedAtOf(refId)))
                continue
            }
            val local = localRows[refId]
            if (local == null) {
                announcements.restoreRow(noteFromRow(row))
            } else {
                val cloudSeen = row["seen"] == true
                val localSeen = local["seen"] == true
                if (cloudSeen && !localSeen) {
                    announcements.markSeen(refId)
                } else if (localSeen && !cloudSeen) {
                    push.add(noteRow(uid, local))
                }
            }
        }
        for (r in localRows.values) {
            val id = (r["id"] ?: "").toString()
            if (!seen.contains(id)) push.add(noteRow(uid, r))
        }
        for ((id, at) in announcements.deletions()) {
            if (!seen.contains(id)) push.add(noteRemovedRow(uid, id, at))
        }
        return push
    }

    private fun deletedAtOf(id: String): Long {
        for ((dId, dAt) in announcements.deletions()) {
            if (dId == id) return dAt
        }
        return clock()
    }

    private fun noteRow(uid: String, raw: Map<*, *>): Map<String, Any?> {
        val refId = (raw["id"] ?: "").toString()
        return linkedMapOf(
            "user_key" to uid,
            "id" to hiveKey(refId),
            "ref_id" to refId,
            "title" to (raw["title"] ?: "").toString(),
            "body" to (raw["body"] ?: "").toString(),
            "type" to (raw["type"] ?: "info").toString(),
            "action_label" to raw["actionLabel"],
            "action_url" to raw["actionUrl"],
            "date" to raw["date"],
            "image_url" to raw["imageUrl"],
            "image_headers" to raw["imageHeaders"],
            "source_id" to raw["sourceId"],
            "show_url" to raw["showUrl"],
            "mode" to raw["mode"],
            "seen" to (raw["seen"] == true),
            "received_at" to ((raw["receivedAt"] as? Number)?.toLong() ?: 0L),
            "updated_at" to iso(null),
            "deleted_at" to null,
        )
    }

    private fun noteRemovedRow(uid: String, id: String, at: Long): Map<String, Any?> = linkedMapOf(
        "user_key" to uid,
        "id" to hiveKey(id),
        "ref_id" to id,
        "title" to "",
        "updated_at" to iso(at),
        "deleted_at" to iso(at),
    )

    private fun noteFromRow(row: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        "id" to row["ref_id"],
        "title" to row["title"],
        "body" to row["body"],
        "type" to row["type"],
        "actionLabel" to row["action_label"],
        "actionUrl" to row["action_url"],
        "date" to row["date"],
        "imageUrl" to row["image_url"],
        "imageHeaders" to row["image_headers"],
        "sourceId" to row["source_id"],
        "showUrl" to row["show_url"],
        "mode" to row["mode"],
        "seen" to (row["seen"] == true),
        "receivedAt" to row["received_at"],
    )

    // ── pushing ──────────────────────────────────────────────────────────────

    private suspend fun pushSubscriptions(rows: List<Map<String, Any?>>) {
        var i = 0
        while (i < rows.size) {
            remote.upsertSubscriptions(rows.subList(i, minOf(i + BATCH_SIZE, rows.size)))
            i += BATCH_SIZE
        }
    }

    private suspend fun pushNotifications(rows: List<Map<String, Any?>>) {
        var i = 0
        while (i < rows.size) {
            remote.upsertNotifications(rows.subList(i, minOf(i + BATCH_SIZE, rows.size)))
            i += BATCH_SIZE
        }
    }

    // ── pushing changes as they happen ───────────────────────────────────────

    fun start() {
        if (watchJobs.isNotEmpty()) return
        watchJobs.add(
            scope.launch {
                subscriptions.changes.collect { k ->
                    dirtySubs.add(k)
                    schedule()
                }
            },
        )
        watchJobs.add(
            scope.launch {
                announcements.changes.collect { k ->
                    dirtyNotes.add(k)
                    schedule()
                }
            },
        )
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        for (w in watchJobs) w.cancel()
        watchJobs.clear()
    }

    private fun schedule() {
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(pushDelayMs)
            flush()
        }
    }

    private suspend fun flush() {
        val uid = currentUserId()
        val subKeys = dirtySubs.toList()
        val noteKeys = dirtyNotes.toList()
        dirtySubs.clear()
        dirtyNotes.clear()
        if (uid == null || (subKeys.isEmpty() && noteKeys.isEmpty())) return

        try {
            val subs = ArrayList<Map<String, Any?>>()
            for (k in subKeys) {
                val v = subscriptions.getRaw(k)
                if (v is Map<*, *>) {
                    subs.add(subRow(uid, Subscription.fromMap(v)))
                } else if (v is List<*> && v.size >= 3 && v[0] is String) {
                    subs.add(
                        removedRow(
                            uid,
                            v[0] as String,
                            v[1].toString(),
                            (v[2] as? Number)?.toLong() ?: 0L,
                        ),
                    )
                }
            }
            val notes = ArrayList<Map<String, Any?>>()
            for (k in noteKeys) {
                val v = announcements.getRaw(k)
                if (v is Map<*, *>) {
                    notes.add(noteRow(uid, v))
                } else if (v is List<*> && v.size >= 2 && v[0] is String) {
                    notes.add(
                        noteRemovedRow(
                            uid,
                            v[0] as String,
                            (v[1] as? Number)?.toLong() ?: 0L,
                        ),
                    )
                }
            }
            if (subs.isNotEmpty()) pushSubscriptions(subs)
            if (notes.isNotEmpty()) pushNotifications(notes)
        } catch (t: Throwable) {
            Log.d(TAG, "[notify_sync] push failed: ${t.message}")
        }
    }

    // ── small helpers ────────────────────────────────────────────────────────

    private fun iso(ms: Long?): String {
        val target = ms ?: clock()
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(target))
    }

    companion object {
        private const val TAG = "NotifySync"
        private const val META_BOX = "library_sync_meta"
        private const val LAST_SYNC_KEY = "notify_last_sync"
        private const val USER_KEY = "notify_sync_user"
        private const val BATCH_SIZE = 200

        fun subId(sourceId: String, url: String): String = hiveKey("$sourceId|$url")

        private val ISO_PATTERNS = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
        )

        fun parseIsoMs(raw: Any?): Long? {
            val s = raw as? String ?: return null
            if (s.isEmpty()) return null
            for (pattern in ISO_PATTERNS) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(s)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}
