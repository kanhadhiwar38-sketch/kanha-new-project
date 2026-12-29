/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Whether a stored download path is a SAF `content://` URI (vs a plain file
 * path). Used to route deletes through SAF helpers instead of `File`.
 */
fun isUriPath(path: String): Boolean = path.startsWith("content://")

/** Human-readable destination label for settings UI. */
fun downloadDestinationLabel(
    keepPrivate: Boolean,
    locationLabel: String?,
    publicFallback: String,
): String = if (keepPrivate) "Private (app storage)" else (locationLabel ?: publicFallback)

/**
 * Persists the user's chosen download folder (a SAF tree URI), privacy toggle,
 * and HLS worker-pool concurrency settings.
 */
class DownloadPrefs {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    /** The picked SAF directory tree URI, or null for the default location. */
    val locationUri: String?
        get() = box["locationUri"] as? String

    /** Short human name for the picked folder (for the settings subtitle). */
    val locationLabel: String?
        get() = box["locationLabel"] as? String

    fun setLocation(uri: String?, label: String?) {
        if (uri == null) {
            box.delete("locationUri")
            box.delete("locationLabel")
        } else {
            box.put("locationUri", uri)
            box.put("locationLabel", label)
        }
    }

    /**
     * Keep finished video downloads in app-private storage instead of copying
     * them to the public Downloads folder. Applies to new downloads only.
     */
    var keepPrivate: Boolean
        get() = box["keepPrivate"] as? Boolean ?: false
        set(value) = box.put("keepPrivate", value)

    /** How many different episodes download at the same time (default 3). */
    var parallelDownloads: Int
        get() = ((box["parallel"] as? Number)?.toInt() ?: 3).coerceIn(PARALLEL_MIN, PARALLEL_MAX)
        set(value) = box.put("parallel", value.coerceIn(PARALLEL_MIN, PARALLEL_MAX))

    /** How many segment connections a single HLS download uses (default 4). */
    var connectionsPerDownload: Int
        get() = ((box["connections"] as? Number)?.toInt() ?: 4)
            .coerceIn(CONNECTIONS_MIN, CONNECTIONS_MAX)
        set(value) = box.put("connections", value.coerceIn(CONNECTIONS_MIN, CONNECTIONS_MAX))

    companion object {
        const val BOX_NAME = "download_prefs"
        const val PARALLEL_MIN = 1
        const val PARALLEL_MAX = 10
        const val CONNECTIONS_MIN = 1
        const val CONNECTIONS_MAX = 8

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
