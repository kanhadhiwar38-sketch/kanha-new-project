/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/copy_playback_link.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

fun copyPlaybackLink(context: Context, url: String) {
    if (url.isEmpty()) return
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            showAppToast(context, "Could not copy link")
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("Playback link", url))
        showAppToast(context, "Link copied")
    } catch (_: Throwable) {
        showAppToast(context, "Could not copy link")
    }
}
