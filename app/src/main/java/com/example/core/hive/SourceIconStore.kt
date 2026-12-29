/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/hive/source_icon_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.hive

/**
 * Temporary bridge contract for `AniyomiRepoEntry` until
 * `lib/core/aniyomi/aniyomi_repo.dart` is migrated.
 */
interface SourceIconRepoEntry {
    val pkg: String
    val iconUrl: String
}

/**
 * Exact Kotlin port of `SourceIconStore` from
 * `lib/core/hive/source_icon_store.dart`.
 *
 * Remembers `pkg -> icon URL` for Aniyomi and Mihon extensions.
 *
 * Those ecosystems load extensions from an APK, and the source objects they
 * hand back carry no icon — only the repo index knows where the logo lives.
 * The index is already fetched for browsing, installing and update checks, so
 * this just keeps what passes through: no extra request, and the picker can
 * read it synchronously while it builds its rows.
 *
 * Everything here is best-effort. A missing entry means the row keeps its
 * letter tile, which is the design either way.
 */
object SourceIconStore {
    const val BOX_NAME = "source_icons"

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    /** Icon URL for [pkg], or null when we have not seen its repo index yet. */
    fun urlFor(pkg: String): String? {
        val url = box?.getString(pkg)
        return if (url.isNullOrEmpty()) null else url
    }

    /**
     * Records every entry's icon. Best-effort: callers are parsing a repo
     * index and must not wait on, or fail because of, a cosmetic write.
     */
    fun recordAll(entries: Iterable<SourceIconRepoEntry>) {
        val activeBox = box ?: return
        val updates = LinkedHashMap<String, String>()
        for (e in entries) {
            if (e.pkg.isEmpty() || e.iconUrl.isEmpty()) continue
            if (activeBox.getString(e.pkg) == e.iconUrl) continue
            updates[e.pkg] = e.iconUrl
        }
        if (updates.isEmpty()) return
        activeBox.putAll(updates)
    }
}
