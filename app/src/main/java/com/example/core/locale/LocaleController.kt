/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/locale/locale_controller.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.locale

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Exact Kotlin port of `LocaleController` from
 * `lib/core/locale/locale_controller.dart`.
 *
 * Owns the optional UI-language override. Empty / `"system"` follows the
 * device; otherwise a BCP-47 tag (`en`, `ja`, `zh_CN`, `zh_TW`, ...). Mirrors
 * `ThemeController`: `SafeBox` + a [revision] `StateFlow` so Compose UI
 * recomposes live.
 */
object LocaleController {
    const val BOX_NAME = "locale_prefs"
    private const val KEY = "locale"
    const val SYSTEM_TAG = "system"

    private val _revision = MutableStateFlow(0)

    /** Bumped whenever the override changes, so the root app recomposes. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /**
     * Selectable UI locales. First is English (source). Chinese is split into
     * Simplified (`zh_CN`) and Traditional (`zh_TW`).
     */
    val options: List<Pair<String, String>> = listOf(
        "en" to "English",
        "ja" to "日本語",
        "zh_CN" to "简体中文",
        "zh_TW" to "繁體中文",
        "es" to "Español",
        "de" to "Deutsch",
        "fr" to "Français",
        "it" to "Italiano",
        "pt" to "Português",
        "tr" to "Türkçe",
        "id" to "Bahasa Indonesia",
        "ar" to "العربية",
    )

    private val deviceSupportedLocales: List<Locale> = listOf(
        Locale.forLanguageTag("en"),
        Locale.forLanguageTag("ja"),
        Locale.forLanguageTag("zh"),
        Locale.forLanguageTag("zh-TW"),
        Locale.forLanguageTag("es"),
        Locale.forLanguageTag("de"),
        Locale.forLanguageTag("fr"),
        Locale.forLanguageTag("it"),
    )

    /** Opens the box. Call once during bootstrap, next to `ThemeController.init`. */
    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) {
            openBoxSafely(BOX_NAME)
        }
    }

    /**
     * Stored tag, or [SYSTEM_TAG] when following the device.
     *
     * Safe before [init]: splash UI may read this before storage opens, so an
     * unopened box is treated as system-default rather than throwing.
     */
    val tag: String
        get() {
            if (!isBoxOpen(BOX_NAME)) return SYSTEM_TAG
            val v = openBoxSafelyBlocking(BOX_NAME).getString(KEY)
            return if (v.isNullOrEmpty()) SYSTEM_TAG else v
        }

    /** Whether the user left language on `"System (auto)"`. */
    val followsSystem: Boolean
        get() = tag == SYSTEM_TAG

    /** Override for app locale, or `null` to follow the device. */
    val locale: Locale?
        get() = if (followsSystem) null else localeFromTag(tag)

    /** Persist an override (`en`, `ja`, ...) or [SYSTEM_TAG] / `null` for device. */
    suspend fun setTag(value: String?) {
        val next = if (value.isNullOrEmpty()) SYSTEM_TAG else value
        if (next == tag) return
        val box = if (isBoxOpen(BOX_NAME)) {
            openBoxSafelyBlocking(BOX_NAME)
        } else {
            openBoxSafely(BOX_NAME)
        }
        box.put(KEY, next)
        _revision.value += 1
    }

    /** Native endonym for a stored tag, or `null` for system/unknown. */
    fun nativeNameFor(storedTag: String): String? =
        options.firstOrNull { (t, _) -> t == storedTag }?.second

    /** Parse a stored BCP-47-ish tag into a [Locale]. */
    fun localeFromTag(storedTag: String): Locale = when (storedTag) {
        "zh_CN", "zh-CN", "zh_Hans", "zh-Hans" -> Locale.forLanguageTag("zh")
        "zh_TW", "zh-TW", "zh_Hant", "zh-Hant" -> Locale.forLanguageTag("zh-TW")
        else -> {
            val parts = storedTag.split(Regex("[-_]"))
            if (parts.size >= 2 && parts[1].isNotEmpty()) {
                Locale(parts[0], parts[1])
            } else {
                Locale(parts.first())
            }
        }
    }

    /** Native name for whatever [resolveAppLocale] would pick for [device]. */
    fun nativeNameForDevice(device: Locale): String {
        val resolved = resolveAppLocale(device, deviceSupportedLocales)
        if (resolved.language == "zh" && resolved.country == "TW") {
            return nativeNameFor("zh_TW")!!
        }
        if (resolved.language == "zh") {
            return nativeNameFor("zh_CN")!!
        }
        return nativeNameFor(resolved.language) ?: "English"
    }
}

/**
 * Map a device (or requested) locale onto a catalog we ship.
 *
 * Chinese: `Hans` / CN / SG -> Simplified (`zh`); `Hant` / TW / HK / MO ->
 * Traditional (`zh_TW`). Anything else matches language code or English.
 */
fun resolveAppLocale(locale: Locale?, supported: Iterable<Locale>): Locale {
    if (locale == null) return Locale.forLanguageTag("en")
    if (locale.language == "zh") {
        val script = locale.script
        val country = locale.country
        val traditional = script == "Hant" ||
            country == "TW" ||
            country == "HK" ||
            country == "MO"
        return if (traditional) {
            Locale.forLanguageTag("zh-TW")
        } else {
            Locale.forLanguageTag("zh")
        }
    }
    for (s in supported) {
        if (s.language != locale.language) continue
        if (s.country.isEmpty() ||
            s.country == locale.country ||
            locale.country.isEmpty()
        ) {
            return s
        }
    }
    for (s in supported) {
        if (s.language == locale.language) return s
    }
    return Locale.forLanguageTag("en")
}
