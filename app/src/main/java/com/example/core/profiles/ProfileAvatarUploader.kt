/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_avatar_uploader.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Movie
import android.media.ExifInterface
import com.example.core.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class AvatarUploadPayload(
    val bytes: ByteArray,
    val contentType: String,
)

internal data class GifInfo(
    val width: Int,
    val height: Int,
    val numFrames: Int,
)

/**
 * Uploads a profile photo or cover through the intake Worker (`POST /v1/avatar-slot`),
 * resizing and compressing on background dispatchers. Never throws (`lib/core/profiles/profile_avatar_uploader.dart`).
 */
class ProfileAvatarUploader(
    private val httpClient: OkHttpClient,
) {
    private val uploadClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun upload(bytes: ByteArray, token: String): String? =
        performUpload(bytes = bytes, token = token, prepare = ::prepareAvatar)

    suspend fun uploadCover(bytes: ByteArray, token: String): String? =
        performUpload(bytes = bytes, token = token, prepare = ::prepareCover)

    private suspend fun performUpload(
        bytes: ByteArray,
        token: String,
        prepare: (ByteArray) -> AvatarUploadPayload?,
    ): String? = withContext(Dispatchers.Default) {
        try {
            val payload = prepare(bytes) ?: return@withContext null
            withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("${AppConfig.LOG_INTAKE_URL}/v1/avatar-slot")
                    .header("Content-Type", payload.contentType)
                    .header("Authorization", "Bearer $token")
                    .post(payload.bytes.toRequestBody(payload.contentType.toMediaType()))
                    .build()
                uploadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    urlOf(resp.body?.string())
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun delete(url: String, token: String): Boolean {
        if (isKlipyAvatarReference(url) || isKlipyAvatarMediaUrl(url)) return true
        return withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("url", url).toString()
                val req = Request.Builder()
                    .url("${AppConfig.LOG_INTAKE_URL}/v1/avatar-slot")
                    .header("Authorization", "Bearer $token")
                    .delete(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                uploadClient.newCall(req).execute().use { it.isSuccessful }
            } catch (_: Throwable) {
                false
            }
        }
    }

    companion object {
        const val MAX_AVATAR_BYTES: Int = 512 * 1024
        const val MAX_GIF_AVATAR_BYTES: Int = 1024 * 1024
        const val MAX_AVATAR_DIMENSION: Int = 768
        const val MAX_GIF_DIMENSION: Int = 512
        const val MAX_GIF_FRAMES: Int = 60
        const val MAX_GIF_SOURCE_BYTES: Int = 10 * 1024 * 1024
        const val MAX_GIF_SOURCE_DIMENSION: Int = 2048
        const val MAX_GIF_SOURCE_FRAMES: Int = 240
        const val MAX_GIF_SOURCE_PIXELS: Int = 20 * 1024 * 1024

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun isAllowedGif(bytes: ByteArray): Boolean {
            if (bytes.isEmpty() || bytes.size > MAX_GIF_AVATAR_BYTES) return false
            return inspectGif(
                bytes,
                maxDimension = MAX_GIF_DIMENSION,
                maxFrames = MAX_GIF_FRAMES,
                maxPixels = MAX_GIF_DIMENSION * MAX_GIF_DIMENSION * MAX_GIF_FRAMES,
            ) != null
        }

        fun urlOf(data: Any?): String? {
            val map: Map<*, *>? = when (data) {
                is Map<*, *> -> data
                is String -> runCatching {
                    val obj = JSONObject(data)
                    mapOf("url" to obj.opt("url"))
                }.getOrNull()
                else -> null
            }
            val url = map?.get("url") as? String ?: return null
            val trimmed = url.trim()
            return if (trimmed.startsWith("https://")) trimmed else null
        }
    }
}

private fun detectImageFormat(bytes: ByteArray): String? {
    if (bytes.size >= 6) {
        val sig = String(bytes, 0, 6, Charsets.US_ASCII)
        if (sig == "GIF87a" || sig == "GIF89a") return "image/gif"
    }
    if (bytes.size >= 3 &&
        (bytes[0].toInt() and 0xFF) == 0xFF &&
        (bytes[1].toInt() and 0xFF) == 0xD8 &&
        (bytes[2].toInt() and 0xFF) == 0xFF
    ) {
        return "image/jpeg"
    }
    if (bytes.size >= 8 &&
        (bytes[0].toInt() and 0xFF) == 0x89 &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte()
    ) {
        return "image/png"
    }
    if (bytes.size >= 12 &&
        String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
        String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
    ) {
        return "image/webp"
    }
    return null
}

private fun bakeExifOrientation(bytes: ByteArray, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

private fun compressBitmap(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    bitmap.compress(format, quality, out)
    return out.toByteArray()
}

private fun prepareCover(bytes: ByteArray): AvatarUploadPayload? {
    if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024 || detectImageFormat(bytes) == "image/gif") {
        return null
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    if (decoded.width < 1 || decoded.height < 1) return null
    val source = bakeExifOrientation(bytes, decoded)
    val scale = min(1.0, min(1600.0 / source.width, 900.0 / source.height))

    for (fraction in doubleArrayOf(1.0, 0.85, 0.7, 0.55, 0.4)) {
        val width = (source.width * scale * fraction).roundToInt().coerceIn(1, 1600)
        val height = (source.height * scale * fraction).roundToInt().coerceIn(1, 900)
        val resized = if (width == source.width && height == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        for (quality in intArrayOf(88, 78, 68, 58)) {
            val output = compressBitmap(resized, Bitmap.CompressFormat.JPEG, quality)
            if (output.size <= ProfileAvatarUploader.MAX_AVATAR_BYTES) {
                return AvatarUploadPayload(output, "image/jpeg")
            }
        }
    }
    return null
}

private fun prepareAvatar(bytes: ByteArray): AvatarUploadPayload? {
    val detectedType = detectImageFormat(bytes)
    if (detectedType == "image/gif") {
        return prepareGifAvatar(bytes)
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    if (decoded.width < 1 || decoded.height < 1) return null
    val source = bakeExifOrientation(bytes, decoded)
    val longestSide = maxOf(source.width, source.height)
    if (bytes.size <= ProfileAvatarUploader.MAX_AVATAR_BYTES &&
        longestSide <= ProfileAvatarUploader.MAX_AVATAR_DIMENSION &&
        detectedType != null &&
        source === decoded
    ) {
        return AvatarUploadPayload(bytes, detectedType)
    }

    val hasTransparency = bitmapHasAlpha(source)
    var lastSize = 0
    val targetSizes = intArrayOf(768, 640, 512, 448, 384, 320, 256, 192, 128, 96, 64, 32)
    for (targetSize in targetSizes) {
        val size = minOf(targetSize, longestSide)
        if (size == lastSize) continue
        lastSize = size
        val scale = size.toDouble() / longestSide
        val width = (source.width * scale).roundToInt()
            .coerceIn(1, ProfileAvatarUploader.MAX_AVATAR_DIMENSION)
        val height = (source.height * scale).roundToInt()
            .coerceIn(1, ProfileAvatarUploader.MAX_AVATAR_DIMENSION)
        val resized = if (width == source.width && height == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        if (hasTransparency) {
            val compressed = compressBitmap(resized, Bitmap.CompressFormat.PNG, 100)
            if (compressed.size <= ProfileAvatarUploader.MAX_AVATAR_BYTES) {
                return AvatarUploadPayload(compressed, "image/png")
            }
        } else {
            for (quality in intArrayOf(95, 90, 85, 80, 75, 70, 65)) {
                val compressed = compressBitmap(resized, Bitmap.CompressFormat.JPEG, quality)
                if (compressed.size <= ProfileAvatarUploader.MAX_AVATAR_BYTES) {
                    return AvatarUploadPayload(compressed, "image/jpeg")
                }
            }
        }
    }
    return null
}

private fun bitmapHasAlpha(bitmap: Bitmap): Boolean {
    if (!bitmap.hasAlpha()) return false
    val pixels = IntArray(bitmap.width)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
        for (px in pixels) {
            if (Color.alpha(px) < 255) return true
        }
    }
    return false
}

@Suppress("DEPRECATION")
private fun prepareGifAvatar(bytes: ByteArray): AvatarUploadPayload? {
    if (bytes.isEmpty() || bytes.size > ProfileAvatarUploader.MAX_GIF_SOURCE_BYTES) {
        return null
    }
    val sourceInfo = inspectGif(
        bytes,
        maxDimension = ProfileAvatarUploader.MAX_GIF_SOURCE_DIMENSION,
        maxFrames = ProfileAvatarUploader.MAX_GIF_SOURCE_FRAMES,
        maxPixels = ProfileAvatarUploader.MAX_GIF_SOURCE_PIXELS,
    ) ?: return null

    if (bytes.size <= ProfileAvatarUploader.MAX_GIF_AVATAR_BYTES &&
        sourceInfo.width <= ProfileAvatarUploader.MAX_GIF_DIMENSION &&
        sourceInfo.height <= ProfileAvatarUploader.MAX_GIF_DIMENSION &&
        sourceInfo.numFrames <= ProfileAvatarUploader.MAX_GIF_FRAMES
    ) {
        val looping = ensureGifLoops(bytes)
        if (looping != null && looping.size <= ProfileAvatarUploader.MAX_GIF_AVATAR_BYTES) {
            return AvatarUploadPayload(looping, "image/gif")
        }
    }

    val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
    if (movie.width() < 1 || movie.height() < 1) return null
    val totalDurationMs = maxOf(movie.duration(), 100)
    val longestSide = maxOf(movie.width(), movie.height())
    var targetSide = minOf(longestSide, ProfileAvatarUploader.MAX_GIF_DIMENSION)
    val outputFrames = minOf(sourceInfo.numFrames, ProfileAvatarUploader.MAX_GIF_FRAMES).coerceAtLeast(1)
    val frameDelayCs = maxOf((totalDurationMs / outputFrames / 10.0).roundToInt(), 2)

    for (attempt in 0 until 8) {
        val scale = targetSide.toDouble() / longestSide
        val w = (movie.width() * scale).roundToInt().coerceIn(1, targetSide)
        val h = (movie.height() * scale).roundToInt().coerceIn(1, targetSide)
        val encoder = SimpleGifEncoder(w, h)
        val fullBmp = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
        val fullCanvas = Canvas(fullBmp)

        for (i in 0 until outputFrames) {
            val t = ((i * totalDurationMs).toDouble() / outputFrames).roundToInt()
            movie.setTime(t)
            fullCanvas.drawColor(Color.BLACK)
            movie.draw(fullCanvas, 0f, 0f)
            val scaled = if (w == fullBmp.width && h == fullBmp.height) {
                fullBmp
            } else {
                Bitmap.createScaledBitmap(fullBmp, w, h, true)
            }
            encoder.addFrame(scaled, frameDelayCs)
        }
        val compressed = encoder.finish()
        if (compressed.size <= ProfileAvatarUploader.MAX_GIF_AVATAR_BYTES &&
            ProfileAvatarUploader.isAllowedGif(compressed)
        ) {
            return AvatarUploadPayload(compressed, "image/gif")
        }
        if (targetSide > 64) {
            val estimate = targetSide *
                sqrt(ProfileAvatarUploader.MAX_GIF_AVATAR_BYTES.toDouble() / compressed.size) *
                0.85
            targetSide = floor(estimate).toInt().coerceIn(64, targetSide - 1)
        } else {
            break
        }
    }
    return null
}

internal fun inspectGif(
    bytes: ByteArray,
    maxDimension: Int,
    maxFrames: Int,
    maxPixels: Int,
): GifInfo? {
    if (bytes.size < 14) return null
    val signature = String(bytes, 0, 6, Charsets.US_ASCII)
    if (signature != "GIF87a" && signature != "GIF89a") return null

    fun read16(offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    val width = read16(6)
    val height = read16(8)
    if (width < 1 || width > maxDimension || height < 1 || height > maxDimension) {
        return null
    }
    var offset = 13
    val screenFlags = bytes[10].toInt() and 0xFF
    val hasGlobalColorTable = (screenFlags and 0x80) != 0
    if (hasGlobalColorTable) {
        offset += 3 * (1 shl ((screenFlags and 0x07) + 1))
        if (offset > bytes.size) return null
    }
    var frames = 0
    while (offset < bytes.size) {
        val marker = bytes[offset++].toInt() and 0xFF
        if (marker == 0x3B) {
            return if (frames > 0 && offset == bytes.size) {
                GifInfo(width, height, frames)
            } else {
                null
            }
        }
        if (marker == 0x2C) {
            if (offset + 9 > bytes.size) return null
            val left = read16(offset)
            val top = read16(offset + 2)
            val frameWidth = read16(offset + 4)
            val frameHeight = read16(offset + 6)
            val frameFlags = bytes[offset + 8].toInt() and 0xFF
            val hasLocalColorTable = (frameFlags and 0x80) != 0
            if (frameWidth < 1 ||
                frameWidth > maxDimension ||
                frameHeight < 1 ||
                frameHeight > maxDimension ||
                left + frameWidth > width ||
                top + frameHeight > height
            ) {
                return null
            }
            offset += 9
            if (hasLocalColorTable) {
                offset += 3 * (1 shl ((frameFlags and 0x07) + 1))
                if (offset > bytes.size) return null
            } else if (!hasGlobalColorTable) {
                return null
            }
            if (offset >= bytes.size) return null
            val minCodeSize = bytes[offset].toInt() and 0xFF
            if (minCodeSize < 2 || minCodeSize > 8) return null
            offset++
            offset = skipGifSubBlocks(bytes, offset)
            if (offset < 0 || ++frames > maxFrames) return null
            if (width.toLong() * height.toLong() * frames.toLong() > maxPixels.toLong()) return null
            continue
        }
        if (marker == 0x21) {
            if (offset >= bytes.size) return null
            offset++
            offset = skipGifSubBlocks(bytes, offset)
            if (offset < 0) return null
            continue
        }
        return null
    }
    return null
}

private fun skipGifSubBlocks(bytes: ByteArray, startOffset: Int): Int {
    var offset = startOffset
    while (offset < bytes.size) {
        val length = bytes[offset++].toInt() and 0xFF
        if (length == 0) return offset
        offset += length
        if (offset > bytes.size) return -1
    }
    return -1
}

private val INFINITE_GIF_LOOP_EXTENSION = byteArrayOf(
    0x21, 0xFF.toByte(), 0x0B,
    0x4E, 0x45, 0x54, 0x53, 0x43, 0x41, 0x50, 0x45, 0x32, 0x2E, 0x30,
    0x03, 0x01, 0x00, 0x00, 0x00,
)

internal fun ensureGifLoops(bytes: ByteArray): ByteArray? {
    var offset = 13
    val screenFlags = bytes[10].toInt() and 0xFF
    if ((screenFlags and 0x80) != 0) {
        offset += 3 * (1 shl ((screenFlags and 0x07) + 1))
    }
    val insertAt = offset
    while (offset < bytes.size && (bytes[offset].toInt() and 0xFF) == 0x21) {
        if (offset + 2 >= bytes.size) return null
        val label = bytes[offset + 1].toInt() and 0xFF
        val blocksAt = offset + 2
        if (label == 0xFF && blocksAt < bytes.size) {
            val blockSize = bytes[blocksAt].toInt() and 0xFF
            if (blockSize == 11 && blocksAt + 12 < bytes.size) {
                val appId = String(bytes, blocksAt + 1, 11, Charsets.US_ASCII)
                if (appId == "NETSCAPE2.0" || appId == "ANIMEXTS1.0") {
                    val dataAt = blocksAt + 12
                    if (dataAt + 3 < bytes.size &&
                        (bytes[dataAt].toInt() and 0xFF) == 3 &&
                        (bytes[dataAt + 1].toInt() and 0xFF) == 1
                    ) {
                        val copy = bytes.copyOf()
                        copy[dataAt + 2] = 0
                        copy[dataAt + 3] = 0
                        return copy
                    }
                }
            }
        }
        var next = blocksAt
        while (next < bytes.size) {
            val length = bytes[next++].toInt() and 0xFF
            if (length == 0) break
            next += length
        }
        offset = next
    }
    if (offset >= bytes.size || (bytes[offset].toInt() and 0xFF) != 0x2C) return null
    if (bytes.size + INFINITE_GIF_LOOP_EXTENSION.size > ProfileAvatarUploader.MAX_GIF_AVATAR_BYTES) {
        return null
    }
    val looping = ByteArray(bytes.size + INFINITE_GIF_LOOP_EXTENSION.size)
    System.arraycopy(bytes, 0, looping, 0, insertAt)
    System.arraycopy(INFINITE_GIF_LOOP_EXTENSION, 0, looping, insertAt, INFINITE_GIF_LOOP_EXTENSION.size)
    System.arraycopy(
        bytes,
        insertAt,
        looping,
        insertAt + INFINITE_GIF_LOOP_EXTENSION.size,
        bytes.size - insertAt,
    )
    return looping
}

/** Minimal pure-Kotlin GIF89a animated encoder with 216-color web-safe palette + LZW. */
private class SimpleGifEncoder(
    private val width: Int,
    private val height: Int,
) {
    private val out = ByteArrayOutputStream()
    private var headerWritten = false

    fun addFrame(bitmap: Bitmap, delayCs: Int) {
        if (!headerWritten) {
            writeHeader()
            headerWritten = true
        }
        // Graphic Control Extension
        out.write(0x21)
        out.write(0xF9)
        out.write(0x04)
        out.write(0x00)
        writeShort(delayCs.coerceIn(1, 65535))
        out.write(0x00)
        out.write(0x00)

        // Image Descriptor
        out.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(0x00) // use global 256-color table

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val indexed = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (Color.red(c) * 5 + 127) / 255
            val g = (Color.green(c) * 5 + 127) / 255
            val b = (Color.blue(c) * 5 + 127) / 255
            indexed[i] = (r * 36 + g * 6 + b).toByte()
        }
        writeLzwData(indexed)
    }

    fun finish(): ByteArray {
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun writeHeader() {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width)
        writeShort(height)
        out.write(0xF7) // global color table flag + 8-bit resolution + 256 entries
        out.write(0x00)
        out.write(0x00)
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    out.write(r * 51)
                    out.write(g * 51)
                    out.write(b * 51)
                }
            }
        }
        repeat(40) {
            out.write(0)
            out.write(0)
            out.write(0)
        }
        out.write(INFINITE_GIF_LOOP_EXTENSION)
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeLzwData(indices: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)
        val clearCode = 1 shl minCodeSize
        val eofCode = clearCode + 1

        val subBlock = ByteArray(255)
        var subLen = 0
        var curAccum = 0
        var curBits = 0

        fun flushSubBlock() {
            if (subLen > 0) {
                out.write(subLen)
                out.write(subBlock, 0, subLen)
                subLen = 0
            }
        }

        fun emitCode(code: Int, bits: Int) {
            curAccum = curAccum or (code shl curBits)
            curBits += bits
            while (curBits >= 8) {
                subBlock[subLen++] = (curAccum and 0xFF).toByte()
                if (subLen == 255) flushSubBlock()
                curAccum = curAccum ushr 8
                curBits -= 8
            }
        }

        // Uncompressed clear-chunked LZW encoding (guaranteed lossless & valid across decoders).
        emitCode(clearCode, minCodeSize + 1)
        var countSinceClear = 0
        for (b in indices) {
            emitCode(b.toInt() and 0xFF, minCodeSize + 1)
            countSinceClear++
            if (countSinceClear >= 120) {
                emitCode(clearCode, minCodeSize + 1)
                countSinceClear = 0
            }
        }
        emitCode(eofCode, minCodeSize + 1)
        if (curBits > 0) {
            subBlock[subLen++] = (curAccum and 0xFF).toByte()
        }
        flushSubBlock()
        out.write(0x00)
    }
}
