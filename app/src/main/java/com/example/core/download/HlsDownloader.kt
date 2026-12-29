/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/hls_downloader.dart (crypto & downloader)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.playback.HlsVariant
import com.example.core.playback.hlsAttr
import com.example.core.playback.hlsAudioForVariant
import com.example.core.playback.parseHlsMaster
import com.example.core.playback.parseHlsSubtitles
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private data class HlsByteRange(val start: Int, val end: Int)

private data class HlsEncryption(val url: String, val iv: ByteArray?)

private class ParsedMediaPlaylist {
    val segments = mutableListOf<String>()
    val ranges = mutableListOf<HlsByteRange?>()
    var initRange: HlsByteRange? = null
    val encryption = mutableListOf<HlsEncryption?>()
    var initEncryption: HlsEncryption? = null
    var mediaSequence: Int = 0

    /** fMP4 initialization segment (`#EXT-X-MAP:URI="…"`). Null for plain TS. */
    var initUrl: String? = null
}

private data class ResolvedMediaPlaylist(
    val mediaUrl: String,
    val playlistText: String,
    val audioUri: String?,
    val audioVideoOnly: Boolean,
)

/**
 * Downloads an HLS (`m3u8`) stream to a single local file by fetching every
 * segment, decrypting AES-128-CBC if needed, and concatenating into one
 * playable TS/fMP4 output.
 */
