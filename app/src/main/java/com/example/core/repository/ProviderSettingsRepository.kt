/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/repository/provider_settings_repository.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Change notification emitted by [ProviderSettingsRepository.watch]. */
data class ProviderSettingsEvent(
    val key: String,
    val deleted: Boolean,
)

/**
 * Persists per-source user-chosen settings.
 *
 * Keyed by the composite `'$repoUrl::$sourceId'` provider key so two repos
 * publishing the same `sourceId` keep separate settings. Values are stored
 * schema-agnostically as `Map<String, Any?>`.
 */
class ProviderSettingsRepository {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _changes = MutableSharedFlow<ProviderSettingsEvent>(extraBufferCapacity = 32)

    /** Stream of setting writes/deletes replacing Hive's `box.watch()`. */
    fun watch(): SharedFlow<ProviderSettingsEvent> = _changes.asSharedFlow()

    /**
     * Returns the saved settings for the composite [key], or an empty map if
     * no row exists (never seeds defaults).
     */
    fun getFor(key: String): Map<String, Any?> {
        val raw = box[key] as? Map<*, *> ?: return emptyMap()
        return raw.entries.associate { (k, v) -> k.toString() to v }
    }

    /**
     * Replaces the stored settings for the composite [key]. Passing an empty
     * map stays distinct from [clearFor], which deletes the row entirely.
     */
    fun setFor(key: String, settings: Map<String, Any?>) {
        box.put(key, LinkedHashMap(settings))
        _changes.tryEmit(ProviderSettingsEvent(key = key, deleted = false))
    }

    fun clearFor(key: String) {
        box.delete(key)
        _changes.tryEmit(ProviderSettingsEvent(key = key, deleted = true))
    }

    /**
     * All installed provider keys → their saved settings. Used at boot to push
     * every saved row into the JS runtime in one pass.
     */
    fun getAll(): Map<String, Map<String, Any?>> {
        val out = LinkedHashMap<String, Map<String, Any?>>()
        for (k in box.keys) {
            val stored = box[k] as? Map<*, *> ?: continue
            try {
                out[k] = stored.entries.associate { (entryKey, v) -> entryKey.toString() to v }
            } catch (_: Throwable) {
                // Skip corrupt rows — the form regenerates them on next save.
            }
        }
        return out
    }

    companion object {
        const val BOX_NAME = "provider_settings"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
