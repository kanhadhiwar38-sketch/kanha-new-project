/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/js_engine.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Log
import com.example.core.error.JsRuntimeException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "JsEngine"

/** The four channels the JS bootstrap talks back on. */
val K_JS_CHANNELS: List<String> = listOf("fetch", "console", "crypto", "timer")

/** Maximum engines the provider host runs side by side. */
const val K_JS_POOL_SIZE: Int = 3

/**
 * Engines for a device: never more than RAM, CPU cores, or device class can carry.
 * Unknown RAM takes the middle value (2), not the maximum.
 */
fun jsPoolSizeFor(
    memTotalKb: Int?,
    cores: Int,
    isTv: Boolean,
): Int {
    val byRam = when {
        memTotalKb == null -> 2
        memTotalKb < 3_200_000 -> 1
        memTotalKb < 4_500_000 -> 2
        else -> K_JS_POOL_SIZE
    }
    val byCores = when {
        cores < 4 -> 1
        cores < 6 -> 2
        else -> K_JS_POOL_SIZE
    }
    val byDevice = if (isTv) 2 else K_JS_POOL_SIZE
    return minOf(byRam, byCores, byDevice)
}

/** Reads total kernel RAM in KiB from `/proc/meminfo` (Android/Linux). */
private fun readProcMemTotalKb(): Int? = try {
    File("/proc/meminfo").useLines { lines ->
        val match = lines.firstOrNull { it.startsWith("MemTotal:") } ?: return null
        Regex("""(\d+)""").find(match)?.groupValues?.get(1)?.toIntOrNull()
    }
} catch (_: Throwable) {
    null
}

/**
 * Pool size for this device, sized by RAM, CPU cores, and TV form factor when
 * running off the UI thread.
 */
fun jsPoolSize(
    isTv: Boolean = false,
    memTotalKbProvider: () -> Int? = ::readProcMemTotalKb,
): Int = if (JsEngineConfig.runsOffUiIsolate) {
    jsPoolSizeFor(
        memTotalKb = memTotalKbProvider(),
        cores = Runtime.getRuntime().availableProcessors(),
        isTv = isTv,
    )
} else {
    1
}

/** One evaluation's outcome, flattened to strings so it can cross thread boundaries. */
data class JsResult(
    val value: String,
    val isError: Boolean = false,
)

/** Receives messages emitted on [K_JS_CHANNELS]. */
typealias JsChannelSink = (channel: String, payload: Any?) -> Unit

/**
 * Native runtime adapter implemented when QuickJS/JS engine JNI lands.
 */
interface JsRuntimeBackend {
    fun registerChannel(channel: String, handler: (raw: Any?) -> Unit)
    fun evaluate(js: String): JsResult
    suspend fun evaluateAsync(js: String, timeoutMs: Long): JsResult
    fun dispose()
}

/**
 * Configuration and factory hooks for [JsEngine].
 */
object JsEngineConfig {
    /** Test override mirroring `JsEngine.debugRunsOffUiIsolateOverride`. */
    var debugRunsOffUiIsolateOverride: Boolean? = null

    /** True when provider JS runs off the UI thread (Android default). */
    val runsOffUiIsolate: Boolean
        get() = debugRunsOffUiIsolateOverride ?: true

    /**
     * Pluggable native JS engine factory (e.g. QuickJS JNI bridge). When unset,
     * [buildBackend] throws a clear [JsRuntimeException] instead of mocking output.
     */
    var backendFactory: ((onChannel: JsChannelSink, polling: Boolean) -> JsRuntimeBackend)? = null

    internal fun buildBackend(onChannel: JsChannelSink, polling: Boolean): JsRuntimeBackend {
        val factory = backendFactory
            ?: throw JsRuntimeException("JS runtime backend is not registered yet")
        return factory(onChannel, polling)
    }

