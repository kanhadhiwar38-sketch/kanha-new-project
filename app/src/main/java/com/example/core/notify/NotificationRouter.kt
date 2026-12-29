/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/notification_router.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType

/**
 * Navigation hook wired once the Compose navigation host / DetailScreen route
 * is initialized.
 */
object NotificationRouterHooks {
    @Volatile
    var openDetail: (suspend (MediaItem) -> Unit)? = null
}

/**
 * Exact Kotlin port of `openShowFromNotification` from
 * `lib/core/notify/notification_router.dart`.
 *
 * Opens the Detail screen for the show a new-episode/chapter alert points to.
 * [payload] is `"sourceId|url"` (split on the FIRST `'|'`).
 */
suspend fun openShowFromNotification(payload: String?) {
    if (payload == null) return
    val i = payload.indexOf('|')
    if (i < 0) return
    val sourceId = payload.substring(0, i)
    val url = payload.substring(i + 1)
    if (sourceId.isEmpty() || url.isEmpty()) return

    val sub = sl.getOrNull<SubscriptionStore>()?.all()?.firstOrNull {
        it.sourceId == sourceId && it.url == url
    }
    val item = MediaItem(
        id = url,
        title = sub?.title.orEmpty(),
        url = url,
        type = when (sub?.mode) {
            ContentMode.MANGA -> ProviderType.MANGA
            ContentMode.NOVEL -> ProviderType.NOVEL
            else -> ProviderType.ANIME
        },
        sourceId = sourceId,
        cover = sub?.cover,
        coverHeaders = sub?.coverHeaders,
    )
    NotificationRouterHooks.openDetail?.invoke(item)
}
