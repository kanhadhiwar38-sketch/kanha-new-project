/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/share/local_video_link.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.share

import android.net.Uri
import com.example.core.models.Episode
import com.example.core.models.SourceContainer
import com.example.core.models.VideoSource
import java.util.Locale

/**
 * Payload produced when the app opens an external local video (`file://` or `content://`).
 */
data class LocalVideoLaunchRequest(
    val sourceId: String = LocalVideoLink.LOCAL_SOURCE_ID,
    val episodes: List<Episode>,
    val startIndex: Int = 0,
    val showTitle: String,
    val resolveSources: suspend (Episode) -> List<VideoSource>,
)

/**
 * Handles a video file handed to the app from outside via `ACTION_VIEW` on a
 * `file://` or `content://` URI.
 */
object LocalVideoLink {
    const val LOCAL_SOURCE_ID: String = "local:file"

    private val SCHEMES = setOf("file", "content")
    private val EXTS = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "m3u8", "mpd", "flv",
        "3gp", "wmv", "mpg", "mpeg", "ogv",
    )

    fun matches(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme !in SCHEMES) return false
        val path = uri.path?.lowercase(Locale.US).orEmpty()
        val dot = path.lastIndexOf('.')
        if (dot < 0 || dot == path.length - 1) {
            return scheme == "content"
        }
        return path.substring(dot + 1) in EXTS
    }

    fun titleFor(uri: Uri): String {
        val segs = uri.pathSegments.orEmpty().filter { it.isNotEmpty() }
        if (segs.isEmpty()) return "Video"
        val last = Uri.decode(segs.last())
        val slash = last.lastIndexOf('/')
        val name = if (slash >= 0) last.substring(slash + 1) else last
        return name.ifEmpty { "Video" }
    }

    fun launchRequest(uri: Uri): LocalVideoLaunchRequest {
        val raw = uri.toString()
        val title = titleFor(uri)
        val ep = Episode(id = raw, title = title, url = raw)
        return LocalVideoLaunchRequest(
            sourceId = LOCAL_SOURCE_ID,
            episodes = listOf(ep),
            startIndex = 0,
            showTitle = title,
            resolveSources = {
                listOf(
                    VideoSource(
                        url = raw,
                        container = SourceContainer.MP4,
                        quality = "Local",
                        label = title,
                    ),
                )
            },
        )
    }
}