class HlsDownloader(
    private val client: OkHttpClient,
) {
    /**
     * Returns `null` on success (file written to [outputPath]), or a short
     * human-readable reason string on failure or cancellation.
     */
    suspend fun download(
        url: String,
        headers: Map<String, String>,
        outputPath: String,
        preferredQuality: String,
        onProgress: (Double) -> Unit,
        canceled: () -> Boolean,
        connections: Int? = null,
        checkpointDirectory: File? = null,
        onSegmentBytes: ((bytes: Long, cached: Boolean) -> Unit)? = null,
        nativeTransfer: (suspend (urls: List<String>, fragmented: Boolean) -> Boolean)? = null,
    ): String? {
        val concurrency = (connections ?: DEFAULT_CONCURRENCY).coerceIn(1, DEFAULT_CONCURRENCY * 4)

        // 1. Resolve master playlist down to media (segment) playlist.
        val media = resolveMediaPlaylist(url, headers, preferredQuality)
            ?: return "playlist unreachable"
        val mediaUrl = media.mediaUrl
        val playlist = media.playlistText

        // 1b. Fetch separate audio rendition if offered.
        val audioPath = "$outputPath$HLS_AUDIO_SUFFIX"
        var hasAudioFile = false
        withContext(Dispatchers.IO) {
            runCatching {
                val f = File(audioPath)
                if (f.exists()) f.delete()
            }
        }
        if (media.audioUri != null) {
            val audioCheckpoint = checkpointDirectory?.let { File(it, "audio") }
            val err = download(
                url = media.audioUri,
                headers = headers,
                outputPath = audioPath,
                preferredQuality = "best",
                onProgress = { p -> onProgress(p * AUDIO_SHARE) },
                canceled = canceled,
                connections = connections,
                checkpointDirectory = audioCheckpoint,
                onSegmentBytes = onSegmentBytes,
            )
            if (err == null) {
                hasAudioFile = true
            } else if (canceled()) {
                return err
            } else if (media.audioVideoOnly) {
                return "audio track failed ($err)"
            }
        }

        fun report(p: Double) {
            onProgress(if (hasAudioFile) AUDIO_SHARE + p * (1.0 - AUDIO_SHARE) else p)
        }

        suspend fun dropAudio() {
            if (!hasAudioFile) return
            withContext(Dispatchers.IO) {
                runCatching { File(audioPath).delete() }
            }
        }

        // 2. Parse segments + optional AES-128 key references.
        val pl = try {
            parseMedia(playlist, mediaUrl)
        } catch (e: IllegalArgumentException) {
            dropAudio()
            return e.message ?: "invalid playlist"
        }

        if (pl.segments.isEmpty()) {
            dropAudio()
            return "empty playlist (no segments)"
        }

        if (nativeTransfer != null &&
            media.audioUri == null &&
            !canceled() &&
            playlist.contains("#EXT-X-ENDLIST") &&
            !playlist.contains("#EXT-X-KEY:") &&
            !playlist.contains("#EXT-X-BYTERANGE:") &&
            !playlist.contains("#EXT-X-DISCONTINUITY") &&
            EXT_X_MAP_REGEX.findAll(playlist).count() <= 1 &&
            pl.initRange == null
        ) {
            val allUrls = buildList {
                pl.initUrl?.let { add(it) }
                addAll(pl.segments)
            }
            if (nativeTransfer(allUrls, pl.initUrl != null)) {
                onProgress(1.0)
                return null
            }
        }

        if (canceled()) {
            dropAudio()
            return "canceled"
        }

        val keys = LinkedHashMap<String, ByteArray>()
        val allEncryptions = buildList {
            pl.initEncryption?.let { add(it) }
            pl.encryption.filterNotNull().forEach { add(it) }
        }
        for (enc in allEncryptions) {
            if (keys.containsKey(enc.url)) continue
            val key = fetchBytes(enc.url, headers)
            if (key == null || key.size != 16) {
                dropAudio()
                return "AES key fetch failed"
            }
            keys[enc.url] = key
        }

        val checkpoint = checkpointDirectory?.let { dir ->
            val hexKeys = keys.mapValues { (_, k) ->
                k.joinToString("") { "%02x".format(it) }
            }
            val identity = buildList<Any?> {
                add(mediaUrl)
                add(playlist)
                add(pl.initUrl)
                addAll(pl.segments)
                add(hexKeys.entries.joinToString("|") { "${it.key}=${it.value}" })
            }
            HlsSegmentCheckpoint(dir, identity)
        }

        suspend fun readOrFetch(index: Int, uri: String): ByteArray? {
            val cached = checkpoint?.read(index)
            if (cached != null) {
                onSegmentBytes?.invoke(cached.size.toLong(), true)
                return cached
            }
            val range = if (index < 0) pl.initRange else pl.ranges[index]
            var bytes = fetchBytes(uri, headers, range)
            if (bytes == null || bytes.isEmpty() || canceled()) return null
            val encryption = if (index < 0) pl.initEncryption else pl.encryption[index]
            if (encryption != null) {
                if (bytes.size % 16 != 0) return null
                val iv = encryption.iv ?: if (index < 0) return null else hlsSeqIv(pl.mediaSequence + index)
                val keyBytes = keys[encryption.url] ?: return null
                bytes = hlsAesCbcDecrypt(bytes, keyBytes, iv)
            }
            if (index >= 0 && pl.initUrl == null) {
                bytes = hlsStripToTsSync(bytes)
            }
            if (bytes.isEmpty() || canceled()) return null
            checkpoint?.write(index, bytes)
            onSegmentBytes?.invoke(bytes.size.toLong(), false)
            return bytes
        }

        return withContext(Dispatchers.IO) {
            val output = File(outputPath)
            output.parentFile?.mkdirs()
            val partial = File("$outputPath.part")
            var published = false
            try {
                BufferedOutputStream(FileOutputStream(partial)).use { out ->
                    val initUrl = pl.initUrl
                    if (initUrl != null) {
                        val init = readOrFetch(-1, initUrl) ?: return@withContext "init segment fetch failed"
                        out.write(init)
                    }
                    val total = pl.segments.size
                    var start = 0
                    while (start < total) {
                        if (canceled()) return@withContext "canceled"
                        val end = (start + concurrency).coerceAtMost(total)
                        val batch = coroutineScope {
                            (start until end).map { idx ->
                                async(Dispatchers.IO) {
                                    readOrFetch(idx, pl.segments[idx])
                                }
                            }.awaitAll()
                        }
                        if (canceled()) return@withContext "canceled"
                        for (i in batch.indices) {
                            val bytes = batch[i]
                                ?: return@withContext "segment ${start + i + 1}/$total unreachable"
                            out.write(bytes)
                            report((start + i + 1).toDouble() / total.toDouble())
                        }
                        start = end
                    }
                    out.flush()
                }
                if (canceled()) return@withContext "canceled"
                if (!partial.renameTo(output)) {
                    if (output.exists()) output.delete()
                    if (!partial.renameTo(output)) {
                        partial.copyTo(output, overwrite = true)
                        partial.delete()
                    }
                }
                published = true
                null
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (!published) {
                    runCatching { partial.delete() }
                    dropAudio()
                }
            }
        }
    }

    /**
     * Fetches and merges all `#EXT-X-MEDIA:TYPE=SUBTITLES` renditions offered by
     * [masterUrl] into WebVTT strings. Best-effort end-to-end.
     */
    suspend fun fetchSubtitleTracks(
        masterUrl: String,
        headers: Map<String, String>,
        canceled: () -> Boolean = { false },
    ): List<FetchedHlsSubtitleTrack> {
        val out = mutableListOf<FetchedHlsSubtitleTrack>()
        try {
            val master = fetchText(masterUrl, headers) ?: return out
            for (track in parseHlsSubtitles(master, masterUrl)) {
                if (canceled()) return out
                val vtt = mergeRendition(track.url, headers, canceled) ?: continue
                out.add(
                    FetchedHlsSubtitleTrack(
                        lang = track.lang,
                        label = track.label,
                        vtt = vtt,
                        isDefault = track.isDefault,
                    ),
                )
            }
        } catch (_: Exception) {
            // Subtitles are a bonus on top of a video that already downloaded fine.
        }
        return out
    }

    private suspend fun mergeRendition(
        playlistUrl: String,
        headers: Map<String, String>,
        canceled: () -> Boolean,
    ): String? {
        val text = fetchText(playlistUrl, headers) ?: return null
        val segs = mutableListOf<VttSegment>()
        var start = 0.0
        for ((segUrl, seconds) in timedSegments(text, playlistUrl)) {
            if (canceled()) break
            val body = fetchText(segUrl, headers)
            if (!body.isNullOrEmpty()) {
                segs.add(VttSegment(text = body, startSeconds = start))
            }
            start += seconds
        }
        if (segs.isEmpty()) return null
        return mergeWebVtt(segs)
    }

    private fun timedSegments(text: String, playlistUrl: String): List<Pair<String, Double>> {
        val out = mutableListOf<Pair<String, Double>>()
        var pending = 0.0
        for (raw in text.split(LINE_SPLIT_REGEX)) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:")) {
                pending = line.substring(8).split(',').first().trim().toDoubleOrNull() ?: 0.0
                continue
            }
            if (line.startsWith("#")) continue
            out.add(resolveRef(line, playlistUrl) to pending)
            pending = 0.0
        }
        return out
    }

    private suspend fun resolveMediaPlaylist(
        url: String,
        headers: Map<String, String>,
        preferredQuality: String,
    ): ResolvedMediaPlaylist? {
        var current = url
        var audioUri: String? = null
        var audioVideoOnly = false
        for (depth in 0 until 3) {
            val text = fetchText(current, headers) ?: return null
            val variants = parseHlsMaster(text, current)
            if (variants.isEmpty()) {
                return ResolvedMediaPlaylist(
                    mediaUrl = current,
                    playlistText = text,
                    audioUri = audioUri,
                    audioVideoOnly = audioVideoOnly,
                )
            }
            val picked = pickVariant(variants, preferredQuality).url
            val resolvedAudio = hlsAudioForVariant(text, current, picked)
            audioUri = resolvedAudio?.uri
            audioVideoOnly = resolvedAudio?.videoOnly ?: false
            current = picked
        }
        return null
    }

    private fun pickVariant(variants: List<HlsVariant>, quality: String): HlsVariant {
        val want = QUALITY_NUM_REGEX.find(quality)?.groupValues?.get(1)?.toIntOrNull()
        if (quality == "best" || want == null) return variants.first()
        var best = variants.first()
        var bestDelta = Int.MAX_VALUE
        for (v in variants) {
            val h = QUALITY_NUM_REGEX.find(v.quality)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val d = abs(h - want)
            if (d < bestDelta) {
                bestDelta = d
                best = v
            }
        }
        return best
    }

    private fun parseMedia(text: String, mediaUrl: String): ParsedMediaPlaylist {
        val pl = ParsedMediaPlaylist()
        var previousUri: String? = null
        var rangeSpec: String? = null
        var previousRange: HlsByteRange? = null
        var encryption: HlsEncryption? = null
        var expectSegment = false

        for (raw in text.split(LINE_SPLIT_REGEX)) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    pl.mediaSequence = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }

                line.startsWith("#EXT-X-KEY:") -> {
                    val method = hlsAttr(line, "METHOD")?.uppercase(Locale.ROOT) ?: "NONE"
                    val uri = hlsAttr(line, "URI")
                    encryption = when {
                        method == "NONE" -> null
                        method == "AES-128" && uri != null -> {
                            val ivStr = hlsAttr(line, "IV")
                            HlsEncryption(
                                url = resolveRef(uri, mediaUrl),
                                iv = ivStr?.let { hlsParseHexIv(it) },
                            )
                        }
                        else -> throw IllegalArgumentException("Unsupported HLS segment encryption")
                    }
                }

                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = hlsAttr(line, "URI")
                    if (uri != null) {
                        val init = resolveRef(uri, mediaUrl)
                        val range = parseByteRange(hlsAttr(line, "BYTERANGE"), 0)
                        if (pl.initUrl != null && (pl.initUrl != init || pl.initRange != range)) {
                            throw IllegalArgumentException("HLS initialization changed")
                        }
                        pl.initUrl = init
                        pl.initRange = range
                        pl.initEncryption = encryption
                    }
                }

                line.startsWith("#EXTINF:") -> expectSegment = true
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    rangeSpec = line.substring("#EXT-X-BYTERANGE:".length)
                }

                !line.startsWith("#") && expectSegment -> {
                    val uri = resolveRef(line, mediaUrl)
                    val implicitStart = if (previousUri == uri && previousRange != null) {
                        previousRange.end + 1
                    } else {
                        null
                    }
                    val range = parseByteRange(rangeSpec, implicitStart)
                    pl.segments.add(uri)
                    pl.ranges.add(range)
                    pl.encryption.add(encryption)
                    previousUri = uri
                    previousRange = range
                    rangeSpec = null
                    expectSegment = false
                }
            }
        }
        return pl
    }

    private fun parseByteRange(spec: String?, implicitStart: Int?): HlsByteRange? {
        if (spec == null) return null
        val match = BYTERANGE_REGEX.find(spec.trim())
        val length = match?.groupValues?.get(1)?.toIntOrNull()
        val offset = match?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }
        val start = if (offset == null) implicitStart else offset.toIntOrNull()
        if (length == null || length <= 0 || start == null || start < 0) {
            throw IllegalArgumentException("Invalid HLS byte range")
        }
        return HlsByteRange(start = start, end = start + length - 1)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): String? =
        withContext(Dispatchers.IO) {
            try {
                val reqBuilder = Request.Builder().url(url).get()
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 200) resp.body?.string() else null
                }
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun fetchBytes(
        url: String,
        headers: Map<String, String>,
        range: HlsByteRange? = null,
    ): ByteArray? {
        for (attempt in 1..SEGMENT_ATTEMPTS) {
            val result = withContext(Dispatchers.IO) {
                try {
                    val reqBuilder = Request.Builder().url(url).get()
                    if (range == null) {
                        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                    } else {
                        for ((k, v) in headers) {
                            if (!k.equals("range", ignoreCase = true)) {
                                reqBuilder.header(k, v)
                            }
                        }
                        reqBuilder.header("Range", "bytes=${range.start}-${range.end}")
                    }
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        val bytes = resp.body?.bytes()
                        if (bytes != null) {
                            if (range == null && resp.code == 200) {
                                return@withContext FetchAttempt.Success(bytes)
                            }
                            if (range != null &&
                                resp.code == 206 &&
                                bytes.size == range.end - range.start + 1 &&
                                (resp.header("content-range") ?: "").startsWith(
                                    "bytes ${range.start}-${range.end}/",
                                )
                            ) {
                                return@withContext FetchAttempt.Success(bytes)
                            }
                        }
                        if (resp.code >= 400) FetchAttempt.PermanentFailure else FetchAttempt.Retryable
                    }
                } catch (_: Exception) {
                    FetchAttempt.Retryable
                }
            }
            when (result) {
                is FetchAttempt.Success -> return result.data
                FetchAttempt.PermanentFailure -> return null
                FetchAttempt.Retryable -> {
                    if (attempt < SEGMENT_ATTEMPTS) {
                        delay(SEGMENT_RETRY_DELAY_MS * attempt)
                    }
                }
            }
        }
        return null
    }

    private sealed interface FetchAttempt {
        data class Success(val data: ByteArray) : FetchAttempt
        data object PermanentFailure : FetchAttempt
        data object Retryable : FetchAttempt
    }

    companion object {
        private const val DEFAULT_CONCURRENCY = 4
        private const val SEGMENT_ATTEMPTS = 3
        private const val SEGMENT_RETRY_DELAY_MS = 400L
        private const val AUDIO_SHARE = 0.08

        private val LINE_SPLIT_REGEX = Regex("""\r?\n""")
        private val QUALITY_NUM_REGEX = Regex("""(\d{3,4})""")
        private val BYTERANGE_REGEX = Regex("""^(\d+)(?:@(\d+))?$""")
        private val EXT_X_MAP_REGEX = Regex("""#EXT-X-MAP:""")

        private fun resolveRef(ref: String, base: String): String {
            if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
            return runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)
        }

        /** Wires [DownloadServiceHooks.runHlsDownload] & [DownloadSubtitlesHooks.fetchHlsSubtitleTracks]. */
        fun bindDownloadHooks() {
            DownloadServiceHooks.runHlsDownload = { req ->
                HlsDownloader(req.client).download(
                    url = req.url,
                    headers = req.headers,
                    outputPath = req.outputPath,
                    preferredQuality = req.preferredQuality,
                    onProgress = req.onProgress,
                    canceled = req.canceled,
                    connections = req.connections,
                    checkpointDirectory = req.checkpointDirectory,
                    onSegmentBytes = req.onSegmentBytes,
                )
            }
            DownloadSubtitlesHooks.fetchHlsSubtitleTracks = { client, url, headers, canceled ->
                HlsDownloader(client).fetchSubtitleTracks(
                    masterUrl = url,
                    headers = headers,
                    canceled = canceled,
                )
            }
        }
    }
}

