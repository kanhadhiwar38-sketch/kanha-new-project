/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/theme_controller.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Exact Kotlin port of `lib/core/theme/theme_controller.dart`.
 *
 * Applies device appearance defaults and the active profile's optional
 * overrides, then bumps [revision] so Compose UI and route observers rebuild.
 * Untouched profiles inherit the existing device settings.
 */
object ThemeController {
    const val BOX_NAME: String = "theme_prefs"
    private const val KEY_ACCENT: String = "accent"
    private const val KEY_AMOLED: String = "amoled"
    private const val KEY_MATERIAL_YOU: String = "materialYou"
    private const val KEY_ADAPTIVE_COLOUR: String = "adaptiveColour"
    private const val KEY_TITLE_LOGO: String = "titleLogo"
    private const val KEY_BG_COLOUR: String = "backgroundColour"

    /** Near-black palette used when AMOLED is on (bg + card surfaces). */
    val amoledBg: Color = Color(0xFF000000)
    val amoledSurface: Color = Color(0xFF0D0D11)
    val amoledSurface2: Color = Color(0xFF17171C)

    /**
     * Ceiling for a custom background's HSV value (#6B). The app draws white
     * text on it, so anything lighter would drop body text below 4.5:1.
     */
    const val MAX_BACKGROUND_VALUE: Float = 0.42f

    private val _revision = MutableStateFlow(0)

    /** Bumped whenever theme state changes so root app and shell recompose. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Selectable accents. First entry is the default coral. */
    val accentPresets: List<Pair<String, Color>> = listOf(
        "Coral" to AppColors.defaultAccent,
        "Blue" to Color(0xFF4D8DFF),
        "Violet" to Color(0xFF9B6DFF),
        "Emerald" to Color(0xFF32D583),
        "Amber" to Color(0xFFFFB020),
        "Rose" to Color(0xFFFF5FA2),
        "Cyan" to Color(0xFF3DD6D0),
        "Crimson" to Color(0xFFF04438),
    )

    private data class DynamicPalette(
        val accent: Color,
        val bg: Color,
        val surface: Color,
        val surface2: Color,
    )

    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    private var dynamicPalette: DynamicPalette? = null
    private var profileAccent: Color? = null
    private var profileMaterialYou: Boolean? = null
    private var profileAmoled: Boolean? = null
    private var supportedCache: Boolean? = null

