/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/app_icon/app_icon_service.dart &
 * android/app/src/main/kotlin/com/spyou/watch_app/MainActivity.kt (zangetsu/app_icon)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.app_icon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking

/** One selectable home-screen icon. */
data class AppIconOption(
    /** Matches the key in [AppIconService.iconAliases]. Persisted — never rename. */
    val id: String,
    val label: String,
    /** Preview asset path shown in Settings. */
    val asset: String,
)

/**
 * Exact Kotlin port of `AppIconService` from
 * `lib/core/app_icon/app_icon_service.dart`, with the native Android
 * `PackageManager` alias-switching logic from upstream `MainActivity.kt`
 * integrated directly (no Flutter MethodChannel).
 */
class AppIconService(
    private val context: Context? = null,
    private val iconAliases: Map<String, String> = defaultIconAliases,
) {
    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    val supported: Boolean
        get() = isSupported()

    /**
     * The selected icon id. Falls back to [DEFAULT_ID] for anything unknown, so
     * a build that drops an option can't leave the UI with no selection.
     */
    val selectedId: String
        get() {
            val v = box?.getString(KEY)
            return if (v != null && options.any { it.id == v }) v else DEFAULT_ID
        }

    /**
     * Applies [id] and remembers it.
     *
     * Preference is written BEFORE the `PackageManager` call so the user's
     * intent survives even if Android kills the process while disabling the
     * active launcher component. Target alias is enabled FIRST, then others
     * are disabled, so the app is never left without a launcher icon.
     */
    fun select(id: String): Boolean {
        if (!supported) return false
        if (options.none { it.id == id }) return false
        box?.put(KEY, id)
        val ctx = context?.applicationContext ?: return false
        val target = iconAliases[id] ?: return false
        return try {
            applyIconAlias(ctx, target, id)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to switch icon alias to $id: ${e.message}")
            false
        }
    }

    /**
     * The alias actually enabled right now, straight from `PackageManager`.
     * Returns `null` when it can't be read.
     */
    fun nativeCurrent(): String? {
        if (!supported) return null
        val ctx = context?.applicationContext ?: return null
        return try {
            val pm = ctx.packageManager
            for ((id, cls) in iconAliases) {
                val state = pm.getComponentEnabledSetting(ComponentName(ctx, cls))
                if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return id
            }
            DEFAULT_ID
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * [selectedId], corrected against what `PackageManager` actually has
     * enabled, and the stored pref rewritten to match.
     */
    fun reconciledId(): String {
        val actual = nativeCurrent()
        if (actual == null || options.none { it.id == actual }) {
            return selectedId
        }
        if (box?.getString(KEY) != actual) {
            box?.put(KEY, actual)
        }
        return actual
    }

    /**
     * Resolves rare duplicate launcher icons after an app update by keeping
     * whichever live alias launched the current task.
     */
    fun reconcileDuplicateAliasesAfterUpdate(launchedComponentClassName: String?) {
        val ctx = context?.applicationContext ?: return
        if (launchedComponentClassName == null) return
        try {
            val pm = ctx.packageManager
            val live = iconAliases.filter { (id, cls) ->
                when (pm.getComponentEnabledSetting(ComponentName(ctx, cls))) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> id == DEFAULT_ID
                    else -> false
                }
            }
            if (live.size < 2) return
            val keep = live.entries.firstOrNull { it.value == launchedComponentClassName } ?: return
            Log.i(TAG, "Two launcher icons after update; keeping ${keep.key}")
            applyIconAlias(ctx, keep.value, keep.key)
        } catch (e: Throwable) {
            Log.w(TAG, "Duplicate icon reconciliation failed: ${e.message}")
        }
    }

    private fun applyIconAlias(ctx: Context, targetClass: String, targetId: String) {
        val pm = ctx.packageManager
        // Enable target first so the app is never left without a launcher entry.
        pm.setComponentEnabledSetting(
            ComponentName(ctx, targetClass),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        for ((otherId, cls) in iconAliases) {
            if (otherId == targetId) continue
            pm.setComponentEnabledSetting(
                ComponentName(ctx, cls),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    companion object {
        private const val TAG = "AppIconService"
        const val CHANNEL_NAME = "zangetsu/app_icon"
        const val BOX_NAME = "app_prefs"
        private const val KEY = "appIconId"

        /**
         * The icon a fresh install shows — matches upstream `MANIFEST_ICON` and
         * `AppIconService.defaultId`. The older Z-and-katana icon stays `'default'`
         * because that id is persisted.
         */
        const val DEFAULT_ID = "crescent"

        /** Default component-alias names (configured in `AndroidManifest.xml` during icon-alias pass). */
        val defaultIconAliases: Map<String, String> = linkedMapOf(
            "crescent" to "com.example.MainActivityIconCrescent",
            "default" to "com.example.MainActivityIconDefault",
            "classic" to "com.example.MainActivityIconClassic",
        )

        /** `[DEFAULT_ID]` first — picker leads with what a fresh install wears. */
        val options: List<AppIconOption> = listOf(
            AppIconOption(
                id = "crescent",
                label = "Zangetsu",
                asset = "assets/icon/preview_crescent.png",
            ),
            AppIconOption(
                id = "default",
                label = "Katana",
                asset = "assets/icon/preview_default.png",
            ),
            AppIconOption(
                id = "classic",
                label = "Classic",
                asset = "assets/icon/preview_classic.png",
            ),
        )

        /** Swappable for tests mirroring `AppIconService.isSupported`. */
        var isSupported: () -> Boolean = { true }

        fun resetSupportedForTest() {
            isSupported = { true }
        }
    }
}
