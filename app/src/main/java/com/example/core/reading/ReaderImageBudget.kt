/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_image_budget.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Raises the reader's image cache ceiling for as long as a chapter is open, and
 * puts it back on the way out.
 *
 * The app-wide budget is sized for covers and posters. A manga page decodes at
 * full height when capped only on width, so one strip can run to tens of
 * megabytes. Lifting the ceiling only while reading avoids churn-evicting
 * pages mid-scroll while returning memory back to the OS on close.
 */
object ReaderImageBudget {
    /** Pluggable Android context provider wired at app init for RAM lookup. */
    @Volatile
    var appContextProvider: (() -> Context?)? = null

    /**
     * Pluggable image cache adapter (byte limit + object count limit), wired
     * to Coil's `MemoryCache` or a test double.
     */
    interface CacheCeilingAdapter {
        var maxSizeBytes: Long
        var maxCount: Int
    }

    private class DefaultCacheCeilingAdapter : CacheCeilingAdapter {
        override var maxSizeBytes: Long = 80L shl 20
        override var maxCount: Int = 300
    }

    @Volatile
    var cacheAdapter: CacheCeilingAdapter = DefaultCacheCeilingAdapter()

    /**
     * Target image cache budget in bytes while a chapter is open, by physical
     * device RAM in MiB. A 2GB phone is left at its default budget.
     */
    fun budgetFor(ramMb: Int): Long = when {
        ramMb >= 7000 -> 320L shl 20 // 8GB+
        ramMb >= 5500 -> 256L shl 20 // 6GB
        ramMb >= 3500 -> 192L shl 20 // 4GB
        ramMb >= 2500 -> 128L shl 20 // 3GB
        else -> 0L // 2GB or unknown — leave the app budget alone
    }

    private var savedBytes: Long? = null
    private var savedCount: Int? = null
    private var depth: Int = 0

    /** Cached across chapters: device physical RAM never changes while running. */
    @Volatile
    private var ramMb: Int? = null

    /** Test seam — lets a test drive [acquire] without an Android Context. */
    var debugRamMb: Int?
        get() = ramMb
        set(value) {
            ramMb = value
        }

    /** Test seam — resets ref-counting and cached RAM between test cases. */
    fun debugReset() {
        depth = 0
        savedBytes = null
        savedCount = null
        ramMb = null
    }

    /**
     * Call when a reader opens. Safe to nest — two readers (a chapter and the
     * next one pulled in) only raise it once.
     */
    suspend fun acquire() {
        depth++
        if (depth > 1 || savedBytes != null) return
        val ram = readRamMb()
        val want = budgetFor(ram)
        if (want == 0L) return
        val cache = cacheAdapter
        if (want <= cache.maxSizeBytes) return
        savedBytes = cache.maxSizeBytes
        savedCount = cache.maxCount
        cache.maxSizeBytes = want
        // Raise the count ceiling too, or a chapter of small pages hits 300
        // entries long before it hits the byte budget.
        cache.maxCount = 600
    }

    /**
     * Call when the reader closes. Restoring the ceiling evicts down to it so
     * decoded pages are handed back to the OS instead of staying pinned.
     */
    fun release() {
        if (depth > 0) depth--
        if (depth > 0) return
        val prevBytes = savedBytes ?: return
        val cache = cacheAdapter
        cache.maxSizeBytes = prevBytes
        cache.maxCount = savedCount ?: 300
        savedBytes = null
        savedCount = null
    }

    private suspend fun readRamMb(): Int {
        ramMb?.let { return it }
        val ctx = appContextProvider?.invoke()
        if (ctx == null) {
            ramMb = 0
            return 0
        }
        val measured = withContext(Dispatchers.Default) {
            try {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val info = ActivityManager.MemoryInfo()
                if (am != null) {
                    am.getMemoryInfo(info)
                    (info.totalMem / (1024L * 1024L)).toInt()
                } else {
                    0
                }
            } catch (_: Exception) {
                0
            }
        }
        ramMb = measured
        return measured
    }
}
