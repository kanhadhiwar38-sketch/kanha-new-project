/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_source_info.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

/**
 * A single source entry as returned by the native `listSources` bridge call.
 *
 * Field names match the JSON keys emitted by `AniyomiBridge.sourcesJson()`.
 */
data class AniyomiSourceInfo(
    /** Numeric source id matching `AnimeSource.id` on the native side. */
    val id: Long,
    val name: String,
    val lang: String,
    /** The source's base URL; empty string for non-HTTP sources. */
    val baseUrl: String,
    /** Package name of the owning extension APK. */
    val pkg: String,
    /** Whether the extension is flagged as not-safe-for-work. */
    val isNsfw: Boolean,
    /** Default HTTP headers for this source (e.g. Referer, User-Agent). */
    val headers: Map<String, String> = emptyMap(),
    /** Extension versionName from the APK manifest (display only). */
    val version: String = "",
    /** Extension versionCode from the APK manifest (used for update comparisons). */
    val versionCode: Int = 0,
) {
    /** Alias matching Dart field name `nsfw`. */
    val nsfw: Boolean
        get() = isNsfw

    companion object {
        fun fromJson(json: Map<String, Any?>): AniyomiSourceInfo {
            val rawHeaders = json["headers"] as? Map<*, *>
            val parsedHeaders = if (rawHeaders != null && rawHeaders.isNotEmpty()) {
                rawHeaders.entries.associate { (k, v) -> k.toString() to v.toString() }
            } else {
                emptyMap()
            }
            return AniyomiSourceInfo(
                id = (json["id"] as Number).toLong(),
                name = json["name"] as? String ?: "",
                lang = json["lang"] as? String ?: "",
                baseUrl = json["baseUrl"] as? String ?: "",
                pkg = json["pkg"] as? String ?: "",
                version = json["version"] as? String ?: "",
                versionCode = (json["versionCode"] as? Number)?.toInt() ?: 0,
                isNsfw = json["nsfw"] as? Boolean ?: false,
                headers = parsedHeaders,
            )
        }
    }
}
