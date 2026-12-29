/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/prefs/source_lang_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.prefs

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Exact Kotlin port of `LangPrefs` from `lib/core/prefs/source_lang_prefs.dart`.
 *
 * Which source languages to show in an install catalog. One instance per
 * content type (manga/anime/cloudstream/mangayomi), each backed by its own
 * [com.example.core.hive.SafeBox].
 *
 * [enabled] is `null` until the user configures it (the screen falls back to
 * a device-aware default then); an empty set is respected (distinct from `null`).
 * Exposes [revision] (`StateFlow<Int>`, replacing Flutter's `ChangeNotifier`) so
 * picker + repo lists rebuild live as toggles flip.
 *
 * Box-guarded — returns `null` / no-ops when the box isn't open, so tests can
 * construct it without initializing storage.
 */
open class LangPrefs(
    val boxName: String,
) {
    private val _revision = MutableStateFlow(0)

    /** Increments whenever [setEnabled] persists a new value. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Opens the backing box. Call once during bootstrap before the picker reads. */
    suspend fun init() = initBox(boxName)

    /**
     * The enabled base language codes, or `null` when unconfigured (or the box
     * isn't open) — the screen supplies its own default in that case.
     */
    val enabled: Set<String>?
        get() {
            if (!isBoxOpen(boxName)) return null
            val raw = openBoxSafelyBlocking(boxName)[KEY]
            if (raw is List<*>) {
                return raw.map { it.toString() }.toSet()
            }
            return null
        }

    /**
     * Replace the enabled set (persists + notifies). An empty set is valid and
     * means "none" — not the same as the unconfigured `null`.
     */
    fun setEnabled(langs: Set<String>) {
        if (!isBoxOpen(boxName)) return
        openBoxSafelyBlocking(boxName).put(KEY, langs.toList())
        _revision.value += 1
    }

    companion object {
        private const val KEY = "enabledLangs"

        suspend fun initBox(boxName: String) {
            if (!isBoxOpen(boxName)) {
                openBoxSafely(boxName)
            }
        }
    }
}

/** Language filter for the Mihon (manga) source catalog. */
class MangaLangPrefs : LangPrefs("manga_lang_prefs")

/**
 * Language filter for the Aniyomi (anime) source catalog — shared by the
 * phone and TV screens.
 */
class AnimeLangPrefs : LangPrefs("aniyomi_lang_prefs")

/**
 * Language filter for the CloudStream catalogs. It keeps what is switched OFF:
 * nothing is hidden until the viewer hides it, and a language a repo adds
 * later shows up by itself.
 */
class CloudStreamLangPrefs : LangPrefs("cloudstream_lang_prefs") {
    val hidden: Set<String>
        get() = enabled ?: emptySet()

    fun setHidden(langs: Set<String>) = setEnabled(langs)
}

/** Language filter for the Mangayomi catalog (streaming, manga and novels). */
class MangayomiLangPrefs : LangPrefs("mangayomi_lang_prefs")
