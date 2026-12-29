/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_translation_languages.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

/** A language offered by one of the manga translation engines. */
data class MangaTranslationLanguage(
    /** Canonical code used by the reader and Google text translation endpoint. */
    val code: String,
    val englishName: String,
    /** ISO 15924 script code used to match platform OCR script coverage. */
    val script: String,
)

/** Language metadata and platform-model intersections for manga translation. */
object MangaTranslationLanguages {
    /** Languages accepted by the Google text endpoint, in picker order. */
    val online: List<MangaTranslationLanguage> = listOf(
        MangaTranslationLanguage("af", "Afrikaans", "Latn"),
        MangaTranslationLanguage("sq", "Albanian", "Latn"),
        MangaTranslationLanguage("am", "Amharic", "Ethi"),
        MangaTranslationLanguage("ar", "Arabic", "Arab"),
        MangaTranslationLanguage("hy", "Armenian", "Armn"),
        MangaTranslationLanguage("az", "Azerbaijani", "Latn"),
        MangaTranslationLanguage("eu", "Basque", "Latn"),
        MangaTranslationLanguage("be", "Belarusian", "Cyrl"),
        MangaTranslationLanguage("bn", "Bengali", "Beng"),
        MangaTranslationLanguage("bs", "Bosnian", "Latn"),
        MangaTranslationLanguage("bg", "Bulgarian", "Cyrl"),
        MangaTranslationLanguage("ca", "Catalan", "Latn"),
        MangaTranslationLanguage("ceb", "Cebuano", "Latn"),
        MangaTranslationLanguage("zh", "Chinese", "Hans"),
        MangaTranslationLanguage("co", "Corsican", "Latn"),
        MangaTranslationLanguage("hr", "Croatian", "Latn"),
        MangaTranslationLanguage("cs", "Czech", "Latn"),
        MangaTranslationLanguage("da", "Danish", "Latn"),
        MangaTranslationLanguage("nl", "Dutch", "Latn"),
        MangaTranslationLanguage("en", "English", "Latn"),
        MangaTranslationLanguage("eo", "Esperanto", "Latn"),
        MangaTranslationLanguage("et", "Estonian", "Latn"),
        MangaTranslationLanguage("tl", "Filipino", "Latn"),
        MangaTranslationLanguage("fi", "Finnish", "Latn"),
        MangaTranslationLanguage("fr", "French", "Latn"),
        MangaTranslationLanguage("fy", "Frisian", "Latn"),
        MangaTranslationLanguage("gl", "Galician", "Latn"),
        MangaTranslationLanguage("ka", "Georgian", "Geor"),
        MangaTranslationLanguage("de", "German", "Latn"),
        MangaTranslationLanguage("el", "Greek", "Grek"),
        MangaTranslationLanguage("gu", "Gujarati", "Gujr"),
        MangaTranslationLanguage("ht", "Haitian Creole", "Latn"),
        MangaTranslationLanguage("ha", "Hausa", "Latn"),
        MangaTranslationLanguage("haw", "Hawaiian", "Latn"),
        MangaTranslationLanguage("he", "Hebrew", "Hebr"),
        MangaTranslationLanguage("hi", "Hindi", "Deva"),
        MangaTranslationLanguage("hmn", "Hmong", "Latn"),
        MangaTranslationLanguage("hu", "Hungarian", "Latn"),
        MangaTranslationLanguage("is", "Icelandic", "Latn"),
        MangaTranslationLanguage("ig", "Igbo", "Latn"),
        MangaTranslationLanguage("id", "Indonesian", "Latn"),
        MangaTranslationLanguage("ga", "Irish", "Latn"),
        MangaTranslationLanguage("it", "Italian", "Latn"),
        MangaTranslationLanguage("ja", "Japanese", "Jpan"),
        MangaTranslationLanguage("jv", "Javanese", "Latn"),
        MangaTranslationLanguage("kn", "Kannada", "Knda"),
        MangaTranslationLanguage("kk", "Kazakh", "Cyrl"),
        MangaTranslationLanguage("km", "Khmer", "Khmr"),
        MangaTranslationLanguage("rw", "Kinyarwanda", "Latn"),
        MangaTranslationLanguage("ko", "Korean", "Kore"),
        MangaTranslationLanguage("ku", "Kurdish", "Latn"),
        MangaTranslationLanguage("ky", "Kyrgyz", "Cyrl"),
        MangaTranslationLanguage("lo", "Lao", "Laoo"),
        MangaTranslationLanguage("la", "Latin", "Latn"),
        MangaTranslationLanguage("lv", "Latvian", "Latn"),
        MangaTranslationLanguage("lt", "Lithuanian", "Latn"),
        MangaTranslationLanguage("lb", "Luxembourgish", "Latn"),
        MangaTranslationLanguage("mk", "Macedonian", "Cyrl"),
        MangaTranslationLanguage("mg", "Malagasy", "Latn"),
        MangaTranslationLanguage("ms", "Malay", "Latn"),
        MangaTranslationLanguage("ml", "Malayalam", "Mlym"),
        MangaTranslationLanguage("mt", "Maltese", "Latn"),
        MangaTranslationLanguage("mi", "Maori", "Latn"),
        MangaTranslationLanguage("mr", "Marathi", "Deva"),
        MangaTranslationLanguage("mn", "Mongolian", "Cyrl"),
        MangaTranslationLanguage("my", "Myanmar", "Mymr"),
        MangaTranslationLanguage("ne", "Nepali", "Deva"),
        MangaTranslationLanguage("no", "Norwegian", "Latn"),
        MangaTranslationLanguage("ny", "Nyanja", "Latn"),
        MangaTranslationLanguage("or", "Odia", "Orya"),
        MangaTranslationLanguage("ps", "Pashto", "Arab"),
        MangaTranslationLanguage("fa", "Persian", "Arab"),
        MangaTranslationLanguage("pl", "Polish", "Latn"),
        MangaTranslationLanguage("pt", "Portuguese", "Latn"),
        MangaTranslationLanguage("pa", "Punjabi", "Guru"),
        MangaTranslationLanguage("ro", "Romanian", "Latn"),
        MangaTranslationLanguage("ru", "Russian", "Cyrl"),
        MangaTranslationLanguage("sm", "Samoan", "Latn"),
        MangaTranslationLanguage("gd", "Scottish Gaelic", "Latn"),
        MangaTranslationLanguage("sr", "Serbian", "Cyrl"),
        MangaTranslationLanguage("st", "Sesotho", "Latn"),
        MangaTranslationLanguage("sn", "Shona", "Latn"),
        MangaTranslationLanguage("sd", "Sindhi", "Arab"),
        MangaTranslationLanguage("si", "Sinhala", "Sinh"),
        MangaTranslationLanguage("sk", "Slovak", "Latn"),
        MangaTranslationLanguage("sl", "Slovenian", "Latn"),
        MangaTranslationLanguage("so", "Somali", "Latn"),
        MangaTranslationLanguage("es", "Spanish", "Latn"),
        MangaTranslationLanguage("su", "Sundanese", "Latn"),
        MangaTranslationLanguage("sw", "Swahili", "Latn"),
        MangaTranslationLanguage("sv", "Swedish", "Latn"),
        MangaTranslationLanguage("tg", "Tajik", "Cyrl"),
        MangaTranslationLanguage("ta", "Tamil", "Taml"),
        MangaTranslationLanguage("tt", "Tatar", "Cyrl"),
        MangaTranslationLanguage("te", "Telugu", "Telu"),
        MangaTranslationLanguage("th", "Thai", "Thai"),
        MangaTranslationLanguage("tr", "Turkish", "Latn"),
        MangaTranslationLanguage("tk", "Turkmen", "Latn"),
        MangaTranslationLanguage("uk", "Ukrainian", "Cyrl"),
        MangaTranslationLanguage("ur", "Urdu", "Arab"),
        MangaTranslationLanguage("ug", "Uyghur", "Arab"),
        MangaTranslationLanguage("uz", "Uzbek", "Latn"),
        MangaTranslationLanguage("vi", "Vietnamese", "Latn"),
        MangaTranslationLanguage("cy", "Welsh", "Latn"),
        MangaTranslationLanguage("xh", "Xhosa", "Latn"),
        MangaTranslationLanguage("yi", "Yiddish", "Hebr"),
        MangaTranslationLanguage("yo", "Yoruba", "Latn"),
        MangaTranslationLanguage("zu", "Zulu", "Latn"),
        MangaTranslationLanguage("ace", "Acehnese", "Latn"),
        MangaTranslationLanguage("ach", "Acholi", "Latn"),
        MangaTranslationLanguage("awa", "Awadhi", "Deva"),
        MangaTranslationLanguage("ban", "Balinese", "Latn"),
        MangaTranslationLanguage("bem", "Bemba", "Latn"),
        MangaTranslationLanguage("bho", "Bhojpuri", "Deva"),
        MangaTranslationLanguage("bik", "Bikol", "Latn"),
        MangaTranslationLanguage("din", "Dinka", "Latn"),
        MangaTranslationLanguage("doi", "Dogri", "Deva"),
        MangaTranslationLanguage("dty", "Dotyali", "Deva"),
        MangaTranslationLanguage("fj", "Fijian", "Latn"),
        MangaTranslationLanguage("gom", "Konkani", "Deva"),
        MangaTranslationLanguage("ilo", "Ilocano", "Latn"),
        MangaTranslationLanguage("kha", "Khasi", "Latn"),
        MangaTranslationLanguage("kri", "Krio", "Latn"),
        MangaTranslationLanguage("mai", "Maithili", "Deva"),
        MangaTranslationLanguage("mak", "Makassar", "Latn"),
        MangaTranslationLanguage("lus", "Mizo", "Latn"),
        MangaTranslationLanguage("mni", "Meitei", "Beng"),
        MangaTranslationLanguage("mos", "Mossi", "Latn"),
        MangaTranslationLanguage("pap", "Papiamento", "Latn"),
        MangaTranslationLanguage("sa", "Sanskrit", "Deva"),
        MangaTranslationLanguage("sat", "Santali", "Olck"),
        MangaTranslationLanguage("scn", "Sicilian", "Latn"),
        MangaTranslationLanguage("shn", "Shan", "Mymr"),
        MangaTranslationLanguage("ti", "Tigrinya", "Ethi"),
        MangaTranslationLanguage("tum", "Tumbuka", "Latn"),
        MangaTranslationLanguage("war", "Waray", "Latn"),
    )

