/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/settings_backup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Codec that dumps and restores plain preference boxes (`lib/core/backup/settings_backup.dart`).
 */
class SettingsBackup(
    private val currentUserId: (() -> String?)? = null,
) {
    private fun isOtherAccountsKey(key: String): Boolean {
        val ownerOf = currentUserId ?: return false
        val owner = ownerOf() ?: "local"
        for (prefix in OWNER_KEY_PREFIXES) {
            if (!key.startsWith(prefix)) continue
            val keyOwner = key.substring(prefix.length)
            return keyOwner != owner && keyOwner != "local"
        }
        return false
    }

    fun build(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (name in BOX_NAMES) {
            val box = boxFor(name) ?: continue
            val map = LinkedHashMap<String, Any?>()
            for ((k, v) in box.toMap()) {
                if (name == "viewer_profiles" && isOtherAccountsKey(k)) continue
                map[k] = v
            }
            out[name] = map
        }
        return out
    }

    suspend fun merge(data: Map<String, Any?>) {
        for ((name, kv) in data) {
            val kvMap = kv as? Map<*, *> ?: continue
            val box = boxFor(name) ?: continue
            for ((k, v) in kvMap) {
                if (k != null) {
                    box.put(k.toString(), v)
                }
            }
        }
    }

    private fun boxFor(name: String): SafeBox? {
        if (!isBoxOpen(name)) return null
        return runCatching { openBoxSafelyBlocking(name) }.getOrNull()
    }

    companion object {
        private val OWNER_KEY_PREFIXES = listOf(
            "profiles:",
            "active:",
            "pending:",
            "recoverable:",
            "dismissed-recovery:",
        )

        val BOX_NAMES: List<String> = listOf(
            "playback_prefs",
            "app_prefs",
            "search_prefs",
            "title_prefs",
            "reader_prefs",
            "theme_prefs",
            "nav_prefs",
            "search_view_prefs",
            "ui_prefs",
            "tracker_switch_prefs",
            "privacy_prefs",
            "novel_lang_prefs",
            "cloudstream_lang_prefs",
            "torrent_prefs",
            "locale_prefs",
            "zmode_prefs",
            "source_domain_overrides",
            "zmode_source",
            "metadata_provider",
            "app_font_prefs",
            "home_rows_prefs",
            "streaming_prefs",
            "zmode_source_order",
            "viewer_profiles",
            "remote_prefs",
        )
    }
}
