/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_translation_platform.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

import androidx.compose.ui.geometry.Rect

/** Platform boundary for manga-page OCR and on-device translation. */
interface MangaTranslationPlatform {
    suspend fun supportedOcrLanguages(): Set<String>
    suspend fun supportedOfflineLanguages(): Set<String>
    suspend fun modelStatus(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    ): MangaTranslationModelStatus

    suspend fun downloadModels(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    )

    suspend fun recognize(
        filePath: String,
        sourceLanguage: String,
    ): MangaPageOcrResult

    suspend fun translateTexts(
        texts: List<String>,
        sourceLanguage: String,
        targetLanguage: String,
    ): List<String>
}

/** A native manga-translation operation failed or returned an invalid result. */
class MangaTranslationPlatformException(
    val code: String,
    override val message: String,
    val details: Any? = null,
) : Exception(message) {
    override fun toString(): String = "MangaTranslationPlatformException($code): $message"
}

/**
 * Pluggable native Android ML Kit / OCR / Translate backend hooks, bound by
 * the native platform module during initialization.
 */
object MangaTranslationPlatformHooks {
    @Volatile
    var handler: MangaTranslationPlatform? = null
}

/**
 * Native Android implementation of [MangaTranslationPlatform]. Delegates directly
 * to [MangaTranslationPlatformHooks.handler] when initialized (no Flutter channel).
 */
class AndroidMangaTranslationPlatform(
    private val delegateProvider: () -> MangaTranslationPlatform? = {
        MangaTranslationPlatformHooks.handler
    },
) : MangaTranslationPlatform {
    private fun requireDelegate(): MangaTranslationPlatform =
        delegateProvider() ?: throw MangaTranslationPlatformException(
            code = "not_implemented",
            message = "Manga translation is unavailable here.",
        )

    override suspend fun supportedOcrLanguages(): Set<String> =
        try {
            requireDelegate().supportedOcrLanguages()
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "invalid_response",
                message = t.message ?: "Native manga translation operation failed.",
                details = t.toString(),
            )
        }

    override suspend fun supportedOfflineLanguages(): Set<String> =
        try {
            requireDelegate().supportedOfflineLanguages()
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "invalid_response",
                message = t.message ?: "Native manga translation operation failed.",
                details = t.toString(),
            )
        }

    override suspend fun modelStatus(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    ): MangaTranslationModelStatus =
        try {
            requireDelegate().modelStatus(sourceLanguage, targetLanguage, engine)
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "invalid_response",
                message = t.message ?: "Native manga translation operation failed.",
                details = t.toString(),
            )
        }

    override suspend fun downloadModels(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    ) {
        try {
            requireDelegate().downloadModels(sourceLanguage, targetLanguage, engine)
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "download_failed",
                message = t.message ?: "Native manga translation model download failed.",
                details = t.toString(),
            )
        }
    }

    override suspend fun recognize(
        filePath: String,
        sourceLanguage: String,
    ): MangaPageOcrResult =
        try {
            requireDelegate().recognize(filePath, sourceLanguage)
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "invalid_response",
                message = t.message ?: "Native manga OCR returned an invalid response.",
                details = t.toString(),
            )
        }

    override suspend fun translateTexts(
        texts: List<String>,
        sourceLanguage: String,
        targetLanguage: String,
    ): List<String> =
        try {
            val translated = requireDelegate().translateTexts(
                texts = texts,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
            )
            if (translated.size != texts.size) {
                throw MangaTranslationPlatformException(
                    code = "invalid_response",
                    message = "translateTexts returned ${translated.size} strings for ${texts.size} inputs",
                )
            }
            translated
        } catch (e: MangaTranslationPlatformException) {
            throw e
        } catch (t: Throwable) {
            throw MangaTranslationPlatformException(
                code = "invalid_response",
                message = t.message ?: "Native manga translation returned an invalid response.",
                details = t.toString(),
            )
        }

    companion object {
        /** Validates raw map-shaped OCR output from any native bridge or test double. */
        fun parseRecognizeMap(raw: Map<*, *>): MangaPageOcrResult {
            val rawRegions = raw["regions"] as? List<*>
                ?: throw MangaTranslationPlatformException(
                    code = "invalid_response",
                    message = "regions must be a list",
                )
            val regions = rawRegions.map { item ->
                val region = item as? Map<*, *> ?: throw MangaTranslationPlatformException(
                    code = "invalid_response",
                    message = "region must be a map",
                )
                val text = region["text"] as? String ?: throw MangaTranslationPlatformException(
                    code = "invalid_response",
                    message = "text must be a string",
                )
                MangaOcrRegion(
                    text = text,
                    normalizedBounds = Rect(
                        left = (region["left"] as Number).toFloat(),
                        top = (region["top"] as Number).toFloat(),
                        right = (region["right"] as Number).toFloat(),
                        bottom = (region["bottom"] as Number).toFloat(),
                    ),
                )
            }
            val w = (raw["imageWidth"] as? Number)?.toInt()
                ?: throw MangaTranslationPlatformException("invalid_response", "imageWidth must be an integer")
            val h = (raw["imageHeight"] as? Number)?.toInt()
                ?: throw MangaTranslationPlatformException("invalid_response", "imageHeight must be an integer")
            return MangaPageOcrResult(imageWidth = w, imageHeight = h, regions = regions)
        }
    }
}
