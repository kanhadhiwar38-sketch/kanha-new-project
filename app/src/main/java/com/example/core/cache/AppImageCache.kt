/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/cache/app_image_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.cache

import android.content.Context
import java.io.File

/**
 * Descriptor for a cached network image request, replacing Flutter's
 * `CachedNetworkImageProvider` options until Coil is enabled for UI screens.
 */
data class ImageCacheRequest(
    val url: String,
    val headers: Map<String, String>? = null,
    val maxWidth: Int? = null,
    val maxHeight: Int? = null,
)

/**
 * Android port of `AppImageCache` from `lib/core/cache/app_image_cache.dart`.
 *
 * On upstream Apple TV this worked around read-only Application Support by
 * routing `flutter_cache_manager` metadata into `Library/Caches`. On Android,
 * `context.cacheDir/image_cache` is always writable, so this centralizes the
 * shared disk cache directory, limits, and request metadata used by image
 * loaders (Coil will be wired directly to [cacheDir] when UI screens land).
 */
object AppImageCache {
    const val CACHE_KEY = "zangetsuImageCache"
    const val CACHE_SUBDIR = "image_cache"
    const val INDEX_FILE = "cache_index.json"
    const val STALE_PERIOD_DAYS = 14L
    const val STALE_PERIOD_MS = STALE_PERIOD_DAYS * 24L * 60L * 60L * 1000L
    const val MAX_CACHE_OBJECTS = 400

    @Volatile
    private var initializedDir: File? = null

    /** Initializes and returns the writable app-cache image directory. */
    fun init(context: Context): File {
        initializedDir?.let { return it }
        synchronized(this) {
            initializedDir?.let { return it }
            val dir = File(context.applicationContext.cacheDir, CACHE_SUBDIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            initializedDir = dir
            return dir
        }
    }

    /** Active cache directory, or null if [init] has not run yet. */
    val cacheDir: File?
        get() = initializedDir

    /** Index file path matching upstream `cache_index.json`. */
    val indexFile: File?
        get() = initializedDir?.let { File(it, INDEX_FILE) }

    /** Builds a reusable [ImageCacheRequest] matching upstream `imageProvider(...)`. */
    fun imageRequest(
        url: String,
        headers: Map<String, String>? = null,
        maxWidth: Int? = null,
        maxHeight: Int? = null,
    ): ImageCacheRequest = ImageCacheRequest(
        url = url,
        headers = headers,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
    )

    /** Returns the current on-disk byte size of the image cache directory. */
    fun cacheSizeBytes(): Long {
        val dir = initializedDir ?: return 0L
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Clears all cached image files under [cacheDir]. */
    fun clear() {
        val dir = initializedDir ?: return
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }
}
