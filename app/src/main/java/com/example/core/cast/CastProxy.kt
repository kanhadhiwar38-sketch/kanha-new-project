/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/cast/cast_proxy.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.cast

import com.example.core.download.hlsFirstUriLine
import com.example.core.download.hlsSegmentMagic
import com.example.core.download.hlsUnwrapSegment
import com.example.core.download.isoLooksLikeFmp4
import com.example.core.logging.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

private val URI_ATTR_REGEX = Regex("""URI="([^"]*)"""")
private val M4S_EXT_REGEX = Regex("""\.m4s(\?|"|\s|$)""")
private val CMFV_EXT_REGEX = Regex("""\.cmfv(\?|"|\s|$)""")
private val TS_EXT_REGEX = Regex("""\.ts(\?|"|\s|$)""")
private val STREAM_INF_REGEX = Regex("""^#EXT-X-STREAM-INF""", RegexOption.MULTILINE)
private val SRT_TIMECODE_REGEX = Regex("""\d{2}:\d{2}:\d{2},\d{3}\s*-->\s*\d{2}:\d{2}:\d{2},\d{3}""")
private val SRT_COMMA_REGEX = Regex("""(\d{2}:\d{2}:\d{2}),(\d{3})""")
private val BYTE_RANGE_REGEX = Regex("""bytes=(\d+)-(\d*)""")

/**
 * Rewrites an HLS playlist so every URI it references — variant playlists,
 * media segments, encryption keys, alternate audio/subtitle renditions and
 * init maps — routes back through the local cast proxy.
 */
fun rewriteHlsPlaylist(
    body: String,
    base: URI,
    proxify: (URI) -> String,
): String {
    val out = StringBuilder()
    for (raw in body.replace("\r\n", "\n").split('\n')) {
        val line = raw.trimEnd()
        if (line.isEmpty()) {
            out.append('\n')
            continue
        }
        if (line.startsWith('#')) {
            out.append(rewriteUriAttr(line, base, proxify)).append('\n')
            continue
        }
        val resolved = runCatching { base.resolve(line) }.getOrNull() ?: continue
        out.append(proxify(resolved)).append('\n')
    }
    return out.toString()
}

private fun rewriteUriAttr(line: String, base: URI, proxify: (URI) -> String): String =
    URI_ATTR_REGEX.replace(line) { m ->
        val rawUri = m.groupValues[1]
        val resolved = runCatching { base.resolve(rawUri) }.getOrNull()
        val replacement = if (resolved != null) proxify(resolved) else rawUri
        """URI="$replacement""""
    }

enum class CastHlsContainer { TS, FMP4 }

/** Peek a playlist and decide TS vs fMP4. */
fun sniffHlsContainer(body: String): CastHlsContainer? {
    val lower = body.lowercase(Locale.ROOT)
    if (lower.contains("#ext-x-map") ||
        M4S_EXT_REGEX.containsMatchIn(lower) ||
        CMFV_EXT_REGEX.containsMatchIn(lower)
    ) {
        return CastHlsContainer.FMP4
    }
    if (TS_EXT_REGEX.containsMatchIn(lower)) {
        return CastHlsContainer.TS
    }
    return null
}

/** Decode a playlist body that may still be gzip/deflate compressed. */
fun decodePossiblyCompressedUtf8(raw: ByteArray, contentEncoding: String? = null): String {
    if (raw.isEmpty()) return ""
    val payload = decompressIfNeeded(raw, contentEncoding)
    return String(payload, Charsets.UTF_8)
}

private fun decompressIfNeeded(raw: ByteArray, contentEncoding: String?): ByteArray {
    if (raw.isEmpty()) return raw
    val enc = contentEncoding?.lowercase(Locale.ROOT)
    val gzipMagic = raw.size >= 2 && (raw[0].toInt() and 0xFF) == 0x1F && (raw[1].toInt() and 0xFF) == 0x8B
    if (enc == "gzip" || gzipMagic) {
        return GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
    }
    if (enc == "deflate") {
        return InflaterInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
    }
    return raw
}

/** First `#EXT-X-STREAM-INF` variant URI, resolved against [base]. */
fun firstHlsVariantUri(body: String, base: URI): String? {
    var pending = false
    for (raw in body.replace("\r\n", "\n").split('\n')) {
        val line = raw.trim()
        if (line.startsWith("#EXT-X-STREAM-INF")) {
            pending = true
            continue
        }
        if (pending && line.isNotEmpty() && !line.startsWith("#")) {
            return runCatching { base.resolve(line).toString() }.getOrNull()
        }
    }
    return null
}

fun hlsVariantCount(body: String): Int =
    STREAM_INF_REGEX.findAll(body).count()

fun looksSubtitleUri(uri: String): Boolean {
    val path = uri.lowercase(Locale.ROOT).substringBefore('?')
    return path.endsWith(".vtt") ||
        path.endsWith(".srt") ||
        path.endsWith(".ass") ||
        path.endsWith(".ssa")
}

fun looksLikeSrt(text: String): Boolean {
    val t = text.trimStart()
    if (t.uppercase(Locale.ROOT).startsWith("WEBVTT")) return false
    return SRT_TIMECODE_REGEX.containsMatchIn(t)
}

fun srtToWebVtt(srt: String): String {
    val text = srt.removePrefix("\uFEFF")
    if (text.trimStart().uppercase(Locale.ROOT).startsWith("WEBVTT")) return text
    val converted = SRT_COMMA_REGEX.replace(text) { m ->
        "${m.groupValues[1]}.${m.groupValues[2]}"
    }
    return "WEBVTT\n\n$converted"
}

fun looksDisguisedHlsSegment(uri: String): Boolean {
    val path = uri.lowercase(Locale.ROOT).substringBefore('?')
    val real = listOf(".ts", ".m4s", ".mp4", ".m4v", ".aac", ".m4a", ".cmfv", ".cmfa")
    return real.none { path.endsWith(it) }
}

fun castProxyEncodedPayload(segs: List<String>, queryU: String?): String? {
    if (!queryU.isNullOrEmpty()) return queryU
    if (segs.size >= 3 && segs[0] == "p") return segs[2]
    return null
}

fun isPrivateLanIp(ip: String): Boolean {
    if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
    if (ip.startsWith("172.")) {
        val parts = ip.split('.')
        val second = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return second in 16..31
    }
    return false
}

fun isUsableCastInterface(name: String): Boolean {
    val n = name.lowercase(Locale.ROOT)
    val bad = listOf("tun", "tap", "ppp", "rmnet", "wg", "utun", "ipsec", "vpn", "pdp")
    return bad.none { n.startsWith(it) }
}

/**
 * Exact Kotlin port of `CastProxyServer` from
 * `lib/core/cast/cast_proxy.dart`.
 *
 * On-device HTTP server using `java.net.ServerSocket` + OkHttp that lets a
 * Chromecast play header-locked streams with transparent HLS rewriting,
 * decoy unwrapping, SRT -> WebVTT conversion, and Range serving.
 */
class CastProxyServer(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var token: String? = null

    @Volatile
    private var basePrefix: String? = null

    @Volatile
    private var headers: Map<String, String> = emptyMap()

    val isRunning: Boolean
        get() = serverSocket != null && serverSocket?.isClosed == false

    @Volatile
    var lastHlsSegmentFormat: String? = null
        private set

    @Volatile
    var lastHlsVideoSegmentFormat: String? = null
        private set

    @Volatile
    var lastUpstreamUrl: String? = null
        private set

    suspend fun serve(
        upstreamUrl: String,
        headers: Map<String, String>?,
    ): String? = withContext(Dispatchers.IO) {
        this@CastProxyServer.headers = headers ?: emptyMap()
        lastHlsSegmentFormat = null
        lastHlsVideoSegmentFormat = null
        lastUpstreamUrl = upstreamUrl
        ensureStarted()
        val srv = serverSocket ?: return@withContext null
        val ip = lanIp() ?: return@withContext null
        basePrefix = "http://$ip:${srv.localPort}/p/$token"
        sniffFormats(upstreamUrl)
        proxify(lastUpstreamUrl ?: upstreamUrl)
    }

    fun proxify(upstreamUrl: String): String? {
        val prefix = basePrefix ?: return null
        val encoded = upstreamUrl.toByteArray(Charsets.UTF_8).toByteString().base64Url()
        val lower = upstreamUrl.lowercase(Locale.ROOT)
        val name = when {
            lower.contains(".m3u8") -> "master.m3u8"
            looksSubtitleUri(upstreamUrl) -> "subs.vtt"
            else -> "seg"
        }
        return "$prefix/$encoded/$name"
    }

    private fun ensureStarted() {
        if (isRunning) return
        token = randomToken()
        val srv = ServerSocket(0, 50, InetAddress.getByName("0.0.0.0"))
        serverSocket = srv
        acceptJob = scope.launch {
            while (isActive && !srv.isClosed) {
                val client = runCatching { srv.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        basePrefix = null
        token = null
        acceptJob?.cancel()
        acceptJob = null
        val s = serverSocket
        serverSocket = null
        runCatching { s?.close() }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching { client.soTimeout = 20_000 }
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            try {
                val request = readHttpRequest(input) ?: return
                if (request.method == "OPTIONS") {
                    writeHttpResponse(output, 204, "No Content", null, ByteArray(0))
                    return
                }
                val parsedUri = runCatching { URI(request.target) }.getOrNull()
                val segs = parsedUri?.path.orEmpty().split('/').filter { it.isNotEmpty() }
                val activeToken = token
                if (activeToken == null || segs.size < 2 || segs[0] != "p" || segs[1] != activeToken) {
                    writeHttpResponse(output, 403, "Forbidden", "text/plain", ByteArray(0))
                    return
                }
                val queryU = queryParam(parsedUri?.rawQuery, "u")
                val encoded = castProxyEncodedPayload(segs, queryU)
                if (encoded == null) {
                    writeHttpResponse(output, 400, "Bad Request", "text/plain", ByteArray(0))
                    return
                }
                val decodedBytes = decodeBase64Flexible(encoded)
                if (decodedBytes == null) {
                    writeHttpResponse(output, 400, "Bad Request", "text/plain", ByteArray(0))
                    return
                }
                val targetUrl = String(decodedBytes, Charsets.UTF_8)
                val targetUri = URI(targetUrl)

                val reqBuilder = Request.Builder().url(targetUrl)
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                val looksHls = (targetUri.path ?: "").lowercase(Locale.ROOT).endsWith(".m3u8")
                if (looksHls) {
                    reqBuilder.header("Accept-Encoding", "identity")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { upRes ->
                    val ctype = upRes.header("Content-Type")?.lowercase(Locale.ROOT).orEmpty()
                    val encHeader = upRes.header("Content-Encoding")
                    val raw = upRes.body?.bytes() ?: ByteArray(0)
                    val uncomp = decompressIfNeeded(raw, encHeader)

                    val isHls = looksHls || ctype.contains("mpegurl")
                    val destName = segs.lastOrNull()?.lowercase(Locale.ROOT).orEmpty()
                    val isSub = looksSubtitleUri(targetUri.path.orEmpty()) || destName == "subs.vtt"

                    when {
                        isHls -> {
                            val body = String(uncomp, Charsets.UTF_8)
                            val rewritten = rewriteHlsPlaylist(body, targetUri) { abs ->
                                proxify(abs.toString()) ?: abs.toString()
                            }
                            writeHttpResponse(
                                output,
                                200,
                                "OK",
                                "application/vnd.apple.mpegurl; charset=utf-8",
                                rewritten.toByteArray(Charsets.UTF_8),
                            )
                        }
                        isSub -> {
                            var text = String(uncomp, Charsets.UTF_8)
                            if (looksLikeSrt(text) ||
                                (targetUri.path ?: "").lowercase(Locale.ROOT).endsWith(".srt")
                            ) {
                                text = srtToWebVtt(text)
                            }
                            writeHttpResponse(
                                output,
                                200,
                                "OK",
                                "text/vtt; charset=utf-8",
                                text.toByteArray(Charsets.UTF_8),
                            )
                        }
                        else -> {
                            val media = hlsUnwrapSegment(uncomp) ?: uncomp
                            val mime = mediaMime(media)
                            val rangeHeader = request.headers["range"]
                            writeMedia(output, media, mime = mime, rangeHeader = rangeHeader)
                        }
                    }
                }
            } catch (t: Throwable) {
                log("[cast-proxy] error: ${t.message}", level = "E")
                runCatching {
                    writeHttpResponse(output, 502, "Bad Gateway", "text/plain", ByteArray(0))
                }
            }
        }
    }

    private fun decodeBase64Flexible(raw: String): ByteArray? {
        val padded = when (raw.length % 4) {
            2 -> "$raw=="
            3 -> "$raw="
            else -> raw
        }.replace('-', '+').replace('_', '/')
        return padded.decodeBase64()?.toByteArray()
    }

    private fun mediaMime(media: ByteArray): String {
        if (media.isNotEmpty() && (media[0].toInt() and 0xFF) == 0x47) return "video/mp2t"
        if (isoLooksLikeFmp4(media)) return "video/mp4"
        return "application/octet-stream"
    }

    private fun writeMedia(
        output: BufferedOutputStream,
        data: ByteArray,
        mime: String,
        rangeHeader: String?,
    ) {
        val range = byteRange(rangeHeader, data.size)
        if (range != null) {
            val (start, end) = range
            val slice = data.copyOfRange(start, end + 1)
            writeHttpResponse(
                output = output,
                status = 206,
                reason = "Partial Content",
                contentType = mime,
                body = slice,
                extraHeaders = mapOf(
                    "Accept-Ranges" to "bytes",
                    "Content-Range" to "bytes $start-$end/${data.size}",
                ),
            )
        } else {
            writeHttpResponse(
                output = output,
                status = 200,
                reason = "OK",
                contentType = mime,
                body = data,
                extraHeaders = mapOf("Accept-Ranges" to "bytes"),
            )
        }
    }

    private fun byteRange(header: String?, length: Int): Pair<Int, Int>? {
        if (header == null || length <= 0) return null
        val m = BYTE_RANGE_REGEX.find(header) ?: return null
        val start = m.groupValues[1].toIntOrNull() ?: 0
        val rawEnd = m.groupValues[2]
        val end = if (rawEnd.isEmpty()) length - 1 else (rawEnd.toIntOrNull() ?: (length - 1))
        if (start >= length || start > end) return null
        return start to end.coerceIn(start, length - 1)
    }

    private fun fetchBytes(url: String): ByteArray? = runCatching {
        val reqBuilder = Request.Builder().url(url).header("Accept-Encoding", "identity")
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        httpClient.newCall(reqBuilder.build()).execute().use { res ->
            if (res.code >= 400) return null
            val raw = res.body?.bytes() ?: return null
            decompressIfNeeded(raw, res.header("Content-Encoding"))
        }
    }.getOrNull()

    private fun fetchText(url: String): String? =
        fetchBytes(url)?.let { String(it, Charsets.UTF_8) }

    private fun sniffFormats(upstreamUrl: String) {
        fun apply(c: CastHlsContainer) {
            when (c) {
                CastHlsContainer.FMP4 -> {
                    lastHlsSegmentFormat = "fmp4"
                    lastHlsVideoSegmentFormat = "fmp4"
                }
                CastHlsContainer.TS -> {
                    lastHlsSegmentFormat = "ts"
                    lastHlsVideoSegmentFormat = "mpeg2_ts"
                }
            }
        }

        try {
            if (!upstreamUrl.contains(".m3u8", ignoreCase = true)) return
            var body = fetchText(upstreamUrl) ?: return
            var container = sniffHlsContainer(body)
            if (container == null) {
                val variant = firstHlsVariantUri(body, URI(upstreamUrl))
                if (variant != null) {
                    if (hlsVariantCount(body) == 1) lastUpstreamUrl = variant
                    body = fetchText(variant) ?: body
                    container = sniffHlsContainer(body)
                }
            }
            if (container == null) {
                val first = hlsFirstUriLine(body)
                if (first != null) {
                    val abs = URI(lastUpstreamUrl ?: upstreamUrl).resolve(first)
                    if (looksDisguisedHlsSegment(abs.path.orEmpty())) {
                        val bytes = fetchBytes(abs.toString())
                        if (bytes != null) {
                            val media = hlsUnwrapSegment(bytes) ?: bytes
                            if (media.isNotEmpty() && (media[0].toInt() and 0xFF) == 0x47) {
                                container = CastHlsContainer.TS
                            } else if (isoLooksLikeFmp4(media)) {
                                container = CastHlsContainer.FMP4
                            }
                            log("[cast-proxy] sniff segment ${hlsSegmentMagic(bytes)} -> ${container ?: "unknown"}")
                        }
                    }
                }
            }
            apply(container ?: CastHlsContainer.TS)
            val kind = if (container == null) "defaulted" else "playlist"
            val flat = if (lastUpstreamUrl != upstreamUrl) ", flattened" else ""
            log("[cast-proxy] sniff ${lastHlsSegmentFormat ?: "none"} ($kind$flat)")
        } catch (t: Throwable) {
            apply(CastHlsContainer.TS)
            log("[cast-proxy] sniff failed: ${t.message}", level = "W")
        }
    }

    private fun lanIp(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        fun firstV4(filter: (NetworkInterface, Inet4Address) -> Boolean): String? {
            for (iface in ifaces) {
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && filter(iface, addr)) {
                        return addr.hostAddress
                    }
                }
            }
            return null
        }

        // Pass 1: Wi-Fi with RFC-1918 LAN IP.
        firstV4 { iface, addr ->
            val ip = addr.hostAddress.orEmpty()
            isUsableCastInterface(iface.name) && isWifiInterface(iface.name) && isPrivateLanIp(ip)
        }
            // Pass 2: Any usable interface with RFC-1918 LAN IP.
            ?: firstV4 { iface, addr ->
                val ip = addr.hostAddress.orEmpty()
                isUsableCastInterface(iface.name) && isPrivateLanIp(ip)
            }
            // Pass 3: First non-loopback IPv4.
            ?: firstV4 { _, _ -> true }
    }.getOrNull()

    private fun isWifiInterface(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("en")
    }

    private fun randomToken(): String {
        val r = SecureRandom()
        return buildString(16) {
            repeat(16) { append(r.nextInt(16).toString(16)) }
        }
    }

    private fun log(message: String, level: String = "I") {
        AppLogger.instance.log(message, level = level)
    }

    private data class HttpReq(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpReq? {
        val lines = mutableListOf<String>()
        val lineBuf = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) {
                val s = lineBuf.toString().trimEnd('\r')
                lineBuf.clear()
                if (s.isEmpty()) break
                lines.add(s)
            } else {
                lineBuf.append(b.toChar())
            }
        }
        val requestLine = lines.firstOrNull() ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase(Locale.ROOT)] =
                    lines[i].substring(idx + 1).trim()
            }
        }
        return HttpReq(parts[0].uppercase(Locale.ROOT), parts[1], headers)
    }

    private fun writeHttpResponse(
        output: BufferedOutputStream,
        status: Int,
        reason: String,
        contentType: String?,
        body: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
        sb.append("Access-Control-Allow-Headers: Range, Origin, Accept, Content-Type\r\n")
        sb.append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges, Content-Type\r\n")
        if (contentType != null) {
            sb.append("Content-Type: ").append(contentType).append("\r\n")
        }
        extraHeaders.forEach { (k, v) ->
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun queryParam(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrEmpty()) return null
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            val k = if (idx < 0) pair else pair.substring(0, idx)
            if (k == name) {
                return if (idx < 0) "" else java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }
        }
        return null
    }
}
