/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/chapter_download_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import com.example.core.mode.ContentMode
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Pluggable platform hooks for [ChapterDownloadStore], keeping the store
 * decoupled from Android Context / MediaStore and DI registration order.
 */
object ChapterDownloadStoreHooks {
    /** Provides [DownloadPrefs] when registered. */
    @Volatile
    var downloadPrefsProvider: (() -> DownloadPrefs)? = null

    /**
     * Provides the app-private writable root directory (`context.filesDir`).
     * Required on Android when no explicit `rootDirOverride` is passed.
     */
    @Volatile
    var appSupportDirProvider: (() -> File)? = null

    /**
     * Moves a staged file into shared Downloads storage (e.g. via Android
     * MediaStore) under [subDirectory] (like `Zangetsu/Show`), returning the
     * resulting path/URI, or `null` if unavailable or failed.
     */
    @Volatile
    var sharedStorageMover: (suspend (file: File, subDirectory: String) -> String?)? = null
}

/**
 * Persistent index of saved manga/novel chapters, plus the on-disk layout they
 * live in.
 *
 * Deliberately separate from the `downloads` box: video records carry
 * quality/sub/dub/torrent fields, and nothing about a chapter fits them.
 *
 * A chapter is fetched into an app-private staging folder and only published
 * once every page is on disk, so a run that dies can't leave a half chapter
 * reading as complete. Publishing puts it where the "Saving to" line on the
 * Downloads screen says it goes:
 *   `Zangetsu/<Show>/<Chapter>.cbz` (manga — a stored zip of the pages)
 *   `Zangetsu/<Show>/<Chapter>/text.html` (novel)
 * under the shared Downloads folder, or under a picked drive if the user set
 * one.
 */
