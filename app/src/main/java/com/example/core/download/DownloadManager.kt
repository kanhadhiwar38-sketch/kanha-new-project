/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import com.example.core.models.AudioKind
import com.example.core.models.Episode
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.repository.CatalogueRepository
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Owns offline video downloads:
 *  - Direct HTTP MP4/MKV sources via [DirectDownloadEngine]
 *  - HLS (`m3u8`) streams via [DownloadService] + [HlsDownloader] + TS->MP4 remux
 *  - Torrent (`magnet`/`.torrent`) sources via [TorrentDownloadClient]
 *
 * Persists [DownloadRecord] entries in the `downloads` [SafeBox] and exposes
 * live [StateFlow] streams for the UI.
 */
class DownloadManager(
    private val repo: CatalogueRepository,
    private val downloadPrefs: DownloadPrefs = DownloadPrefs(),
    private val torrentSvc: TorrentDownloadClient? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val engine = DirectDownloadEngine(scope)
    private val recordsLock = Any()
    private val records = LinkedHashMap<String, DownloadRecord>()
    private val tasks = ConcurrentHashMap<String, DirectDownloadTask>()
    private val candidates = ConcurrentHashMap<String, MutableList<VideoSource>>()
    private val directFinalizing = ConcurrentHashMap.newKeySet<String>()
    private val directNotificationAt = ConcurrentHashMap<String, Long>()
    private val sweeping = ConcurrentHashMap.newKeySet<String>()

    /** Latest torrent-download progress per id, kept out of Hive persistence. */
    val torrentProgress: MutableMap<String, TorrentDownloadProgress> = ConcurrentHashMap()

    private var directRecoveryJob: Deferred<Unit>? = null
    private var hlsRecoveryJob: Deferred<Unit>? = null
    private val listenerJobs = mutableListOf<Job>()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _recordsFlow = MutableStateFlow<List<DownloadRecord>>(emptyList())
    val recordsFlow: StateFlow<List<DownloadRecord>> = _recordsFlow.asStateFlow()

    private val subtitlePublisher = ExternalSubtitlePublisher(
        client = client,
        downloadPrefs = downloadPrefs,
        recordReader = { id -> synchronized(recordsLock) { records[id] } },
        recordWriter = { rec -> putRecord(rec) },
        deleteMediaFile = { path -> deleteMediaFile(path) },
        isCanceled = { id -> isCanceled(id) },
        notifyChanged = { notifyChanged() },
    )

    // ── Lifecycle ────────────────────────────────────────────────────────────

    fun setup() {
        synchronized(recordsLock) {
            records.clear()
            for (raw in box.values) {
                if (raw is Map<*, *>) {
                    val rec = DownloadRecord.fromMap(raw)
                    records[rec.id] = rec
                }
            }
        }
        notifyChanged()

        engine.maxConcurrent = downloadPrefs.parallelDownloads
        listenerJobs.forEach { it.cancel() }
        listenerJobs.clear()

        listenerJobs += scope.launch {
            engine.updates.collect { update -> onDirectUpdate(update) }
        }
        listenBackgroundService()
        listenTorrentDownloads()

        val unresolved = synchronized(recordsLock) {
            records.values.filter {
                !it.isTorrent &&
                    (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RESOLVING)
            }
        }
        scope.launch { publishPreviouslyDownloadedSubtitles() }
        scope.launch { restoreUnresolvedDownloads(unresolved) }
    }

    fun dispose() {
        listenerJobs.forEach { it.cancel() }
        listenerJobs.clear()
        engine.shutdown()
    }

    /** Apply a new parallel download limit live to BOTH direct and HLS queues. */
    fun setParallel(n: Int) {
        val v = n.coerceIn(DownloadPrefs.PARALLEL_MIN, DownloadPrefs.PARALLEL_MAX)
        engine.maxConcurrent = v
        engine.advanceQueue()
        runCatching { DownloadService.instance.invoke("setParallel", mapOf("n" to v)) }
    }

    private suspend fun publishPreviouslyDownloadedSubtitles() {
        val snapshot = synchronized(recordsLock) { records.values.toList() }
        for (rec in snapshot) {
            if (rec.status == DownloadStatus.DONE &&
                rec.filePath != null &&
                rec.subtitles.any { it.publicPath == null }
            ) {
                subtitlePublisher.publishExternalSubtitles(rec, safe(rec.showTitle))
            }
        }
    }

    private fun restoreDirectDownloads(): Deferred<Unit> = synchronized(recordsLock) {
        directRecoveryJob ?: scope.async(Dispatchers.IO) {
            try {
                val journal = DownloadService.directJournal()
                for (job in journal.pending()) {
                    val id = job["id"] as? String ?: continue
                    val record = synchronized(recordsLock) { records[id] }
                    if (record == null ||
                        record.status == DownloadStatus.CANCELED ||
                        record.status == DownloadStatus.DONE ||
                        record.status == DownloadStatus.FAILED
                    ) {
                        journal.remove(id)
                        continue
                    }
                    if (tasks.containsKey(id) || directFinalizing.contains(id)) continue
                    val rawTask = job["task"] as? Map<*, *> ?: continue
                    val task = DirectDownloadTask.fromJsonMap(rawTask) ?: continue
                    if (task.taskId != id) continue
                    tasks[id] = task
                    if (record.status != DownloadStatus.PAUSED) {
                        engine.enqueue(task)
                    }
                }
            } catch (e: Exception) {
                AppLogger.instance.log(
                    "[download.recovery] direct recovery failed (${e.javaClass.simpleName})",
                    level = "W",
                )
            }
        }.also { directRecoveryJob = it }
    }

    private suspend fun restoreUnresolvedDownloads(unresolved: List<DownloadRecord>) {
        coroutineScope {
            awaitAll(
                async { reconcileBackgroundResults() },
                async { restoreDirectDownloads().await() },
            )
        }
        if (unresolved.isEmpty()) return
        try {
            val journal = DownloadService.jobJournal()
            for (record in unresolved) {
                val current = synchronized(recordsLock) { records[record.id] }
                if (current !== record ||
                    tasks.containsKey(record.id) ||
                    journal.job(record.id) != null
                ) {
                    continue
                }
                resolveAndEnqueue(record)
            }
        } catch (e: Exception) {
            AppLogger.instance.log(
                "[download.recovery] source recovery failed (${e.javaClass.simpleName})",
                level = "W",
            )
        }
    }

    private suspend fun forgetDirectJob(id: String) {
        runCatching { DownloadService.directJournal().remove(id) }
    }

    private fun listenBackgroundService() {
        val svc = DownloadService.instance
        listenerJobs += scope.launch {
            svc.on("progress").collect { d ->
                val id = d?.get("id") as? String ?: return@collect
                val rec = synchronized(recordsLock) { records[id] } ?: return@collect
                if (rec.status == DownloadStatus.CANCELED ||
                    rec.status == DownloadStatus.PAUSED ||
                    rec.status == DownloadStatus.DONE
                ) {
                    return@collect
                }
                val p = (d["progress"] as? Number)?.toDouble() ?: rec.progress
                putRecord(rec.copy(status = DownloadStatus.DOWNLOADING, progress = p))
                notifyChanged()
            }
        }
        val trackedStatuses = listOf(
            DownloadStatus.QUEUED,
            DownloadStatus.PAUSED,
            DownloadStatus.CANCELED,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.FINALIZING,
            DownloadStatus.WAITING_FOR_NETWORK,
            DownloadStatus.RETRYING,
        )
        for (status in trackedStatuses) {
            listenerJobs += scope.launch {
                svc.on(status.wireName).collect { d ->
                    val id = d?.get("id") as? String ?: return@collect
                    val rec = synchronized(recordsLock) { records[id] } ?: return@collect
                    if (isCanceled(rec.id) ||
                        rec.status == DownloadStatus.DONE ||
                        (rec.status == DownloadStatus.PAUSED &&
                            status != DownloadStatus.QUEUED &&
                            status != DownloadStatus.CANCELED)
                    ) {
                        return@collect
                    }
                    putRecord(rec.copy(status = status))
                    notifyChanged()
                }
            }
        }
        listenerJobs += scope.launch {
            svc.on("done").collect { d ->
                val id = d?.get("id") as? String ?: return@collect
                val rec = synchronized(recordsLock) { records[id] } ?: return@collect
                if (rec.status == DownloadStatus.CANCELED || rec.status == DownloadStatus.DONE) {
                    return@collect
                }
                applyHlsSubtitles(rec, d["subtitles"])
                candidates.remove(id)
                var path = d["filePath"] as? String
                if (path != null && d["needsFinalize"] == true) {
                    val latest = synchronized(recordsLock) { records[id] } ?: rec
                    putRecord(latest.copy(status = DownloadStatus.FINALIZING))
                    notifyChanged()
                    val finalized = finalizeHls(
                        tsPath = path,
                        customUri = d["customUri"] as? String,
                        subDir = d["sharedSubDir"] as? String,
                    )
                    if (finalized != null) path = finalized
                }
                markDone(rec, path)
                notifyChanged()
            }
        }
        listenerJobs += scope.launch {
            svc.on("failed").collect { d ->
                val id = d?.get("id") as? String ?: return@collect
                val rec = synchronized(recordsLock) { records[id] } ?: return@collect
                if (d["canceled"] == true) return@collect
                val err = d["error"] as? String ?: "Download failed"
                AppLogger.instance.log(
                    "[download] HLS failed — ${rec.showTitle} · ${rec.episodeTitle} [${rec.quality}]: $err",
                    level = "E",
                )
                if (tryNext(rec)) return@collect
                putRecord(rec.copy(status = DownloadStatus.FAILED, error = err))
                notifyChanged()
            }
        }
    }

    private fun applyHlsSubtitles(record: DownloadRecord, encoded: Any?) {
        if (encoded !is List<*> || encoded.isEmpty() || record.subtitles.isNotEmpty()) return
        val subtitles = encoded
            .filterIsInstance<Map<*, *>>()
            .map { OfflineSubtitle.fromMap(it) }
            .filter { it.path.isNotEmpty() }
        if (subtitles.isNotEmpty()) {
            putRecord(record.copy(subtitles = subtitles))
        }
    }

    private fun listenTorrentDownloads() {
        val svc = torrentSvc ?: return
        listenerJobs += scope.launch {
            svc.events().collect { p ->
                val rec = synchronized(recordsLock) { records[p.id] } ?: return@collect
                if (rec.status == DownloadStatus.CANCELED) return@collect
                torrentProgress[p.id] = p
                when (p.status) {
                    "done" -> {
                        candidates.remove(p.id)
                        markDone(rec, p.filePath)
                    }
                    "failed" -> putRecord(
                        rec.copy(
                            status = DownloadStatus.FAILED,
                            error = p.error ?: "Torrent download failed",
                        ),
                    )
                    "paused" -> putRecord(rec.copy(status = DownloadStatus.PAUSED))
                    "canceled" -> putRecord(
                        rec.copy(status = DownloadStatus.CANCELED, progress = 0.0),
                    )
                    else -> putRecord(
                        rec.copy(
                            status = DownloadStatus.DOWNLOADING,
                            progress = p.progress,
                        ),
                    )
                }
                notifyChanged()
            }
        }
    }

    suspend fun reconcileBackgroundResults() {
        val existing = synchronized(recordsLock) { hlsRecoveryJob }
        if (existing != null) {
            existing.await()
            return
        }
        val job = scope.async(Dispatchers.IO) {
            try {
                recoverBackgroundHlsJobs()
            } finally {
                synchronized(recordsLock) { hlsRecoveryJob = null }
            }
        }
        synchronized(recordsLock) { hlsRecoveryJob = job }
        job.await()
    }

    private suspend fun reconcileServiceResults() {
        try {
            val dir = DownloadService.resultsDir()
            val files = withContext(Dispatchers.IO) {
                if (!dir.exists()) emptyList()
                else dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
            }
            for (entity in files) {
                try {
                    val text = withContext(Dispatchers.IO) { entity.readText(Charsets.UTF_8) }
                    val m = JSONObject(text)
                    val id = m.opt("id") as? String
                    val rec = id?.let { synchronized(recordsLock) { records[it] } }
                    if (rec != null &&
                        rec.status != DownloadStatus.DONE &&
                        rec.status != DownloadStatus.CANCELED
                    ) {
                        when (m.opt("status") as? String) {
                            "done" -> {
                                applyHlsSubtitles(rec, jsonArrayToList(m.optJSONArray("subtitles")))
                                candidates.remove(id)
                                var path = m.opt("filePath") as? String
                                if (path != null && m.optBoolean("needsFinalize", false)) {
                                    val latest = synchronized(recordsLock) { records[id] } ?: rec
                                    putRecord(latest.copy(status = DownloadStatus.FINALIZING))
                                    notifyChanged()
                                    val finalized = finalizeHls(
                                        tsPath = path,
                                        customUri = m.opt("customUri") as? String,
                                        subDir = m.opt("sharedSubDir") as? String,
                                    )
                                    if (finalized != null) path = finalized
                                }
                                markDone(rec, path)
                            }
                            "canceled" -> putRecord(
                                rec.copy(status = DownloadStatus.CANCELED, progress = 0.0),
                            )
                            "failed" -> {
                                val err = (m.opt("error") as? String) ?: "Download failed"
                                AppLogger.instance.log(
                                    "[download] HLS failed (finished offline) — ${rec.showTitle} · ${rec.episodeTitle}: $err",
                                    level = "E",
                                )
                                putRecord(rec.copy(status = DownloadStatus.FAILED, error = err))
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                withContext(Dispatchers.IO) { runCatching { entity.delete() } }
            }
            notifyChanged()
        } catch (_: Exception) {
        }
    }

    private suspend fun recoverBackgroundHlsJobs() {
        reconcileServiceResults()
        try {
            val journal = DownloadService.jobJournal()
            var hasPendingJobs = false
            for (job in journal.pending()) {
                val id = job["id"] as? String
                val rec = id?.let { synchronized(recordsLock) { records[it] } }
                if (rec == null ||
                    rec.isTorrent ||
                    rec.status == DownloadStatus.DONE ||
                    rec.status == DownloadStatus.CANCELED ||
                    rec.status == DownloadStatus.UNSUPPORTED
                ) {
                    if (id != null) journal.remove(id)
                    continue
                }
                if (job["paused"] != true && job["failed"] != true) {
                    hasPendingJobs = true
                }
            }
            if (!hasPendingJobs) return
            val service = DownloadService.instance
            if (service.isRunning()) {
                service.invoke("sync")
            } else {
                service.startService()
            }
        } catch (e: Exception) {
            AppLogger.instance.log(
                "[download.recovery] could not resume HLS jobs (${e.javaClass.simpleName})",
                level = "W",
            )
        }
    }

    // ── Reads ────────────────────────────────────────────────────────────────

    val all: List<DownloadRecord>
        get() = synchronized(recordsLock) {
            records.values.sortedByDescending { it.createdAt }
        }

    val byShow: Map<String, List<DownloadRecord>>
        get() {
            val out = LinkedHashMap<String, MutableList<DownloadRecord>>()
            for (r in all) {
                out.getOrPut(r.showId) { mutableListOf() }.add(r)
            }
            return out
        }

    fun recordFor(sourceId: String, showId: String, episodeId: String): DownloadRecord? =
        synchronized(recordsLock) { records[idFor(sourceId, showId, episodeId)] }

    /**
     * Finished download for this episode — checks exact key first, then matching
     * episode URL, then MAL id + episode number. Title-only matching is absent
     * so remakes never collide.
     */
    suspend fun finishedForEpisode(
        sourceId: String,
        showId: String,
        episodeId: String,
        episodeUrl: String? = null,
        malId: Int? = null,
        episodeNumber: Double? = null,
    ): DownloadRecord? {
        val exact = recordFor(sourceId, showId, episodeId)
        if (exact != null && filePresent(exact)) return exact

        val candidateList = mutableListOf<DownloadRecord>()
        synchronized(recordsLock) {
            for (r in records.values) {
                if (r.status != DownloadStatus.DONE) continue
                if (!episodeUrl.isNullOrEmpty() && r.episodeUrl == episodeUrl) {
                    candidateList.add(0, r)
                    continue
                }
                if (malId != null && r.malId == malId &&
                    episodeNumber != null && r.episodeNumber == episodeNumber
                ) {
                    candidateList.add(r)
                }
            }
        }
        for (r in candidateList) {
            if (filePresent(r)) return r
        }
        return null
    }

    suspend fun filePresent(rec: DownloadRecord): Boolean {
        if (rec.status != DownloadStatus.DONE) return false
        val fp = rec.filePath
        if (fp.isNullOrEmpty()) return false
        return try {
            if (isUriPath(fp)) {
                DownloadManagerHooks.documentExists?.invoke(fp) ?: true
            } else {
                withContext(Dispatchers.IO) { File(fp).exists() }
            }
        } catch (_: Exception) {
            false
        }
    }

    // ── Enqueue ──────────────────────────────────────────────────────────────

    suspend fun enqueueEpisodes(
        sourceId: String,
        showId: String,
        showTitle: String,
        cover: String? = null,
        coverHeaders: Map<String, String>? = null,
        showUrl: String,
        category: String,
        quality: String,
        episodes: List<Episode>,
        nowMs: Long,
        malId: Int? = null,
    ) {
        runCatching { DownloadManagerHooks.requestNotificationPermission?.invoke() }
        val ordered = episodes.sortedWith(
            compareBy<Episode>({ it.season ?: 0 }, { it.number ?: 0.0 }),
        )
        val pending = mutableListOf<DownloadRecord>()
        for (ep in ordered) {
            val id = idFor(sourceId, showId, ep.id)
            val existing = synchronized(recordsLock) { records[id] }
            if (existing != null && (existing.status == DownloadStatus.DONE || existing.isActive)) {
                continue
            }
            val rec = DownloadRecord(
                id = id,
                sourceId = sourceId,
                showId = showId,
                showTitle = showTitle,
                cover = cover,
                coverHeaders = coverHeaders,
                showUrl = showUrl,
                episodeId = ep.id,
                episodeUrl = ep.url,
                episodeNumber = ep.number,
                episodeSeason = ep.season,
                episodeTitle = ep.title,
                episodeThumbnail = ep.thumbnail,
                category = category,
                quality = quality,
                malId = malId,
                createdAt = nowMs,
            )
            putRecord(rec)
            pending.add(rec)
        }
        notifyChanged()
        for (rec in pending) {
            resolveAndEnqueue(rec)
        }
    }

    suspend fun enqueueSource(
        sourceId: String,
        showId: String,
        showTitle: String,
        cover: String? = null,
        coverHeaders: Map<String, String>? = null,
        showUrl: String,
        category: String,
        episode: Episode,
        source: VideoSource,
        qualityLabel: String,
        nowMs: Long,
        malId: Int? = null,
        fallbacks: List<VideoSource> = emptyList(),
    ) {
        runCatching { DownloadManagerHooks.requestNotificationPermission?.invoke() }
        val id = idFor(sourceId, showId, episode.id)
        val replacing = synchronized(recordsLock) { records[id] }
        if (replacing?.isActive == true) return
        val outgoing = if (!replacing?.filePath.isNullOrEmpty()) {
            replacing?.filePath
        } else {
            replacing?.supersededPath
        }
        val rec = DownloadRecord(
            id = id,
            sourceId = sourceId,
            showId = showId,
            showTitle = showTitle,
            cover = cover,
            coverHeaders = coverHeaders,
            showUrl = showUrl,
            episodeId = episode.id,
            episodeUrl = episode.url,
            episodeNumber = episode.number,
            episodeSeason = episode.season,
            episodeTitle = episode.title,
            episodeThumbnail = episode.thumbnail,
            category = category,
            quality = qualityLabel,
            malId = malId,
            supersededPath = outgoing,
            createdAt = nowMs,
        )
        putRecord(rec)
        notifyChanged()
        candidates[rec.id] = buildList {
            add(source)
            fallbacks.filterTo(this) { it.url != source.url }
        }.toMutableList()
        enqueueTaskFor(rec, source)
    }

    private suspend fun resolveAndEnqueue(rec: DownloadRecord) {
        putRecord(rec.copy(status = DownloadStatus.RESOLVING))
        notifyChanged()
        try {
            val sources = repo.sources(rec.episodeUrl, sourceId = rec.sourceId)
            if (isCanceled(rec.id)) return
            val ranked = ranked(sources, rec.quality, category = rec.category)
            if (ranked.isEmpty()) {
                if (tryAnotherSource(rec) || isCanceled(rec.id)) return
                AppLogger.instance.log(
                    "[download] no downloadable source — ${rec.showTitle} · ${rec.episodeTitle} (${sources.size} source(s), all DASH/unusable)",
                    level = "E",
                )
                putRecord(
                    rec.copy(
                        status = DownloadStatus.UNSUPPORTED,
                        error = "No downloadable (non-HLS) source",
                    ),
                )
                notifyChanged()
                return
            }
            candidates[rec.id] = ranked.toMutableList()
            enqueueTaskFor(rec, ranked.first())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isCanceled(rec.id)) return
            AppLogger.instance.log("download resolve failed (${rec.showTitle}): $e", level = "E")
            putRecord(rec.copy(status = DownloadStatus.FAILED, error = "Resolve failed"))
            notifyChanged()
        }
    }

    private suspend fun tryNext(rec: DownloadRecord): Boolean {
        if (isCanceled(rec.id)) return true
        val cands = candidates[rec.id]
        if (cands != null && cands.size > 1) {
            cands.removeAt(0)
            if (cands.isNotEmpty()) {
                putRecord(rec.copy(status = DownloadStatus.RESOLVING, progress = 0.0))
                notifyChanged()
                enqueueTaskFor(rec, cands.first())
                return true
            }
        }
        val found = tryAnotherSource(rec)
        return found || isCanceled(rec.id)
    }

    private suspend fun tryAnotherSource(rec: DownloadRecord): Boolean {
        val isZ = DownloadManagerHooks.isZmodeUrl?.invoke(rec.episodeUrl) ?: false
        val sweeper = DownloadManagerHooks.sweepAlternateSource
        if (!isZ || sweeper == null) return false
        if (!sweeping.add(rec.id)) return false
        return try {
            val next = sweeper(rec.episodeUrl) { streams ->
                sourcesForDownloadCategory(streams, rec.category).any { !isDash(it) }
            } ?: return false
            if (isCanceled(rec.id)) return true
            val ranked = ranked(next.streams, rec.quality, category = rec.category)
            if (ranked.isEmpty()) return false
            AppLogger.instance.log(
                "[download] ${rec.showTitle} · ${rec.episodeTitle}: swept past the undownloadable sources to ${next.sourceId}",
            )
            candidates[rec.id] = ranked.toMutableList()
            putRecord(rec.copy(status = DownloadStatus.RESOLVING, progress = 0.0))
            notifyChanged()
            enqueueTaskFor(rec, ranked.first())
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isCanceled(rec.id)) return true
            AppLogger.instance.log("download: no downloadable source for ${rec.showTitle}: $e", level = "E")
            false
        } finally {
            sweeping.remove(rec.id)
        }
    }

    private suspend fun enqueueTaskFor(rec: DownloadRecord, source: VideoSource) {
        if (isCanceled(rec.id)) return
        if (isHls(source)) {
            startHlsDownload(rec, source)
            return
        }
        scope.launch {
            subtitlePublisher.fetchSubtitles(rec, source, isHls = false, safeTitle = safe(rec.showTitle))
        }
        if (isTorrentSource(source)) {
            startTorrentDownload(rec, source)
            return
        }
        val epNum = rec.episodeNumber?.toInt()?.toString().orEmpty()
        val filename = "${safe(rec.showTitle)}_E${epNum}_${safe(rec.quality)}${ext(source.url)}"
        val displayName = "${rec.showTitle} · E$epNum"
        val headers = source.headers.orEmpty()
        val safUri = if (
            videoDestination(
                keepPrivate = downloadPrefs.keepPrivate,
                locationUri = downloadPrefs.locationUri,
            ) == VideoDestination.SAF_TREE
        ) {
            downloadPrefs.locationUri
        } else {
            null
        }
        val task = DirectDownloadTask(
            taskId = rec.id,
            url = source.url,
            filename = filename,
            headers = headers,
            directory = "$SHARED_DIR/${safe(rec.showTitle)}/.direct/${rec.id}/${rec.createdAt}",
            safTreeUri = safUri,
            displayName = displayName,
            retries = 5,
        )

        restoreDirectDownloads().await()
        if (isCanceled(rec.id)) return
        val journal = DownloadService.directJournal()
        journal.save(DirectDownloadEngine.journalEntryJson(rec.id, task))
        if (isCanceled(rec.id)) {
            journal.remove(rec.id)
            return
        }
        tasks[rec.id] = task
        putRecord(rec.copy(status = DownloadStatus.QUEUED, progress = 0.0))
        notifyChanged()
        engine.enqueue(task)
    }

    private suspend fun startHlsDownload(rec: DownloadRecord, source: VideoSource) {
        putRecord(rec.copy(status = DownloadStatus.DOWNLOADING, progress = 0.0))
        notifyChanged()
        var journal: HlsDownloadJournal? = null
        try {
            val docs = DownloadService.documentsDirectory()
            val safeShow = safe(rec.showTitle)
            val dir = File(docs, "$SHARED_DIR/$safeShow/.hls/${rec.id}/${rec.createdAt}")
            withContext(Dispatchers.IO) { dir.mkdirs() }
            val epNum = rec.episodeNumber?.toInt()?.toString().orEmpty()
            val outputPath = File(dir, "${safeShow}_E${epNum}_${safe(rec.quality)}.ts").absolutePath
            val job = linkedMapOf<String, Any?>(
                "id" to rec.id,
                "url" to source.url,
                "headers" to source.headers.orEmpty(),
                "outputPath" to outputPath,
                "quality" to rec.quality,
                "label" to "E$epNum",
                "showTitle" to rec.showTitle,
                "sharedSubDir" to "$SHARED_DIR/$safeShow",
                "customUri" to downloadPrefs.locationUri,
                "keepPrivate" to downloadPrefs.keepPrivate,
                "notificationSubtitle" to notificationSubtitle(rec),
                "subtitles" to source.subtitles.map { it.toJson() },
                "subtitleStem" to "${safeShow}_E$epNum",
                "parallel" to downloadPrefs.parallelDownloads,
                "connections" to downloadPrefs.connectionsPerDownload,
            )
            journal = DownloadService.jobJournal()
            val oldResult = File(DownloadService.resultsDir(), "${rec.id}.json")
            withContext(Dispatchers.IO) { if (oldResult.exists()) oldResult.delete() }
            journal.save(job)
            if (isCanceled(rec.id)) {
                journal.remove(rec.id)
                return
            }
            val service = DownloadService.instance
            if (service.isRunning()) {
                service.invoke("download", job)
            } else if (!service.startService()) {
                if (isCanceled(rec.id)) return
                putRecord(rec.copy(status = DownloadStatus.QUEUED))
                notifyChanged()
            } else {
                service.invoke("download", job)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            runCatching { journal?.remove(rec.id) }
            if (isCanceled(rec.id)) return
            if (tryNext(rec)) return
            putRecord(rec.copy(status = DownloadStatus.FAILED, error = "Couldn't start download"))
            notifyChanged()
        }
    }

    private suspend fun remuxToMp4(input: String, output: String): Boolean {
        val audioFile = File("$input$HLS_AUDIO_SUFFIX")
        val hasAudio = withContext(Dispatchers.IO) { audioFile.exists() }
        val remuxer = DownloadManagerHooks.remuxTsToMp4 ?: DownloadServiceHooks.remuxTsToMp4
            ?: return false
        return try {
            var ok = withTimeoutOrNull(REMUX_TIMEOUT_MS) {
                remuxer(input, output, if (hasAudio) audioFile.absolutePath else null)
            } ?: false
            if (!ok && hasAudio) {
                AppLogger.instance.log("[dl] remux with separate audio failed, retrying without")
                ok = withTimeoutOrNull(REMUX_TIMEOUT_MS) {
                    remuxer(input, output, null)
                } ?: false
            }
            ok
        } catch (_: Exception) {
            false
        } finally {
            if (hasAudio) {
                withContext(Dispatchers.IO) { runCatching { audioFile.delete() } }
            }
        }
    }

    suspend fun listDownloadVolumes(): List<DownloadVolumeInfo> =
        try {
            DownloadManagerHooks.listDownloadVolumes?.invoke() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

    private suspend fun finalizeHls(
        tsPath: String,
        customUri: String? = null,
        subDir: String? = null,
    ): String? {
        val dir = subDir ?: SHARED_DIR
        val dest = videoDestination(
            keepPrivate = downloadPrefs.keepPrivate,
            locationUri = customUri,
        )
        if (dest == VideoDestination.DETECTED_VOLUME && !customUri.isNullOrEmpty()) {
            return try {
                val destDir = File("$customUri/$dir")
                withContext(Dispatchers.IO) { destDir.mkdirs() }
                val mp4 = File(destDir, withExt(File(tsPath).name, "mp4")).absolutePath
                if (remuxToMp4(tsPath, mp4)) {
                    withContext(Dispatchers.IO) { runCatching { File(tsPath).delete() } }
                    mp4
                } else {
                    moveToVolume(tsPath, customUri, dir) ?: tsPath
                }
            } catch (_: Exception) {
                tsPath
            }
        }

        var publish = tsPath
        val mp4 = withExt(tsPath, "mp4")
        val remuxed = mp4 != tsPath && remuxToMp4(tsPath, mp4)
        AppLogger.instance.log("[dl] HLS finalize: ${if (remuxed) "remuxed to mp4" else "kept .ts"}")
        if (remuxed) {
            publish = mp4
            withContext(Dispatchers.IO) { runCatching { File(tsPath).delete() } }
        }

        if (dest == VideoDestination.SAF_TREE && !customUri.isNullOrEmpty()) {
            return DownloadManagerHooks.moveIntoSafTree?.invoke(
                publish,
                customUri,
                File(publish).name,
                "video/mp4",
            ) ?: publish
        }
        if (dest != VideoDestination.PUBLIC_DOWNLOADS) {
            return publish
        }
        return try {
            DownloadManagerHooks.moveFileToSharedDownloads?.invoke(publish, dir, "video/mp4")
                ?: publish
        } catch (_: Exception) {
            publish
        }
    }

    private suspend fun moveToVolume(
        localPath: String,
        volumeBase: String,
        subDir: String,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val dir = File("$volumeBase/$subDir")
            dir.mkdirs()
            val src = File(localPath)
            val dest = File(dir, src.name)
            src.copyTo(dest, overwrite = true)
            runCatching { src.delete() }
            dest.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    // ── Controls ─────────────────────────────────────────────────────────────

    suspend fun pause(rec: DownloadRecord) {
        val current = synchronized(recordsLock) { records[rec.id] } ?: return
        if (!current.isActive || current.status == DownloadStatus.FINALIZING) return

        if (rec.isTorrent) {
            runCatching { torrentSvc?.pause(rec.id) }
            putRecord(current.copy(status = DownloadStatus.PAUSED))
            notifyChanged()
            return
        }
        val task = tasks[rec.id]
        if (task != null) {
            engine.pause(task)
            return
        }
        val journal = DownloadService.jobJournal()
        val job = journal.job(rec.id)
        if (job == null || isCanceled(rec.id)) return
        journal.save(job + ("paused" to true))
        if (isCanceled(rec.id)) {
            journal.remove(rec.id)
            return
        }
        val latest = synchronized(recordsLock) { records[rec.id] } ?: current
        putRecord(latest.copy(status = DownloadStatus.PAUSED))
        DownloadService.instance.invoke("pause", mapOf("id" to rec.id))
        notifyChanged()
    }

    suspend fun resume(rec: DownloadRecord) {
        if (rec.isTorrent) {
            runCatching { torrentSvc?.resume(rec.id) }
            putRecord(rec.copy(status = DownloadStatus.DOWNLOADING))
            notifyChanged()
            return
        }
        val task = tasks[rec.id]
        if (task != null) {
            if (isCanceled(rec.id)) return
            putRecord(rec.copy(status = DownloadStatus.QUEUED))
            notifyChanged()
            engine.resume(task)
            return
        }
        val journal = DownloadService.jobJournal()
        val job = journal.job(rec.id)
        if (isCanceled(rec.id)) return
        if (job != null) {
            journal.save(job + ("paused" to false))
            if (isCanceled(rec.id)) {
                journal.remove(rec.id)
                return
            }
            putRecord(rec.copy(status = DownloadStatus.QUEUED))
            notifyChanged()
            reconcileBackgroundResults()
        } else {
            resolveAndEnqueue(rec.copy(status = DownloadStatus.QUEUED))
        }
    }

    suspend fun retry(rec: DownloadRecord) {
        if (rec.isTorrent || rec.status == DownloadStatus.DONE || rec.isActive) return
        candidates.remove(rec.id)
        resolveAndEnqueue(rec.copy(status = DownloadStatus.QUEUED, error = null))
    }

    suspend fun cancel(rec: DownloadRecord) {
        candidates.remove(rec.id)
        putRecord(rec.copy(status = DownloadStatus.CANCELED, progress = 0.0))
        notifyChanged()
        if (rec.isTorrent) {
            runCatching { torrentSvc?.cancel(rec.id) }
            torrentProgress.remove(rec.id)
            tasks.remove(rec.id)
            return
        }
        engine.cancel(rec.id)
        forgetDirectJob(rec.id)
        runCatching { DownloadService.jobJournal().remove(rec.id) }
        runCatching { DownloadService.instance.invoke("cancel", mapOf("id" to rec.id)) }
        tasks.remove(rec.id)
    }

    private fun isCanceled(id: String): Boolean = synchronized(recordsLock) {
        records[id]?.status == DownloadStatus.CANCELED || !records.containsKey(id)
    }

    suspend fun delete(rec: DownloadRecord) {
        candidates.remove(rec.id)
        val current = synchronized(recordsLock) { records[rec.id] }
        if (current != null && current.status != DownloadStatus.CANCELED) {
            putRecord(current.copy(status = DownloadStatus.CANCELED, progress = 0.0))
            notifyChanged()
        }
        if (rec.isTorrent) {
            runCatching { torrentSvc?.cancel(rec.id) }
            torrentProgress.remove(rec.id)
        }
        engine.cancel(rec.id)
        forgetDirectJob(rec.id)
        runCatching { DownloadService.jobJournal().remove(rec.id) }
        runCatching { DownloadService.instance.invoke("cancel", mapOf("id" to rec.id)) }
        tasks.remove(rec.id)

        for (s in rec.subtitles) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(s.path)
                    if (f.exists()) f.delete()
                }
            }
            if (s.publicPath != null) deleteMediaFile(s.publicPath)
        }
        deleteMediaFile(rec.filePath)
        if (rec.supersededPath != rec.filePath) {
            deleteMediaFile(rec.supersededPath)
        }
        synchronized(recordsLock) { records.remove(rec.id) }
        box.delete(rec.id)
        notifyChanged()
    }

    suspend fun deleteAll(recs: Iterable<DownloadRecord>) {
        for (r in recs.toList()) {
            runCatching { delete(r) }
        }
        notifyChanged()
    }

    suspend fun pruneMissing() {
        val gone = mutableListOf<String>()
        val measured = mutableListOf<DownloadRecord>()
        val snapshot = synchronized(recordsLock) { records.values.toList() }
        for (rec in snapshot) {
            if (rec.status != DownloadStatus.DONE) continue
            val fp = rec.filePath
            if (fp.isNullOrEmpty()) continue
            try {
                if (isUriPath(fp)) {
                    if (DownloadManagerHooks.documentExists?.invoke(fp) == false) gone.add(rec.id)
                    continue
                }
                val exists = withContext(Dispatchers.IO) { File(fp).exists() }
                if (exists) {
                    if (rec.bytesTotal <= 0L) {
                        val len = sizeOf(fp)
                        if (len != null) measured.add(rec.copy(bytesTotal = len))
                    }
                    continue
                }
                val storageOk = withContext(Dispatchers.IO) {
                    var ok = false
                    var d = File(fp).parentFile
                    for (i in 0 until 8) {
                        if (d == null) break
                        if (d.exists()) {
                            ok = true
                            break
                        }
                        val up = d.parentFile
                        if (up == null || up.path == d.path) break
                        d = up
                    }
                    ok
                }
                if (storageOk) gone.add(rec.id)
            } catch (_: Exception) {
            }
        }
        if (measured.isNotEmpty()) {
            for (rec in measured) putRecord(rec)
            notifyChanged()
        }
        if (gone.isEmpty()) return
        for (id in gone) {
            synchronized(recordsLock) { records.remove(id) }
            candidates.remove(id)
            tasks.remove(id)
            box.delete(id)
        }
        notifyChanged()
    }

    // ── Direct update stream ─────────────────────────────────────────────────

    private suspend fun onDirectUpdate(update: DirectTaskUpdate) {
        val id = update.task.taskId
        val rec = synchronized(recordsLock) { records[id] } ?: return
        if (rec.status == DownloadStatus.CANCELED ||
            rec.status == DownloadStatus.DONE ||
            directFinalizing.contains(id)
        ) {
            return
        }
        val currentTask = tasks[id]
        if (currentTask != null && currentTask.creationTimeMs != update.task.creationTimeMs) {
            return
        }
        if (update is DirectTaskUpdate.Progress) {
            if (rec.status == DownloadStatus.PAUSED) return
            if (update.progress >= 0.0) {
                val now = System.currentTimeMillis()
                val prev = directNotificationAt[id] ?: 0L
                if (now - prev >= 900L) {
                    directNotificationAt[id] = now
                    val obs = linkedMapOf<String, Any?>(
                        "id" to id,
                        "status" to "progress",
                        "title" to rec.showTitle,
                        "subtitle" to notificationSubtitle(rec),
                        "progress" to update.progress,
                    )
                    if (update.expectedFileSize > 0L) {
                        obs["total"] = update.expectedFileSize
                        obs["bytes"] = (update.expectedFileSize * update.progress).roundToLong()
                    }
                    if (update.networkSpeedMbPerSec > 0.0) {
                        obs["speed"] = update.networkSpeedMbPerSec * 1_000_000.0
                    }
                    DownloadService.observe(obs)
                }
                putRecord(
                    rec.copy(
                        status = DownloadStatus.DOWNLOADING,
                        progress = update.progress,
                        bytesTotal = if (update.expectedFileSize > 0L) {
                            update.expectedFileSize
                        } else {
                            rec.bytesTotal
                        },
                    ),
                )
                notifyChanged()
            }
            return
        }
        if (update is DirectTaskUpdate.Status) {
            if (update.status.isFinalState) directNotificationAt.remove(id)
            DownloadService.observe(
                mapOf(
                    "id" to id,
                    "title" to rec.showTitle,
                    "subtitle" to notificationSubtitle(rec),
                    "status" to update.status.toNotificationState(),
                ),
            )
            when (update.status) {
                DirectTaskStatus.ENQUEUED -> putRecord(rec.copy(status = DownloadStatus.QUEUED))
                DirectTaskStatus.RUNNING -> putRecord(rec.copy(status = DownloadStatus.DOWNLOADING))
                DirectTaskStatus.PAUSED -> putRecord(rec.copy(status = DownloadStatus.PAUSED))
                DirectTaskStatus.COMPLETE -> {
                    directFinalizing.add(id)
                    putRecord(rec.copy(status = DownloadStatus.FINALIZING))
                    notifyChanged()
                    try {
                        finishDirect(rec, update.task, update.mimeType, update.fileUri)
                    } finally {
                        directFinalizing.remove(id)
                        DownloadService.observe(mapOf("id" to id, "status" to "done"))
                        if (tasks[id]?.creationTimeMs == update.task.creationTimeMs) {
                            forgetDirectJob(id)
                        }
                    }
                }
                DirectTaskStatus.CANCELED -> putRecord(rec.copy(status = DownloadStatus.CANCELED))
                DirectTaskStatus.NOT_FOUND, DirectTaskStatus.FAILED -> {
                    forgetDirectJob(id)
                    AppLogger.instance.log(
                        "[download.lifecycle] $id direct transfer ${update.status.name}",
                        level = "E",
                    )
                    if (tryNext(rec)) return
                    putRecord(rec.copy(status = DownloadStatus.FAILED, error = "Download failed"))
                }
                DirectTaskStatus.WAITING_TO_RETRY -> {
                    putRecord(rec.copy(status = DownloadStatus.RETRYING))
                }
            }
            notifyChanged()
        }
    }

    private suspend fun finishDirect(
        rec: DownloadRecord,
        task: DirectDownloadTask,
        mimeType: String?,
        fileUri: String?,
    ) {
        var path: String?
        if (task.isSafTask) {
            path = fileUri
            if (path == null) {
                if (tryNext(rec)) return
                putRecord(
                    rec.copy(
                        status = DownloadStatus.FAILED,
                        error = "Couldn't save to the chosen folder",
                    ),
                )
                notifyChanged()
                return
            }
            val size = DownloadManagerHooks.documentSize?.invoke(path) ?: -1L
            if (size in 1 until 524_288L) {
                runCatching { DownloadManagerHooks.deleteUriOrMediaFile?.invoke(path) }
                if (tryNext(rec)) return
                putRecord(
                    rec.copy(
                        status = DownloadStatus.FAILED,
                        error = "This source can't be downloaded (stream-only / DASH) — try a different server",
                    ),
                )
                notifyChanged()
                return
            }
        } else {
            val mt = mimeType.orEmpty().lowercase(Locale.ROOT)
            val looksHtml = mt.contains("html") || mt.startsWith("text/")
            val localFile = File(task.filePath(DownloadService.documentsDirectory()))
            val size = withContext(Dispatchers.IO) { if (localFile.exists()) localFile.length() else 0L }
            if (looksHtml || (size in 1 until 524_288L)) {
                withContext(Dispatchers.IO) { runCatching { if (localFile.exists()) localFile.delete() } }
                if (tryNext(rec)) return
                putRecord(
                    rec.copy(
                        status = DownloadStatus.FAILED,
                        error = "That server returned a web page, not a video — try a different server",
                    ),
                )
                notifyChanged()
                return
            }

            val subDir = "$SHARED_DIR/${safe(rec.showTitle)}"
            val dest = videoDestination(
                keepPrivate = downloadPrefs.keepPrivate,
                locationUri = downloadPrefs.locationUri,
            )
            path = when (dest) {
                VideoDestination.DETECTED_VOLUME -> moveToVolume(
                    localFile.absolutePath,
                    downloadPrefs.locationUri!!,
                    subDir,
                )
                VideoDestination.PUBLIC_DOWNLOADS -> runCatching {
                    DownloadManagerHooks.moveFileToSharedDownloads?.invoke(
                        localFile.absolutePath,
                        subDir,
                        mimeType,
                    )
                }.getOrNull()
                else -> null
            } ?: localFile.absolutePath
        }
        candidates.remove(rec.id)
        markDone(rec, path)
        notifyChanged()
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private suspend fun deleteMediaFile(fp: String?) {
        if (fp.isNullOrEmpty()) return
        try {
            if (isUriPath(fp)) {
                DownloadManagerHooks.deleteUriOrMediaFile?.invoke(fp)
            } else {
                val f = File(fp)
                withContext(Dispatchers.IO) {
                    runCatching { if (f.exists()) f.delete() }
                }
                if (withContext(Dispatchers.IO) { f.exists() }) {
                    DownloadManagerHooks.deleteUriOrMediaFile?.invoke(fp)
                }
                withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = f.parentFile
                        if (dir != null && dir.exists() && dir.listFiles()?.isEmpty() == true) {
                            dir.delete()
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun markDone(rec: DownloadRecord, path: String?) {
        var latest = synchronized(recordsLock) { records[rec.id] }
        if (latest == null || latest.status == DownloadStatus.CANCELED) {
            deleteMediaFile(path)
            return
        }
        val bytesTotal = if (latest.bytesTotal > 0L) null else sizeOf(path)
        latest = synchronized(recordsLock) { records[rec.id] }
        if (latest == null || latest.status == DownloadStatus.CANCELED) {
            deleteMediaFile(path)
            return
        }
        val done = latest.copy(
            status = DownloadStatus.DONE,
            progress = 1.0,
            filePath = path,
            bytesTotal = bytesTotal ?: latest.bytesTotal,
            supersededPath = null,
        )
        putRecord(done)
        subtitlePublisher.publishExternalSubtitles(done, safe(done.showTitle))
        val superseded = rec.supersededPath
        if (!superseded.isNullOrEmpty() && superseded != path) {
            deleteMediaFile(superseded)
        }
    }

    private fun putRecord(rec: DownloadRecord) {
        synchronized(recordsLock) { records[rec.id] = rec }
        box.put(rec.id, rec.toMap())
    }

    private fun notifyChanged() {
        _recordsFlow.value = all
        _revision.update { it + 1 }
    }

    private suspend fun startTorrentDownload(rec: DownloadRecord, source: VideoSource) {
        putRecord(rec.copy(isTorrent = true, status = DownloadStatus.DOWNLOADING))
        notifyChanged()
        val svc = torrentSvc
        if (svc == null) {
            putRecord(
                rec.copy(
                    status = DownloadStatus.FAILED,
                    error = "Torrent download failed to start.",
                ),
            )
            notifyChanged()
            return
        }
        try {
            val loc = downloadPrefs.locationUri
            svc.enqueue(
                id = rec.id,
                sourceUrl = source.url,
                saveTreeUri = if (loc != null && isUriPath(loc)) loc else null,
                allowMobileData = DownloadManagerHooks.allowTorrentMobileData?.invoke() ?: false,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isCanceled(rec.id)) return
            val wifi = e is WifiOnlyTorrentException
            AppLogger.instance.log("torrent download start failed (${rec.showTitle}): $e", level = "E")
            putRecord(
                rec.copy(
                    status = DownloadStatus.FAILED,
                    error = if (wifi) {
                        "Torrents are set to Wi-Fi only (Settings › Torrents)."
                    } else {
                        "Torrent download failed to start."
                    },
                ),
            )
            notifyChanged()
        }
    }

    companion object {
        const val BOX_NAME = "downloads"
        private const val SHARED_DIR = "Zangetsu"
        private const val REMUX_TIMEOUT_MS = 5 * 60 * 1000L

        private val SAFE_CHARS_REGEX = Regex("""[^A-Za-z0-9_.-]""")
        private val HEIGHT_REGEX = Regex("""(\d{3,4})""")
        private val DIRECT_EXTS = listOf(".mp4", ".mkv", ".webm", ".mov", ".m4v")

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        fun sourcesForDownloadCategory(
            sources: List<VideoSource>,
            category: String,
        ): List<VideoSource> {
            val wanted = when (category) {
                "sub" -> AudioKind.SUB
                "dub" -> AudioKind.DUB
                else -> AudioKind.UNKNOWN
            }
            if (wanted == AudioKind.UNKNOWN) return sources
            val hasSub = sources.any { it.kind == AudioKind.SUB }
            val hasDub = sources.any { it.kind == AudioKind.DUB }
            if (!hasSub || !hasDub) return sources
            return sources.filter { it.kind == wanted }
        }

        suspend fun sizeOf(path: String?): Long? {
            if (path.isNullOrEmpty() || isUriPath(path)) return null
            return withContext(Dispatchers.IO) {
                try {
                    val f = File(path)
                    if (!f.exists()) null else f.length().takeIf { it > 0L }
                } catch (_: Exception) {
                    null
                }
            }
        }

        fun isDash(s: VideoSource): Boolean {
            val path = (runCatching { URI(s.url).path }.getOrNull() ?: s.url).lowercase(Locale.ROOT)
            return path.endsWith(".mpd")
        }

        fun isTorrentSource(s: VideoSource): Boolean = s.container == SourceContainer.TORRENT

        private fun idFor(sourceId: String, showId: String, episodeId: String): String =
            safe("${sourceId}_${showId}_$episodeId")

        private fun safe(s: String): String = s.replace(SAFE_CHARS_REGEX, "_")

        private fun ext(url: String): String {
            val path = (runCatching { URI(url).path }.getOrNull() ?: url).lowercase(Locale.ROOT)
            return DIRECT_EXTS.firstOrNull { path.endsWith(it) } ?: ".mp4"
        }

        private fun isHls(s: VideoSource): Boolean {
            if (s.container == SourceContainer.HLS) return true
            val path = (runCatching { URI(s.url).path }.getOrNull() ?: s.url).lowercase(Locale.ROOT)
            return path.endsWith(".m3u8")
        }

        private fun withExt(path: String, ext: String): String {
            val slash = path.lastIndexOf('/')
            val dot = path.lastIndexOf('.')
            val base = if (dot > slash) path.substring(0, dot) else path
            return "$base.$ext"
        }

        private fun notificationSubtitle(record: DownloadRecord): String {
            val episodePart = buildList {
                record.episodeSeason?.let { add("S${it.toString().padStart(2, '0')}") }
                record.episodeNumber?.let { add("E${it.toInt().toString().padStart(2, '0')}") }
            }.joinToString(" ")
            return listOf(episodePart, record.quality).filter { it.isNotEmpty() }.joinToString(" · ")
        }

        private fun height(s: VideoSource): Int =
            HEIGHT_REGEX.find(s.quality.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0

        private fun ranked(
            sources: List<VideoSource>,
            quality: String,
            category: String,
        ): List<VideoSource> {
            val byCategory = sourcesForDownloadCategory(sources, category)
            val list = byCategory.filter { !isDash(it) }.toMutableList()
            if (list.isEmpty()) return emptyList()
            val want = HEIGHT_REGEX.find(quality)?.groupValues?.get(1)?.toIntOrNull()
            if (quality == "best" || want == null) {
                list.sortByDescending { height(it) }
                return list
            }
            list.sortWith { a, b ->
                val da = abs(height(a) - want)
                val db = abs(height(b) - want)
                if (da != db) da.compareTo(db) else height(b).compareTo(height(a))
            }
            return list
        }

        private fun jsonArrayToList(arr: JSONArray?): List<Any?>? {
            if (arr == null) return null
            return List(arr.length()) { i ->
                when (val item = arr.opt(i)) {
                    is JSONObject -> {
                        val map = LinkedHashMap<String, Any?>(item.length())
                        val keys = item.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            map[k] = item.opt(k).takeIf { it !== JSONObject.NULL }
                        }
                        map
                    }
                    else -> item.takeIf { it !== JSONObject.NULL }
                }
            }
        }
    }
}
