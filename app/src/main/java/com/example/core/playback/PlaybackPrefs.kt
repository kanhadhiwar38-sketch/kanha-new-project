/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/playback_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistent, app-wide playback preferences (default quality, sub/dub
 * category, autoplay, speed, seek step, decoders, buffers, subtitles, player
 * chrome, and poster styling). Backed by [SafeBox] `"playback_prefs"`.
 */
class PlaybackPrefs {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private fun str(key: String, default: String): String = box[key] as? String ?: default
    private fun bool(key: String, default: Boolean): Boolean = box[key] as? Boolean ?: default
    private fun intVal(key: String, default: Int): Int = (box[key] as? Number)?.toInt() ?: default
    private fun longVal(key: String, default: Long): Long = (box[key] as? Number)?.toLong() ?: default
    private fun doubleVal(key: String, default: Double): Double =
        (box[key] as? Number)?.toDouble() ?: default

    private fun bufferInt(key: String, fallback: Int, lo: Int, hi: Int): Int {
        val v = box[key] as? Number ?: return fallback
        val d = v.toDouble()
        return if (d.isFinite()) v.toInt().coerceIn(lo, hi) else fallback
    }

    private fun strListOrNull(key: String): List<String>? =
        (box[key] as? List<*>)?.filterIsInstance<String>()

    /** Wires playback sub-module hooks to this [PlaybackPrefs] instance. */
    fun bindPlaybackHooks() {
        MpvRendererHooks.videoOutput = { videoOutput }
        MpvRendererHooks.videoShaderStyle = { videoShaderStyle }
        SubtitleFontStageHooks.customSubtitleFonts = { customSubtitleFonts }
        SubtitleDownloadHooks.ownSubDlKeyProvider = { subDlApiKey }
        SubtitleSearchHooks.openSubtitlesApiKeyProvider = { subtitleApiKey }
        TvPlaybackHelperHooks.autoAddToMyListEnabled = { autoAddToMyList }
    }

    // ── Core playback ────────────────────────────────────────────────────────

    var defaultQuality: String
        get() = str("defaultQuality", "auto")
        set(value) = box.put("defaultQuality", value)

    var defaultCategory: String
        get() = str("defaultCategory", "sub")
        set(value) = box.put("defaultCategory", value)

    var autoplayNext: Boolean
        get() = bool("autoplayNext", true)
        set(value) = box.put("autoplayNext", value)

    var autoplayTrailer: Boolean
        get() = bool("autoplayTrailer", true)
        set(value) = box.put("autoplayTrailer", value)

    var trailerHd: Boolean
        get() = bool("trailerHd", false)
        set(value) = box.put("trailerHd", value)

    var defaultSpeed: Double
        get() = doubleVal("defaultSpeed", 1.0)
        set(value) = box.put("defaultSpeed", value)

    var seekSeconds: Int
        get() = intVal("seekSeconds", 10)
        set(value) = box.put("seekSeconds", value)

    var doubleTapSeconds: Int
        get() = seekSeconds
        set(value) {
            seekSeconds = value
        }

    var tvSeekSeconds: Int
        get() = intVal("tvSeekSeconds", 10)
        set(value) = box.put("tvSeekSeconds", value)

    var seekButtons: Boolean
        get() = bool("seekButtons", true)
        set(value) = box.put("seekButtons", value)

    var keepScreenOn: Boolean
        get() = bool("keepScreenOn", true)
        set(value) = box.put("keepScreenOn", value)

    var playerOrientation: String
        get() = str("playerOrientation", "landscape")
        set(value) = box.put("playerOrientation", value)

    var portraitVideoEdgeToEdge: Boolean
        get() = bool("portraitVideoEdgeToEdge", false)
        set(value) = box.put("portraitVideoEdgeToEdge", value)

    var inAppMiniPlayer: Boolean
        get() = bool("inAppMiniPlayer", true)
        set(value) = box.put("inAppMiniPlayer", value)

    var autoPip: Boolean
        get() = bool("autoPip", true)
        set(value) = box.put("autoPip", value)

