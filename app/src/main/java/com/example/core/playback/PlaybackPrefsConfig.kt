/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/playback_prefs.dart (pure helpers & enums)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.content.pm.ActivityInfo
import kotlin.math.roundToInt

/**
 * Subtitle font families bundled in the app. The leading empty entry is
 * "Default" (let the player pick / use the embedded ASS font).
 */
val K_BUNDLED_SUBTITLE_FONTS: List<String> = listOf(
    "",
    "Inter",
    "Poppins",
    "Roboto",
    "Open Sans",
    "Lato",
    "Montserrat",
    "Nunito",
    "Rubik",
    "Noto Sans",
    "Source Sans 3",
)

/** `(key, label)` for the in-player info overlay, in display order. */
val K_PLAYER_INFO_FIELDS: List<Pair<String, String>> = listOf(
    "resolution" to "Resolution",
    "source" to "Source",
    "provider" to "Provider",
    "quality" to "Quality",
    "vcodec" to "Video codec",
    "acodec" to "Audio codec",
    "fps" to "Frame rate",
    "vbitrate" to "Video bitrate",
    "buffer" to "Buffer",
    "dropped" to "Dropped frames",
    "decoder" to "Decoder",
    "speed" to "Speed",
    "atrack" to "Audio track",
    "strack" to "Subtitle track",
    "af" to "Audio boost",
)

/**
 * Provider row text for the in-player info overlay: `"Name (id)"`, falling
 * back to the bare id when no name resolves.
 */
fun providerInfoLabel(id: String, lookup: (String) -> String?): String {
    try {
        val name = lookup(id)
        if (!name.isNullOrEmpty() && name != id) return "$name ($id)"
    } catch (_: Exception) {
    }
    return id
}

/**
 * The mpv video output (renderer) for a given user [choice].
 * `'auto'` picks `gpu-next` only while Anime4K is on, otherwise null.
 * TV never uses mpv, so it always gets null.
 */
fun resolveVideoOutput(
    isTv: Boolean,
    choice: String,
    shaderStyle: String,
): String? {
    if (isTv) return null
    if (choice != "auto") return choice
    return if (shaderStyle != "off") "gpu-next" else null
}

/** Scalers used alongside the optional mpv shader enhancement. */
fun mpvScalerOptions(
    enhancementEnabled: Boolean,
    highQuality: Boolean,
): Map<String, String> = when {
    !enhancementEnabled -> mapOf(
        "scale" to "lanczos",
        "cscale" to "lanczos",
        "dscale" to "hermite",
    )
    highQuality -> mapOf(
        "scale" to "spline36",
        "cscale" to "spline36",
        "dscale" to "mitchell",
    )
    else -> mapOf(
        "scale" to "bilinear",
        "cscale" to "bilinear",
        "dscale" to "bilinear",
    )
}

/** The family of hardware video decoder a platform exposes to mpv. */
enum class DecoderPlatform { ANDROID, APPLE, WINDOWS, LINUX, OTHER }

/**
 * Decoder priority used only by the fully-native Android TV player.
 * [wireValue] must stay aligned with `TvPlayerActivity`.
 */
enum class TvDecoderMode(val wireValue: Int) {
    HARDWARE_ONLY(0),
    HARDWARE_FIRST(1),
    SOFTWARE_FIRST(2),
    ;

    companion object {
        fun fromStorage(
            stored: Any?,
            legacySoftwareDecoding: Boolean,
        ): TvDecoderMode {
            val storedValue = when (stored) {
                is Int -> stored
                is Number -> {
                    val d = stored.toDouble()
                    if (d.isFinite() && d == stored.toInt().toDouble()) stored.toInt() else null
                }
                else -> null
            }
            return when (storedValue) {
                0 -> HARDWARE_ONLY
                1 -> HARDWARE_FIRST
                2 -> SOFTWARE_FIRST
                else -> if (legacySoftwareDecoding) HARDWARE_FIRST else HARDWARE_ONLY
            }
        }
    }
}

