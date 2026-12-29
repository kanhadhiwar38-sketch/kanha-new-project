/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/tv_track_helpers.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bridge contract for `HlsVariant` until `lib/core/playback/hls.dart` lands.
 */
interface HlsVariantRef {
    val quality: String
}

/** One audio, text, or video track as reported by the native player. */
data class TvTrack(
    /** `"<groupIndex>:<trackIndex>"`. */
    val id: String,
    val language: String,
    val label: String? = null,
    val selected: Boolean = false,
    /** Decoded vertical resolution (video renditions only). */
    val height: Int? = null,
)

/** A side-loaded (source-provided) subtitle handed to the native player. */
data class TvSubtitleConfig(
    val url: String,
    val lang: String,
    val label: String? = null,
    val mime: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "url" to url,
        "lang" to lang,
        "label" to label,
        "mime" to mime,
    )
}

enum class TvSubAction { OFF, AUTO, SELECT, DOWNLOAD }

data class TvSubDecision(
    val action: TvSubAction,
    val track: TvTrack? = null,
    val language: Language? = null,
)

// Media3 CaptionStyleCompat edge-type constants.
const val K_TV_EDGE_NONE = 0
const val K_TV_EDGE_OUTLINE = 1
const val K_TV_EDGE_DROP_SHADOW = 2
const val K_TV_EDGE_RAISED = 3
const val K_TV_EDGE_DEPRESSED = 4

/** TV Captions Styling edge picker: `(prefId, label, media3EdgeType)`. */
val K_TV_CAPTION_EDGE_TYPES: List<Triple<String, String, Int>> = listOf(
    Triple("none", "None", K_TV_EDGE_NONE),
    Triple("outline", "Outline", K_TV_EDGE_OUTLINE),
    Triple("shadow", "Drop Shadow", K_TV_EDGE_DROP_SHADOW),
    Triple("raised", "Raised", K_TV_EDGE_RAISED),
    Triple("depressed", "Depressed", K_TV_EDGE_DEPRESSED),
)

/** Text-colour swatches for TV Captions Styling (`#RRGGBBAA` -> label). */
val K_TV_CAPTION_COLORS: List<Pair<String, String>> = listOf(
    "#FFFFFFFF" to "White",
    "#FFFF00FF" to "Yellow",
    "#00E5FFFF" to "Cyan",
    "#7CFC00FF" to "Green",
    "#FF6B6BFF" to "Red",
    "#000000FF" to "Black",
)

val K_TV_CAPTION_SIZES: List<Pair<String, Double>> = listOf(
    "Small" to 0.8,
    "Medium" to 1.0,
    "Large" to 1.3,
)

val K_TV_CAPTION_BACKGROUNDS: List<Pair<String, Double>> = listOf(
    "Off" to 0.0,
    "Light" to 0.25,
    "Medium" to 0.5,
    "Strong" to 0.75,
)

val K_TV_CAPTION_POSITIONS: List<Pair<String, Int>> = listOf(
    "Low" to 95,
    "Middle" to 70,
    "High" to 40,
)

/** Maps a `PlaybackPrefs.subtitleOutlineType` id to a Media3 edge type. */
fun tvEdgeTypeFromOutlinePref(outlineType: String): Int = when (outlineType) {
    "none" -> K_TV_EDGE_NONE
    "shadow" -> K_TV_EDGE_DROP_SHADOW
    "raised" -> K_TV_EDGE_RAISED
    "depressed" -> K_TV_EDGE_DEPRESSED
    "outline", "soft", "glow", "bold" -> K_TV_EDGE_OUTLINE
    else -> K_TV_EDGE_OUTLINE
}

fun tvCaptionSizeLabel(scale: Double): String =
    K_TV_CAPTION_SIZES.minBy { abs(it.second - scale) }.first

fun tvCaptionColorLabel(colorHex: String): String {
    val want = colorHex.uppercase(Locale.ROOT)
    return K_TV_CAPTION_COLORS.firstOrNull { it.first == want }?.second ?: "Custom"
}

fun tvCaptionBgLabel(opacity: Double): String =
    K_TV_CAPTION_BACKGROUNDS.minBy { abs(it.second - opacity) }.first

fun tvCaptionEdgeLabel(outlineType: String): String {
    val type = tvEdgeTypeFromOutlinePref(outlineType)
    return K_TV_CAPTION_EDGE_TYPES.firstOrNull { it.third == type }?.second ?: "Outline"
}

fun tvCaptionPositionLabel(position: Int): String =
    K_TV_CAPTION_POSITIONS.minBy { abs(it.second - position) }.first

fun tvCaptionFontLabel(font: String): String = font.ifEmpty { "Default" }

data class TvCaptionStyle(
    val scale: Double,
    /** Android ARGB packed color int. */
    val fgColor: Int,
    /** Android ARGB packed color int. */
    val bgColor: Int,
    val edge: Boolean,
    val fontFamily: String = "",
    val edgeType: Int = K_TV_EDGE_OUTLINE,
)

fun tvEpisodeUrl(url: String, category: String): String {
    if (category == "dub" && url.contains("/sub/")) {
        return url.replaceFirst("/sub/", "/dub/")
    }
    if (category == "sub" && url.contains("/dub/")) {
        return url.replaceFirst("/dub/", "/sub/")
    }
    return url
}

/**
 * True when `/sub/` <-> `/dub/` rewrite cannot express the cut, so callers must
 * fetch the other category's episode list before resolving.
 */
