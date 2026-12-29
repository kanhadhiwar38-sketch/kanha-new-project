/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/lnreader_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.provider.RegistryProfileSourcesBridge
import com.example.core.provider.SourcesLockedException
import com.example.core.repository.LnReaderManagerBridge
import com.example.core.repository.LnReaderSourceMeta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns the shared lazily-initialized QuickJS runtime and installed novel
 * plugin metadata. Guarantees zero runtime cost until a novel source is
 * actively queried.
 */
class LnReaderManager(
    val service: LnReaderExtensionService,
    val fetch: suspend (url: String, init: Map<String, Any?>) -> LnReaderHttpResponse,
    private val profiles: RegistryProfileSourcesBridge? = null,
) : LnReaderManagerBridge {

    private var runtime: LnReaderRuntime? = null
    private val loadedPluginIds = HashSet<String>()
    private val providerCache = ConcurrentHashMap<String, LnReaderProvider>()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    val runtimeBuilt: Boolean
        get() = runtime != null

    fun notifyListeners() {
        _revision.value += 1
    }

    fun owns(pluginId: String): Boolean =
        profiles?.isVisible(NS_LNR, pluginId) ?: true

    private fun requireOwnList() {
        if (profiles?.isLocked == true) throw SourcesLockedException()
    }

    fun installedMetas(): List<LnReaderPluginMeta> =
        service.installed().filter { owns(it.id) }

    suspend fun install(meta: LnReaderPluginMeta) {
        requireOwnList()
        val onDevice = metaFor(meta.id) != null
        if (profiles != null && onDevice && !owns(meta.id)) {
            profiles.addOwner(NS_LNR, meta.id, alreadyOnDevice = true)
            notifyListeners()
            return
        }
        service.install(meta)
        forget(meta.id)
        profiles?.addOwner(NS_LNR, meta.id, alreadyOnDevice = onDevice)
        notifyListeners()
    }

    suspend fun init() {
        if (!isBoxOpen(LnReaderExtensionService.BOX_NAME)) {
            openBoxSafely(LnReaderExtensionService.BOX_NAME)
        }
    }

    override val installedSources: List<LnReaderSourceMeta>
        get() = installedMetas().map { LnReaderSourceMeta(id = "lnr:${it.id}", name = it.name) }

    override fun get(sourceId: String): LnReaderProvider? {
        val pluginId = if (sourceId.startsWith("lnr:")) sourceId.substring(4) else sourceId
        val meta = metaFor(pluginId) ?: return null
        return providerCache.getOrPut(pluginId) {
            LnReaderProvider(manager = this, meta = meta)
        }
    }

    fun metaFor(pluginId: String): LnReaderPluginMeta? =
        service.installed().firstOrNull { it.id == pluginId }

    val updateCount: Int = 0

    suspend fun ensureLoaded(pluginId: String) {
        if (pluginId in loadedPluginIds) return
        val js = service.jsFor(pluginId)
            ?: throw IllegalStateException("lnreader plugin \"$pluginId\" is not installed")
        val rt = runtime ?: LnReaderRuntime(fetch = fetch).also { runtime = it }
        rt.loadPlugin(pluginId, js)
        loadedPluginIds.add(pluginId)
    }

    suspend fun callPlugin(
        pluginId: String,
        method: String,
        args: List<Any?>,
    ): Any? {
        ensureLoaded(pluginId)
        return runtime!!.call(pluginId, method, args)
    }

    suspend fun uninstall(pluginId: String) {
        requireOwnList()
        if (profiles != null && !profiles.removeOwner(NS_LNR, pluginId)) {
            notifyListeners()
            return
        }
        service.uninstall(pluginId)
        forget(pluginId)
        notifyListeners()
    }

    private fun forget(pluginId: String) {
        providerCache.remove(pluginId)
        loadedPluginIds.remove(pluginId)
        if (runtimeBuilt) {
            runtime?.unloadPlugin(pluginId)
        }
    }

    fun filtersFor(pluginId: String): Map<String, Any?> {
        val filters = runtime?.pluginInfo(pluginId)?.get("filters") as? Map<*, *> ?: return emptyMap()
        return filters.entries.associate { (k, v) -> k.toString() to v }
    }

    companion object {
        const val NS_LNR = "lnr"
    }
}
