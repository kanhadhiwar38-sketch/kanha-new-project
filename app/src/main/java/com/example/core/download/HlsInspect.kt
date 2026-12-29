/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/hls_downloader.dart (playlist & container inspection)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.playback.hlsAttr
import com.example.core.playback.parseHlsMaster
import java.net.URI
import java.util.Locale
import kotlin.math.abs

/** First non-comment URI line in an HLS playlist (variant or segment). */
fun hlsFirstUriLine(playlist: String): String? {
    var expectUri = false
    for (raw in playlist.split('\n')) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        val upper = line.uppercase(Locale.ROOT)
        if (upper.startsWith("#EXT-X-I-FRAME-STREAM-INF")) continue
        if (upper.startsWith("#EXT-X-STREAM-INF") || upper.startsWith("#EXTINF")) {
            expectUri = true
            continue
        }
        if (line.startsWith("#")) continue
        if (expectUri) return line
    }
    for (raw in playlist.split('\n')) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        return line
    }
    return null
}

fun hlsPlaylistIsMaster(playlist: String): Boolean = playlist.contains("#EXT-X-STREAM-INF")

fun hlsPlaylistIsEncrypted(playlist: String): Boolean {
    val u = playlist.uppercase(Locale.ROOT)
    return u.contains("#EXT-X-KEY:METHOD=AES-128") || u.contains("#EXT-X-KEY:METHOD=SAMPLE-AES")
}

/**
 * Peel a decoy image/junk prefix off a disguised HLS segment (`.jpg` / PNG
 * wrappers used by some CDNs). Scans for MPEG-TS sync or ISO-BMFF boxes.
 */
fun hlsUnwrapSegment(seg: ByteArray, scanLimit: Int = 128 * 1024): ByteArray? {
    if (seg.size < 12) return seg
    val sync = 0x47.toByte()
    if (seg[0] == sync && hasTsSync(seg, 188, 0)) return seg
    if (isoLooksLikeFmp4(seg)) return seg
    val limit = minOf(seg.size, scanLimit)
    val ts = 188
    val tsEnd = limit - ts * 3
    for (i in 1..tsEnd) {
        if (seg[i] == sync &&
            seg[i + ts] == sync &&
            seg[i + ts * 2] == sync &&
            (i + ts * 3 >= seg.size || seg[i + ts * 3] == sync)
        ) {
            return seg.copyOfRange(i, seg.size)
        }
    }
    for (i in 4..(limit - 8)) {
        val a = u8(seg[i])
        val b = u8(seg[i + 1])
        val c = u8(seg[i + 2])
        val d = u8(seg[i + 3])
        val ftyp = a == 0x66 && b == 0x74 && c == 0x79 && d == 0x70
        val styp = a == 0x73 && b == 0x74 && c == 0x79 && d == 0x70
        val moof = a == 0x6d && b == 0x6f && c == 0x6f && d == 0x66
        if (ftyp || styp || moof) {
            return seg.copyOfRange(i - 4, seg.size)
        }
    }
    return null
}

fun hlsSegmentMagic(data: ByteArray): String {
    val n = minOf(data.size, 8)
    val hex = (0 until n).joinToString(" ") { "%02x".format(u8(data[it])) }
    if (n >= 2 && u8(data[0]) == 0xFF && u8(data[1]) == 0xD8) return "jpeg $hex"
    if (n >= 4 && u8(data[0]) == 0x89 && u8(data[1]) == 0x50) return "png $hex"
    if (n >= 4 && u8(data[0]) == 0x47) return "ts $hex"
    if (isoLooksLikeFmp4(data)) return "fmp4 $hex"
    return hex
}

fun mpegTsFirstPtsSeconds(data: ByteArray): Double? {
    val inspect = mpegTsInspect(data)
    return inspect.videoPts ?: inspect.audioPts
}

data class MpegTsInspect(
    val pcr: Double? = null,
    val videoPts: Double? = null,
    val audioPts: Double? = null,
    val videoPid: Int? = null,
    val audioPid: Int? = null,
    val ptsSamples: List<Double> = emptyList(),
) {
    /** Sidecar VTT origin: audio-behind-video skew, then Apple-style PTS/PCR padding. */
    val epoch: Double?
        get() {
            val a = audioPts
            val v = videoPts
            if (a != null && v != null) {
                val skew = a - v
                if (skew in 0.5..60.0) return a
            }
            return inPaddingRange(v) ?: inPaddingRange(a) ?: inPaddingRange(pcr)
        }

    val summary: String
        get() {
            fun f(v: Double?): String = if (v == null) "-" else String.format(Locale.ROOT, "%.3f", v)
            val skew = if (audioPts != null && videoPts != null) {
                String.format(Locale.ROOT, "%.3f", audioPts - videoPts)
            } else {
                "-"
            }
            return "pcr=${f(pcr)}s videoPts=${f(videoPts)}s audioPts=${f(audioPts)}s " +
                "avSkew=${skew}s vpid=${videoPid ?: "-"} apid=${audioPid ?: "-"}"
        }
}

