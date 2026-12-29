/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/search_quality.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Exact Kotlin port of `qualityBadgeLabel` from `lib/core/models/search_quality.dart`.
 *
 * Poster badge text for a CloudStream `SearchQuality`. Maps the sixteen known
 * enum names; unrecognized strings pass through uppercased rather than dropped.
 */
fun qualityBadgeLabel(raw: String?): String? {
    val v = raw?.trim()
    if (v.isNullOrEmpty()) return null
    return when (v) {
        "Cam" -> "CAM"
        "CamRip" -> "CAM"
        "HdCam" -> "HD CAM"
        "Telesync" -> "TS"
        "WorkPrint" -> "WP"
        "Telecine" -> "TC"
        "HQ" -> "HQ"
        "HD" -> "HD"
        "HDR" -> "HDR"
        "BlueRay" -> "BLURAY"
        "DVD" -> "DVD"
        "SD" -> "SD"
        "FourK" -> "4K"
        "UHD" -> "4K"
        "SDR" -> "SDR"
        "WebRip" -> "WEB"
        else -> v.uppercase()
    }
}

/**
 * Exact Kotlin port of `dubBadgeLabel` from `lib/core/models/search_quality.dart`.
 *
 * Poster badge text for a CloudStream anime listing's `DubStatus` list.
 * Ignores `None` — returns `"SUB DUB"`, `"DUB"`, `"SUB"`, or `null`.
 */
fun dubBadgeLabel(raw: List<String>?): String? {
    if (raw.isNullOrEmpty()) return null
    val sub = raw.contains("Subbed")
    val dub = raw.contains("Dubbed")
    return when {
        sub && dub -> "SUB DUB"
        dub -> "DUB"
        sub -> "SUB"
        else -> null
    }
}