    var nativeTvPlayer: Boolean
        get() = bool("nativeTvPlayer", true)
        set(value) = box.put("nativeTvPlayer", value)

    var tvDecoderMode: TvDecoderMode
        get() = TvDecoderMode.fromStorage(
            box["tvDecoderMode"],
            legacySoftwareDecoding = box["tvSoftwareDecoding"] as? Boolean ?: true,
        )
        set(value) {
            box.put("tvDecoderMode", value.wireValue)
            box.put("tvSoftwareDecoding", value != TvDecoderMode.HARDWARE_ONLY)
        }

    var autoResume: Boolean
        get() = bool("autoResume", true)
        set(value) = box.put("autoResume", value)

    var askOnJump: Boolean
        get() = bool("askOnJump", false)
        set(value) = box.put("askOnJump", value)

    var autoAddToMyList: Boolean
        get() = bool("autoAddToMyList", true)
        set(value) = box.put("autoAddToMyList", value)

    var autoTrack: Boolean
        get() = bool("autoTrack", true)
        set(value) = box.put("autoTrack", value)

    var closeConfirmation: String
        get() = str("closeConfirmation", "direct")
        set(value) = box.put("closeConfirmation", value)

    var autoUpdateExtensions: Boolean
        get() = bool("autoUpdateExtensions", false)
        set(value) = box.put("autoUpdateExtensions", value)

    var batchDownloadStyle: String
        get() = str("batchDownloadStyle", "classic")
        set(value) = box.put("batchDownloadStyle", value)

    var lastExtensionUpdateMs: Long
        get() = longVal("lastExtensionUpdateMs", 0L)
        set(value) = box.put("lastExtensionUpdateMs", value)

    // ── Gestures & controls ──────────────────────────────────────────────────

    var gestureControls: Boolean
        get() = bool("gestureControls", true)
        set(value) = box.put("gestureControls", value)

    var swipeSeek: Boolean
        get() = bool("swipeSeek", true)
        set(value) = box.put("swipeSeek", value)

    val playerBarTop: List<String>?
        get() = strListOrNull("playerBarTop")

    val playerBarLeft: List<String>?
        get() = strListOrNull("playerBarLeft")

    val playerBarRight: List<String>?
        get() = strListOrNull("playerBarRight")

    fun setPlayerBar(top: List<String>, left: List<String>, right: List<String>) {
        box.put("playerBarTop", top)
        box.put("playerBarLeft", left)
        box.put("playerBarRight", right)
    }

    fun resetPlayerBar() {
        box.delete("playerBarTop")
        box.delete("playerBarLeft")
        box.delete("playerBarRight")
    }

    var holdSpeed: Boolean
        get() = bool("holdSpeed", true)
        set(value) = box.put("holdSpeed", value)

    var volumeBoost: Int
        get() = intVal("volumeBoost", 100).coerceIn(0, 200)
        set(value) = box.put("volumeBoost", value.coerceIn(0, 200))

    var audioNormalize: Boolean
        get() = bool("audioNormalize", false)
        set(value) = box.put("audioNormalize", value)

    // ── Decoder, renderer, shaders, colour ───────────────────────────────────

    var videoDecoder: String
        get() = when (val v = str("videoDecoder", "copy")) {
            "hw", "hw+" -> "copy"
            else -> v
        }
        set(value) = box.put("videoDecoder", value)

    var videoOutput: String
        get() = str("videoOutput", "auto")
        set(value) = box.put("videoOutput", value)

    val hwdecValue: String
        get() = resolveHwdec(
            choice = videoDecoder,
            videoOutput = videoOutput,
            platform = currentDecoderPlatform,
        )

    var videoShaderStyle: String
        get() = str("videoShaderStyle", "off")
        set(value) = box.put("videoShaderStyle", value)

    var videoShaderTier: String
        get() = str("videoShaderTier", "mid")
        set(value) = box.put("videoShaderTier", value)

    var colorBrightness: Int
        get() = intVal("colorBrightness", 0)
        set(value) = box.put("colorBrightness", value)

    var colorContrast: Int
        get() = intVal("colorContrast", 0)
        set(value) = box.put("colorContrast", value)