private fun inPaddingRange(t: Double?): Double? =
    if (t == null || t < 8.0 || t > 30.0) null else t

fun mpegTsInspect(data: ByteArray): MpegTsInspect {
    val bytes = if (data.size >= 188 * 3) hlsStripToTsSync(data) else data
    val packetSize = tsPacketSize(bytes) ?: return MpegTsInspect()
    val hdr = if (packetSize == 192) 4 else 0
    var i = 0
    var pcr: Double? = null
    var paddingPcr: Double? = null
    var videoPts: Double? = null
    var audioPts: Double? = null
    var pmtPid: Int? = null
    var videoPid: Int? = null
    var audioPid: Int? = null
    val audioPids = HashSet<Int>()
    val videoPids = HashSet<Int>()
    val pmtSeen = HashSet<Int>()
    val ptsSamples = mutableListOf<Double>()

    while (i + packetSize <= bytes.size) {
        val sync = i + hdr
        if (u8(bytes[sync]) != 0x47) {
            i += 1
            continue
        }
        val b1 = u8(bytes[sync + 1])
        val b2 = u8(bytes[sync + 2])
        val b3 = u8(bytes[sync + 3])
        val pusi = (b1 and 0x40) != 0
        val pid = ((b1 and 0x1F) shl 8) or b2
        val adapt = (b3 shr 4) and 0x3
        var payload = sync + 4
        if (adapt == 2 || adapt == 3) {
            val adaptLen = u8(bytes[sync + 4])
            if (adaptLen > 0 && payload + 1 + adaptLen <= sync + 188) {
                val flags = u8(bytes[sync + 5])
                if ((flags and 0x10) != 0 && sync + 12 <= bytes.size) {
                    val parsed = mpegTsPcr(bytes, sync + 6)
                    if (pcr == null) pcr = parsed
                    if (paddingPcr == null) paddingPcr = inPaddingRange(parsed)
                }
            }
            payload = sync + 5 + adaptLen
        }
        i += packetSize
        if (pid == 0x1FFF || !pusi || payload >= sync + 188) continue
        if (pid == 0) {
            if (pmtPid == null) pmtPid = patProgramMapPid(bytes, payload, sync + 188)
            continue
        }
        if (pmtPid != null && pid == pmtPid && !pmtSeen.contains(pid)) {
            pmtSeen.add(pid)
            val pmt = pmtAvPids(bytes, payload, sync + 188)
            if (videoPid == null) videoPid = pmt.video
            if (audioPid == null) audioPid = pmt.audio
            pmt.video?.let { videoPids.add(it) }
            audioPids.addAll(pmt.audios)
            continue
        }
        if (payload + 14 > sync + 188) continue
        if (u8(bytes[payload]) != 0 || u8(bytes[payload + 1]) != 0 || u8(bytes[payload + 2]) != 1) {
            continue
        }
        if ((u8(bytes[payload + 6]) and 0xC0) != 0x80) continue
        val ptsDts = (u8(bytes[payload + 7]) shr 6) and 0x3
        if (ptsDts < 2) continue
        if (!mpegTsPtsMarkersOk(bytes, payload + 9)) continue
        val pts = mpegTsPts(bytes, payload + 9).toDouble() / 90000.0
        if (ptsSamples.size < 8) ptsSamples.add(pts)
        val streamId = u8(bytes[payload + 3])
        val isVideo = (streamId in 0xE0..0xEF) || videoPids.contains(pid)
        val isAudio = (streamId in 0xC0..0xDF) || streamId == 0xBD || audioPids.contains(pid)
        if (isVideo && videoPts == null) videoPts = pts
        if (isAudio && audioPts == null) audioPts = pts
    }
    return MpegTsInspect(
        pcr = paddingPcr ?: pcr,
        videoPts = videoPts,
        audioPts = audioPts,
        videoPid = videoPid,
        audioPid = audioPid,
        ptsSamples = ptsSamples,
    )
}

