/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/debrid/torbox_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.debrid

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.reading.manga_translation.AndroidMangaTranslationSecureStorage
import com.example.core.reading.manga_translation.MangaTranslationSecureStorage

data class TorboxStreamFilters(
    val streamSortMode: String,
    val minQuality: String,
    val maxResults: Int,
    val dolbyVisionFilter: String,
    val hdrFilter: String,
    val codecFilter: String,
)

class TorboxPrefs(
    private val boxProvider: (() -> SafeBox)? = null,
    private val storage: MangaTranslationSecureStorage = AndroidMangaTranslationSecureStorage(),
) {
    private val box: SafeBox
        get() = boxProvider?.invoke() ?: openBoxSafelyBlocking(BOX_NAME)

    @Volatile
    var apiKey: String? = null
        private set

    val enabled: Boolean
        get() = box.get("enabled") == true

    val excludeUncachedP2p: Boolean
        get() = box.get("excludeUncachedP2p") == true

    val prepareLinksLimit: Int
        get() {
            val v = box.get("prepareLinksLimit")
            val n = (v as? Number)?.toInt() ?: 1
            return n.coerceIn(0, 3)
        }

    val streamSortMode: String
        get() = filterValue("streamSortMode", SORT_MODES)

    val minQuality: String
        get() = filterValue("minQuality", QUALITIES)

    val maxResults: Int
        get() = filterIntValue("maxResults", LIMITS)

    val dolbyVisionFilter: String
        get() = filterValue("dolbyVisionFilter", RANGE_FILTERS)

    val hdrFilter: String
        get() = filterValue("hdrFilter", RANGE_FILTERS)

    val codecFilter: String
        get() = filterValue("codecFilter", CODEC_FILTERS)

    val streamFilters: TorboxStreamFilters
        get() = TorboxStreamFilters(
            streamSortMode = streamSortMode,
            minQuality = minQuality,
            maxResults = maxResults,
            dolbyVisionFilter = dolbyVisionFilter,
            hdrFilter = hdrFilter,
            codecFilter = codecFilter,
        )

    fun setStreamSortMode(value: String) = setFilter("streamSortMode", value, SORT_MODES)
    fun setMinQuality(value: String) = setFilter("minQuality", value, QUALITIES)
    fun setMaxResults(value: Int) = setIntFilter("maxResults", value, LIMITS)
    fun setDolbyVisionFilter(value: String) = setFilter("dolbyVisionFilter", value, RANGE_FILTERS)
    fun setHdrFilter(value: String) = setFilter("hdrFilter", value, RANGE_FILTERS)
    fun setCodecFilter(value: String) = setFilter("codecFilter", value, CODEC_FILTERS)

    private fun filterValue(key: String, options: List<String>): String {
        val value = box.get(key) as? String
        return if (value != null && value in options) value else options.first()
    }

    private fun filterIntValue(key: String, options: List<Int>): Int {
        val value = (box.get(key) as? Number)?.toInt()
        return if (value != null && value in options) value else options.first()
    }

    private fun setFilter(key: String, value: String, options: List<String>) {
        box.put(key, if (value in options) value else options.first())
    }

    private fun setIntFilter(key: String, value: Int, options: List<Int>) {
        box.put(key, if (value in options) value else options.first())
    }

    val streamNameTemplate: String
        get() = box.get(KEY_NAME_TEMPLATE) as? String ?: ""

    val streamDescriptionTemplate: String
        get() = box.get(KEY_DESCRIPTION_TEMPLATE) as? String ?: ""

    fun setStreamNameTemplate(value: String) {
        box.put(KEY_NAME_TEMPLATE, value)
    }

    fun setStreamDescriptionTemplate(value: String) {
        box.put(KEY_DESCRIPTION_TEMPLATE, value)
    }

    fun resetFormattingTemplates() {
        box.putAll(
            mapOf(
                KEY_NAME_TEMPLATE to "",
                KEY_DESCRIPTION_TEMPLATE to "",
            ),
        )
    }

    suspend fun load() {
        apiKey = try {
            storage.read(KEY_NAME)
        } catch (_: Throwable) {
            // Keep the persisted P2P guard active if secure storage is unavailable.
            null
        }
    }

    suspend fun connect(key: String) {
        storage.write(KEY_NAME, key)
        apiKey = key
        setEnabled(true)
    }

    suspend fun disconnect() {
        storage.delete(KEY_NAME)
        apiKey = null
        setEnabled(false)
    }

    fun setEnabled(value: Boolean) {
        box.put("enabled", value)
    }

    fun setExcludeUncachedP2p(value: Boolean) {
        box.put("excludeUncachedP2p", value)
    }

    fun setPrepareLinksLimit(value: Int) {
        box.put("prepareLinksLimit", value.coerceIn(0, 3))
    }

    companion object {
        const val BOX_NAME = "torbox_prefs"
        private const val KEY_NAME = "torbox_instant_api_key"
        private const val KEY_NAME_TEMPLATE = "streamNameTemplate"
        private const val KEY_DESCRIPTION_TEMPLATE = "streamDescriptionTemplate"

        private val SORT_MODES = listOf("default", "quality", "size_desc", "size_asc")
        private val QUALITIES = listOf("any", "720p", "1080p", "2160p")
        private val LIMITS = listOf(0, 5, 10, 20)
        private val RANGE_FILTERS = listOf("any", "exclude", "prefer", "only")
        private val CODEC_FILTERS = listOf("any", "hevc", "avc", "av1")
    }
}
