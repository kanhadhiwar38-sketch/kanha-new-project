/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/subscription_checker.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import com.example.core.logging.AppLogger
import com.example.core.repository.CatalogueRepository
import kotlinx.coroutines.withTimeout

/**
 * Exact Kotlin port of `SubscriptionChecker` from
 * `lib/core/notify/subscription_checker.dart`.
 *
 * Re-checks each non-CloudStream subscribed show for new episodes or chapters
 * and fires a notification + inbox log entry when the count has grown.
 */
class SubscriptionChecker(
    private val repo: CatalogueRepository,
    private val store: SubscriptionStore,
    private val alertLog: EpisodeAlertLog? = null,
) {
    @Volatile
    private var running: Boolean = false

    suspend fun checkAll() {
        if (running) return
        running = true
        try {
            for (sub in store.all()) {
                // CS sources are handled by native SubscriptionWorker.
                if (sub.sourceId.startsWith("cs:")) continue
                try {
                    val eps = withTimeout(25_000L) {
                        repo.episodes(sub.url, sourceId = sub.sourceId)
                    }
                    val count = eps.size
                    if (count <= 0) continue
                    if (count > sub.lastCount) {
                        if (sub.lastCount > 0) {
                            NotificationService.instance.showNewEpisode(
                                id = sub.key.hashCode() and 0x7FFFFFFF,
                                title = sub.title,
                                episode = count,
                                payload = "${sub.sourceId}|${sub.url}",
                                reading = sub.isReading,
                            )
                            alertLog?.record(
                                sourceId = sub.sourceId,
                                url = sub.url,
                                title = sub.title,
                                number = count,
                                mode = sub.mode,
                                cover = sub.cover,
                                coverHeaders = sub.coverHeaders,
                            )
                        }
                        store.setCount(sub.sourceId, sub.url, count)
                    }
                } catch (t: Throwable) {
                    AppLogger.instance.log(
                        "[notify] check failed · ${sub.sourceId} · ${sub.title} · ${t.message}",
                    )
                }
            }
        } finally {
            running = false
        }
    }
}
