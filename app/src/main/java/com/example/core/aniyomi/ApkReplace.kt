/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/apk_replace.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import com.example.core.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Puts a freshly downloaded extension APK at [apkPath] and loads it. When any
 * step fails, restores the previous working APK (when [keepOld] is true) and
 * rethrows. Shared by the Aniyomi and Mihon installers.
 */
suspend fun <T> replaceApk(
    apkPath: String,
    keepOld: Boolean,
    download: suspend (savePath: String) -> Unit,
    load: suspend (apkPath: String) -> Unit,
    sources: suspend () -> List<T>,
): List<T> {
    val part = File("$apkPath.part")
    var old: File? = null
    try {
        download(part.path)
        val installed = File(apkPath)
        withContext(Dispatchers.IO) {
            if (installed.exists()) {
                if (keepOld) {
                    val backup = File("$apkPath.old")
                    if (backup.exists()) backup.delete()
                    if (installed.renameTo(backup)) {
                        old = backup
                    }
                } else {
                    installed.delete()
                }
            }
            if (!part.renameTo(installed)) {
                part.copyTo(installed, overwrite = true)
                part.delete()
            }
        }
        load(apkPath)
        val found = sources()
        if (found.isEmpty() && old != null) {
            throw IllegalStateException("the new version has no sources")
        }
        withContext(Dispatchers.IO) {
            runCatching { old?.delete() }
        }
        return found
    } catch (e: Throwable) {
        val backup = old
        if (backup != null) {
            try {
                withContext(Dispatchers.IO) {
                    val broken = File(apkPath)
                    if (broken.exists()) broken.delete()
                    if (!backup.renameTo(broken)) {
                        backup.copyTo(broken, overwrite = true)
                        backup.delete()
                    }
                }
                load(apkPath)
            } catch (restoreErr: Throwable) {
                if (restoreErr is CancellationException) throw restoreErr
                AppLogger.instance.log(
                    "[extensions] restoring $apkPath failed: $restoreErr",
                    level = "E",
                )
            }
        }
        throw e
    } finally {
        withContext(Dispatchers.IO) {
            runCatching {
                if (part.exists()) part.delete()
            }
        }
    }
}

/**
 * Runs one install per package at a time: concurrent calls share the same file
 * and every source in an extension exposes its own Update button.
 */
class ApkInstallQueue<T> {
    private val lock = Any()
    private val running = ConcurrentHashMap<String, CompletableDeferred<T>>()

    /**
     * With [share] = true, an install already in flight counts as this one.
     */
    suspend fun run(
        pkg: String,
        install: suspend () -> T,
        share: Boolean,
    ): T {
        while (true) {
            var existing: CompletableDeferred<T>? = null
            var mine: CompletableDeferred<T>? = null
            synchronized(lock) {
                val active = running[pkg]
                if (active != null) {
                    existing = active
                } else {
                    val d = CompletableDeferred<T>()
                    running[pkg] = d
                    mine = d
                }
            }
            if (existing != null) {
                val done = existing!!.await()
                if (share) return done
                continue
            }
            val owned = mine!!
            return try {
                val result = install()
                owned.complete(result)
                result
            } catch (e: Throwable) {
                owned.completeExceptionally(e)
                throw e
            } finally {
                synchronized(lock) {
                    if (running[pkg] === owned) {
                        running.remove(pkg)
                    }
                }
            }
        }
    }
}
