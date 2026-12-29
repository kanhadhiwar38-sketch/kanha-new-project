/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/provider_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Base64
import android.util.Log
import com.example.core.error.JsRuntimeException
import com.example.core.models.BrowseMore
import com.example.core.models.ChapterText
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.PageImage
import com.example.core.models.ProviderInfo
import com.example.core.models.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "ProviderManager"

enum class ProviderHealthStatus {
    HEALTHY,
    DEGRADED,
    BROKEN,
}

private data class ProviderHealth(
    val failures: Int,
    val lastError: String,
    val status: ProviderHealthStatus,
)

/** Result from native Cloudflare WebView solver bridge. */
data class CloudflareSolveResult(
    val cookie: String?,
    val userAgent: String?,
)

/** Result from native OkHttp HTTP/2 retry lane (`zangetsu/novel_http`). */
data class NativeHttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
)

/**
 * Native bridge hooks for `ProviderManager`. Wire directly once the Android
 * Cloudflare WebView solver and `zangetsu/novel_http` land.
 */
object ProviderManagerHooks {
    var solveCloudflare: (suspend (url: String) -> CloudflareSolveResult?)? = null
    var nativeHttpRequest: (
        suspend (
            url: String,
            method: String,
            headers: Map<String, String>,
            body: String?,
        ) -> NativeHttpResponse?
    )? = null
}

/**
 * A Cloudflare **block** (error 1020), as opposed to a solvable challenge.
 */
fun looksLikeCloudflareBlock(status: Int, body: String): Boolean {
    if (status != 403) return false
    val b = body.lowercase(Locale.ROOT)
    if (b.contains("just a moment") || b.contains("cf-chl")) return false
    return b.contains("you have been blocked") || b.contains("error code: 1020")
}

/**
 * Whether a JS-provider response is a Cloudflare challenge the WebView solver
 * could actually pass. Requires `cf-mitigated: challenge` or interstitial markup.
 */
fun looksLikeCfChallenge(
    status: Int,
    body: String,
    cfMitigated: String? = null,
): Boolean {
    if (status != 403 && status != 503) return false
    if ((cfMitigated ?: "").lowercase(Locale.ROOT).contains("challenge")) return true
    val b = body.lowercase(Locale.ROOT)
    return b.contains("just a moment") ||
        b.contains("challenge-platform") ||
        b.contains("cf-chl") ||
        b.contains("checking your browser") ||
        b.contains("enable javascript and cookies")
}

private fun jsonObjectToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        map[k] = unwrapJsonValue(obj.get(k))
    }
    return map
}

private fun jsonArrayToList(arr: JSONArray): ArrayList<Any?> {
    val list = ArrayList<Any?>(arr.length())
    for (i in 0 until arr.length()) {
        list.add(unwrapJsonValue(arr.get(i)))
    }
    return list
}

private fun unwrapJsonValue(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjectToMap(v)
    is JSONArray -> jsonArrayToList(v)
    else -> v
}

private fun decodeAnyJson(raw: String): Any? {
    val trimmed = raw.trim()
    return when {
        trimmed.startsWith('{') -> jsonObjectToMap(JSONObject(trimmed))
        trimmed.startsWith('[') -> jsonArrayToList(JSONArray(trimmed))
        trimmed == "null" || trimmed.isEmpty() -> null
        trimmed == "true" -> true
        trimmed == "false" -> false
        else -> trimmed.toDoubleOrNull() ?: JSONObject("{\"v\":$trimmed}").get("v")
    }
}

private suspend fun decodeBigJson(raw: String): Any? =
    if (raw.length > 20_000) {
        withContext(Dispatchers.Default) { decodeAnyJson(raw) }
    } else {
        decodeAnyJson(raw)
    }

private fun jsonQuote(value: String): String = JSONObject.quote(value)

private fun jsonEncodeArgs(args: List<Any?>): String = JSONArray(args.map(::toJsonCompatible)).toString()

