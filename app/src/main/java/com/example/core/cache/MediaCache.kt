/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/cache/media_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.cache

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Exact Kotlin port of `MediaCache` from `lib/core/cache/media_cache.dart`.
 *
 * Sizes and clears the app's transient media caches — the image disk cache
 * plus the in-memory image cache and remaining OS cache dir contents. It NEVER
 * touches downloads, `SafeBox` files, or any user data under `filesDir`.
 */
object MediaCache {
    /**
     * Hook for clearing the in-memory image cache (wired to Coil's
     * `MemoryCache.clear()` when Coil is enabled for UI screens).
     */
    var onClearMemoryImageCache: (() -> Unit)? = null

    /**
     * Approximate on-disk cache size in bytes (`context.cacheDir`).
     * Read-only — safe to call anytime.
     */
    suspend fun sizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        try {
            dirSize(context.applicationContext.cacheDir)
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * Clears the app's disposable caches: [AppImageCache], the in-memory image
     * cache hook, AND everything else in `context.cacheDir` (native HTTP/image
     * caches, temp subtitle/backup/APK files). Downloads live under `filesDir`,
     * so they are never touched.
     */
    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        // 1. Image disk cache index & files.
        try {
            AppImageCache.clear()
        } catch (_: Throwable) {
        }

        // 2. In-memory image cache.
        try {
            onClearMemoryImageCache?.invoke()
        } catch (_: Throwable) {
        }

        // 3. Remaining cache-dir contents (native caches are the bulk of the size).
        try {
            val dir = context.applicationContext.cacheDir
            dir.listFiles()?.forEach { entry ->
                try {
                    entry.deleteRecursively()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        val rootCanonical = try {
            dir.canonicalPath
        } catch (_: Throwable) {
            return 0L
        }
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = try {
                current.listFiles()
            } catch (_: Throwable) {
                null
            } ?: continue
            for (child in children) {
                try {
                    // Guard against following symlinks outside cacheDir (API 24 compatible).
                    if (!child.canonicalPath.startsWith(rootCanonical)) continue
                    if (child.isDirectory) {
                        stack.add(child)
                    } else if (child.isFile) {
                        total += child.length()
                    }
                } catch (_: Throwable) {
                }
            }
        }
        return total
    }

    /** Human-readable size, e.g. `"4.8 MB"` / `"512 KB"` / `"0 B"`. */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
