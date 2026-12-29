/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/provider_registry.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Log
import com.example.core.error.ProviderException
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "ProviderRegistry"

/** Separator inside a composite provider key (`"$repoUrl::$sourceId"`). */
const val K_PROVIDER_KEY_SEP = "::"

/** Synthetic origin for built-in / bundled providers not sourced from a repo. */
const val K_BUNDLED_REPO_URL = "bundled://"

private val VERSION_SPLIT_REGEX = Regex("[.+\\-]")

/**
 * True if [candidate] is a newer version than [current] (numeric dot/plus/dash
 * semver; non-numeric segments count as `0`).
 */
fun isProviderVersionNewer(candidate: String, current: String): Boolean {
    fun parse(v: String): List<Int> = v.trim()
        .split(VERSION_SPLIT_REGEX)
        .map { it.toIntOrNull() ?: 0 }

    val a = parse(candidate)
    val b = parse(current)
    val n = maxOf(a.size, b.size)
    for (i in 0 until n) {
        val x = if (i < a.size) a[i] else 0
        val y = if (i < b.size) b[i] else 0
        if (x != y) return x > y
    }
    return false
}

/** Raised when a locked child profile attempts to install/modify sources. */
class SourcesLockedException : Exception("Sources are locked for this profile")

/**
 * Bridge for `ProfileSources` until `lib/core/profiles/profile_sources.dart` lands.
 */
interface RegistryProfileSourcesBridge : ProviderRepoProfilesBridge {
    val isLocked: Boolean
    val revision: Int
    fun isOff(namespace: String, id: String): Boolean
    suspend fun setOff(namespace: String, id: String, off: Boolean)
    fun anyOn(namespace: String, id: String): Boolean

    companion object {
        const val NS_JS = "js"
    }
}

/** Minimal metadata exposed by a loaded provider inside [ProviderRuntimeLoader]. */
interface LoadedProviderRef {
    val originRepoUrl: String
}

/**
 * Runtime loader contract satisfied by `ProviderManager` (migrated next).
 */
interface ProviderRuntimeLoader {
    suspend fun load(
        sourceId: String,
        jsSource: String,
        originRepoUrl: String = "",
        displayName: String = "",
    )

    fun remove(sourceId: String)

    fun get(sourceId: String): LoadedProviderRef?
}

/** Result of [ProviderRegistry.manifestMapsOf]. */
data class ProviderManifestMaps(
    val types: Map<String, String>,
    val logos: Map<String, String>,
)

data class ProviderRegistryEvent(
    val key: String,
    val deleted: Boolean,
)

/** One installed provider record keyed by `providerKey(originRepoUrl, name)`. */
data class ProviderRegistryEntry(
    val name: String,
    val url: String,
    val version: String = "1.0.0",
    val enabled: Boolean = true,
    val originRepoUrl: String = "",
    val displayName: String = "",
    val logoUrl: String = "",
) {
    val isBundled: Boolean
        get() = url.startsWith(K_BUNDLED_REPO_URL)

    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "name" to name,
        "url" to url,
        "version" to version,
        "enabled" to enabled,
    ).apply {
        if (originRepoUrl.isNotEmpty()) put("originRepoUrl", originRepoUrl)
        if (displayName.isNotEmpty()) put("displayName", displayName)
        if (logoUrl.isNotEmpty()) put("logoUrl", logoUrl)
    }

    companion object {
        fun fromJson(j: Map<*, *>): ProviderRegistryEntry = ProviderRegistryEntry(
            name = j["name"] as String,
            url = j["url"] as String,
            version = (j["version"] as? String) ?: "1.0.0",
            enabled = (j["enabled"] as? Boolean) ?: true,
            originRepoUrl = (j["originRepoUrl"] as? String) ?: "",
            displayName = (j["displayName"] as? String) ?: "",
            logoUrl = (j["logoUrl"] as? String) ?: "",
        )
    }
}

/**
 * Composite-key registry of every installed JS provider. Tracks each
 * `(repoUrl, sourceId)` pair in [SafeBox] and mirrors enabled entries into the
 * JS runtime via [ProviderRuntimeLoader].
 */
