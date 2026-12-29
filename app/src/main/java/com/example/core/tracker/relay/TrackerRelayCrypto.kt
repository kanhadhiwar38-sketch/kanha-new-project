/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/relay/tracker_relay_crypto.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker.relay

import com.example.core.stremio.StremioHomeCacheCryptoHooks
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM for the tracker relay. The nonce is a 32-byte key that only
 * travels in the pairing QR, so the backend (which only ever sees the output
 * of [encrypt]) can never read the tracker tokens.
 *
 * Also wires [StremioHomeCacheCryptoHooks] to this canonical implementation.
 */
object TrackerRelayCrypto {
    private val secureRandom = SecureRandom()

    private fun randomBytes(n: Int): ByteArray =
        ByteArray(n).also { secureRandom.nextBytes(it) }

    /** A fresh 32-byte AES-256 key, base64Url (no padding) -> 43 chars. */
    fun newNonce(): String =
        randomBytes(32).toByteString().base64Url().replace("=", "")

    private fun decodeKey(nonceKey: String): ByteArray {
        val normalized = padBase64Url(nonceKey.replace('-', '+').replace('_', '/'))
        val raw = normalized.decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid base64Url nonce key")
        require(raw.size == 32) { "Expected 32-byte AES key, got ${raw.size}" }
        return raw
    }

    private fun decodeBase64Url(value: String): ByteArray {
        val std = padBase64Url(value.replace('-', '+').replace('_', '/'))
        return std.decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid base64Url payload")
    }

    private fun padBase64Url(s: String): String {
        val rem = s.length % 4
        return if (rem == 0) s else s + "=".repeat(4 - rem)
    }

    /** Returns base64Url( iv(12) || ciphertext+tag ) without padding. */
    fun encrypt(plaintext: String, nonceKey: String): String {
        val iv = randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(decodeKey(nonceKey), "AES"),
            GCMParameterSpec(128, iv),
        )
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return combined.toByteString().base64Url().replace("=", "")
    }

    /** Inverse of [encrypt]. Throws on a wrong key or tampered blob. */
    fun decrypt(blob: String, nonceKey: String): String {
        val raw = decodeBase64Url(blob)
        require(raw.size > 12) { "Ciphertext too short" }
        val iv = raw.copyOfRange(0, 12)
        val body = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(decodeKey(nonceKey), "AES"),
            GCMParameterSpec(128, iv),
        )
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    /** Connect [StremioHomeCacheCryptoHooks] to this canonical relay cipher. */
    fun wireStremioHomeCacheCrypto() {
        StremioHomeCacheCryptoHooks.generateKey = { newNonce() }
        StremioHomeCacheCryptoHooks.encrypt = { plain, key -> encrypt(plain, key) }
        StremioHomeCacheCryptoHooks.decrypt = { payload, key -> decrypt(payload, key) }
    }
}
