/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/lnreader_runtime.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

import android.content.Context
import com.example.core.provider.JsEngineConfig
import com.example.core.provider.JsResult
import com.example.core.provider.JsRuntimeBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** A single HTTP response seen by an LNReader plugin's `fetchApi` / `@libs/fetch`. */
data class LnReaderHttpResponse(
    val status: Int,
    val body: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

/** Optional extension on [JsRuntimeBackend] when the underlying QuickJS JNI pumps microtasks explicitly. */
interface MicrotaskPumpableBackend : JsRuntimeBackend {
    fun executePendingJob() {}
}

/**
 * Isolated, lazily-built QuickJS runtime running CommonJS LNReader novel-source
 * plugins atop the committed `assets/js/lnreader_cheerio.js` and
 * `assets/js/lnreader_harness.js` bundles.
 */
class LnReaderRuntime(
    private val fetch: suspend (url: String, init: Map<String, Any?>) -> LnReaderHttpResponse,
    private val assetLoader: (suspend (assetPath: String) -> String)? = null,
    private val backendFactory: (() -> JsRuntimeBackend)? = null,
) {
    private val buildMutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var rt: JsRuntimeBackend? = null
    private var callSeq = 0

    suspend fun ensureReady() {
        if (rt != null) return
        buildMutex.withLock {
            if (rt != null) return
            build()
        }
    }

    private suspend fun loadAsset(path: String): String {
        assetLoader?.let { return it(path) }
        val custom = assetLoaderHook
        if (custom != null) return custom(path)
        val ctx = appContextProvider?.invoke()
            ?: throw IllegalStateException("LnReaderRuntime.appContextProvider is unset")
        return withContext(Dispatchers.IO) {
            ctx.assets.open(path).bufferedReader().use { it.readText() }
        }
    }

    private suspend fun build() {
        val backend = backendFactory?.invoke()
            ?: customBackendFactory?.invoke()
            ?: JsEngineConfig.backendFactory?.invoke({ _, _ -> }, false)
            ?: throw IllegalStateException("LNReader JS backend is not registered")

        try {
            val cheerio = loadAsset("js/lnreader_cheerio.js")
            val harness = loadAsset("js/lnreader_harness.js")

            val cheerioRes = backend.evaluate(cheerio)
            if (cheerioRes.isError) {
                backend.dispose()
                throw IllegalStateException("lnreader cheerio bundle failed: ${cheerioRes.value}")
            }
            val harnessRes = backend.evaluate(harness)
            if (harnessRes.isError) {
                backend.dispose()
                throw IllegalStateException("lnreader harness failed: ${harnessRes.value}")
            }
            rt = backend
        } catch (e: Throwable) {
            runCatching { backend.dispose() }
            throw e
        }
    }

    suspend fun loadPlugin(pluginId: String, jsSource: String): String {
        ensureReady()
        val backend = rt ?: throw IllegalStateException("lnreader runtime not initialized")
        val r: JsResult = backend.evaluate(
            "__loadPlugin(${JSONObject.quote(pluginId)}, ${JSONObject.quote(jsSource)})",
        )
        if (r.isError) {
            throw IllegalStateException("lnreader loadPlugin($pluginId) failed: ${r.value}")
        }
        return r.value
    }

    fun pluginInfo(pluginId: String): Map<String, Any?> {
        val backend = rt
            ?: throw IllegalStateException("lnreader runtime not ready — call loadPlugin() first")
        val r = backend.evaluate("__pluginInfo(${JSONObject.quote(pluginId)})")
        if (r.isError) {
            throw IllegalStateException("lnreader pluginInfo($pluginId) failed: ${r.value}")
        }
        return jsonObjectToMap(JSONObject(r.value))
    }

    suspend fun call(
        pluginId: String,
        method: String,
        args: List<Any?>,
    ): Any? {
        ensureReady()
        val backend = rt ?: throw IllegalStateException("lnreader runtime unavailable")
        val id = ++callSeq
        val argsJson = JSONArray(args).toString()
        backend.evaluate(
            "globalThis.__calls=globalThis.__calls||{};" +
                "globalThis.__calls[$id]={done:false,result:null};" +
                "__callPlugin(${JSONObject.quote(pluginId)},${JSONObject.quote(method)},${JSONObject.quote(argsJson)}).then(" +
                "function(r){globalThis.__calls[$id]={done:true,result:r};}," +
                "function(e){globalThis.__calls[$id]={done:true,result:JSON.stringify({__error:String((e&&e.message)||e)})};});",
        )

        val deadlineMs = System.currentTimeMillis() + CALL_TIMEOUT_MS
        while (System.currentTimeMillis() < deadlineMs) {
            if (backend is MicrotaskPumpableBackend) {
                backend.executePendingJob()
            }
            val drained = backend.evaluate("__drainOutbox()").value
            val outbox = runCatching { JSONArray(drained) }.getOrNull()
            if (outbox != null) {
                for (i in 0 until outbox.length()) {
                    val map = outbox.optJSONObject(i) ?: continue
                    val reqId = map.opt("id")
                    val url = map.optString("url", "")
                    val initObj = map.optJSONObject("init")
                    val init = if (initObj != null) jsonObjectToMap(initObj) else emptyMap()
                    ioScope.launch {
                        try {
                            val resp = fetch(url, init)
                            val payload = JSONObject().apply {
                                put("status", resp.status)
                                put("body", resp.body)
                                put("url", resp.url)
                                put("headers", JSONObject(resp.headers))
                            }.toString()
                            backend.evaluate(
                                "__resolveFetch(${jsonScalar(reqId)}, ${JSONObject.quote(payload)});",
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            backend.evaluate(
                                "__rejectFetch(${jsonScalar(reqId)}, ${JSONObject.quote(e.toString())});",
                            )
                        }
                    }
                }
            }

            val doneFlag = backend.evaluate(
                "(globalThis.__calls[$id]&&globalThis.__calls[$id].done)?\"1\":\"0\"",
            ).value
            if (doneFlag == "1") {
                val raw = backend.evaluate("globalThis.__calls[$id].result").value
                val decoded = unwrapJson(JSONTokener(raw).nextValue())
                if (decoded is Map<*, *> && decoded["__error"] != null) {
                    throw IllegalStateException(decoded["__error"].toString())
                }
                return decoded
            }
            delay(25L)
        }
        throw IllegalStateException("lnreader call timed out")
    }

    fun unloadPlugin(pluginId: String) {
        val backend = rt ?: return
        backend.evaluate("__unloadPlugin(${JSONObject.quote(pluginId)})")
    }

    fun dispose() {
        rt?.dispose()
        rt = null
    }

    companion object {
        private const val CALL_TIMEOUT_MS = 30_000L

        @Volatile
        var appContextProvider: (() -> Context?)? = null

        @Volatile
        var assetLoaderHook: (suspend (assetPath: String) -> String)? = null

        @Volatile
        var customBackendFactory: (() -> JsRuntimeBackend)? = null

        private fun jsonScalar(v: Any?): String = when (v) {
            null, JSONObject.NULL -> "null"
            is Number, is Boolean -> v.toString()
            else -> JSONObject.quote(v.toString())
        }

        private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = unwrapJson(obj.opt(k))
            }
            return out
        }

        private fun unwrapJson(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(v)
            is JSONArray -> List(v.length()) { idx -> unwrapJson(v.opt(idx)) }
            else -> v
        }
    }
}
