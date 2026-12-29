/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cloudstream_provider.dart (CloudStreamManager)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Log
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "CloudStreamManager"
private const val UPDATES_TTL_MS = 30L * 60L * 1000L

/** Plugins for comic sites that declare a video type (Comix says Anime). */
private val COMIC_HOSTS: Set<String> = setOf("comix.to")

private fun isComicSite(mainUrl: String): Boolean {
    val host = try {
        URI(mainUrl).host?.lowercase(Locale.ROOT).orEmpty()
    } catch (_: Throwable) {
        ""
    }
    if (host.isEmpty()) return false
    return COMIC_HOSTS.any { h -> host == h || host.endsWith(".$h") }
}

/**
 * Extended profile bridge for CloudStream managers adding active profile id lookup.
 * Replaced directly when `lib/core/profiles/profile_sources.dart` lands.
 */
interface CsProfileSourcesBridge : RegistryProfileSourcesBridge {
    fun effective(): String = CloudStreamHooks.DEFAULT_PROFILE_ID

    companion object {
        const val NS_CS = "cs"
        const val NS_CS_REPO = "csRepo"
    }
}

/**
 * One installable plugin from a CloudStream repo catalog (metadata only).
 * [id] is the file id (`internalName@version`).
 */
data class CsPluginMeta(
    val internalName: String,
    val name: String,
    val url: String,
    val version: Int,
    val language: String? = null,
    val tvTypes: List<String> = emptyList(),
    val iconUrl: String? = null,
    /** 0 down, 1 ok, 2 slow, 3 beta. */
    val status: Int = 1,
) {
    val id: String
        get() = "$internalName@$version"

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "internalName" to internalName,
        "name" to name,
        "url" to url,
        "version" to version,
        "language" to language,
        "tvTypes" to tvTypes,
        "iconUrl" to iconUrl,
        "status" to status,
    )

    companion object {
        fun fromMap(m: Map<*, *>): CsPluginMeta {
            val rawLang = m["language"] as? String
            val rawIcon = m["iconUrl"] as? String
            val rawTypes = m["tvTypes"]
            return CsPluginMeta(
                internalName = (m["internalName"] ?: "").toString(),
                name = (m["name"] ?: m["internalName"] ?: "").toString(),
                url = (m["url"] ?: "").toString(),
                version = (m["version"] as? Number)?.toInt() ?: 1,
                language = if (!rawLang.isNullOrEmpty()) rawLang else null,
                tvTypes = if (rawTypes is List<*>) rawTypes.map { "$it" } else emptyList(),
                iconUrl = if (!rawIcon.isNullOrEmpty()) rawIcon else null,
                status = (m["status"] as? Number)?.toInt() ?: 1,
            )
        }
    }
}

/** Available update for an installed CloudStream plugin (read-only check result). */
data class CsUpdate(
    val internalName: String,
    val name: String,
    val url: String,
    val installedVersion: Int,
    val onlineVersion: Int,
) {
    companion object {
        fun fromMap(m: Map<*, *>): CsUpdate = CsUpdate(
            internalName = (m["internalName"] ?: "").toString(),
            name = (m["name"] ?: m["internalName"] ?: "").toString(),
            url = (m["url"] ?: "").toString(),
            installedVersion = (m["installedVersion"] as? Number)?.toInt() ?: 0,
            onlineVersion = (m["onlineVersion"] as? Number)?.toInt() ?: 0,
        )
    }
}

/** A persisted CloudStream repo, its catalog, and the loaded sources belonging to it. */
data class CsRepoGroup(
    val url: String,
    val name: String,
    val owner: String,
    val catalog: List<CsPluginMeta>,
    val sources: List<CloudStreamProvider>,
)

/**
 * Owns the set of installed CloudStream sources and the host calls that build them.
 * Persists added repos, disabled source ids, and update-notification preference in
 * [SafeBox] `"cs_repos"`.
 */
