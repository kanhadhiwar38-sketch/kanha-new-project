/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/notifications_backup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import com.example.core.announce.AnnouncementStore
import com.example.core.notify.Subscription
import com.example.core.notify.SubscriptionStore

/**
 * The "Notifications & subscribed shows" backup bundle (`lib/core/backup/notifications_backup.dart`).
 */
class NotificationsBackup(
    private val subscriptions: () -> SubscriptionStore,
    private val announcements: () -> AnnouncementStore,
    private val onSubscriptionsChanged: (suspend (List<Subscription>) -> Unit)? = null,
) {
    fun build(): Map<String, Any?> = linkedMapOf(
        "subscriptions" to subscriptions().all().map { it.toMap() },
        "notifications" to announcements().rows(),
        "deleted" to announcements().deletedIds(),
    )

    suspend fun merge(data: Map<String, Any?>): List<String> {
        val failures = ArrayList<String>()
        val subs = subscriptions()
        val feed = announcements()

        var changed = false
        val rawSubs = data["subscriptions"]
        if (rawSubs is List<*>) {
            for (raw in rawSubs) {
                if (raw !is Map<*, *>) continue
                try {
                    val incoming = Subscription.fromMap(raw)
                    if (incoming.sourceId.isEmpty() || incoming.url.isEmpty()) continue
                    val local = subs.all().firstOrNull {
                        it.sourceId == incoming.sourceId && it.url == incoming.url
                    }
                    if (local == null) {
                        subs.put(incoming)
                        subs.clearRemoval(incoming.sourceId, incoming.url)
                        changed = true
                    } else if (incoming.lastCount > local.lastCount) {
                        subs.setCount(local.sourceId, local.url, incoming.lastCount)
                        changed = true
                    }
                } catch (_: Throwable) {
                    failures.add("A subscribed show")
                }
            }
        }
        if (changed) {
            runCatching { onSubscriptionsChanged?.invoke(subs.all()) }
        }

        val deleted = data["deleted"]
        if (deleted is List<*>) {
            for (id in deleted) {
                if (id !is String) continue
                try {
                    feed.applyDeleted(id)
                } catch (_: Throwable) {
                    failures.add("A deleted notification")
                }
            }
        }

        val rows = data["notifications"]
        if (rows is List<*>) {
            for (raw in rows) {
                if (raw !is Map<*, *>) continue
                try {
                    feed.restoreRow(raw)
                } catch (_: Throwable) {
                    failures.add("A notification")
                }
            }
        }
        return failures
    }
}
