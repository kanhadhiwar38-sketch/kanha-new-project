/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/external_player.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.logging.AppLogger
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** Redacts query strings/tokens from logged stream URLs while keeping host + path. */
private fun safeUrl(url: String): String {
    val q = url.indexOf('?')
    return if (q >= 0) "${url.substring(0, q)}?…" else url
}

/** One installed video player capable of handling `ACTION_VIEW` video intents. */
data class ExternalPlayerInfo(
    val packageName: String,
    val label: String,
    /** True when the player supports known subtitle/position intent extras. */
    val known: Boolean,
)

/** Outcome returned once the launched external player closes or hands off. */
data class ExternalPlayerLaunchResult(
    val launched: Boolean,
    val played: Boolean,
    val positionMs: Long,
)

/**
 * Native bridge contract replacing Flutter's `MethodChannel('zangetsu/external_player')`.
 * Implementations query `PackageManager`, register local proxy URLs, and launch
 * `ACTION_VIEW` intents with result callbacks.
 */
interface ExternalPlayerHostBridge {
    suspend fun getPlayers(): List<Map<String, Any?>>
    suspend fun proxyUrl(url: String, headers: Map<String, String>): String?
    suspend fun launch(
        url: String,
        packageName: String,
        title: String?,
        headers: Map<String, String>,
        subtitles: List<Map<String, String>>,
        positionMs: Long,
    ): Map<String, Any?>
}

object ExternalPlayerHooks {
    @Volatile
    var host: ExternalPlayerHostBridge? = null
}

/**
 * Lists installed external video players and hands a resolved stream off to one
 * via an Android `ACTION_VIEW` intent (URL + headers + subtitles + title).
 */
class ExternalPlayer(
    private val hostOverride: ExternalPlayerHostBridge? = null,
) {
    private val host: ExternalPlayerHostBridge?
        get() = hostOverride ?: ExternalPlayerHooks.host

    /** Installed video players ordered known-first. */
    suspend fun installed(): List<ExternalPlayerInfo> {
        val h = host ?: return emptyList()
        return try {
            h.getPlayers().map { m ->
                ExternalPlayerInfo(
                    packageName = "${m["package"]}",
                    label = "${m["label"]}",
                    known = m["known"] != "0",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log("[ext-player] getPlayers failed: $e", level = "E")
            emptyList()
        }
    }

    /**
     * Registers [url] + [headers] with the native stream proxy and returns a URL
     * playable without custom headers (injects them upstream). Returns `null` on failure.
     */
    suspend fun proxyStreamUrl(
        url: String,
        headers: Map<String, String>,
    ): String? {
        val h = host ?: return null
        return try {
            val local = h.proxyUrl(url, headers)
            AppLogger.instance.log(
                "[ext-player] proxyUrl ${if (local == null) "failed (null)" else "ok"} " +
                    "for ${safeUrl(url)}",
                level = if (local == null) "E" else "I",
            )
            if (!local.isNullOrEmpty()) local else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log("[ext-player] proxyUrl error: $e", level = "E")
            null
        }
    }

    /**
     * Launches [url] in external player [packageName] (empty string opens chooser).
     * Note: [ExternalPlayerLaunchResult.played] is informational only — players
     * like VLC hand off immediately and report `played = false` even on success.
     */
    suspend fun launch(
        url: String,
        packageName: String,
        title: String? = null,
        headers: Map<String, String> = emptyMap(),
        subtitles: List<Map<String, String>> = emptyList(),
        positionMs: Long = 0L,
    ): ExternalPlayerLaunchResult {
        val h = host ?: return ExternalPlayerLaunchResult(false, false, 0L)
        val isHls = url.lowercase(Locale.ROOT).contains(".m3u8")
        AppLogger.instance.log(
            "[ext-player] launch pkg=${packageName.ifEmpty { "(chooser)" }} " +
                "hls=$isHls headers=${headers.keys.toList()} subs=${subtitles.size} " +
                "url=${safeUrl(url)}",
        )
        return try {
            val m = h.launch(
                url = url,
                packageName = packageName,
                title = title,
                headers = headers,
                subtitles = subtitles,
                positionMs = positionMs,
            )
            val launched = m["launched"] == true
            val played = m["played"] == true
            val pos = (m["positionMs"] as? Number)?.toLong() ?: 0L
            val note = if (launched && !played) {
                " — handed off; the player reports no progress of its own, which is normal"
            } else {
                ""
            }
            AppLogger.instance.log(
                "[ext-player] result launched=$launched played=$played pos=$pos$note",
                level = if (launched) "I" else "E",
            )
            ExternalPlayerLaunchResult(
                launched = launched,
                played = played,
                positionMs = pos,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log("[ext-player] launch failed: $e", level = "E")
            ExternalPlayerLaunchResult(false, false, 0L)
        }
    }
}
