/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/backup_file.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.core.supabase.jsonFromMap
import com.example.core.supabase.mapFromJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Returns a file name like `zangetsu-backup-20260702-0905.json`. */
fun backupFileName(epochMs: Long = System.currentTimeMillis()): String {
    val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
    return "zangetsu-backup-${fmt.format(Date(epochMs))}.json"
}

/**
 * Decodes [raw] as JSON and asserts it is a JSON object.
 * Throws [IllegalArgumentException] if the string is not valid JSON or not an object.
 */
fun parseBackupJson(raw: String): Map<String, Any?> {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{")) {
        throw IllegalArgumentException(
            if (trimmed.startsWith("[") || trimmed == "null" || trimmed == "true" || trimmed == "false" || trimmed.toDoubleOrNull() != null) {
                "Backup JSON must be a JSON object, not an array or primitive"
            } else {
                "Backup file is not valid JSON"
            },
        )
    }
    val obj = runCatching { JSONObject(trimmed) }.getOrElse {
        throw IllegalArgumentException("Backup file is not valid JSON", it)
    }
    return mapFromJson(obj)
}

/**
 * File & shared-storage transport for backups (`lib/core/backup/backup_file.dart`).
 */
class BackupFile(
    private val context: Context,
) {
    private val appContext = context.applicationContext

    suspend fun export(
        payload: Map<String, Any?>,
        keepLocalCopy: Boolean = false,
    ): String? = withContext(Dispatchers.IO) {
        val name = backupFileName()
        val json = jsonFromMap(payload).toString()

        var localCopyPath: String? = null
        if (keepLocalCopy) {
            runCatching {
                val dir = localBackupDir()
                if (dir != null) {
                    val copy = File(dir, name)
                    copy.writeText(json, Charsets.UTF_8)
                    localCopyPath = copy.absolutePath
                }
            }
        }

        val shared = saveToDownloadsZangetsu(name, json)
        if (!shared.isNullOrEmpty()) return@withContext shared
        localCopyPath
    }

    private fun saveToDownloadsZangetsu(name: String, json: String): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching {
                val resolver = appContext.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/Zangetsu",
                    )
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: return@runCatching null
                "${Environment.DIRECTORY_DOWNLOADS}/Zangetsu/$name"
            }.getOrNull()
        }
        return runCatching {
            @Suppress("DEPRECATION")
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(downloads, "Zangetsu")
            if (!dir.exists() && !dir.mkdirs()) return@runCatching null
            val outFile = File(dir, name)
            outFile.writeText(json, Charsets.UTF_8)
            outFile.absolutePath
        }.getOrNull()
    }

    private fun localBackupDir(): File? {
        val ext = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        val dir = File(ext, "backups")
        if (!dir.exists() && !dir.mkdirs()) return null
        return dir
    }

    suspend fun listLocalBackups(): List<File> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, File>()
        fun scan(dir: File?) {
            if (dir == null || !dir.exists() || !dir.isDirectory) return
            runCatching {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.lowercase(Locale.US).endsWith(".json")) {
                        found[file.name] = file
                    }
                }
            }
        }
        scan(localBackupDir())
        @Suppress("DEPRECATION")
        val legacyDownloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Zangetsu",
        )
        scan(legacyDownloads)
        found.values.sortedByDescending { it.absolutePath }
    }

    suspend fun readBackup(file: File): Map<String, Any?> = withContext(Dispatchers.IO) {
        parseBackupJson(file.readText(Charsets.UTF_8))
    }

    suspend fun importUri(uri: Uri): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val content = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        } ?: return@withContext null
        parseBackupJson(content)
    }
}
