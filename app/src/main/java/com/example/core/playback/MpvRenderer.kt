/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/mpv_renderer.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.example.core.logging.AppLogger
import java.util.Locale

/**
 * Hooks for `PlaybackPrefs` until `lib/core/playback/playback_prefs.dart` lands.
 */
object MpvRendererHooks {
    @Volatile
    var videoOutput: () -> String = { "auto" }

    @Volatile
    var videoShaderStyle: () -> String = { "off" }
}

/**
 * Which mpv video renderer to draw with: `gpu-next` (best picture, heavy) or
 * `gpu` (OpenGL, light). Pure so every case can be tested.
 *
 * Only Android ever gets `gpu`; an explicit choice in Settings wins. On Auto,
 * weak phones draw with `gpu`, unless Anime4K is on (its shaders need `gpu-next`).
 */
fun pickMpvRenderer(
    choice: String,
    shaderStyle: String,
    isAndroid: Boolean = true,
    weakDevice: Boolean,
): String {
    if (!isAndroid) return "gpu-next"
    if (choice == "gpu") return "gpu"
    if (choice == "gpu-next") return "gpu-next"
    if (shaderStyle != "off") return "gpu-next"
    return if (weakDevice) "gpu" else "gpu-next"
}

/**
 * A phone too weak for `gpu-next`: Android's own low-RAM flag, ~4 GB RAM or
 * less, or a MediaTek Helio P/G chip (`mt67xx`) whose small Mali GPU struggles.
 */
fun isWeakForGpuNext(
    lowRamFlag: Boolean,
    ramMb: Int,
    hardware: String,
): Boolean {
    if (lowRamFlag) return true
    if (ramMb in 1..4300) return true
    return hardware.lowercase(Locale.ROOT).startsWith("mt67")
}

@Volatile
private var cachedWeak: Boolean? = null

/**
 * The renderer for a new mpv player. Reads Settings choice and, on Auto, inspects
 * the Android device once (then caches it). Logs the pick for bug reports.
 */
fun mpvRenderer(context: Context? = null): String {
    var info = ""
    if (cachedWeak == null && context != null) {
        try {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mem = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mem)
                val ramMb = (mem.totalMem / (1024L * 1024L)).toInt()
                val lowRam = am.isLowRamDevice
                val hw = Build.HARDWARE.orEmpty()
                cachedWeak = isWeakForGpuNext(
                    lowRamFlag = lowRam,
                    ramMb = ramMb,
                    hardware = hw,
                )
                info = " ram=${ramMb}MB lowRam=$lowRam hw=$hw"
            } else {
                cachedWeak = false
            }
        } catch (_: Throwable) {
            // No answer: keep the picture-first renderer rather than guess weak.
            cachedWeak = false
        }
    }
    val choice = MpvRendererHooks.videoOutput()
    val shader = MpvRendererHooks.videoShaderStyle()
    val weak = cachedWeak ?: false
    val vo = pickMpvRenderer(
        choice = choice,
        shaderStyle = shader,
        isAndroid = true,
        weakDevice = weak,
    )
    AppLogger.instance.log("[mpv] renderer=$vo (setting=$choice weak=$weak$info)")
    return vo
}

/** Reset cached device detection (for tests). */
fun resetMpvRendererCacheForTest() {
    cachedWeak = null
}
