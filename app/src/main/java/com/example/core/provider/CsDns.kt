/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cs_dns.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.content.Context

/**
 * Opt-in in-app DNS-over-HTTPS for CloudStream (`.cs3`) sources. Routes the
 * CS OkHttp client's lookups through the chosen provider (bypasses ISP DNS
 * blocking). [OFF] = no change (default).
 */
object CsDns {
    const val CHANNEL = "zangetsu/cloudstream"
    private const val PREFS_NAME = "zangetsu_cs_dns"
    private const val KEY_CHOICE = "dns_choice"

    const val OFF = 0
    const val CLOUDFLARE = 1
    const val GOOGLE = 2
    const val ADGUARD = 3
    const val QUAD9 = 4

    /** Display labels, in menu order. */
    val labels: Map<Int, String> = linkedMapOf(
        OFF to "Off",
        CLOUDFLARE to "Cloudflare",
        GOOGLE to "Google",
        ADGUARD to "AdGuard",
        QUAD9 to "Quad9",
    )

    fun labelFor(choice: Int): String = labels[choice] ?: "Off"

    /**
     * Optional native CloudStream host hooks (`getDns` / `setDns`). When not
     * attached yet, falls back to persisted [SharedPreferences] initialized via [init].
     */
    var getHandler: (suspend () -> Int)? = null
    var setHandler: (suspend (Int) -> Unit)? = null

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** The provider currently applied natively (persisted across launches). */
    suspend fun get(): Int {
        val native = getHandler
        if (native != null) {
            return try {
                native()
            } catch (_: Throwable) {
                OFF
            }
        }
        val ctx = appContext ?: return OFF
        return try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_CHOICE, OFF)
        } catch (_: Throwable) {
            OFF
        }
    }

    /** Select a provider; applied immediately + persisted. Best-effort. */
    suspend fun set(choice: Int) {
        try {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putInt(KEY_CHOICE, choice)
                ?.apply()
        } catch (_: Throwable) {
        }
        try {
            setHandler?.invoke(choice)
        } catch (_: Throwable) {
        }
    }
}