    var colorSaturation: Int
        get() = intVal("colorSaturation", 0)
        set(value) = box.put("colorSaturation", value)

    var colorGamma: Int
        get() = intVal("colorGamma", 0)
        set(value) = box.put("colorGamma", value)

    var colorHue: Int
        get() = intVal("colorHue", 0)
        set(value) = box.put("colorHue", value)

    var autoSkipFiller: Boolean
        get() = bool("autoSkipFiller", false)
        set(value) = box.put("autoSkipFiller", value)

    // ── Buffering ────────────────────────────────────────────────────────────

    var videoBufferSize: String
        get() = str("videoBufferSize", "default")
        set(value) = box.put("videoBufferSize", value)

    var videoBufferLength: String
        get() = str("videoBufferLength", "default")
        set(value) = box.put("videoBufferLength", value)

    var phoneNativeCacheEnabled: Boolean
        get() = box["phoneNativeCacheEnabled"] == true
        set(value) = box.put("phoneNativeCacheEnabled", value)

    var phoneDiskCacheEnabled: Boolean
        get() = box["phoneDiskCacheEnabled"] == true
        set(value) = box.put("phoneDiskCacheEnabled", value)

    var phoneNativeCacheMb: Int
        get() = bufferInt("phoneNativeCacheMb", 128, 32, 2000)
        set(value) = box.put("phoneNativeCacheMb", value.coerceIn(32, 2000))

    var phoneDiskCacheGb: Int
        get() = bufferInt("phoneDiskCacheGb", 2, 1, 20)
        set(value) = box.put("phoneDiskCacheGb", value.coerceIn(1, 20))

    var customBufferEnabled: Boolean
        get() = box["customBufferEnabled"] == true
        set(value) = box.put("customBufferEnabled", value)

    fun resetCustomBuffer() {
        box.putAll(
            linkedMapOf(
                "customBufMinSecs" to 50,
                "customBufMaxSecs" to 60,
                "customBufStartSecs" to 3,
                "customBufRebufferSecs" to 5,
                "customBufBackSecs" to 30,
                "customBufMemoryMb" to 128,
            ),
        )
    }

    fun seedCustomBufferFromPresetsIfNew() {
        if (box.containsKey("customBufMaxSecs")) return
        box.putAll(
            PlaybackBufferParams.seedCustomBufferDefaults(
                videoBufferLength = videoBufferLength,
                videoBufferSize = videoBufferSize,
            ),
        )
    }

    var customBufMinSecs: Int
        get() = bufferInt("customBufMinSecs", 50, 5, 1200)
        set(value) = box.put("customBufMinSecs", value.coerceIn(5, 1200))

    var customBufMaxSecs: Int
        get() = bufferInt("customBufMaxSecs", 60, 5, 1200)
        set(value) = box.put("customBufMaxSecs", value.coerceIn(5, 1200))

    var customBufStartSecs: Int
        get() = bufferInt("customBufStartSecs", 3, 1, 30)
        set(value) = box.put("customBufStartSecs", value.coerceIn(1, 30))

    var customBufRebufferSecs: Int
        get() = bufferInt("customBufRebufferSecs", 5, 1, 60)
        set(value) = box.put("customBufRebufferSecs", value.coerceIn(1, 60))

    var customBufBackSecs: Int
        get() = bufferInt("customBufBackSecs", 30, 0, 120)
        set(value) = box.put("customBufBackSecs", value.coerceIn(0, 120))

    var customBufMemoryMb: Int
        get() = bufferInt("customBufMemoryMb", 128, 32, 2000)
        set(value) = box.put("customBufMemoryMb", value.coerceIn(32, 2000))

    val bufferMaxBytes: String
        get() = if (customBufferEnabled) {
            "${customBufMemoryMb.coerceIn(32, 512)}MiB"
        } else {
            PlaybackBufferParams.bufferMaxBytesFor(videoBufferSize)
        }

    val bufferMaxBackBytes: String
        get() = PlaybackBufferParams.bufferMaxBackBytesFor(videoBufferSize)

