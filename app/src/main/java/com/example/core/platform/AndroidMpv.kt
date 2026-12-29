/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/platform/android_mpv.dart &
 * android/app/src/main/kotlin/com/spyou/watch_app/MainActivity.kt (mpvLibraryPath)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.platform

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Resolves `libmpv.so` from Android's installed, ABI-specific native directory.
 *
 * Loading by basename can fail on older TVs even when the APK contains the
 * library. Using [Context.getApplicationInfo]'s extracted `nativeLibraryDir`
 * ensures loader errors retain the actual missing dependency rather than
 * reporting that `libmpv.so` is absent.
 */
object AndroidMpv {
    private const val LIB_NAME = "libmpv.so"

    /**
     * Returns the absolute path to the extracted `libmpv.so` library.
     *
     * @throws IllegalStateException if the file is missing or path validation fails.
     */
    fun resolveAndroidMpvLibrary(context: Context): String {
        val library = File(context.applicationInfo.nativeLibraryDir, LIB_NAME)
        if (!library.isFile) {
            throw IllegalStateException(
                "libmpv.so missing from ${library.parent}; ABIs=${Build.SUPPORTED_ABIS.joinToString()}",
            )
        }
        val path = library.absolutePath
        if (!path.startsWith("/") || !path.endsWith("/$LIB_NAME")) {
            throw IllegalStateException(
                "Android returned an invalid libmpv library path: $path",
            )
        }
        return path
    }
}
