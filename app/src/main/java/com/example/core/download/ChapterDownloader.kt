/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/chapter_downloader.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.logging.AppLogger
import com.example.core.mode.ContentMode
import com.example.core.models.Episode
import com.example.core.models.PageImage
import com.example.core.repository.SourceRepository
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private class HttpStatusException(val code: Int) : IOException("HTTP $code") {
    val isPermanentClientError: Boolean
        get() = code in 400..499
}

/**
 * Fetches manga pages / novel text for offline reading.
 *
 * Foreground only — runs while the app is open and stops with it. A chapter
 * caught mid-flight by a process kill comes back as `failed` (see
 * [ChapterDownload.fromJson]) with its partial pages intact.
 * [resumeInterrupted] re-queues those on the next launch, and the fetch skips
 * whatever is already in the staging folder.
 */
class ChapterDownloader(
    private val repo: SourceRepository,
    private val store: ChapterDownloadStore,
    private val client: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val stateLock = Any()

    // Chapters download strictly one after another so we don't multiply the
    // per-host request rate by the queue length and trigger 403/429.
    private val queue = ArrayDeque<String>()
    private val live = LinkedHashMap<String, ChapterDownload>()
    private val cancelled = HashSet<String>()
    private var running = false

    @Volatile
    private var lastWriteMs = 0L

    private val _revision = MutableStateFlow(0)

    /** Increments whenever live state or finished records change. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _inFlightFlow = MutableStateFlow<Map<String, ChapterDownload>>(emptyMap())

    /** Live queued + downloading chapters keyed by id. */
    val inFlightFlow: StateFlow<Map<String, ChapterDownload>> = _inFlightFlow.asStateFlow()

    /**
     * How many page images of ONE chapter are fetched concurrently — mirrors
     * the "Connections per download" setting.
     */
    private val pageConcurrency: Int
        get() = (ChapterDownloadStoreHooks.downloadPrefsProvider?.invoke()?.connectionsPerDownload ?: 4)
            .coerceAtLeast(1)

    /** Queued + downloading chapters with live progress, keyed by id. */
    val inFlight: Map<String, ChapterDownload>
        get() = synchronized(stateLock) { LinkedHashMap(live) }

    fun progressOf(id: String): ChapterDownload? = synchronized(stateLock) { live[id] }

    fun isBusy(id: String): Boolean = synchronized(stateLock) { live.containsKey(id) }

    /**
     * Re-queue everything a kill interrupted. Called once at startup.
     *
     * `error == null` separates killed chapters from real failures (dead
     * source, 404), preventing an infinite retry loop on every launch.
     */
    suspend fun resumeInterrupted() {
        var pages = 0
        var queuedCount = 0
        synchronized(stateLock) {
            for (rec in store.all()) {
                if (rec.status != ChapterDownloadStatus.FAILED) continue
                if (rec.error != null) continue
                if (live.containsKey(rec.id)) continue
                cancelled.remove(rec.id)
                live[rec.id] = rec.copy(status = ChapterDownloadStatus.QUEUED)
                queue.addLast(rec.id)
                queuedCount++
                if (rec.pagesDone > 0) pages++
            }
        }
        if (queuedCount == 0) return
        AppLogger.instance.log(
            "[chapters] resuming $queuedCount interrupted ($pages part-downloaded)",
        )
        notifyChanged()
        launchPump()
    }

    suspend fun enqueue(
        chapter: Episode,
        sourceId: String,
        showId: String,
        showTitle: String,
        cover: String? = null,
        mode: ContentMode,
    ) = enqueueMany(
        chapters = listOf(chapter),
        sourceId = sourceId,
        showId = showId,
        showTitle = showTitle,
        cover = cover,
        mode = mode,
    )

    /**
     * Queue a run of chapters as one unit: one box write and one notify so
     * queueing a long series doesn't lock up the UI.
     */
    suspend fun enqueueMany(
        chapters: List<Episode>,
        sourceId: String,
        showId: String,
        showTitle: String,
        cover: String? = null,
        mode: ContentMode,
    ) {
        // Timestamps step by one so a batch keeps its list order.
        val base = System.currentTimeMillis()
        val fresh = mutableListOf<ChapterDownload>()
        synchronized(stateLock) {
            for (i in chapters.indices) {
                val chapter = chapters[i]
                val id = ChapterDownload.idFor(sourceId, chapter.url)
                if (live.containsKey(id)) continue
                if (store.isDownloaded(sourceId, chapter.url)) continue
                cancelled.remove(id)
                val rec = ChapterDownload(
                    id = id,
                    sourceId = sourceId,
                    showId = showId,
                    showTitle = showTitle,
                    cover = cover,
                    thumbnail = chapter.thumbnail,
                    chapterId = chapter.id,
                    chapterUrl = chapter.url,
                    chapterTitle = chapter.title,
                    mode = mode,
                    number = chapter.number,
                    status = ChapterDownloadStatus.QUEUED,
                    createdAt = base + i,
                )
                live[id] = rec
                queue.addLast(id)
                fresh.add(rec)
            }
        }
        if (fresh.isEmpty()) return
        store.putAll(fresh)
        notifyChanged()
        launchPump()
    }

    /**
     * Stops a download and discards its record and files. A running chapter
     * notices between pages and cleans up its `.part` folder when unwinding.
     */
    suspend fun cancel(id: String) {
        val wasQueued: Boolean
        synchronized(stateLock) {
            cancelled.add(id)
            queue.remove(id)
            wasQueued = live.remove(id)?.status == ChapterDownloadStatus.QUEUED
        }
        notifyChanged()
        if (wasQueued) {
            store.remove(id)
        }
    }

    /** Stop everything: the running chapter and the entire queue behind it. */
    suspend fun cancelAll() {
        val queuedIds: List<String>
        synchronized(stateLock) {
            queuedIds = live.values
                .filter { it.status == ChapterDownloadStatus.QUEUED }
                .map { it.id }
            cancelled.addAll(live.keys)
            queue.clear()
            live.clear()
        }
        notifyChanged()
        for (id in queuedIds) {
            store.remove(id)
        }
    }

    /** Drop every failed record and its leftover partial files. */
    suspend fun clearFailed(): Int {
        val dead = synchronized(stateLock) {
            store.all().filter {
                it.status == ChapterDownloadStatus.FAILED && !live.containsKey(it.id)
            }
        }
        for (c in dead) {
            store.remove(c.id)
        }
        if (dead.isNotEmpty()) {
            notifyChanged()
        }
        return dead.size
    }

    private fun launchPump() {
        synchronized(stateLock) {
            if (running) return
            running = true
        }
        scope.launch {
            try {
                while (true) {
                    val nextId = synchronized(stateLock) {
                        if (queue.isEmpty()) null else queue.removeFirst()
                    } ?: break
                    download(nextId)
                }
            } finally {
                val restart = synchronized(stateLock) {
                    running = false
                    queue.isNotEmpty()
                }
                if (restart) {
                    launchPump()
                }
            }
        }
    }

    private fun isCancelled(id: String): Boolean = synchronized(stateLock) {
        cancelled.contains(id)
    }

    private suspend fun download(id: String) {
        val start = synchronized(stateLock) { live[id] } ?: return
        var rec = start
        val dir = store.dirFor(rec)
        val part = File("${dir.path}${ChapterDownloadStore.PART_SUFFIX}")
        try {
            if (isCancelled(id)) return
            rec = rec.copy(
                status = ChapterDownloadStatus.DOWNLOADING,
                error = null,
            )
            emit(rec, force = true)
            withContext(Dispatchers.IO) {
                if (!part.exists()) part.mkdirs()
            }
            rec = if (rec.mode == ContentMode.NOVEL) {
                downloadText(rec, part)
            } else {
                downloadPages(rec, part)
            }
            if (isCancelled(id)) return

            // Rename last: until this moment nothing reads as downloaded.
            withContext(Dispatchers.IO) {
                ChapterDownloadStore.deleteDir(dir)
                if (!part.renameTo(dir)) {
                    throw IOException("Failed to finalize staged chapter directory")
                }
            }
            // Move into the user's download folder, falling back to app storage on failure.
            rec = store.publish(rec, dir)
            rec = rec.copy(status = ChapterDownloadStatus.DONE)
            synchronized(stateLock) {
                live.remove(id)
            }
            store.put(rec)
            notifyChanged()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isCancelled(id)) return
            AppLogger.instance.log(
                "[chapters] ${rec.showTitle} · ${rec.chapterTitle} failed — $e",
                level = "E",
            )
            // Keep partial pages in `.part` so a retry skips them.
            synchronized(stateLock) {
                live.remove(id)
            }
            store.put(
                rec.copy(
                    status = ChapterDownloadStatus.FAILED,
                    error = humanError(e),
                ),
            )
            notifyChanged()
        } finally {
            val wasCancelled = synchronized(stateLock) { cancelled.remove(id) }
            if (wasCancelled) {
                withContext(Dispatchers.IO) {
                    ChapterDownloadStore.deleteDir(part)
                }
                store.remove(id)
                synchronized(stateLock) {
                    live.remove(id)
                }
                notifyChanged()
            }
        }
    }

    private suspend fun downloadText(
        rec: ChapterDownload,
        part: File,
    ): ChapterDownload {
        val text = repo.chapterText(rec.chapterUrl, sourceId = rec.sourceId)
        if (text.html.isBlank()) throw IOException("Chapter has no text")
        val (html, imageBytes) = downloadImages(text.html, rec.chapterUrl, part)
        val totalBytes = withContext(Dispatchers.IO) {
            val file = File(part, ChapterDownloadStore.TEXT_FILE)
            file.writeText(html, Charsets.UTF_8)
            file.length() + imageBytes
        }
        return rec.copy(bytes = totalBytes)
    }

    /**
     * Downloads every image an `<img>` tag in [html] points at into [part] as
     * `img_0.<ext>`, `img_1.<ext>`, ... and rewrites its `src` to the bare
     * filename so the chapter works offline wherever it lands.
     *
     * Relative `src` values are resolved against [chapterUrl]. `data:` URIs
     * are left untouched. Individual image failures leave the tag unchanged.
     */
    private suspend fun downloadImages(
        html: String,
        chapterUrl: String,
        part: File,
    ): Pair<String, Long> = withContext(Dispatchers.IO) {
        val matches = IMG_TAG_SRC.findAll(html).toList()
        if (matches.isEmpty()) return@withContext html to 0L
        val base = runCatching { URI(chapterUrl) }.getOrNull()
        val out = StringBuilder(html.length)
        var cursor = 0
        var bytes = 0L
        var index = 0
        for (m in matches) {
            out.append(html, cursor, m.range.first)
            cursor = m.range.last + 1
            val src = m.groupValues[3]
            if (src.startsWith("data:")) {
                out.append(m.value)
                continue
            }
            val resolved = try {
                base?.resolve(src) ?: URI(src)
            } catch (_: Exception) {
                null
            }
            if (resolved == null) {
                out.append(m.value)
                continue
            }
            try {
                val data = executeGetBytes(resolved.toString(), headers = null)
                if (data.isEmpty()) throw IOException("Empty image")
                val name = "img_$index${imgExt(resolved.path.orEmpty())}"
                File(part, name).writeBytes(data)
                bytes += data.size.toLong()
                out.append(m.groupValues[1])
                out.append(m.groupValues[2])
                out.append(name)
                out.append(m.groupValues[2])
                index++
            } catch (e: Exception) {
                AppLogger.instance.log("[chapters] image skipped — $e", level = "W")
                out.append(m.value)
            }
        }
        out.append(html, cursor, html.length)
        out.toString() to bytes
    }

    private suspend fun downloadPages(
        rec: ChapterDownload,
        part: File,
    ): ChapterDownload {
        val pages = repo.pages(rec.chapterUrl, sourceId = rec.sourceId)
        if (pages.isEmpty()) throw IOException("Chapter has no pages")
        val baseRec = rec.copy(pageCount = pages.size, pagesDone = 0, bytes = 0L)
        emit(baseRec, force = true)

        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        val bytes = AtomicLong(0L)
        val firstError = AtomicReference<Throwable?>(null)
        val workerCount = pageConcurrency.coerceAtMost(pages.size)

        coroutineScope {
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    while (firstError.get() == null && !isCancelled(rec.id)) {
                        val i = next.getAndIncrement()
                        if (i >= pages.size) return@launch
                        val file = File(part, pageName(i, pages[i].url))
                        try {
                            val size = fetchPage(pages[i], file)
                            val totalBytes = bytes.addAndGet(size)
                            val completed = done.incrementAndGet()
                            emit(baseRec.copy(pagesDone = completed, bytes = totalBytes))
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Throwable) {
                            firstError.compareAndSet(null, e)
                            return@launch
                        }
                    }
                }
            }
        }

        firstError.get()?.let { throw it }
        return baseRec.copy(pagesDone = done.get(), bytes = bytes.get())
    }

    /**
     * Returns the page's size on disk. An existing non-empty file from an
     * earlier attempt is reused rather than re-fetched.
     */
    private suspend fun fetchPage(page: PageImage, file: File): Long {
        if (file.exists()) {
            val size = file.length()
            if (size > 0L) return size
        }

        var data: ByteArray? = null
        for (attempt in 1..PAGE_ATTEMPTS) {
            try {
                val bytes = executeGetBytes(page.url, page.headers)
                if (bytes.isNotEmpty()) {
                    data = bytes
                    break
                }
            } catch (e: HttpStatusException) {
                // A 4xx means the CDN answered no — don't waste retries.
                if (e.isPermanentClientError) throw e
                if (attempt == PAGE_ATTEMPTS) throw e
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (attempt == PAGE_ATTEMPTS) throw e
            }
            if (attempt < PAGE_ATTEMPTS) {
                delay(PAGE_RETRY_DELAY_MS * attempt)
            }
        }
        val payload = data?.takeIf { it.isNotEmpty() } ?: throw IOException("Empty image")

        // Write under a temp name so a kill mid-write can't leave a truncated
        // file that the retry then counts as complete.
        val tmp = File("${file.path}${ChapterDownloadStore.PART_SUFFIX}")
        tmp.writeBytes(payload)
        if (!tmp.renameTo(file)) {
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
        return payload.size.toLong()
    }

    private fun executeGetBytes(url: String, headers: Map<String, String>?): ByteArray {
        val reqBuilder = Request.Builder().url(url).get()
        headers?.forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code)
            }
            return response.body?.bytes() ?: ByteArray(0)
        }
    }

    /**
     * Store write throttled to ~2/s while in-memory progress updates are
     * unthrottled so the progress bar moves on every page.
     */
    private suspend fun emit(rec: ChapterDownload, force: Boolean = false) {
        synchronized(stateLock) {
            if (cancelled.contains(rec.id)) return
            live[rec.id] = rec
        }
        notifyChanged()
        val now = System.currentTimeMillis()
        if (!force && now - lastWriteMs < 500L) return
        lastWriteMs = now
        store.put(rec)
    }

    private fun notifyChanged() {
        val snapshot = synchronized(stateLock) { LinkedHashMap(live) }
        _inFlightFlow.value = snapshot
        _revision.update { it + 1 }
    }

    companion object {
        private const val PAGE_ATTEMPTS = 3
        private const val PAGE_RETRY_DELAY_MS = 400L

        private val IMG_TAG_SRC = Regex(
            """(<img\b[^>]*\ssrc\s*=\s*)(["'])(.*?)\2""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )

        private val IMAGE_EXTS = setOf(
            ".jpg",
            ".jpeg",
            ".png",
            ".webp",
            ".gif",
            ".avif",
            ".bmp",
        )

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        private fun imgExt(path: String): String {
            val dot = path.lastIndexOf('.')
            return if (dot < 0) ".img" else path.substring(dot)
        }

        private fun pageName(index: Int, url: String): String =
            "${(index + 1).toString().padStart(3, '0')}${ext(url)}"

        private fun ext(url: String): String {
            val path = runCatching { URI(url).path }.getOrNull().orEmpty()
            val dot = path.lastIndexOf('.')
            if (dot < 0) return ".jpg"
            val candidate = path.substring(dot).lowercase(Locale.ROOT)
            return if (IMAGE_EXTS.contains(candidate)) candidate else ".jpg"
        }

        private fun humanError(e: Throwable): String {
            if (e is HttpStatusException) {
                return when (e.code) {
                    401, 403 -> "Source blocked the download"
                    429 -> "Source is rate limiting — try again later"
                    else -> "Source returned ${e.code}"
                }
            }
            if (e is IOException) return "Network error"
            if (e is UnsupportedOperationException) return "This source can't be downloaded"
            val msg = (e.message ?: e.toString())
                .removePrefix("Exception: ")
                .lineSequence()
                .firstOrNull()
                .orEmpty()
            return if (msg.length > 120) "${msg.substring(0, 117)}…" else msg
        }
    }
}