val currentDecoderPlatform: DecoderPlatform
    get() = DecoderPlatform.ANDROID

/** The mpv `hwdec` value for decoder [choice] on [platform]. */
fun resolveHwdec(
    choice: String,
    videoOutput: String,
    platform: DecoderPlatform,
): String {
    if (platform == DecoderPlatform.ANDROID && videoOutput == "mediacodec_embed") {
        return "mediacodec"
    }
    return when (choice) {
        "sw" -> "no"
        "auto" -> "auto-safe"
        "direct" -> when (platform) {
            DecoderPlatform.ANDROID -> "mediacodec"
            DecoderPlatform.APPLE -> "videotoolbox"
            DecoderPlatform.WINDOWS -> "d3d11va"
            DecoderPlatform.LINUX -> "vaapi"
            DecoderPlatform.OTHER -> "auto"
        }
        else -> when (platform) {
            DecoderPlatform.ANDROID -> "mediacodec-copy"
            DecoderPlatform.APPLE -> "videotoolbox-copy"
            DecoderPlatform.WINDOWS -> "d3d11va-copy"
            DecoderPlatform.LINUX -> "vaapi-copy"
            DecoderPlatform.OTHER -> "auto-copy"
        }
    }
}

enum class PosterCardLayout(val wireName: String) {
    PORTRAIT("portrait"),
    WIDE("wide"),
}

enum class PosterCardSize(val wireName: String) {
    SMALL("small"),
    STANDARD("standard"),
    LARGE("large"),
}

enum class PosterTitlePlacement(val wireName: String) {
    ADAPTIVE("adaptive"),
    INSIDE("inside"),
    BELOW("below"),
}

enum class PosterTitleStyle(val wireName: String) {
    TEXT("text"),
    ARTWORK("artwork"),
}

enum class PosterBadgeStyle(val wireName: String) {
    TINTED("tinted"),
    CLASSIC("classic"),
}

/** How the built-in mobile player opens an episode. */
enum class PlayerPresentation { WATCH_PAGE, FULLSCREEN }