fun categorySwitchNeedsEpisodeRefetch(currentUrl: String, category: String): Boolean =
    tvEpisodeUrl(currentUrl, category) == currentUrl

fun episodeUrlAfterCategorySwitch(
    currentUrl: String,
    category: String,
    index: Int,
    otherCategoryUrls: List<String> = emptyList(),
): String {
    val rewritten = tvEpisodeUrl(currentUrl, category)
    if (rewritten != currentUrl) return rewritten
    if (otherCategoryUrls.isEmpty()) return currentUrl
    val i = if (index in otherCategoryUrls.indices) index else 0
    return otherCategoryUrls[i]
}

/** MIME type for side-loaded ExoPlayer subtitles. */
fun subtitleMime(format: String?, url: String = ""): String {
    val f = format.orEmpty().lowercase(Locale.ROOT)
    val u = url.lowercase(Locale.ROOT)
    if (f == "vtt" || f == "webvtt" || u.contains(".vtt")) return "text/vtt"
    if (f == "ass" || f == "ssa" || u.contains(".ass") || u.contains(".ssa")) {
        return "text/x-ssa"
    }
    if (f == "ttml" || f == "dfxp" || u.contains(".ttml")) {
        return "application/ttml+xml"
    }
    return "application/x-subrip"
}

private val QUALITY_HEIGHT_REGEX = Regex("""(\d{3,4})""")

fun qualityHeight(quality: String): Int {
    val s = quality.lowercase(Locale.ROOT)
    if (s.contains("2160") || s.contains("4k")) return 2160
    if (s.contains("4320") || s.contains("8k")) return 4320
    return QUALITY_HEIGHT_REGEX.find(s)?.groupValues?.get(1)?.toIntOrNull() ?: 0
}

/** [variants] must be sorted high->low. */
fun <T : HlsVariantRef> decideDefaultQuality(
    variants: List<T>,
    pref: String,
): T? {
    if (variants.isEmpty() || pref.isEmpty() || pref == "auto") return null
    if (pref == "highest") return variants.first()
    val want = qualityHeight(pref)
    if (want <= 0) return null
    variants.firstOrNull { qualityHeight(it.quality) == want }?.let { return it }
    val atOrAbove = variants.filter { qualityHeight(it.quality) >= want }
    return if (atOrAbove.isNotEmpty()) atOrAbove.last() else variants.first()
}

fun decideSubtitle(
    textTracks: List<TvTrack>,
    pref: String,
): TvSubDecision {
    if (pref == "off") return TvSubDecision(TvSubAction.OFF)
    if (pref.isEmpty()) return TvSubDecision(TvSubAction.AUTO)
    val lang = languageByPref(pref) ?: return TvSubDecision(TvSubAction.AUTO)
    for (t in textTracks) {
        if (matchesSourceLang(t.language, lang) ||
            (t.label != null && matchesSourceLang(t.label, lang))
        ) {
            return TvSubDecision(TvSubAction.SELECT, track = t)
        }
    }
    return TvSubDecision(TvSubAction.DOWNLOAD, language = lang)
}

private val SUBTITLE_FONT_FILES: Map<String, String> = mapOf(
    "Inter" to "Inter.ttf",
    "Poppins" to "Poppins-Regular.ttf",
    "Roboto" to "Roboto-Regular.ttf",
    "Open Sans" to "OpenSans-Regular.ttf",
    "Lato" to "Lato-Regular.ttf",
    "Montserrat" to "Montserrat-Regular.ttf",
    "Nunito" to "Nunito-Regular.ttf",
    "Rubik" to "Rubik-Regular.ttf",
    "Noto Sans" to "NotoSans-Regular.ttf",
    "Source Sans 3" to "SourceSans3-Regular.ttf",
)

fun subtitleFontFileName(family: String): String? = SUBTITLE_FONT_FILES[family]

fun subtitleFontAsset(family: String): String? = when (family) {
    "Inter" -> "assets/fonts/Inter.ttf"
    "Noto Sans" -> "assets/fonts/NotoSans-Regular.ttf"
    else -> null
}

/** Converts `#RRGGBBAA` (default `#FFFFFFFF`) to an Android ARGB int. */
fun parseSubtitleColor(hex: String): Int {
    var h = hex.replace("#", "").trim()
    if (h.length == 6) h = "${h}FF"
    if (h.length != 8) return 0xFFFFFFFF.toInt()
    val parsed = h.toLongOrNull(16) ?: return 0xFFFFFFFF.toInt()
    val rgb = (parsed ushr 8) and 0xFFFFFFL
    val a = parsed and 0xFFL
    return ((a shl 24) or rgb).toInt()
}

fun captionStyleFromPrefs(
    scale: Double,
    colorHex: String,
    bgOpacity: Double,
    font: String,
    outlineType: String? = null,
): TvCaptionStyle {
    val o = bgOpacity.coerceIn(0.0, 1.0)
    val bgA = (o * 255.0).roundToInt()
    val edgeType = if (outlineType != null) {
        tvEdgeTypeFromOutlinePref(outlineType)
    } else {
        if (o <= 0.0) K_TV_EDGE_OUTLINE else K_TV_EDGE_NONE
    }
    return TvCaptionStyle(
        scale = scale,
        fgColor = parseSubtitleColor(colorHex),
        bgColor = bgA shl 24,
        edge = edgeType != K_TV_EDGE_NONE,
        edgeType = edgeType,
        fontFamily = font,
    )
}
