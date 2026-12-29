/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/font_family_name.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

/**
 * Extracts the family name written inside a TrueType/OpenType font file.
 *
 * Needed because libass matches `sub-font` against the family recorded in the
 * font itself, not the filename. Prefers `nameID 16` (typographic family) and
 * falls back to `nameID 1` (legacy family). Returns `null` rather than throwing
 * on malformed input.
 */
fun fontFamilyFromBytes(bytes: ByteArray): String? = try {
    if (bytes.size < 12) return null
    val numTables = bytes.u16be(4)
    var nameOffset = -1L
    for (i in 0 until numTables) {
        val rec = 12 + i * 16
        if (rec + 16 > bytes.size) return null
        // Tag is four ASCII bytes: 'n', 'a', 'm', 'e'
        if (bytes[rec] == 0x6E.toByte() &&
            bytes[rec + 1] == 0x61.toByte() &&
            bytes[rec + 2] == 0x6D.toByte() &&
            bytes[rec + 3] == 0x65.toByte()
        ) {
            nameOffset = bytes.u32be(rec + 8)
            break
        }
    }
    if (nameOffset < 0L || nameOffset + 6L > bytes.size.toLong()) return null
    val base = nameOffset.toInt()
    val count = bytes.u16be(base + 2)
    val storage = base + bytes.u16be(base + 4)

    var typographic: String? = null
    var legacy: String? = null

    for (i in 0 until count) {
        val rec = base + 6 + i * 12
        if (rec + 12 > bytes.size) break
        val platform = bytes.u16be(rec)
        val encoding = bytes.u16be(rec + 2)
        val nameId = bytes.u16be(rec + 6)
        if (nameId != 1 && nameId != 16) continue
        val len = bytes.u16be(rec + 8)
        val off = storage + bytes.u16be(rec + 10)
        if (len == 0 || off + len > bytes.size) continue

        val raw = bytes.copyOfRange(off, off + len)
        val value: String? = when {
            platform == 3 && (encoding == 1 || encoding == 0) -> {
                // Windows: UTF-16BE.
                if (len % 2 == 0) {
                    val chars = CharArray(len / 2)
                    var j = 0
                    while (j < len) {
                        val code = ((raw[j].toInt() and 0xFF) shl 8) or (raw[j + 1].toInt() and 0xFF)
                        chars[j / 2] = code.toChar()
                        j += 2
                    }
                    String(chars)
                } else {
                    null
                }
            }
            platform == 1 && encoding == 0 -> {
                // Macintosh Roman — ASCII for every family name we care about.
                String(raw, Charsets.ISO_8859_1)
            }
            else -> null
        }?.trim()

        if (value.isNullOrEmpty()) continue
        if (nameId == 16) {
            if (typographic == null) typographic = value
        } else {
            if (legacy == null) legacy = value
        }
    }
    typographic ?: legacy
} catch (_: Throwable) {
    null
}

private fun ByteArray.u16be(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 8) or
        (this[offset + 1].toInt() and 0xFF)

private fun ByteArray.u32be(offset: Int): Long =
    ((this[offset].toLong() and 0xFFL) shl 24) or
        ((this[offset + 1].toLong() and 0xFFL) shl 16) or
        ((this[offset + 2].toLong() and 0xFFL) shl 8) or
        (this[offset + 3].toLong() and 0xFFL)