    internal fun bootstrapRuntime(
        onChannel: JsChannelSink,
        polling: Boolean,
    ): JsRuntimeBackend {
        val rt = buildBackend(onChannel, polling)
        for (channel in K_JS_CHANNELS) {
            rt.registerChannel(channel) { raw ->
                onChannel(channel, raw)
            }
        }
        val r = rt.evaluate(K_JS_BOOTSTRAP)
        if (r.isError) {
            rt.dispose()
            throw JsRuntimeException("Bootstrap failed: ${r.value}")
        }
        if (polling) {
            rt.evaluate("globalThis.__usePollingBridge = true;")
        }
        return rt
    }
}

/**
 * Abstraction over a hosted JS runtime (QuickJS worker thread or in-process).
 */
interface JsEngine {
    /** Completes once the bootstrap has evaluated; fails if initialization failed. */
    val ready: Deferred<Unit>

    /** Fire-and-forget eval, strictly ordered with every other submitted message. */
    fun post(js: String)

    /** Eval whose result the caller awaits. */
    suspend fun eval(js: String): JsResult

    /** Async promise-resolving provider call bounded by [timeoutMs]. */
    suspend fun callAsync(js: String, timeoutMs: Long): JsResult

    fun dispose()

    companion object {
        fun create(
            onChannel: JsChannelSink,
            polling: Boolean = false,
            backendFactoryOverride: ((JsChannelSink, Boolean) -> JsRuntimeBackend)? = null,
        ): JsEngine = if (JsEngineConfig.runsOffUiIsolate) {
            WorkerThreadJsEngine(onChannel, polling, backendFactoryOverride)
        } else {
            InProcessJsEngine(onChannel, polling, backendFactoryOverride)
        }
    }
}

/**
 * Single-context runtime executed on the caller thread/context.
 */
class InProcessJsEngine(
    private val onChannel: JsChannelSink,
    polling: Boolean = false,
    backendFactoryOverride: ((JsChannelSink, Boolean) -> JsRuntimeBackend)? = null,
) : JsEngine {

    private val _ready = CompletableDeferred<Unit>()
    override val ready: Deferred<Unit> = _ready

    private var runtime: JsRuntimeBackend? = null
    private var dead: Throwable? = null

    init {
        try {
            val rt = if (backendFactoryOverride != null) {
                backendFactoryOverride(onChannel, polling).also { built ->
                    for (channel in K_JS_CHANNELS) {
                        built.registerChannel(channel) { raw -> onChannel(channel, raw) }
                    }
                    val boot = built.evaluate(K_JS_BOOTSTRAP)
                    if (boot.isError) {
                        built.dispose()
                        throw JsRuntimeException("Bootstrap failed: ${boot.value}")
                    }
                    if (polling) built.evaluate("globalThis.__usePollingBridge = true;")
                }
            } else {
                JsEngineConfig.bootstrapRuntime(onChannel, polling)
            }
            runtime = rt
            _ready.complete(Unit)
        } catch (e: Throwable) {
            dead = e
            _ready.completeExceptionally(e)
        }
    }

    private fun requireEngine(): JsRuntimeBackend =
        runtime ?: throw (dead ?: JsRuntimeException("JS engine unavailable"))

    override fun post(js: String) {
        runtime?.evaluate(js)
    }

    override suspend fun eval(js: String): JsResult = requireEngine().evaluate(js)

    override suspend fun callAsync(js: String, timeoutMs: Long): JsResult =
        withTimeout(timeoutMs) {
            requireEngine().evaluateAsync(js, timeoutMs)
        }

    override fun dispose() {
        runtime?.dispose()
        runtime = null
    }
}

/**
 * Dedicated worker-thread JS engine preserving exact FIFO ordering of `post`,
 * `eval`, and `callAsync` without blocking the UI thread.
 */
