/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/external_subtitle_export.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Where the public subtitle sidecar should be written for a finished video. */
enum class ExternalSubtitleDestination {
    PRIVATE_STORAGE,
    SHARED_DOWNLOADS,
    BESIDE_VIDEO,
    SAF_TREE,
}

/**
 * Routes the public subtitle copy to the same user-visible destination as the
 * video. Private videos are never exported, even if a public folder is picked.
 */
fun externalSubtitleDestination(
    videoPath: String,
    privateStorageRoot: String,
    locationUri: String?,
): ExternalSubtitleDestination {
    if (!shouldExportSubtitleSidecars(videoPath, privateStorageRoot)) {
        return ExternalSubtitleDestination.PRIVATE_STORAGE
    }
    val location = locationUri?.trim()
    if (videoPath.startsWith("content://")) {
        return if (externalSubtitleTreeUri(videoPath) != null ||
            (location != null && location.startsWith("content://"))
        ) {
            ExternalSubtitleDestination.SAF_TREE
        } else {
            ExternalSubtitleDestination.SHARED_DOWNLOADS
        }
    }
    if (!location.isNullOrEmpty() && !location.startsWith("content://")) {
        val root = if (location.endsWith("/")) location else "$location/"
        if (videoPath.startsWith(root)) {
            return ExternalSubtitleDestination.BESIDE_VIDEO
        }
    }
    return ExternalSubtitleDestination.SHARED_DOWNLOADS
}

/** Recovers the granted SAF tree from a document URI returned for a video. */
fun externalSubtitleTreeUri(videoPath: String): String? {
    if (!videoPath.startsWith("content://")) return null
    val documentIndex = videoPath.indexOf("/document/")
    val treeIndex = videoPath.indexOf("/tree/")
    if (documentIndex < 0 || treeIndex < 0 || treeIndex > documentIndex) {
        return null
    }
    return videoPath.substring(0, documentIndex)
}

/** Private videos must never get a public subtitle sidecar. */
fun shouldExportSubtitleSidecars(
    videoPath: String,
    privateStorageRoot: String,
): Boolean {
    val root = if (privateStorageRoot.endsWith("/")) {
        privateStorageRoot
    } else {
        "$privateStorageRoot/"
    }
    return videoPath != privateStorageRoot && !videoPath.startsWith(root)
}

private val PATH_SEP_REGEX = Regex("""[/\\]""")
private val UNSAFE_SUB_LANG_REGEX = Regex("""[^A-Za-z0-9_-]""")

/** Names an exported sidecar so local players can associate it with [videoPath]. */
fun externalSubtitleFileName(
    videoPath: String,
    language: String,
    extension: String,
): String {
    var videoPathPart = runCatching { URI(videoPath).path }.getOrNull() ?: videoPath
    videoPathPart = try {
        URLDecoder.decode(videoPathPart, "UTF-8")
    } catch (_: Exception) {
        // Keep the original path when a content URI contains a malformed escape.
        videoPathPart
    }
    val videoName = videoPathPart.split(PATH_SEP_REGEX).last()
    val dot = videoName.lastIndexOf('.')
    val stem = if (dot > 0) videoName.substring(0, dot) else videoName
    val safeLanguage = language.trim().replace(UNSAFE_SUB_LANG_REGEX, "_")
    val safeExtension = if (extension.startsWith(".")) extension else ".$extension"
    return "$stem.${safeLanguage.ifEmpty { "sub" }}$safeExtension"
}

/**
 * MX Player and many file-browser players reliably scan SRT sidecars.
 * Preserves the original subtitle in app-private storage; converts only the
 * public copy when its source format is WebVTT.
 */
fun publicSubtitleExtension(sourcePath: String): String {
    val dot = sourcePath.lastIndexOf('.')
    if (dot < 0) return ".srt"
    val extension = sourcePath.substring(dot).lowercase(Locale.ROOT)
    return if (extension == ".vtt") ".srt" else extension
}

private val VTT_BLOCK_SPLIT = Regex("""\n\s*\n+""")
private val VTT_TO_SRT_TIMING = Regex(
    """^((?:\d+:)?\d{1,2}:\d{2})[.,](\d{1,3})\s*-->\s*""" +
        """((?:\d+:)?\d{1,2}:\d{2})[.,](\d{1,3})(?:\s+.*)?$""",
)

/**
 * Converts simple WebVTT cues to SRT for players that do not scan VTT files.
 * Cue text (including inline tags) is preserved; WebVTT cue settings are dropped.
 */
fun webVttToSrt(webVtt: String): String {
    val normalized = webVtt
        .removePrefix("\uFEFF")
        .replace("\r\n", "\n")
        .replace("\r", "\n")
    val blocks = normalized.split(VTT_BLOCK_SPLIT)
    val cues = mutableListOf<String>()
    for (rawBlock in blocks) {
        val lines = rawBlock.split('\n').toMutableList()
        while (lines.isNotEmpty() &&
            (lines.first().trim().startsWith("WEBVTT") ||
                lines.first().trim().startsWith("X-TIMESTAMP-MAP"))
        ) {
            lines.removeAt(0)
        }
        if (lines.isEmpty()) continue
        val head = lines.first().trim()
        if (head.startsWith("NOTE") || head == "STYLE" || head == "REGION") {
            continue
        }
        val timingIndex = lines.indexOfFirst { VTT_TO_SRT_TIMING.matches(it.trim()) }
        if (timingIndex < 0 || timingIndex + 1 >= lines.size) continue
        val match = VTT_TO_SRT_TIMING.find(lines[timingIndex].trim()) ?: continue
        val body = lines.drop(timingIndex + 1).joinToString("\n").trimEnd()
        if (body.trim().isEmpty()) continue
        cues.add(
            "${cues.size + 1}\n" +
                "${srtTimestamp(match.groupValues[1], match.groupValues[2])} --> " +
                "${srtTimestamp(match.groupValues[3], match.groupValues[4])}\n" +
                body,
        )
    }
    return if (cues.isEmpty()) "" else "${cues.joinToString("\n\n")}\n"
}

private fun srtTimestamp(clock: String, milliseconds: String): String {
    val parts = clock.split(':').map { it.padStart(2, '0') }.toMutableList()
    if (parts.size == 2) parts.add(0, "00")
    val ms = milliseconds.padEnd(3, '0').substring(0, 3)
    return "${parts.joinToString(":")},${ms}"
}