    private val byCode: Map<String, MangaTranslationLanguage> = online.associateBy { it.code }

    private val codeAliases = mapOf(
        "fil" to "tl",
        "he" to "he",
        "iw" to "he",
        "jv" to "jv",
        "jw" to "jv",
        "nb" to "no",
        "nn" to "no",
    )

    private val scriptsMap = mapOf(
        "arab" to "Arab",
        "armn" to "Armn",
        "beng" to "Beng",
        "cyrl" to "Cyrl",
        "deva" to "Deva",
        "ethi" to "Ethi",
        "geor" to "Geor",
        "grek" to "Grek",
        "gujr" to "Gujr",
        "guru" to "Guru",
        "hani" to "Hans",
        "hans" to "Hans",
        "hant" to "Hant",
        "hebr" to "Hebr",
        "jpan" to "Jpan",
        "knda" to "Knda",
        "khmr" to "Khmr",
        "kore" to "Kore",
        "laoo" to "Laoo",
        "latn" to "Latn",
        "mlym" to "Mlym",
        "mong" to "Mong",
        "mymr" to "Mymr",
        "olck" to "Olck",
        "orya" to "Orya",
        "sinh" to "Sinh",
        "taml" to "Taml",
        "telu" to "Telu",
        "thai" to "Thai",
    )

