/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/supabase/supabase_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.supabase

import android.content.Context
import android.content.SharedPreferences
import com.example.core.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Exception raised when a PostgREST / RPC call returns a non-2xx error. */
class PostgrestException(
    override val message: String,
    val code: String? = null,
    val details: String? = null,
    val hint: String? = null,
    val statusCode: Int? = null,
) : Exception(message)

/** Exception raised when a Supabase Edge Function invocation returns non-2xx. */
class FunctionException(
    val status: Int,
    override val message: String,
    val details: Any? = null,
) : Exception(message)

/** Authenticated Supabase user record. */
data class SupabaseUser(
    val id: String,
    val email: String? = null,
    val userMetadata: Map<String, Any?> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        if (email != null) put("email", email)
        put("user_metadata", jsonFromMap(userMetadata))
    }

    companion object {
        fun fromJson(obj: JSONObject): SupabaseUser = SupabaseUser(
            id = obj.optString("id"),
            email = obj.optString("email").takeIf { it.isNotEmpty() && !obj.isNull("email") },
            userMetadata = obj.optJSONObject("user_metadata")?.let { mapFromJson(it) } ?: emptyMap(),
        )
    }
}

/** Active Supabase auth session. */
data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtEpochSec: Long? = null,
    val user: SupabaseUser,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("access_token", accessToken)
        if (refreshToken != null) put("refresh_token", refreshToken)
        if (expiresAtEpochSec != null) put("expires_at", expiresAtEpochSec)
        put("user", user.toJson())
    }

    companion object {
        fun fromJson(obj: JSONObject): SupabaseSession? {
            val token = obj.optString("access_token").trim()
            val userObj = obj.optJSONObject("user") ?: return null
            if (token.isEmpty()) return null
            val exp = if (obj.has("expires_at") && !obj.isNull("expires_at")) {
                obj.optLong("expires_at")
            } else {
                null
            }
            return SupabaseSession(
                accessToken = token,
                refreshToken = obj.optString("refresh_token").takeIf { it.isNotEmpty() },
                expiresAtEpochSec = exp,
                user = SupabaseUser.fromJson(userObj),
            )
        }
    }
}

/** Minimal PostgREST REST + RPC client built directly on OkHttp. */
open class PostgrestClient(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    internal val httpClient: OkHttpClient = defaultSupabaseHttpClient,
    internal val authToken: String? = null,
    internal val authTokenProvider: (() -> String?) = { authToken },
) {
    open fun setAuth(token: String): PostgrestClient = PostgrestClient(
        url = url,
        headers = headers,
        httpClient = httpClient,
        authToken = token,
        authTokenProvider = { token },
    )

    open fun from(table: String): PostgrestQueryBuilder =
        PostgrestQueryBuilder(
            baseUrl = url.trimEnd('/'),
            table = table,
            headers = headers,
            authToken = authTokenProvider(),
            httpClient = httpClient,
        )

    open suspend fun rpc(fn: String, params: Map<String, Any?> = emptyMap()): Any? =
        withContext(Dispatchers.IO) {
            val endpoint = "${url.trimEnd('/')}/rest/v1/rpc/$fn"
            val bodyJson = jsonFromMap(params).toString()
            val req = Request.Builder()
                .url(endpoint)
                .applyHeaders(headers, authTokenProvider())
                .header("Accept", "application/json")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeAndDecode(httpClient, req)
        }
}

