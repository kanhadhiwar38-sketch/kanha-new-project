/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/provider_downloader.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import com.example.core.error.NetworkException
import com.example.core.error.ProviderException
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal object ProviderIsoTime {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")
    private val patterns = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
    )

    fun format(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = utc
        return sdf.format(Date(epochMs))
    }

    fun parseOrEpoch(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val normalized = normalizeFractionalSeconds(raw.trim())
        for (p in patterns) {
            try {
                val sdf = SimpleDateFormat(p, Locale.US)
                sdf.timeZone = utc
                val d = sdf.parse(normalized)
                if (d != null) return d.time
            } catch (_: Throwable) {
            }
        }
        return 0L
    }

    private fun normalizeFractionalSeconds(s: String): String {
        val dot = s.indexOf('.')
        if (dot == -1) return s
        var end = dot + 1
        while (end < s.length && s[end].isDigit()) end++
        val frac = s.substring(dot + 1, end)
        val ms = when {
            frac.length >= 3 -> frac.substring(0, 3)
            else -> frac.padEnd(3, '0')
        }
        return s.substring(0, dot + 1) + ms + s.substring(end)
    }
}

data class CachedProvider(
    val name: String,
    val jsCode: String,
    val url: String,
    val fetchedAtMs: Long,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "jsCode" to jsCode,
        "url" to url,
        "fetchedAt" to ProviderIsoTime.format(fetchedAtMs),
    )

    companion object {
        fun fromJson(j: Map<*, *>): CachedProvider = CachedProvider(
            name = j["name"] as String,
            jsCode = j["jsCode"] as String,
            url = j["url"] as String,
            fetchedAtMs = ProviderIsoTime.parseOrEpoch(j["fetchedAt"] as? String),
        )
    }
}

/**
 * Minimal contract `ProviderRegistry` needs to fetch and evict repo provider JS.
 */
interface ProviderJsFetcher {
    suspend fun fetch(
        name: String,
        url: String,
        force: Boolean = false,
    ): CachedProvider

    suspend fun remove(name: String)
}

/**
 * Downloads provider / extractor JS from raw URLs and caches them in [SafeBox].
 */
class ProviderDownloader(
    private val httpClient: OkHttpClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : ProviderJsFetcher {

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    override suspend fun fetch(
        name: String,
        url: String,
        force: Boolean,
    ): CachedProvider = withContext(Dispatchers.IO) {
        val cached = read(name)
        val now = clockMs()
        if (!force && cached != null && (now - cached.fetchedAtMs) < MAX_AGE_MS) {
            return@withContext cached
        }
        try {
            // Bust Fastly edge cache (~5 min on raw.githubusercontent.com) whenever
            // downloading fresh JS.
            val sep = if (url.contains('?')) '&' else '?'
            val fetchUrl = "$url${sep}_=$now"
            val req = Request.Builder()
                .url(fetchUrl)
                .header("Cache-Control", "no-cache")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code >= 400) {
                    if (cached != null) return@withContext cached
                    throw NetworkException("Failed to download $name", statusCode = resp.code)
                }
                val js = resp.body?.string().orEmpty()
                if (js.trim().isEmpty()) {
                    if (cached != null) return@withContext cached
                    throw ProviderException("Downloaded provider $name is empty")
                }
                val entry = CachedProvider(
                    name = name,
                    jsCode = js,
                    url = url,
                    fetchedAtMs = clockMs(),
                )
                box.put(name, entry.toJson())
                entry
            }
        } catch (e: IOException) {
            if (cached != null) return@withContext cached
            throw NetworkException("Network error: ${e.message}")
        }
    }

    private fun read(name: String): CachedProvider? {
        val raw = box[name] as? Map<*, *> ?: return null
        return try {
            CachedProvider.fromJson(raw)
        } catch (_: Throwable) {
            null
        }
    }

    fun readCached(name: String): CachedProvider? = read(name)

    override suspend fun remove(name: String) {
        box.delete(name)
    }

    suspend fun clear() {
        box.clear()
    }

    companion object {
        const val BOX_NAME = "provider_js_cache"
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