private inline fun u8(b: Byte): Int = b.toInt() and 0xFF

private fun mpegTsPcr(b: ByteArray, i: Int): Double? {
    if (i + 6 > b.size) return null
    val base = (u8(b[i]).toLong() shl 25) or
        (u8(b[i + 1]).toLong() shl 17) or
        (u8(b[i + 2]).toLong() shl 9) or
        (u8(b[i + 3]).toLong() shl 1) or
        ((u8(b[i + 4]) shr 7) and 1).toLong()
    return base.toDouble() / 90000.0
}

private fun mpegTsPtsMarkersOk(b: ByteArray, i: Int): Boolean {
    if (i + 5 > b.size) return false
    val prefix = u8(b[i]) and 0xF1
    if (prefix != 0x21 && prefix != 0x31) return false
    return (u8(b[i + 2]) and 1) == 1 && (u8(b[i + 4]) and 1) == 1
}

private fun patProgramMapPid(b: ByteArray, payload: Int, end: Int): Int? {
    var o = payload
    if (o >= end) return null
    o += 1 + u8(b[o])
    if (o + 8 > end || u8(b[o]) != 0) return null
    val sectionLen = ((u8(b[o + 1]) and 0x0F) shl 8) or u8(b[o + 2])
    val sectionEnd = o + 3 + sectionLen - 4
    o += 8
    while (o + 4 <= sectionEnd && o + 4 <= end) {
        val prog = (u8(b[o]) shl 8) or u8(b[o + 1])
        val pid = ((u8(b[o + 2]) and 0x1F) shl 8) or u8(b[o + 3])
        o += 4
        if (prog != 0) return pid
    }
    return null
}

private class PmtAvPids(
    val video: Int? = null,
    val audio: Int? = null,
    val audios: Set<Int> = emptySet(),
)

private val VIDEO_STREAM_TYPES = setOf(0x01, 0x02, 0x10, 0x1B, 0x24, 0x20, 0x27, 0xDB, 0xEA)
private val AUDIO_STREAM_TYPES = setOf(0x03, 0x04, 0x0F, 0x11, 0x81, 0x87, 0x06, 0x83, 0x84)

private fun pmtAvPids(b: ByteArray, payload: Int, end: Int): PmtAvPids {
    var o = payload
    if (o >= end) return PmtAvPids()
    o += 1 + u8(b[o])
    if (o + 12 > end || u8(b[o]) != 0x02) return PmtAvPids()
    val sectionLen = ((u8(b[o + 1]) and 0x0F) shl 8) or u8(b[o + 2])
    val sectionEnd = o + 3 + sectionLen - 4
    val progInfo = ((u8(b[o + 10]) and 0x0F) shl 8) or u8(b[o + 11])
    o += 12 + progInfo
    var video: Int? = null
    var audio: Int? = null
    val audios = HashSet<Int>()
    while (o + 5 <= sectionEnd && o + 5 <= end) {
        val streamType = u8(b[o])
        val epid = ((u8(b[o + 1]) and 0x1F) shl 8) or u8(b[o + 2])
        val esInfo = ((u8(b[o + 3]) and 0x0F) shl 8) or u8(b[o + 4])
        o += 5 + esInfo
        if (video == null && VIDEO_STREAM_TYPES.contains(streamType)) video = epid
        if (AUDIO_STREAM_TYPES.contains(streamType)) {
            if (audio == null) audio = epid
            audios.add(epid)
        }
    }
    return PmtAvPids(video = video, audio = audio, audios = audios)
}

private fun tsPacketSize(bytes: ByteArray): Int? {
    if (hasTsSync(bytes, 188, 0)) return 188
    if (hasTsSync(bytes, 192, 4)) return 192
    if (bytes.size >= 188 && u8(bytes[0]) == 0x47) return 188
    val limit = minOf(bytes.size, 4096)
    for (i in 0 until (limit - 564)) {
        if (u8(bytes[i]) == 0x47 && u8(bytes[i + 188]) == 0x47 && u8(bytes[i + 376]) == 0x47) {
            return 188
        }
    }
    return null
}

private fun hasTsSync(bytes: ByteArray, packetSize: Int, header: Int): Boolean {
    if (bytes.size < packetSize * 3) return false
    return u8(bytes[header]) == 0x47 &&
        u8(bytes[header + packetSize]) == 0x47 &&
        u8(bytes[header + packetSize * 2]) == 0x47
}

