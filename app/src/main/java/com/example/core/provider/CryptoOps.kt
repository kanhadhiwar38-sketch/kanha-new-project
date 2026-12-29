/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/crypto_ops.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Lowercase hex SHA-256 of [message] (UTF-8). */
fun sha256Hex(message: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(message.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

private fun hexToBytes(hex: String): ByteArray {
    val len = hex.length / 2
    val out = ByteArray(len)
    for (i in 0 until len) {
        out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
    return out
}

/**
 * AES-256-CTR decrypt [data] with [keyHex] (32 bytes) and the 16-byte initial
 * counter [counterHex]; returns the plaintext decoded as UTF-8. Matches
 * OpenSSL/Node `aes-256-ctr` (full 128-bit big-endian counter increment).
 */
fun aesCtrDecryptToString(
    keyHex: String,
    counterHex: String,
    data: ByteArray,
): String {
    val cipher = Cipher.getInstance("AES/CTR/NoPadding")
    val keySpec = SecretKeySpec(hexToBytes(keyHex), "AES")
    val ivSpec = IvParameterSpec(hexToBytes(counterHex))
    cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
    val out = cipher.doFinal(data)
    return String(out, Charsets.UTF_8)
}
