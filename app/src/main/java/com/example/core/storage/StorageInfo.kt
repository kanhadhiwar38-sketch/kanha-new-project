/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/storage/storage_info.dart &
 * android/app/src/main/kotlin/com/spyou/watch_app/MainActivity.kt (zangetsu/storage)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Free device storage, for the download size guard. Returns `null` when
 * unknowable — callers skip the warning rather than false-alarming on a guess.
 *
 * Directly executes the native Android `StatFs` / `DocumentsContract` /
 * `StorageManager` logic from upstream `MainActivity.kt`'s `zangetsu/storage`
 * channel — no Flutter MethodChannel needed.
 */
object StorageInfo {
    const val CHANNEL_NAME = "zangetsu/storage"
    private const val TAG = "StorageInfo"

    /**
     * Returns available bytes for [destination] (or internal app files when
     * [privateStorage] is `true`), or `null` if unknown. Unknown document
     * providers return `null` rather than measuring a different drive.
     */
    suspend fun freeBytes(
        context: Context,
        destination: String? = null,
        privateStorage: Boolean = false,
    ): Long? = withContext(Dispatchers.IO) {
        freeBytesBlocking(context, destination, privateStorage)
    }

    /** Synchronous variant matching the upstream native handler directly. */
    @Suppress("DEPRECATION")
    fun freeBytesBlocking(
        context: Context,
        destination: String? = null,
        privateStorage: Boolean = false,
    ): Long? {
        return try {
            val appContext = context.applicationContext
            val storagePath = when {
                privateStorage -> appContext.filesDir.path
                destination.isNullOrBlank() -> Environment.getExternalStorageDirectory().path
                destination.startsWith("/") -> destination
                destination.startsWith("content://") -> {
                    val root = DocumentsContract
                        .getTreeDocumentId(Uri.parse(destination))
                        .substringBefore(':')
                    val sm = appContext.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                    appContext.getExternalFilesDirs(null).firstOrNull { file ->
                        if (file == null) {
                            false
                        } else {
                            val volume = sm.getStorageVolume(file)
                            if (root.equals("primary", ignoreCase = true)) {
                                volume?.isPrimary == true
                            } else {
                                volume?.uuid?.equals(root, ignoreCase = true) == true
                            }
                        }
                    }?.path
                }
                else -> null
            }
            val bytes = storagePath?.let { StatFs(it).availableBytes }
            if (bytes != null && bytes >= 0L) bytes else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "freeBytes failed: ${e.message}")
            null
        }
    }
}
