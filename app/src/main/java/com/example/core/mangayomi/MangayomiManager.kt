/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mangayomi/mangayomi_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mangayomi

import com.example.core.announce.AnnouncementService
import com.example.core.error.CloudflareRequiredException
import com.example.core.models.SourcePref
import com.example.core.provider.CfSolveNeeded
import com.example.core.provider.RegistryProfileSourcesBridge
import com.example.core.provider.SourcesLockedException
import com.example.core.reading.manga_translation.MangaTranslationSecureStorage
import com.example.core.repository.MangayomiManagerBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

private class WorkerEntry(val worker: MangayomiRuntimeWorker) {
    var active: Int = 0
}

/**
 * Manages Mangayomi repositories, installed extensions, per-source encrypted
 * preferences, and an LRU pool of up to 2 idle runtime workers.
 */
class MangayomiManager(
    val service: MangayomiExtensionService,
    private val profiles: RegistryProfileSourcesBridge? = null,
    private val settingsStorage: MangaTranslationSecureStorage? = defaultSettingsStorage,
) : MangayomiManagerBridge {

    private val lock = Any()
    private val installedMap = LinkedHashMap<String, InstalledMangayomiSource>()
    private val catalogues = ConcurrentHashMap<URI, List<MangayomiSource>>()
    private val providers = ConcurrentHashMap<String, MangayomiProvider>()
    private val workers = LinkedHashMap<String, WorkerEntry>()
    private val workerLoads = ConcurrentHashMap<String, CompletableDeferred<MangayomiRuntimeWorker>>()

    private var repoList: List<URI> = emptyList()
    private var initialized = false

    override var revision: Int = 0
        private set

    private val _revisionFlow = MutableStateFlow(0)
    val revisionFlow: StateFlow<Int> = _revisionFlow.asStateFlow()

    fun owns(sourceId: String): Boolean =
        profiles?.isVisible(NS_MG, sourceId) ?: true

    private fun requireOwnList() {
        if (profiles?.isLocked == true) throw SourcesLockedException()
    }

    val installed: List<InstalledMangayomiSource>
        get() = synchronized(lock) {
            installedMap.values.filter { owns(it.source.key) }
        }

    val allInstalled: List<InstalledMangayomiSource>
        get() = synchronized(lock) { installedMap.values.toList() }

    val allRepositories: List<URI>
        get() = synchronized(lock) { repoList.toList() }

    val repositories: List<URI>
        get() = synchronized(lock) {
            repoList.filter { u -> profiles == null || profiles.isVisible(NS_MG_REPO, "$u") }
        }

    val updates: List<MangayomiSource>
        get() = mangayomiOutdatedSources(
            installed = installed,
            catalogue = catalogues.values.flatten(),
        )

    val updateCount: Int
        get() = updates.size

    suspend fun init() {
        if (initialized) return
        val repos = service.repositories()
        val inst = service.installed()
        synchronized(lock) {
            repoList = repos
            for (item in inst) {
                installedMap[item.source.key] = item
            }
            initialized = true
        }
    }

    override fun get(sourceId: String): MangayomiProvider? {
        val item = synchronized(lock) { installedMap[sourceId] } ?: return null
        return providers.getOrPut(sourceId) {
            MangayomiProvider(manager = this, installed = item)
        }
    }

    override val all: List<MangayomiProvider>
        get() = synchronized(lock) {
            installedMap.keys.filter(::owns).toList()
        }.mapNotNull(::get)

    fun sourceFor(sourceId: String): MangayomiSource? =
        synchronized(lock) { installedMap[sourceId]?.source }

    fun catalogueFor(repository: URI): List<MangayomiSource> =
        catalogues[repository]?.toList() ?: emptyList()

    suspend fun addRepository(url: URI): List<MangayomiSource> {
        requireOwnList()
        val existed = synchronized(lock) { repoList.contains(url) }
        val sources = service.addRepository(url)
        val refreshed = service.repositories()
        synchronized(lock) { repoList = refreshed }
        profiles?.addOwner(NS_MG_REPO, "$url", alreadyOnDevice = existed)
        catalogues[url] = sources
        changed()
        return sources
    }

    suspend fun refreshRepository(url: URI): List<MangayomiSource> {
        val sources = service.refreshRepository(url)
        catalogues[url] = sources
        changed()
        return sources
    }

    suspend fun removeRepository(url: URI) {
        requireOwnList()
        if (profiles != null && !profiles.removeOwner(NS_MG_REPO, "$url")) {
            changed()
            return
        }
        service.removeRepository(url)
        val refreshed = service.repositories()
        synchronized(lock) { repoList = refreshed }
        catalogues.remove(url)
        changed()
    }

    suspend fun install(source: MangayomiSource) {
        requireOwnList()
        val onDevice = synchronized(lock) { installedMap.containsKey(source.key) }
        if (profiles != null && onDevice && !owns(source.key)) {
            profiles.addOwner(NS_MG, source.key, alreadyOnDevice = true)
            changed()
            return
        }
        val item = service.install(source)
        dropWorker(source.key)
        synchronized(lock) { installedMap[source.key] = item }
        providers.remove(source.key)
        profiles?.addOwner(NS_MG, source.key, alreadyOnDevice = onDevice)
        changed()
    }

    suspend fun uninstall(sourceId: String) {
        requireOwnList()
        if (profiles != null && !profiles.removeOwner(NS_MG, sourceId)) {
            changed()
            return
        }
        service.uninstall(sourceId)
        dropWorker(sourceId)
        synchronized(lock) { installedMap.remove(sourceId) }
        providers.remove(sourceId)
        runCatching { settingsStorage?.delete("mangayomi:$sourceId") }
        changed()
    }

    private suspend fun savedSettings(sourceId: String): MutableMap<String, Any?> = try {
        val raw = settingsStorage?.read("mangayomi:$sourceId")
        if (raw.isNullOrEmpty()) {
            linkedMapOf()
        } else {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, Any?>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)
                map[k] = if (v === JSONObject.NULL) null else v
            }
            map
        }
    } catch (_: Throwable) {
        linkedMapOf()
    }

    suspend fun sourcePreferences(sourceId: String): List<SourcePref> {
        val raw: List<Any?> = try {
            run(sourceId) { worker -> worker.getSourcePreferences() }
        } catch (e: Throwable) {
            if (!e.toString().contains("not implemented")) throw e
            emptyList()
        }
        val saved = savedSettings(sourceId)
        val out = ArrayList<SourcePref>()
        for (item in raw) {
            if (item !is Map<*, *>) continue
            val key = item["key"] as? String ?: continue
            val merged = LinkedHashMap<Any?, Any?>()
            merged.putAll(item)
            merged["values"] = item["entryValues"] ?: item["values"] ?: emptyList<Any?>()
            merged["value"] = if (saved.containsKey(key)) saved[key] else item["value"]
            out.add(SourcePref.fromMap(merged))
        }
        return out
    }

    suspend fun setSourcePreference(
        sourceId: String,
        key: String,
        value: Any?,
    ): Boolean = try {
        val saved = savedSettings(sourceId)
        saved[key] = value
        settingsStorage?.write("mangayomi:$sourceId", JSONObject(saved as Map<*, *>).toString())
        dropWorker(sourceId)
        true
    } catch (_: Throwable) {
        false
    }

    suspend fun <T> run(
        sourceId: String,
        operation: suspend (MangayomiRuntimeWorker) -> T,
    ): T {
        val entry = workerEntry(sourceId)
        synchronized(lock) { entry.active += 1 }
        return try {
            operation(entry.worker)
        } catch (error: IllegalStateException) {
            val url = mangayomiCloudflareChallengeUrl(error) ?: throw error
            val host = url.toHttpUrlOrNull()?.host
            if (!host.isNullOrEmpty()) {
                CfSolveNeeded.needsSolve(host, url, sourceId = sourceId)
            }
            throw CloudflareRequiredException(url)
        } finally {
            synchronized(lock) { entry.active -= 1 }
            trimWorkers()
        }
    }

    private suspend fun loadWorker(sourceId: String): MangayomiRuntimeWorker {
        val item = synchronized(lock) { installedMap[sourceId] }
            ?: throw IllegalStateException("Mangayomi source is not installed")
        val code = withContext(Dispatchers.IO) { item.codeFile.readText() }
        return service.createWorker(
            source = item.source,
            code = code,
            preferences = savedSettings(sourceId),
        )
    }

    private suspend fun workerEntry(sourceId: String): WorkerEntry {
        synchronized(lock) {
            val existing = workers.remove(sourceId)
            if (existing != null) {
                workers[sourceId] = existing
                return existing
            }
        }
        var owner = false
        val deferred = workerLoads[sourceId] ?: CompletableDeferred<MangayomiRuntimeWorker>().also {
            val prev = workerLoads.putIfAbsent(sourceId, it)
            if (prev == null) owner = true
        }.let { workerLoads[sourceId]!! }

        if (owner) {
            try {
                val w = loadWorker(sourceId)
                deferred.complete(w)
            } catch (e: Throwable) {
                deferred.completeExceptionally(e)
            } finally {
                workerLoads.remove(sourceId, deferred)
            }
        }
        val worker = deferred.await()
        return synchronized(lock) {
            workers.getOrPut(sourceId) { WorkerEntry(worker) }
        }
    }

    private suspend fun trimWorkers() {
        while (true) {
            val toDispose: MangayomiRuntimeWorker? = synchronized(lock) {
                if (workers.size <= 2) return@synchronized null
                val idleKey = workers.entries.firstOrNull { it.value.active == 0 }?.key
                    ?: return@synchronized null
                workers.remove(idleKey)?.worker
            }
            if (toDispose == null) return
            toDispose.dispose()
        }
    }

    private suspend fun dropWorker(sourceId: String) {
        val entry = synchronized(lock) { workers.remove(sourceId) }
        workerLoads.remove(sourceId)
        entry?.worker?.dispose()
    }

    private fun changed() {
        revision += 1
        _revisionFlow.value = revision
    }

    suspend fun dispose() {
        val snapshot = synchronized(lock) {
            workers.values.map { it.worker }.also { workers.clear() }
        }
        for (w in snapshot) {
            runCatching { w.dispose() }
        }
        service.dispose()
    }

    companion object {
        const val NS_MG = "mg"
        const val NS_MG_REPO = "mg_repo"

        @Volatile
        var defaultSettingsStorage: MangaTranslationSecureStorage? = null
    }
}

fun mangayomiCloudflareChallengeUrl(error: Throwable): String? {
    if (error !is IllegalStateException) return null
    val marker = "Cloudflare challenge at "
    val message = error.toString()
    val markerIndex = message.indexOf(marker)
    if (markerIndex < 0) return null
    val url = message.substring(markerIndex + marker.length).trim()
    val uri = url.toHttpUrlOrNull() ?: return null
    return if (uri.host.isEmpty()) null else url
}

fun mangayomiOutdatedSources(
    installed: Iterable<InstalledMangayomiSource>,
    catalogue: Iterable<MangayomiSource>,
): List<MangayomiSource> {
    val byKey = catalogue.associateBy { it.key }
    val out = ArrayList<MangayomiSource>()
    for (item in installed) {
        val candidate = byKey[item.source.key] ?: continue
        if (mangayomiVersionIsNewer(candidate.version, item.source.version)) {
            out.add(candidate)
        }
    }
    return out
}

fun mangayomiVersionIsNewer(available: String, installed: String): Boolean =
    AnnouncementService.compareVersions(available, installed) > 0