class ChapterDownloadStore(
    private val rootDirOverride: File? = null,
) {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)

    /** Increments on any add/update/delete, replacing Dart's `ValueListenable`. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val cacheLock = Any()
    private var cache: List<ChapterDownload>? = null

    @Volatile
    private var cachedRoot: File? = null

    /**
     * Parsed records, newest first.
     *
     * Cached because deserialising and sorting the whole box on every UI
     * emission is costly with thousands of saved chapters. Every write drops
     * the cache.
     */
    fun all(): List<ChapterDownload> {
        synchronized(cacheLock) {
            cache?.let { return it }
            val out = box.values
                .mapNotNull { ChapterDownload.fromJson(it) }
                .sortedByDescending { it.createdAt }
            val immutable = out.toList()
            cache = immutable
            return immutable
        }
    }

    /**
     * Counts without building the parsed list — reading the raw maps skips
     * deserialising every record.
     */
    fun countDone(mode: ContentMode): Int {
        val modeName = mode.name.lowercase(Locale.ROOT)
        var count = 0
        for (raw in box.values) {
            if (raw is Map<*, *> &&
                raw["status"] == "done" &&
                raw["mode"]?.toString()?.equals(modeName, ignoreCase = true) == true
            ) {
                count++
            }
        }
        return count
    }

    fun invalidateCache() {
        synchronized(cacheLock) {
            cache = null
        }
    }

    fun get(id: String): ChapterDownload? = ChapterDownload.fromJson(box[id])

    /**
     * True only for a chapter that finished — a queued or failed one still has
     * a record, but nothing readable behind it.
     */
    fun isDownloaded(sourceId: String, chapterUrl: String): Boolean =
        get(ChapterDownload.idFor(sourceId, chapterUrl))?.status == ChapterDownloadStatus.DONE

    suspend fun put(download: ChapterDownload) = withContext(Dispatchers.IO) {
        synchronized(cacheLock) { cache = null }
        box.put(download.id, download.toJson())
        _revision.update { it + 1 }
    }

    /**
     * One write for a whole batch, avoiding per-chapter disk writes and UI
     * notifications when queueing a long series.
     */
    suspend fun putAll(downloads: List<ChapterDownload>) = withContext(Dispatchers.IO) {
        if (downloads.isEmpty()) return@withContext
        synchronized(cacheLock) { cache = null }
        val entries = LinkedHashMap<String, Any?>(downloads.size)
        for (d in downloads) {
            entries[d.id] = d.toJson()
        }
        box.putAll(entries)
        _revision.update { it + 1 }
    }

    /**
     * Drops the record and the files. Both halves are best-effort: a record
     * with no folder (or the reverse) is still worth clearing.
     */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        synchronized(cacheLock) { cache = null }
        val d = get(id)
        if (d != null) {
            // The reader may still hold the archive open.
            if (d.archivePath != null) releaseCbz()
            val paths = buildList {
                addAll(d.pagePaths)
                d.textPath?.let { add(it) }
                d.archivePath?.let { add(it) }
            }
            for (p in paths) {
                runCatching { File(p).delete() }
            }
            ownedFolder(d)?.let { owned ->
                runCatching { deleteDir(owned) }
            }
            val dir = dirFor(d)
            deleteDir(dir)
            deleteDir(File("${dir.path}$PART_SUFFIX"))
        }
        box.delete(id)
        _revision.update { it + 1 }
    }

    fun dirFor(d: ChapterDownload): File {
        val root = resolveRoot()
        return File(root, "${safeName(d.sourceId)}/${hash(d.chapterUrl)}")
    }

    /**
     * Absolute page paths (or `cbz:` URLs) in reading order. Empty when the
     * chapter isn't downloaded (or is a novel).
     */
    suspend fun localPages(d: ChapterDownload): List<String> = withContext(Dispatchers.IO) {
        if (d.mode == ContentMode.NOVEL) return@withContext emptyList()
        val archive = d.archivePath
        if (archive != null) {
            // Verify the archive still holds pages — a half-copied file would
            // otherwise read as a chapter with holes.
            val n = cbzPageCount(archive)
            if (n == 0) return@withContext emptyList()
            return@withContext List(n) { i -> cbzUrl(archive, i) }
        }
        if (d.pagePaths.isNotEmpty()) {
            // Every published page has to still exist on disk.
            for (p in d.pagePaths) {
                if (!File(p).exists()) return@withContext emptyList()
            }
            return@withContext d.pagePaths
        }
        val dir = dirFor(d)
        if (!dir.exists()) return@withContext emptyList()
        // Names are zero-padded (001, 002 …) so plain string order is page order.
        val files = dir.listFiles()
            ?.filter { it.isFile && !it.path.endsWith(PART_SUFFIX) }
            ?.sortedBy { it.path }
            ?: return@withContext emptyList()
        files.map { it.path }
    }

    /** Saved chapter HTML, or null when it isn't downloaded. */
    suspend fun localText(d: ChapterDownload): String? = withContext(Dispatchers.IO) {
        val savedPath = d.textPath
        if (savedPath != null) {
            val saved = File(savedPath)
            return@withContext if (saved.exists()) saved.readText(Charsets.UTF_8) else null
        }
        val f = File(dirFor(d), TEXT_FILE)
        if (f.exists()) f.readText(Charsets.UTF_8) else null
    }

    /**
     * Move a finished chapter out of staging and into the user's download
     * folder. Returns the record with the published paths recorded on it, or
     * unchanged if publishing failed — a chapter readable in app storage beats
     * one lost to a failed move.
     */
    suspend fun publish(d: ChapterDownload, staged: File): ChapterDownload =
        withContext(Dispatchers.IO) {
            val files = staged.listFiles()
                ?.filter { it.isFile }
                ?.sortedBy { it.path }
                .orEmpty()
            if (files.isEmpty()) return@withContext d

            val show = "Zangetsu/${safeName(d.showTitle)}"
            val chapter = safeName(d.chapterTitle)
            // Manga leaves as one stored CBZ archive; a novel stays loose files.
            val packed = if (d.mode == ContentMode.NOVEL) {
                files
            } else {
                listOf(zipPages(files, staged, chapter))
            }
            val sub = if (d.mode == ContentMode.NOVEL) "$show/$chapter" else show
            val drive = drivePath()
            val moved = mutableListOf<String>()
            try {
                for (f in packed) {
                    val to = if (drive != null) {
                        moveToDrive(f, "$drive/$sub")
                    } else {
                        val mover = ChapterDownloadStoreHooks.sharedStorageMover
                        mover?.invoke(f, sub)
                    }
                    if (to == null) throw IOException("move returned null")
                    moved.add(to)
                }
            } catch (e: Exception) {
                AppLogger.instance.log(
                    "[chapters] keeping ${d.chapterTitle} in app storage — $e",
                    level = "W",
                )
                // Roll back partial moves so the chapter isn't split across two places.
                for (m in moved) {
                    runCatching { File(m).delete() }
                }
                // Drop temporary CBZ if we created one beside staging and couldn't move it.
                if (d.mode != ContentMode.NOVEL) {
                    for (f in packed) {
                        runCatching { f.delete() }
                    }
                }
                return@withContext d
            }

            deleteDir(staged)
            if (d.mode != ContentMode.NOVEL) {
                return@withContext d.copy(
                    archivePath = moved.first(),
                    pageCount = files.size,
                )
            }
            // Novel images (img_0.jpg, ...) sort before text.html alphabetically,
            // so pick the actual HTML file by name.
            val text = moved.firstOrNull { it.endsWith("/$TEXT_FILE") } ?: moved.first()
            d.copy(textPath = text)
        }

    private fun resolveRoot(): File {
        cachedRoot?.let { return it }
        val base = rootDirOverride
            ?: ChapterDownloadStoreHooks.appSupportDirProvider?.invoke()
            ?: throw IllegalStateException(
                "ChapterDownloadStore root not initialized: set ChapterDownloadStoreHooks.appSupportDirProvider",
            )
        return File(base, "chapters").also { cachedRoot = it }
    }

    companion object {
        const val BOX_NAME = "chapter_downloads"

        /**
         * Sibling of the real chapter folder that a download writes into.
         * Renamed into place once the whole chapter is on disk so an app kill
         * mid-run can never leave a half chapter reading as complete.
         */
        const val PART_SUFFIX = ".part"
        const val TEXT_FILE = "text.html"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        /**
         * The published folder that belongs to this chapter ALONE, or null when
         * it shares one with other chapters.
         *
         * A novel is published to `<Show>/<Chapter>/` and owns it — deleting
         * the chapter must remove the folder and any companion images. A manga
         * is published as `<Show>/Chapter N.cbz` inside the shared show folder.
         */
        fun ownedFolder(d: ChapterDownload): File? =
            if (d.mode == ContentMode.NOVEL && d.textPath != null) {
                File(d.textPath).parentFile
            } else {
                null
            }

        /**
         * Pack a chapter's pages into a `.cbz` beside the staging folder using
         * [ZipEntry.STORED] (uncompressed) so JPEG/WebP pages don't burn CPU
         * and read back as a plain seek and copy.
         */
        fun zipPages(
            pages: List<File>,
            staged: File,
            chapterName: String,
        ): File {
            val parent = staged.parentFile ?: staged
            if (!parent.exists()) parent.mkdirs()
            val out = File(parent, "$chapterName.cbz")
            val buffer = ByteArray(64 * 1024)
            ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zip ->
                zip.setMethod(ZipOutputStream.STORED)
                for (page in pages) {
                    val crc = CRC32()
                    var size = 0L
                    FileInputStream(page).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            crc.update(buffer, 0, read)
                            size += read
                        }
                    }
                    val entry = ZipEntry(page.name).apply {
                        method = ZipEntry.STORED
                        this.size = size
                        compressedSize = size
                        this.crc = crc.value
                    }
                    zip.putNextEntry(entry)
                    FileInputStream(page).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            zip.write(buffer, 0, read)
                        }
                    }
                    zip.closeEntry()
                }
            }
            return out
        }

        private fun drivePath(): String? {
            val prefs = ChapterDownloadStoreHooks.downloadPrefsProvider?.invoke() ?: return null
            val loc = prefs.locationUri
            if (loc.isNullOrEmpty() || isUriPath(loc)) return null
            return loc
        }

        private fun moveToDrive(file: File, dirPath: String): String {
            val dir = File(dirPath)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Failed to create directory: $dirPath")
            }
            val dest = File(dir, file.name)
            file.copyTo(dest, overwrite = true)
            file.delete()
            return dest.path
        }

        fun deleteDir(dir: File) {
            runCatching {
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            }
        }

        private fun hash(url: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b))
            }
            return hex.toString()
        }

        /**
         * Trim a title down to something a filesystem accepts while keeping it
         * readable. Strips illegal characters, trailing dots/spaces (FAT/exFAT),
         * and caps at 120 characters.
         */
        fun safeName(s: String): String {
            val cleaned = s
                .replace(Regex("""[\\/:*?"<>|\x00-\x1F]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val capped = if (cleaned.length > 120) cleaned.substring(0, 120) else cleaned
            val trimmed = capped.replace(Regex("""[. ]+$"""), "")
            return trimmed.ifEmpty { "source" }
        }
    }
}
