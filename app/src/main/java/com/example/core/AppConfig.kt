/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/app_config.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.BuildConfig

/**
 * Global application constants mirroring `lib/core/app_config.dart`.
 */
object AppConfig {
    /** Product name displayed to users. */
    const val APP_NAME: String = "Zangetsu"

    /**
     * Running app version shown in Settings/About and sent as the Simkl
     * `app-version` header. Populated from [PackageManager] via [init].
     */
    @Volatile
    var appVersion: String = BuildConfig.VERSION_NAME.ifEmpty { "1.0.0" }

    /**
     * Build number behind [appVersion], kept separate for log reports.
     */
    @Volatile
    var appBuild: String = BuildConfig.VERSION_CODE.toString()

    /** Stable application id embedded in default provider-repo manifests. */
    const val APP_ID: String = "watch_app"

    /** Manifest schema version this app speaks. Repos below this are rejected. */
    const val MANIFEST_SCHEMA_VERSION: Int = 2

    /** Community Discord invite URL. */
    const val DISCORD_INVITE_URL: String = "https://discord.gg/hey6vz9kg6"

    /**
     * Diagnostic log & avatar-slot intake Worker base URL (no trailing slash).
     * Empty disables remote upload and falls back cleanly.
     */
    const val LOG_INTAKE_URL: String = "https://zangetsu-logs.log-intake.workers.dev"

    /** Public R2 manifest for rotating profile-picker backdrops. */
    const val PROFILE_PICKER_ARTWORK_MANIFEST_URL: String =
        "https://avatars.zangetsu.online/profile-picker/manifest.json"

    /** Developer announcements feed read on launch. */
    const val ANNOUNCEMENTS_URL: String =
        "https://raw.githubusercontent.com/Spyou/Zangetsu/main/announcements.json"

    /** TMDB v3 API key (configured via Secrets panel / `.env`, never hardcoded). */
    val tmdbApiKey: String
        get() = BuildConfig.TMDB_API_KEY
            .trim()
            .takeIf { it.isNotEmpty() && it != "MY_TMDB_API_KEY" }
            .orEmpty()

    /** Populates [appVersion] and [appBuild] from the installed Android package. */
    fun init(context: Context) {
        runCatching {
            val pm = context.applicationContext.packageManager
            val pkg = context.applicationContext.packageName
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            val version = info.versionName
            if (!version.isNullOrEmpty()) {
                appVersion = version
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            if (code > 0L) {
                appBuild = code.toString()
            }
        }
    }
}