private fun mpegTsPts(bytes: ByteArray, i: Int): Long {
    val b0 = u8(bytes[i]).toLong()
    val b1 = u8(bytes[i + 1]).toLong()
    val b2 = u8(bytes[i + 2]).toLong()
    val b3 = u8(bytes[i + 3]).toLong()
    val b4 = u8(bytes[i + 4]).toLong()
    return ((b0 and 0x0E) shl 29) or
        (b1 shl 22) or
        ((b2 and 0xFE) shl 14) or
        (b3 shl 7) or
        ((b4 and 0xFE) shr 1)
}

fun isoLooksLikeFmp4(data: ByteArray): Boolean {
    if (data.size < 8) return false
    val type = String(data, 4, 4, Charsets.US_ASCII)
    return type == "ftyp" || type == "styp" || type == "moof" || type == "moov" || type == "sidx"
}

fun hlsExtXMapUri(playlist: String): String? {
    for (raw in playlist.split('\n')) {
        val line = raw.trim()
        if (!line.uppercase(Locale.ROOT).startsWith("#EXT-X-MAP:")) continue
        return hlsAttr(line, "URI")
    }
    return null
}

private val EXT_X_START_REGEX = Regex("""#EXT-X-START:[^\n]*TIME-OFFSET=(-?[\d.]+)""", RegexOption.IGNORE_CASE)
private val DATE_RANGE_DUR_REGEX = Regex("""#EXT-X-DATERANGE:[^\n]*DURATION=([\d.]+)""", RegexOption.IGNORE_CASE)
private val HLS_HEX_ID_REGEX = Regex("""^[a-fA-F0-9]{32}$""")

fun hlsExtXStartOffset(playlist: String): Double? {
    val m = EXT_X_START_REGEX.find(playlist) ?: return null
    return m.groupValues[1].toDoubleOrNull()
}

data class HlsMediaSegment(
    val duration: Double,
    val uri: String,
    val discontinuity: Boolean,
)

/** Media playlist segments in file order (relative URIs left unresolved). */
fun hlsMediaSegments(playlist: String, max: Int = 32): List<HlsMediaSegment> {
    val out = mutableListOf<HlsMediaSegment>()
    var pendingDuration = 0.0
    var pendingDisc = false
    var haveDuration = false
    for (raw in playlist.split('\n')) {
        if (out.size >= max) break
        val line = raw.trim()
        if (line.isEmpty()) continue
        val upper = line.uppercase(Locale.ROOT)
        if (upper.startsWith("#EXT-X-DISCONTINUITY") && !upper.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")) {
            pendingDisc = true
            continue
        }
        if (upper.startsWith("#EXTINF:")) {
            val comma = line.indexOf(',')
            val spec = if (comma < 0) line.substring(8) else line.substring(8, comma)
            pendingDuration = spec.trim().toDoubleOrNull() ?: 0.0
            haveDuration = true
            continue
        }
        if (line.startsWith("#")) continue
        if (!haveDuration) continue
        out.add(
            HlsMediaSegment(
                duration = pendingDuration,
                uri = line,
                discontinuity = pendingDisc,
            ),
        )
        pendingDisc = false
        haveDuration = false
        pendingDuration = 0.0
    }
    return out
}

/** Leading content before the first discontinuity when it looks like a bumper. */
fun hlsLeadingDiscontinuitySeconds(segments: List<HlsMediaSegment>): Double? {
    if (segments.size < 2) return null
    val idx = segments.indexOfFirst { it.discontinuity }
    if (idx <= 0) return null
    var sum = 0.0
    for (i in 0 until idx) sum += segments[i].duration
    return inPaddingRange(sum)
}

fun hlsDateRangeDuration(playlist: String): Double? {
    val m = DATE_RANGE_DUR_REGEX.find(playlist) ?: return null
    return inPaddingRange(m.groupValues[1].toDoubleOrNull())
}

fun hlsPlaylistPreview(playlist: String, maxLines: Int = 24): String {
    val text = playlist.split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(maxLines)
        .joinToString(" | ")
    return if (text.length <= 700) text else "${text.substring(0, 700)}…"
}

/** `#EXT…` tags only (no segment URIs), for compact timing logs. */
fun hlsPlaylistTagSummary(playlist: String, max: Int = 40): String =
    playlist.split('\n')
        .map { it.trim() }
        .filter { it.startsWith("#") && !it.uppercase(Locale.ROOT).startsWith("#EXTINF") }
        .take(max)
        .joinToString(" | ")

