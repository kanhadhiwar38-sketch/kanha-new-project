/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/home_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.BrowseMore
import com.example.core.models.HomeSection
import com.example.core.models.MediaItem

/**
 * Last good Home rows, persisted per source so launch shows real content
 * instantly and refreshes silently underneath.
 */
object HomeCache {
    const val BOX_NAME = "home_cache"
    const val MAX_ITEMS_PER_SECTION = 30
    const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) {
            openBoxSafely(BOX_NAME)
        }
    }

    private fun key(sourceId: String, kind: String): String = "$sourceId|$kind"

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    fun clearSource(sourceId: String) {
        try {
            val b = box ?: return
            val prefix = "$sourceId|"
            for (k in b.keys.toList()) {
                if (k.startsWith(prefix)) {
                    b.delete(k)
                }
            }
        } catch (_: Exception) {
            // Cache invalidation must never break a setting change or Home load.
        }
    }

    fun read(sourceId: String, kind: String): List<HomeSection>? {
        return try {
            val b = box ?: return null
            val raw = b[key(sourceId, kind)] as? Map<*, *> ?: return null
            val savedAt = (raw["savedAtMs"] as? Number)?.toLong() ?: return null
            if (System.currentTimeMillis() - savedAt > MAX_AGE_MS) return null
            val sections = raw["sections"] as? List<*> ?: return null
            if (sections.isEmpty()) return null
            val out = ArrayList<HomeSection>(sections.size)
            for (s in sections) {
                val sm = s as? Map<*, *> ?: continue
                val items = sm["items"] as? List<*> ?: continue
                val decoded = ArrayList<MediaItem>(items.size)
                for (j in items) {
                    val jm = j as? Map<*, *> ?: continue
                    runCatching {
                        @Suppress("UNCHECKED_CAST")
                        decoded.add(MediaItem.fromJson(jm as Map<String, Any?>))
                    }
                }
                if (decoded.isEmpty()) continue
                var more: BrowseMore? = null
                val rawMore = sm["more"] as? Map<*, *>
                if (rawMore != null) {
                    val mSource = rawMore["sourceId"]?.toString()
                    val mKind = rawMore["kind"]?.toString()
                    if (!mSource.isNullOrEmpty() && !mKind.isNullOrEmpty()) {
                        more = BrowseMore(
                            sourceId = mSource,
                            kind = mKind,
                            categoryId = rawMore["categoryId"]?.toString(),
                        )
                    }
                }
                out.add(
                    HomeSection(
                        title = "${sm["title"] ?: ""}",
                        items = decoded,
                        more = more,
                        lazyFallback = sm["lazyFallback"] == true,
                    ),
                )
            }
            out.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    fun write(
        sourceId: String,
        kind: String,
        sections: List<HomeSection>,
    ) {
        try {
            val b = box
            if (b == null || sections.isEmpty()) return
            val encodedSections = sections.map { s ->
                linkedMapOf<String, Any?>(
                    "title" to s.title,
                    "items" to s.items.take(MAX_ITEMS_PER_SECTION).map { it.toJson() },
                    "lazyFallback" to s.lazyFallback,
                ).apply {
                    s.more?.let { m ->
                        put(
                            "more",
                            linkedMapOf<String, Any?>(
                                "sourceId" to m.sourceId,
                                "kind" to m.kind,
                                "categoryId" to m.categoryId,
                            ),
                        )
                    }
                }
            }
            b.put(
                key(sourceId, kind),
                linkedMapOf<String, Any?>(
                    "savedAtMs" to System.currentTimeMillis(),
                    "sections" to encodedSections,
                ),
            )
        } catch (_: Exception) {
            // Cache must never break a load.
        }
    }
}
