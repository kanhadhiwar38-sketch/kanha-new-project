/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/provider_manager.dart (AniyomiManager)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridge contract for `AniyomiUpdate` until `lib/core/aniyomi/aniyomi_update.dart` lands.
 */
interface AniyomiUpdateRef {
    val pkg: String
}

/**
 * Bridge contract for `AniyomiProvider` metadata until
 * `lib/core/aniyomi/aniyomi_provider.dart` lands.
 */
interface AniyomiProviderMetaRef : BaseProvider {
    val pkg: String
    val versionCode: Int
}

/**
 * Holds all registered Aniyomi source providers (`ani:*`) and tracks available
 * extension updates with a 30-minute TTL debounce.
 */
class AniyomiManager(
    private val profiles: RegistryProfileSourcesBridge? = null,
    private val showSnack: ((String) -> Unit)? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val providers = LinkedHashMap<String, BaseProvider>()
    private val updates = ConcurrentHashMap<String, List<AniyomiUpdateRef>>()
    private var lastUpdateCheckMs: Long? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Overridable update checker (wired to `AniyomiExtensionService` when migrated). */
    var checkerOverride: (suspend (url: String, codes: Map<String, Int>) -> List<AniyomiUpdateRef>)? = null

    private fun notifyChanged() {
        _revision.value += 1
    }

    /** Whether the active profile owns extension package [pkg]. */
    fun owns(pkg: String): Boolean =
        profiles?.isVisible(NS_ANI, pkg) ?: true

    private fun isOwned(p: BaseProvider): Boolean =
        p !is AniyomiProviderMetaRef || owns(p.pkg)

    /**
     * Removes [pkg] from the active profile's list. Returns `true` when no
     * profile owns it anymore so callers can delete the APK and drop providers.
     */
    suspend fun releaseExtension(pkg: String): Boolean {
        val p = profiles ?: return true
        if (p.isLocked) {
            showSnack?.invoke("This profile uses the main profile's sources.")
            return false
        }
        val last = p.removeOwner(NS_ANI, pkg)
        if (!last) {
            showSnack?.invoke("Removed from this profile")
            notifyChanged()
        }
        return last
    }

    /** Installed extension packages mapped to their `versionCode` (first source wins). */
    val installedCodes: Map<String, Int>
        get() = synchronized(lock) {
            val out = LinkedHashMap<String, Int>()
            for (p in providers.values) {
                if (p is AniyomiProviderMetaRef) {
                    out.putIfAbsent(p.pkg, p.versionCode)
                }
            }
            out
        }

    /** Read-only update check for a single repo; stores & notifies. Never throws. */
    suspend fun checkRepoUpdates(url: String): List<AniyomiUpdateRef> {
        val checker = checkerOverride ?: { u, codes ->
            com.example.core.aniyomi.AniyomiExtensionService().checkRepoForUpdates(u, codes)
        }
        return try {
            val list = checker(url, installedCodes)
            if (list.isEmpty()) updates.remove(url) else updates[url] = list
            notifyChanged()
            list
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun updatesFor(url: String): List<AniyomiUpdateRef> = updates[url] ?: emptyList()

    fun updateFor(pkg: String): AniyomiUpdateRef? {
        for (list in updates.values) {
            for (u in list) {
                if (u.pkg == pkg) return u
            }
        }
        return null
    }

    val updateCount: Int
        get() = updates.values.sumOf { it.size }

    /** Checks every repo URL. TTL-debounced (30 min) unless [force]. Never throws. */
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

    /** Drops [pkg] from all repos' update lists (after a successful update). */
    fun clearUpdatesForPkg(pkg: String) {
        var changed = false
        for (url in updates.keys.toList()) {
            val current = updates[url] ?: continue
            val filtered = current.filter { it.pkg != pkg }
            if (filtered.size != current.size) changed = true
            if (filtered.isEmpty()) updates.remove(url) else updates[url] = filtered
        }
        if (changed) notifyChanged()
    }

    /** Registered Aniyomi providers visible to the active profile. */
    val all: List<BaseProvider>
        get() = synchronized(lock) { providers.values.filter(::isOwned) }

    /** Every registered provider on the device, regardless of profile. */
    val allInstalled: List<BaseProvider>
        get() = synchronized(lock) { providers.values.toList() }

    fun get(sourceId: String): BaseProvider? = synchronized(lock) { providers[sourceId] }

    fun register(provider: BaseProvider) {
        synchronized(lock) { providers[provider.sourceId] = provider }
        notifyChanged()
    }

    fun registerAll(items: List<BaseProvider>) {
        if (items.isEmpty()) return
        synchronized(lock) {
            for (p in items) providers[p.sourceId] = p
        }
        notifyChanged()
    }

    fun removeWhere(predicate: (BaseProvider) -> Boolean) {
        val removed = synchronized(lock) {
            val toRemove = providers.entries
                .filter { predicate(it.value) }
                .map { it.key }
            for (k in toRemove) providers.remove(k)
            toRemove.isNotEmpty()
        }
        if (removed) notifyChanged()
    }

    companion object {
        const val NS_ANI = "ani"
        const val UPDATES_TTL_MS = 30 * 60 * 1000L
    }
}