/** Android orientation lock mapped from `PlaybackPrefs.playerOrientation`. */
fun activityOrientationFor(choice: String): Int = when (choice) {
    "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    "system" -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

/**
 * One-time default-engine migration target. Returns
 * [PlaybackPrefs.ANDROID_PLAYER_ID] when the stored choice is absent or the
 * old Built-in default (empty string); real external packages are preserved.
 */
fun resolveDefaultPlayerPackage(
    isAndroidPhone: Boolean,
    storedPackage: String?,
    alreadyMigrated: Boolean,
): String? {
    if (alreadyMigrated || !isAndroidPhone) return null
    if (storedPackage.isNullOrEmpty()) return PlaybackPrefs.ANDROID_PLAYER_ID
    return null
}

/** Runtime hooks linking [PlaybackPrefs] to `PerformancePrefs` once UI prefs land. */
object PlaybackPrefsHooks {
    @Volatile
    var performanceModeEnabled: () -> Boolean = { false }
}

/** Pure preset -> mpv / ExoPlayer buffer calculations. */
object PlaybackBufferParams {
    val BUFFER_PRESETS: List<String> = listOf("low", "default", "high", "max")

    fun bufferMaxBytesFor(preset: String): String = when (preset) {
        "low" -> "32MiB"
        "high", "max" -> "512MiB"
        else -> "128MiB"
    }

    fun bufferMaxBackBytesFor(preset: String): String = when (preset) {
        "low" -> "16MiB"
        "high", "max" -> "128MiB"
        else -> "48MiB"
    }

    fun bufferSecsFor(preset: String): Int = when (preset) {
        "low" -> 15
        "high" -> 120
        "max" -> 300
        else -> 60
    }

    fun exoMaxBufferMsFor(preset: String): Int = bufferSecsFor(preset) * 1000

    fun exoMinBufferMsFor(preset: String): Int {
        val exoDefaultMin = 50_000
        val max = exoMaxBufferMsFor(preset)
        return if (max < exoDefaultMin) max else exoDefaultMin
    }

    fun exoTargetBufferBytesFor(preset: String): Int = when (preset) {
        "low" -> 32 * 1024 * 1024
        "high", "max" -> 512 * 1024 * 1024
        else -> 128 * 1024 * 1024
    }

    fun exoBackBufferMsFor(preset: String): Int = if (preset == "low") 0 else 30_000

    /**
     * Shapes custom buffer sliders for ExoPlayer. Guarantees
     * `start/rebuffer <= minimum <= maximum`.
     */
    fun customExoBufferParamsFor(
        minSecs: Int,
        maxSecs: Int,
        startSecs: Int,
        rebufferSecs: Int,
        backSecs: Int,
        memoryMb: Int,
    ): Map<String, Any> {
        val startMs = startSecs * 1000
        val rebufferMs = rebufferSecs * 1000
        val minMs = maxOf(minSecs * 1000, startMs, rebufferMs)
        val maxMs = if (maxSecs * 1000 > minMs) maxSecs * 1000 else minMs
        return linkedMapOf(
            "minBufferMs" to minMs,
            "maxBufferMs" to maxMs,
            "targetBufferBytes" to memoryMb * 1024 * 1024,
            "backBufferMs" to backSecs * 1000,
            "startBufferMs" to startMs,
            "rebufferMs" to rebufferMs,
        )
    }

    fun seedCustomBufferDefaults(
        videoBufferLength: String,
        videoBufferSize: String,
    ): Map<String, Int> {
        val maxSecs = bufferSecsFor(videoBufferLength)
        val minSecs = (exoMinBufferMsFor(videoBufferLength) / 1000.0).roundToInt()
        return linkedMapOf(
            "customBufMaxSecs" to maxSecs.coerceIn(5, 1200),
            "customBufMinSecs" to minSecs.coerceIn(5, 1200),
            "customBufMemoryMb" to
                (exoTargetBufferBytesFor(videoBufferSize) / (1024 * 1024)).coerceIn(32, 1024),
            "customBufBackSecs" to
                (exoBackBufferMsFor(videoBufferSize) / 1000).coerceIn(0, 120),
        )
    }
}

/** Constants and normalizers for player chrome / seekbar / glass styles. */
object PlayerUiConstants {
    const val PLAYER_UI_CLASSIC = "classic"
    const val PLAYER_UI_GLASS_DOCK = "glass_dock"
    const val PLAYER_GLASS_OFF = "off"
    const val PLAYER_GLASS_AUTO = "auto"
    const val PLAYER_GLASS_LIVE = "live"
    const val PLAYER_SHEET_BOTTOM = "bottom"
    const val PLAYER_SHEET_LEFT = "left"
    const val PLAYER_SHEET_RIGHT = "right"
    const val SEEKBAR_STYLE_WAVY = "wavy"
    const val SEEKBAR_STYLE_NORMAL = "normal"

    fun normalizePlayerUiStyle(value: Any?): String =
        if (value == PLAYER_UI_GLASS_DOCK) PLAYER_UI_GLASS_DOCK else PLAYER_UI_CLASSIC

    fun normalizePlayerGlassBlur(value: Any?): String = when (value) {
        PLAYER_GLASS_OFF -> PLAYER_GLASS_OFF
        PLAYER_GLASS_LIVE -> PLAYER_GLASS_LIVE
        else -> PLAYER_GLASS_AUTO
    }

    fun normalizePlayerSheetSide(value: Any?): String = when (value) {
        PLAYER_SHEET_LEFT -> PLAYER_SHEET_LEFT
        PLAYER_SHEET_RIGHT -> PLAYER_SHEET_RIGHT
        else -> PLAYER_SHEET_BOTTOM
    }

    fun normalizeSeekbarStyle(raw: Any?): String =
        if (raw == SEEKBAR_STYLE_WAVY) SEEKBAR_STYLE_WAVY else SEEKBAR_STYLE_NORMAL
}
