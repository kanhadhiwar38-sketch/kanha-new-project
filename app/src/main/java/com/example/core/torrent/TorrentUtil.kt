/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/torrent/torrent_util.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.torrent

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

private val HEX_HASH_REGEX = Regex("^[a-fA-F0-9]{40}$")
private val BASE32_HASH_REGEX = Regex("^[A-Za-z2-7]{32}$")
private val ALLOWED_TRACKER_SCHEMES = setOf("http", "https", "udp", "ws", "wss")

/**
 * Whether a source URL is a torrent (magnet link or `.torrent` file) rather
 * than a directly-playable http(s) URL.
 */
fun isTorrentUrl(url: String): Boolean {
    val u = url.trim().lowercase(Locale.ROOT)
    return u.startsWith("magnet:") || u.endsWith(".torrent")
}

/** 40-char hex or 32-char base32 BitTorrent info hash. */
fun isValidTorrentHash(hash: String): Boolean =
    HEX_HASH_REGEX.matches(hash) || BASE32_HASH_REGEX.matches(hash)

private fun isTrackerUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
    return scheme in ALLOWED_TRACKER_SCHEMES
}

/**
 * Builds the exact magnet a Stremio torrent link describes. [fileIndex] is
 * forwarded as the conventional `so` parameter and preserved even when zero.
 * Returns `null` for a malformed hash.
 */
fun buildTorrentMagnet(
    infoHash: String,
    trackers: List<String> = emptyList(),
    fileIndex: Int? = null,
): String? {
    if (!isValidTorrentHash(infoHash)) return null
    if (fileIndex != null && fileIndex < 0) return null
    val parts = ArrayList<String>(2 + trackers.size)
    parts.add("xt=urn:btih:${infoHash.lowercase(Locale.ROOT)}")
    for (tracker in trackers) {
        if (isTrackerUrl(tracker)) {
            parts.add("tr=${URLEncoder.encode(tracker, Charsets.UTF_8.name())}")
        }
    }
    if (fileIndex != null) {
        parts.add("so=$fileIndex")
    }
    return "magnet:?${parts.joinToString("&")}"
}