    /**
     * Whether this device can theme from the wallpaper (Android 12+ Material You).
     * First call probes; subsequent calls return the cached result.
     */
    fun supported(context: Context? = appContext): Boolean {
        supportedCache?.let { return it }
        val result = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context == null) {
            false
        } else {
            runCatching {
                dynamicDarkColorScheme(context.applicationContext)
                true
            }.getOrDefault(false)
        }
        supportedCache = result
        return result
    }

    /**
     * Whether the user asked for wallpaper colours. Off by default, so an
     * untouched install looks exactly as upstream ships.
     */
    val materialYou: Boolean
        get() = supportedCache != false &&
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) &&
            (profileMaterialYou ?: (prefs?.getBoolean(KEY_MATERIAL_YOU, false) ?: false))

    /** Persist + apply the device-wide Material You fallback. */
    fun setMaterialYou(on: Boolean) {
        prefs?.edit()?.putBoolean(KEY_MATERIAL_YOU, on)?.apply()
        loadPalette()
        applyColors()
        bumpRevision()
    }

    /**
     * Re-read the wallpaper palette. Called at startup and whenever the app
     * comes back to the foreground, so wallpaper changes are picked up.
     */
    fun refresh() {
        if (!materialYou) return
        val before = dynamicPalette?.accent
        loadPalette()
        if (dynamicPalette?.accent == before) return
        applyColors()
        bumpRevision()
    }

    private fun loadPalette() {
        val ctx = appContext
        if (!materialYou || ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            dynamicPalette = null
            return
        }
        dynamicPalette = runCatching {
            val scheme = dynamicDarkColorScheme(ctx)
            // Material 3 dark scheme role tones matching upstream:
            //   primary -> accent (tone 80)
            //   surface -> bg (tone 6)
            //   surfaceContainerLow -> surface (tone 10)
            //   surfaceContainerHigh -> surface2 (tone 17)
            DynamicPalette(
                accent = scheme.primary,
                bg = scheme.surface,
                surface = scheme.surfaceContainerLow,
                surface2 = scheme.surfaceContainerHigh,
            )
        }.getOrNull()
    }

    /**
     * Single place that decides the four mutable colours so the accent picker,
     * AMOLED, custom background, and Material You cannot fight each other.
     *
     * Precedence for surfaces: AMOLED -> Material You -> Custom BG -> default.
     */
    private fun applyColors() {
        val d = if (materialYou) dynamicPalette else null
        AppColors.accent = d?.accent ?: profileAccent ?: accent
        when {
            amoled -> {
                AppColors.bg = amoledBg
                AppColors.surface = amoledSurface
                AppColors.surface2 = amoledSurface2
            }
            d != null -> {
                AppColors.bg = d.bg
                AppColors.surface = d.surface
                AppColors.surface2 = d.surface2
            }
            else -> {
                val custom = backgroundColour
                AppColors.bg = if (custom == null) AppColors.defaultBg else darkened(custom)
                AppColors.surface = AppColors.defaultSurface
                AppColors.surface2 = AppColors.defaultSurface2
            }
        }
    }

    /**
     * The picked app background, or `null` while the stock background is in use.
     * Device-wide, like [adaptiveColour].
     */
    val backgroundColour: Color?
        get() {
            val store = prefs ?: return null
            if (!store.contains(KEY_BG_COLOUR)) return null
            return Color(store.getInt(KEY_BG_COLOUR, AppColors.defaultBg.toArgb()))
        }

    /**
     * Persist a custom app background and rebuild listeners. Home and Detail
     * keep the adaptive poster tint when enabled; other screens use this colour.
     */
    fun setBackgroundColour(colour: Color?) {
        val editor = prefs?.edit() ?: return
        if (colour == null) {
            editor.remove(KEY_BG_COLOUR)
        } else {
            editor.putInt(KEY_BG_COLOUR, colour.toArgb())
        }
        editor.apply()
        applyColors()
        bumpRevision()
    }

    /**
     * Clamps a pick to a dark tone, keeping its hue, saturation, and alpha.
     * Only the HSV value changes so a vivid red still reads as a background red.
     */
    fun darkened(colour: Color): Color {
        val argb = colour.toArgb()
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        if (hsv[2] <= MAX_BACKGROUND_VALUE) return colour
        hsv[2] = MAX_BACKGROUND_VALUE
        val alpha = AndroidColor.alpha(argb)
        return Color(AndroidColor.HSVToColor(alpha, hsv))
    }

    /**
     * Opens preferences and applies the saved accent + AMOLED + Material You
     * choice. Call once during bootstrap BEFORE the first frame.
     */
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (prefs == null) {
            prefs = app.getSharedPreferences(BOX_NAME, Context.MODE_PRIVATE)
        }
        supported(app)
        loadPalette()
        applyColors()
    }

    /** Whether the pure-black (AMOLED) background is on. Off by default. */
    val amoled: Boolean
        get() = profileAmoled ?: (prefs?.getBoolean(KEY_AMOLED, false) ?: false)

    /** Persist + apply the device-wide AMOLED fallback. */
    fun setAmoled(on: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AMOLED, on)?.apply()
        applyColors()
        bumpRevision()
    }

    /**
     * Whether the poster-tinted background (Home + Detail) is on.
     * Off by default. Device-wide, not per-profile.
     */
    val adaptiveColour: Boolean
        get() = prefs?.getBoolean(KEY_ADAPTIVE_COLOUR, false) ?: false

    /** Persist the poster-tint toggle and rebuild listeners. */
    fun setAdaptiveColour(on: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ADAPTIVE_COLOUR, on)?.apply()
        bumpRevision()
    }

    /**
     * Whether the Detail screen shows the official TMDB title logo instead of
     * plain text. On by default. Device-wide, like [adaptiveColour].
     */
    val titleLogo: Boolean
        get() = prefs?.getBoolean(KEY_TITLE_LOGO, true) ?: true

    /** Persist the title-logo toggle and rebuild listeners. */
    fun setTitleLogo(on: Boolean) {
        prefs?.edit()?.putBoolean(KEY_TITLE_LOGO, on)?.apply()
        bumpRevision()
    }

    /** The active profile's accent, or the saved device fallback. */
    val accent: Color
        get() {
            profileAccent?.let { return it }
            val store = prefs ?: return AppColors.defaultAccent
            if (!store.contains(KEY_ACCENT)) return AppColors.defaultAccent
            return Color(store.getInt(KEY_ACCENT, AppColors.defaultAccent.toArgb()))
        }

    /**
     * Human label for the current accent, e.g. "Default" (coral) or "Blue".
     * Reports the EFFECTIVE source, not the stored one.
     */
    val accentLabel: String
        get() {
            if (materialYou && dynamicPalette != null) return "Wallpaper"
            val cur = accent.toArgb()
            if (cur == AppColors.defaultAccent.toArgb()) return "Default"
            for ((name, color) in accentPresets) {
                if (color.toArgb() == cur) return name
            }
            return "Custom"
        }

    /** Whether [color] is the default coral. */
    fun isDefault(color: Color): Boolean =
        color.toArgb() == AppColors.defaultAccent.toArgb()

    /** Persist + apply a new device-wide accent fallback. */
    fun setAccent(color: Color) {
        prefs?.edit()?.putInt(KEY_ACCENT, color.toArgb())?.apply()
        applyColors()
        bumpRevision()
    }

    /**
     * Applies the active profile's optional overrides over the existing app
     * defaults. `null` keeps the prior device-wide value for older profiles.
     */
    fun applyProfileTheme(
        accentColor: Long?,
        materialYou: Boolean?,
        amoled: Boolean?,
    ) {
        val wasMaterialYou = ThemeController.materialYou
        profileAccent = if (accentColor == null || accentColor < 0L || accentColor > 0xFFFFFFFFL) {
            null
        } else {
            Color(accentColor.toInt())
        }
        profileMaterialYou = materialYou
        profileAmoled = amoled
        val useMaterialYou = ThemeController.materialYou
        if (useMaterialYou && (!wasMaterialYou || dynamicPalette == null)) {
            loadPalette()
        } else if (!useMaterialYou) {
            dynamicPalette = null
        }
        applyColors()
        bumpRevision()
    }

    private fun bumpRevision() {
        _revision.value += 1
    }
}
