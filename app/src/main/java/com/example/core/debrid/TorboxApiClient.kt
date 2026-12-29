/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/debrid/torbox_api_client.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.debrid

import com.example.core.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class TorboxFailure {
    NOT_CACHED,
    AUTH_ERROR,
    NETWORK_ERROR,
}

class TorboxException(val failure: TorboxFailure) : Exception("TorboxFailure.${failure.name}")

enum class TorboxDeviceState {
    AUTHORIZED,
    PENDING,
    EXPIRED,
}

data class TorboxAccount(
    val email: String? = null,
    val plan: Int? = null,
)

data class TorboxDeviceToken(
    val state: TorboxDeviceState,
    val apiKey: String? = null,
)

data class TorboxDeviceAuth(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val intervalMs: Long,
    val lifetimeMs: Long,
)

data class TorboxFile(
    val id: Int,
    val name: String,
    val size: Long,
    val shortName: String? = null,
)

private val HEX40_REGEX = Regex("^[a-f0-9]{40}$")
private val BASE32_REGEX = Regex("^[a-z2-7]{32}$")
private val BASE32_ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

fun normalizeTorboxHash(hash: String?): String? {
    val normalized = hash?.trim()?.lowercase(Locale.ROOT) ?: return null
    if (HEX40_REGEX.matches(normalized)) return normalized
    // Stremio also accepts base32 BTIH values.
    if (!BASE32_REGEX.matches(normalized)) return null
    var bits = 0
    var buffer = 0
    val hex = StringBuilder(40)
    for (ch in normalized) {
        val idx = BASE32_ALPHABET.indexOf(ch)
        if (idx < 0) return null
        buffer = (buffer shl 5) or idx
        bits += 5
        if (bits >= 8) {
            bits -= 8
            hex.append(((buffer ushr bits) and 0xFF).toString(16).padStart(2, '0'))
            buffer = buffer and ((1 shl bits) - 1)
        }
    }
    return hex.toString()
}

private data class TorboxHttpResponse(
    val statusCode: Int,
    val bodyText: String,
    val authorizationHeader: String?,
    val queryToken: String?,
    val bodyDeviceCode: String?,
    val path: String,
)

class TorboxApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .build(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private suspend fun request(
        path: String,
        apiKey: String? = null,
        method: String = "GET",
        query: Map<String, Any?>? = null,
        jsonBody: Any? = null,
        formFields: Map<String, String>? = null,
    ): TorboxHttpResponse = withContext(Dispatchers.IO) {
        val urlBuilder = "$BASE/$path".toHttpUrl().newBuilder()
        var queryToken: String? = null
        if (query != null) {
            for ((k, v) in query) {
                if (v != null) {
                    val s = v.toString()
                    urlBuilder.addQueryParameter(k, s)
                    if (k == "token") queryToken = s
                }
            }
        }
        val reqBody: RequestBody? = when {
            formFields != null -> FormBody.Builder().apply {
                for ((k, v) in formFields) add(k, v)
            }.build()
            jsonBody is JSONObject -> jsonBody.toString().toRequestBody(JSON_MEDIA)
            jsonBody is Map<*, *> -> JSONObject(jsonBody).toString().toRequestBody(JSON_MEDIA)
            method == "POST" -> "".toRequestBody(null)
            else -> null
        }
        val authHeader = apiKey?.let { "Bearer $it" }
        val reqBuilder = Request.Builder().url(urlBuilder.build())
        if (authHeader != null) reqBuilder.header("Authorization", authHeader)
        reqBuilder.method(method, reqBody)

        try {
            http.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                TorboxHttpResponse(
                    statusCode = resp.code,
                    bodyText = text,
                    authorizationHeader = authHeader,
                    queryToken = queryToken,
                    bodyDeviceCode = (jsonBody as? Map<*, *>)?.get("device_code") as? String,
                    path = path,
                )
            }
        } catch (t: Throwable) {
            AppLogger.instance.log(
                "[torbox] /$path HTTP unavailable (${t::class.simpleName})",
                level = "W",
            )
            throw TorboxException(TorboxFailure.NETWORK_ERROR)
        }
    }

    private fun logResponse(response: TorboxHttpResponse, reason: String? = null) {
        val secrets = buildList {
            response.authorizationHeader?.let {
                add(it.replaceFirst(BEARER_PREFIX_REGEX, ""))
            }
            response.queryToken?.let(::add)
            response.bodyDeviceCode?.let(::add)
        }.filter { it.isNotEmpty() }

        fun redact(raw: String?): String {
            var text = raw ?: "-"
            for (secret in secrets) {
                val variants = linkedSetOf(
                    secret,
                    runCatching { URLEncoder.encode(secret, "UTF-8") }.getOrDefault(secret),
                )
                for (variant in variants) {
                    if (variant.isNotEmpty()) {
                        text = text.replace(variant, "[redacted]", ignoreCase = true)
                    }
                }
            }
            text = BEARER_TOKEN_REGEX.replace(text, "Bearer [redacted]")
            text = WHITESPACE_CONTROL_REGEX.replace(text, " ")
            return if (text.length > 300) "${text.substring(0, 300)}…" else text
        }

        val parsed = runCatching { JSONTokener(response.bodyText).nextValue() }.getOrNull() as? JSONObject
        val envelope = if (parsed != null) {
            " error=${redact(parsed.optStringOrNull("error"))} detail=${redact(parsed.optStringOrNull("detail"))}"
        } else {
            ""
        }
        val why = if (reason != null) " ($reason)" else ""
        AppLogger.instance.log(
            "[torbox] /${response.path} -> HTTP ${response.statusCode}$why$envelope body=${redact(response.bodyText)}",
            level = "W",
        )
    }

    private fun isSuccess(status: Int): Boolean = status in 200..299

    private fun malformed(response: TorboxHttpResponse, reason: String): Nothing {
        logResponse(response, reason = reason)
        throw TorboxException(TorboxFailure.NETWORK_ERROR)
    }

    private fun parseJsonObjectOrNull(body: String): JSONObject? =
        runCatching { JSONTokener(body).nextValue() as? JSONObject }.getOrNull()

    private fun extractData(response: TorboxHttpResponse): Any? {
        val envelope = parseJsonObjectOrNull(response.bodyText)
        val status = response.statusCode
        val error = envelope?.optStringOrNull("error")?.uppercase(Locale.ROOT) ?: ""
        if ("NOT_CACHED" in error) {
            logResponse(response)
            throw TorboxException(TorboxFailure.NOT_CACHED)
        }
        if (status == 401 || status == 403) {
            logResponse(response)
            throw TorboxException(TorboxFailure.AUTH_ERROR)
        }
        if (!isSuccess(status) || envelope == null || envelope.opt("success") == false) {
            logResponse(response)
            throw TorboxException(TorboxFailure.NETWORK_ERROR)
        }
        return envelope.opt("data")
    }

    suspend fun validateApiKey(apiKey: String): TorboxAccount? {
        val response = request("user/me", apiKey = apiKey)
        if (response.statusCode == 401) {
            logResponse(response)
            return null
        }
        val data = extractData(response) as? JSONObject
            ?: malformed(response, "missing account")
        return TorboxAccount(
            email = data.optStringOrNull("email"),
            plan = data.optIntOrNull("plan"),
        )
    }

    suspend fun startDeviceAuth(app: String = "Zangetsu"): TorboxDeviceAuth {
        val response = request(
            "user/auth/device/start",
            query = mapOf("app" to app),
        )
        val data = extractData(response) as? JSONObject
            ?: malformed(response, "missing device authorization")
        val deviceCode = data.optStringOrNull("device_code")
        val userCode = data.optStringOrNull("code") ?: data.optStringOrNull("user_code")
        if (deviceCode == null || userCode == null) {
            malformed(response, "missing device or user code")
        }
        val verificationRaw = data.optStringOrNull("verification_url")
        val verificationUri = verificationRaw?.let { runCatching { URI(it) }.getOrNull() }
        val verificationUrl =
            if (verificationUri != null &&
                verificationUri.scheme == "https" &&
                verificationUri.host == "torbox.app"
            ) {
                verificationUri.toString()
            } else {
                DEVICE_URL
            }
        val expiresAtMs = data.optStringOrNull("expires_at")?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        }
        val intervalSec = (data.optIntOrNull("interval") ?: 5).coerceIn(2, 60)
        val lifetimeMs = if (expiresAtMs != null) {
            (expiresAtMs - clockMs()).coerceAtLeast(0L)
        } else {
            (data.optIntOrNull("expires_in") ?: 600) * 1000L
        }
        return TorboxDeviceAuth(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUrl = verificationUrl,
            intervalMs = intervalSec * 1000L,
            lifetimeMs = lifetimeMs,
        )
    }

    suspend fun pollDeviceAuth(deviceCode: String): TorboxDeviceToken {
        val response = request(
            "user/auth/device/token",
            method = "POST",
            jsonBody = mapOf("device_code" to deviceCode),
        )
        val envelope = parseJsonObjectOrNull(response.bodyText)
        val data = envelope?.opt("data") as? JSONObject
        val key = data?.optStringOrNull("access_token") ?: data?.optStringOrNull("api_key")
        if (isSuccess(response.statusCode) &&
            envelope?.opt("success") != false &&
            key != null
        ) {
            return TorboxDeviceToken(state = TorboxDeviceState.AUTHORIZED, apiKey = key)
        }
        val errText = "${envelope?.optStringOrNull("error") ?: ""} ${envelope?.optStringOrNull("detail") ?: ""}"
            .lowercase(Locale.ROOT)
        if ("expired" in errText || response.statusCode == 410) {
            logResponse(response, reason = "device authorization expired")
            return TorboxDeviceToken(state = TorboxDeviceState.EXPIRED, apiKey = null)
        }
        if ("pending" in errText ||
            "not authorized" in errText ||
            "not been used" in errText ||
            "not used yet" in errText ||
            "scan the code" in errText ||
            response.statusCode in setOf(404, 409, 425, 202, 429, 403)
        ) {
            if (!isSuccess(response.statusCode)) {
                logResponse(response, reason = "device authorization pending")
            }
            return TorboxDeviceToken(state = TorboxDeviceState.PENDING, apiKey = null)
        }
        malformed(response, "device authorization failed")
    }

    suspend fun checkCached(apiKey: String, hashes: List<String>): Set<String> {
        val normalized = hashes.mapNotNull(::normalizeTorboxHash).distinct()
        val cached = LinkedHashSet<String>()
        var offset = 0
        while (offset < normalized.size) {
            val chunk = normalized.subList(offset, minOf(offset + 80, normalized.size))
            offset += 80
            val response = request(
                "torrents/checkcached",
                apiKey = apiKey,
                method = "POST",
                query = mapOf("format" to "object"),
                jsonBody = mapOf("hashes" to chunk),
            )
            val data = extractData(response)
            when (data) {
                is JSONObject -> {
                    val keys = data.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = data.opt(k)
                        if (v !is JSONObject && v != true) continue
                        normalizeTorboxHash(k)?.let(cached::add)
                        collectItemHashes(v, cached)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until data.length()) {
                        collectItemHashes(data.opt(i), cached)
                    }
                }
                else -> malformed(response, "missing cache data")
            }
        }
        return cached.intersect(normalized.toSet())
    }

    private fun collectItemHashes(item: Any?, cached: MutableSet<String>) {
        if (item !is JSONObject) return
        val keys = item.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val field = FIELD_STRIP_REGEX.replace(rawKey, "").lowercase(Locale.ROOT)
            if (field !in HASH_FIELD_NAMES) continue
            val value = item.opt(rawKey)
            if (value is JSONArray) {
                for (i in 0 until value.length()) {
                    normalizeTorboxHash(value.opt(i) as? String)?.let(cached::add)
                }
            } else {
                normalizeTorboxHash(value as? String)?.let(cached::add)
            }
        }
    }

    suspend fun createTorrent(
        apiKey: String,
        magnet: String,
        addOnlyIfCached: Boolean = true,
    ): Int {
        val response = request(
            "torrents/createtorrent",
            apiKey = apiKey,
            method = "POST",
            formFields = mapOf(
                "magnet" to magnet,
                "add_only_if_cached" to addOnlyIfCached.toString(),
                "allow_zip" to "false",
            ),
        )
        val data = extractData(response) as? JSONObject
        val id = data?.let {
            it.optIntOrNull("torrent_id") ?: it.optIntOrNull("queued_id") ?: it.optIntOrNull("id")
        }
        if (id == null) malformed(response, "missing torrent ID")
        return id
    }

    suspend fun getTorrent(apiKey: String, torrentId: Int): List<TorboxFile> {
        suspend fun fetch(): TorboxHttpResponse = request(
            "torrents/mylist",
            apiKey = apiKey,
            query = mapOf("id" to torrentId, "bypass_cache" to true),
        )

        fun filesFor(data: Any?): JSONArray? {
            val torrent: JSONObject? = when (data) {
                is JSONObject -> data
                is JSONArray -> {
                    var matched: JSONObject? = null
                    var firstObj: JSONObject? = null
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        if (firstObj == null) firstObj = obj
                        if (obj.optIntOrNull("id") == torrentId) {
                            matched = obj
                            break
                        }
                    }
                    matched ?: firstObj
                }
                else -> null
            }
            return torrent?.optJSONArray("files")
        }

        var response = fetch()
        var files = filesFor(extractData(response))
        if (files == null || files.length() == 0) {
            delay(350)
            response = fetch()
            files = filesFor(extractData(response))
            if (files == null || files.length() == 0) {
                malformed(response, "missing torrent files after retry")
            }
        }
        val out = ArrayList<TorboxFile>(files.length())
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i)
            if (file != null) {
                out.add(
                    TorboxFile(
                        id = file.optIntOrNull("id") ?: -1,
                        name = file.optStringOrNull("name") ?: "",
                        size = file.optLongOrNull("size") ?: 0L,
                        shortName = file.optStringOrNull("short_name"),
                    ),
                )
            } else {
                out.add(TorboxFile(-1, "", 0L))
            }
        }
        return out
    }

    suspend fun requestDownloadLink(
        apiKey: String,
        torrentId: Int,
        fileId: Int,
    ): String {
        val response = request(
            "torrents/requestdl",
            apiKey = apiKey,
            query = mapOf(
                "token" to apiKey,
                "torrent_id" to torrentId,
                "file_id" to fileId,
                "zip_link" to "false",
                "redirect" to "false",
                "append_name" to "false",
            ),
        )
        val url = extractData(response) as? String
        val uri = url?.let { runCatching { URI(it) }.getOrNull() }
        val scheme = uri?.scheme?.lowercase(Locale.ROOT)
        if (url.isNullOrEmpty() ||
            uri == null ||
            (scheme != "http" && scheme != "https") ||
            uri.host.isNullOrEmpty()
        ) {
            malformed(response, "invalid download URL")
        }
        return url
    }

    companion object {
        private const val BASE = "https://api.torbox.app/v1/api"
        const val DEVICE_URL = "https://torbox.app/oauth/device"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val BEARER_PREFIX_REGEX = Regex("^Bearer\\s+", RegexOption.IGNORE_CASE)
        private val BEARER_TOKEN_REGEX = Regex("Bearer\\s+[^\\s,;]+", RegexOption.IGNORE_CASE)
        private val WHITESPACE_CONTROL_REGEX = Regex("[\\r\\n\\t]+")
        private val FIELD_STRIP_REGEX = Regex("[_-]")
        private val HASH_FIELD_NAMES = setOf(
            "hash",
            "alternativehash",
            "alternativehashes",
            "althash",
            "althashes",
        )
    }
}

private fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val s = opt(key) as? String ?: return null
    return s.ifEmpty { null }
}

private fun JSONObject.optIntOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val v = opt(key)
    return (v as? Number)?.toInt() ?: v.toString().toIntOrNull()
}

private fun JSONObject.optLongOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val v = opt(key)
    return (v as? Number)?.toLong() ?: v.toString().toLongOrNull()
}