class PostgrestQueryBuilder(
    private val baseUrl: String,
    private val table: String,
    private val headers: Map<String, String>,
    private val authToken: String?,
    private val httpClient: OkHttpClient,
) {
    fun select(columns: String = "*"): PostgrestFilterBuilder = PostgrestFilterBuilder(
        baseUrl = baseUrl,
        table = table,
        method = "GET",
        selectColumns = columns,
        body = null,
        headers = headers,
        authToken = authToken,
        httpClient = httpClient,
    )

    suspend fun upsert(
        values: Any,
        onConflict: String? = null,
    ): Any? = withContext(Dispatchers.IO) {
        val httpUrl = "$baseUrl/rest/v1/$table".toHttpUrlOrNull()
            ?: throw PostgrestException("Invalid PostgREST URL")
        val urlBuilder = httpUrl.newBuilder()
        if (!onConflict.isNullOrEmpty()) {
            urlBuilder.addQueryParameter("on_conflict", onConflict)
        }
        val req = Request.Builder()
            .url(urlBuilder.build())
            .applyHeaders(headers, authToken)
            .header("Prefer", "resolution=merge-duplicates,return=representation")
            .header("Accept", "application/json")
            .post(anyToJsonString(values).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeAndDecode(httpClient, req)
    }

    suspend fun insert(values: Any): Any? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/$table")
            .applyHeaders(headers, authToken)
            .header("Prefer", "return=representation")
            .header("Accept", "application/json")
            .post(anyToJsonString(values).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeAndDecode(httpClient, req)
    }

    fun update(values: Map<String, Any?>): PostgrestFilterBuilder = PostgrestFilterBuilder(
        baseUrl = baseUrl,
        table = table,
        method = "PATCH",
        selectColumns = null,
        body = jsonFromMap(values).toString(),
        headers = headers,
        authToken = authToken,
        httpClient = httpClient,
    )

    fun delete(): PostgrestFilterBuilder = PostgrestFilterBuilder(
        baseUrl = baseUrl,
        table = table,
        method = "DELETE",
        selectColumns = null,
        body = null,
        headers = headers,
        authToken = authToken,
        httpClient = httpClient,
    )
}

class PostgrestFilterBuilder(
    private val baseUrl: String,
    private val table: String,
    private val method: String,
    private val selectColumns: String?,
    private val body: String?,
    private val headers: Map<String, String>,
    private val authToken: String?,
    private val httpClient: OkHttpClient,
) {
    private val filters = ArrayList<Pair<String, String>>()
    private val orders = ArrayList<String>()
    private var rangeFrom: Int? = null
    private var rangeTo: Int? = null
    private var limitCount: Int? = null

    fun eq(column: String, value: Any?): PostgrestFilterBuilder = apply {
        filters.add(column to if (value == null) "is.null" else "eq.$value")
    }

    fun neq(column: String, value: Any?): PostgrestFilterBuilder = apply {
        filters.add(column to if (value == null) "not.is.null" else "neq.$value")
    }

    fun match(query: Map<String, Any?>): PostgrestFilterBuilder = apply {
        query.forEach { (k, v) -> eq(k, v) }
    }

    fun order(column: String, ascending: Boolean = true): PostgrestFilterBuilder = apply {
        orders.add(if (ascending) "$column.asc" else "$column.desc")
    }

    fun range(from: Int, to: Int): PostgrestFilterBuilder = apply {
        rangeFrom = from
        rangeTo = to
    }

    fun limit(count: Int): PostgrestFilterBuilder = apply {
        limitCount = count
    }

    suspend fun execute(): Any? = withContext(Dispatchers.IO) {
        val httpUrl = "$baseUrl/rest/v1/$table".toHttpUrlOrNull()
            ?: throw PostgrestException("Invalid PostgREST URL")
        val urlBuilder = httpUrl.newBuilder()
        if (!selectColumns.isNullOrEmpty() && method == "GET") {
            urlBuilder.addQueryParameter("select", selectColumns)
        }
        for ((k, v) in filters) {
            urlBuilder.addQueryParameter(k, v)
        }
        if (orders.isNotEmpty()) {
            urlBuilder.addQueryParameter("order", orders.joinToString(","))
        }
        if (limitCount != null) {
            urlBuilder.addQueryParameter("limit", limitCount.toString())
        }
        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .applyHeaders(headers, authToken)
            .header("Accept", "application/json")

        val from = rangeFrom
        val to = rangeTo
        if (from != null && to != null) {
            reqBuilder.header("Range-Unit", "items")
            reqBuilder.header("Range", "$from-$to")
        }

        when (method) {
            "GET" -> reqBuilder.get()
            "DELETE" -> reqBuilder.delete()
            "PATCH" -> reqBuilder.patch((body ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            else -> reqBuilder.method(method, body?.toRequestBody(JSON_MEDIA_TYPE))
        }
        executeAndDecode(httpClient, reqBuilder.build())
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun executeList(): List<Map<String, Any?>> {
        val decoded = execute() ?: return emptyList()
        if (decoded is List<*>) {
            return decoded.filterIsInstance<Map<*, *>>().map { raw ->
                raw.entries.associate { (k, v) -> k.toString() to v }
            }
        }
        if (decoded is Map<*, *>) {
            return listOf(decoded.entries.associate { (k, v) -> k.toString() to v })
        }
        return emptyList()
    }

    suspend fun maybeSingle(): Map<String, Any?>? {
        if (limitCount == null) limit(1)
        return executeList().firstOrNull()
    }

    suspend fun single(): Map<String, Any?> {
        return maybeSingle() ?: throw PostgrestException("Row not found", code = "PGRST116")
    }
}

class StorageBucketClient(
    private val baseUrlProvider: () -> String,
    private val bucket: String,
    private val httpClient: OkHttpClient = defaultSupabaseHttpClient,
    private val anonKeyProvider: () -> String = { "" },
    private val authTokenProvider: () -> String? = { null },
) {
    fun getPublicUrl(path: String): String {
        val cleanBase = baseUrlProvider().trimEnd('/')
        val cleanPath = path.trimStart('/')
        return "$cleanBase/storage/v1/object/public/$bucket/$cleanPath"
    }

    suspend fun upload(
        path: String,
        bytes: ByteArray,
        contentType: String = "image/jpeg",
    ) = withContext(Dispatchers.IO) {
        val cleanBase = baseUrlProvider().trimEnd('/')
        val cleanPath = path.trimStart('/')
        val anon = anonKeyProvider()
        val token = authTokenProvider() ?: anon
        val mediaType = contentType.toMediaType()
        val req = Request.Builder()
            .url("$cleanBase/storage/v1/object/$bucket/$cleanPath")
            .header("apikey", anon)
            .header("Authorization", "Bearer $token")
            .header("x-upsert", "true")
            .post(bytes.toRequestBody(mediaType))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw PostgrestException(
                    message = "Storage upload failed (${resp.code})",
                    statusCode = resp.code,
                )
            }
        }
    }

    suspend fun remove(paths: List<String>) = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext
        val cleanBase = baseUrlProvider().trimEnd('/')
        val anon = anonKeyProvider()
        val token = authTokenProvider() ?: anon
        val body = jsonFromMap(mapOf("prefixes" to paths)).toString()
        val req = Request.Builder()
            .url("$cleanBase/storage/v1/object/$bucket")
            .header("apikey", anon)
            .header("Authorization", "Bearer $token")
            .delete(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw PostgrestException(
                    message = "Storage remove failed (${resp.code})",
                    statusCode = resp.code,
                )
            }
        }
    }
}

