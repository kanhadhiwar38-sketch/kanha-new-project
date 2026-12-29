/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_service.dart (background worker)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.models.Subtitle
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

private data class WorkerCommand(
    val method: String,
    val data: Map<String, Any?>?,
)

/**
 * Self-contained coroutine worker executing HLS download jobs, retries,
 * pause/resume/cancel controls, subtitle sidecars, Android TS->MP4 remuxing,
 * destination routing, and completion marker persistence.
 */
internal class DownloadWorker(
    private val service: DownloadService,
    private val scope: CoroutineScope,
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            if (original.header("User-Agent") == null) {
                builder.header("User-Agent", DEFAULT_USER_AGENT)
            }
            chain.proceed(builder.build())
        }
        .build()

    private val commands = Channel<WorkerCommand>(Channel.UNLIMITED)
    private val stateLock = Any()

    private val queue = ArrayDeque<Map<String, Any?>>()
    private val canceled = HashSet<String>()
    private val paused = HashSet<String>()
    private val queuedIds = HashSet<String>()
    private val runningIds = HashSet<String>()

    @Volatile
    private var parallelLimit = 3
    private var runningCount = 0
    private var nativeActions = 0

    @Volatile
    private var networkChange: CompletableDeferred<Unit> = CompletableDeferred()

    fun start() {
        scope.launch(Dispatchers.IO) {
            restorePendingJobs()
            stopIfIdle()
        }
        scope.launch(Dispatchers.IO) {
            for (cmd in commands) {
                handleCommand(cmd.method, cmd.data)
            }
        }
    }

    fun dispatch(method: String, data: Map<String, Any?>?) {
        commands.trySend(WorkerCommand(method, data))
    }

    fun hasActiveWork(): Boolean = synchronized(stateLock) {
        runningCount > 0 || queue.isNotEmpty() || queuedIds.isNotEmpty() || nativeActions > 0
    }

    private suspend fun handleCommand(method: String, data: Map<String, Any?>?) {
        when (method) {
            "network" -> {
                if (data?.get("online") == true) {
                    signalNetworkReady()
                }
            }

            "download" -> {
                if (data == null) return
                val id = data["id"] as? String
                synchronized(stateLock) {
                    if (id != null) canceled.remove(id)
                    (data["parallel"] as? Number)?.toInt()?.let { parallelLimit = it }
                }
                queueJob(data)
            }

            "sync" -> {
                scope.launch { restorePendingJobs() }
            }

            "setParallel" -> {
                val n = (data?.get("n") as? Number)?.toInt() ?: return
                parallelLimit = n
                pump()
            }

            "pause" -> {
                val id = data?.get("id") as? String ?: return
                synchronized(stateLock) {
                    if (runningIds.contains(id)) paused.add(id)
                    queuedIds.remove(id)
                    queue.removeAll { it["id"] == id }
                }
                signalNetworkReady()
            }

            "cancel" -> {
                val id = data?.get("id") as? String ?: return
                val isRunning = synchronized(stateLock) {
                    canceled.add(id)
                    queuedIds.remove(id)
                    queue.removeAll { it["id"] == id }
                    runningIds.contains(id)
                }
                signalNetworkReady()
                runCatching {
                    val journal = DownloadService.jobJournal()
                    journal.remove(id)
                    if (!isRunning) journal.clearCheckpoints(id)
                }
            }

            "nativeControl" -> {
                val id = data?.get("id") as? String ?: return
                val command = data["command"] as? String ?: return
                handleNativeControl(id, command)
            }

            "stop" -> {
                stopService()
            }
        }
    }

    private suspend fun handleNativeControl(id: String, command: String) {
        synchronized(stateLock) { nativeActions++ }
        try {
            val journal = DownloadService.jobJournal()
            val job = journal.job(id) ?: return
            when (command) {
                "pause" -> {
                    journal.save(job + ("paused" to true))
                    synchronized(stateLock) {
                        if (runningIds.contains(id)) paused.add(id)
                        queue.removeAll { it["id"] == id }
                        queuedIds.remove(id)
                    }
                    emit("paused", notificationData(job))
                }

                "cancel" -> {
                    val isRunning = synchronized(stateLock) {
                        canceled.add(id)
                        queue.removeAll { it["id"] == id }
                        queuedIds.remove(id)
                        runningIds.contains(id)
                    }
                    journal.remove(id)
                    if (!isRunning) journal.clearCheckpoints(id)
                    writeResult(id, status = "canceled")
                    emit("canceled", notificationData(job))
                }

                "resume", "retry" -> {
                    val next = job + mapOf("paused" to false, "failed" to false)
                    journal.save(next)
                    deleteIfPresent(File(DownloadService.resultsDir(), "$id.json"))
                    synchronized(stateLock) { canceled.remove(id) }
                    queueJob(next)
                }
            }
            signalNetworkReady()
        } finally {
            synchronized(stateLock) { nativeActions-- }
            stopIfIdle()
        }
    }

    suspend fun restorePendingJobs() {
        try {
            val journal = DownloadService.jobJournal()
            val results = DownloadService.resultsDir()
            for (job in journal.pending()) {
                val id = job["id"] as? String ?: continue
                val marker = File(results, "$id.json")
                if (marker.exists()) {
                    val parsed = runCatching {
                        jsonToMap(JSONObject(marker.readText(Charsets.UTF_8)))
                    }.getOrNull()
                    if (parsed != null && parsed["status"] == "done") {
                        journal.remove(id)
                        emit("done", parsed)
                        continue
                    }
                }
                (job["parallel"] as? Number)?.toInt()?.let { parallelLimit = it }
                queueJob(job)
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun queueJob(job: Map<String, Any?>) {
        val id = job["id"] as? String
        if (id.isNullOrEmpty()) return
        val shouldReject = synchronized(stateLock) {
            if (canceled.contains(id) ||
                paused.contains(id) ||
                job["paused"] == true ||
                job["failed"] == true ||
                queuedIds.contains(id) ||
                runningIds.contains(id)
            ) {
                true
            } else {
                queuedIds.add(id)
                false
            }
        }
        if (shouldReject) return

        try {
            val journal = DownloadService.jobJournal()
            val wasCanceled = synchronized(stateLock) {
                if (canceled.contains(id)) {
                    queuedIds.remove(id)
                    true
                } else {
                    queue.addLast(job)
                    false
                }
            }
            if (wasCanceled) {
                journal.remove(id)
                return
            }
            emit("queued", notificationData(job))
            pump()
        } catch (_: Exception) {
            synchronized(stateLock) { queuedIds.remove(id) }
            runCatching { DownloadService.jobJournal().remove(id) }
            writeResult(id, status = "failed", error = "Could not queue download")
            emit("failed", mapOf("id" to id, "error" to "Could not queue download"))
        }
    }

    private fun pump() {
        val limit = parallelLimit.coerceIn(1, DownloadPrefs.PARALLEL_MAX)
        while (true) {
            val nextJob = synchronized(stateLock) {
                if (runningCount >= limit || queue.isEmpty()) {
                    null
                } else {
                    runningCount++
                    queue.removeFirst()
                }
            } ?: break
            scope.launch(Dispatchers.IO) {
                try {
                    runJob(nextJob)
                } finally {
                    synchronized(stateLock) { runningCount-- }
                    pump()
                    stopIfIdle()
                }
            }
        }
    }

    private suspend fun stopIfIdle() {
        if (!hasActiveWork()) {
            stopService()
        }
    }

    private suspend fun stopService() {
        DownloadServiceHooks.stopForegroundService?.invoke()
    }

    private suspend fun isOnline(): Boolean =
        try {
            DownloadServiceHooks.isOnline?.invoke() ?: true
        } catch (_: Exception) {
            true
        }

    private fun shouldStop(id: String): Boolean = synchronized(stateLock) {
        canceled.contains(id) || paused.contains(id)
    }

    private suspend fun runJob(job: Map<String, Any?>) {
        val id = job["id"] as String
        synchronized(stateLock) {
            queuedIds.remove(id)
            runningIds.add(id)
        }
        var journal: HlsDownloadJournal? = null
        try {
            journal = DownloadService.jobJournal()
            val current = journal.job(id)
            if (current == null || current["paused"] == true || current["failed"] == true) {
                return
            }
            if (synchronized(stateLock) { canceled.remove(id) }) {
                journal.remove(id)
                return
            }

            val url = job["url"] as String
            val rawHeaders = job["headers"] as? Map<*, *>
            val headers = rawHeaders?.entries?.associate { (k, v) ->
                k.toString() to v.toString()
            }.orEmpty()
            val outputPath = job["outputPath"] as String
            val quality = job["quality"] as? String ?: "best"
            val sharedSubDir = job["sharedSubDir"] as? String ?: DownloadService.SHARED_DIR
            val connections = (job["connections"] as? Number)?.toInt()
            val subtitleStem = job["subtitleStem"] as? String
            val rawSubs = (job["subtitles"] as? List<*>).orEmpty()
                .filterIsInstance<Map<*, *>>()
                .mapNotNull { raw ->
                    runCatching {
                        Subtitle(
                            url = raw["url"]?.toString() ?: return@runCatching null,
                            lang = raw["lang"]?.toString() ?: "und",
                            label = raw["label"]?.toString(),
                            format = raw["format"]?.toString(),
                            isDefault = raw["default"] == true,
                        )
                    }.getOrNull()
                }

            var subtitlesDeferred: Deferred<List<OfflineSubtitle>>? = null
            fun ensureSubtitles(): Deferred<List<OfflineSubtitle>> {
                subtitlesDeferred?.let { return it }
                return scope.async(Dispatchers.IO) {
                    if (subtitleStem == null || shouldStop(id)) return@async emptyList()
                    try {
                        val subDir = File(File(outputPath).parentFile ?: File("."), "subs")
                        downloadSubtitles(
                            client = client,
                            directory = subDir,
                            fileStem = subtitleStem,
                            url = url,
                            headers = headers,
                            subtitles = rawSubs,
                            fromHls = true,
                            canceled = { shouldStop(id) },
                        )
                    } catch (_: Exception) {
                        emptyList()
                    }
                }.also { subtitlesDeferred = it }
            }

            emit("downloading", notificationData(job))

            val startNs = System.nanoTime()
            var lastProgressMs = 0L
            var previousNetworkBytes = 0L
            val networkBytes = AtomicLong(0L)
            val verifiedBytes = AtomicLong(0L)
            var failReason: String? = null
            var attempt = 0

            val hlsRunner = DownloadServiceHooks.runHlsDownload
            while (true) {
                if (shouldStop(id)) break
                val nextNetwork = resetNetworkSignal()
                if (!isOnline()) {
                    emit("waitingForNetwork", mapOf("id" to id))
                    nextNetwork.await()
                    continue
                }
                if (hlsRunner == null) {
                    failReason = "HLS downloader unavailable"
                    break
                }
                verifiedBytes.set(0L)
                failReason = hlsRunner(
                    HlsDownloadRequest(
                        client = client,
                        url = url,
                        headers = headers,
                        outputPath = outputPath,
                        preferredQuality = quality,
                        connections = connections,
                        checkpointDirectory = journal.checkpoints(id),
                        onSegmentBytes = { bytes, cached ->
                            verifiedBytes.addAndGet(bytes)
                            if (!cached) networkBytes.addAndGet(bytes)
                        },
                        onProgress = { progress ->
                            val nowMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
                            val elapsed = nowMs - lastProgressMs
                            if (progress < 1.0 && elapsed < 1000L) return@HlsDownloadRequest
                            val netNow = networkBytes.get()
                            val speed = if (elapsed >= 500L) {
                                (netNow - previousNetworkBytes).toDouble() * 1000.0 / elapsed.toDouble()
                            } else {
                                null
                            }
                            previousNetworkBytes = netNow
                            lastProgressMs = nowMs
                            val payload = LinkedHashMap<String, Any?>(4).apply {
                                put("id", id)
                                put("progress", progress)
                                put("bytes", verifiedBytes.get())
                                if (speed != null && speed > 0.0) put("speed", speed)
                            }
                            emit(if (progress >= 1.0) "finalizing" else "progress", payload)
                        },
                        canceled = { shouldStop(id) },
                    ),
                )

                if (failReason == null || shouldStop(id)) break
                if (!isOnline()) continue
                val retryable = failReason.startsWith("segment ") ||
                    failReason == "playlist unreachable" ||
                    failReason == "init segment fetch failed"
                if (attempt >= 2 || !retryable) break
                emit("retrying", mapOf("id" to id))
                delay((2L shl attempt) * 1000L)
                attempt++
            }

            if (synchronized(stateLock) { canceled.remove(id) }) {
                journal.clearCheckpoints(id)
                emit("failed", mapOf("id" to id, "canceled" to true))
                return
            }
            val isPaused = synchronized(stateLock) { paused.contains(id) }
            if (isPaused || journal.job(id) == null) return

            if (failReason != null) {
                writeResult(id, status = "failed", error = failReason)
                journal.save(job + ("failed" to true))
                emit("failed", mapOf("id" to id, "error" to failReason))
                return
            }

            val savedSubtitles = ensureSubtitles().await()
            val subtitleRecords = savedSubtitles.map { it.toMap() }
            if (shouldStop(id) || journal.job(id) == null) return

            val customUri = job["customUri"] as? String
            var path = outputPath
            val nativeFinalization = job["keepPrivate"] is Boolean
            if (nativeFinalization) {
                emit("finalizing", mapOf("id" to id))
                path = finalizeAndroid(outputPath, job) {
                    synchronized(stateLock) { canceled.contains(id) }
                }
                if (synchronized(stateLock) { canceled.remove(id) }) {
                    journal.clearCheckpoints(id)
                    return
                }
            }

            if (!writeResult(
                    id = id,
                    status = "done",
                    filePath = path,
                    needsFinalize = !nativeFinalization,
                    subtitles = subtitleRecords,
                    customUri = customUri,
                    sharedSubDir = sharedSubDir,
                )
            ) {
                emit("retrying", mapOf("id" to id))
                return
            }

            journal.remove(id)
            journal.clearCheckpoints(id)

            if (nativeFinalization && path != outputPath) {
                deleteIfPresent(File(outputPath))
                val dot = outputPath.lastIndexOf('.')
                val remuxed = if (dot >= 0) "${outputPath.substring(0, dot)}.mp4" else "$outputPath.mp4"
                if (path != remuxed) deleteIfPresent(File(remuxed))
                deleteIfPresent(File("$outputPath.mediastore"))
                deleteIfPresent(File("$remuxed.mediastore"))
                deleteIfPresent(File("$outputPath$HLS_AUDIO_SUFFIX"))
            }

            emit(
                "done",
                linkedMapOf(
                    "id" to id,
                    "filePath" to path,
                    "needsFinalize" to !nativeFinalization,
                    "subtitles" to subtitleRecords,
                    "customUri" to customUri,
                    "sharedSubDir" to sharedSubDir,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            if (synchronized(stateLock) { canceled.remove(id) }) {
                journal?.clearCheckpoints(id)
                emit("failed", mapOf("id" to id, "canceled" to true))
            } else if (!synchronized(stateLock) { paused.contains(id) }) {
                writeResult(id, status = "failed", error = "Background download stopped")
                journal?.remove(id)
                emit("failed", mapOf("id" to id, "error" to "Background download stopped"))
            }
        } finally {
            val wasPaused = synchronized(stateLock) {
                runningIds.remove(id)
                paused.remove(id)
            }
            if (wasPaused) {
                restorePendingJobs()
            }
        }
    }

    private suspend fun finalizeAndroid(
        input: String,
        job: Map<String, Any?>,
        isCanceled: () -> Boolean,
    ): String {
        val dot = input.lastIndexOf('.')
        val stem = if (dot >= 0) input.substring(0, dot) else input
        val output = "$stem.mp4"
        val partial = File("$output.part")
        val audio = File("$input$HLS_AUDIO_SUFFIX")
        val separateAudio = audio.exists()
        var local = input

        val remuxer = DownloadServiceHooks.remuxTsToMp4
        val remuxed = if (remuxer != null) {
            remuxer(input, partial.path, if (separateAudio) audio.path else null)
        } else {
            false
        }
        if (isCanceled()) {
            deleteIfPresent(partial)
            deleteIfPresent(File(input))
            deleteIfPresent(audio)
            return input
        }
        if (remuxed) {
            withContext(Dispatchers.IO) {
                val outFile = File(output)
                if (!partial.renameTo(outFile)) {
                    if (outFile.exists()) outFile.delete()
                    partial.renameTo(outFile)
                }
            }
            local = output
        } else if (separateAudio) {
            throw IOException("Could not preserve the separate audio track")
        }

        val customUri = job["customUri"] as? String
        val subDir = job["sharedSubDir"] as? String ?: DownloadService.SHARED_DIR
        return try {
            when (
                videoDestination(
                    keepPrivate = job["keepPrivate"] as? Boolean ?: false,
                    locationUri = customUri,
                )
            ) {
                VideoDestination.PRIVATE_STORAGE -> local
                VideoDestination.DETECTED_VOLUME -> {
                    val dir = File("$customUri/$subDir")
                    withContext(Dispatchers.IO) {
                        if (!dir.exists()) dir.mkdirs()
                        val source = File(local)
                        val target = File(dir, source.name)
                        if (target.exists()) return@withContext local
                        val staging = File("${target.path}.part")
                        try {
                            source.copyTo(staging, overwrite = true)
                            if (isCanceled()) return@withContext local
                            if (!staging.renameTo(target)) {
                                if (target.exists()) target.delete()
                                staging.renameTo(target)
                            }
                            target.path
                        } finally {
                            deleteIfPresent(staging)
                        }
                    }
                }

                VideoDestination.SAF_TREE -> {
                    val saf = DownloadServiceHooks.exportToSafTree
                    if (saf != null && customUri != null) saf(local, customUri) ?: local else local
                }

                VideoDestination.PUBLIC_DOWNLOADS -> {
                    val pub = DownloadServiceHooks.exportToPublicDownloads
                    pub?.invoke(local, subDir) ?: local
                }
            }
        } catch (_: Exception) {
            // Keep a playable private copy if the chosen destination disappears.
            local
        } finally {
            if (isCanceled() && local != input) {
                deleteIfPresent(File(local))
            }
        }
    }

    private fun resetNetworkSignal(): CompletableDeferred<Unit> {
        val current = networkChange
        if (!current.isCompleted) return current
        val fresh = CompletableDeferred<Unit>()
        networkChange = fresh
        return fresh
    }

    private fun signalNetworkReady() {
        val current = networkChange
        if (!current.isCompleted) {
            current.complete(Unit)
        }
    }

    private fun emit(method: String, data: Map<String, Any?>) {
        service.emitEvent(method, data)
    }

    private fun notificationData(job: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        "id" to job["id"],
        "title" to job["showTitle"],
        "subtitle" to (job["notificationSubtitle"] ?: job["label"]),
    )

    /**
     * Persist a completion marker reconciled on next launch (covers downloads
     * finished while the UI process died).
     */
    private suspend fun writeResult(
        id: String,
        status: String,
        filePath: String? = null,
        error: String? = null,
        needsFinalize: Boolean = false,
        customUri: String? = null,
        sharedSubDir: String? = null,
        subtitles: List<Map<String, Any?>> = emptyList(),
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = DownloadService.resultsDir()
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, "$id.json")
            val partial = File("${f.path}.tmp")
            val payload = JSONObject()
                .put("id", id)
                .put("status", status)
                .put("filePath", filePath ?: JSONObject.NULL)
                .put("error", error ?: JSONObject.NULL)
                .put("needsFinalize", needsFinalize)
                .put("customUri", customUri ?: JSONObject.NULL)
                .put("sharedSubDir", sharedSubDir ?: JSONObject.NULL)
                .put("subtitles", listToJson(subtitles))
            partial.writeText(payload.toString(), Charsets.UTF_8)
            if (!partial.renameTo(f)) {
                if (f.exists()) f.delete()
                partial.renameTo(f)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun deleteIfPresent(file: File) = withContext(Dispatchers.IO) {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    companion object {
        private const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Zangetsu) Chrome/120.0"

        private fun mapToJson(map: Map<*, *>): JSONObject {
            val obj = JSONObject()
            for ((k, v) in map) {
                if (k != null) obj.put(k.toString(), valueToJson(v))
            }
            return obj
        }

        private fun listToJson(list: List<*>): JSONArray = JSONArray().apply {
            for (item in list) put(valueToJson(item))
        }

        private fun valueToJson(value: Any?): Any = when (value) {
            null -> JSONObject.NULL
            is Map<*, *> -> mapToJson(value)
            is List<*> -> listToJson(value)
            else -> value
        }

        private fun jsonToMap(obj: JSONObject): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = jsonToValue(obj.opt(k))
            }
            return out
        }

        private fun jsonToValue(value: Any?): Any? = when (value) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonToMap(value)
            is JSONArray -> List(value.length()) { i -> jsonToValue(value.opt(i)) }
            else -> value
        }
    }
}
