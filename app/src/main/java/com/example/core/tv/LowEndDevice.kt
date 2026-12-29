/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/low_end_device.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import java.io.File

/**
 * Whether this device is a low-end box (under 2 GB of RAM), where the
 * heavier screen effects (full-page blurs) cost more frames than they are
 * worth. Those TVs also tend to have the weakest graphics chips, so RAM is
 * used as the cheap, synchronous sign of both.
 */
object LowEndDevice {
    @Volatile
    private var cached: Boolean? = null

    @Volatile
    private var kb: Int? = null

    @Volatile
    private var kbRead: Boolean = false

    private val numberRegex = Regex("\\d+")

    /**
     * True on Android devices with less than 2 GB of RAM. Read once from
     * `/proc/meminfo`; false when unreadable.
     */
    val isLowEnd: Boolean
        get() = cached ?: _read().also { cached = it }

    private fun _read(): Boolean {
        val total = memTotalKb ?: return false
        return total < 2 * 1024 * 1024
    }

    /** `MemTotal` in kB on Android, null when unreadable. */
    val memTotalKb: Int?
        get() {
            if (kbRead) return kb
            synchronized(this) {
                if (kbRead) return kb
                kbRead = true
                kb = try {
                    File("/proc/meminfo").useLines { lines ->
                        val memLine = lines.firstOrNull { it.startsWith("MemTotal:") }
                        memLine?.let { numberRegex.find(it)?.value?.toIntOrNull() }
                    }
                } catch (_: Throwable) {
                    null
                }
                return kb
            }
        }
}
