/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_manager.dart (direct HTTP queue & Range runner)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal enum class DirectTaskStatus(val isFinalState: Boolean) {
    ENQUEUED(false),
    RUNNING(false),
    PAUSED(false),
    WAITING_TO_RETRY(false),
    COMPLETE(true),
    CANCELED(true),
    FAILED(true),
    NOT_FOUND(true),
    ;

    fun toNotificationState(): String = when (this) {
        ENQUEUED -> "queued"
        RUNNING -> "downloading"
        PAUSED -> "paused"
        COMPLETE -> "finalizing"
        CANCELED -> "canceled"
        NOT_FOUND, FAILED -> "done"
        WAITING_TO_RETRY -> "retrying"
    }
}

internal data class DirectDownloadTask(
    val taskId: String,
    val url: String,
    val filename: String,
    val headers: Map<String, String> = emptyMap(),
    val directory: String,
    val safTreeUri: String? = null,
    val displayName: String,
    val retries: Int = 5,
    val creationTimeMs: Long = System.currentTimeMillis(),
) {
    val isSafTask: Boolean
        get() = !safTreeUri.isNullOrEmpty()

    fun filePath(documentsRoot: File): String =
        File(File(documentsRoot, directory), filename).absolutePath

    fun toJsonMap(): Map<String, Any?> = linkedMapOf(
        "taskId" to taskId,
        "url" to url,
        "filename" to filename,
        "headers" to headers,
        "directory" to directory,
        "safTreeUri" to safTreeUri,
        "displayName" to displayName,
        "retries" to retries,
        "creationTimeMs" to creationTimeMs,
    )

    companion object {
        fun fromJsonMap(raw: Map<*, *>): DirectDownloadTask? {
            val id = raw["taskId"] as? String ?: return null
            val url = raw["url"] as? String ?: return null
            val filename = raw["filename"] as? String ?: return null
            val headersRaw = raw["headers"] as? Map<*, *>
            val headers = headersRaw?.entries?.associate { (k, v) ->
                k.toString() to v.toString()
            }.orEmpty()
            return DirectDownloadTask(
                taskId = id,
                url = url,
                filename = filename,
                headers = headers,
                directory = raw["directory"] as? String ?: "",
                safTreeUri = raw["safTreeUri"] as? String,
                displayName = raw["displayName"] as? String ?: filename,
                retries = (raw["retries"] as? Number)?.toInt() ?: 5,
                creationTimeMs = (raw["creationTimeMs"] as? Number)?.toLong() ?: 0L,
            )
        }
    }
}

internal sealed interface DirectTaskUpdate {
    val task: DirectDownloadTask

    data class Progress(
        override val task: DirectDownloadTask,
        val progress: Double,
        val expectedFileSize: Long,
        /** MB/s matching `background_downloader` convention (`networkSpeed * 1_000_000` in B/s). */
        val networkSpeedMbPerSec: Double,
    ) : DirectTaskUpdate

    data class Status(
        override val task: DirectDownloadTask,
        val status: DirectTaskStatus,
        val mimeType: String? = null,
        val fileUri: String? = null,
    ) : DirectTaskUpdate
}

/**
 * Concurrency-throttled OkHttp direct-file (MP4/MKV) download engine with
 * HTTP Range resume, exponential-backoff retries, SAF streaming, and live
 * `maxConcurrent` reconfiguration.
 */
