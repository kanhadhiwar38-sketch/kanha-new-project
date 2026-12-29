/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_page_translation_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * Coordinates local OCR, optional model setup, online/offline text
 * translation, and an in-memory LRU cache of translated manga pages.
 */
class MangaPageTranslationService(
    private val platform: MangaTranslationPlatform = AndroidMangaTranslationPlatform(),
    private val onlineTranslationService: MangaOnlineTranslationService =
        MangaOnlineTranslationService(),
) {
    private val lock = Any()
    private val cache = LinkedHashMap<MangaPageTranslationKey, MangaPageTranslationResult>()
    private val inFlight = HashMap<MangaPageTranslationKey, Deferred<MangaPageTranslationResult?>>()

    @Volatile
    private var requestGeneration: Int = 0

    suspend fun supportedOcrLanguages(): Set<String> = platform.supportedOcrLanguages()

    suspend fun supportedOfflineLanguages(): Set<String> = platform.supportedOfflineLanguages()

    suspend fun modelStatus(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    ): MangaTranslationModelStatus = platform.modelStatus(
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        engine = engine,
    )

    suspend fun downloadModels(
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
    ) = platform.downloadModels(
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        engine = engine,
    )

    suspend fun isProviderConfigured(provider: MangaOnlineTranslationProvider): Boolean =
        try {
            onlineTranslationService.isProviderConfigured(provider)
        } catch (_: Throwable) {
            false
        }

    suspend fun saveProviderKey(provider: MangaOnlineTranslationProvider, key: String) =
        onlineTranslationService.saveProviderKey(provider, key)

    suspend fun removeProviderKey(provider: MangaOnlineTranslationProvider) =
        onlineTranslationService.removeProviderKey(provider)

    /**
     * Invalidates pending requests after the reader page or translation config
     * changes. In-flight work may finish, but its result is discarded.
     */
    fun invalidatePendingRequests() {
        synchronized(lock) {
            requestGeneration++
            inFlight.clear()
        }
    }

    /**
     * Recognizes and translates [filePath] for this page.
     *
     * Returns `null` if [invalidatePendingRequests] is called before this
     * request completes.
     */
    suspend fun translatePage(
        pageUrl: String,
        filePath: String,
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
        onlineProvider: MangaOnlineTranslationProvider = MangaOnlineTranslationProvider.GOOGLE,
    ): MangaPageTranslationResult? {
        val effectiveProvider =
            if (engine == MangaTranslationEngine.ONLINE) onlineProvider
            else MangaOnlineTranslationProvider.GOOGLE

        val key = MangaPageTranslationKey(
            pageUrl = pageUrl,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            engine = engine,
            onlineProvider = effectiveProvider,
        )

        var deferredToAwait: Deferred<MangaPageTranslationResult?>? = null
        var ownedDeferred: CompletableDeferred<MangaPageTranslationResult?>? = null
        val generation: Int

        synchronized(lock) {
            val cached = cache.remove(key)
            if (cached != null) {
                cache[key] = cached
                return cached
            }
            val pending = inFlight[key]
            if (pending != null) {
                deferredToAwait = pending
                generation = requestGeneration
            } else {
                generation = requestGeneration
                val created = CompletableDeferred<MangaPageTranslationResult?>()
                inFlight[key] = created
                ownedDeferred = created
            }
        }

        deferredToAwait?.let { return it.await() }

        val deferred = ownedDeferred!!
        return try {
            val result = executeTranslatePage(
                key = key,
                filePath = filePath,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                engine = engine,
                onlineProvider = effectiveProvider,
                generation = generation,
            )
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            synchronized(lock) {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
        }
    }

    private suspend fun executeTranslatePage(
        key: MangaPageTranslationKey,
        filePath: String,
        sourceLanguage: String,
        targetLanguage: String,
        engine: MangaTranslationEngine,
        onlineProvider: MangaOnlineTranslationProvider,
        generation: Int,
    ): MangaPageTranslationResult? {
        try {
            val ocrResult = platform.recognize(
                filePath = filePath,
                sourceLanguage = sourceLanguage,
            )
            if (generation != requestGeneration) return null
            if (ocrResult.regions.isEmpty()) {
                val empty = MangaPageTranslationResult(
                    imageWidth = ocrResult.imageWidth,
                    imageHeight = ocrResult.imageHeight,
                    regions = emptyList(),
                )
                cacheResult(key, empty)
                return empty
            }

            val sourceTexts = ocrResult.regions.map { it.text }
            val translatedTexts = when (engine) {
                MangaTranslationEngine.ONLINE -> onlineTranslationService.translateTexts(
                    provider = onlineProvider,
                    texts = sourceTexts,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    isCurrent = { generation == requestGeneration },
                )
                MangaTranslationEngine.OFFLINE -> translateOffline(
                    texts = sourceTexts,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    generation = generation,
                )
            }

            if (translatedTexts == null || generation != requestGeneration) {
                return null
            }
            if (translatedTexts.size != ocrResult.regions.size) {
                throw IllegalArgumentException(
                    "Received ${translatedTexts.size} translations for ${ocrResult.regions.size} OCR regions",
                )
            }

            val result = MangaPageTranslationResult(
                imageWidth = ocrResult.imageWidth,
                imageHeight = ocrResult.imageHeight,
                regions = ocrResult.regions.mapIndexed { index, region ->
                    MangaTranslatedRegion(
                        originalText = region.text,
                        translatedText = translatedTexts[index],
                        normalizedBounds = region.normalizedBounds,
                    )
                },
            )
            if (generation != requestGeneration) return null
            cacheResult(key, result)
            return result
        } catch (t: Throwable) {
            if (generation != requestGeneration) return null
            throw t
        }
    }

    private fun cacheResult(
        key: MangaPageTranslationKey,
        result: MangaPageTranslationResult,
    ) {
        synchronized(lock) {
            cache.remove(key)
            cache[key] = result
            if (cache.size > MAX_CACHED_PAGES) {
                val oldestKey = cache.keys.firstOrNull()
                if (oldestKey != null) cache.remove(oldestKey)
            }
        }
    }

    private suspend fun translateOffline(
        texts: List<String>,
        sourceLanguage: String,
        targetLanguage: String,
        generation: Int,
    ): List<String>? {
        val translated = platform.translateTexts(
            texts = texts,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
        )
        if (generation != requestGeneration) return null
        if (translated.size != texts.size) {
            throw IllegalArgumentException(
                "Native translation returned ${translated.size} strings for ${texts.size} inputs",
            )
        }
        return translated
    }

    companion object {
        /** Maximum number of translated pages held in memory cache. */
        const val MAX_CACHED_PAGES = 12
    }
}