    val bufferSecs: Int
        get() = if (customBufferEnabled) {
            maxOf(customBufMaxSecs, customBufMinSecs)
        } else {
            PlaybackBufferParams.bufferSecsFor(videoBufferLength)
        }

    val exoBufferParams: Map<String, Any>
        get() = if (customBufferEnabled) {
            PlaybackBufferParams.customExoBufferParamsFor(
                minSecs = customBufMinSecs,
                maxSecs = customBufMaxSecs,
                startSecs = customBufStartSecs,
                rebufferSecs = customBufRebufferSecs,
                backSecs = customBufBackSecs,
                memoryMb = customBufMemoryMb,
            )
        } else {
            linkedMapOf(
                "minBufferMs" to PlaybackBufferParams.exoMinBufferMsFor(videoBufferLength),
                "maxBufferMs" to PlaybackBufferParams.exoMaxBufferMsFor(videoBufferLength),
                "targetBufferBytes" to
                    PlaybackBufferParams.exoTargetBufferBytesFor(videoBufferSize),
                "backBufferMs" to PlaybackBufferParams.exoBackBufferMsFor(videoBufferSize),
            )
        }

    // ── Home hero, overlay & posters ─────────────────────────────────────────

    var heroStyle: String
        get() = str("heroStyle", "cinematic")
        set(value) = box.put("heroStyle", value)

    var playerInfoFields: List<String>
        get() = strListOrNull("playerInfoFields") ?: emptyList()
        set(value) = box.put("playerInfoFields", value)

    var alwaysShowQuality: Boolean
        get() = bool("alwaysShowQuality", false)
        set(value) = box.put("alwaysShowQuality", value)

    var qualityBadges: Boolean
        get() = bool("qualityBadges", true)
        set(value) {
            box.put("qualityBadges", value)
            _posterRevision.value++
        }

    var posterCardLayout: PosterCardLayout
        get() = if (box["posterCardLayout"] == PosterCardLayout.WIDE.wireName) {
            PosterCardLayout.WIDE
        } else {
            PosterCardLayout.PORTRAIT
        }
        set(value) {
            box.put("posterCardLayout", value.wireName)
            _posterRevision.value++
        }

    var posterPortraitSize: PosterCardSize
        get() = posterCardSize("posterPortraitSize")
        set(value) {
            box.put("posterPortraitSize", value.wireName)
            _posterRevision.value++
        }

    var posterLandscapeSize: PosterCardSize
        get() = posterCardSize("posterLandscapeSize")
        set(value) {
            box.put("posterLandscapeSize", value.wireName)
            _posterRevision.value++
        }

    private fun posterCardSize(key: String): PosterCardSize = when (box[key]) {
        "small" -> PosterCardSize.SMALL
        "large" -> PosterCardSize.LARGE
        else -> PosterCardSize.STANDARD
    }

    var posterBadgeStyle: PosterBadgeStyle
        get() = if (box["posterBadgeStyle"] == PosterBadgeStyle.CLASSIC.wireName) {
            PosterBadgeStyle.CLASSIC
        } else {
            PosterBadgeStyle.TINTED
        }
        set(value) {
            box.put("posterBadgeStyle", value.wireName)
            _posterRevision.value++
        }

    var posterTitlePlacement: PosterTitlePlacement
        get() = when (box["posterTitlePlacement"]) {
            "inside" -> PosterTitlePlacement.INSIDE
            "below" -> PosterTitlePlacement.BELOW
            else -> PosterTitlePlacement.ADAPTIVE
        }
        set(value) {
            box.put("posterTitlePlacement", value.wireName)
            _posterRevision.value++
        }

    var posterTitleStyle: PosterTitleStyle
        get() = if (box["posterTitleStyle"] == PosterTitleStyle.ARTWORK.wireName) {
            PosterTitleStyle.ARTWORK
        } else {
            PosterTitleStyle.TEXT
        }
        set(value) {
            box.put("posterTitleStyle", value.wireName)
            _posterRevision.value++
        }

    private fun setPosterBadge(key: String, value: Boolean) {
        box.put(key, value)
        _posterRevision.value++
    }

    var posterQualityBadge: Boolean
        get() = bool("posterQualityBadge", qualityBadges)
        set(value) = setPosterBadge("posterQualityBadge", value)

