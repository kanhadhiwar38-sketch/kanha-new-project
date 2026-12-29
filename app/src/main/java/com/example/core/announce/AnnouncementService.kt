/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/announce/announcement_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.announce

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Exact Kotlin port of `AnnouncementService` from
 * `lib/core/announce/announcement_service.dart`.
 *
 * Fetches the developer announcements feed (public JSON in the upstream app
 * repo) and records any not-yet-seen announcements targeting the running
 * version. Read-only and fail-safe: offline, down, or malformed JSON all
 * return `emptyList()` without throwing.
 */
class AnnouncementService(
    private val httpClient: OkHttpClient,
    private val store: AnnouncementStore,
    private val feedUrl: String = DEFAULT_ANNOUNCEMENTS_URL,
    private val currentVersionProvider: () -> String = { BuildConfig.VERSION_NAME },
) {
    /**
     * Fetch and store new announcements. Returns freshly-arrived ones matching
     * the running version window; out-of-window items are stored as seen.
     */
    suspend fun check(): List<Announcement> = withContext(Dispatchers.IO) {
        try {
            val client = httpClient.newBuilder()
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(feedUrl).get().build()
            val body = client.newCall(req).execute().use { res ->
                res.body?.string()
            }
            val list = extractList(body)
            if (list.isEmpty()) return@withContext emptyList()

            val current = normalizeVersion(currentVersionProvider())
            val fresh = ArrayList<Announcement>()
            var stamp = System.currentTimeMillis()
            for (raw in list) {
                if (raw !is Map<*, *>) continue
                val a = Announcement.fromJson(raw) ?: continue
                if (store.has(a.id)) continue
                store.saveNew(a, stamp)
                stamp += 1L // keep insertion order stable for history list
                if (targetsVersion(raw, current)) {
                    fresh.add(a)
                } else {
                    store.markSeen(a.id)
                }
            }
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun extractList(body: String?): List<*> {
        if (body.isNullOrBlank()) return emptyList<Any>()
        val data: Any? = try {
            anyAdapter.fromJson(body)
        } catch (_: Throwable) {
            return emptyList<Any>()
        }
        return when (data) {
            is Map<*, *> -> (data["announcements"] as? List<*>) ?: emptyList<Any>()
            is List<*> -> data
            else -> emptyList<Any>()
        }
    }

    private fun targetsVersion(raw: Map<*, *>, current: String): Boolean {
        val min = normalizeVersion((raw["minVersion"] ?: "").toString())
        val max = normalizeVersion((raw["maxVersion"] ?: "").toString())
        if (min.isNotEmpty() && compareVersions(current, min) < 0) return false
        if (max.isNotEmpty() && compareVersions(current, max) > 0) return false
        return true
    }

    companion object {
        /** Public announcements feed URL from upstream `lib/core/app_config.dart`. */
        const val DEFAULT_ANNOUNCEMENTS_URL =
            "https://raw.githubusercontent.com/Spyou/Zangetsu/main/announcements.json"

        private val VERSION_REGEX = Regex("""(\d+(?:\.\d+)*)""")
        private val anyAdapter = Moshi.Builder().build().adapter(Any::class.java)

        /** `"v1.6.0+12"` -> `"1.6.0"` (digits and dots only). */
        internal fun normalizeVersion(raw: String): String =
            VERSION_REGEX.find(raw.trim())?.groupValues?.get(1) ?: ""

        /** `-1` / `0` / `1` comparison of dotted-int versions. */
        internal fun compareVersions(a: String, b: String): Int {
            val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
            val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
            val len = maxOf(pa.size, pb.size)
            for (i in 0 until len) {
                val x = if (i < pa.size) pa[i] else 0
                val y = if (i < pb.size) pb[i] else 0
                if (x != y) return if (x > y) 1 else -1
            }
            return 0
        }
    }
}
