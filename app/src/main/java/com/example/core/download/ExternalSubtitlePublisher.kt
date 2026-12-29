/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_manager.dart (external subtitle publisher)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.logging.AppLogger
import com.example.core.models.VideoSource
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Fetches sidecar/HLS subtitles for finished video downloads and publishes
 * public copies (converting `.vtt` → `.srt`) alongside videos stored in
 * user-visible folders.
 */
internal class ExternalSubtitlePublisher(
    private val client: OkHttpClient,
    private val downloadPrefs: DownloadPrefs,
    private val recordReader: (String) -> DownloadRecord?,
    private val recordWriter: (DownloadRecord) -> Unit,
    private val deleteMediaFile: suspend (String?) -> Unit,
    private val isCanceled: (String) -> Boolean,
    private val notifyChanged: () -> Unit,
) {
    private val lock = Any()
    private val inFlight = HashSet<String>()

    suspend fun fetchSubtitles(
        rec: DownloadRecord,
        source: VideoSource,
        isHls: Boolean,
        safeTitle: String,
    ) {
        if (source.subtitles.isEmpty() && !isHls) return
        val live = recordReader(rec.id)
        if (live == null || live.status == DownloadStatus.CANCELED) return
        if (live.subtitles.isNotEmpty()) return

        try {
            val docs = DownloadService.documentsDirectory()
            val dir = File(docs, "${DownloadService.SHARED_DIR}/$safeTitle/subs")
            withContext(Dispatchers.IO) { dir.mkdirs() }
            val epTag = "E${rec.episodeNumber?.toInt()?.toString().orEmpty()}"
            val saved = downloadSubtitles(
                client = client,
                directory = dir,
                fileStem = "${safeTitle}_$epTag",
                url = source.url,
                headers = source.headers.orEmpty(),
                subtitles = source.subtitles,
                fromHls = isHls,
                canceled = { isCanceled(rec.id) },
            )
            if (saved.isEmpty()) return

            val cur = recordReader(rec.id)
            if (cur == null || cur.status == DownloadStatus.CANCELED) {
                withContext(Dispatchers.IO) {
                    for (s in saved) runCatching { File(s.path).delete() }
                }
                return
            }
            val updated = cur.copy(subtitles = saved)
            recordWriter(updated)
            notifyChanged()
            if (updated.status == DownloadStatus.DONE) {
                publishExternalSubtitles(updated, safeTitle)
            }
        } catch (_: Exception) {
            // Non-fatal offline subtitle fetch
        }
    }

    /**
     * Publishes a public copy of saved subtitles so file-browser players can
     * discover them beside videos in Downloads. Private originals stay in
     * app-private storage; WebVTT is converted to `.srt` only for public copies.
     */
    suspend fun publishExternalSubtitles(rec: DownloadRecord, safeTitle: String) {
        val current = recordReader(rec.id) ?: rec
        if (current.status != DownloadStatus.DONE || current.filePath == null) return
        val acquired = synchronized(lock) { inFlight.add(current.id) }
        if (!acquired) return

        val processedPaths = current.subtitles.map { it.path }.toSet()
        var stagingDir: File? = null
        try {
            val videoPath = current.filePath
            val privateStorage = DownloadService.documentsDirectory()
            val destination = externalSubtitleDestination(
                videoPath = videoPath,
                privateStorageRoot = privateStorage.absolutePath,
                locationUri = downloadPrefs.locationUri,
            )
            if (destination == ExternalSubtitleDestination.PRIVATE_STORAGE) return

            val safTreeUri = externalSubtitleTreeUri(videoPath)
                ?: downloadPrefs.locationUri?.takeIf { it.startsWith("content://") }
            if (destination == ExternalSubtitleDestination.SAF_TREE && safTreeUri == null) {
                return
            }

            val directory = "${DownloadService.SHARED_DIR}/$safeTitle"
            val tempRoot = DownloadManagerHooks.tempDirProvider?.invoke()
                ?: File(privateStorage, "tmp")
            stagingDir = File(tempRoot, "external_subtitles/${safeName(current.id)}")
            withContext(Dispatchers.IO) { stagingDir.mkdirs() }

            val duplicateLangs = HashMap<String, Int>()
            for (subtitle in current.subtitles) {
                val safeLang = subtitle.lang.trim().replace(UNSAFE_LANG_REGEX, "_")
                duplicateLangs[safeLang] = (duplicateLangs[safeLang] ?: 0) + 1
            }

            val seenLangs = HashMap<String, Int>()
            for (subtitle in current.subtitles) {
                if (subtitle.publicPath != null && publicSubtitleExists(subtitle.publicPath)) {
                    continue
                }
                val sourceFile = File(subtitle.path)
                val exists = withContext(Dispatchers.IO) { sourceFile.exists() }
                if (!exists) continue

                val safeLang = subtitle.lang.trim().replace(UNSAFE_LANG_REGEX, "_")
                val index = (seenLangs[safeLang] ?: 0) + 1
                seenLangs[safeLang] = index

                val ext = publicSubtitleExtension(subtitle.path)
                var filename = externalSubtitleFileName(
                    videoPath = videoPath,
                    language = subtitle.lang,
                    extension = ext,
                )
                if ((duplicateLangs[safeLang] ?: 0) > 1) {
                    val dot = filename.lastIndexOf('.')
                    if (dot > 0) {
                        filename = "${filename.substring(0, dot)}_$index${filename.substring(dot)}"
                    }
                }

                val staged = File(stagingDir, filename)
                val written = withContext(Dispatchers.IO) {
                    val sourceBytes = sourceFile.readBytes()
                    if (subtitle.path.lowercase(Locale.ROOT).endsWith(".vtt")) {
                        val converted = webVttToSrt(String(sourceBytes, Charsets.UTF_8))
                        if (converted.isEmpty()) return@withContext false
                        staged.writeText(converted, Charsets.UTF_8)
                    } else {
                        staged.writeBytes(sourceBytes)
                    }
                    true
                }
                if (!written) continue

                val publicPath = when (destination) {
                    ExternalSubtitleDestination.BESIDE_VIDEO -> withContext(Dispatchers.IO) {
                        val target = File(File(videoPath).parentFile, filename)
                        runCatching {
                            if (target.exists()) target.delete()
                            staged.copyTo(target, overwrite = true).absolutePath
                        }.getOrNull()
                    }

                    ExternalSubtitleDestination.SAF_TREE -> {
                        DownloadManagerHooks.moveIntoSafTree?.invoke(
                            staged.absolutePath,
                            safTreeUri!!,
                            filename,
                            subtitleMimeType(ext),
                        )
                    }

                    ExternalSubtitleDestination.SHARED_DOWNLOADS -> {
                        val existing = runCatching {
                            DownloadManagerHooks.findInSharedDownloads?.invoke(
                                filename,
                                directory,
                            )
                        }.getOrNull()
                        if (existing != null) {
                            runCatching { deleteMediaFile(existing) }
                        }
                        DownloadManagerHooks.moveFileToSharedDownloads?.invoke(
                            staged.absolutePath,
                            directory,
                            subtitleMimeType(ext),
                        )
                    }

                    ExternalSubtitleDestination.PRIVATE_STORAGE -> null
                } ?: continue

                val latest = recordReader(current.id)
                if (latest == null || latest.status == DownloadStatus.CANCELED) {
                    deleteMediaFile(publicPath)
                    return
                }
                val updatedSubs = latest.subtitles.map { item ->
                    if (item.path == subtitle.path) item.copy(publicPath = publicPath) else item
                }
                recordWriter(latest.copy(subtitles = updatedSubs))
                notifyChanged()
            }
        } catch (e: Exception) {
            AppLogger.instance.log(
                "[download] could not publish subtitle sidecar: $e",
                level = "W",
            )
        } finally {
            stagingDir?.let { dir ->
                withContext(Dispatchers.IO) {
                    runCatching { if (dir.exists()) dir.deleteRecursively() }
                }
            }
            synchronized(lock) { inFlight.remove(rec.id) }
        }

        val latest = recordReader(rec.id)
        if (latest != null &&
            latest.status == DownloadStatus.DONE &&
            latest.subtitles.any { !processedPaths.contains(it.path) }
        ) {
            publishExternalSubtitles(latest, safeTitle)
        }
    }

    private suspend fun publicSubtitleExists(path: String): Boolean = try {
        if (isUriPath(path)) {
            DownloadManagerHooks.documentExists?.invoke(path) ?: true
        } else {
            withContext(Dispatchers.IO) { File(path).exists() }
        }
    } catch (_: Exception) {
        false
    }

    companion object {
        private val UNSAFE_LANG_REGEX = Regex("""[^A-Za-z0-9_-]""")

        private fun safeName(s: String): String =
            s.replace(Regex("""[^A-Za-z0-9_.-]"""), "_")

        private fun subtitleMimeType(extension: String): String = when (extension) {
            ".srt" -> "application/x-subrip"
            ".vtt" -> "text/vtt"
            ".ass", ".ssa" -> "text/x-ssa"
            else -> "application/octet-stream"
        }
    }
}
