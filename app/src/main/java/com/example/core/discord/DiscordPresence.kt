/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_presence.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import com.example.core.models.Episode
import com.example.core.models.episodePresenceDetails

/** Presence "details" line: episode number plus a real title when known (max 128 chars). */
fun discordEpisodeLabel(ep: Episode, fallbackNumber: Int? = null): String? {
    val out = episodePresenceDetails(ep, fallbackNumber = fallbackNumber) ?: return null
    if (out.length <= 128) return out
    return "${out.substring(0, 127)}…"
}

data class DiscordPlaybackTimestamps(
    val startMs: Long?,
    val endMs: Long?,
)

/**
 * Unix-ms timestamps Discord uses to draw a Rich Presence progress bar.
 */
fun discordPlaybackTimestamps(
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    nowMs: Long = System.currentTimeMillis(),
): DiscordPlaybackTimestamps {
    if (!playing) return DiscordPlaybackTimestamps(startMs = null, endMs = null)
    val pos = positionMs.coerceAtLeast(0L)
    val startMs = nowMs - pos
    if (durationMs <= 0L) return DiscordPlaybackTimestamps(startMs = startMs, endMs = null)
    return DiscordPlaybackTimestamps(startMs = startMs, endMs = startMs + durationMs)
}

/**
 * Resolve one presence line from the user's chosen source (`title`, `episode`, or `app`).
 */
fun discordSourceLine(
    src: String,
    title: String,
    episode: String? = null,
    appText: String,
): String {
    if (src == "title") return title
    if (src == "episode") {
        return if (episode.isNullOrEmpty()) title else episode
    }
    return appText
}

/** Gateway `op: 3` presence payload. A null [activity] is an explicit clear. */
fun discordPresenceUpdate(
    activity: DiscordActivity?,
    appId: String,
    status: String = "online",
): Map<String, Any?> = linkedMapOf(
    "since" to null,
    "activities" to if (activity == null) emptyList<Any>() else listOf(activity.toJson(appId)),
    "status" to status,
    "afk" to false,
)

data class DiscordActivityButton(
    val label: String,
    val url: String,
)

/**
 * A Discord activity (Rich Presence). [type]: 0 Playing · 2 Listening · 3 Watching.
 */
data class DiscordActivity(
    val name: String,
    val type: Int = 0,
    val details: String? = null,
    val state: String? = null,
    val largeImage: String? = null,
    val largeText: String? = null,
    val smallImage: String? = null,
    val smallText: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val buttons: List<DiscordActivityButton> = emptyList(),
) {
    fun toJson(appId: String): Map<String, Any?> {
        val assets = linkedMapOf<String, Any?>().apply {
            if (largeImage != null) put("large_image", largeImage)
            if (largeText != null) put("large_text", largeText)
            if (smallImage != null) put("small_image", smallImage)
            if (smallText != null) put("small_text", smallText)
        }
        val ts = linkedMapOf<String, Any?>().apply {
            if (startMs != null) put("start", startMs)
            if (endMs != null) put("end", endMs)
        }
        return linkedMapOf<String, Any?>().apply {
            put("name", name)
            put("type", type)
            put("application_id", appId)
            if (details != null) put("details", details)
            if (state != null) put("state", state)
            if (assets.isNotEmpty()) put("assets", assets)
            if (ts.isNotEmpty()) put("timestamps", ts)
            if (buttons.isNotEmpty()) {
                put("buttons", buttons.map { it.label })
                put("metadata", mapOf("button_urls" to buttons.map { it.url }))
            }
        }
    }
}
