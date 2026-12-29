/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/subscription_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.mode.ContentMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class SubscriptionRemoval(
    val sourceId: String,
    val url: String,
    val at: Long,
)

/**
 * Exact Kotlin port of `Subscription` from
 * `lib/core/notify/subscription_store.dart`.
 */
data class Subscription(
    val sourceId: String,
    val url: String,
    val title: String,
    val cover: String? = null,
    val coverHeaders: Map<String, String>? = null,
    val lastCount: Int = 0,
    val mode: ContentMode = ContentMode.ANIME,
    val updatedAt: Long? = null,
    val sourceName: String? = null,
) {
    val key: String
        get() = "$sourceId|$url"

    val isReading: Boolean
        get() = mode != ContentMode.ANIME

    val unit: String
        get() = if (isReading) "Chapter" else "Episode"

    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "sourceId" to sourceId,
        "url" to url,
        "title" to title,
        "cover" to cover,
        "coverHeaders" to coverHeaders,
        "lastCount" to lastCount,
        "mode" to mode.wireName,
    ).apply {
        if (updatedAt != null) put("updatedAt", updatedAt)
        if (sourceName != null) put("sourceName", sourceName)
    }

    companion object {
        fun fromMap(m: Map<*, *>): Subscription {
            val rawHeaders = m["coverHeaders"]
            val headers = if (rawHeaders is Map<*, *>) {
                rawHeaders.entries.associate { (k, v) -> k.toString() to v.toString() }
            } else {
                null
            }
            val rawMode = m["mode"]?.toString()
            val mode = ContentMode.entries.firstOrNull { it.wireName == rawMode } ?: ContentMode.ANIME
            val sName = m["sourceName"] as? String
            return Subscription(
                sourceId = (m["sourceId"] ?: "").toString(),
                url = (m["url"] ?: "").toString(),
                title = (m["title"] ?: "").toString(),
                cover = m["cover"] as? String,
                coverHeaders = headers,
                lastCount = (m["lastCount"] as? Number)?.toInt() ?: 0,
                mode = mode,
                updatedAt = (m["updatedAt"] as? Number)?.toLong(),
                sourceName = sName?.takeIf { it.isNotEmpty() },
            )
        }
    }
}

/**
 * Exact Kotlin port of `SubscriptionStore` from
 * `lib/core/notify/subscription_store.dart`.
 */
class SubscriptionStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val changes: SharedFlow<String> = _changes.asSharedFlow()

    fun all(): List<Subscription> = box.values
        .filterIsInstance<Map<*, *>>()
        .map { Subscription.fromMap(it) }
        .filter { it.url.isNotEmpty() }

    fun getRaw(boxKey: String): Any? = box[boxKey]

    fun contains(sourceId: String, url: String): Boolean =
        box.containsKey(keyFor(sourceId, url))

    fun add(sub: Subscription) {
        val stamped = sub.copy(updatedAt = System.currentTimeMillis())
        put(stamped)
        val tk = tombstoneKeyFor(sub.sourceId, sub.url)
        box.delete(tk)
        _changes.tryEmit(tk)
    }

    fun put(sub: Subscription) {
        val k = keyFor(sub.sourceId, sub.url)
        box.put(k, sub.toMap())
        _changes.tryEmit(k)
    }

    fun remove(sourceId: String, url: String) {
        val k = keyFor(sourceId, url)
        val tk = tombstoneKeyFor(sourceId, url)
        box.delete(k)
        box.put(tk, listOf(sourceId, url, System.currentTimeMillis()))
        _changes.tryEmit(tk)
    }

    fun applyRemovedAt(sourceId: String, url: String, at: Long) {
        val k = keyFor(sourceId, url)
        val tk = tombstoneKeyFor(sourceId, url)
        box.delete(k)
        box.put(tk, listOf(sourceId, url, at))
        _changes.tryEmit(tk)
    }

    fun clearRemoval(sourceId: String, url: String) {
        val tk = tombstoneKeyFor(sourceId, url)
        box.delete(tk)
        _changes.tryEmit(tk)
    }

    fun removedAt(sourceId: String, url: String): Long? {
        val raw = box[tombstoneKeyFor(sourceId, url)] as? List<*> ?: return null
        return if (raw.size >= 3) (raw[2] as? Number)?.toLong() else null
    }

    fun removals(): List<SubscriptionRemoval> = box.values.mapNotNull { raw ->
        if (raw is List<*> && raw.size >= 3 && raw[0] is String && raw[1] is String) {
            SubscriptionRemoval(
                sourceId = raw[0] as String,
                url = raw[1] as String,
                at = (raw[2] as? Number)?.toLong() ?: 0L,
            )
        } else {
            null
        }
    }

    fun clearLocal() {
        box.clear()
    }

    fun setCount(sourceId: String, url: String, count: Int) {
        val k = keyFor(sourceId, url)
        val raw = box[k] as? Map<*, *> ?: return
        box.put(k, Subscription.fromMap(raw).copy(lastCount = count).toMap())
        _changes.tryEmit(k)
    }

    companion object {
        const val BOX_NAME = "subscriptions"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        fun keyFor(sourceId: String, url: String): String =
            hiveKey("$sourceId|$url")

        fun tombstoneKeyFor(sourceId: String, url: String): String =
            hiveKey("deleted:$sourceId|$url")
    }
}