/** Last 32-hex path folder (Kryntal-style encode id), or null. */
fun hlsCdnEncodeId(url: String): String? {
    val segs = pathSegmentsOf(url)
    var last: String? = null
    for (s in segs) {
        if (HLS_HEX_ID_REGEX.matches(s)) last = s
    }
    return last
}

/** Rewrite the encode folder in [url] (last 32-hex segment) to [newEncodeId]. */
fun hlsCdnSwapEncode(url: String, newEncodeId: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val segs = (uri.rawPath ?: "").split('/').toMutableList()
    var idx = -1
    for (i in segs.indices) {
        if (HLS_HEX_ID_REGEX.matches(segs[i])) idx = i
    }
    if (idx < 0) return null
    segs[idx] = newEncodeId
    val rebuiltPath = segs.joinToString("/")
    return runCatching {
        URI(uri.scheme, uri.authority, rebuiltPath, uri.query, uri.fragment).toString()
    }.getOrNull()
}

fun hlsSumExtinf(playlist: String): Double =
    hlsMediaSegments(playlist, max = 8192).sumOf { it.duration }

/**
 * Seconds of [playing] that occur before [other]'s EXTINF pattern.
 * `0.0` means they start together.
 */
fun hlsLeadingExtinfSkew(
    playing: List<Double>,
    other: List<Double>,
    eps: Double = 0.15,
    needleLen: Int = 12,
): Double? {
    if (playing.size < 8 || other.size < 8) return null

    fun matchAt(hay: List<Double>, start: Int, needle: List<Double>): Boolean {
        if (start < 0 || start + needle.size > hay.size) return false
        for (i in needle.indices) {
            if (abs(hay[start + i] - needle[i]) > eps) return false
        }
        return true
    }

    fun sumBefore(list: List<Double>, start: Int): Double {
        var s = 0.0
        for (i in 0 until start) s += list[i]
        return s
    }

    fun uniqueLead(hay: List<Double>, needle: List<Double>): Double? {
        val n = needle.size
        if (n < 8 || hay.size < n) return null
        var found: Double? = null
        for (start in 0..(hay.size - n)) {
            if (!matchAt(hay, start, needle)) continue
            val lead = sumBefore(hay, start)
            if (found != null && abs(found - lead) > eps) return null
            found = lead
        }
        return found
    }

    for (nTry in listOf(needleLen, 8)) {
        val n = minOf(nTry, other.size)
        if (n < 8) continue
        val lead = uniqueLead(playing, other.take(n))
        if (lead != null) return lead
        val reverse = uniqueLead(other, playing.take(n))
        if (reverse != null && reverse > 0.0) return -reverse
    }
    return null
}

/** Compact playlist timing dump for `[zangetsu-sub-timing]` logs. */
fun hlsExtinfFingerprint(segs: List<HlsMediaSegment>): String {
    if (segs.isEmpty()) return "empty"
    val durs = segs.map { it.duration }
    val total = durs.sum()
    fun fmt(xs: List<Double>): String = xs.joinToString(",") { String.format(Locale.ROOT, "%.3f", it) }

    val discs = mutableListOf<String>()
    var t = 0.0
    var runLen = 1
    var runAt = 0.0
    var bestLen = 1
    var bestDur = durs.first()
    var bestAt = 0.0
    for (i in segs.indices) {
        if (segs[i].discontinuity) {
            discs.add("${String.format(Locale.ROOT, "%.1f", t)}s#$i")
        }
        if (i > 0) {
            if (abs(durs[i] - durs[i - 1]) <= 0.05) {
                runLen++
                if (runLen > bestLen) {
                    bestLen = runLen
                    bestDur = durs[i]
                    bestAt = runAt
                }
            } else {
                runLen = 1
                runAt = t
            }
        }
        t += durs[i]
    }
    val head = fmt(durs.take(16))
    val tail = fmt(if (durs.size > 16) durs.drop(durs.size - 16) else durs)
    val repeat = if (bestLen >= 4) {
        " repeat=${bestLen}x${String.format(Locale.ROOT, "%.3f", bestDur)}@" +
            "${String.format(Locale.ROOT, "%.1f", bestAt)}s"
    } else {
        ""
    }
    val discStr = if (discs.isEmpty()) "none" else discs.joinToString(",")
    return "n=${segs.size} dur=${String.format(Locale.ROOT, "%.3f", total)} " +
        "head=[$head] tail=[$tail] disc=$discStr$repeat"
}

