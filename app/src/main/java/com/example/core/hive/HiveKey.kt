/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/hive/hive_key.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.hive

import java.security.MessageDigest

/**
 * Exact Kotlin port of `hiveKey` from `lib/core/hive/hive_key.dart`.
 *
 * Hive stores a String key's length in a single byte, so a key longer than
 * 255 bytes is written with a wrapped length (10 740 becomes 244) and every
 * later read lands mid-key and reports a nonsense typeId.
 *
 * Keys are built from source ids and show URLs, and some sources hand out
 * URLs carrying a multi-kilobyte `?data={...}` blob. Keeping this exact byte
 * cap and hash format preserves key parity with backups/sync across platforms.
 *
 * Anything that fits comes back untouched, so existing rows keep the key they
 * already have. Only oversized keys are hashed as `"h:<lowercase-md5-hex>"`.
 */
fun hiveKey(raw: String, maxBytes: Int = 255): String {
    // A UTF-16 code unit encodes to at most 3 UTF-8 bytes, so short keys need no encoding.
    if (raw.length * 3 <= maxBytes) return raw
    val bytes = raw.toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) return raw
    return "h:${bytes.toMd5Hex()}"
}

private fun ByteArray.toMd5Hex(): String {
    val digest = MessageDigest.getInstance("MD5").digest(this)
    val hex = CharArray(digest.size * 2)
    val digits = "0123456789abcdef"
    for (i in digest.indices) {
        val v = digest[i].toInt() and 0xFF
        hex[i * 2] = digits[v ushr 4]
        hex[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(hex)
}