    var posterAudioBadge: Boolean
        get() = bool("posterAudioBadge", qualityBadges)
        set(value) = setPosterBadge("posterAudioBadge", value)

    var posterScoreBadge: Boolean
        get() = bool("posterScoreBadge", qualityBadges)
        set(value) = setPosterBadge("posterScoreBadge", value)

    var posterGenreBadge: Boolean
        get() = bool("posterGenreBadge", false)
        set(value) = setPosterBadge("posterGenreBadge", value)

    var posterAdultBadge: Boolean
        get() = bool("posterAdultBadge", false)
        set(value) = setPosterBadge("posterAdultBadge", value)

    var posterProgressBadge: Boolean
        get() = bool("posterProgressBadge", false)
        set(value) = setPosterBadge("posterProgressBadge", value)

    var posterBehindBadge: Boolean
        get() = bool("posterBehindBadge", true)
        set(value) = setPosterBadge("posterBehindBadge", value)

    // ── Skip, parental guide, aspect, ambient, external, NSFW ────────────────

    var skipIntro: Boolean
        get() = bool("skipIntro", true)
        set(value) {
            box.put("skipIntro", value)
            _remoteSkipChanges.value++
        }

    var parentalGuide: Boolean
        get() = bool("parentalGuide", true)
        set(value) = box.put("parentalGuide", value)

    var autoSkipOp: Boolean
        get() = bool("autoSkipOp", false)
        set(value) = box.put("autoSkipOp", value)

    var autoSkipEd: Boolean
        get() = bool("autoSkipEd", false)
        set(value) = box.put("autoSkipEd", value)

    var autoSkipRecap: Boolean
        get() = bool("autoSkipRecap", false)
        set(value) = box.put("autoSkipRecap", value)

    var megaSkip: Boolean
        get() = bool("megaSkip", true)
        set(value) {
            box.put("megaSkip", value)
            _remoteSkipChanges.value++
        }

    var megaSkipSeconds: Int
        get() = intVal("megaSkipSeconds", 85).coerceIn(MEGA_SKIP_MIN, MEGA_SKIP_MAX)
        set(value) {
            box.put("megaSkipSeconds", value.coerceIn(MEGA_SKIP_MIN, MEGA_SKIP_MAX))
            _remoteSkipChanges.value++
        }

    var serverFailToast: Boolean
        get() = bool("serverFailToast", false)
        set(value) = box.put("serverFailToast", value)

    var autoPlayerFallback: Boolean
        get() = bool("autoPlayerFallback", false)
        set(value) = box.put("autoPlayerFallback", value)

    var ambientPlayer: Boolean
        get() = !PlaybackPrefsHooks.performanceModeEnabled() && bool("ambientPlayer", true)
        set(value) = box.put("ambientPlayer", value)

    var defaultAspect: String
        get() = when (val v = str("defaultAspect", "fit")) {
            "fit", "zoom", "stretch" -> v
            else -> "fit"
        }
        set(value) = box.put("defaultAspect", value)

    var ambientLandscape: Boolean
        get() = !PlaybackPrefsHooks.performanceModeEnabled() && bool("ambientLandscape", false)
        set(value) = box.put("ambientLandscape", value)

    var chooseLinkFirst: Boolean
        get() = bool("chooseLinkFirst", false)
        set(value) = box.put("chooseLinkFirst", value)

    val externalPlayerPackage: String
        get() = str("externalPlayerPackage", "")

    val externalPlayerLabel: String
        get() = str("externalPlayerLabel", "")

    fun setExternalPlayer(pkg: String, label: String) {
        box.put("externalPlayerPackage", pkg)
        box.put("externalPlayerLabel", label)
    }

    var nsfwSources: Boolean
        get() = bool("nsfwSources", true)
        set(value) = box.put("nsfwSources", value)

    var adultMetadata: Boolean
        get() = bool("adultMetadata", false)
        set(value) = box.put("adultMetadata", value)

    var showNsfwAniyomi: Boolean
        get() = bool("showNsfwAniyomi", true)
        set(value) = box.put("showNsfwAniyomi", value)