    /** Resolves a platform language or locale tag to an online catalog code. */
    fun canonicalCodeFor(nativeTag: String): String? {
        val tag = nativeTag.trim().replace('_', '-').lowercase()
        if (tag.isEmpty()) return null
        val baseCode = tag.substringBefore('-')
        val code = codeAliases[baseCode] ?: baseCode
        return if (code in byCode) code else null
    }

    /** Languages supported by platform OCR tags or OCR script coverage. */
    fun ocrIntersection(nativeTags: Iterable<String>): List<MangaTranslationLanguage> {
        val codes = HashSet<String>()
        val scripts = HashSet<String>()
        for (tag in nativeTags) {
            val code = canonicalCodeFor(tag)
            if (code != null) {
                codes.add(code)
            } else {
                canonicalScriptFor(tag)?.let { scripts.add(it) }
            }
        }
        return online.filter { language ->
            language.code in codes ||
                language.script in scripts ||
                (language.code == "zh" && "Hant" in scripts)
        }
    }

    /** Catalog languages for which an offline model is available. */
    fun offlineIntersection(nativeTags: Iterable<String>): List<MangaTranslationLanguage> {
        val codes = nativeTags.mapNotNull(::canonicalCodeFor).toSet()
        return online.filter { it.code in codes }
    }

    private fun canonicalScriptFor(tag: String): String? =
        scriptsMap[tag.trim().lowercase()]
}
