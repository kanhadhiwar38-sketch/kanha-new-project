/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/nuvio/nuvio_runtime.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import android.content.Context
import android.util.Base64
import com.example.core.lnreader.LnReaderRuntime
import com.example.core.lnreader.MicrotaskPumpableBackend
import com.example.core.provider.JsEngineConfig
import com.example.core.provider.JsRuntimeBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Co-operative cancellation token replacing Dio's `CancelToken`. */
class NuvioCancelToken {
    private val cancelled = AtomicBoolean(false)
    private val deferred = CompletableDeferred<Unit>()

    val isCancelled: Boolean
        get() = cancelled.get()

    val whenCancel: CompletableDeferred<Unit>
        get() = deferred

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            deferred.complete(Unit)
        }
    }
}

data class NuvioHttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val bodyBase64: String? = null,
    val followRedirects: Boolean = true,
    val cancelToken: NuvioCancelToken? = null,
)

data class NuvioHttpResponse(
    val status: Int,
    val statusText: String,
    val url: String,
    val body: String,
    val bodyBase64: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

private const val MAX_BYTES = 2 * 1024 * 1024
private const val PUMP_INTERVAL_MS = 25L

/**
 * Isolated QuickJS execution pool running Nuvio JavaScript scraper plugins atop
 * `assets/js/{lnreader_cheerio,nuvio_harness,nuvio_cryptojs}.js`.
 */
class NuvioRuntime(
    private val fetch: suspend (NuvioHttpRequest) -> NuvioHttpResponse,
    maxConcurrent: Int = 4,
    concurrency: (() -> Int)? = null,
    private val scrapeTimeoutMs: Long = 15_000L,
    private val backendFactory: (() -> JsRuntimeBackend)? = null,
    private val assetLoader: (suspend (String) -> String)? = null,
) {
    private val concurrencyProvider: () -> Int = concurrency ?: { maxConcurrent }

    init {
        if (concurrency == null) {
            require(maxConcurrent in 1..10) { "maxConcurrent must be in 1..10" }
        }
    }

    private val slotMutex = Mutex()
    private val active = AtomicInteger(0)
    private val activeTokens = CopyOnWriteArraySet<NuvioCancelToken>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var disposed = false

    suspend fun run(
        code: String,
        scraperUid: String,
        query: NuvioQuery,
        declaredTypes: List<String> = emptyList(),
        settings: Map<String, Any?> = emptyMap(),
        tmdbApiKey: String? = null,
        cancel: NuvioCancelToken? = null,
    ): List<NuvioStream> = runForLinkSheet(
        code = code,
        scraperUid = scraperUid,
        query = query,
        declaredTypes = declaredTypes,
        settings = settings,
        tmdbApiKey = tmdbApiKey,
        cancel = cancel,
    ) ?: emptyList()

    suspend fun runForLinkSheet(
        code: String,
        scraperUid: String,
        query: NuvioQuery,
        declaredTypes: List<String> = emptyList(),
        settings: Map<String, Any?> = emptyMap(),
        tmdbApiKey: String? = null,
        cancel: NuvioCancelToken? = null,
    ): List<NuvioStream>? {
        val type = if (query.mediaType == "tv" &&
            query.season != null &&
            query.episode != null &&
            declaredTypes.any { it.equals("series", ignoreCase = true) }
        ) {
            "series"
        } else {
            query.mediaType
        }
        val args = listOf<Any?>(query.tmdbId, type, query.season, query.episode)
        val result = invoke(code, scraperUid, "getStreams", args, settings, tmdbApiKey, cancel)
            ?: return null
        return parseNuvioStreams(result)
    }

    suspend fun settingsLayout(
        code: String,
        scraperUid: String,
        settings: Map<String, Any?> = emptyMap(),
    ): List<Map<String, Any?>> {
        val result = invoke(
            code = code,
            uid = scraperUid,
            method = "onSettings",
            args = emptyList(),
            settings = settings,
            apiKey = null,
            cancel = null,
        )
        return if (result is List<*>) {
            result.mapNotNull { entry ->
                @Suppress("UNCHECKED_CAST")
                entry as? Map<String, Any?>
            }
        } else {
            emptyList()
        }
    }

    private suspend fun loadAsset(path: String): String {
        assetLoader?.let { return it(path) }
        LnReaderRuntime.assetLoaderHook?.let { return it(path) }
        val ctx = appContextProvider?.invoke() ?: LnReaderRuntime.appContextProvider?.invoke()
            ?: throw IllegalStateException("NuvioRuntime.appContextProvider is unset")
        return withContext(Dispatchers.IO) {
            ctx.assets.open(path).bufferedReader().use { it.readText() }
        }
    }

    private fun createBackend(): JsRuntimeBackend =
        backendFactory?.invoke()
            ?: LnReaderRuntime.customBackendFactory?.invoke()
            ?: JsEngineConfig.backendFactory?.invoke({ _, _ -> }, false)
            ?: throw IllegalStateException("Nuvio JS backend is not registered")

    private suspend fun invoke(
        code: String,
        uid: String,
        method: String,
        args: List<Any?>,
        settings: Map<String, Any?>,
        apiKey: String?,
        cancel: NuvioCancelToken?,
    ): Any? {
        if (disposed || cancel?.isCancelled == true) return null
        val stop = NuvioCancelToken()
        activeTokens.add(stop)
        val forwarder = cancel?.let { token ->
            ioScope.launch {
                token.whenCancel.await()
                stop.cancel()
            }
        }
        try {
            // Bound concurrent scrapes.
            while (!stop.isCancelled && !disposed) {
                val limit = concurrencyProvider().coerceIn(1, 10)
                val acquired = slotMutex.withLock {
                    if (active.get() < limit) {
                        active.incrementAndGet()
                        true
                    } else {
                        false
                    }
                }
                if (acquired) break
                delay(15)
            }
            if (stop.isCancelled || disposed) {
                return null
            }

            return withTimeoutOrNull(scrapeTimeoutMs) {
                try {
                    val cheerio = loadAsset("js/lnreader_cheerio.js")
                    val harness = loadAsset("js/nuvio_harness.js")
                    val cryptoJs = loadAsset("js/nuvio_cryptojs.js")
                    if (stop.isCancelled || disposed) return@withTimeoutOrNull null

                    val uidJson = JSONObject.quote(uid)
                    val settingsJson = JSONObject(settings).toString()
                    val apiKeyLine = if (apiKey != null) {
                        "globalThis.TMDB_API_KEY = ${JSONObject.quote(apiKey)};"
                    } else {
                        ""
                    }
                    val methodJson = JSONObject.quote(method)
                    val argsJson = JSONArray(args).toString()
                    val script = """
                        globalThis.SCRAPER_ID = $uidJson;
                        globalThis.SCRAPER_SETTINGS = $settingsJson;
                        $apiKeyLine
                        __nuvioStart(() => {
                          const module = {exports:{}};
                          const exports = module.exports;
                          (function(module, exports) {$code
                          })(module, exports);
                          const method = $methodJson;
                          const owner = typeof module.exports[method] === 'function' ? module.exports : globalThis;
                          return owner[method]?.(...$argsJson);
                        });
                    """.trimIndent()

                    val entropyBytes = ByteArray(4096).also { SECURE_RANDOM.nextBytes(it) }
                    val entropyB64 = Base64.encodeToString(entropyBytes, Base64.NO_WRAP)
                    val sources = listOf(
                        "globalThis.__nuvioEntropy = ${JSONObject.quote(entropyB64)};",
                        cheerio,
                        harness,
                        cryptoJs,
                        script,
                    )
                    pump(sources, stop)
                } finally {
                    active.decrementAndGet()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        } finally {
            forwarder?.cancel()
            stop.cancel()
            activeTokens.remove(stop)
        }
    }

    private suspend fun pump(
        sources: List<String>,
        stop: NuvioCancelToken,
    ): Any? = withContext(Dispatchers.IO) {
        val runtime = createBackend()
        val replies = ArrayList<Pair<Int, Map<String, Any?>?>>()
        val replyLock = Any()
        var done = false
        try {
            for (js in sources) {
                if (stop.isCancelled || disposed) return@withContext null
                if (runtime.evaluate(js).isError) return@withContext null
            }
            while (!stop.isCancelled && !disposed) {
                val pendingReplies: List<Pair<Int, Map<String, Any?>?>> = synchronized(replyLock) {
                    if (replies.isEmpty()) emptyList()
                    else replies.toList().also { replies.clear() }
                }
                for ((id, body) in pendingReplies) {
                    val payload = if (body == null) "null" else JSONObject(body).toString()
                    runtime.evaluate("__nuvioReply($id,$payload);")
                }
                if (runtime is MicrotaskPumpableBackend) {
                    runtime.executePendingJob()
                }
                val result = runtime.evaluate("__nuvioResult()")
                if (result.isError) return@withContext null
                val rawResult = result.value
                if (rawResult != "pending") {
                    if (rawResult.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return@withContext null
                    val parsed = runCatching { JSONTokener(rawResult).nextValue() }.getOrNull()
                    return@withContext nuvioJsonValueToKotlin(parsed)
                }
                val next = runtime.evaluate("__nuvioPoll()")
                if (next.isError) return@withContext null
                val arr = runCatching { JSONArray(next.value) }.getOrNull() ?: JSONArray()
                for (i in 0 until arr.length()) {
                    if (stop.isCancelled || disposed) return@withContext null
                    val obj = arr.optJSONObject(i) ?: continue
                    val reqId = obj.optInt("id", -1)
                    if (reqId < 0) continue
                    val reqMap = nuvioJsonObjectToMap(obj)
                    ioScope.launch {
                        val response = executeHttp(reqMap, stop)
                        synchronized(replyLock) {
                            if (!done && !stop.isCancelled && !disposed) {
                                replies.add(reqId to response)
                            }
                        }
                    }
                }
                delay(PUMP_INTERVAL_MS)
            }
            null
        } finally {
            done = true
            runCatching { runtime.dispose() }
        }
    }

    private suspend fun executeHttp(
        raw: Map<String, Any?>,
        stop: NuvioCancelToken,
    ): Map<String, Any?>? {
        return try {
            val url = validHttpUrl(raw["url"]) ?: return null
            val headers = sanitizeHeaders(raw["headers"])
            if (headers.keys.none { it.equals("user-agent", ignoreCase = true) }) {
                headers["User-Agent"] = "Mozilla/5.0"
            }
            val cancel = NuvioCancelToken()
            val forwarder = ioScope.launch {
                stop.whenCancel.await()
                cancel.cancel()
            }
            try {
                val response = fetch(
                    NuvioHttpRequest(
                        url = url,
                        method = raw["method"] as? String ?: "GET",
                        headers = headers,
                        body = raw["body"] as? String,
                        bodyBase64 = raw["bodyBase64"] as? String,
                        cancelToken = cancel,
                        followRedirects = raw["followRedirects"] != false,
                    ),
                )
                val encoded = response.bodyBase64
                val tooLarge = if (encoded == null) {
                    response.body.toByteArray(Charsets.UTF_8).size > MAX_BYTES
                } else {
                    encoded.length > ((MAX_BYTES + 2) / 3) * 4
                }
                if (tooLarge) return null

                linkedMapOf<String, Any?>(
                    "status" to response.status,
                    "statusText" to response.statusText,
                    "url" to response.url,
                    "body" to response.body,
                    "headers" to response.headers,
                ).apply {
                    if (encoded != null) put("bodyBase64", encoded)
                }
            } finally {
                forwarder.cancel()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    fun dispose() {
        disposed = true
        for (token in activeTokens) {
            token.cancel()
        }
    }

    companion object {
        @Volatile
        var appContextProvider: (() -> Context?)? = null

        private val SECURE_RANDOM = SecureRandom()
    }
}

private fun cleanString(value: Any?): String? {
    if (value !is String) return null
    val trimmed = value.trim()
    if (trimmed.isEmpty() || "[object" in trimmed) return null
    return trimmed
}

private fun validHttpUrl(value: Any?): String? {
    val url = cleanString(value) ?: return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    return if ((scheme == "http" || scheme == "https") &&
        !uri.host.isNullOrEmpty() &&
        uri.userInfo.isNullOrEmpty()
    ) {
        url
    } else {
        null
    }
}

private fun sanitizeHeaders(value: Any?): MutableMap<String, String> {
    if (value !is Map<*, *>) return LinkedHashMap()
    val out = LinkedHashMap<String, String>()
    for ((k, v) in value) {
        val key = cleanString(k) ?: continue
        val text = cleanString(v) ?: continue
        out[key] = text
    }
    return out
}

fun parseNuvioStreams(decoded: Any?): List<NuvioStream> {
    if (decoded !is List<*>) return emptyList()
    val streams = ArrayList<NuvioStream>()
    for (item in decoded) {
        if (item !is Map<*, *>) continue
        val rawUrl = item["url"]
        val url = validHttpUrl(if (rawUrl is Map<*, *>) rawUrl["url"] else rawUrl) ?: continue
        val headers = sanitizeHeaders(item["headers"]).apply {
            keys.removeAll { it.equals("range", ignoreCase = true) }
        }
        val subsRaw = item["subtitles"] as? List<*>
        val subs = ArrayList<NuvioSubtitle>()
        if (subsRaw != null) {
            for (sub in subsRaw) {
                if (sub !is Map<*, *>) continue
                val subUrl = validHttpUrl(sub["url"]) ?: continue
                subs.add(
                    NuvioSubtitle(
                        url = subUrl,
                        language = cleanString(sub["language"]) ?: "",
                        name = cleanString(sub["name"]),
                    ),
                )
            }
        }
        streams.add(
            NuvioStream(
                url = url,
                title = cleanString(item["title"]) ?: cleanString(item["name"]) ?: "",
                quality = cleanString(item["quality"]),
                size = cleanString(item["size"]),
                language = cleanString(item["language"]),
                provider = cleanString(item["provider"]),
                headers = headers.ifEmpty { null },
                subtitles = subs.toList(),
            ),
        )
    }
    return streams
}

internal fun nuvioJsonObjectToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        out[k] = nuvioJsonValueToKotlin(obj.opt(k))
    }
    return out
}

internal fun nuvioJsonValueToKotlin(value: Any?): Any? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> nuvioJsonObjectToMap(value)
    is JSONArray -> {
        val out = ArrayList<Any?>(value.length())
        for (i in 0 until value.length()) {
            out.add(nuvioJsonValueToKotlin(value.opt(i)))
        }
        out
    }
    else -> value
}
