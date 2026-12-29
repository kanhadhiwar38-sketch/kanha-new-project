/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.openBoxSafely
import com.example.core.provider.RegistryProfileSourcesBridge
import com.example.core.provider.SourcesLockedException
import com.example.core.repository.NuvioManagerBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.Objects

typealias NuvioSettingsLayoutLoader = suspend (
    script: String,
    uid: String,
    settings: Map<String, Any?>,
) -> List<Map<String, Any?>>

data class NuvioRepo(
    val manifestUrl: String,
    val name: String,
    val version: String? = null,
    val description: String? = null,
    val lastUpdatedMs: Long,
    val error: String? = null,
) {
    companion object {
        fun fromMap(row: Map<*, *>): NuvioRepo = NuvioRepo(
            manifestUrl = row["url"] as? String ?: "",
            name = row["name"] as? String ?: "",
            version = row["version"] as? String,
            description = row["description"] as? String,
            lastUpdatedMs = (row["lastUpdatedMs"] as? Number)?.toLong() ?: 0L,
            error = row["error"] as? String,
        )
    }
}

data class NuvioScraper(
    val uid: String,
    val repoUrl: String,
    val id: String,
    val name: String,
    val version: String,
    val filename: String,
    val supportedTypes: List<String>,
    val enabled: Boolean,
    val manifestEnabled: Boolean,
    val hasSettings: Boolean,
    val logo: String? = null,
    val description: String? = null,
) {
    companion object {
        fun fromMap(row: Map<*, *>): NuvioScraper {
            val rawTypes = row["supportedTypes"] as? List<*>
            val types = rawTypes?.mapNotNull { it as? String } ?: emptyList()
            val manifestEnabled = row["manifestEnabled"] == true
            val userEnabled = row["userEnabled"] == true
            return NuvioScraper(
                uid = row["uid"] as? String ?: "",
                repoUrl = row["repoUrl"] as? String ?: "",
                id = row["id"] as? String ?: "",
                name = row["name"] as? String ?: "",
                version = row["version"] as? String ?: "",
                filename = row["filename"] as? String ?: "",
                supportedTypes = types,
                enabled = manifestEnabled && userEnabled,
                manifestEnabled = manifestEnabled,
                hasSettings = row["hasSettings"] == true,
                logo = row["logo"] as? String,
                description = row["description"] as? String,
            )
        }
    }
}

