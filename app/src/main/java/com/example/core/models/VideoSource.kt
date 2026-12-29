/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/video_source.dart & video_source.g.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * Exact Kotlin port of `SourceContainer` from `lib/core/models/video_source.dart`.
 *
 * Stream container. `UNKNOWN` lets a provider omit the hint; the player
 * then sniffs by URL extension.
 */
enum class SourceContainer(val wireValue: String) {
    @Json(name = "hls")
    HLS("hls"),

    @Json(name = "mp4")
    MP4("mp4"),

    @Json(name = "torrent")
    TORRENT("torrent"),

    @Json(name = "unknown")
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(value: Any?): SourceContainer =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN
    }
}

/**
 * Exact Kotlin port of `AudioKind` from `lib/core/models/video_source.dart`.
 *
 * Audio track intent for a source. Drives the sub/dub picker.
 */
enum class AudioKind(val wireValue: String) {
    @Json(name = "sub")
    SUB("sub"),

    @Json(name = "dub")
    DUB("dub"),

    @Json(name = "raw")
    RAW("raw"),

    @Json(name = "unknown")
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(value: Any?): AudioKind =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN
    }
}

/**
 * Exact Kotlin port of `Subtitle` from `lib/core/models/video_source.dart`
 * & `video_source.g.dart`.
 */
@JsonClass(generateAdapter = true)
data class Subtitle(
    val url: String,
    val lang: String,
    val label: String? = null,
    /**
     * `'vtt'` or `'srt'`. Free-form so a source can pass through anything
     * the player accepts.
     */
    val format: String? = null,
    val providerName: String? = null,
    @Json(name = "default")
    val isDefault: Boolean = false,
) {
    val displayLabel: String
        get() = if (!providerName.isNullOrBlank()) {
            "${label ?: lang} · $providerName"
        } else {
            label ?: lang
        }

    /**
     * Wire-compatible JSON map matching `video_source.g.dart` `_$SubtitleToJson`.
     * Omits `providerName` when null (`includeIfNull: false`).
     */
    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        put("url", url)
        put("lang", lang)
        put("label", label)
        if (providerName != null) {
            put("providerName", providerName)
        }
        put("format", format)
        put("default", isDefault)
    }

    companion object {
        /** Wire-compatible parser matching `video_source.g.dart` `_$SubtitleFromJson`. */
        fun fromJson(json: Map<String, Any?>): Subtitle = Subtitle(
            url = json["url"] as String,
            lang = json["lang"] as String,
            label = json["label"] as? String,
            format = json["format"] as? String,
            providerName = json["providerName"] as? String,
            isDefault = json["default"] as? Boolean ?: false,
        )
    }
}

/**
 * Exact Kotlin port of `VideoSource` from `lib/core/models/video_source.dart`
 * & `video_source.g.dart`.
 *
 * A single playable stream for an episode. The video-native analogue of
 * Sozo Read's `PageContent`. A provider returns a list of these; the UI
 * filters by [kind] / [audioLang] / [quality].
 */
