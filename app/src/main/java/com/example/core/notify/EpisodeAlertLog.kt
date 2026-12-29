/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/episode_alert_log.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import com.example.core.announce.Announcement
import com.example.core.announce.AnnouncementStore
import com.example.core.mode.ContentMode
import org.json.JSONArray
import java.util.Calendar

/**
 * Exact Kotlin port of `EpisodeAlertLog` from
 * `lib/core/notify/episode_alert_log.dart`.
 *
 * Puts every "new episode / chapter" alert into the Notifications list
 * ([AnnouncementStore]) as well as the system tray.
 */
class EpisodeAlertLog(private val store: AnnouncementStore) {

    fun record(
        sourceId: String,
        url: String,
        title: String,
        number: Int,
        mode: ContentMode,
        cover: String? = null,
        coverHeaders: Map<String, String>? = null,
        atMs: Long? = null,
    ) {
        try {
            val reading = mode != ContentMode.ANIME
            val whenMs = atMs ?: System.currentTimeMillis()
            val cal = Calendar.getInstance().apply { timeInMillis = whenMs }
            val date = "%04d-%02d-%02d".format(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
            store.saveNew(
                Announcement(
                    id = idFor(sourceId, url, number),
                    title = title.ifEmpty { if (reading) "New chapter" else "New episode" },
                    body = "${if (reading) "Chapter" else "Episode"} $number is out",
                    type = "episode",
                    date = date,
                    imageUrl = cover?.takeIf { it.isNotEmpty() },
                    sourceId = sourceId,
                    showUrl = url,
                    mode = mode.wireName,
                    imageHeaders = coverHeaders,
                ),
                receivedAt = whenMs,
            )
        } catch (_: Throwable) {
        }
    }

    suspend fun recordPendingFromNative(subs: SubscriptionStore) {
        val raw = CsNotify.takePendingAlerts()
        if (raw.isNullOrEmpty()) return
        recordFromJson(raw, subs)
    }

    fun recordFromJson(raw: String, subs: SubscriptionStore) {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val allSubs = subs.all()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val api = item.optString("apiName", "")
            val url = item.optString("url", "")
            val number = item.optInt("episode", 0)
            if (api.isEmpty() || url.isEmpty() || number <= 0) continue

            val sourceId = "cs:$api"
            val sub = allSubs.firstOrNull { it.sourceId == sourceId && it.url == url }
            val atMs = if (item.has("at") && !item.isNull("at")) {
                item.optLong("at", System.currentTimeMillis())
            } else {
                System.currentTimeMillis()
            }
            record(
                sourceId = sourceId,
                url = url,
                title = sub?.title ?: item.optString("title", ""),
                number = number,
                mode = sub?.mode ?: ContentMode.ANIME,
                cover = sub?.cover,
                coverHeaders = sub?.coverHeaders,
                atMs = atMs,
            )
        }
    }

    companion object {
        fun idFor(sourceId: String, url: String, number: Int): String =
            "ep:$sourceId|$url|$number"
    }
}