class NuvioManager(
    private val http: OkHttpClient,
    private val reposBoxProvider: (() -> SafeBox)? = null,
    private val scrapersBoxProvider: (() -> SafeBox)? = null,
    private val prefsBoxProvider: (() -> SafeBox)? = null,
    private val scripts: NuvioScriptStore = NuvioScriptStore(),
    private val platform: String = "android",
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    val profiles: RegistryProfileSourcesBridge? = null,
    private val effectiveProfileId: () -> String = { K_DEFAULT_PROFILE_ID },
    private val ownersLookup: ((namespace: String, id: String) -> List<String>)? = null,
    private val importOwnersLookup: (suspend (payload: Map<String, Any?>) -> Unit)? = null,
    private val dropKeyLookup: (suspend (namespace: String, id: String) -> Unit)? = null,
) : NuvioManagerBridge {

    private val writeMutex = Mutex()
    private val initMutex = Mutex()

    @Volatile
    private var reposBox: SafeBox? = reposBoxProvider?.invoke()

    @Volatile
    private var scrapersBox: SafeBox? = scrapersBoxProvider?.invoke()

    @Volatile
    private var prefsBox: SafeBox? = prefsBoxProvider?.invoke()

    @Volatile
    private var initialized = false

    private var localRevision = 0

    private val _revisionFlow = MutableStateFlow(0)
    val revisionFlow: StateFlow<Int> = _revisionFlow.asStateFlow()

    suspend fun init() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            if (reposBox == null) {
                reposBox = reposBoxProvider?.invoke() ?: openBoxSafely(BOX_REPOS)
            }
            if (scrapersBox == null) {
                scrapersBox = scrapersBoxProvider?.invoke() ?: openBoxSafely(BOX_SCRAPERS)
            }
            if (prefsBox == null) {
                prefsBox = prefsBoxProvider?.invoke() ?: openBoxSafely(BOX_PREFS)
            }
            initialized = true
        }
    }

    override val revision: Int
        get() = if (profiles == null) {
            localRevision
        } else {
            Objects.hash(localRevision, profiles.revision)
        }

    val globalEnabled: Boolean
        get() = (prefsBox?.get("enabled") as? Boolean) ?: true

    val groupByRepo: Boolean
        get() = (prefsBox?.get("groupByRepo") as? Boolean) ?: false

    val enableInStremioMode: Boolean
        get() = (prefsBox?.get("enableInStremioMode") as? Boolean) ?: false

    val maxConcurrentPlugins: Int
        get() = clampConcurrency(prefsBox?.get("maxConcurrentPlugins"))

    private val allRepos: List<NuvioRepo>
        get() = reposBox?.values
            ?.mapNotNull { (it as? Map<*, *>)?.let(NuvioRepo::fromMap) }
            ?: emptyList()

    private val allScrapers: List<NuvioScraper>
        get() = scrapersBox?.values
            ?.mapNotNull { (it as? Map<*, *>)?.let(NuvioScraper::fromMap) }
            ?: emptyList()

    private fun repoVisible(url: String): Boolean =
        profiles?.isVisible(NS_NUVIO_REPO, nuvioRepoSourceId(url)) ?: true

    val repos: List<NuvioRepo>
        get() = allRepos.filter { repoVisible(it.manifestUrl) }

    val scrapers: List<NuvioScraper>
        get() {
            val scope = profiles ?: return allScrapers
            val rows = scrapersBox?.values?.mapNotNull { it as? Map<*, *> } ?: return emptyList()
            val out = ArrayList<NuvioScraper>(rows.size)
            for (row in rows) {
                val repoUrl = row["repoUrl"] as? String ?: continue
                val uid = row["uid"] as? String ?: continue
                val sourceKey = nuvioScraperSourceId(uid)
                if (!repoVisible(repoUrl) || !scope.isVisible(NS_NUVIO, sourceKey)) continue
                val mutable = LinkedHashMap<Any?, Any?>(row)
                val userEnabled = if (effectiveProfileId() == K_DEFAULT_PROFILE_ID) {
                    row["userEnabled"]
                } else {
                    !scope.isOff(NS_NUVIO, sourceKey)
                }
                mutable["userEnabled"] = userEnabled
                out.add(NuvioScraper.fromMap(mutable))
            }
            return out
        }

    override val hasEnabledScrapers: Boolean
        get() = globalEnabled && scrapers.any { s ->
            s.enabled && (supports(s, "movie") || supports(s, "tv"))
        }

    fun enabledScrapersFor(type: String): List<NuvioScraper> = if (globalEnabled) {
        scrapers.filter { s -> s.enabled && supports(s, type) }
    } else {
        emptyList()
    }

    override fun targetName(sourceId: String): String? {
        if (sourceId == K_NUVIO_SOURCE_ID) return "Nuvio Plugins"
        if (!isNuvioId(sourceId)) return null
        for (repo in repos) {
            if (nuvioRepoSourceId(repo.manifestUrl) == sourceId) return repo.name
        }
        for (scraper in scrapers) {
            if (nuvioScraperSourceId(scraper.uid) == sourceId) return scraper.name
        }
        return null
    }

    override fun hasTarget(sourceId: String): Boolean = if (sourceId == K_NUVIO_SOURCE_ID) {
        hasEnabledScrapers
    } else {
        targetScrapersFor("movie", sourceId).isNotEmpty() ||
            targetScrapersFor("tv", sourceId).isNotEmpty()
    }

    fun targetScrapersFor(type: String, sourceId: String): List<NuvioScraper> {
        if (!isNuvioId(sourceId)) return emptyList()
        val enabled = enabledScrapersFor(type)
        if (sourceId == K_NUVIO_SOURCE_ID) return enabled
        return enabled.filter { scraper ->
            nuvioScraperSourceId(scraper.uid) == sourceId ||
                nuvioRepoSourceId(scraper.repoUrl) == sourceId
        }
    }

    private suspend fun <T> write(action: suspend () -> T): T = writeMutex.withLock {
        init()
        action()
    }

    private fun changed() {
        localRevision += 1
        _revisionFlow.value = revision
    }

    private fun requireOwnList() {
        if (profiles?.isLocked == true) throw SourcesLockedException()
    }

    suspend fun addRepo(rawUrl: String): NuvioRepo = write {
        requireOwnList()
        val url = normalizeNuvioManifestUrl(rawUrl)
        val before = reposBox!!.get(hiveKey(url)) as? Map<*, *>
        if (before != null && repoVisible(url)) {
            throw NuvioManifestException("Repository is already installed.")
        }
        val repo = if (before == null) install(url) else NuvioRepo.fromMap(before)
        val scope = profiles
        if (scope != null) {
            scope.addOwner(NS_NUVIO_REPO, nuvioRepoSourceId(url), alreadyOnDevice = before != null)
            for (scraper in allScrapers.filter { it.repoUrl == url }) {
                scope.addOwner(
                    NS_NUVIO,
                    nuvioScraperSourceId(scraper.uid),
                    alreadyOnDevice = before != null,
                )
            }
            changed()
        }
        repo
    }

    suspend fun refresh(manifestUrl: String) = write {
        refreshInternal(manifestUrl)
    }

    private suspend fun refreshInternal(url: String) {
        val key = hiveKey(url)
        @Suppress("UNCHECKED_CAST")
        val previous = reposBox!!.get(key) as? Map<String, Any?> ?: return
        try {
            install(url)
        } catch (e: NuvioManifestException) {
            val updated = LinkedHashMap(previous).apply { put("error", e.message) }
            reposBox!!.put(key, updated)
            changed()
        }
    }

    suspend fun refreshDue() = write {
        val cutoff = clockMs() - REFRESH_INTERVAL_MS
        for (repo in allRepos) {
            val count = allScrapers.count { it.repoUrl == repo.manifestUrl }
            val stored = reposBox!!.get(hiveKey(repo.manifestUrl)) as? Map<*, *>
            val reported = (stored?.get("scraperCount") as? Number)?.toInt() ?: 0
            if (repo.lastUpdatedMs < cutoff || count < reported) {
                refreshInternal(repo.manifestUrl)
            }
        }
    }

    private suspend fun install(url: String): NuvioRepo {
        val uri = URI.create(url)
        val manifest = NuvioManifest.parse(downloadText(uri))
        val entries = LinkedHashMap<String, NuvioScraperInfo>()
        for (s in manifest.scrapers) {
            if (s.supportsPlatform(platform)) {
                entries[nuvioScraperUid(url, s.id)] = s
            }
        }

        val rows = LinkedHashMap<String, Map<String, Any?>>()
        val failures = ArrayList<String>()
        for ((uid, scraper) in entries) {
            val key = hiveKey(uid)
            val scriptHash: String
            try {
                val scriptUri = uri.resolve(scraper.filename)
                val code = downloadText(scriptUri)
                if (code.trim().isEmpty()) {
                    throw NuvioManifestException("Scraper script is empty.")
                }
                scriptHash = sha256Hex(code)
                scripts.write(uid, code)
            } catch (_: NuvioManifestException) {
                failures.add(scraper.name)
                continue
            } catch (_: IllegalArgumentException) {
                failures.add(scraper.name)
                continue
            }
            val previous = scrapersBox!!.get(key) as? Map<*, *>
            val row = LinkedHashMap<String, Any?>()
            row["uid"] = uid
            row["repoUrl"] = url
            row["id"] = scraper.id
            row["name"] = scraper.name
            row["version"] = scraper.version
            row["filename"] = scraper.filename
            row["description"] = scraper.description
            row["supportedTypes"] = scraper.supportedTypes
            row["manifestEnabled"] = scraper.enabled
            row["userEnabled"] = previous?.get("userEnabled") ?: true
            (previous?.get("fieldTypes") as? Map<*, *>)?.let { row["fieldTypes"] = it }
            row["scriptHash"] = scriptHash
            if (previous?.get("scriptHash") == scriptHash && previous["currentFieldTypes"] is Map<*, *>) {
                row["currentFieldTypes"] = previous["currentFieldTypes"]
            }
            row["hasSettings"] = scraper.hasSettings
            row["logo"] = scraper.logo
            rows[key] = row
        }

        val error = if (failures.isEmpty()) null else "Could not download: ${failures.joinToString(", ")}"
        if (rows.isEmpty()) {
            throw NuvioManifestException(error ?: "No scrapers support this platform.")
        }

        val removed = allScrapers.filter { it.repoUrl == url && !entries.containsKey(it.uid) }
        val repoRow = linkedMapOf<String, Any?>(
            "url" to url,
            "name" to manifest.name,
            "version" to manifest.version,
            "description" to manifest.description,
            "lastUpdatedMs" to clockMs(),
            "scraperCount" to entries.size,
            "error" to error,
        )

        if (profiles != null && reposBox!!.containsKey(hiveKey(url))) {
            val owners = ownersLookup?.invoke(NS_NUVIO_REPO, nuvioRepoSourceId(url))
            if (owners != null && importOwnersLookup != null) {
                val ownedScrapers = LinkedHashMap<String, List<String>>()
                for ((entryKey, value) in rows) {
                    if (!scrapersBox!!.containsKey(entryKey)) {
                        ownedScrapers[nuvioScraperSourceId(value["uid"] as String)] = owners
                    }
                }
                if (ownedScrapers.isNotEmpty()) {
                    importOwnersLookup.invoke(
                        mapOf(
                            "version" to 1,
                            "owners" to mapOf(NS_NUVIO to ownedScrapers),
                        ),
                    )
                }
            }
        }

        scrapersBox!!.putAll(rows)
        reposBox!!.put(hiveKey(url), repoRow)
        deleteScrapers(removed)
        changed()
        return NuvioRepo.fromMap(repoRow)
    }

    private suspend fun downloadText(uri: URI): String = withContext(Dispatchers.IO) {
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") ||
            uri.host.isNullOrEmpty() ||
            !uri.userInfo.isNullOrEmpty()
        ) {
            throw NuvioManifestException("Invalid download URL.")
        }
        try {
            val req = Request.Builder().url(uri.toString()).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw NuvioManifestException("Repository download failed.")
                }
                val stream = resp.body?.byteStream()
                    ?: throw NuvioManifestException("Repository download failed.")
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw NuvioManifestException("Download exceeds 2 MiB.")
                    }
                    out.write(buf, 0, read)
                }
                val bytes = out.toByteArray()
                // Strict UTF-8 check mirroring Dart `utf8.decode(...)` without allowMalformed.
                val decoder = Charsets.UTF_8.newDecoder()
                try {
                    decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                } catch (_: Throwable) {
                    throw NuvioManifestException("Download is not valid UTF-8.")
                }
            }
        } catch (e: NuvioManifestException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            throw NuvioManifestException("Repository download failed.")
        }
    }

    private suspend fun deleteScrapers(removed: List<NuvioScraper>) {
        if (removed.isEmpty()) return
        val uids = removed.map { it.uid }
        scripts.deleteAll(uids)
        scrapersBox?.deleteAll(uids.map { hiveKey(it) })
        prefsBox?.deleteAll(uids.map(::settingsKey))
        if (dropKeyLookup != null) {
            for (uid in uids) {
                dropKeyLookup.invoke(NS_NUVIO, nuvioScraperSourceId(uid))
            }
        }
    }

    suspend fun removeRepo(manifestUrl: String) = write {
        requireOwnList()
        if (!repoVisible(manifestUrl)) return@write
        val installed = allScrapers.filter { it.repoUrl == manifestUrl }
        val scope = profiles
        if (scope != null) {
            for (scraper in installed) {
                val id = nuvioScraperSourceId(scraper.uid)
                if (scope.isVisible(NS_NUVIO, id)) {
                    scope.removeOwner(NS_NUVIO, id)
                }
            }
            if (!scope.removeOwner(NS_NUVIO_REPO, nuvioRepoSourceId(manifestUrl))) {
                changed()
                return@write
            }
        }
        deleteScrapers(installed)
        reposBox?.delete(hiveKey(manifestUrl))
        changed()
    }

    suspend fun setGlobalEnabled(v: Boolean) = write {
        prefsBox?.put("enabled", v)
        changed()
    }

    suspend fun setGroupByRepo(v: Boolean) = write {
        prefsBox?.put("groupByRepo", v)
        changed()
    }

    suspend fun setEnableInStremioMode(v: Boolean) = write {
        prefsBox?.put("enableInStremioMode", v)
        changed()
    }

    suspend fun setMaxConcurrentPlugins(n: Int) = write {
        prefsBox?.put("maxConcurrentPlugins", clampConcurrency(n))
        changed()
    }

    suspend fun setScraperEnabled(uid: String, v: Boolean) = write {
        requireOwnList()
        val scope = profiles
        if (scope != null) {
            if (scrapers.none { it.uid == uid }) return@write
            if (effectiveProfileId() != K_DEFAULT_PROFILE_ID) {
                scope.setOff(NS_NUVIO, nuvioScraperSourceId(uid), !v)
                changed()
                return@write
            }
        }
        val key = hiveKey(uid)
        @Suppress("UNCHECKED_CAST")
        val row = scrapersBox?.get(key) as? Map<String, Any?> ?: return@write
        val updated = LinkedHashMap(row).apply { put("userEnabled", v) }
        scrapersBox?.put(key, updated)
        changed()
    }

    suspend fun scriptOf(uid: String): String? = scripts.read(uid)

    fun settingsOf(uid: String): Map<String, Any?> {
        val values = prefsBox?.get(settingsKey(uid)) as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Any?>(values.size)
        for ((k, v) in values) {
            if (k is String) out[k] = v
        }
        return out
    }

    suspend fun saveSettings(uid: String, values: Map<String, Any?>) = write {
        prefsBox?.put(settingsKey(uid), values)
        changed()
    }

    fun redactTesterText(input: String): String {
        var text = input
        for (scraper in scrapers) {
            val row = scrapersBox?.get(hiveKey(scraper.uid)) as? Map<*, *>
            val fields = row?.get("fieldTypes") as? Map<*, *> ?: continue
            for ((k, v) in settingsOf(scraper.uid)) {
                if (fields[k] == "password" && v is String && v.isNotEmpty()) {
                    text = text.replace(v, "•••")
                }
            }
        }
        return text
    }

    suspend fun recordSettingsLayout(
        uid: String,
        fields: List<Map<String, Any?>>,
    ) = write {
        val key = hiveKey(uid)
        @Suppress("UNCHECKED_CAST")
        val row = scrapersBox?.get(key) as? Map<String, Any?> ?: return@write
        saveSettingsLayout(key, row, fields)
    }

    private fun saveSettingsLayout(
        key: String,
        row: Map<String, Any?>,
        fields: List<Map<String, Any?>>,
    ) {
        val oldTypes = row["fieldTypes"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val currentTypes = LinkedHashMap<String, String>()
        val types = LinkedHashMap<String, String>()
        // A saved password remains private if a plugin changes the field type.
        for ((k, v) in oldTypes) {
            if (k is String && v == "password") types[k] = "password"
        }
        for (field in fields) {
            val id = field["key"] as? String
            val type = field["type"] as? String
            if (id.isNullOrEmpty() || type == null) continue
            currentTypes[id] = type
            if (type == "password" || (type in EXPORTABLE_TYPES && !types.containsKey(id))) {
                types[id] = type
            }
        }
        val updated = LinkedHashMap(row).apply {
            put("fieldTypes", types)
            put("currentFieldTypes", currentTypes)
        }
        scrapersBox?.put(key, updated)
    }

    suspend fun exportPasswordSettings(
        loadLayout: NuvioSettingsLayoutLoader? = null,
    ): Map<String, Any?> {
        val passwords = LinkedHashMap<String, Any?>()
        val rows = scrapersBox?.values?.mapNotNull { it as? Map<*, *> } ?: return passwords
        for (row in rows) {
            val uid = row["uid"] as? String ?: continue
            val values = settingsOf(uid)
            val savedTypes = row["fieldTypes"] as? Map<*, *> ?: continue
            if (values.keys.none { savedTypes[it] == "password" }) continue
            val types = passwordFieldTypes(uid, row, loadLayout)
            val secrets = LinkedHashMap<String, String>()
            for ((k, v) in values) {
                if (types[k] == "password" && v is String) secrets[k] = v
            }
            if (secrets.isNotEmpty()) passwords[uid] = secrets
        }
        return passwords
    }

    suspend fun restorePasswordSettings(
        raw: Map<*, *>,
        loadLayout: NuvioSettingsLayoutLoader? = null,
    ) = write {
        var didChange = false
        for ((uid, values) in raw) {
            if (uid !is String || values !is Map<*, *>) continue
            val key = hiveKey(uid)
            @Suppress("UNCHECKED_CAST")
            val row = scrapersBox?.get(key) as? Map<String, Any?> ?: continue
            val types = passwordFieldTypes(uid, row, loadLayout)
            val valid = LinkedHashMap<String, Any?>()
            for ((k, v) in values) {
                if (k is String && v is String && types[k] == "password") {
                    valid[k] = v
                }
            }
            if (valid.isEmpty()) continue
            saveSettingsLayout(
                key,
                row,
                types.entries.map { (k, v) -> mapOf("key" to k, "type" to v) },
            )
            val merged = LinkedHashMap(settingsOf(uid)).apply { putAll(valid) }
            prefsBox?.put(settingsKey(uid), merged)
            didChange = true
        }
        if (didChange) changed()
    }

    private suspend fun passwordFieldTypes(
        uid: String,
        row: Map<*, *>,
        loadLayout: NuvioSettingsLayoutLoader?,
    ): Map<String, String> {
        val current = row["currentFieldTypes"] as? Map<*, *>
        if (current != null) {
            return current.entries
                .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
                .toMap()
        }
        if (loadLayout == null || row["hasSettings"] != true) return emptyMap()
        val script = scriptOf(uid) ?: return emptyMap()
        val fields = loadLayout(script, uid, settingsOf(uid))
        val out = LinkedHashMap<String, String>()
        for (field in fields) {
            val k = field["key"] as? String
            val t = field["type"] as? String
            if (k != null && t != null) out[k] = t
        }
        return out
    }

    fun exportBackup(): Map<String, Any?> {
        val disabled = ArrayList<String>()
        val settings = LinkedHashMap<String, Map<String, Any?>>()
        val rows = scrapersBox?.values?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        for (row in rows) {
            val uid = row["uid"] as? String ?: continue
            if (row["userEnabled"] == false) disabled.add(uid)
            val types = row["fieldTypes"] as? Map<*, *> ?: continue
            val values = LinkedHashMap<String, Any?>()
            for ((k, v) in settingsOf(uid)) {
                val t = types[k]
                if (t is String && t in EXPORTABLE_TYPES && isPortableValue(v)) {
                    values[k] = v
                }
            }
            if (values.isNotEmpty()) settings[uid] = values
        }
        return linkedMapOf(
            "globalEnabled" to globalEnabled,
            "groupByRepo" to groupByRepo,
            "enableInStremioMode" to enableInStremioMode,
            "maxConcurrentPlugins" to maxConcurrentPlugins,
            "repos" to allRepos.map { mapOf("url" to it.manifestUrl, "name" to it.name) },
            "disabledScrapers" to disabled,
            "settings" to settings,
        )
    }

    suspend fun restoreBackup(raw: Map<*, *>?) {
        if (raw == null) return
        write {
            val reposList = raw["repos"] as? List<*>
            if (reposList != null) {
                for (entry in reposList) {
                    val value = (entry as? Map<*, *>)?.get("url") as? String ?: continue
                    try {
                        val url = normalizeNuvioManifestUrl(value)
                        if (reposBox?.containsKey(hiveKey(url)) != true) {
                            install(url)
                        }
                    } catch (_: NuvioManifestException) {
                        continue
                    }
                }
            }
            var didChange = false
            (raw["globalEnabled"] as? Boolean)?.let {
                prefsBox?.put("enabled", it)
                didChange = true
            }
            (raw["groupByRepo"] as? Boolean)?.let {
                prefsBox?.put("groupByRepo", it)
                didChange = true
            }
            (raw["enableInStremioMode"] as? Boolean)?.let {
                prefsBox?.put("enableInStremioMode", it)
                didChange = true
            }
            (raw["maxConcurrentPlugins"] as? Number)?.let {
                prefsBox?.put("maxConcurrentPlugins", clampConcurrency(it))
                didChange = true
            }
            val disabledList = raw["disabledScrapers"] as? List<*>
            if (disabledList != null) {
                for (uid in disabledList) {
                    if (uid !is String) continue
                    val key = hiveKey(uid)
                    @Suppress("UNCHECKED_CAST")
                    val row = scrapersBox?.get(key) as? Map<String, Any?> ?: continue
                    val updated = LinkedHashMap(row).apply { put("userEnabled", false) }
                    scrapersBox?.put(key, updated)
                    didChange = true
                }
            }
            val settingsMap = raw["settings"] as? Map<*, *>
            if (settingsMap != null) {
                for ((uid, values) in settingsMap) {
                    if (uid !is String || values !is Map<*, *>) continue
                    val row = scrapersBox?.get(hiveKey(uid)) as? Map<*, *> ?: continue
                    val types = row["fieldTypes"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
                    val portable = LinkedHashMap<String, Any?>()
                    for ((k, v) in values) {
                        if (k is String && types[k] != "password" && isPortableValue(v)) {
                            portable[k] = v
                        }
                    }
                    if (portable.isNotEmpty()) {
                        val merged = LinkedHashMap(settingsOf(uid)).apply { putAll(portable) }
                        prefsBox?.put(settingsKey(uid), merged)
                        didChange = true
                    }
                }
            }
            if (didChange) changed()
        }
    }

    companion object {
        const val BOX_REPOS = "nuvio_repos"
        const val BOX_SCRAPERS = "nuvio_scrapers"
        const val BOX_PREFS = "nuvio_prefs"
        const val NS_NUVIO = "nuvio"
        const val NS_NUVIO_REPO = "nuvio_repo"
        const val K_DEFAULT_PROFILE_ID = "default"
        const val MAX_CONCURRENT_PLUGINS_LIMIT = 10
        const val DEFAULT_CONCURRENT_PLUGINS = 3

        private const val REFRESH_INTERVAL_MS = 6L * 3600_000L
        private const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
        private val EXPORTABLE_TYPES = setOf("text", "select", "toggle", "number")

        private fun supports(s: NuvioScraper, type: String): Boolean = NuvioScraperInfo(
            id = s.id,
            name = s.name,
            version = s.version,
            filename = s.filename,
            supportedTypes = s.supportedTypes,
        ).supportsType(type)

        private fun clampConcurrency(raw: Any?): Int {
            val n = (raw as? Number)?.toInt() ?: DEFAULT_CONCURRENT_PLUGINS
            return n.coerceIn(1, MAX_CONCURRENT_PLUGINS_LIMIT)
        }

        private fun settingsKey(uid: String): String = hiveKey("settings:$uid")

        private fun isPortableValue(value: Any?): Boolean =
            value is String ||
                value is Boolean ||
                (value is Number && value.toDouble().isFinite())

        private fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