@JsonClass(generateAdapter = true)
data class VideoSource(
    val url: String,
    val quality: String? = null,
    /**
     * Optional human-friendly name for this stream, shown in the player's
     * Sources sheet (e.g. "4K HDHub · FSL Server [WEB-DL] [2GB]"). When absent
     * the sheet falls back to the quality / container. Lets a provider that
     * exposes many mirrors label each one distinctly instead of every row
     * reading the same "2160p".
     */
    val label: String? = null,
    val container: SourceContainer = SourceContainer.UNKNOWN,
    val headers: Map<String, String>? = null,
    val kind: AudioKind = AudioKind.UNKNOWN,
    val audioLang: String? = null,
    val subtitles: List<Subtitle> = emptyList(),
    /**
     * Seconds to add to soft-subtitle cue times when the VTT pack's opening is
     * shorter/longer than the playing video (MegaPlay cross-encode dub+sub).
     * Measured from pack `intro`/`outro` markers — not a user preference.
     */
    val subtitleSkewSeconds: Double? = null,
    /**
     * Only cues with file start ≥ this (VTT-pack intro end) receive
     * [subtitleSkewSeconds], so pre-OP dialogue stays aligned.
     */
    val subtitleSkewAfterSeconds: Double? = null,
    /**
     * Hidden local-proxy fallback URL (Aniyomi only): when the direct stream is
     * Cloudflare-blocked and won't start, the player transparently re-opens this
     * same quality via the proxy. Not serialized and NOT a separate picker entry —
     * set only at resolution time.
     */
    @Transient
    val proxyUrl: String? = null,
    /**
     * Explicit torrent file choice for a magnet built from a Stremio link.
     * Runtime-only: never serialized, never inferred.
     */
    @Transient
    val torrentFileIndex: Int? = null,
    /**
     * Stremio `behaviorHints.bingeGroup` carried from the played link.
     * Runtime-only: used to match the same release family on the next episode.
     */
    @Transient
    val bingeGroup: String? = null,
    /**
     * ClearKey DRM key id + key (base64url, no padding — the exact JWK form
     * ExoPlayer wants), set only for encrypted CENC/DASH sources (e.g. CNC/PlayzTV
     * live channels). mpv can't decrypt DRM, so a source with these is routed to
     * the native ExoPlayer player instead. Not serialized (resolution-time only).
     */
    @Transient
    val drmKid: String? = null,
    @Transient
    val drmKey: String? = null,
) {
    /** True when this is an encrypted source only ExoPlayer (not mpv) can play. */
    val isDrm: Boolean
        get() = !drmKid.isNullOrEmpty() && !drmKey.isNullOrEmpty()

    fun withSubtitles(tracks: List<Subtitle>): VideoSource = copy(subtitles = tracks)

    /** Wire-compatible JSON map matching `video_source.g.dart` `_$VideoSourceToJson`. */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "url" to url,
        "quality" to quality,
        "label" to label,
        "container" to container.wireValue,
        "headers" to headers,
        "kind" to kind.wireValue,
        "audioLang" to audioLang,
        "subtitles" to subtitles.map { it.toJson() },
        "subtitleSkewSeconds" to subtitleSkewSeconds,
        "subtitleSkewAfterSeconds" to subtitleSkewAfterSeconds,
    )

    /**
     * Matches Dart `Equatable.props`, intentionally excluding [proxyUrl],
     * [drmKid], and [drmKey].
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VideoSource) return false
        return url == other.url &&
            quality == other.quality &&
            label == other.label &&
            container == other.container &&
            headers == other.headers &&
            kind == other.kind &&
            audioLang == other.audioLang &&
            subtitles == other.subtitles &&
            torrentFileIndex == other.torrentFileIndex &&
            bingeGroup == other.bingeGroup &&
            subtitleSkewSeconds == other.subtitleSkewSeconds &&
            subtitleSkewAfterSeconds == other.subtitleSkewAfterSeconds
    }

    override fun hashCode(): Int {
        var result = url.hashCode()
        result = 31 * result + (quality?.hashCode() ?: 0)
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + container.hashCode()
        result = 31 * result + (headers?.hashCode() ?: 0)
        result = 31 * result + kind.hashCode()
        result = 31 * result + (audioLang?.hashCode() ?: 0)
        result = 31 * result + subtitles.hashCode()
        result = 31 * result + (torrentFileIndex ?: 0)
        result = 31 * result + (bingeGroup?.hashCode() ?: 0)
        result = 31 * result + (subtitleSkewSeconds?.hashCode() ?: 0)
        result = 31 * result + (subtitleSkewAfterSeconds?.hashCode() ?: 0)
        return result
    }

    companion object {
        /** Wire-compatible parser matching `video_source.g.dart` `_$VideoSourceFromJson`. */
        @Suppress("UNCHECKED_CAST")
        fun fromJson(json: Map<String, Any?>): VideoSource = VideoSource(
            url = json["url"] as String,
            quality = json["quality"] as? String,
            label = json["label"] as? String,
            container = SourceContainer.fromWire(json["container"]),
            headers = (json["headers"] as? Map<*, *>)?.entries?.associate { (k, v) ->
                k.toString() to (v as String)
            },
            kind = AudioKind.fromWire(json["kind"]),
            audioLang = json["audioLang"] as? String,
            subtitles = (json["subtitles"] as? List<*>)?.map { entry ->
                Subtitle.fromJson(entry as Map<String, Any?>)
            } ?: emptyList(),
            subtitleSkewSeconds = (json["subtitleSkewSeconds"] as? Number)?.toDouble(),
            subtitleSkewAfterSeconds = (json["subtitleSkewAfterSeconds"] as? Number)?.toDouble(),
        )
    }
}
