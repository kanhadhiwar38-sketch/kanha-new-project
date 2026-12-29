/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/page_file_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import android.content.Context
import com.example.core.cache.AppImageCache
import com.example.core.download.CbzImage
import com.example.core.download.readCbzArchiveEntry
import com.example.core.platform.AppPaths
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Resolves a chapter page to a real file on disk for region decoders that need
 * a file descriptor.
 *
 * Resolution order:
 * 1. A page inside a `.cbz` (`cbz:/path/Chapter 1.cbz#3`) — read and cache.
 * 2. A loose local file — handed back directly, never copied.
 * 3. A scrambled/native-provider page (`x-mihon-src` / `x-ani-src`) — fetched
 *    through [fetchNativeBytes] and cached to disk.
 * 4. An ordinary network page — returned only if already present in the disk
 *    image cache via [lookupCachedFile].
 */
class PageFileCache(
    private val dir: File? = null,
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val readCbzEntry: suspend (archivePath: String, index: Int) -> ByteArray? =
        ::readCbzArchiveEntry,
    private val fetchNativeBytes: suspend (channel: String, sourceId: Long, url: String) -> ByteArray? =
        { channel, sourceId, url -> nativeBytesFetcher?.invoke(channel, sourceId, url) },
    private val lookupCachedFile: suspend (url: String) -> File? =
        { url -> defaultLookupCachedFile(url) },
    private val defaultDirProvider: () -> File = { defaultPageFilesDir() },
) {
    private val trimScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Returns the page's bytes as a readable file on disk, or `null` when
     * unavailable. Never throws: missing files fall back cleanly to whole-page
     * rendering.
     */
    suspend fun fileFor(url: String, headers: Map<String, String>? = null): File? =
        withContext(Dispatchers.IO) {
            try {
                val cbz = CbzImage.tryParse(url)
                if (cbz != null) {
                    return@withContext cacheBytes(url) {
                        readCbzEntry(cbz.archivePath, cbz.index)
                    }
                }
                if (!url.startsWith("http")) {
                    val f = File(url)
                    return@withContext if (f.exists()) f else null
                }
                val mihonId = headers?.get("x-mihon-src")
                val aniId = headers?.get("x-ani-src")
                val marker = mihonId ?: aniId
                if (marker != null) {
                    val id = marker.toLongOrNull() ?: return@withContext null
                    val channel = if (mihonId != null) "zangetsu/mihon" else "zangetsu/aniyomi"
                    return@withContext cacheBytes(url) {
                        fetchNativeBytes(channel, id, url)
                    }
                }
                lookupCachedFile(url)
            } catch (_: Throwable) {
                null
            }
        }

    /** Total bytes currently held by this cache directory. */
    suspend fun size(): Long = withContext(Dispatchers.IO) {
        val target = resolveDir()
        if (!target.exists()) return@withContext 0L
        var total = 0L
        target.listFiles()?.forEach { f ->
            if (f.isFile) total += f.length()
        }
        total
    }

    /** Deletes oldest-modified files until total size is at or under [maxBytes]. */
    suspend fun trim() {
        withContext(Dispatchers.IO) {
            val target = resolveDir()
            if (!target.exists()) return@withContext
            val files = target.listFiles()?.filter { it.isFile } ?: return@withContext
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return@withContext
            val oldestFirst = files.sortedBy { it.lastModified() }
            for (f in oldestFirst) {
                if (total <= maxBytes) break
                val len = f.length()
                try {
                    if (f.delete()) {
                        total -= len
                    }
                } catch (_: Throwable) {
                    // Already gone, or in use — leave for the next trim.
                }
            }
        }
    }

    /** Removes every file in the page cache directory. */
    suspend fun clear() {
        withContext(Dispatchers.IO) {
            val target = resolveDir()
            if (!target.exists()) return@withContext
            target.listFiles()?.forEach { f ->
                if (f.isFile) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    private suspend fun cacheBytes(
        url: String,
        fetch: suspend () -> ByteArray?,
    ): File? {
        val targetDir = resolveDir()
        val file = File(targetDir, cacheFileName(url))
        if (file.exists()) return file
        val bytes = fetch() ?: return null
        if (bytes.isEmpty()) return null
        file.writeBytes(bytes)
        trimScope.launch { trim() }
        return file
    }

    private fun resolveDir(): File {
        val d = dir ?: defaultDirProvider()
        if (!d.exists()) d.mkdirs()
        return d
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 256L * 1024L * 1024L

        /** Context hook wired during app bootstrap so [defaultPageFilesDir] works cleanly. */
        @Volatile
        var appContextProvider: (() -> Context?)? = null

        /** Hook wired to native Mihon/Aniyomi image fetchers once extension bridges load. */
        @Volatile
        var nativeBytesFetcher: (suspend (channel: String, sourceId: Long, url: String) -> ByteArray?)? =
            null

        /** Optional Coil/disk-cache lookup hook. */
        @Volatile
        var cachedDiskLookup: (suspend (url: String) -> File?)? = null

        private fun defaultPageFilesDir(): File {
            val ctx = appContextProvider?.invoke()
                ?: throw IllegalStateException("PageFileCache.appContextProvider is not initialized")
            return AppPaths.writableAppSubdir(ctx, "page_files")
        }

        private suspend fun defaultLookupCachedFile(url: String): File? {
            cachedDiskLookup?.invoke(url)?.let { return it }
            val dir = AppImageCache.cacheDir ?: return null
            val candidate = File(dir, cacheFileName(url))
            return if (candidate.isFile && candidate.exists()) candidate else null
        }

        internal fun cacheFileName(url: String): String {
            val digest = MessageDigest.getInstance("SHA-1")
                .digest(url.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "$digest${extensionOf(url)}"
        }

        internal fun extensionOf(url: String): String {
            val withoutQuery = url.substringBefore('?')
            val slash = withoutQuery.lastIndexOf('/')
            val name = if (slash == -1) withoutQuery else withoutQuery.substring(slash + 1)
            val dot = name.lastIndexOf('.')
            if (dot <= 0) return ".img"
            val ext = name.substring(dot)
            if (ext.length > 6 || '#' in ext || ':' in ext) return ".img"
            return ext
        }
    }
}