/**
 * AES-128-CBC decrypt with PKCS7 unpadding (HLS segment encryption). Returns
 * the input unchanged when it isn't block-aligned.
 */
fun hlsAesCbcDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
    if (data.isEmpty() || data.size % 16 != 0) return data
    val cipher = Cipher.getInstance("AES/CBC/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    val out = cipher.doFinal(data)
    val pad = out[out.size - 1].toInt() and 0xFF
    if (pad in 1..16 && pad <= out.size) {
        var valid = true
        for (k in (out.size - pad) until out.size) {
            if ((out[k].toInt() and 0xFF) != pad) {
                valid = false
                break
            }
        }
        if (valid) return out.copyOfRange(0, out.size - pad)
    }
    return out
}

/** 16-byte big-endian IV from a segment's media-sequence number. */
fun hlsSeqIv(seq: Int): ByteArray {
    val iv = ByteArray(16)
    var v = seq
    for (i in 15 downTo 0) {
        if (v == 0) break
        iv[i] = (v and 0xFF).toByte()
        v = v ushr 8
    }
    return iv
}

/**
 * Strip a decoy/junk prefix prepended by anti-scrape CDNs before the real
 * 188-byte-aligned MPEG-TS stream (3 consecutive `0x47` sync bytes).
 */
fun hlsStripToTsSync(seg: ByteArray): ByteArray {
    val ts = 188
    if (seg.size < ts * 3) return seg
    val sync = 0x47.toByte()
    val maxStart = seg.size - ts * 2
    val scanEnd = minOf(maxStart, 4096)
    for (i in 0 until scanEnd) {
        if (seg[i] == sync && seg[i + ts] == sync && seg[i + ts * 2] == sync) {
            return if (i == 0) seg else seg.copyOfRange(i, seg.size)
        }
    }
    return seg
}

/** Parse an `IV=0x...` hex string into 16 bytes, or null if malformed. */
fun hlsParseHexIv(s: String): ByteArray? {
    var h = s.trim()
    if (h.startsWith("0x") || h.startsWith("0X")) h = h.substring(2)
    if (h.length != 32) return null
    val out = ByteArray(16)
    for (i in 0 until 16) {
        val b = h.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
        out[i] = b.toByte()
    }
    return out
}
