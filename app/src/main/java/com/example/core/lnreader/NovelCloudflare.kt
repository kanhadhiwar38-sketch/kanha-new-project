/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/novel_cloudflare.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

/**
 * In-memory latch remembering when a novel source's last fetch hit a Cloudflare
 * challenge, so UI can offer the interactive solve WebView.
 */
object NovelCloudflare {
    @Volatile
    var pendingUrl: String? = null
        private set

    fun needsSolve(url: String) {
        pendingUrl = url
    }

    fun clear() {
        pendingUrl = null
    }
}
