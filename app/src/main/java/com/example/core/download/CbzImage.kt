/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/cbz_image.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Marks a page that lives inside a `.cbz` rather than as a loose file:
 * `cbz:/path/to/Chapter 1.cbz#3`.
 */
const val CBZ_SCHEME = "cbz:"

fun cbzUrl(archivePath: String, index: Int): String = "$CBZ_SCHEME$archivePath#$index"

/** Parsed reference to one page inside a `.cbz` archive. */
data class CbzImage(
    val archivePath: String,
    val index: Int,
    val scale: Float = 1.0f,
) {
    override fun toString(): String = "CbzImage(\"$archivePath\", $index)"

    companion object {
        /** Parses a `cbz:` URL back into a [CbzImage], or null if it isn't one. */
        fun tryParse(url: String): CbzImage? {
            if (!url.startsWith(CBZ_SCHEME)) return null
            val rest = url.substring(CBZ_SCHEME.length)
            val hash = rest.lastIndexOf('#')
            if (hash <= 0) return null
            val index = rest.substring(hash + 1).toIntOrNull() ?: return null
            return CbzImage(archivePath = rest.substring(0, hash), index = index)
        }
    }
}

private val cbzLock = Any()
private var openPath: String? = null
private var openZip: ZipFile? = null
private var openEntries: List<ZipEntry> = emptyList()

/**
 * Pulls one page's bytes out of a `.cbz` by sorted entry index. Keeps the last
 * opened [ZipFile] cached so scrolling a chapter does not re-parse the central
 * directory on every page.
 */
suspend fun readCbzArchiveEntry(path: String, index: Int): ByteArray? =
    withContext(Dispatchers.IO) {
        synchronized(cbzLock) {
            if (openPath != path) {
                closeOpenLocked()
                val file = File(path)
                if (!file.exists()) return@withContext null
                val zip = try {
                    ZipFile(file)
                } catch (_: Exception) {
                    return@withContext null
                }
                val entries = zip.entries().toList()
                    .filter { !it.isDirectory }
                    .sortedBy { it.name }
                openPath = path
                openZip = zip
                openEntries = entries
            }
            val zip = openZip ?: return@withContext null
            if (index !in openEntries.indices) return@withContext null
            try {
                zip.getInputStream(openEntries[index]).use { it.readBytes() }
            } catch (_: Exception) {
                null
            }
        }
    }

private fun closeOpenLocked() {
    runCatching { openZip?.close() }
    openZip = null
    openPath = null
    openEntries = emptyList()
}

/** Page count without unpacking anything. */
suspend fun cbzPageCount(path: String): Int = withContext(Dispatchers.IO) {
    val file = File(path)
    if (!file.exists()) return@withContext 0
    try {
        ZipFile(file).use { zip ->
            zip.entries().toList().count { !it.isDirectory }
        }
    } catch (_: Exception) {
        0
    }
}

/** Drops the cached handle — call before deleting an archive. */
fun releaseCbz() {
    synchronized(cbzLock) {
        closeOpenLocked()
    }
}
