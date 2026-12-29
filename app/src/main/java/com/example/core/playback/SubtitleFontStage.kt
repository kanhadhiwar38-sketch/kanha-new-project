/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/subtitle_font_stage.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.content.Context
import com.example.core.platform.AppPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Hooks for sibling playback files not yet migrated (`tv_track_helpers.dart`
 * and `playback_prefs.dart`). Wired directly as those files land.
 */
object SubtitleFontStageHooks {
    @Volatile
    var subtitleFontAsset: (String) -> String? = { com.example.core.playback.subtitleFontAsset(it) }

    @Volatile
    var subtitleFontFileName: (String) -> String? =
        { com.example.core.playback.subtitleFontFileName(it) }

    @Volatile
    var customSubtitleFonts: () -> Map<String, String> = { emptyMap() }
}

/**
 * Copies / locates a subtitle font under `<filesDir>/sub_fonts/` so native
 * TV players can `Typeface.createFromFile` it.
 *
 * Callers must download on-demand families first. Bundled APK fonts (Inter,
 * Noto Sans) are copied from Android assets here. Returns `null` for Default
 * (`""`) or when the file is missing.
 */
suspend fun stageSubtitleFont(
    context: Context,
    family: String,
): String? = withContext(Dispatchers.IO) {
    if (family.isEmpty()) return@withContext null
    val dir = AppPaths.writableAppSubdir(context, "sub_fonts")
    val asset = SubtitleFontStageHooks.subtitleFontAsset(family)
    if (asset != null) {
        return@withContext try {
            val fileName = asset.substringAfterLast('/')
            val out = File(dir, fileName)
            if (!out.exists()) {
                context.assets.open(asset).use { input ->
                    FileOutputStream(out).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
            }
            out.absolutePath
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    // Custom user-added fonts are checked first because subtitleFontFileName
    // only knows the built-in families.
    val custom = SubtitleFontStageHooks.customSubtitleFonts()[family]
    val fname = custom ?: SubtitleFontStageHooks.subtitleFontFileName(family)
        ?: return@withContext null
    val file = File(dir, fname)
    if (file.exists()) file.absolutePath else null
}