class SupabaseStorageClient(
    private val baseUrlProvider: () -> String,
    private val httpClient: OkHttpClient = defaultSupabaseHttpClient,
    private val anonKeyProvider: () -> String = { "" },
    private val authTokenProvider: () -> String? = { null },
) {
    fun from(bucket: String): StorageBucketClient = StorageBucketClient(
        baseUrlProvider = baseUrlProvider,
        bucket = bucket,
        httpClient = httpClient,
        anonKeyProvider = anonKeyProvider,
        authTokenProvider = authTokenProvider,
    )
}

class SupabaseFunctionsClient(
    private val baseUrlProvider: () -> String,
    private val anonKeyProvider: () -> String,
    private val httpClient: OkHttpClient,
    private val authTokenProvider: () -> String?,
) {
    suspend fun invoke(
        functionName: String,
        body: Map<String, Any?> = emptyMap(),
    ): Any? = withContext(Dispatchers.IO) {
        val base = baseUrlProvider().trimEnd('/')
        val anon = anonKeyProvider()
        val token = authTokenProvider() ?: anon
        val req = Request.Builder()
            .url("$base/functions/v1/$functionName")
            .header("apikey", anon)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(jsonFromMap(body).toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty().trim()
            val decoded: Any? = when {
                text.isEmpty() -> null
                text.startsWith("{") -> runCatching { mapFromJson(JSONObject(text)) }.getOrNull()
                text.startsWith("[") -> runCatching { listFromJson(JSONArray(text)) }.getOrNull()
                else -> text
            }
            if (!resp.isSuccessful) {
                val msg = (decoded as? Map<*, *>)?.get("error")?.toString()
                    ?: (decoded as? Map<*, *>)?.get("message")?.toString()
                    ?: "Function $functionName HTTP ${resp.code}"
                throw FunctionException(status = resp.code, message = msg, details = decoded)
            }
            decoded
        }
    }
}