/** Highest-resolution variant, preferring [preferBasename] when present. */
fun hlsPreferredVariantUri(
    master: String,
    masterUrl: String,
    preferBasename: String? = null,
): String? = hlsVariantUrisOrdered(master, masterUrl, preferBasename).firstOrNull()

/** Variant URLs from a master: matching basename first, then high-to-low res. */
fun hlsVariantUrisOrdered(
    master: String,
    masterUrl: String,
    preferBasename: String? = null,
): List<String> {
    val variants = parseHlsMaster(master, masterUrl)
    val out = mutableListOf<String>()
    if (!preferBasename.isNullOrEmpty()) {
        for (v in variants) {
            if (pathSegmentsOf(v.url).lastOrNull() == preferBasename) {
                out.add(v.url)
                break
            }
        }
    }
    for (v in variants) {
        if (!out.contains(v.url)) out.add(v.url)
    }
    if (out.isEmpty()) {
        val first = hlsFirstUriLine(master)
        if (first != null) {
            out.add(runCatching { URI(masterUrl).resolve(first).toString() }.getOrDefault(first))
        }
    }
    return out
}

/** Presentation start of an fMP4 init + fragment in seconds (`tfdt / mdhd`). */
fun fmp4BaseMediaTimeSeconds(init: ByteArray, fragment: ByteArray? = null): Double? {
    var timescale = isoMdhdTimescale(init)
    var tfdt = isoTfdt(init)
    if (fragment != null) {
        if (timescale == null) timescale = isoMdhdTimescale(fragment)
        if (tfdt == null) tfdt = isoTfdt(fragment)
    }
    if (timescale == null || timescale <= 0L || tfdt == null) return null
    return tfdt.toDouble() / timescale.toDouble()
}

fun isoMdhdTimescale(data: ByteArray): Long? {
    var scale: Long? = null
    isoWalk(data, 0, data.size) { type, start, end ->
        if (type != "mdhd" || scale != null || start + 16 > end) return@isoWalk
        val version = u8(data[start])
        if (version == 1) {
            if (start + 32 > end) return@isoWalk
            scale = isoU32(data, start + 20)
        } else {
            scale = isoU32(data, start + 12)
        }
    }
    return scale
}

fun isoTfdt(data: ByteArray): Long? {
    var value: Long? = null
    isoWalk(data, 0, data.size) { type, start, end ->
        if (type != "tfdt" || value != null || start + 8 > end) return@isoWalk
        val version = u8(data[start])
        if (version == 1) {
            if (start + 12 > end) return@isoWalk
            value = isoU64(data, start + 4)
        } else {
            value = isoU32(data, start + 4)
        }
    }
    return value
}

private val ISO_CONTAINERS = setOf(
    "moov", "trak", "mdia", "minf", "stbl", "moof", "traf", "mvex", "edts",
)

private fun isoWalk(
    data: ByteArray,
    start: Int,
    end: Int,
    visit: (type: String, payloadStart: Int, payloadEnd: Int) -> Unit,
) {
    var i = start
    while (i + 8 <= end) {
        var size = isoU32(data, i)
        val type = String(data, i + 4, 4, Charsets.US_ASCII)
        var header = 8
        if (size == 1L) {
            if (i + 16 > end) return
            size = isoU64(data, i + 8)
            header = 16
        } else if (size == 0L) {
            size = (end - i).toLong()
        }
        if (size < header || i + size > end) return
        val payloadStart = i + header
        val payloadEnd = i + size.toInt()
        visit(type, payloadStart, payloadEnd)
        if (ISO_CONTAINERS.contains(type)) {
            isoWalk(data, payloadStart, payloadEnd, visit)
        }
        i += size.toInt()
    }
}

private fun isoU32(b: ByteArray, i: Int): Long =
    (u8(b[i]).toLong() shl 24) or
        (u8(b[i + 1]).toLong() shl 16) or
        (u8(b[i + 2]).toLong() shl 8) or
        u8(b[i + 3]).toLong()

private fun isoU64(b: ByteArray, i: Int): Long {
    val hi = isoU32(b, i)
    val lo = isoU32(b, i + 4)
    return (hi shl 32) or lo
}

private fun pathSegmentsOf(url: String): List<String> {
    val path = runCatching { URI(url).path }.getOrNull().orEmpty()
    return path.split('/').filter { it.isNotEmpty() }
}
