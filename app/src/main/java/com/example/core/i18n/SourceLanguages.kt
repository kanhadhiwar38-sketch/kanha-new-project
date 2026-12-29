/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/i18n/source_languages.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.i18n

import java.util.Locale

/**
 * Exact Kotlin port of `kSourceLanguages` from
 * `lib/core/i18n/source_languages.dart`.
 *
 * The languages manga/anime source extensions ship in, keyed by base ISO code.
 * A `lang` we don't know about is always shown ([sourceLangVisible]) rather
 * than hidden behind a toggle that doesn't exist.
 */
val kSourceLanguages: Map<String, String> = linkedMapOf(
    "en" to "English",
    "ja" to "Japanese",
    "zh" to "Chinese",
    "ko" to "Korean",
    "es" to "Spanish",
    "pt" to "Portuguese",
    "fr" to "French",
    "de" to "German",
    "it" to "Italian",
    "ru" to "Russian",
    "id" to "Indonesian",
    "th" to "Thai",
    "vi" to "Vietnamese",
    "ar" to "Arabic",
    "tr" to "Turkish",
    "pl" to "Polish",
    "uk" to "Ukrainian",
    "nl" to "Dutch",
    "fa" to "Persian",
    "hi" to "Hindi",
    "fil" to "Filipino",
    "ms" to "Malay",
    "ca" to "Catalan",
    "cs" to "Czech",
    "hu" to "Hungarian",
    "ro" to "Romanian",
    "he" to "Hebrew",
    "el" to "Greek",
    "bg" to "Bulgarian",
    "sr" to "Serbian",
    "hr" to "Croatian",
    "sv" to "Swedish",
    "fi" to "Finnish",
    "da" to "Danish",
    "nb" to "Norwegian",
    "bn" to "Bengali",
    "ta" to "Tamil",
    "my" to "Burmese",
    "mn" to "Mongolian",
    // The rest of MangaDex's language set so they can be filtered and toggled.
    "af" to "Afrikaans",
    "sq" to "Albanian",
    "am" to "Amharic",
    "hy" to "Armenian",
    "az" to "Azerbaijani",
    "eu" to "Basque",
    "be" to "Belarusian",
    "ceb" to "Cebuano",
    "cv" to "Chuvash",
    "eo" to "Esperanto",
    "et" to "Estonian",
    "ka" to "Georgian",
    "gu" to "Gujarati",
    "ha" to "Hausa",
    "ht" to "Haitian Creole",
    "is" to "Icelandic",
    "ig" to "Igbo",
    "ga" to "Irish",
    "jv" to "Javanese",
    "kn" to "Kannada",
    "kk" to "Kazakh",
    "km" to "Khmer",
    "ku" to "Kurdish",
    "ky" to "Kyrgyz",
    "la" to "Latin",
    "lo" to "Lao",
    "lv" to "Latvian",
    "lt" to "Lithuanian",
    "lb" to "Luxembourgish",
    "mk" to "Macedonian",
    "mg" to "Malagasy",
    "ml" to "Malayalam",
    "mt" to "Maltese",
    "mi" to "Maori",
    "mr" to "Marathi",
    "ne" to "Nepali",
    "no" to "Norwegian",
    "ny" to "Nyanja",
    "ps" to "Pashto",
    "pa" to "Punjabi",
    "sm" to "Samoan",
    "gd" to "Scottish Gaelic",
    "sn" to "Shona",
    "sd" to "Sindhi",
    "si" to "Sinhala",
    "sk" to "Slovak",
    "sl" to "Slovenian",
    "so" to "Somali",
    "st" to "Sesotho",
    "su" to "Sundanese",
    "sw" to "Swahili",
    "tg" to "Tajik",
    "te" to "Telugu",
    "ur" to "Urdu",
    "uz" to "Uzbek",
    "cy" to "Welsh",
    "xh" to "Xhosa",
    "yi" to "Yiddish",
    "yo" to "Yoruba",
    "zu" to "Zulu",
)

private val LANG_SPLIT_REGEX = Regex("[-_]")

/**
 * Reduce a raw `lang` value to the base code the filter toggles on. Region
 * variants collapse to their language (`pt-BR` -> `pt`, `zh-Hans` -> `zh`), and
 * multi-language / blank sentinels collapse to `""` (always shown).
 */
fun sourceLangBase(lang: String): String {
    val l = lang.trim().lowercase(Locale.ROOT)
    if (l.isEmpty() || l == "all" || l == "other") return ""
    return l.split(LANG_SPLIT_REGEX).first()
}

/**
 * Whether an entry with this [lang] should show under the [enabled] set.
 *
 * Multi-language (`all`) and blank entries always show. [offered] is the set
 * of codes the language picker can actually toggle; a language outside it
 * always shows so no source gets stranded without a toggle.
 */
fun sourceLangVisible(
    lang: String,
    enabled: Set<String>,
    offered: Set<String>? = null,
): Boolean {
    val base = sourceLangBase(lang)
    if (base.isEmpty()) return true
    val toggleable = offered ?: kSourceLanguages.keys
    if (!toggleable.contains(base)) return true
    return enabled.contains(base)
}

/**
 * Every base language code present in [items] — what the picker must offer so
 * that [sourceLangVisible] is allowed to filter them.
 */
fun <T> presentLangCodes(
    items: Iterable<T>,
    langOf: (T) -> String,
): Set<String> {
    val out = LinkedHashSet<String>()
    for (i in items) {
        val base = sourceLangBase(langOf(i))
        // 'all' is not a language you can switch off.
        if (base.isEmpty() || base == "all") continue
        out.add(base)
    }
    return out
}

/**
 * Narrows a list of INSTALLED sources to [enabled], without ever hiding an
 * extension outright. An extension whose every language is filtered out keeps
 * all of its rows so the user can still manage/uninstall it.
 *
 * Grouped by [pkgOf] because that is what an "extension" is (e.g. MangaDex is
 * one package yielding one source per language).
 */
fun <T> visibleInstalledSources(
    items: Iterable<T>,
    enabled: Set<String>,
    pkgOf: (T) -> String,
    langOf: (T) -> String,
): List<T> {
    val offered = presentLangCodes(items, langOf)
    val byPkg = LinkedHashMap<String, MutableList<T>>()
    for (i in items) {
        byPkg.getOrPut(pkgOf(i)) { mutableListOf() }.add(i)
    }
    val out = ArrayList<T>()
    for (group in byPkg.values) {
        val keep = group.filter { sourceLangVisible(langOf(it), enabled, offered = offered) }
        out.addAll(if (keep.isEmpty()) group else keep)
    }
    return out
}

/**
 * Filterable language codes for the picker, English first then alphabetical by
 * display name.
 */
fun sortedSourceLangCodes(): List<String> =
    kSourceLanguages.keys.sortedWith { a, b ->
        when {
            a == b -> 0
            a == "en" -> -1
            b == "en" -> 1
            else -> kSourceLanguages[a]!!.compareTo(kSourceLanguages[b]!!)
        }
    }

/** Display name for a language code (falls back to the raw code if unknown). */
fun sourceLangLabel(code: String): String = kSourceLanguages[code] ?: code

/**
 * First-run default: English plus the device's language (when it's one we can
 * filter on). Used until the user opens the Languages picker and saves a set.
 */
fun defaultSourceLangs(deviceLocale: Locale = Locale.getDefault()): Set<String> {
    val base = sourceLangBase(deviceLocale.language)
    return buildSet {
        add("en")
        if (kSourceLanguages.containsKey(base)) {
            add(base)
        }
    }
}