/** Supabase Auth client backed by OkHttp + SharedPreferences session cache. */
class SupabaseAuthClient(
    internal val authUrlProvider: () -> String,
    internal val anonKeyProvider: () -> String,
    internal val httpClient: OkHttpClient,
    private val prefs: SharedPreferences? = null,
) {
    private val _session = MutableStateFlow<SupabaseSession?>(restoreSavedSession())
    val sessionFlow: StateFlow<SupabaseSession?> = _session.asStateFlow()

    val currentSession: SupabaseSession?
        get() = _session.value

    val currentUser: SupabaseUser?
        get() = _session.value?.user

    fun setSession(session: SupabaseSession?) {
        _session.value = session
        persistSession(session)
    }

    suspend fun signInWithPassword(email: String, password: String): SupabaseSession =
        postAuth(
            path = "/auth/v1/token?grant_type=password",
            payload = mapOf("email" to email, "password" to password),
        )

    suspend fun signUp(
        email: String,
        password: String,
        data: Map<String, Any?> = emptyMap(),
    ): SupabaseSession? = withContext(Dispatchers.IO) {
        val body = linkedMapOf<String, Any?>(
            "email" to email,
            "password" to password,
        ).apply {
            if (data.isNotEmpty()) put("data", data)
        }
        val req = buildAuthRequest("/auth/v1/signup", jsonFromMap(body).toString())
        val obj = executeAuthJson(req)
        val parsed = SupabaseSession.fromJson(obj)
        if (parsed != null) setSession(parsed)
        parsed
    }

    suspend fun refreshSession(): SupabaseSession? {
        val refresh = _session.value?.refreshToken ?: return null
        return postAuth(
            path = "/auth/v1/token?grant_type=refresh_token",
            payload = mapOf("refresh_token" to refresh),
        )
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val token = _session.value?.accessToken
        if (!token.isNullOrEmpty()) {
            runCatching {
                val req = buildAuthRequest("/auth/v1/logout", "{}", bearerToken = token)
                httpClient.newCall(req).execute().close()
            }
        }
        setSession(null)
    }

    suspend fun resetPasswordForEmail(email: String, redirectTo: String? = null) =
        withContext(Dispatchers.IO) {
            val payload = linkedMapOf<String, Any?>("email" to email).apply {
                if (!redirectTo.isNullOrEmpty()) put("redirect_to", redirectTo)
            }
            val req = buildAuthRequest("/auth/v1/recover", jsonFromMap(payload).toString())
            executeAuthJson(req)
            Unit
        }

    suspend fun verifyOtp(tokenHash: String, type: String = "magiclink"): SupabaseSession? =
        withContext(Dispatchers.IO) {
            val payload = mapOf("token_hash" to tokenHash, "type" to type)
            val req = buildAuthRequest("/auth/v1/verify", jsonFromMap(payload).toString())
            val obj = executeAuthJson(req)
            val parsed = SupabaseSession.fromJson(obj)
            if (parsed != null) setSession(parsed)
            parsed
        }

    suspend fun updateUser(data: Map<String, Any?>): SupabaseUser? =
        withContext(Dispatchers.IO) {
            val session = _session.value ?: return@withContext null
            val base = authUrlProvider().trimEnd('/')
            val key = anonKeyProvider()
            val bodyJson = jsonFromMap(mapOf("data" to data)).toString()
            val req = Request.Builder()
                .url("$base/auth/v1/user")
                .header("apikey", key)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .put(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val obj = executeAuthJson(req)
            val updated = SupabaseUser.fromJson(obj)
            if (updated.id.isNotEmpty()) {
                setSession(session.copy(user = updated))
                updated
            } else {
                null
            }
        }

    private suspend fun postAuth(path: String, payload: Map<String, Any?>): SupabaseSession =
        withContext(Dispatchers.IO) {
            val req = buildAuthRequest(path, jsonFromMap(payload).toString())
            val obj = executeAuthJson(req)
            val parsed = SupabaseSession.fromJson(obj)
                ?: throw PostgrestException("Invalid auth session payload")
            setSession(parsed)
            parsed
        }

    private fun buildAuthRequest(
        path: String,
        bodyJson: String,
        bearerToken: String? = null,
    ): Request {
        val base = authUrlProvider().trimEnd('/')
        val key = anonKeyProvider()
        return Request.Builder()
            .url("$base$path")
            .header("apikey", key)
            .header("Authorization", "Bearer ${bearerToken ?: key}")
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun executeAuthJson(request: Request): JSONObject {
        httpClient.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = runCatching {
                if (text.isBlank()) JSONObject() else JSONObject(text)
            }.getOrElse { JSONObject() }
            if (!resp.isSuccessful) {
                val msg = obj.optString("msg").ifEmpty {
                    obj.optString("error_description").ifEmpty {
                        obj.optString("message").ifEmpty { "Auth error (${resp.code})" }
                    }
                }
                val code = obj.optString("error_code").ifEmpty {
                    obj.optString("code").ifEmpty { resp.code.toString() }
                }
                throw PostgrestException(message = msg, code = code, statusCode = resp.code)
            }
            return obj
        }
    }

    private fun restoreSavedSession(): SupabaseSession? {
        val raw = prefs?.getString(Environment.SUPABASE_SESSION_STORAGE_KEY, null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return SupabaseSession.fromJson(obj)
    }

    private fun persistSession(session: SupabaseSession?) {
        val editor = prefs?.edit() ?: return
        if (session == null) {
            editor.remove(Environment.SUPABASE_SESSION_STORAGE_KEY).apply()
        } else {
            editor.putString(Environment.SUPABASE_SESSION_STORAGE_KEY, session.toJson().toString())
                .apply()
        }
    }
}

class SupabaseClient(
    val auth: SupabaseAuthClient,
    val postgrest: PostgrestClient,
    val storage: SupabaseStorageClient,
    val functions: SupabaseFunctionsClient,
)

/**
 * Native Android port of `lib/core/supabase/supabase_service.dart`.
 */
open class SupabaseService {
    open val client: SupabaseClient
        get() = configuredClient ?: fallbackClient

    /**
     * The signed-in user's id, or null when signed out OR when Supabase isn't
     * initialized yet. Stores treat it as local-only — never crashes on an
     * uninitialized client.
     */
    open fun currentUserId(): String? = runCatching {
        client.auth.currentUser?.id
    }.getOrNull()

    /** Public URL for an avatar Storage object path (bucket public-read). */
    open fun avatarUrl(path: String): String =
        client.storage.from(Environment.AVATARS_BUCKET_ID).getPublicUrl(path)

    companion object {
        @Volatile
        private var configuredClient: SupabaseClient? = null

        private val fallbackClient: SupabaseClient by lazy {
            buildClient(
                authUrl = { AuthRoute.active.url },
                anonKey = { AuthRoute.active.anonKey },
                httpClient = defaultSupabaseHttpClient,
                prefs = null,
            )
        }

        val isInitialized: Boolean
            get() = configuredClient != null

        fun initialize(
            context: Context,
            route: AuthRoute = AuthRoute.active,
            httpClient: OkHttpClient = defaultSupabaseHttpClient,
        ): SupabaseClient {
            AuthRoute.active = route
            val prefs = context.applicationContext.getSharedPreferences(
                "zangetsu_supabase_auth",
                Context.MODE_PRIVATE,
            )
            return buildClient(
                authUrl = { AuthRoute.active.url },
                anonKey = { AuthRoute.active.anonKey },
                httpClient = httpClient,
                prefs = prefs,
            ).also { configuredClient = it }
        }

        fun buildClient(
            authUrl: () -> String,
            anonKey: () -> String,
            httpClient: OkHttpClient,
            prefs: SharedPreferences?,
        ): SupabaseClient {
            val auth = SupabaseAuthClient(
                authUrlProvider = authUrl,
                anonKeyProvider = anonKey,
                httpClient = httpClient,
                prefs = prefs,
            )
            val rest = PostgrestClient(
                url = Environment.VPS_SYNC_URL,
                headers = mapOf("apikey" to anonKey()),
                httpClient = httpClient,
                authToken = auth.currentSession?.accessToken,
                authTokenProvider = { auth.currentSession?.accessToken },
            )
            val storage = SupabaseStorageClient(
                baseUrlProvider = authUrl,
                httpClient = httpClient,
                anonKeyProvider = anonKey,
                authTokenProvider = { auth.currentSession?.accessToken },
            )
            val functions = SupabaseFunctionsClient(
                baseUrlProvider = authUrl,
                anonKeyProvider = anonKey,
                httpClient = httpClient,
                authTokenProvider = { auth.currentSession?.accessToken },
            )
            return SupabaseClient(auth = auth, postgrest = rest, storage = storage, functions = functions)
        }
    }
}

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

internal val defaultSupabaseHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
}

private fun Request.Builder.applyHeaders(
    headers: Map<String, String>,
    authToken: String?,
): Request.Builder = apply {
    for ((k, v) in headers) {
        if (!k.equals("Authorization", ignoreCase = true)) {
            header(k, v)
        }
    }
    if (!authToken.isNullOrEmpty()) {
        header("Authorization", "Bearer $authToken")
    } else {
        headers.entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.let {
            header("Authorization", it.value)
        }
    }
}

private fun executeAndDecode(client: OkHttpClient, request: Request): Any? {
    client.newCall(request).execute().use { resp ->
        val text = resp.body?.string().orEmpty().trim()
        if (!resp.isSuccessful) {
            val obj = runCatching { JSONObject(text) }.getOrNull()
            val msg = obj?.optString("message")?.ifEmpty { null } ?: "PostgREST HTTP ${resp.code}"
            val code = obj?.optString("code")?.ifEmpty { null } ?: resp.code.toString()
            val details = obj?.optString("details")?.ifEmpty { null }
            val hint = obj?.optString("hint")?.ifEmpty { null }
            throw PostgrestException(
                message = msg,
                code = code,
                details = details,
                hint = hint,
                statusCode = resp.code,
            )
        }
        if (text.isEmpty()) return null
        return when {
            text.startsWith("{") -> mapFromJson(JSONObject(text))
            text.startsWith("[") -> listFromJson(JSONArray(text))
            text == "null" -> null
            text == "true" -> true
            text == "false" -> false
            else -> text
        }
    }
}

internal fun anyToJsonString(value: Any?): String = when (value) {
    is Map<*, *> -> jsonFromMap(value).toString()
    is List<*> -> jsonFromList(value).toString()
    else -> JSONObject.wrap(value)?.toString() ?: "null"
}

internal fun jsonFromMap(map: Map<*, *>): JSONObject {
    val obj = JSONObject()
    for ((k, v) in map) {
        if (k == null) continue
        obj.put(k.toString(), wrapJsonValue(v))
    }
    return obj
}

internal fun jsonFromList(list: List<*>): JSONArray {
    val arr = JSONArray()
    for (item in list) {
        arr.put(wrapJsonValue(item))
    }
    return arr
}

private fun wrapJsonValue(value: Any?): Any? = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> jsonFromMap(value)
    is List<*> -> jsonFromList(value)
    is Set<*> -> jsonFromList(value.toList())
    else -> JSONObject.wrap(value)
}

internal fun mapFromJson(obj: JSONObject): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        out[k] = unwrapJsonValue(obj.opt(k))
    }
    return out
}

internal fun listFromJson(arr: JSONArray): List<Any?> {
    val out = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        out.add(unwrapJsonValue(arr.opt(i)))
    }
    return out
}

private fun unwrapJsonValue(value: Any?): Any? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> mapFromJson(value)
    is JSONArray -> listFromJson(value)
    else -> value
}
