/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_page_translation_models.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

import androidx.compose.ui.geometry.Rect

/** The network or on-device engine used to translate a manga page. */
enum class MangaTranslationEngine(val wireName: String) {
    ONLINE("online"),
    OFFLINE("offline"),
    ;

    companion object {
        fun fromWire(value: String?): MangaTranslationEngine =
            entries.firstOrNull { it.wireName == value || it.name.equals(value, ignoreCase = true) }
                ?: ONLINE
    }
}

/** Online service used to translate OCR text from a manga page. */
enum class MangaOnlineTranslationProvider(val wireName: String) {
    GOOGLE("google"),
    GEMINI("gemini"),
    GROQ("groq"),
    ;

    companion object {
        fun fromWire(value: String?): MangaOnlineTranslationProvider =
            entries.firstOrNull { it.wireName == value || it.name.equals(value, ignoreCase = true) }
                ?: GOOGLE
    }
}

/**
 * Identifies one page-translation request in a cache.
 *
 * The page URL, direction, engine, and online provider all affect the result,
 * so all fields participate in equality and hashing.
 */
data class MangaPageTranslationKey(
    val pageUrl: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val engine: MangaTranslationEngine,
    val onlineProvider: MangaOnlineTranslationProvider = MangaOnlineTranslationProvider.GOOGLE,
)

/**
 * Whether [bounds] can be used as normalized page coordinates.
 *
 * Bounds use top-left origin coordinates from 0 to 1, inclusive. Rejecting
 * invalid values here keeps OCR output safe to scale and paint over a page.
 */
fun isValidNormalizedBounds(bounds: Rect): Boolean =
    bounds.left.isFinite() &&
        bounds.top.isFinite() &&
        bounds.right.isFinite() &&
        bounds.bottom.isFinite() &&
        bounds.left >= 0f &&
        bounds.top >= 0f &&
        bounds.right <= 1f &&
        bounds.bottom <= 1f &&
        bounds.left <= bounds.right &&
        bounds.top <= bounds.bottom

private fun validateNormalizedBounds(bounds: Rect) {
    require(isValidNormalizedBounds(bounds)) {
        "normalizedBounds must be finite, ordered, and within [0, 1]: $bounds"
    }
}

private fun validateImageDimensions(imageWidth: Int, imageHeight: Int) {
    require(imageWidth > 0) { "imageWidth must be positive: $imageWidth" }
    require(imageHeight > 0) { "imageHeight must be positive: $imageHeight" }
}

/** One recognized text region on a manga page. */
data class MangaOcrRegion(
    val text: String,
    val normalizedBounds: Rect,
) {
    init {
        validateNormalizedBounds(normalizedBounds)
    }
}

/** One translated text region, positioned over its original text. */
data class MangaTranslatedRegion(
    val originalText: String,
    val translatedText: String,
    val normalizedBounds: Rect,
) {
    init {
        validateNormalizedBounds(normalizedBounds)
    }
}

/** OCR regions and source-image dimensions for one page. */
class MangaPageOcrResult(
    val imageWidth: Int,
    val imageHeight: Int,
    regions: Iterable<MangaOcrRegion>,
) {
    val regions: List<MangaOcrRegion> = regions.toList()

    init {
        validateImageDimensions(imageWidth, imageHeight)
    }
}

/** Translated regions and source-image dimensions for one page. */
class MangaPageTranslationResult(
    val imageWidth: Int,
    val imageHeight: Int,
    regions: Iterable<MangaTranslatedRegion>,
) {
    val regions: List<MangaTranslatedRegion> = regions.toList()

    init {
        validateImageDimensions(imageWidth, imageHeight)
    }
}

/** Readiness of local OCR and offline translation models. */
data class MangaTranslationModelStatus(
    val ocrReady: Boolean,
    val sourceTranslationReady: Boolean,
    val targetTranslationReady: Boolean,
) {
    /**
     * Whether the models needed by [engine] are ready to translate a page.
     *
     * Online translation does not require local translation models, but still
     * needs OCR. Offline translation needs OCR and both language models.
     */
    fun isReadyFor(engine: MangaTranslationEngine): Boolean {
        if (!ocrReady) return false
        return when (engine) {
            MangaTranslationEngine.ONLINE -> true
            MangaTranslationEngine.OFFLINE ->
                sourceTranslationReady && targetTranslationReady
        }
    }

    /** Whether using [engine] requires consent to set up missing local models. */
    fun requiresConsentFor(engine: MangaTranslationEngine): Boolean =
        !ocrReady ||
            (engine == MangaTranslationEngine.OFFLINE &&
                (!sourceTranslationReady || !targetTranslationReady))
}
