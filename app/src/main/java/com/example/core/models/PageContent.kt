/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/page_content.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Exact Kotlin port of `lib/core/models/page_content.dart`.
 *
 * Leaf content for reading sources — the analogue of `VideoSource` for
 * manga (page images) and novels (chapter text).
 */
data class PageImage(
    val url: String,
    val headers: Map<String, String>? = null,
) {
    companion object {
        fun fromJson(j: Any?): PageImage? {
            if (j !is Map<*, *>) return null
            val url = j["url"] as? String
            if (url.isNullOrEmpty()) return null
            val h = j["headers"]
            val headersMap = if (h is Map<*, *>) {
                h.entries.associate { (k, v) -> k.toString() to v.toString() }
            } else {
                null
            }
            return PageImage(url = url, headers = headersMap)
        }

        fun listFromJson(j: Any?): List<PageImage> {
            if (j !is List<*>) return emptyList()
            return j.mapNotNull(::fromJson)
        }
    }
}

data class ChapterText(
    val html: String,
    val title: String? = null,
    /**
     * Absolute path of the folder this HTML was read from — set only for a
     * downloaded chapter, so the reader can resolve an `<img>`'s relative
     * `src` against it. Null for anything fetched live from the source.
     */
    val folder: String? = null,
) {
    companion object {
        fun fromJson(j: Map<*, *>): ChapterText = ChapterText(
            html = (j["html"] ?: j["text"] ?: "").toString(),
            title = j["title"]?.toString(),
        )
    }
}
