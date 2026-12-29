/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/logging/crash_reports.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.logging

import com.example.BuildConfig

/**
 * Pluggable backend matching the Firebase Crashlytics surface used by
 * `lib/core/logging/crash_reports.dart`. Keeps reporting safe even when
 * Crashlytics is absent from dependencies or uninitialized at boot.
 */
interface CrashReporterBackend {
    suspend fun setCollectionEnabled(enabled: Boolean)
    fun recordError(message: String, stackTrace: String?, fatal: Boolean)
    fun log(message: String)
    fun setCustomKey(key: String, value: String)
}

/**
 * Exact Kotlin port of `CrashReports` from
 * `lib/core/logging/crash_reports.dart`.
 *
 * Crash reporting, behind one switch. Every call is safe to make before (or
 * without) Firebase: a build with no Crashlytics backend, a device with no Play
 * Services, or a debug run all leave [enabled] false and every method becomes
 * a no-op. Nothing here may ever be the reason the app fails to start.
 *
 * Pairs with [AppLogger] rather than replacing it: this says WHAT crashed,
 * the log says what the app was doing beforehand.
 */
object CrashReports {
    @Volatile
    private var on: Boolean = false

    /** Optional Crashlytics backend wired when Firebase Crashlytics is enabled. */
    @Volatile
    var backend: CrashReporterBackend? = null

    /** Override for tests to exercise release-only collection paths. */
    @Volatile
    var isDebugBuild: Boolean = BuildConfig.DEBUG

    /**
     * True once reporting is live. Read by tests and by anything that wants to
     * avoid building a report nobody will send.
     */
    val enabled: Boolean
        get() = on

    /**
     * Turns reporting on. Call after Firebase initializes.
     *
     * Off in debug: crashes while developing are already on logcat, and
     * filling the dashboard with them buries real ones from users.
     */
    suspend fun enable() {
        if (isDebugBuild) return
        val target = backend ?: run {
            on = false
            return
        }
        on = try {
            target.setCollectionEnabled(true)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Stops reporting — for an opt-out, should one ever be added. */
    suspend fun disable() {
        on = false
        try {
            backend?.setCollectionEnabled(false)
        } catch (_: Throwable) {
            // nothing to turn off
        }
    }

    /**
     * Records [error]. [fatal] marks the ones that ended the app, which is
     * what the crash-free-users figure counts.
     *
     * Redacts via [AppLogger.redact] so query-string tokens never leak to a
     * third-party dashboard.
     */
    fun record(error: Any, stack: String? = (error as? Throwable)?.stackTraceToString(), fatal: Boolean = false) {
        if (!on) return
        try {
            backend?.recordError(
                message = AppLogger.redact(error.toString()),
                stackTrace = stack?.let { AppLogger.redact(it) },
                fatal = fatal,
            )
        } catch (_: Throwable) {
            // reporting a crash must never cause one
        }
    }

    /**
     * A short label for what the app was doing, attached to whatever crashes
     * next. Crashlytics keeps the last 64; it is a breadcrumb trail, not a log.
     */
    fun note(message: String) {
        if (!on) return
        try {
            backend?.log(AppLogger.redact(message))
        } catch (_: Throwable) {
            // best effort
        }
    }

    /**
     * Context that makes an issue list readable at a glance — which mode,
     * which source, how many are installed. Keys are capped at 64 by
     * Crashlytics, so use few and keep them stable.
     *
     * Never pass an account, email, or user ID.
     */
    fun setKey(key: String, value: Any) {
        if (!on) return
        try {
            backend?.setCustomKey(key, AppLogger.redact(value.toString()))
        } catch (_: Throwable) {
            // best effort
        }
    }
}
