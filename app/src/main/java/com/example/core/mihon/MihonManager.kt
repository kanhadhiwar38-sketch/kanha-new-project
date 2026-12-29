/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import com.example.core.provider.RegistryProfileSourcesBridge
import com.example.core.repository.MihonManagerBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Holds all registered Mihon manga source providers (`mihon:*`) and tracks
 * available extension updates with a 30-minute TTL debounce.
 */
class MihonManager(
    private val profiles: RegistryProfileSourcesBridge? = null,
    private val service: MihonExtensionService = MihonExtensionService(),
    private val showSnack: ((String) -> Unit)? = MihonExtensionService.globalSnackHook,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : MihonManagerBridge {

    private val lock = Any()
    private val sources = LinkedHashMap<String, MihonProvider>()
    private val updates = ConcurrentHashMap<String, List<MihonUpdate>>()
    private var lastUpdateCheckMs: Long? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    var checkerOverride: (suspend (url: String, codes: Map<String, Int>) -> List<MihonUpdate>)? =
        null

    fun notifyListeners() {
        _revision.value += 1
    }

    fun owns(pkg: String): Boolean =
        profiles?.isVisible(NS_MIHON, pkg) ?: true

    suspend fun releaseExtension(pkg: String): Boolean {
        val p = profiles ?: return true
        if (p.isLocked) {
            showSnack?.invoke("This profile uses the main profile's sources.")
            return false
        }
        val last = p.removeOwner(NS_MIHON, pkg)
        if (!last) {
            showSnack?.invoke("Removed from this profile")
            notifyListeners()
        }
        return last
    }

    val installedCodes: Map<String, Int>
        get() = synchronized(lock) {
            val out = LinkedHashMap<String, Int>()
            for (s in sources.values) {
                out.putIfAbsent(s.pkg, s.versionCode)
            }
            out
        }

    suspend fun checkRepoUpdates(url: String): List<MihonUpdate> {
        val checker = checkerOverride
            ?: { u, codes -> service.checkRepoForUpdates(u, codes) }
        return try {
            val list = checker(url, installedCodes)
            if (list.isEmpty()) updates.remove(url) else updates[url] = list
            notifyListeners()
            list
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun updatesFor(url: String): List<MihonUpdate> = updates[url] ?: emptyList()

    fun updateFor(pkg: String): MihonUpdate? {
        for (list in updates.values) {
            for (u in list) {
                if (u.pkg == pkg) return u
            }
        }
        return null
    }

    val updateCount: Int
        get() = updates.values.sumOf { it.size }

    suspend fun checkAllUpdates(
        repoUrls: List<String>,
        force: Boolean = false,
    ): Int {
        val now = clockMs()
        val last = lastUpdateCheckMs
        if (!force && last != null && (now - last) < UPDATES_TTL_MS) {
            return updateCount
        }
        lastUpdateCheckMs = now
        for (url in repoUrls) {
            if (url.isNotEmpty()) checkRepoUpdates(url)
        }
        return updateCount
    }

    fun clearUpdatesForPkg(pkg: String) {
        var changed = false
        for (url in updates.keys.toList()) {
            val current = updates[url] ?: continue
            val filtered = current.filter { it.pkg != pkg }
            if (filtered.size != current.size) changed = true
            if (filtered.isEmpty()) updates.remove(url) else updates[url] = filtered
        }
        if (changed) notifyListeners()
    }

    override val all: List<MihonProvider>
        get() = synchronized(lock) { sources.values.filter { owns(it.pkg) } }

    val allInstalled: List<MihonProvider>
        get() = synchronized(lock) { sources.values.toList() }

    override fun get(sourceId: String): MihonProvider? = synchronized(lock) { sources[sourceId] }

    fun register(provider: MihonProvider) {
        synchronized(lock) { sources[provider.sourceId] = provider }
        notifyListeners()
    }

    fun registerAll(providers: List<MihonProvider>) {
        if (providers.isEmpty()) return
        synchronized(lock) {
            for (p in providers) sources[p.sourceId] = p
        }
        notifyListeners()
    }

    fun removeWhere(predicate: (MihonProvider) -> Boolean) {
        val removed = synchronized(lock) {
            val toRemove = sources.entries
                .filter { predicate(it.value) }
                .map { it.key }
            for (k in toRemove) sources.remove(k)
            toRemove.isNotEmpty()
        }
        if (removed) notifyListeners()
    }

    companion object {
        const val NS_MIHON = "mihon"
        const val UPDATES_TTL_MS = 30 * 60 * 1000L

        fun idFor(sourceId: Long): String = "mihon:$sourceId"
    }
}