internal class DirectDownloadEngine(
    private val scope: CoroutineScope,
    private val client: OkHttpClient = defaultClient(),
) {
    private val lock = Any()
    private val waiting = ArrayDeque<DirectDownloadTask>()
    private val pausedTasks = LinkedHashMap<String, DirectDownloadTask>()
    private val activeJobs = LinkedHashMap<String, Job>()
    private val canceledIds = HashSet<String>()
    private val pausedIds = HashSet<String>()

    @Volatile
    var maxConcurrent: Int = 3
        set(value) {
            field = value.coerceIn(DownloadPrefs.PARALLEL_MIN, DownloadPrefs.PARALLEL_MAX)
        }

    private val _updates = MutableSharedFlow<DirectTaskUpdate>(
        replay = 0,
        extraBufferCapacity = 256,
    )
    val updates: Flow<DirectTaskUpdate> = _updates

    fun enqueue(task: DirectDownloadTask) {
        synchronized(lock) {
            canceledIds.remove(task.taskId)
            pausedIds.remove(task.taskId)
            pausedTasks.remove(task.taskId)
            waiting.removeAll { it.taskId == task.taskId }
            waiting.addLast(task)
        }
        _updates.tryEmit(DirectTaskUpdate.Status(task, DirectTaskStatus.ENQUEUED))
        advanceQueue()
    }

    fun isWaiting(taskId: String): Boolean = synchronized(lock) {
        waiting.any { it.taskId == taskId }
    }

    fun pause(task: DirectDownloadTask) {
        val jobToCancel: Job?
        synchronized(lock) {
            pausedIds.add(task.taskId)
            waiting.removeAll { it.taskId == task.taskId }
            pausedTasks[task.taskId] = task
            jobToCancel = activeJobs.remove(task.taskId)
        }
        jobToCancel?.cancel()
        _updates.tryEmit(DirectTaskUpdate.Status(task, DirectTaskStatus.PAUSED))
        advanceQueue()
    }

    fun resume(task: DirectDownloadTask): Boolean {
        val wasPaused = synchronized(lock) {
            val had = pausedIds.remove(task.taskId)
            pausedTasks.remove(task.taskId)
            canceledIds.remove(task.taskId)
            had
        }
        enqueue(task)
        return wasPaused
    }

    fun cancel(taskId: String) {
        val jobToCancel: Job?
        val waitingTask: DirectDownloadTask?
        synchronized(lock) {
            canceledIds.add(taskId)
            pausedIds.remove(taskId)
            val idx = waiting.indexOfFirst { it.taskId == taskId }
            waitingTask = if (idx >= 0) waiting.removeAt(idx) else pausedTasks.remove(taskId)
            jobToCancel = activeJobs.remove(taskId)
        }
        jobToCancel?.cancel()
        if (waitingTask != null) {
            _updates.tryEmit(DirectTaskUpdate.Status(waitingTask, DirectTaskStatus.CANCELED))
        }
        advanceQueue()
    }

    fun advanceQueue() {
        val limit = maxConcurrent.coerceIn(DownloadPrefs.PARALLEL_MIN, DownloadPrefs.PARALLEL_MAX)
        while (true) {
            val next = synchronized(lock) {
                if (activeJobs.size >= limit || waiting.isEmpty()) {
                    null
                } else {
                    val task = waiting.removeFirst()
                    if (canceledIds.contains(task.taskId) || pausedIds.contains(task.taskId)) {
                        null
                    } else {
                        val job = scope.launch(Dispatchers.IO) {
                            runTask(task)
                        }
                        activeJobs[task.taskId] = job
                        task
                    }
                }
            }
            if (next == null) {
                val more = synchronized(lock) {
                    activeJobs.size < limit && waiting.isNotEmpty()
                }
                if (!more) break
            }
        }
    }

    fun shutdown() {
        val jobs = synchronized(lock) {
            waiting.clear()
            pausedTasks.clear()
            val list = activeJobs.values.toList()
            activeJobs.clear()
            list
        }
        jobs.forEach { it.cancel() }
    }

    private fun isStopped(taskId: String): Boolean = synchronized(lock) {
        canceledIds.contains(taskId) || pausedIds.contains(taskId)
    }

    private suspend fun runTask(task: DirectDownloadTask) {
        try {
            _updates.emit(DirectTaskUpdate.Status(task, DirectTaskStatus.RUNNING))
            val totalAttempts = task.retries.coerceAtLeast(0) + 1
            for (attempt in 1..totalAttempts) {
                if (isStopped(task.taskId)) return
                try {
                    val outcome = executeTransfer(task)
                    if (isStopped(task.taskId)) return
                    _updates.emit(
                        DirectTaskUpdate.Status(
                            task = task,
                            status = DirectTaskStatus.COMPLETE,
                            mimeType = outcome.mimeType,
                            fileUri = outcome.fileUri,
                        ),
                    )
                    return
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: HttpPermanentException) {
                    if (isStopped(task.taskId)) return
                    _updates.emit(DirectTaskUpdate.Status(task, DirectTaskStatus.FAILED))
                    return
                } catch (_: Exception) {
                    if (isStopped(task.taskId)) return
                    if (attempt >= totalAttempts) {
                        _updates.emit(DirectTaskUpdate.Status(task, DirectTaskStatus.FAILED))
                        return
                    }
                    _updates.emit(DirectTaskUpdate.Status(task, DirectTaskStatus.WAITING_TO_RETRY))
                    delay((1000L * attempt).coerceAtMost(8000L))
                }
            }
        } catch (ce: CancellationException) {
            // Differentiate pause vs cancel: pause/cancel methods already emitted or cleaned up.
            if (synchronized(lock) { canceledIds.contains(task.taskId) }) {
                _updates.emit(DirectTaskUpdate.Status(task, DirectTaskStatus.CANCELED))
            }
        } finally {
            synchronized(lock) {
                activeJobs.remove(task.taskId)
            }
            advanceQueue()
        }
    }

    private data class TransferOutcome(
        val mimeType: String?,
        val fileUri: String? = null,
    )

    private class HttpPermanentException(code: Int) : IOException("HTTP $code")

    private suspend fun executeTransfer(task: DirectDownloadTask): TransferOutcome {
        val docs = DownloadService.documentsDirectory()
        val targetFile = File(task.filePath(docs))
        val partFile = File("${targetFile.absolutePath}.part")
        if (!task.isSafTask) {
            targetFile.parentFile?.mkdirs()
        }

        val existingBytes = if (!task.isSafTask && partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder().url(task.url).get()
        for ((k, v) in task.headers) {
            if (!k.equals("range", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        client.newCall(reqBuilder.build()).execute().use { response ->
            val code = response.code
            if (code in 400..499 && code != 416) {
                throw HttpPermanentException(code)
            }
            if (code == 416 && !task.isSafTask && partFile.exists()) {
                partFile.delete()
                throw IOException("Range mismatch (HTTP 416)")
            }
            if (!response.isSuccessful && code != 206) {
                throw IOException("HTTP $code")
            }

            val append = (code == 206 && existingBytes > 0L && !task.isSafTask)
            val baseOffset = if (append) existingBytes else 0L
            val contentLength = response.body?.contentLength() ?: -1L
            val expectedTotal = if (contentLength > 0L) baseOffset + contentLength else -1L
            val mimeType = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val body = response.body ?: throw IOException("Empty response body")
            val safHandle = if (task.isSafTask) {
                val treeUri = task.safTreeUri!!
                val creator = DownloadManagerHooks.createSafTreeDocument
                    ?: throw IOException("SAF document creation unavailable")
                creator(treeUri, task.filename, mimeType ?: "video/mp4")
                    ?: throw IOException("Failed to create SAF document")
            } else {
                null
            }

            var safCommitted = false
            try {
                val outStream = safHandle?.openOutputStream() ?: FileOutputStream(partFile, append)
                outStream.use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = baseOffset
                        var windowBytes = 0L
                        var windowStartNs = System.nanoTime()
                        var lastEmitNs = windowStartNs

                        while (true) {
                            if (isStopped(task.taskId)) {
                                throw CancellationException("Stopped")
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            val nowNs = System.nanoTime()
                            val emitElapsedMs = TimeUnit.NANOSECONDS.toMillis(nowNs - lastEmitNs)
                            if (emitElapsedMs >= 350L && expectedTotal > 0L) {
                                val speedElapsedSec =
                                    (nowNs - windowStartNs).toDouble() / 1_000_000_000.0
                                val mbPerSec = if (speedElapsedSec >= 0.5) {
                                    (windowBytes.toDouble() / 1_000_000.0) / speedElapsedSec
                                } else {
                                    0.0
                                }
                                if (speedElapsedSec >= 1.0) {
                                    windowBytes = 0L
                                    windowStartNs = nowNs
                                }
                                lastEmitNs = nowNs
                                val progress =
                                    (downloaded.toDouble() / expectedTotal.toDouble()).coerceIn(0.0, 1.0)
                                _updates.emit(
                                    DirectTaskUpdate.Progress(
                                        task = task,
                                        progress = progress,
                                        expectedFileSize = expectedTotal,
                                        networkSpeedMbPerSec = mbPerSec,
                                    ),
                                )
                            }
                        }
                        out.flush()
                    }
                }

                if (safHandle != null) {
                    safCommitted = true
                    return TransferOutcome(mimeType = mimeType, fileUri = safHandle.uri)
                }
                if (!partFile.renameTo(targetFile)) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                }
                return TransferOutcome(mimeType = mimeType, fileUri = null)
            } finally {
                if (safHandle != null && !safCommitted) {
                    runCatching { safHandle.delete() }
                }
            }
        }
    }

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /** JSON envelope builder compatible with [DownloadService.directJournal]. */
        fun journalEntryJson(id: String, task: DirectDownloadTask): Map<String, Any?> =
            mapOf("id" to id, "task" to task.toJsonMap())

        @Suppress("unused")
        private fun dummyJsonTouch(): JSONObject = JSONObject()
    }
}
