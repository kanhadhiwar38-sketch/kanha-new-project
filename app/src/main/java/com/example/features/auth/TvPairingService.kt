/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/tv_pairing_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import com.example.core.supabase.FunctionException
import com.example.core.supabase.PostgrestException
import com.example.core.supabase.SupabaseService
import com.example.core.tracker.relay.TrackerRelayCrypto
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.security.SecureRandom

sealed interface PairPoll {
    data object Pending : PairPoll
    data object Expired : PairPoll
    data class Approved(
        val appSecret: String?,
        val trackerBlob: String?,
    ) : PairPoll
}

data class PairingStartResult(
    val code: String,
    val tvSecret: String,
    val nonce: String,
)

/**
 * TV <-> phone device pairing over Supabase ("activate" pattern).
 * Migrated from `lib/features/auth/tv_pairing_service.dart`.
 */
class TvPairingService(
    private val sb: SupabaseService,
) {
    suspend fun startPairing(deviceName: String): PairingStartResult {
        val code = randomCode(8)
        val tvSecret = randomToken(32)
        val nonce = TrackerRelayCrypto.newNonce()
        sb.client.postgrest.from("tv_pairings").insert(
            mapOf(
                "code" to code,
                "tv_secret" to tvSecret,
                "status" to "pending",
                "device_name" to deviceName,
                "expires_at" to (System.currentTimeMillis() + PAIR_TTL_MS),
            ),
        )
        return PairingStartResult(code = code, tvSecret = tvSecret, nonce = nonce)
    }

    suspend fun poll(code: String, tvSecret: String): PairPoll {
        val data = try {
            invoke(mapOf("action" to "poll", "code" to code, "tvSecret" to tvSecret))
        } catch (e: FunctionException) {
            val details = e.details as? Map<*, *>
            if (e.status == 410 || details?.get("error") == "expired") {
                return PairPoll.Expired
            }
            throw e
        }
        if (data["error"] == "expired") return PairPoll.Expired
        if (data["ok"] != true || data["status"] != "approved") {
            return PairPoll.Pending
        }
        return PairPoll.Approved(
            appSecret = data["appSecret"]?.toString(),
            trackerBlob = data["trackerBlob"]?.toString(),
        )
    }

    suspend fun completeSignIn(appSecret: String): String? {
        return try {
            val session = sb.client.auth.verifyOtp(tokenHash = appSecret, type = "magiclink")
            if (session != null && sb.client.auth.currentUser != null) {
                null
            } else {
                "Couldn't complete sign-in. Get a new code and try again."
            }
        } catch (e: PostgrestException) {
            e.message
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            "Couldn't complete sign-in. Get a new code and try again."
        }
    }

    suspend fun lookup(code: String): String? {
        return try {
            val data = invoke(mapOf("action" to "info", "code" to norm(code)))
            if (data["ok"] == true) data["deviceName"]?.toString() else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun approve(
        code: String,
        trackerBlob: String? = null,
        trackersOnly: Boolean = false,
    ): Boolean {
        val payload = linkedMapOf<String, Any?>(
            "action" to "approve",
            "code" to norm(code),
        ).apply {
            if (trackerBlob != null) put("trackerBlob", trackerBlob)
            if (trackersOnly) put("trackersOnly", true)
        }
        val data = invoke(payload)
        return data["ok"] == true
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun invoke(body: Map<String, Any?>): Map<String, Any?> {
        val raw = sb.client.functions.invoke("pair-tv", body)
        if (raw is Map<*, *>) {
            return raw.entries.associate { (k, v) -> k.toString() to v }
        }
        if (raw is String && raw.isNotEmpty()) {
            val obj = JSONObject(raw)
            return buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, if (obj.isNull(k)) null else obj.opt(k))
                }
            }
        }
        return emptyMap()
    }

    private fun randomCode(len: Int): String = buildString(len) {
        repeat(len) {
            append(ALPHABET[rng.nextInt(ALPHABET.length)])
        }
    }

    private fun randomToken(len: Int): String {
        val bytes = ByteArray(len)
        rng.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .take(len)
    }

    companion object {
        private const val PAIR_TTL_MS = 5 * 60 * 1000L
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val rng = SecureRandom()

        private fun norm(code: String): String = code.trim().uppercase()
    }
}

/**
 * Generates an in-memory crisp QR code [Bitmap] for [data] using ZXing.
 */
fun generateQrBitmap(data: String, sizePx: Int = 512): Bitmap? {
    if (data.isBlank() || sizePx <= 0) return null
    return runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 0,
        )
        val matrix = QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            val offset = y * matrix.width
            for (x in 0 until matrix.width) {
                pixels[offset + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

@Composable
fun QrCodeImage(
    data: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    sizePx: Int = 512,
) {
    val bmp = remember(data, sizePx) { generateQrBitmap(data, sizePx) }
    if (bmp != null) {
        Image(
            bitmap = remember(bmp) { bmp.asImageBitmap() },
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.None,
        )
    }
}