class WorkerThreadJsEngine(
    private val onChannel: JsChannelSink,
    polling: Boolean = false,
    private val backendFactoryOverride: ((JsChannelSink, Boolean) -> JsRuntimeBackend)? = null,
) : JsEngine {

    private val _ready = CompletableDeferred<Unit>()
    override val ready: Deferred<Unit> = _ready

    private val disposed = AtomicBoolean(false)
    private val seq = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsResult>>()

    @Volatile
    private var dead: Throwable? = null

    @Volatile
    private var runtime: JsRuntimeBackend? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "zangetsu-js-worker").apply { isDaemon = true }
    }

    init {
        worker.execute {
            try {
                val rt = if (backendFactoryOverride != null) {
                    backendFactoryOverride(onChannel, polling).also { built ->
                        for (channel in K_JS_CHANNELS) {
                            built.registerChannel(channel) { raw ->
                                scope.launch { onChannel(channel, raw) }
                            }
                        }
                        val boot = built.evaluate(K_JS_BOOTSTRAP)
                        if (boot.isError) {
                            built.dispose()
                            throw JsRuntimeException("Bootstrap failed: ${boot.value}")
                        }
                        if (polling) built.evaluate("globalThis.__usePollingBridge = true;")
                    }
                } else {
                    JsEngineConfig.bootstrapRuntime(
                        onChannel = { ch, payload -> scope.launch { onChannel(ch, payload) } },
                        polling = polling,
                    )
                }
                runtime = rt
                _ready.complete(Unit)
            } catch (e: Throwable) {
                failAll(e)
            }
        }
    }

    private fun failAll(error: Throwable) {
        dead = error
        if (!_ready.isCompleted) _ready.completeExceptionally(error)
        for ((id, d) in pending) {
            if (pending.remove(id, d)) {
                d.completeExceptionally(error)
            }
        }
    }

    override fun post(js: String) {
        if (disposed.get() || dead != null) return
        try {
            worker.execute {
                val rt = runtime ?: return@execute
                try {
                    rt.evaluate(js)
                } catch (e: Throwable) {
                    Log.w(TAG, "[js-worker] post failed: ${e.message}")
                }
            }
        } catch (_: Throwable) {
        }
    }

    override suspend fun eval(js: String): JsResult {
        dead?.let { throw it }
        if (disposed.get()) throw JsRuntimeException("JS engine closed")
        val id = seq.incrementAndGet()
        val deferred = CompletableDeferred<JsResult>()
        pending[id] = deferred
        try {
            worker.execute {
                val rt = runtime
                if (rt == null) {
                    val err = dead ?: JsRuntimeException("JS engine unavailable")
                    pending.remove(id)?.completeExceptionally(err)
                    return@execute
                }
                try {
                    val res = rt.evaluate(js)
                    pending.remove(id)?.complete(res)
                } catch (e: Throwable) {
                    pending.remove(id)?.complete(JsResult(e.toString(), isError = true))
                }
            }
        } catch (e: Throwable) {
            pending.remove(id)?.completeExceptionally(e)
        }
        return deferred.await()
    }

    override suspend fun callAsync(js: String, timeoutMs: Long): JsResult {
        dead?.let { throw it }
        if (disposed.get()) throw JsRuntimeException("JS engine closed")
        val id = seq.incrementAndGet()
        val deferred = CompletableDeferred<JsResult>()
        pending[id] = deferred
        scope.launch {
            try {
                val rt = runtime
                if (rt == null) {
                    ready.await()
                }
                val engine = runtime ?: throw (dead ?: JsRuntimeException("JS engine unavailable"))
                val res = withTimeout(timeoutMs) {
                    engine.evaluateAsync(js, timeoutMs)
                }
                pending.remove(id)?.complete(res)
            } catch (e: Throwable) {
                pending.remove(id)?.complete(JsResult(e.toString(), isError = true))
            }
        }
        return deferred.await()
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        val closedError = JsRuntimeException("JS engine closed")
        for ((id, d) in pending) {
            if (pending.remove(id, d)) {
                d.completeExceptionally(closedError)
            }
        }
        try {
            worker.execute {
                try {
                    runtime?.dispose()
                } finally {
                    runtime = null
                }
            }
        } catch (_: Throwable) {
        }
        worker.shutdown()
    }
}
