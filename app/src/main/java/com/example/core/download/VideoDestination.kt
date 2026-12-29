/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/video_destination.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

/** Where a finished video download should end up. */
enum class VideoDestination {
    /** Leave it in app-private storage (invisible to file managers, deleted on uninstall). */
    PRIVATE_STORAGE,

    /** A detected drive (USB / SSD / SD card) — a plain volume path. */
    DETECTED_VOLUME,

    /** A folder picked with the system picker (a `content://` tree URI). */
    SAF_TREE,

    /** The public `Downloads/Zangetsu` folder. */
    PUBLIC_DOWNLOADS,
}

/**
 * The single decision point for where a finished video download goes.
 *
 * `keepPrivate` always wins over a previously picked folder so an old SAF
 * location never silently overrides the private-storage toggle.
 */
fun videoDestination(
    keepPrivate: Boolean,
    locationUri: String?,
): VideoDestination {
    if (keepPrivate) return VideoDestination.PRIVATE_STORAGE
    if (!locationUri.isNullOrEmpty()) {
        return if (isUriPath(locationUri)) {
            VideoDestination.SAF_TREE
        } else {
            VideoDestination.DETECTED_VOLUME
        }
    }
    return VideoDestination.PUBLIC_DOWNLOADS
}
