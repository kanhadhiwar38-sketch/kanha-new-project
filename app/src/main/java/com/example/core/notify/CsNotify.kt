/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/cs_notify.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Native CloudStream background worker bridge (replaces MethodChannel
 * `zangetsu/cloudstream` calls for `syncSubscriptions`,
 * `takePendingEpisodeAlerts`, and `checkSubscriptionsNow`).
 */
interface CsNotifyNativeBridge {
    suspend fun syncSubscriptions(subs: List<Map<String, Any?>>)
    suspend fun takePendingEpisodeAlerts(): String?
    suspend fun checkSubscriptionsNow()
}

object CsNotifyHooks {
    @Volatile
    var bridge: CsNotifyNativeBridge? = null
}

/**
 * Exact Kotlin port of `CsNotify` from
 * `lib/core/notify/cs_notify.dart`.
 */
object CsNotify {
    suspend fun sync(all: List<Subscription>) = withContext(Dispatchers.IO) {
        val cs = all.filter { it.sourceId.startsWith("cs:") }.map { s ->
            mapOf<String, Any?>(
                "apiName" to s.sourceId.substring(3),
                "url" to s.url,
                "title" to s.title,
                "lastCount" to s.lastCount,
            )
        }
        runCatching { CsNotifyHooks.bridge?.syncSubscriptions(cs) }
    }

    suspend fun takePendingAlerts(): String? = withContext(Dispatchers.IO) {
        runCatching { CsNotifyHooks.bridge?.takePendingEpisodeAlerts() }.getOrNull()
    }

    suspend fun checkNow() = withContext(Dispatchers.IO) {
        runCatching { CsNotifyHooks.bridge?.checkSubscriptionsNow() }
    }
}
