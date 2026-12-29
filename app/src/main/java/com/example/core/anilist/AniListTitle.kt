/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_title.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

/**
 * Which of AniList's titles to show (matching `TitleLanguage` in
 * `lib/core/zmode/metadata_provider_prefs.dart`).
 */
enum class TitleLanguage(val wireName: String) {
    ROMAJI("romaji"),
    ENGLISH("english"),
    NATIVE("native"),
}

/**
 * Runtime hook wired to `MetadataProviderPrefs` when `lib/core/zmode/` lands.
 */
object TitleLanguageHooks {
    @Volatile
    var provider: () -> TitleLanguage = { TitleLanguage.ROMAJI }

    @Volatile
    var seedTitleLanguage: suspend (TitleLanguage) -> Unit = {}
}

/**
 * Pick a title out of AniList's `title { romaji english native }` map.
 * Falls back through the remaining keys (romaji first) when the preferred
 * variant is absent or empty.
 */
fun aniListTitle(titleMap: Any?, lang: TitleLanguage): String? {
    val map = titleMap as? Map<*, *> ?: return null
    fun at(key: String): String? {
        val v = map[key]
        return if (v is String && v.isNotEmpty()) v else null
    }
    val wanted = when (lang) {
        TitleLanguage.ROMAJI -> at("romaji")
        TitleLanguage.ENGLISH -> at("english")
        TitleLanguage.NATIVE -> at("native")
    }
    return wanted ?: at("romaji") ?: at("english") ?: at("native")
}

/**
 * The variant to keep for source matching: whichever of romaji/english the
 * display title ISN'T.
 */
fun aniListAltTitle(titleMap: Any?, shown: String?): String? {
    val map = titleMap as? Map<*, *> ?: return null
    for (key in listOf("romaji", "english")) {
        val v = map[key]
        if (v is String && v.isNotEmpty() && v != shown) return v
    }
    return null
}

/** The saved preference, or romaji when prefs aren't registered. */
val titleLanguagePref: TitleLanguage
    get() = TitleLanguageHooks.provider()
