/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/app_font_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One font the UI can be drawn in.
 *
 * Only families that carry REAL weights are offered. A single-weight file
 * makes bold text smear, and every heading in the app is w600 or heavier —
 * Poppins and Lato are both bundled in assets/fonts and both look wrong under
 * that, so they are deliberately excluded here.
 */
data class AppFont(
    val family: String,
    val label: String,
    /** Bundled in the APK. Everything else is fetched on first pick. */
    val bundled: Boolean = false,
)

/**
 * Exact Kotlin port of `lib/core/theme/app_font_prefs.dart`.
 *
 * The UI font and the small preference store behind it.
 * Replaces Flutter's `Hive` box with Android `SharedPreferences` and
 * `ValueNotifier<int>` with `StateFlow<Int>`.
 *
 * Cross-file wiring hooks (to be connected when their respective files migrate):
 * - [fontEnsureHandler]: wired to `SubtitleFontService.ensure(family)` from
 *   `lib/features/player/subtitle_font_service.dart`.
 * - [onFamilyApplied]: wired to `AppText.fontFamily` from
 *   `lib/core/theme/app_text.dart` (File 3/6 of this folder).
 */
object AppFontPrefs {
    const val BOX_NAME: String = "app_font_prefs"
    private const val KEY_FAMILY: String = "family"

    /**
     * The device's default font. Not a real family: `AppText` maps it to a
     * null/default fontFamily and it must never be downloaded.
     */
    const val SYSTEM_FAMILY: String = "System"

    /** What a fresh install uses (mirrors `AppText.defaultFontFamily`). */
    const val DEFAULT_FONT_FAMILY: String = SYSTEM_FAMILY

    private val _revision = MutableStateFlow(0)

    /** Bumped on change so the app and Compose UI can recompose. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** System leads the picker and needs no download — see [isSystem]. */
    val fonts: List<AppFont> = listOf(
        AppFont(family = "System", label = "System"),
        AppFont(family = "Nunito", label = "Nunito", bundled = true),
        AppFont(family = "Inter", label = "Inter", bundled = true),
        AppFont(family = "Noto Sans", label = "Noto Sans", bundled = true),
        AppFont(family = "Rubik", label = "Rubik"),
        AppFont(family = "Open Sans", label = "Open Sans"),
        AppFont(family = "Source Sans 3", label = "Source Sans 3"),
        AppFont(family = "Montserrat", label = "Montserrat"),
        AppFont(family = "Roboto", label = "Roboto"),
    )

    private var prefs: SharedPreferences? = null

    /**
     * Optional font download/registration handler.
     * Will be attached to `SubtitleFontService.instance::ensure` when
     * `lib/features/player/` is migrated.
     */
    var fontEnsureHandler: (suspend (String) -> Boolean)? = null

    /**
     * Listener invoked whenever the effective font family changes.
     * Wired directly to [AppText.fontFamily].
     */
    var onFamilyApplied: ((String) -> Unit)? = { AppText.fontFamily = it }

    fun isSystem(family: String): Boolean = family == SYSTEM_FAMILY

    fun isBundled(family: String): Boolean =
        fonts.any { it.family == family && it.bundled }

    /**
     * Fetch + register [family] if it isn't already usable.
     * Returns `false` if the download failed — the caller must NOT save it.
     */
    suspend fun ensure(family: String): Boolean {
        if (isSystem(family) || isBundled(family)) return true
        val handler = fontEnsureHandler ?: return false
        return handler(family)
    }

    /**
     * Opens preferences and applies the saved font BEFORE the first frame,
     * so the app never paints one font and then swaps.
     */
    suspend fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(
                BOX_NAME,
                Context.MODE_PRIVATE,
            )
        }
        val saved = family
        if (!isBundled(saved) && !isSystem(saved)) {
            val ok = ensure(saved)
            if (!ok) {
                onFamilyApplied?.invoke(DEFAULT_FONT_FAMILY)
                return
            }
        }
        onFamilyApplied?.invoke(saved)
    }

    /**
     * The saved family, or [DEFAULT_FONT_FAMILY] when unset — or when what was
     * saved is no longer offered in [fonts].
     */
    val family: String
        get() {
            val saved = prefs?.getString(KEY_FAMILY, null) ?: return DEFAULT_FONT_FAMILY
            val known = fonts.any { it.family == saved }
            return if (known) saved else DEFAULT_FONT_FAMILY
        }

    /** Persist a new font family, apply it, and notify observers. */
    fun setFamily(family: String) {
        val store = prefs ?: return
        store.edit().putString(KEY_FAMILY, family).apply()
        onFamilyApplied?.invoke(AppFontPrefs.family)
        _revision.value += 1
    }

    /** The label for what is set, for the settings row's trailing value. */
    val label: String
        get() = fonts.firstOrNull { it.family == family }?.label ?: fonts.first().label
}
