/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_language.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.Subtitle
import java.util.Locale

/**
 * Language model and helpers for preferred subtitle language selection.
 */
data class Language(
    /** Human-readable English name (e.g. `"English"`, `"Arabic"`). */
    val name: String,
    /** ISO-639-1 two-letter code (e.g. `"en"`, `"ar"`). */
    val iso1: String,
    /** ISO-639-2/B bibliographic three-letter code (e.g. `"fre"`, `"ger"`). */
    val iso2: String,
    /** ISO-639-2/T terminology code where it differs from [iso2]. */
    val iso2t: String = iso2,
    /** Native/self names a source might use (e.g. `"Français"`, `"日本語"`). */
    val native: List<String> = emptyList(),
    /** Regional/descriptive labels a source might use (e.g. `"Brazilian"`). */
    val aliases: List<String> = emptyList(),
) {
    override fun toString(): String = name
}

/** Canonical list of 25 common languages for the subtitle-language picker. */
val K_SUBTITLE_LANGUAGES: List<Language> = listOf(
    Language(name = "English", iso1 = "en", iso2 = "eng", native = listOf("English")),
    Language(
        name = "Spanish",
        iso1 = "es",
        iso2 = "spa",
        native = listOf("Español"),
        aliases = listOf("Latino", "Castilian", "Latinoamérica", "Latin American"),
    ),
    Language(name = "Arabic", iso1 = "ar", iso2 = "ara", native = listOf("العربية")),
    Language(name = "Hindi", iso1 = "hi", iso2 = "hin", native = listOf("हिन्दी")),
    Language(name = "French", iso1 = "fr", iso2 = "fre", iso2t = "fra", native = listOf("Français")),
    Language(name = "German", iso1 = "de", iso2 = "ger", iso2t = "deu", native = listOf("Deutsch")),
    Language(
        name = "Portuguese",
        iso1 = "pt",
        iso2 = "por",
        native = listOf("Português"),
        aliases = listOf("Brazilian", "Brasil", "Brazilian Portuguese"),
    ),
    Language(name = "Italian", iso1 = "it", iso2 = "ita", native = listOf("Italiano")),
    Language(name = "Russian", iso1 = "ru", iso2 = "rus", native = listOf("Русский")),
    Language(name = "Japanese", iso1 = "ja", iso2 = "jpn", native = listOf("日本語")),
    Language(name = "Korean", iso1 = "ko", iso2 = "kor", native = listOf("한국어")),
    Language(
        name = "Chinese",
        iso1 = "zh",
        iso2 = "chi",
        iso2t = "zho",
        native = listOf("中文"),
        aliases = listOf("Simplified", "Traditional", "Mandarin", "Cantonese"),
    ),
    Language(name = "Turkish", iso1 = "tr", iso2 = "tur", native = listOf("Türkçe")),
    Language(
        name = "Indonesian",
        iso1 = "id",
        iso2 = "ind",
        native = listOf("Bahasa Indonesia"),
        aliases = listOf("Indonesia", "Indo"),
    ),
    Language(name = "Dutch", iso1 = "nl", iso2 = "dut", iso2t = "nld", native = listOf("Nederlands")),
    Language(name = "Polish", iso1 = "pl", iso2 = "pol", native = listOf("Polski")),
    Language(name = "Vietnamese", iso1 = "vi", iso2 = "vie", native = listOf("Tiếng Việt")),
    Language(name = "Thai", iso1 = "th", iso2 = "tha", native = listOf("ไทย")),
    Language(name = "Tamil", iso1 = "ta", iso2 = "tam", native = listOf("தமிழ்")),
    Language(name = "Telugu", iso1 = "te", iso2 = "tel", native = listOf("తెలుగు")),
    Language(name = "Bengali", iso1 = "bn", iso2 = "ben", native = listOf("বাংলা")),
    Language(name = "Malayalam", iso1 = "ml", iso2 = "mal", native = listOf("മലയാളം")),
    Language(name = "Urdu", iso1 = "ur", iso2 = "urd", native = listOf("اردو")),
    Language(
        name = "Persian",
        iso1 = "fa",
        iso2 = "per",
        iso2t = "fas",
        native = listOf("فارسی"),
        aliases = listOf("Farsi"),
    ),
    Language(name = "Greek", iso1 = "el", iso2 = "gre", iso2t = "ell", native = listOf("Ελληνικά")),
)

private val NON_ALPHA_REGEX = Regex("[^a-z]+")

/** Returns the [Language] whose [Language.iso1] matches [pref], or `null`. */
fun languageByPref(pref: String): Language? {
    if (pref.isEmpty()) return null
    val lower = pref.lowercase(Locale.ROOT)
    return K_SUBTITLE_LANGUAGES.firstOrNull { it.iso1 == lower }
}

/**
 * True if provider-supplied [sourceLang] matches [lang] as a whole string,
 * decorated name (`"French (SDH)"`), or standalone ASCII token (`"pt-BR"`).
 */
fun matchesSourceLang(sourceLang: String, lang: Language): Boolean {
    val s = sourceLang.lowercase(Locale.ROOT).trim()
    if (s.isEmpty()) return false
    val codes = setOf(lang.iso1, lang.iso2, lang.iso2t)
    val names = buildList {
        add(lang.name.lowercase(Locale.ROOT))
        lang.native.forEach { add(it.lowercase(Locale.ROOT)) }
        lang.aliases.forEach { add(it.lowercase(Locale.ROOT)) }
    }
    if (codes.contains(s) || names.contains(s)) return true
    for (n in names) {
        if (n.length >= 3 && s.contains(n)) return true
    }
    for (token in s.split(NON_ALPHA_REGEX)) {
        if (token.isEmpty()) continue
        if (codes.contains(token) || names.contains(token)) return true
    }
    return false
}

/** First [K_SUBTITLE_LANGUAGES] entry matching [sourceLang], or `null`. */
fun languageOfSource(sourceLang: String): Language? =
    K_SUBTITLE_LANGUAGES.firstOrNull { matchesSourceLang(sourceLang, it) }

/** First source subtitle whose [Subtitle.lang] or [Subtitle.label] matches [lang]. */
fun pickPreferredSub(subs: List<Subtitle>, lang: Language): Subtitle? {
    for (s in subs) {
        if (matchesSourceLang(s.lang, lang)) return s
        val label = s.label
        if (label != null && matchesSourceLang(label, lang)) return s
    }
    return null
}
