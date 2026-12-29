/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/title_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.VideoSource
import com.example.core.privacy.IncognitoMode
import com.example.core.provider.sha256Hex

/**
 * Remembers per-title user choices (sub/dub category, source label, Stremio
 * link/bingeGroup, subtitle/audio/quality/speed, favorite), keyed by
 * `"<sourceId>::<showUrl>"`.
 */
class TitlePrefsStore {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private fun keyOf(sourceId: String, showUrl: String): String =
        hiveKey("$sourceId::$showUrl")

    private fun readMap(key: String): MutableMap<String, Any?> {
        val raw = box[key] as? Map<*, *> ?: return LinkedHashMap()
        val out = LinkedHashMap<String, Any?>(raw.size)
        raw.forEach { (k, v) -> if (k != null) out[k.toString()] = v }
        return out
    }

    fun category(sourceId: String, showUrl: String): String? {
        val c = readMap(keyOf(sourceId, showUrl))["category"]
        return if (c == "sub" || c == "dub") c as String else null
    }

    suspend fun setCategory(sourceId: String, showUrl: String, category: String) {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["category"] = category
        box.put(k, m)
    }

    fun sourceLabel(sourceId: String, showUrl: String): String? {
        val v = readMap(keyOf(sourceId, showUrl))["sourceLabel"]
        return if (v is String && v.isNotEmpty()) v else null
    }

    suspend fun setSourceLabel(sourceId: String, showUrl: String, label: String) {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["sourceLabel"] = label
        box.put(k, m)
    }

    fun preferredStremioLink(
        episodeUrl: String,
        sources: List<VideoSource>,
        showUrl: String? = null,
    ): VideoSource? {
        val saved = box[keyOf("stremio", episodeUrl)] as? Map<*, *>
        if (saved != null) {
            val savedHash = saved["linkHash"]
            for (source in sources) {
                if (sha256Hex(source.url) == savedHash) return source
            }
            val label = saved["linkLabel"]
            if (label is String && label.isNotEmpty()) {
                for (source in sources) {
                    if (source.label == label) return source
                }
            }
        }
        val group = if (showUrl == null) null else stremioBingeGroup(showUrl)
        if (group != null) {
            for (source in sources) {
                if (source.bingeGroup == group) return source
            }
        }
        return null
    }

    /** True when a link or release group was remembered for this episode/show. */
    fun hasStremioPreference(episodeUrl: String, showUrl: String): Boolean {
        val saved = box[keyOf("stremio", episodeUrl)] as? Map<*, *>
        return saved?.get("linkHash") != null || stremioBingeGroup(showUrl) != null
    }

    suspend fun rememberStremioLink(episodeUrl: String, source: VideoSource) {
        val k = keyOf("stremio", episodeUrl)
        val m = readMap(k)
        m["linkHash"] = sha256Hex(source.url)
        m["linkLabel"] = source.label
        box.put(k, m)
    }

    fun stremioBingeGroup(showUrl: String): String? {
        val v = readMap(keyOf("stremio", showUrl))["bingeGroup"]
        return if (v is String && v.isNotEmpty()) v else null
    }

    suspend fun rememberStremioBingeGroup(showUrl: String, bingeGroup: String?) {
        if (bingeGroup.isNullOrEmpty()) return
        val k = keyOf("stremio", showUrl)
        val m = readMap(k)
        m["bingeGroup"] = bingeGroup
        box.put(k, m)
    }

    /** Remembered subtitle pick for this title: ISO-639-1 code or `"off"`. */
    fun subtitleChoice(sourceId: String, showUrl: String): String? {
        val v = readMap(keyOf(sourceId, showUrl))["subtitleChoice"]
        if (v !is String || v.isEmpty()) return null
        return if (v == "off") v else languageOfSource(v)?.iso1
    }

    suspend fun setSubtitleChoice(sourceId: String, showUrl: String, choice: String) {
        if (IncognitoMode.on) return
        val normalized = if (choice == "off" || choice.isEmpty()) {
            choice
        } else {
            languageOfSource(choice)?.iso1
        } ?: return
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["subtitleChoice"] = normalized
        box.put(k, m)
    }

    fun audioTrack(sourceId: String, showUrl: String): String? {
        val v = readMap(keyOf(sourceId, showUrl))["audioTrack"]
        return if (v is String && v.isNotEmpty()) v else null
    }

    suspend fun setAudioTrack(sourceId: String, showUrl: String, pref: String) {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["audioTrack"] = pref
        box.put(k, m)
    }

    fun quality(sourceId: String, showUrl: String): String? {
        val v = readMap(keyOf(sourceId, showUrl))["quality"]
        return if (v is String && v.isNotEmpty()) v else null
    }

    suspend fun setQuality(sourceId: String, showUrl: String, pref: String) {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["quality"] = pref
        box.put(k, m)
    }

    fun speed(sourceId: String, showUrl: String): Double? {
        val v = readMap(keyOf(sourceId, showUrl))["speed"]
        return (v as? Number)?.toDouble()
    }

    suspend fun setSpeed(sourceId: String, showUrl: String, rate: Double) {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        m["speed"] = rate
        box.put(k, m)
    }

    fun isFavorite(sourceId: String, showUrl: String): Boolean =
        readMap(keyOf(sourceId, showUrl))["favorite"] == true

    suspend fun toggleFavorite(sourceId: String, showUrl: String): Boolean {
        val k = keyOf(sourceId, showUrl)
        val m = readMap(k)
        val next = m["favorite"] != true
        m["favorite"] = next
        box.put(k, m)
        return next
    }

    companion object {
        const val BOX_NAME = "title_prefs"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