private fun toJsonCompatible(v: Any?): Any? = when (v) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply {
        for ((k, entryVal) in v) {
            put(k.toString(), toJsonCompatible(entryVal))
        }
    }
    is Iterable<*> -> JSONArray().apply {
        for (item in v) put(toJsonCompatible(item))
    }
    else -> v
}

private fun coerceMap(raw: Any?): Map<String, Any?> = when (raw) {
    is String -> jsonObjectToMap(JSONObject(raw))
    is Map<*, *> -> raw.entries.associate { (k, v) -> k.toString() to v }
    else -> throw IllegalArgumentException("Unexpected message payload type: ${raw?.javaClass?.simpleName}")
}

private data class SimpleHttpResponse(
    val statusCode: Int,
    val statusMessage: String,
    val headers: Map<String, String>,
    val finalUrl: String,
    val body: String,
)

/**
 * Shared JS runtime host owning the engine pool, two-lane scheduler,
 * deduplicated OkHttp bridge, crypto/timer/console channels, and CF cache.
 */
internal class JsHost(
    private val httpClient: OkHttpClient,
    poolSize: Int? = null,
    engineFactory: ((index: Int, onChannel: JsChannelSink) -> JsEngine)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val n = poolSize ?: jsPoolSize()
    private val scheduler = JsCallScheduler(concurrency = n, scope = scope, clockMs = clockMs)
    private val dead = arrayOfNulls<Throwable>(n)
    private val engines: List<JsEngine>

    val providers = ConcurrentHashMap<String, JsProvider>()
    private val health = ConcurrentHashMap<String, ProviderHealth>()

    private val cfLock = Any()
    private val cfCookie = HashMap<String, String>()
    private val cfUa = HashMap<String, String>()
    private val cfStore = CfClearanceStore()
    private var cfRestored = false
    private val cfFailedAt = HashMap<String, Long>()
    private val cfInflight = HashMap<String, Deferred<Unit>>()

    private val passiveDepth = AtomicInteger(0)

    @Volatile
    private var suppressCfSolve: Boolean = false

    private val inFlightFetches = ConcurrentHashMap<String, Deferred<SimpleHttpResponse>>()

    init {
        engines = List(n) { i ->
            val sink: JsChannelSink = { channel, payload -> onChannel(channel, payload, i) }
            engineFactory?.invoke(i, sink) ?: JsEngine.create(onChannel = sink, polling = false)
        }
        for (i in 0 until n) {
            scope.launch {
                try {
                    engines[i].ready.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    dead[i] = e
                }
            }
        }
        JsCallScheduler.debugLog = { m -> Log.d(TAG, "[js-queue] $m") }
    }

    private fun engineFor(slot: Int): JsEngine {
        dead[slot]?.let { throw JsRuntimeException("JS engine $slot unavailable: $it") }
        return engines[slot]
    }

    private val liveEngines: List<JsEngine>
        get() = engines.indices.mapNotNull { i -> if (dead[i] == null) engines[i] else null }

    private suspend fun onEveryEngine(op: suspend (JsEngine) -> Unit) = coroutineScope {
        engines.indices.map { i ->
            async {
                try {
                    engines[i].ready.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (i == 0) throw e
                    dead[i] = e
                    return@async
                }
                op(engines[i])
            }
        }.awaitAll()
    }

    private fun onChannel(channel: String, payload: Any?, engine: Int) {
        when (channel) {
            "fetch" -> scope.launch { onFetch(payload, engine) }
            "console" -> onConsole(payload)
            "crypto" -> onCrypto(payload, engine)
            "timer" -> onTimer(payload, engine)
        }
    }

    suspend fun <T> asPassiveSweep(body: suspend () -> T): T {
        passiveDepth.incrementAndGet()
        return try {
            body()
        } finally {
            passiveDepth.decrementAndGet()
        }
    }

    fun healthFor(sourceId: String): ProviderHealthStatus =
        health[sourceId]?.status ?: ProviderHealthStatus.HEALTHY

    fun lastErrorFor(sourceId: String): String? = health[sourceId]?.lastError

    fun failuresFor(sourceId: String): Int = health[sourceId]?.failures ?: 0

    fun resetHealth(sourceId: String) {
        health.remove(sourceId)
    }

    suspend fun loadProvider(sourceId: String, jsSource: String) {
        val wrapped = wrapProviderSource(sourceId, jsSource)
        onEveryEngine { e ->
            val r = e.eval(wrapped)
            if (r.isError) {
                throw JsRuntimeException("Provider eval failed for $sourceId: ${r.value}")
            }
        }
    }

    suspend fun loadExtractor(extractorId: String, jsSource: String) {
        val wrapped = wrapExtractorSource(extractorId, jsSource)
        onEveryEngine { e ->
            val r = e.eval(wrapped)
            if (r.isError) {
                throw JsRuntimeException("Extractor eval failed for $extractorId: ${r.value}")
            }
        }
    }

    fun removeProvider(sourceId: String) {
        val js = "delete globalThis.__providers[${jsonQuote(sourceId)}];"
        for (e in liveEngines) e.post(js)
    }

    fun setSettings(sourceId: String, settings: Map<String, Any?>) {
        val encoded = JSONObject(settings.mapValues { (_, v) -> toJsonCompatible(v) }).toString()
        val js = "__settings[${jsonQuote(sourceId)}] = $encoded;"
        for (e in liveEngines) {
            scope.launch {
                try {
                    val r = e.eval(js)
                    if (r.isError) {
                        Log.w(TAG, "[settings] push failed for $sourceId: ${r.value}")
                    }
                } catch (err: CancellationException) {
                    throw err
                } catch (err: Throwable) {
                    Log.w(TAG, "[settings] push failed for $sourceId: ${err.message}")
                }
            }
        }
    }

    suspend fun call(
        sourceId: String,
        method: String,
        args: List<Any?>,
        timeoutMs: Long = 15_000L,
        abandoned: (() -> Boolean)? = null,
    ): String {
        val lane = currentProviderLane()
        return try {
            val result = withTimeout(MAX_PROVIDER_CALL_TIMEOUT_MS) {
                scheduler.enqueue(
                    sourceId = sourceId,
                    method = method,
                    lane = lane,
                    abandoned = abandoned,
                ) {
                    runCall(sourceId, method, args, timeoutMs)
                }
            }
            health.remove(sourceId)
            result
        } catch (e: ProviderCallAbandoned) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val prev = health[sourceId]?.failures ?: 0
            val failures = prev + 1
            health[sourceId] = ProviderHealth(
                failures = failures,
                lastError = e.toString(),
                status = if (failures >= 3) ProviderHealthStatus.BROKEN else ProviderHealthStatus.DEGRADED,
            )
            throw e
        }
    }

    private suspend fun runCall(
        sourceId: String,
        method: String,
        args: List<Any?>,
        timeoutMs: Long,
    ): String {
        val wasSuppress = suppressCfSolve
        suppressCfSolve = passiveDepth.get() > 0 || method == "search"
        return try {
            val argsJson = jsonEncodeArgs(args)
            val expr = "__callProviderT(${jsonQuote(sourceId)}, ${jsonQuote(method)}, " +
                "${jsonQuote(argsJson)}, $timeoutMs)"
            val slot = JsCallScheduler.currentSlot()
            val resolved = try {
                withTimeout(timeoutMs) {
                    engineFor(slot).callAsync(expr, timeoutMs + 2_000L)
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                throw JsRuntimeException("$method timed out after ${timeoutMs / 1000L}s")
            }

            if (resolved.isError) {
                throw JsRuntimeException(unquoteIfJsonString(resolved.value))
            }
            val s = resolved.value
            if (s.isEmpty() || s == "null") {
                throw JsRuntimeException("$sourceId.$method returned null")
            }
            unquoteIfJsonString(s)
        } finally {
            suppressCfSolve = wasSuppress
        }
    }

    private fun unquoteIfJsonString(raw: String): String {
        if (raw.startsWith('"') && raw.endsWith('"')) {
            return try {
                JSONObject("{\"v\":$raw}").getString("v")
            } catch (_: Throwable) {
                raw
            }
        }
        return raw
    }

    private suspend fun onFetch(raw: Any?, engine: Int) {
        var id: String? = null
        try {
            val payload = coerceMap(raw)
            id = payload["id"] as String
            val url = payload["url"] as String
            val method = (payload["method"] as? String) ?: "GET"
            @Suppress("UNCHECKED_CAST")
            val headersRaw = payload["headers"] as? Map<*, *> ?: emptyMap<String, Any?>()
            val hdr = LinkedHashMap<String, String>()
            for ((k, v) in headersRaw) hdr[k.toString()] = v.toString()
            val body = payload["body"]
            val tMs = (payload["timeoutMs"] as? Number)?.toInt() ?: 0
            val follow = payload["followRedirects"] != false
            val wantCf = payload["browser"] == true || payload["cf"] == true

            // OWNER-DISABLED 2026-10-03 (mirrored 1:1 from upstream provider_manager.dart):
            // Automatic clearance attachment, native HTTP/2 block retry, and WebView CF
            // solving are intentionally bypassed; raw responses pass directly to JS.
            Log.d(TAG, "[fetch] $method $url${if (wantCf) " (cf)" else ""}")
            val resp = request(url, method, hdr, body, follow, tMs)
            Log.d(TAG, "[fetch] <- ${resp.statusCode} ${resp.body.length}B $url")

            val responseJson = JSONObject().apply {
                put("status", resp.statusCode)
                put("statusText", resp.statusMessage)
                put("headers", JSONObject(resp.headers))
                put("url", resp.finalUrl)
                put("body", resp.body)
            }.toString()
            engines[engine].post("__resolveFetch(${jsonQuote(id)}, ${jsonQuote(responseJson)});")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[fetch] FAILED ${e.message}")
            id?.let {
                engines[engine].post("__rejectFetch(${jsonQuote(it)}, ${jsonQuote(e.toString())});")
            }
        }
    }

    private suspend fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: Any?,
        follow: Boolean,
        tMs: Int,
    ): SimpleHttpResponse {
        val key = "$method\u0000$url\u0000${body ?: ""}"
        val existing = inFlightFetches[key]
        if (existing != null) return existing.await()

        val deferred = scope.async {
            requestUnshared(url, method, headers, body, follow, tMs)
        }
        val raced = inFlightFetches.putIfAbsent(key, deferred)
        if (raced != null) {
            deferred.cancel()
            return raced.await()
        }
        return try {
            deferred.await()
        } finally {
            inFlightFetches.remove(key, deferred)
        }
    }

    private suspend fun requestUnshared(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: Any?,
        follow: Boolean,
        tMs: Int,
    ): SimpleHttpResponse = withContext(Dispatchers.IO) {
        val ms = if (tMs in 1 until MAX_PROVIDER_FETCH_TIMEOUT_MS) {
            tMs.toLong()
        } else {
            MAX_PROVIDER_FETCH_TIMEOUT_MS.toLong()
        }
        val client = httpClient.newBuilder()
            .followRedirects(follow)
            .followSslRedirects(follow)
            .connectTimeout(ms, TimeUnit.MILLISECONDS)
            .readTimeout(ms, TimeUnit.MILLISECONDS)
            .writeTimeout(ms, TimeUnit.MILLISECONDS)
            .build()

        val reqBody = when {
            method.equals("GET", true) || method.equals("HEAD", true) -> null
            body == null -> "".toRequestBody(null)
            else -> {
                val contentType = headers.entries
                    .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                    ?.value
                    ?.toMediaTypeOrNull()
                body.toString().toRequestBody(contentType)
            }
        }
        val reqBuilder = Request.Builder().url(url).method(method.uppercase(Locale.ROOT), reqBody)
        for ((k, v) in headers) reqBuilder.header(k, v)

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val hdrs = LinkedHashMap<String, String>()
            for (name in resp.headers.names()) {
                hdrs[name.lowercase(Locale.ROOT)] = resp.headers(name).joinToString(", ")
            }
            SimpleHttpResponse(
                statusCode = resp.code,
                statusMessage = resp.message,
                headers = hdrs,
                finalUrl = resp.request.url.toString(),
                body = resp.body?.string().orEmpty(),
            )
        }
    }

    suspend fun solveForUi(host: String, url: String): Boolean {
        solveCf(url, host)
        return synchronized(cfLock) { cfCookie.containsKey(host) }
    }

    private suspend fun solveCf(url: String, host: String) {
        val deferred: Deferred<Unit>
        val owner: Boolean
        synchronized(cfLock) {
            val existing = cfInflight[host]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                owner = true
                deferred = scope.async { solveCfImpl(url, host) }
                cfInflight[host] = deferred
            }
        }
        try {
            deferred.await()
        } finally {
            if (owner) {
                synchronized(cfLock) {
                    if (cfInflight[host] === deferred) cfInflight.remove(host)
                }
            }
        }
    }

    private suspend fun solveCfImpl(url: String, host: String) {
        val solver = ProviderManagerHooks.solveCloudflare
        if (solver == null) {
            synchronized(cfLock) { cfFailedAt[host] = clockMs() }
            return
        }
        try {
            val res = withTimeout(SOLVE_TIMEOUT_MS) { solver(url) }
            val cookie = res?.cookie
            val ua = res?.userAgent
            if (!cookie.isNullOrEmpty()) {
                synchronized(cfLock) {
                    cfCookie[host] = cookie
                    cfFailedAt.remove(host)
                    if (!ua.isNullOrEmpty()) cfUa[host] = ua
                }
                cfStore.remember(host, cookie, ua)
                CfSolveNeeded.clear(host)
                Log.d(TAG, "[cf] solved $host")
            } else {
                synchronized(cfLock) { cfFailedAt[host] = clockMs() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            synchronized(cfLock) { cfFailedAt[host] = clockMs() }
        }
    }

    @Suppress("unused")
    private fun ensureCfRestored() {
        synchronized(cfLock) {
            if (cfRestored) return
            cfRestored = true
            cfStore.restore().forEach { (host, entry) ->
                cfCookie.putIfAbsent(host, entry.cookie)
                if (!entry.ua.isNullOrEmpty()) cfUa.putIfAbsent(host, entry.ua)
            }
        }
    }

    @Suppress("unused")
    private fun cfRecentlyFailed(host: String): Boolean = synchronized(cfLock) {
        val at = cfFailedAt[host] ?: return false
        if (clockMs() - at < CF_FAIL_TTL_MS) {
            true
        } else {
            cfFailedAt.remove(host)
            false
        }
    }

    @Suppress("unused")
    private fun applyCf(host: String, hdr: MutableMap<String, String>) {
        synchronized(cfLock) {
            val cookie = cfCookie[host]
            val ua = cfUa[host]
            if (cookie != null) {
                val existing = hdr["Cookie"] ?: hdr["cookie"]
                hdr["Cookie"] = if (existing.isNullOrEmpty()) cookie else "$existing; $cookie"
                if (!ua.isNullOrEmpty()) {
                    hdr.remove("user-agent")
                    hdr["User-Agent"] = ua
                }
            } else if (!ua.isNullOrEmpty() && hdr["User-Agent"] == null && hdr["user-agent"] == null) {
                hdr["User-Agent"] = ua
            }
        }
    }

    private fun onCrypto(raw: Any?, engine: Int) {
        var id: String? = null
        try {
            val payload = coerceMap(raw)
            id = payload["id"] as String
            val op = payload["op"] as String
            val result = when (op) {
                "sha256" -> sha256Hex(payload["message"] as String)
                "aesCtrDecrypt" -> {
                    val data = Base64.decode(payload["dataB64"] as String, Base64.DEFAULT)
                    aesCtrDecryptToString(
                        keyHex = payload["keyHex"] as String,
                        counterHex = payload["counterHex"] as String,
                        data = data,
                    )
                }
                else -> throw IllegalArgumentException("Unknown crypto op: $op")
            }
            engines[engine].post("__resolveCrypto(${jsonQuote(id)}, ${jsonQuote(result)});")
        } catch (e: Throwable) {
            id?.let {
                engines[engine].post("__rejectCrypto(${jsonQuote(it)}, ${jsonQuote(e.toString())});")
            }
        }
    }

    private fun onTimer(raw: Any?, engine: Int) {
        try {
            val payload = coerceMap(raw)
            val id = payload["id"] as String
            val ms = (payload["ms"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            scope.launch {
                delay(ms)
                engines[engine].post("__fireTimer(${jsonQuote(id)});")
            }
        } catch (_: Throwable) {
        }
    }

    private fun onConsole(raw: Any?) {
        try {
            val map = coerceMap(raw)
            val src = map["__src"]?.toString() ?: "?"
            val level = map["level"]?.toString() ?: "log"
            val message = map["message"]?.toString() ?: ""
            Log.d(TAG, "[$src/js $level] $message")
        } catch (_: Throwable) {
        }
    }

    fun dispose() {
        for (e in engines) e.dispose()
    }

    companion object {
        const val MAX_PROVIDER_FETCH_TIMEOUT_MS = 25_000
        const val MAX_PROVIDER_CALL_TIMEOUT_MS = 25_000L
        const val SOLVE_TIMEOUT_MS = 35_000L
        const val CF_FAIL_TTL_MS = 1_800_000L // 30 min
    }
}

/**
 * Thin per-source wrapper routing calls through the shared [JsHost].
 */
class JsProvider internal constructor(
    override val sourceId: String,
    override val originRepoUrl: String,
    override val displayName: String,
    private val host: JsHost,
) : BaseProvider, ReadingProvider, LoadedProviderRef {

    val healthStatus: ProviderHealthStatus
        get() = host.healthFor(sourceId)

    val lastError: String?
        get() = host.lastErrorFor(sourceId)

    private var infoCache: ProviderInfo? = null

    private suspend fun call(
        method: String,
        args: List<Any?>,
        timeoutMs: Long = 15_000L,
        abandoned: (() -> Boolean)? = null,
    ): String = host.call(sourceId, method, args, timeoutMs, abandoned)

    @Suppress("UNCHECKED_CAST")
    override suspend fun getInfo(): ProviderInfo {
        infoCache?.let { return it }
        val raw = call("getInfo", emptyList())
        val map = decodeAnyJson(raw) as Map<String, Any?>
        return ProviderInfo.fromJson(map).also { infoCache = it }
    }

    override suspend fun getHome(category: String): List<HomeSection>? = try {
        val raw = call("getHome", listOf(mapOf("category" to category)), timeoutMs = 30_000L)
        val decoded = decodeBigJson(raw)
        if (decoded !is List<*>) return null
        homeSectionsFromJson(decoded, sourceId)
    } catch (e: Throwable) {
        val msg = if (e is JsRuntimeException) e.message else e.toString()
        if (msg.contains("missing method: getHome")) null else throw e
    }

    suspend fun getHomePage(
        rowId: String,
        page: Int,
        category: String = "sub",
    ): List<MediaItem> = try {
        val raw = call(
            "getHomePage",
            listOf(rowId, page, mapOf("category" to category)),
            timeoutMs = 20_000L,
        )
        val decoded = decodeBigJson(raw)
        val list = if (decoded is Map<*, *>) decoded["items"] else decoded
        if (list !is List<*>) return emptyList()
        list.mapNotNull { entry ->
            if (entry is Map<*, *>) {
                val m = LinkedHashMap<String, Any?>()
                for ((k, v) in entry) m[k.toString()] = v
                m["sourceId"] = sourceId
                MediaItem.fromJson(m)
            } else {
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> {
        val raw = call(
            "popular",
            listOf(mapOf("category" to category, "dateRange" to dateRange, "page" to page)),
        )
        val decoded = decodeBigJson(raw) as? List<*> ?: return emptyList()
        return decoded.mapNotNull { entry ->
            if (entry is Map<*, *>) {
                val m = LinkedHashMap<String, Any?>()
                for ((k, v) in entry) m[k.toString()] = v
                m["sourceId"] = sourceId
                MediaItem.fromJson(m)
            } else {
                null
            }
        }
    }

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> {
        val raw = call("search", listOf(query, page, mapOf("category" to category)))
        val decoded = decodeBigJson(raw) as? List<*> ?: return emptyList()
        return decoded.mapNotNull { entry ->
            if (entry is Map<*, *>) {
                val m = LinkedHashMap<String, Any?>()
                for ((k, v) in entry) m[k.toString()] = v
                m["sourceId"] = sourceId
                MediaItem.fromJson(m)
            } else {
                null
            }
        }
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail =
        getDetail(url, category, abandoned = null)

    suspend fun getDetail(
        url: String,
        category: String = "sub",
        abandoned: (() -> Boolean)? = null,
    ): MediaDetail {
        val raw = call(
            "getDetail",
            listOf(url, mapOf("category" to category)),
            timeoutMs = 30_000L,
            abandoned = abandoned,
        )
        val map = jsonObjectToMap(JSONObject(raw))
        // Sozo Read compat alias: fill episodes from chapters only when absent.
        if (!map.containsKey("episodes") && map.containsKey("chapters")) {
            map["episodes"] = map["chapters"]
        }
        map["sourceId"] = sourceId
        return MediaDetail.fromJson(map)
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> {
        val args = listOf(url, mapOf("category" to category))
        val raw = try {
            call("getEpisodes", args)
        } catch (e: Throwable) {
            val msg = if (e is JsRuntimeException) e.message else e.toString()
            if (!msg.contains("missing method: getEpisodes")) throw e
            call("getChapters", args)
        }
        val decoded = decodeBigJson(raw) as? List<*> ?: return emptyList()
        return decoded.mapNotNull { entry ->
            if (entry is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                Episode.fromJson(entry as Map<String, Any?>)
            } else {
                null
            }
        }
    }

    override suspend fun getVideoSources(episodeUrl: String, fast: Boolean): List<VideoSource> {
        val raw = call("getVideoSources", listOf(episodeUrl, fast), timeoutMs = 60_000L)
        val decoded = decodeAnyJson(raw) as? List<*> ?: return emptyList()
        return decoded.mapNotNull { entry ->
            if (entry is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                VideoSource.fromJson(entry as Map<String, Any?>)
            } else {
                null
            }
        }
    }

    override suspend fun getPages(chapterUrl: String): List<PageImage> {
        val raw = call("getPages", listOf(chapterUrl))
        return PageImage.listFromJson(decodeBigJson(raw))
    }

    override suspend fun getText(chapterUrl: String): ChapterText {
        val raw = try {
            call("getText", listOf(chapterUrl))
        } catch (e: Throwable) {
            val msg = if (e is JsRuntimeException) e.message else e.toString()
            if (!msg.contains("missing method: getText")) throw e
            call("getChapterContent", listOf(chapterUrl))
        }
        val decoded = decodeBigJson(raw)
        return if (decoded is Map<*, *>) {
            ChapterText.fromJson(decoded)
        } else {
            ChapterText(html = decoded?.toString().orEmpty())
        }
    }

    suspend fun getSettingsSchema(): List<Any?>? = try {
        val raw = call("getSettings", emptyList())
        decodeAnyJson(raw) as? List<*>
    } catch (e: Throwable) {
        val msg = if (e is JsRuntimeException) e.message else e.toString()
        if (!msg.contains("missing method: getSettings")) {
            Log.w(TAG, "[settings] schema load failed for $sourceId: $msg")
        }
        null
    }

    companion object {
        /**
         * Pure parse of a JS `getHome()` payload. Rows with an `id` opt into
         * server-side paging via `getHomePage`; others use client-side lazy fallback.
         */
        fun homeSectionsFromJson(
            decoded: List<*>,
            sourceId: String,
        ): List<HomeSection> {
            val out = ArrayList<HomeSection>()
            for (s in decoded) {
                if (s !is Map<*, *>) continue
                val title = s["title"]?.toString()?.trim().orEmpty()
                if (title.isEmpty()) continue
                val rowId = s["id"]?.toString()?.trim().orEmpty()
                val rawItems = s["items"] as? List<*>
                val items = ArrayList<MediaItem>()
                if (rawItems != null) {
                    for (e in rawItems) {
                        if (e is Map<*, *>) {
                            val m = LinkedHashMap<String, Any?>()
                            for ((k, v) in e) m[k.toString()] = v
                            m["sourceId"] = sourceId
                            items.add(MediaItem.fromJson(m))
                        }
                    }
                }
                out.add(
                    HomeSection(
                        title = title,
                        items = items,
                        lazyFallback = rowId.isEmpty(),
                        more = if (rowId.isEmpty()) {
                            null
                        } else {
                            BrowseMore(
                                sourceId = sourceId,
                                kind = "js_home",
                                categoryId = rowId,
                            )
                        },
                    ),
                )
            }
            return out
        }
    }
}

/**
 * Public manager owning the shared JS runtime pool and registered JS providers/extractors.
 */
class ProviderManager(
    httpClient: OkHttpClient,
    jsPoolSize: Int? = null,
    engineFactory: ((index: Int, onChannel: JsChannelSink) -> JsEngine)? = null,
) : ProviderRuntimeLoader {

    private val host = JsHost(
        httpClient = httpClient,
        poolSize = jsPoolSize,
        engineFactory = engineFactory,
    )

    suspend fun <T> asPassiveSweep(body: suspend () -> T): T = host.asPassiveSweep(body)

    suspend fun debugCall(sourceId: String, method: String, args: List<Any?>): String =
        host.call(sourceId, method, args)

    val installedIds: Set<String>
        get() = host.providers.keys

    val all: List<JsProvider>
        get() = host.providers.values.toList()

    override fun get(sourceId: String): JsProvider? = host.providers[sourceId]

    override suspend fun load(
        sourceId: String,
        jsSource: String,
        originRepoUrl: String,
        displayName: String,
    ) {
        loadProvider(sourceId, jsSource, originRepoUrl, displayName)
    }

    suspend fun loadProvider(
        sourceId: String,
        jsSource: String,
        originRepoUrl: String = "",
        displayName: String = "",
    ): JsProvider {
        host.loadProvider(sourceId, jsSource)
        return JsProvider(
            sourceId = sourceId,
            originRepoUrl = originRepoUrl,
            displayName = displayName,
            host = host,
        ).also { host.providers[sourceId] = it }
    }

    suspend fun loadExtractor(extractorId: String, jsSource: String) {
        host.loadExtractor(extractorId, jsSource)
    }

    fun setSettings(sourceId: String, settings: Map<String, Any?>) {
        host.setSettings(sourceId, settings)
    }

    override fun remove(sourceId: String) {
        host.removeProvider(sourceId)
        host.providers.remove(sourceId)
        host.resetHealth(sourceId)
    }

    suspend fun solveCloudflareForHost(hostName: String, url: String): Boolean =
        host.solveForUi(hostName, url)

    fun disposeAll() {
        host.providers.clear()
        host.dispose()
    }

    companion object {
        /** Runs [body] with every provider call tagged as background priority. */
        suspend fun <T> inBackground(body: suspend () -> T): T = inProviderBackground(body)
    }
}
