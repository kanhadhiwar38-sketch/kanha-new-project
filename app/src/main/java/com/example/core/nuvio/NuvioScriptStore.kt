/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/nuvio/nuvio_script_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import android.content.Context
import com.example.core.platform.AppPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class NuvioScriptStore(
    private val directoryProvider: suspend () -> File = { defaultDirectory() },
) {
    private suspend fun fileFor(uid: String): File {
        val dir = directoryProvider()
        if (!dir.exists()) dir.mkdirs()
        val prefix = SANITIZE_REGEX.replace(uid, "_")
        val name = if (prefix.length > 48) prefix.substring(0, 48) else prefix
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .substring(0, 12)
        return File(dir, "${name}_$hash.js")
    }

    suspend fun write(uid: String, code: String) {
        withContext(Dispatchers.IO) {
            val target = fileFor(uid)
            val staging = File(target.parentFile, ".write-${System.nanoTime()}")
            staging.mkdirs()
            try {
                val temp = File(staging, "script.js")
                temp.writeText(code, Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                }
            } finally {
                staging.deleteRecursively()
            }
        }
    }

    suspend fun read(uid: String): String? = withContext(Dispatchers.IO) {
        val file = fileFor(uid)
        if (!file.exists()) null else runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    suspend fun delete(uid: String) {
        withContext(Dispatchers.IO) {
            val file = fileFor(uid)
            if (file.exists()) {
                runCatching { file.delete() }
            }
        }
    }

    suspend fun deleteAll(uids: Iterable<String>) {
        for (uid in uids) {
            delete(uid)
        }
    }

    companion object {
        @Volatile
        var appContextProvider: (() -> Context?)? = null

        private val SANITIZE_REGEX = Regex("[^A-Za-z0-9._-]")

        private fun defaultDirectory(): File {
            val ctx = appContextProvider?.invoke()
                ?: throw IllegalStateException("NuvioScriptStore.appContextProvider is not initialized")
            return AppPaths.writableAppSubdir(ctx, "nuvio")
        }
    }
}