    // ── Subtitles ────────────────────────────────────────────────────────────

    var styledSubtitles: Boolean
        get() = bool("styledSubtitles", false)
        set(value) = box.put("styledSubtitles", value)

    var subtitleScale: Double
        get() = doubleVal("subtitleScale", 1.0)
        set(value) = box.put("subtitleScale", value)

    var subtitleDelaySeconds: Double
        get() = doubleVal("subtitleDelaySeconds", 0.0)
        set(value) = box.put("subtitleDelaySeconds", value.coerceIn(-60.0, 60.0))

    var subtitleColor: String
        get() = str("subtitleColor", "white")
        set(value) = box.put("subtitleColor", value)

    var subtitleBackground: Boolean
        get() = bool("subtitleBackground", false)
        set(value) = box.put("subtitleBackground", value)

    var subtitleFont: String
        get() = str("subtitleFont", "")
        set(value) = box.put("subtitleFont", value)

    var customSubtitleFonts: Map<String, String>
        get() {
            val raw = box["customSubtitleFonts"] as? Map<*, *> ?: return emptyMap()
            val out = LinkedHashMap<String, String>(raw.size)
            for ((k, v) in raw) {
                if (k is String && v is String) out[k] = v
            }
            return out
        }
        set(value) = box.put("customSubtitleFonts", value)

    var subtitleColorHex: String
        get() = str("subtitleColorHex", "#FFFFFFFF")
        set(value) = box.put("subtitleColorHex", value)

    var subtitleBgOpacity: Double
        get() = doubleVal("subtitleBgOpacity", 0.0).coerceIn(0.0, 1.0)
        set(value) = box.put("subtitleBgOpacity", value.coerceIn(0.0, 1.0))

    var subtitleOutlineColorHex: String
        get() = str("subtitleOutlineColorHex", "#000000FF")
        set(value) = box.put("subtitleOutlineColorHex", value)

    var subtitleOutlineWidth: Double
        get() = doubleVal("subtitleOutlineWidth", 2.0).coerceIn(0.0, 8.0)
        set(value) = box.put("subtitleOutlineWidth", value.coerceIn(0.0, 8.0))

    var subtitleOutlineType: String
        get() = str("subtitleOutlineType", "soft")
        set(value) = box.put("subtitleOutlineType", value)

    var subtitleTextOpacity: Double
        get() = doubleVal("subtitleTextOpacity", 1.0).coerceIn(0.1, 1.0)
        set(value) = box.put("subtitleTextOpacity", value.coerceIn(0.1, 1.0))

    var subtitleApiKey: String
        get() = str("subtitleApiKey", "")
        set(value) = box.put("subtitleApiKey", value)

    var subDlApiKey: String
        get() = str("subDlApiKey", "")
        set(value) = box.put("subDlApiKey", value)

    var subtitlePosition: Int
        get() = intVal("subtitlePosition", 95).coerceIn(0, 100)
        set(value) = box.put("subtitlePosition", value.coerceIn(0, 100))

    var subtitlePreference: String
        get() = str("preferredSubtitleLang", "")
        set(value) = box.put("preferredSubtitleLang", value)

    var translateSubtitleTo: String
        get() = str("translateSubtitleTo", "")
        set(value) = box.put("translateSubtitleTo", value)

    var autoTranslateSubtitles: Boolean
        get() = bool("autoTranslateSubtitles", false)
        set(value) = box.put("autoTranslateSubtitles", value)

    var preferredSubtitleLanguage: String
        get() = subtitlePreference.let { if (it == "off") "" else it }
        set(value) {
            subtitlePreference = value
        }

    var autoDownloadSubtitles: Boolean
        get() = bool("autoDownloadSubtitles", true)
        set(value) = box.put("autoDownloadSubtitles", value)

    // ── Pre-cache, Up Next & player UI style ─────────────────────────────────

    var cacheNextEpisodeEarly: Boolean
        get() = isBoxOpen(BOX_NAME) && box["cacheNextEpisodeEarly"] == true
        set(value) = box.put("cacheNextEpisodeEarly", value)

