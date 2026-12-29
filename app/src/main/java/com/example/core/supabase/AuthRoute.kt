/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/supabase/auth_route.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.supabase

import android.content.SharedPreferences
import com.example.core.Environment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import org.json.JSONObject

/**
 * Auth routing authority & connection settings selected once during startup
 * and shared by pairing links (`lib/core/supabase/auth_route.dart`).
 */
data class AuthRoute(
    val authority: String,
    val generation: Long,
    val anonKey: String,
) {
    val url: String
        get() = if (authority == "vps") Environment.VPS_AUTH_URL else Environment.supabaseUrl

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "schema" to 1,
        "generation" to generation,
        "authority" to authority,
        "anonKey" to anonKey,
    )

    fun toJsonString(): String = JSONObject().apply {
        put("schema", 1)
        put("generation", generation)
        put("authority", authority)
        put("anonKey", anonKey)
    }.toString()

    companion object {
        private const val MAX_JSON_CHARS = 16_384
        private const val MAX_SAFE_INT = 0x1fffffffffffffL
        private val VALID_AUTHORITIES = setOf("cloud", "vps")
        private val ALLOWED_KEYS = setOf("schema", "generation", "authority", "anonKey")
        private val WHITESPACE_REGEX = Regex("\\s")

        /** Selected once during startup and shared by pairing links. */
        @Volatile
        var active: AuthRoute = vps()

        fun cloud(): AuthRoute = AuthRoute(
            authority = "cloud",
            generation = 0L,
            anonKey = Environment.supabaseAnonKey,
        )

        fun vps(): AuthRoute = AuthRoute(
            authority = "vps",
            generation = 0L,
            anonKey = Environment.vpsAuthAnonKey,
        )

        fun parse(value: String): AuthRoute {
            if (value.length > MAX_JSON_CHARS) {
                throw IllegalArgumentException("Connection settings too large")
            }
            val obj = runCatching { JSONObject(value) }.getOrElse {
                throw IllegalArgumentException("Invalid connection settings", it)
            }
            val keys = buildSet {
                val it = obj.keys()
                while (it.hasNext()) add(it.next())
            }
            if (keys != ALLOWED_KEYS) {
                throw IllegalArgumentException("Invalid connection settings")
            }
            val rawSchema = obj.opt("schema")
            val schema = (rawSchema as? Int) ?: if (rawSchema is Number && rawSchema.toDouble() == rawSchema.toLong().toDouble()) rawSchema.toInt() else -1
            if (schema != 1) {
                throw IllegalArgumentException("Invalid connection settings")
            }
            val rawGen = obj.opt("generation")
            val generation = when (rawGen) {
                is Int -> rawGen.toLong()
                is Long -> rawGen
                else -> -1L
            }
            if (generation < 1L || generation > MAX_SAFE_INT) {
                throw IllegalArgumentException("Invalid connection settings")
            }
            val authority = obj.opt("authority") as? String
            if (authority !in VALID_AUTHORITIES) {
                throw IllegalArgumentException("Invalid connection settings")
            }
            val anonKey = obj.opt("anonKey") as? String
                ?: throw IllegalArgumentException("Invalid connection settings")
            if (!isPublicKey(anonKey)) {
                throw IllegalArgumentException("Invalid connection settings")
            }
            return AuthRoute(
                authority = authority!!,
                generation = generation,
                anonKey = anonKey,
            )
        }

        internal fun isPublicKey(key: String): Boolean {
            if (key.length > 8192 || WHITESPACE_REGEX.containsMatchIn(key)) return false
            if (key.startsWith("sb_publishable_") && key.length > 20) return true
            return try {
                val parts = key.split('.')
                if (parts.size != 3) return false
                val decoded = parts[1].decodeBase64()?.utf8() ?: return false
                val payload = JSONObject(decoded)
                payload.optString("role") == "anon"
            } catch (_: Throwable) {
                false
            }
        }
    }
}

data class AuthRouteDecision(
    val route: AuthRoute,
    val changed: Boolean,
)

/**
 * Resolves once per launch. A migrated device never falls back to Cloud.
 */
class AuthRouteResolver(
    private val preferences: SharedPreferences,
    private val client: OkHttpClient,
    private val timeoutMs: Long = 1_200L,
) {
    private val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun resolve(): AuthRouteDecision = withContext(Dispatchers.IO) {
        var cached: AuthRoute? = null
        val raw = runCatching { preferences.getString(CACHE_KEY, null) }.getOrNull()
        if (raw != null) {
            cached = runCatching { AuthRoute.parse(raw) }.getOrNull()
        }

        val remote = try {
            withTimeout(timeoutMs) { fetch() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Keep the last validated authority during outages.
            null
        }

        val previous = if (cached?.authority == "vps") cached else AuthRoute.vps()
        if (remote == null ||
            remote.generation <= previous.generation ||
            remote.authority != "vps"
        ) {
            return@withContext AuthRouteDecision(
                route = previous,
                changed = cached?.authority == "cloud",
            )
        }

        // Persist the URL/key pair together before using it, so a restart cannot split them.
        val persisted = runCatching {
            preferences.edit().putString(CACHE_KEY, remote.toJsonString()).commit()
        }.getOrDefault(false)

        if (persisted) {
            return@withContext AuthRouteDecision(
                route = remote,
                changed = cached?.authority != "vps",
            )
        }

        AuthRouteDecision(
            route = previous,
            changed = cached?.authority == "cloud",
        )
    }

    private fun fetch(): AuthRoute? {
        val request = Request.Builder()
            .url(MANIFEST_URL)
            .get()
            .build()
        return noRedirectClient.newCall(request).execute().use { response ->
            if (response.code != 200) return null
            val body = response.body ?: return null
            val bytes = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_MANIFEST_BYTES) {
                        throw IllegalArgumentException("Connection settings too large")
                    }
                    bytes.write(buffer, 0, read)
                }
            }
            AuthRoute.parse(bytes.toString("UTF-8"))
        }
    }

    companion object {
        const val CACHE_KEY: String = "auth_route_v1"
        const val MANIFEST_URL: String = "${Environment.VPS_SYNC_URL}/auth-routing/v1.json"
        private const val MAX_MANIFEST_BYTES = 16_384
    }
}
