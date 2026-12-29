/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/hive/source_origin_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.hive

/**
 * Exact Kotlin port of `SourceOriginStore` from
 * `lib/core/hive/source_origin_store.dart`.
 *
 * Remembers which repo an extension was installed from (`pkg -> repo base URL`).
 * An installed APK doesn't say, and the sources screens group by it.
 *
 * Best-effort, like [SourceIconStore]: without an entry the screen looks the
 * extension up in the added repos instead.
 */
object SourceOriginStore {
    const val BOX_NAME = "source_origins"

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    fun repoFor(pkg: String): String? = box?.getString(pkg)

    fun record(pkg: String, repoBaseUrl: String) {
        if (pkg.isEmpty() || repoBaseUrl.isEmpty() || repoFor(pkg) == repoBaseUrl) {
            return
        }
        box?.put(pkg, repoBaseUrl)
    }
}
