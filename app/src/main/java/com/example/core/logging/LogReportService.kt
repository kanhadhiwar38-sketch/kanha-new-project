/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/logging/log_report_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.logging

import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.mode.ContentModeCubit
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * Exact Kotlin port of `LogReportService` from
 * `lib/core/logging/log_report_service.dart`.
 *
 * Sends the in-app diagnostic log (gzipped) to the intake Worker
 * (`cloudflare/log-intake/`), which stores it and pings Discord.
 *
 * Never throws: a failed upload returns `null` so callers fall back to the
 * Android share sheet.
 */
class LogReportService(
    private val httpClient: OkHttpClient,
    private val intakeUrl: String = DEFAULT_LOG_INTAKE_URL,
    private val appVersion: String = BuildConfig.VERSION_NAME,
    private val appBuild: String = BuildConfig.VERSION_CODE.toString(),
) {
    /**
     * True when there is somewhere to send to. False keeps share-sheet
     * fallback so a build without a deployed Worker still works.
     */
    val configured: Boolean
        get() = intakeUrl.isNotEmpty()

    /**
     * Uploads the current [AppLogger] buffer. Returns the short reference to
     * show the user, or `null` if it couldn't be sent.
     */
    suspend fun send(note: String = ""): String? = withContext(Dispatchers.IO) {
        if (!configured) return@withContext null
        val text = AppLogger.instance.contents
        if (text.isBlank()) return@withContext null

        try {
            val bodyBytes = gzipBytes(text.toByteArray(Charsets.UTF_8))
            val baseUrl = "$intakeUrl/v1/logs".toHttpUrlOrNull() ?: return@withContext null
            val trimmedNote = note.trim()
            val url = if (trimmedNote.isNotEmpty()) {
                // Query parameter, not a header: users write notes in any language.
                baseUrl.newBuilder().addQueryParameter("note", trimmedNote).build()
            } else {
                baseUrl
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .post(bodyBytes.toRequestBody(GZIP_MEDIA_TYPE))
                .header("Content-Type", "application/gzip")
                .header("Content-Length", bodyBytes.size.toString())
                .header(
                    "X-App-Version",
                    if (appBuild.isEmpty()) appVersion else "$appVersion+$appBuild",
                )

            // Every context header is best-effort.
            for ((k, v) in buildContextHeaders()) {
                reqBuilder.header(k, v)
            }

            val uploadClient = httpClient.newBuilder()
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            uploadClient.newCall(reqBuilder.build()).execute().use { response ->
                val raw = response.body?.string()
                refOf(raw)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.d(TAG, "[logs] report upload failed: ${e.message}")
            null
        }
    }

    /**
     * Non-identifying device and setup metadata sent alongside the log.
     */
    private fun buildContextHeaders(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun put(key: String, build: () -> String) {
            try {
                val v = ascii(build())
                if (v.isNotEmpty()) out[key] = v
            } catch (_: Throwable) {
                // leave field out
            }
        }

        out["X-Device"] = try {
            ascii(deviceLabel())
        } catch (_: Throwable) {
            "unknown"
        }

        put("X-Form") {
            if (sl.get<InjectorAppMode>().isTv) "tv" else "phone"
        }
        put("X-Sources") {
            val ids = pickableSourceIdsProvider?.invoke()
                ?: throw IllegalStateException("SourceRepository not registered")
            sourcesSummary(ids)
        }
        put("X-Mode") {
            val mode = sl.get<ContentModeCubit>().state.wireName
            val zSuffix = if (zmodeEnabledProvider?.invoke() == true) " + zmode" else ""
            "$mode$zSuffix"
        }
        return out
    }

    private fun gzipBytes(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            gzip.write(input)
        }
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "LogReportService"

        /** Public intake Worker URL (webhook remains server-side on the Worker). */
        const val DEFAULT_LOG_INTAKE_URL = "https://zangetsu-logs.log-intake.workers.dev"

        private val GZIP_MEDIA_TYPE = "application/gzip".toMediaType()
        private val REF_REGEX = Regex("^[0-9A-Z]{4,12}$")
        private val NON_ASCII_REGEX = Regex("""[^\x20-\x7E]""")

        private val mapAdapter = Moshi.Builder().build().adapter<Map<String, Any?>>(
            Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
        )

        /** Hook wired to `sl<SourceRepository>().pickableSources.map { it.id }`. */
        var pickableSourceIdsProvider: (() -> List<String>)? = null

        /** Hook wired to `ZModePrefs.enabled` once `lib/core/zmode/` lands. */
        var zmodeEnabledProvider: (() -> Boolean)? = null

        /**
         * Extracts the short reference from the Worker's JSON reply, or `null`
         * for anything else (e.g. captive portal HTML returning HTTP 200).
         */
        fun refOf(data: Any?): String? {
            val map: Map<*, *>? = when (data) {
                is Map<*, *> -> data
                is String -> try {
                    mapAdapter.fromJson(data)
                } catch (_: Throwable) {
                    return null
                }
                else -> null
            }
            val ref = map?.get("ref") as? String ?: return null
            val trimmed = ref.trim()
            return if (REF_REGEX.matches(trimmed)) trimmed else null
        }

        /** Strips non-printable/non-ASCII chars so HTTP headers never throw. */
        fun ascii(s: String): String = NON_ASCII_REGEX.replace(s, "").trim()

        /** Summarizes installed source counts by ecosystem. */
        fun sourcesSummary(ids: List<String>): String {
            var js = 0
            var cs = 0
            var ani = 0
            var mihon = 0
            var lnr = 0
            for (id in ids) {
                when {
                    id.startsWith("cs:") -> cs++
                    id.startsWith("ani:") -> ani++
                    id.startsWith("mihon:") -> mihon++
                    id.startsWith("lnr:") -> lnr++
                    else -> js++
                }
            }
            return "js:$js cs:$cs ani:$ani mihon:$mihon lnr:$lnr"
        }

        /** Model and OS, e.g. `Xiaomi 2209116AG - Android 15 (SDK 35)`. */
        fun deviceLabel(): String = try {
            val manufacturer = Build.MANUFACTURER.orEmpty()
            val model = Build.MODEL.orEmpty()
            val release = Build.VERSION.RELEASE.orEmpty()
            val sdk = Build.VERSION.SDK_INT
            "$manufacturer $model - Android $release (SDK $sdk)".trim()
        } catch (_: Throwable) {
            "unknown"
        }
    }
}