class ProviderRegistry(
    private val downloader: ProviderJsFetcher,
    private val manager: ProviderRuntimeLoader,
    private val repos: ProviderReposRegistry? = null,
    private val profiles: RegistryProfileSourcesBridge? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val bundledJs = HashMap<String, String>()
    private val loading = HashMap<String, Deferred<Boolean>>()
    private val entryLoads = HashMap<String, Deferred<Unit>>()
    private val localRevision = AtomicInteger(0)
    private val events = MutableSharedFlow<ProviderRegistryEvent>(extraBufferCapacity = 64)

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    /** Bumped on every mutation (plus profile revision) so callers invalidate caches cheaply. */
    val revision: Int
        get() = localRevision.get() + (profiles?.revision ?: 0)

    private fun putEntry(key: String, value: Map<String, Any?>) {
        box.put(key, value)
        localRevision.incrementAndGet()
        events.tryEmit(ProviderRegistryEvent(key = key, deleted = false))
    }

    private fun deleteEntry(key: String) {
        box.delete(key)
        localRevision.incrementAndGet()
        events.tryEmit(ProviderRegistryEvent(key = key, deleted = true))
    }

    /** Installed entries visible to the active profile, sorted by composite key. */
    fun getAll(): List<ProviderRegistryEntry> {
        val p = profiles ?: return getAllInstalled()
        return getAllInstalled()
            .filter { p.isVisible(RegistryProfileSourcesBridge.NS_JS, providerKey(it.originRepoUrl, it.name)) }
            .map { e ->
                val key = providerKey(e.originRepoUrl, e.name)
                e.copy(enabled = e.enabled && !p.isOff(RegistryProfileSourcesBridge.NS_JS, key))
            }
    }

    /** Every installed entry on the device, whoever owns it. */
    fun getAllInstalled(): List<ProviderRegistryEntry> {
        val keys = box.keys.sorted()
        val out = ArrayList<ProviderRegistryEntry>(keys.size)
        for (k in keys) {
            val raw = box[k] as? Map<*, *> ?: continue
            try {
                out.add(ProviderRegistryEntry.fromJson(raw))
            } catch (e: Throwable) {
                Log.w(TAG, "[ProviderRegistry] skip corrupt entry $k: ${e.message}")
            }
        }
        return out
    }

    /** Whether [key] is installed on the device at all. */
    fun isInstalledOnDevice(key: String): Boolean = box.containsKey(key)

    /** First installed entry whose `sourceId == sourceId`, or null. */
    fun entryFor(sourceId: String): ProviderRegistryEntry? {
        for (k in box.keys) {
            if (sourceIdOf(k) != sourceId) continue
            val raw = box[k] as? Map<*, *> ?: continue
            return try {
                ProviderRegistryEntry.fromJson(raw)
            } catch (_: Throwable) {
                null
            }
        }
        return null
    }

    /** Source ids advertised as NSFW by any cached repo manifest. */
    fun nsfwSourceIds(): Set<String> {
        val r = repos ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (repo in r.getAllRaw()) {
            for (s in repo.sources) {
                if (s.nsfw) out.add(s.id)
            }
        }
        return out
    }

    /** Manifest content type (`"anime"` / `"movie"`) for [sourceId], or null. */
    fun typeOf(sourceId: String): String? {
        val r = repos ?: return null
        for (repo in r.getAllRaw()) {
            for (s in repo.sources) {
                if (s.id == sourceId) return s.type
            }
        }
        return null
    }

    /** Every cached manifest's `id -> type` map built in a single walk. */
    fun typeMapOf(): Map<String, String> {
        val r = repos ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (repo in r.getAllRaw()) {
            for (s in repo.sources) {
                out.putIfAbsent(s.id, s.type)
            }
        }
        return out
    }

    /** Builds both `types` and resolved `logos` maps in one pass over manifests. */
    fun manifestMapsOf(): ProviderManifestMaps {
        val r = repos ?: return ProviderManifestMaps(emptyMap(), emptyMap())
        val types = LinkedHashMap<String, String>()
        val logos = LinkedHashMap<String, String>()
        for (repo in r.getAllRaw()) {
            for (s in repo.sources) {
                types.putIfAbsent(s.id, s.type)
                val url = ProviderReposRegistry.resolveLogoUrl(repo, s)
                if (!url.isNullOrEmpty()) logos.putIfAbsent(s.id, url)
            }
        }
        return ProviderManifestMaps(types = types, logos = logos)
    }

    fun watch(): SharedFlow<ProviderRegistryEvent> = events.asSharedFlow()

    /**
     * Installs (or refreshes) a bundled provider straight from in-memory [jsSource].
     */
    suspend fun installFromBundled(
        name: String,
        jsSource: String,
        displayName: String = "Bundled",
    ): ProviderRegistryEntry {
        synchronized(lock) { bundledJs[name] = jsSource }
        val key = providerKey(K_BUNDLED_REPO_URL, name)
        val existing = box[key] as? Map<*, *>
        val enabled = if (existing == null) true else ProviderRegistryEntry.fromJson(existing).enabled
        val entry = ProviderRegistryEntry(
            name = name,
            url = "$K_BUNDLED_REPO_URL$name",
            enabled = enabled,
            originRepoUrl = K_BUNDLED_REPO_URL,
            displayName = displayName,
        )
        putEntry(key, entry.toJson())
        if (enabled) {
            manager.load(
                sourceId = name,
                jsSource = jsSource,
                originRepoUrl = K_BUNDLED_REPO_URL,
                displayName = displayName,
            )
        }
        return entry
    }

    /**
     * Installs a repo-hosted provider using composite key `(repoUrl, sourceId)`.
     * Rolls back the previous entry if downloading/loading fails on an update.
     */
    suspend fun install(
        sourceId: String,
        fileUrl: String,
        repoUrl: String = "",
        displayName: String = "",
        version: String = "1.0.0",
        logoUrl: String = "",
        force: Boolean = false,
        claim: Boolean = true,
    ): ProviderRegistryEntry {
        if (claim && profiles?.isLocked == true) {
            throw SourcesLockedException()
        }
        val resolvedRepo = repoUrl.ifEmpty { K_BUNDLED_REPO_URL }
        val installedKey = providerKey(resolvedRepo, sourceId)
        val before = (box[installedKey] as? Map<*, *>)?.let { LinkedHashMap(it) }
        val wasInstalled = before != null
        val enabled = claim || before?.get("enabled") != false
        val entry = ProviderRegistryEntry(
            name = sourceId,
            url = fileUrl,
            version = version,
            enabled = enabled,
            originRepoUrl = resolvedRepo,
            displayName = displayName,
            logoUrl = logoUrl,
        )
        putEntry(installedKey, entry.toJson())
        if (claim) {
            profiles?.addOwner(
                RegistryProfileSourcesBridge.NS_JS,
                installedKey,
                alreadyOnDevice = wasInstalled,
            )
        }
        Log.d(TAG, "[ProviderRegistry] installed $sourceId v$version from $resolvedRepo")
        try {
            loadEntryIntoRuntime(
                entry = entry,
                force = force,
                newerThanMs = if (force && wasInstalled) clockMs() else null,
            )
        } catch (e: Throwable) {
            if (wasInstalled && box.containsKey(installedKey) && before != null) {
                @Suppress("UNCHECKED_CAST")
                putEntry(installedKey, before as Map<String, Any?>)
            }
            throw e
        }
        return entry
    }

    /** Migration: drop every legacy `bundled://` or bare-key entry. */
    suspend fun purgeBundled() {
        val keys = box.keys.filter { k ->
            repoUrlOf(k) == K_BUNDLED_REPO_URL || !k.contains(K_PROVIDER_KEY_SEP)
        }
        for (k in keys) {
            val sourceId = sourceIdOf(k)
            manager.remove(sourceId)
            synchronized(lock) { bundledJs.remove(sourceId) }
            deleteEntry(k)
        }
    }

    /**
     * Removes the entry at composite [key] and drops it from the runtime when
     * no other installed entry shares its `sourceId`.
     */
    suspend fun uninstall(key: String) {
        if (!box.containsKey(key)) return
        val p = profiles
        if (p != null && p.isLocked) return
        if (p != null && !p.removeOwner(RegistryProfileSourcesBridge.NS_JS, key)) {
            syncRuntime(key)
            return
        }
        val sourceId = sourceIdOf(key)
        val remaining = getAllInstalled().filter {
            it.name == sourceId && providerKey(it.originRepoUrl, it.name) != key
        }
        if (remaining.isEmpty()) {
            manager.remove(sourceId)
            synchronized(lock) { bundledJs.remove(sourceId) }
            downloader.remove(sourceId)
        }
        deleteEntry(key)
    }

    /** Flips enabled state for composite [key], syncing the runtime to match. */
    suspend fun setEnabled(key: String, enabled: Boolean) {
        val p = profiles
        if (p != null && p.isLocked) return
        if (p != null) {
            if (!box.containsKey(key)) return
            p.setOff(RegistryProfileSourcesBridge.NS_JS, key, !enabled)
            localRevision.incrementAndGet()
            syncRuntime(key)
            return
        }
        setGlobalEnabled(key, enabled)
    }

    private suspend fun syncRuntime(key: String) {
        val p = profiles ?: return
        setGlobalEnabled(key, p.anyOn(RegistryProfileSourcesBridge.NS_JS, key))
    }

    private suspend fun setGlobalEnabled(key: String, enabled: Boolean) {
        val cur = box[key] as? Map<*, *> ?: return
        val before = ProviderRegistryEntry.fromJson(cur)
        if (before.enabled == enabled) return
        val entry = before.copy(enabled = enabled)
        putEntry(key, entry.toJson())
        if (enabled) {
            loadEntryIntoRuntime(entry)
        } else {
            manager.remove(entry.name)
        }
    }

    /**
     * Loads every enabled installed entry into the runtime (best-effort per entry).
     */
    suspend fun loadAll(
        force: Boolean = false,
        perEntryTimeoutMs: Long? = null,
        preferredSourceId: String? = null,
    ): List<String> {
        val allEntries = getAllInstalled()
        val enabledEntries = allEntries.filter { it.enabled }
        Log.d(TAG, "[ProviderRegistry] loadAll start · ${allEntries.size} total · ${enabledEntries.size} enabled")
        val loaded = ArrayList<String>()
        val skipped = ArrayList<String>()
        val ordered = if (preferredSourceId == null) {
            enabledEntries
        } else {
            enabledEntries.filter { it.name == preferredSourceId } +
                enabledEntries.filter { it.name != preferredSourceId }
        }
        for (entry in ordered) {
            try {
                val alreadyLoaded = preferredSourceId != null &&
                    manager.get(entry.name)?.originRepoUrl == entry.originRepoUrl
                val run: suspend () -> Unit = {
                    when {
                        force -> loadEntryIntoRuntime(entry, force = true)
                        alreadyLoaded -> Unit
                        else -> loadRegisteredEntry(entry)
                    }
                }
                if (perEntryTimeoutMs == null) run() else withTimeout(perEntryTimeoutMs) { run() }
                loaded.add(providerKey(entry.originRepoUrl, entry.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                skipped.add(entry.name)
                Log.w(TAG, "[ProviderRegistry] failed to load ${entry.name}: ${e.message}")
            }
        }
        val skippedInfo = if (skipped.isNotEmpty()) "(${skipped.joinToString(", ")})" else ""
        Log.d(TAG, "[ProviderRegistry] loadAll done · ${loaded.size} loaded · ${skipped.size} skipped $skippedInfo")
        return loaded
    }

    /**
     * Loads [sourceId] on demand (deduped in flight) when installed and enabled.
     */
    suspend fun ensureRuntimeLoaded(
        sourceId: String,
        timeoutMs: Long = 8_000L,
    ): Boolean {
        if (manager.get(sourceId) != null) return true
        val deferred: Deferred<Boolean>
        val owner: Boolean
        synchronized(lock) {
            val existing = loading[sourceId]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                owner = true
                deferred = scope.async { loadIntoRuntime(sourceId, timeoutMs) }
                loading[sourceId] = deferred
            }
        }
        return try {
            deferred.await()
        } finally {
            if (owner) {
                synchronized(lock) {
                    if (loading[sourceId] === deferred) loading.remove(sourceId)
                }
            }
        }
    }

    private suspend fun loadIntoRuntime(sourceId: String, timeoutMs: Long): Boolean {
        val entry = entryFor(sourceId)
        if (entry == null || !entry.enabled) return false
        return try {
            withTimeout(timeoutMs) { loadRegisteredEntry(entry) }
            manager.get(sourceId) != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[ProviderRegistry] ensureRuntimeLoaded failed for $sourceId: ${e.message}")
            false
        }
    }

    private suspend fun loadRegisteredEntry(entry: ProviderRegistryEntry) {
        val key = providerKey(entry.originRepoUrl, entry.name)
        val deferred: Deferred<Unit>
        val owner: Boolean
        synchronized(lock) {
            val existing = entryLoads[key]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                owner = true
                deferred = scope.async {
                    loadEntryIntoRuntime(
                        entry = entry,
                        stillEnabled = {
                            val current = box[key] as? Map<*, *>
                            current != null &&
                                current["enabled"] != false &&
                                current["url"] == entry.url &&
                                ((current["version"] as? String) ?: "1.0.0") == entry.version
                        },
                    )
                }
                entryLoads[key] = deferred
            }
        }
        try {
            deferred.await()
        } finally {
            if (owner) {
                synchronized(lock) {
                    if (entryLoads[key] === deferred) entryLoads.remove(key)
                }
            }
        }
    }

    private suspend fun loadEntryIntoRuntime(
        entry: ProviderRegistryEntry,
        force: Boolean = false,
        stillEnabled: (() -> Boolean)? = null,
        newerThanMs: Long? = null,
    ) {
        if (entry.isBundled) {
            val js = synchronized(lock) { bundledJs[entry.name] }
                ?: throw ProviderException(
                    "Bundled provider ${entry.name} has no cached JS source " +
                        "(seed it via installFromBundled before loadAll)",
                )
            manager.load(
                sourceId = entry.name,
                jsSource = js,
                originRepoUrl = entry.originRepoUrl,
                displayName = entry.displayName,
            )
            return
        }
        val cached = downloader.fetch(name = entry.name, url = entry.url, force = force)
        if (newerThanMs != null && cached.fetchedAtMs < newerThanMs) {
            throw ProviderException("Failed to download ${entry.name}")
        }
        if (stillEnabled?.invoke() == false) {
            throw IllegalStateException("Source changed while loading: ${entry.name}")
        }
        if (!entry.enabled) return
        manager.load(
            sourceId = entry.name,
            jsSource = cached.jsCode,
            originRepoUrl = entry.originRepoUrl,
            displayName = entry.displayName,
        )
        if (stillEnabled != null) {
            val current = box[providerKey(entry.originRepoUrl, entry.name)] as? Map<*, *>
            if ((current == null || current["enabled"] == false) &&
                manager.get(entry.name)?.originRepoUrl == entry.originRepoUrl
            ) {
                manager.remove(entry.name)
                throw IllegalStateException("Source changed while loading: ${entry.name}")
            }
        }
    }

    companion object {
        const val BOX_NAME = "provider_registry"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        /** Composite key shape: `"$repoUrl::$sourceId"`. */
        fun providerKey(repoUrl: String, sourceId: String): String =
            "$repoUrl$K_PROVIDER_KEY_SEP$sourceId"

        /** Returns the `sourceId` portion of [key]. Bare ids return as-is. */
        fun sourceIdOf(key: String): String {
            val i = key.lastIndexOf(K_PROVIDER_KEY_SEP)
            return if (i < 0) key else key.substring(i + K_PROVIDER_KEY_SEP.length)
        }

        /** Returns the `repoUrl` portion of [key]. Bare ids return `""`. */
        fun repoUrlOf(key: String): String {
            val i = key.lastIndexOf(K_PROVIDER_KEY_SEP)
            return if (i < 0) "" else key.substring(0, i)
        }
    }
}
