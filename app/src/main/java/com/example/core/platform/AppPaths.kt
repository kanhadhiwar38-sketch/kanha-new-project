/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/platform/app_paths.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.platform

import android.content.Context
import java.io.File

/**
 * Writable app-private directory for durable-ish files (logs, staged fonts,
 * extension payloads, …).
 *
 * Android uses [Context.getFilesDir] (matching Flutter's
 * `getApplicationSupportDirectory()`). The Apple TV `Caches` workaround in
 * upstream `app_paths.dart` is intentionally omitted on Android.
 */
object AppPaths {
    /**
     * Returns the writable app-private root directory, creating it if missing.
     */
    fun getWritableAppDirectory(context: Context): File {
        val dir = context.applicationContext.filesDir
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Returns a named subdirectory under [getWritableAppDirectory], created if
     * missing.
     */
    fun writableAppSubdir(context: Context, name: String): File {
        val dir = File(getWritableAppDirectory(context), name)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
}