class CloudStreamManager(
    private val profiles: CsProfileSourcesBridge? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val providers = LinkedHashMap<String, CloudStreamProvider>()
    private val repos = ArrayList<MutableMap<String, Any?>>()
    private val disabled = LinkedHashSet<String>()
    private val updates = ConcurrentHashMap<String, MutableList<CsUpdate>>()

    @Volatile
    private var lastUpdateCheckMs: Long? = null

    @Volatile
    private var bridgeWired = false

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    private fun notifyChanged() {
        _revision.value += 1
    }

    private fun ownKey(p: CloudStreamProvider): String =
        if (!p.sourcePlugin.isNullOrEmpty()) pluginKey(p.sourcePlugin) else p.sourceId

    private fun isOwned(p: CloudStreamProvider): Boolean =
        profiles == null || profiles.isVisible(CsProfileSourcesBridge.NS_CS, ownKey(p))

    private fun isRepoVisible(url: String): Boolean =
        profiles == null || profiles.isVisible(CsProfileSourcesBridge.NS_CS_REPO, url)

    private fun requireOwnList() {
        if (profiles?.isLocked == true) throw SourcesLockedException()
    }

    /** Total installed plugins (across visible repos) with an available update. */
    val updateCount: Int
        get() = updates.keys
            .filter { isRepoVisible(it) }
            .sumOf { url -> updatesFor(url).size }

    /** Whether any installed plugin has an available update. */
    val hasUpdates: Boolean
        get() = updateCount > 0

    /** Known available updates for [repoUrl] that are still installed for this profile. */
    fun updatesFor(repoUrl: String): List<CsUpdate> {
        val list = updates[repoUrl] ?: return emptyList()
        return list.filter { isPluginInstalled(it.internalName, repoUrl = repoUrl) }
    }

    /** Available update for a specific installed plugin, or `null`. */
    fun updateFor(internalName: String, repoUrl: String): CsUpdate? =
        updates[repoUrl]?.firstOrNull { it.internalName == internalName }

    /** Whether to post a system notification when installed sources have updates. */
    val notifyUpdates: Boolean
        get() = (box?.get(NOTIFY_UPDATES_KEY) as? Boolean) ?: true

    suspend fun setNotifyUpdates(value: Boolean) {
        box?.put(NOTIFY_UPDATES_KEY, value)
        notifyChanged()
    }

    /** All installed CloudStream providers (enabled + disabled). */
    val all: List<CloudStreamProvider>
        get() = synchronized(lock) { providers.values.toList() }

    /** Only owned and enabled providers (for home / active-source pickers). */
    val enabled: List<CloudStreamProvider>
        get() = synchronized(lock) {
            providers.values.filter { isOwned(it) && isEnabled(it.sourceId) }
        }

    /** Provider for a `cs:<name>` source id, or `null` when not installed. */
    fun get(sourceId: String): BaseProvider? = synchronized(lock) { providers[sourceId] }

    /** Whether a repo with this exact [url] has already been added and is visible. */
    fun hasRepo(url: String): Boolean = synchronized(lock) {
        repos.any { (it["url"]?.toString() ?: "") == url && isRepoVisible(url) }
    }

    /**
     * Resolves a provider for [sourceId], falling back to the repo/version-agnostic
     * identity (`internalName` / bare name) when the exact tagged id is missing.
     */
    fun resolveCompatible(sourceId: String): BaseProvider? = synchronized(lock) {
        providers[sourceId]?.let { return@synchronized it }
        val wanted = identityOf(sourceId)
        if (wanted.isEmpty()) return@synchronized null
        var fallback: CloudStreamProvider? = null
        for (p in providers.values) {
            val ids = HashSet<String>()
            ids.add(identityOf(p.sourceId))
            if (!p.sourcePlugin.isNullOrEmpty()) {
                ids.add(p.sourcePlugin.substringBefore('@').lowercase(Locale.ROOT))
            }
            ids.add(p.name.lowercase(Locale.ROOT))
            if (!ids.contains(wanted)) continue
            if (isEnabled(p.sourceId)) return@synchronized p
            if (fallback == null) fallback = p
        }
        fallback
    }

    /** Origin repo display name for an installed CS source, or `null`. */
    fun repoNameForSourceId(sourceId: String): String? {
        for (g in repoGroupsInternal(allProfiles = true)) {
            if (g.name.isEmpty()) continue
            if (g.sources.any { it.sourceId == sourceId }) return g.name
        }
        return null
    }

    /** Whether a source is enabled (not toggled off by the active profile). */
    fun isEnabled(sourceId: String): Boolean {
        val p = profiles
        if (p == null || p.effective() == CloudStreamHooks.DEFAULT_PROFILE_ID) {
            return synchronized(lock) { !disabled.contains(sourceId) }
        }
        return !p.isOff(CsProfileSourcesBridge.NS_CS, sourceId)
    }

    /** Toggle a source on/off (persisted). */
    suspend fun setEnabled(sourceId: String, value: Boolean) {
        val p = profiles
        if (p != null && p.isLocked) return
        if (p != null && p.effective() != CloudStreamHooks.DEFAULT_PROFILE_ID) {
            p.setOff(CsProfileSourcesBridge.NS_CS, sourceId, !value)
            notifyChanged()
            return
        }
        val toPersist = synchronized(lock) {
            if (value) disabled.remove(sourceId) else disabled.add(sourceId)
            disabled.toList()
        }
        box?.put(DISABLED_KEY, toPersist)
        notifyChanged()
    }

    /** Remove a repo, unregister/delete unowned `.cs3` files natively, and rebuild. */
    suspend fun deleteRepo(url: String) {
        requireOwnList()
        var files: List<String>
        synchronized(lock) {
            val repo = repos.firstOrNull { (it["url"]?.toString() ?: "") == url }
            files = (repo?.get("files") as? List<*>)?.map { "$it" } ?: emptyList()
        }
        var dropRecord = true
        val p = profiles
        if (p != null) {
            val deletable = ArrayList<String>()
            for (f in files) {
                if (p.removeOwner(CsProfileSourcesBridge.NS_CS, pluginKey(f))) {
                    deletable.add(f)
                }
            }
            files = deletable
            dropRecord = p.removeOwner(CsProfileSourcesBridge.NS_CS_REPO, url)
        }
        val host = CloudStreamHooks.host
        if (host != null && files.isNotEmpty()) {
            try {
                val raw = host.deleteRepo(files)
                rebuildFrom(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "[cloudstream] deleteRepo failed: ${e.message}")
            }
        }
        if (dropRecord) {
            synchronized(lock) {
                repos.removeAll { (it["url"]?.toString() ?: "") == url }
            }
            persistRepos()
        }
        notifyChanged()
    }

    /** Re-fetches manifest and updates only installed plugins whose version changed. */
    suspend fun updateRepo(url: String): Int {
        val host = CloudStreamHooks.host ?: return 0
        return try {
            val repo = host.updateRepo(url)
            upsertRepo(repo, fallbackUrl = url)
            val sources = repo?.get("sources") as? List<*>
            rebuildFrom(sources)
            updates.remove(url)
            notifyChanged()
            (repo?.get("updated") as? Number)?.toInt() ?: 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] updateRepo failed: ${e.message}")
            throw e
        }
    }

    /** Read-only update check for a single repo. Never throws. */
    suspend fun checkRepoUpdates(url: String): List<CsUpdate> {
        val host = CloudStreamHooks.host ?: return emptyList()
        if (url.isEmpty()) return emptyList()
        return try {
            val res = host.checkRepoUpdates(url)
            val rawOutdated = res?.get("outdated")
            val list = buildList {
                if (rawOutdated is List<*>) {
                    for (m in rawOutdated) {
                        if (m is Map<*, *>) add(CsUpdate.fromMap(m))
                    }
                }
            }
            if (list.isEmpty()) {
                updates.remove(url)
            } else {
                updates[url] = list.toMutableList()
            }
            val plugins = res?.get("plugins")
            val stillExists = synchronized(lock) {
                repos.any { (it["url"]?.toString() ?: "") == url }
            }
            if (plugins is List<*> && plugins.isNotEmpty() && stillExists) {
                upsertRepo(res, fallbackUrl = url)
            }
            notifyChanged()
            list
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] checkRepoUpdates failed: ${e.message}")
            emptyList()
        }
    }

    /** Checks every added repo for updates (debounced to 30m unless [force]). */
    suspend fun checkAllUpdates(force: Boolean = false): Int {
        if (CloudStreamHooks.host == null) return 0
        val now = clockMs()
        val last = lastUpdateCheckMs
        if (!force && last != null && (now - last) < UPDATES_TTL_MS) {
            return updateCount
        }
        lastUpdateCheckMs = now
        val urls = synchronized(lock) {
            repos.mapNotNull { r ->
                val u = r["url"]?.toString().orEmpty()
                u.ifEmpty { null }
            }
        }
        for (url in urls) {
            checkRepoUpdates(url)
        }
        return updateCount
    }

    /** Updates one installed plugin to its newer version (repo-scoped via [repoUrl]). */
    suspend fun updatePlugin(update: CsUpdate, repoUrl: String) {
        val host = CloudStreamHooks.host ?: return
        try {
            val raw = host.updatePlugin(
                url = update.url,
                internalName = update.internalName,
                version = update.onlineVersion,
                repoUrl = repoUrl,
            )
            rebuildFrom(raw)
            val list = updates[repoUrl]
            if (list != null) {
                list.removeAll { it.internalName == update.internalName }
                if (list.isEmpty()) updates.remove(repoUrl)
            }
            notifyChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] updatePlugin failed: ${e.message}")
            throw e
        }
    }

    /** Loaded sources grouped by origin repo for the active profile. */
    val repoGroups: List<CsRepoGroup>
        get() = repoGroupsInternal(allProfiles = false)

    /** Every repo and plugin on the device, whoever owns it (for backup). */
    val repoGroupsAll: List<CsRepoGroup>
        get() = repoGroupsInternal(allProfiles = true)

    private fun repoGroupsInternal(allProfiles: Boolean): List<CsRepoGroup> = synchronized(lock) {
        val groups = ArrayList<CsRepoGroup>()
        val claimed = HashSet<String>()
        for (repo in repos) {
            val repoUrl = (repo["url"] ?: "").toString()
            if (!allProfiles && !isRepoVisible(repoUrl)) continue
            val repoTag = csRepoTag(repoUrl)
            val files = LinkedHashSet<String>()
            val rawFiles = repo["files"]
            if (rawFiles is List<*>) {
                for (f in rawFiles) files.add("$f")
            }
            val catalog = catalogOf(repo)
            val internalNames = HashSet<String>().apply {
                for (p in catalog) add(p.internalName)
                for (f in files) add(f.substringBefore('@'))
            }
            val sources = ArrayList<CloudStreamProvider>()
            for (p in providers.values) {
                val sp = p.sourcePlugin ?: continue
                if (claimed.contains(p.sourceId)) continue
                if (!allProfiles && !isOwned(p)) continue
                val tagged = sp.count { it == '@' } >= 2
                val matches = if (tagged) {
                    sp.endsWith("@$repoTag")
                } else {
                    internalNames.contains(sp.substringBefore('@'))
                }
                if (matches) {
                    sources.add(p)
                    claimed.add(p.sourceId)
                }
            }
            groups.add(
                CsRepoGroup(
                    url = repoUrl,
                    name = (repo["name"] ?: "").toString(),
                    owner = ownerOf(repoUrl),
                    catalog = catalog,
                    sources = sources,
                ),
            )
        }
        val orphans = providers.values.filter { p ->
            !claimed.contains(p.sourceId) && (allProfiles || isOwned(p))
        }
        if (orphans.isNotEmpty()) {
            groups.add(
                CsRepoGroup(
                    url = "",
                    name = "Other",
                    owner = "",
                    catalog = emptyList(),
                    sources = orphans,
                ),
            )
        }
        groups
    }

    private fun catalogOf(repo: Map<String, Any?>): List<CsPluginMeta> {
        val raw = repo["catalog"] as? List<*> ?: return emptyList()
        return buildList {
            for (m in raw) {
                if (m is Map<*, *>) add(CsPluginMeta.fromMap(m))
            }
        }
    }

    /** Whether [internalName] from [repoUrl] is installed. */
    fun isPluginInstalled(
        internalName: String,
        repoUrl: String? = null,
        anyProfile: Boolean = false,
    ): Boolean = matching(internalName, repoUrl).any { anyProfile || isOwned(it) }

    private fun matching(
        internalName: String,
        repoUrl: String?,
    ): List<CloudStreamProvider> {
        val tag = if (!repoUrl.isNullOrEmpty()) csRepoTag(repoUrl) else null
        return synchronized(lock) {
            providers.values.filter { p ->
                val sp = p.sourcePlugin ?: return@filter false
                if (sp.substringBefore('@') != internalName) return@filter false
                if (tag == null) return@filter true
                sp.endsWith("@$tag") || sp.count { it == '@' } == 1
            }
        }
    }

    /** Installs one plugin from a repo catalog (repo-scoped via [repoUrl]). */
    suspend fun installPlugin(plugin: CsPluginMeta, repoUrl: String = "") {
        val host = CloudStreamHooks.host ?: return
        requireOwnList()
        val p = profiles
        if (p != null) {
            val onDevice = matching(plugin.internalName, repoUrl)
            if (onDevice.isNotEmpty() && onDevice.none { isOwned(it) }) {
                for (provider in onDevice) {
                    p.addOwner(
                        CsProfileSourcesBridge.NS_CS,
                        ownKey(provider),
                        alreadyOnDevice = true,
                    )
                }
                notifyChanged()
                return
            }
        }
        try {
            val raw = host.installPlugin(
                url = plugin.url,
                internalName = plugin.internalName,
                version = plugin.version,
                repoUrl = repoUrl,
            )
            rebuildFrom(raw)
            if (p != null) {
                val keys = matching(plugin.internalName, repoUrl).mapTo(LinkedHashSet()) { ownKey(it) }
                for (key in keys) {
                    p.addOwner(CsProfileSourcesBridge.NS_CS, key, alreadyOnDevice = false)
                }
            }
            notifyChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] installPlugin failed: ${e.message}")
            throw e
        }
    }

    /** Uninstalls one plugin and its sources (repo-scoped via [repoUrl]). */
    suspend fun uninstallPlugin(plugin: CsPluginMeta, repoUrl: String = "") {
        val host = CloudStreamHooks.host ?: return
        requireOwnList()
        val p = profiles
        if (p != null) {
            val keys = matching(plugin.internalName, repoUrl)
                .filter { isOwned(it) }
                .mapTo(LinkedHashSet()) { ownKey(it) }
            var lastOwner = keys.isEmpty()
            for (key in keys) {
                if (p.removeOwner(CsProfileSourcesBridge.NS_CS, key)) lastOwner = true
            }
            if (!lastOwner) {
                notifyChanged()
                return
            }
        }
        try {
            val raw = host.uninstallPlugin(
                internalName = plugin.internalName,
                url = plugin.url,
                repoUrl = repoUrl,
            )
            rebuildFrom(raw)
            notifyChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] uninstallPlugin failed: ${e.message}")
            throw e
        }
    }

    /** Lazily fetches a repo's catalog if missing. Best-effort. */
    suspend fun ensureCatalog(url: String) {
        val host = CloudStreamHooks.host ?: return
        if (url.isEmpty()) return
        val needsFetch = synchronized(lock) {
            val repo = repos.firstOrNull { (it["url"]?.toString() ?: "") == url } ?: return
            catalogOf(repo).isEmpty()
        }
        if (!needsFetch) return
        try {
            val info = host.addRepo(url)
            upsertRepo(info, fallbackUrl = url)
            notifyChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] ensureCatalog failed: ${e.message}")
        }
    }

    private fun ownerOf(url: String): String {
        if (url.isEmpty()) return ""
        return try {
            val uri = URI(url)
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            if (host == "raw.githubusercontent.com" ||
                host == "github.com" ||
                host == "www.github.com"
            ) {
                val seg = uri.path?.split('/')?.firstOrNull { it.isNotEmpty() }
                if (!seg.isNullOrEmpty()) return seg
            }
            uri.host.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Adds a CloudStream repo by URL or shortcode, persisting its catalog.
     * Returns the number of installable plugins advertised.
     */
    suspend fun addRepo(rawUrl: String, claim: Boolean = true): Int {
        val host = CloudStreamHooks.host ?: return 0
        if (claim) requireOwnList()
        val url = resolveCsRepoUrl(rawUrl)
        return try {
            val repo = host.addRepo(url)
            val existed = synchronized(lock) { csRepoUrlIsInstalled(repos, url) }
            upsertRepo(repo, fallbackUrl = url)
            if (claim) {
                profiles?.addOwner(
                    CsProfileSourcesBridge.NS_CS_REPO,
                    url,
                    alreadyOnDevice = existed,
                )
            }
            notifyChanged()
            synchronized(lock) {
                val added = repos.firstOrNull { (it["url"]?.toString() ?: "") == url }
                    ?: return@synchronized 0
                catalogOf(added).size
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] addRepo failed: ${e.message}")
            throw e
        }
    }

    private fun upsertRepo(repo: Map<*, *>?, fallbackUrl: String) {
        synchronized(lock) {
            val m = asMap(repo)
            val repoUrl = (m["url"] ?: fallbackUrl).toString()
            val catalog = ArrayList<Map<String, Any?>>()
            val rawPlugins = m["plugins"]
            if (rawPlugins is List<*>) {
                for (p in rawPlugins) {
                    if (p is Map<*, *>) catalog.add(CsPluginMeta.fromMap(p).toJson())
                }
            }
            val files = LinkedHashSet<String>()
            val existing = repos.firstOrNull { (it["url"]?.toString() ?: "") == repoUrl }
            val exFiles = existing?.get("files")
            if (exFiles is List<*>) {
                for (f in exFiles) files.add("$f")
            }
            val repoTag = csRepoTag(repoUrl)
            for (p in catalog) {
                val base = "${p["internalName"]}@${p["version"]}"
                files.add(base)
                files.add("$base@$repoTag")
            }
            val rawFiles = m["files"]
            if (rawFiles is List<*>) {
                for (f in rawFiles) files.add("$f")
            }
            val preservedCatalog: Any? = if (catalog.isNotEmpty()) {
                catalog
            } else {
                existing?.get("catalog") ?: emptyList<Any?>()
            }
            val entry = linkedMapOf<String, Any?>(
                "url" to repoUrl,
                "name" to (m["name"] ?: existing?.get("name") ?: "").toString(),
                "files" to files.toList(),
                "catalog" to preservedCatalog,
            )
            val at = repos.indexOfFirst { (it["url"]?.toString() ?: "") == repoUrl }
            if (at < 0) repos.add(entry) else repos[at] = entry
        }
        persistRepos()
    }

    private fun persistRepos() {
        val snapshot = synchronized(lock) {
            repos.map { LinkedHashMap(it) }
        }
        box?.put(REPOS_KEY, snapshot)
    }

    private fun loadRepos() {
        synchronized(lock) {
            repos.clear()
            disabled.clear()
            val dis = box?.get(DISABLED_KEY)
            if (dis is List<*>) {
                for (d in dis) disabled.add("$d")
            }
            val raw = box?.get(REPOS_KEY)
            if (raw !is List<*>) return
            for (r in raw) {
                if (r !is Map<*, *>) continue
                val m = asMap(r)
                val files = (m["files"] as? List<*>)?.map { "$it" } ?: emptyList()
                val catalog = buildList<Map<String, Any?>> {
                    val rawCat = m["catalog"]
                    if (rawCat is List<*>) {
                        for (c in rawCat) {
                            if (c is Map<*, *>) add(asMap(c))
                        }
                    }
                }
                repos.add(
                    linkedMapOf(
                        "url" to (m["url"] ?: "").toString(),
                        "name" to (m["name"] ?: "").toString(),
                        "files" to files,
                        "catalog" to catalog,
                    ),
                )
            }
        }
    }

    private fun wireRepoAddedBridge() {
        if (bridgeWired) return
        val host = CloudStreamHooks.host ?: return
        bridgeWired = true
        host.setEventCallbacks(
            onRepoAdded = { url ->
                if (url.isNotEmpty()) {
                    try {
                        addRepo(url, claim = false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "[cloudstream] mega-repo addRepo failed: ${e.message}")
                    }
                }
            },
            onCfChallenge = { args -> handleCfChallenge(args) },
        )
    }

    /** Flags a native OkHttp Cloudflare challenge in the shared [CfSolveNeeded] latch. */
    fun handleCfChallenge(args: Map<*, *>) {
        val host = args["host"] as? String
        val url = args["url"] as? String
        val apiKey = args["sourceId"] as? String
        if (host.isNullOrEmpty() || url.isNullOrEmpty()) return
        CfSolveNeeded.needsSolve(
            host = host,
            url = url,
            sourceId = if (apiKey == null) null else sourceIdForHostKey(apiKey),
        )
    }

    private fun sourceIdForHostKey(hostKey: String): String? = synchronized(lock) {
        providers.values.firstOrNull { it.hostKey == hostKey }?.sourceId
    }

    /** Loads persisted repos and installed plugins from the native host. */
    suspend fun loadInstalled() {
        loadRepos()
        val host = CloudStreamHooks.host
        if (host == null) {
            notifyChanged()
            return
        }
        wireRepoAddedBridge()
        try {
            val raw = host.listSources()
            rebuildFrom(raw)
            migrateLegacyRepo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] listSources failed: ${e.message}")
        }
        notifyChanged()
    }

    private fun migrateLegacyRepo() {
        val shouldPersist = synchronized(lock) {
            if (repos.size != 1) return@synchronized false
            val files = repos[0]["files"]
            if (files is List<*> && files.isNotEmpty()) return@synchronized false
            val stamped = providers.values.mapNotNull { it.sourcePlugin }
            if (stamped.isEmpty()) return@synchronized false
            repos[0]["files"] = stamped
            true
        }
        if (shouldPersist) persistRepos()
    }

    /** Exposed for unit tests to rebuild the provider map without a native host. */
    fun rebuildFromForTest(raw: List<*>?) = rebuildFrom(raw)

    private fun rebuildFrom(raw: List<*>?) {
        val isTv = CloudStreamHooks.isTvProvider()
        synchronized(lock) {
            providers.clear()
            val allRaw = buildList<Map<String, Any?>> {
                if (raw != null) {
                    for (e in raw) {
                        if (e is Map<*, *>) add(asMap(e))
                    }
                }
            }

            // Collapse stale version duplicates per (internalName, resolvedRepo, name).
            val byIdentity = LinkedHashMap<String, Map<String, Any?>>()
            val entries = ArrayList<Map<String, Any?>>()
            for (m in allRaw) {
                val sp = (m["sourcePlugin"] as? String).orEmpty()
                if (sp.isEmpty()) {
                    entries.add(m)
                    continue
                }
                val parts = sp.split('@')
                val internal = if (parts.isNotEmpty()) parts[0] else sp
                val ver = if (parts.size > 1) parts[1].toIntOrNull() ?: 0 else 0
                val tag = if (parts.size > 2) parts.subList(2, parts.size).joinToString("@") else ""
                val repo = repoLabelForLocked(sp) ?: tag
                val name = (m["name"] as? String).orEmpty()
                val key = "$internal|$repo|$name"
                val existing = byIdentity[key]
                if (existing == null) {
                    byIdentity[key] = m
                } else {
                    val eParts = ((existing["sourcePlugin"] as? String).orEmpty()).split('@')
                    val eVer = if (eParts.size > 1) eParts[1].toIntOrNull() ?: 0 else 0
                    if (ver > eVer) byIdentity[key] = m
                }
            }
            entries.addAll(byIdentity.values)

            val nameCounts = HashMap<String, Int>()
            for (m in entries) {
                val n = (m["name"] ?: "").toString()
                if (n.isNotEmpty()) nameCounts[n] = (nameCounts[n] ?: 0) + 1
            }

            for (m in entries) {
                val name = (m["name"] ?: "").toString()
                if (name.isEmpty()) continue
                val mainUrl = (m["mainUrl"] ?: "").toString()
                if (isTv && isComicSite(mainUrl)) continue
                val types = (m["types"] as? List<*>)?.map { "$it" } ?: emptyList()
                val sourcePlugin = m["sourcePlugin"] as? String
                val dup = (nameCounts[name] ?: 0) > 1 && !sourcePlugin.isNullOrEmpty()
                val provider = CloudStreamProvider(
                    name = name,
                    lang = (m["lang"] ?: "").toString(),
                    types = types,
                    sourcePlugin = sourcePlugin,
                    disambiguate = dup,
                    repoLabel = if (dup) repoLabelForLocked(sourcePlugin) else null,
                    mainUrl = mainUrl,
                )
                providers[provider.sourceId] = provider
            }
        }
    }

    private fun repoLabelForLocked(sourcePlugin: String?): String? {
        if (sourcePlugin.isNullOrEmpty()) return null
        if (sourcePlugin.count { it == '@' } >= 2) {
            val tag = sourcePlugin.substringAfterLast('@')
            for (r in repos) {
                if (csRepoTag((r["url"] ?: "").toString()) == tag) {
                    val nm = (r["name"] ?: "").toString()
                    if (nm.isNotEmpty()) return nm
                }
            }
            return null
        }
        for (r in repos) {
            val files = r["files"]
            if (files is List<*> && files.any { "$it" == sourcePlugin }) {
                val nm = (r["name"] ?: "").toString()
                if (nm.isNotEmpty()) return nm
            }
        }
        return null
    }

    companion object {
        const val BOX_NAME = "cs_repos"
        private const val REPOS_KEY = "repos"
        private const val DISABLED_KEY = "disabled"
        private const val NOTIFY_UPDATES_KEY = "notifyUpdates"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        /** Version-agnostic key: `internalName@repoTag` (or bare name for legacy files). */
        fun pluginKey(sourcePlugin: String): String {
            val parts = sourcePlugin.split('@')
            val tag = if (parts.size > 2) parts.subList(2, parts.size).joinToString("@") else ""
            return if (tag.isEmpty()) parts[0] else "${parts[0]}@$tag"
        }

        private fun identityOf(sourceId: String): String {
            val body = if (sourceId.startsWith("cs:")) sourceId.substring(3) else sourceId
            val at = body.indexOf('@')
            return (if (at >= 0) body.substring(0, at) else body).lowercase(Locale.ROOT)
        }
    }
}
