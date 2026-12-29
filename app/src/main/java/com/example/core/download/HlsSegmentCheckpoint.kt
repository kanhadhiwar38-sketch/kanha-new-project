/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/hls_segment_checkpoint.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.provider.sha256Hex
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** An app-private cache of SHA-256-verified segments for one resolved rendition. */
class HlsSegmentCheckpoint(
    root: File,
    identity: List<Any?>,
) {
    val directory: File = File(root, sha256Hex(encodeIdentity(identity)))

    suspend fun read(index: Int): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val file = segment(index)
            if (!file.exists()) return@withContext null
            val bytes = file.readBytes()
            if (bytes.size <= DIGEST_LENGTH) return@withContext null
            val payload = bytes.copyOfRange(DIGEST_LENGTH, bytes.size)
            val digest = sha256Bytes(payload)
            for (i in 0 until DIGEST_LENGTH) {
                if (bytes[i] != digest[i]) return@withContext null
            }
            payload
        } catch (_: IOException) {
            null
        }
    }

    suspend fun write(index: Int, bytes: ByteArray) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = segment(index)
        val partial = File("${target.absolutePath}.tmp")
        val digest = sha256Bytes(bytes)
        partial.outputStream().buffered().use { out ->
            out.write(digest)
            out.write(bytes)
            out.flush()
        }
        if (!partial.renameTo(target)) {
            if (target.exists()) target.delete()
            partial.renameTo(target)
        }
    }

    private fun segment(index: Int): File = File(directory, "$index.segment")

    companion object {
        private const val DIGEST_LENGTH = 32

        private fun sha256Bytes(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun encodeIdentity(identity: List<Any?>): String {
            val arr = JSONArray()
            for (item in identity) {
                arr.put(item ?: JSONObject.NULL)
            }
            return arr.toString()
        }
    }
}