    var showNextEpisodePopup: Boolean
        get() = if (isBoxOpen(BOX_NAME)) box["showNextEpisodePopup"] as? Boolean ?: true else true
        set(value) = box.put("showNextEpisodePopup", value)

    var nextEpisodeCountdownSeconds: Int
        get() = if (!isBoxOpen(BOX_NAME)) {
            NEXT_EPISODE_COUNTDOWN_DEFAULT
        } else {
            bufferInt(
                "nextEpisodeCountdownSeconds",
                NEXT_EPISODE_COUNTDOWN_DEFAULT,
                NEXT_EPISODE_COUNTDOWN_MIN,
                NEXT_EPISODE_COUNTDOWN_MAX,
            )
        }
        set(value) = box.put(
            "nextEpisodeCountdownSeconds",
            value.coerceIn(NEXT_EPISODE_COUNTDOWN_MIN, NEXT_EPISODE_COUNTDOWN_MAX),
        )

    var playerUiStyle: String
        get() = if (isBoxOpen(BOX_NAME) && !PlaybackPrefsHooks.performanceModeEnabled()) {
            PlayerUiConstants.normalizePlayerUiStyle(box["playerUiStyle"])
        } else {
            PlayerUiConstants.PLAYER_UI_CLASSIC
        }
        set(value) = box.put("playerUiStyle", PlayerUiConstants.normalizePlayerUiStyle(value))

    var playerRespectNotch: Boolean
        get() = isBoxOpen(BOX_NAME) && box["playerRespectNotch"] == true
        set(value) = box.put("playerRespectNotch", value)

    var playerSheetSide: String
        get() = if (isBoxOpen(BOX_NAME)) {
            PlayerUiConstants.normalizePlayerSheetSide(box["playerSheetSide"])
        } else {
            PlayerUiConstants.PLAYER_SHEET_BOTTOM
        }
        set(value) = box.put("playerSheetSide", PlayerUiConstants.normalizePlayerSheetSide(value))

    var playerGlassBlur: String
        get() = when {
            PlaybackPrefsHooks.performanceModeEnabled() -> PlayerUiConstants.PLAYER_GLASS_OFF
            isBoxOpen(BOX_NAME) -> PlayerUiConstants.normalizePlayerGlassBlur(box["playerGlassBlur"])
            else -> PlayerUiConstants.PLAYER_GLASS_AUTO
        }
        set(value) = box.put("playerGlassBlur", PlayerUiConstants.normalizePlayerGlassBlur(value))

    var seekbarStyle: String
        get() = if (isBoxOpen(BOX_NAME) && !PlaybackPrefsHooks.performanceModeEnabled()) {
            PlayerUiConstants.normalizeSeekbarStyle(box["seekbarStyle"])
        } else {
            PlayerUiConstants.SEEKBAR_STYLE_NORMAL
        }
        set(value) = box.put("seekbarStyle", PlayerUiConstants.normalizeSeekbarStyle(value))

    companion object {
        const val BOX_NAME = "playback_prefs"
        const val ANDROID_PLAYER_ID = "zangetsu.android.player"
        const val MEGA_SKIP_MIN = 5
        const val MEGA_SKIP_MAX = 180
        const val NEXT_EPISODE_COUNTDOWN_MIN = 3
        const val NEXT_EPISODE_COUNTDOWN_MAX = 30
        const val NEXT_EPISODE_COUNTDOWN_DEFAULT = 6

        private val _remoteSkipChanges = MutableStateFlow(0)
        val remoteSkipChanges: StateFlow<Int> = _remoteSkipChanges.asStateFlow()

        private val _posterRevision = MutableStateFlow(0)
        val posterRevision: StateFlow<Int> = _posterRevision.asStateFlow()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
            val b = openBoxSafelyBlocking(BOX_NAME)
            if (!b.containsKey("externalPlayerPackage") && b["experimentalExoPlayer"] == true) {
                b.put("externalPlayerPackage", ANDROID_PLAYER_ID)
                b.put("externalPlayerLabel", "Android Player")
            }
            b.delete("experimentalExoPlayer")
        }
    }
}
