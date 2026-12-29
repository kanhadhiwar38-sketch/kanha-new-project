/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_pb_index.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream

/**
 * Decodes a Mihon `index.pb` repository index into raw extension maps shaped
 * like the objects inside `index.json`'s `extensionList.extensions` —
 * keys `name`, `packageName`, `versionName`, `versionCode`, `contentWarning`,
 * `resources.apkUrl`, `resources.iconUrl`, and `sources[].{id, language, name, homeUrl}` —
 * so callers reuse the same `index.json` -> entry mapping unchanged.
 *
 * Hand-rolled proto3 wire reader (no protobuf runtime codegen needed): every
 * read is bounds-checked and skips unknown fields by wire type.
 */
object MihonPbIndex {

    fun decode(input: ByteArray): List<Map<String, Any?>> {
        val bytes = if (input.size >= 2 &&
            (input[0].toInt() and 0xFF) == 0x1F &&
            (input[1].toInt() and 0xFF) == 0x8B
        ) {
            gunzip(input)
        } else {
            input
        }

        // NetworkExtensionStore { ... ExtensionList extensionList = 101; ... }
        val store = PbReader(bytes, 0, bytes.size)
        var extensionListSlice: PbSlice? = null
        while (!store.isAtEnd) {
            val tag = store.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            if (field == 101 && wire == 2) {
                extensionListSlice = store.readLengthDelimited()
            } else {
                store.skip(wire)
            }
        }
        if (extensionListSlice == null) return emptyList()

        // ExtensionList { repeated Extension extensions = 1; }
        val listReader = PbReader(bytes, extensionListSlice.offset, extensionListSlice.end)
        val out = ArrayList<Map<String, Any?>>()
        while (!listReader.isAtEnd) {
            val tag = listReader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            if (field == 1 && wire == 2) {
                val slice = listReader.readLengthDelimited()
                out.add(decodeExtension(bytes, slice.offset, slice.end))
            } else {
                listReader.skip(wire)
            }
        }
        return out
    }

    private fun decodeExtension(
        buf: ByteArray,
        start: Int,
        end: Int,
    ): Map<String, Any?> {
        val r = PbReader(buf, start, end)
        var name = ""
        var packageName = ""
        var versionName = ""
        var versionCode = 0L
        var contentWarning = 0L
        var apkUrl = ""
        var iconUrl = ""
        val sources = ArrayList<Map<String, Any?>>()

        while (!r.isAtEnd) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == 2) name = r.readString() else r.skip(wire)
                2 -> if (wire == 2) packageName = r.readString() else r.skip(wire)
                3 -> if (wire == 2) {
                    val res = r.readLengthDelimited()
                    val (apk, icon) = decodeResources(buf, res.offset, res.end)
                    apkUrl = apk
                    iconUrl = icon
                } else {
                    r.skip(wire)
                }
                5 -> if (wire == 0) versionCode = r.readVarint() else r.skip(wire)
                6 -> if (wire == 2) versionName = r.readString() else r.skip(wire)
                7 -> if (wire == 0) contentWarning = r.readVarint() else r.skip(wire)
                // Extension sources=8 in Mihon, torrent=8 & sources=9 in Aniyomi.
                8, 9 -> if (wire == 2) {
                    val s = r.readLengthDelimited()
                    sources.add(decodeSource(buf, s.offset, s.end))
                } else {
                    r.skip(wire)
                }
                else -> r.skip(wire)
            }
        }

        return mapOf(
            "name" to name,
            "packageName" to packageName,
            "versionName" to versionName,
            "versionCode" to versionCode,
            "contentWarning" to if (contentWarning == 3L) "CONTENT_WARNING_NSFW" else "",
            "resources" to mapOf(
                "apkUrl" to apkUrl,
                "iconUrl" to iconUrl,
            ),
            "sources" to sources,
        )
    }

    private fun decodeResources(
        buf: ByteArray,
        start: Int,
        end: Int,
    ): Pair<String, String> {
        val r = PbReader(buf, start, end)
        var apkUrl = ""
        var iconUrl = ""
        while (!r.isAtEnd) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when {
                field == 1 && wire == 2 -> apkUrl = r.readString()
                field == 2 && wire == 2 -> iconUrl = r.readString()
                else -> r.skip(wire)
            }
        }
        return apkUrl to iconUrl
    }

    private fun decodeSource(
        buf: ByteArray,
        start: Int,
        end: Int,
    ): Map<String, Any?> {
        val r = PbReader(buf, start, end)
        var id = 0L
        var name = ""
        var language = ""
        var homeUrl = ""
        while (!r.isAtEnd) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == 0) id = r.readVarint() else r.skip(wire)
                2 -> if (wire == 2) name = r.readString() else r.skip(wire)
                3 -> if (wire == 2) language = r.readString() else r.skip(wire)
                4 -> if (wire == 2) homeUrl = r.readString() else r.skip(wire)
                else -> r.skip(wire)
            }
        }
        return mapOf(
            "id" to id,
            "language" to language,
            "name" to name,
            "homeUrl" to homeUrl,
        )
    }

    private fun gunzip(input: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(input)).use { gz ->
            val out = ByteArrayOutputStream(maxOf(input.size * 4, 4096))
            val buf = ByteArray(8192)
            while (true) {
                val read = gz.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private data class PbSlice(val offset: Int, val end: Int)

    private class PbReader(
        private val buf: ByteArray,
        start: Int,
        private val end: Int,
    ) {
        private var pos = start

        val isAtEnd: Boolean
            get() = pos >= end

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= end) {
                    throw IllegalArgumentException("protobuf: varint truncated")
                }
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b.toLong() and 0x7FL) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
                if (shift >= 64) {
                    throw IllegalArgumentException("protobuf: varint too long")
                }
            }
        }

        fun readLengthDelimited(): PbSlice {
            val lenLong = readVarint()
            if (lenLong < 0 || lenLong > (end - pos)) {
                throw IllegalArgumentException("protobuf: length-delimited overruns buffer")
            }
            val len = lenLong.toInt()
            val slice = PbSlice(pos, pos + len)
            pos += len
            return slice
        }

        fun readString(): String {
            val slice = readLengthDelimited()
            return String(buf, slice.offset, slice.end - slice.offset, Charsets.UTF_8)
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> advance(readVarint())
                5 -> advance(4)
                else -> throw IllegalArgumentException("protobuf: unsupported wire type $wire")
            }
        }

        private fun advance(n: Long) {
            if (n < 0 || n > (end - pos)) {
                throw IllegalArgumentException("protobuf: advance overruns buffer")
            }
            pos += n.toInt()
        }
    }
}
