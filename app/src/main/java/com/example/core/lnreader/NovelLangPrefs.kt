/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/novel_lang_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which novel-source languages to show in the LNReader catalog.
 * Returns `null` when unconfigured; an empty set means "show none".
 */
class NovelLangPrefs {
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    val enabled: Set<String>?
        get() {
            if (!isBoxOpen(BOX_NAME)) return null
            val raw = openBoxSafelyBlocking(BOX_NAME).get(KEY) ?: return null
            return if (raw is Iterable<*>) {
                raw.mapTo(LinkedHashSet()) { it.toString() }
            } else {
                null
            }
        }

    fun setEnabled(langs: Set<String>) {
        if (!isBoxOpen(BOX_NAME)) return
        openBoxSafelyBlocking(BOX_NAME).put(KEY, langs.toList())
        _revision.value += 1
    }

    companion object {
        const val BOX_NAME = "novel_lang_prefs"
        private const val KEY = "enabledLangs"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
