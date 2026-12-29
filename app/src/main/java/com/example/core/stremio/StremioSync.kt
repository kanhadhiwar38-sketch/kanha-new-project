/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_sync.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

class StremioSync(
    private val manager: StremioManager,
    private val remote: StremioRemote,
    private val secrets: StremioSecretStore = StremioSecureStore(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serialMutex = Mutex()
    private val requestsMutex = Mutex()
    private val requests = HashMap<Int, CompletableDeferred<Unit>>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private var _owner: String? = null
    private var desired: String? = null
    private var base: Map<String, Any?>? = null
    private var initialized = false
    private var applying = false

    @Volatile
    private var disposed = false

    @Volatile
    private var generation = 0

    private var accountsJob: Job? = null
    private var debounceJob: Job? = null
    private var lastSyncMs: Long? = null

    private val _lastError = MutableStateFlow<String?>(null)
    val lastErrorFlow: StateFlow<String?> = _lastError.asStateFlow()

    val owner: String? get() = _owner
    val lastError: String? get() = _lastError.value

    private val managerListener: () -> Unit = { onChanged() }

    init {
        manager.addListener(managerListener)
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        for (listener in listeners) listener()
    }

    fun start(initialOwner: String?, accounts: Flow<String?>) {
        scope.launch { setAccount(initialOwner) }
        accountsJob?.cancel()
        accountsJob = scope.launch {
            accounts.distinctUntilChanged().collect { account ->
                setAccount(account)
            }
        }
    }

    private fun isCurrent(gen: Int): Boolean =
        !disposed && initialized && generation == gen && _owner == desired

    suspend fun setAccount(account: String?) {
        if (initialized && _owner == account && desired == account) {
            refresh()
            return
        }
        desired = account
        val gen = ++generation
        debounceJob?.cancel()
        try {
            serialMutex.withLock {
                if (disposed || gen != generation) return
                if (!initialized) {
                    val rawOwner = secrets.read(OWNER_KEY)
                    val marker = rawOwner?.let { jsonObjectToMap(JSONObject(it)) }
                    _owner = if (marker == null) account else marker["owner"] as? String
                    val cached = readState(_owner)
                    if (marker?.containsKey("switchingTo") == true) {
                        val cachedConfig = asStringMap(cached?.get("configuration"))
                            ?: throw IllegalStateException("Corrupt cached switch state")
                        applying = true
                        try {
                            manager.restoreConfiguration(cachedConfig, merge = false)
                            secrets.write(OWNER_KEY, JSONObject(mapOf("owner" to _owner)).toString())
                        } finally {
                            applying = false
                        }
                    }
                    base = asStringMap(cached?.get("base"))
                    initialized = true
                }

                if (_owner != account) {
                    var cached: LinkedHashMap<String, Any?>? = null
                    applying = true
                    try {
                        manager.transitionConfiguration(
                            prepare = { previous ->
                                persist(previous)
                                cached = readState(account)
                                secrets.write(
                                    OWNER_KEY,
                                    JSONObject(mapOf("owner" to _owner, "switchingTo" to account)).toString(),
                                )
                                val baseCfg = asStringMap(cached?.get("configuration"))
                                    ?: emptyStremioConfiguration()
                                LinkedHashMap(baseCfg).apply {
                                    put("seedDefault", cached == null)
                                }
                            },
                            commit = {
                                secrets.write(OWNER_KEY, JSONObject(mapOf("owner" to account)).toString())
                            },
                            rollback = {
                                secrets.write(OWNER_KEY, JSONObject(mapOf("owner" to _owner)).toString())
                            },
                        )
                    } catch (t: Throwable) {
                        initialized = false
                        throw t
                    } finally {
                        applying = false
                    }
                    _owner = account
                    base = asStringMap(cached?.get("base"))
                } else {
                    secrets.write(OWNER_KEY, JSONObject(mapOf("owner" to account)).toString())
                }
                lastSyncMs = null
                _lastError.value = null
                persist(manager.exportConfiguration())
            }
            if (isCurrent(gen)) refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            failed()
        }
    }

    private suspend fun readState(owner: String?): LinkedHashMap<String, Any?>? {
        val raw = secrets.read(stateKey(owner)) ?: return null
        return jsonObjectToMap(JSONObject(raw))
    }

    private suspend fun persist(configuration: Map<String, Any?>) {
        secrets.write(
            stateKey(_owner),
            JSONObject(mapOf("base" to base, "configuration" to configuration)).toString(),
        )
    }

    private fun onChanged() {
        if (applying || disposed || !initialized) return
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(500)
            refresh()
        }
    }

    suspend fun refresh(maxAgeMs: Long = 0L) {
        if (disposed) return
        if (!initialized || desired != _owner) {
            setAccount(desired)
            return
        }
        val prevSync = lastSyncMs
        if (prevSync != null && clockMs() - prevSync < maxAgeMs) return
        val gen = generation
        val existing: CompletableDeferred<Unit>?
        val created: CompletableDeferred<Unit>?
        requestsMutex.withLock {
            existing = requests[gen]
            if (existing != null) {
                created = null
            } else {
                created = CompletableDeferred()
                requests[gen] = created
            }
        }
        if (existing != null) {
            existing.await()
            return
        }
        try {
            syncInternal(gen)
            created!!.complete(Unit)
        } catch (e: CancellationException) {
            created!!.cancel(e)
            throw e
        } catch (t: Throwable) {
            created!!.completeExceptionally(t)
        } finally {
            requestsMutex.withLock {
                if (requests[gen] === created) requests.remove(gen)
            }
        }
    }

    private suspend fun syncInternal(gen: Int) {
        try {
            val account = _owner
            serialMutex.withLock {
                if (isCurrent(gen)) {
                    persist(manager.exportConfiguration())
                }
            }
            if (!isCurrent(gen) || account == null) return
            var saved = remote.request(account, "configuration", emptyMap())
            for (attempt in 0 until 3) {
                if (!isCurrent(gen)) return
                val remoteCfg = asStringMap(saved["configuration"]) ?: emptyStremioConfiguration()
                val local = manager.exportConfiguration()
                val rev = manager.revision
                if (!isCurrent(gen)) return
                val merged = mergeStremioConfiguration(base, local, remoteCfg)
                if (!stremioConfigurationsEqual(merged, remoteCfg)) {
                    saved = remote.request(
                        account,
                        "configuration",
                        mapOf(
                            "expectedVersion" to saved["version"],
                            "configuration" to merged,
                        ),
                    )
                    if (saved["accepted"] != true) continue
                }
                val accepted = asStringMap(saved["configuration"]) ?: merged
                serialMutex.withLock {
                    if (!isCurrent(gen)) return
                    val comparable = LinkedHashMap(accepted).apply { remove("deleted") }
                    if (manager.revision == rev && !stremioConfigurationsEqual(local, comparable)) {
                        applying = true
                        try {
                            manager.restoreConfiguration(
                                accepted,
                                merge = false,
                                expectedRevision = rev,
                            )
                        } finally {
                            applying = false
                        }
                    } else if (manager.revision != rev) {
                        debounceJob?.cancel()
                        debounceJob = scope.launch {
                            delay(500)
                            refresh()
                        }
                    }
                    base = accepted
                    persist(manager.exportConfiguration())
                    _lastError.value = null
                    lastSyncMs = clockMs()
                    if (!disposed) notifyListeners()
                }
                return
            }
            if (isCurrent(gen)) failed()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            if (isCurrent(gen)) failed()
        }
    }

    private fun failed() {
        if (disposed) return
        _lastError.value = "Addon sync needs a retry. Local addon settings are kept on this device."
        notifyListeners()
    }

    fun dispose() {
        disposed = true
        generation++
        debounceJob?.cancel()
        accountsJob?.cancel()
        manager.removeListener(managerListener)
        scope.cancel()
    }

    companion object {
        private const val OWNER_KEY = "stremio:sync:owner"
        private fun stateKey(owner: String?): String = "stremio:sync:state:${owner ?: "guest"}"

        private fun asStringMap(raw: Any?): LinkedHashMap<String, Any?>? {
            if (raw !is Map<*, *>) return null
            val out = LinkedHashMap<String, Any?>(raw.size)
            for ((k, v) in raw) {
                if (k is String) out[k] = v
            }
            return out
        }
    }
}
