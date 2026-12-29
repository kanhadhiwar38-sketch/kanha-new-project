/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/sources_backup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import com.example.core.aniyomi.AniyomiExtensionService
import com.example.core.aniyomi.AniyomiRepo
import com.example.core.aniyomi.AniyomiRepoEntry
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.lnreader.LnReaderExtensionService
import com.example.core.lnreader.LnReaderPluginMeta
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mangayomi.MangayomiSource
import com.example.core.mihon.MihonExtensionService
import com.example.core.mihon.MihonRepo
import com.example.core.nuvio.NuvioManager
import com.example.core.profiles.ProfileSources
import com.example.core.profiles.SOURCES_LOCKED_MESSAGE
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.ProviderRegistry
import com.example.core.provider.ProviderReposRegistry
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

/**
 * Codec that backs up and restores provider repos, installed providers, and
 * per-source settings (`lib/core/backup/sources_backup.dart`).
 */
class SourcesBackup(
    private val repos: ProviderReposRegistry,
    private val registry: ProviderRegistry,
    private val cs: CloudStreamManager? = null,
    private val aniyomi: AniyomiExtensionService? = null,
    private val fetchAniyomiIndex: suspend (String) -> List<AniyomiRepoEntry> = { AniyomiRepo.fetchIndex(it) },
    private val mihon: MihonExtensionService? = null,
    private val fetchMihonIndex: suspend (String) -> List<AniyomiRepoEntry> = { MihonRepo.fetchIndex(it) },
    private val lnreader: LnReaderExtensionService? = null,
    private val mangayomi: MangayomiManager? = null,
    private val nuvio: NuvioManager? = null,
) {
    fun build(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>(
            "jsRepoUrls" to repos.getAllRaw().map { it.url },
            "csRepoUrls" to readCsRepoUrls(),
            "csPlugins" to installedCsPlugins(),
            "providers" to registry.getAllInstalled().map { it.toJson() },
            "aniyomiRepoUrls" to readAniyomiRepoUrls(all = true),
            "aniyomiPkgs" to readAniyomiPkgs(all = true),
            "mihonRepoUrls" to readMihonRepoUrls(all = true),
            "mihonPkgs" to readMihonPkgs(all = true),
            "lnreaderRepoUrls" to readLnReaderRepoUrls(all = true),
            "lnreaderPkgs" to readLnReaderPkgs(all = true),
            "mangayomiRepoUrls" to (mangayomi?.allRepositories?.map { it.toString() } ?: emptyList()),
            "mangayomiSourceKeys" to (mangayomi?.allInstalled?.map { it.source.key } ?: emptyList()),
            "settings" to readProviderSettings(),
        )
        if (nuvio != null) {
            out["nuvioState"] = nuvio.exportBackup()
        }
        val profileSources = sl.getOrNull<ProfileSources>()
        if (profileSources != null) {
            out["profileSources"] = profileSources.exportLists()
        }
        return out
    }

    suspend fun merge(data: Map<String, Any?>): List<String> {
        val profiles = sl.getOrNull<ProfileSources>()
        if (profiles != null && profiles.isLocked) {
            return listOf(SOURCES_LOCKED_MESSAGE)
        }
        val lists = data["profileSources"]
        if (profiles == null || lists !is Map<*, *>) {
            return mergeSources(data)
        }
        val failures = profiles.restoring { mergeSources(data) }.toMutableList()
        try {
            profiles.importLists(lists)
        } catch (_: Throwable) {
            failures.add("Profile source lists")
        }
        return failures
    }

    private suspend fun mergeSources(data: Map<String, Any?>): List<String> {
        val failures = ArrayList<String>()

        // JS provider repos
        val jsRepoUrls = (data["jsRepoUrls"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        val existingJsUrls = repos.getAll().mapTo(HashSet()) { it.url }
        for (url in jsRepoUrls) {
            if (url in existingJsUrls) continue
            try {
                repos.fetchAndCache(url)
            } catch (_: Throwable) {
                failures.add("Provider repo: $url")
            }
        }

        // CloudStream repos
        val csRepoUrls = (data["csRepoUrls"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        for (url in csRepoUrls) {
            if (cs == null || cs.hasRepo(url)) continue
            try {
                cs.addRepo(url)
            } catch (_: Throwable) {
                failures.add("CloudStream repo: $url")
            }
        }

        // CloudStream plugins
        val csPlugins = data["csPlugins"] as? List<*> ?: emptyList<Any?>()
        for (raw in csPlugins) {
            if (cs == null) break
            val m = raw as? Map<*, *> ?: continue
            val internalName = (m["internalName"] ?: "").toString()
            val repoUrl = (m["repoUrl"] ?: "").toString()
            if (internalName.isEmpty()) continue
            if (cs.isPluginInstalled(internalName, repoUrl = repoUrl.ifEmpty { null })) continue
            try {
                val group = cs.repoGroups.first { it.url == repoUrl }
                val meta = group.catalog.first { it.internalName == internalName }
                cs.installPlugin(meta, repoUrl = repoUrl)
            } catch (_: Throwable) {
                failures.add("CloudStream plugin: $internalName")
            }
        }

        // Aniyomi repos
        val aniRepoUrls = (data["aniyomiRepoUrls"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (aniRepoUrls.isNotEmpty()) {
            try {
                val box = if (isBoxOpen(ANI_REPOS_BOX_NAME)) {
                    openBoxSafelyBlocking(ANI_REPOS_BOX_NAME)
                } else {
                    openBoxSafely(ANI_REPOS_BOX_NAME)
                }
                val existing = box.values.filterIsInstance<String>().toSet()
                for ((idx, url) in aniRepoUrls.withIndex()) {
                    if (url !in existing) {
                        box.put("repo_${box.size}_$idx", url)
                    }
                }
            } catch (_: Throwable) {
                failures.add("Aniyomi repos")
            }
        }

        // Aniyomi extensions
        val aniPkgs = (data["aniyomiPkgs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (aniPkgs.isNotEmpty() && aniyomi != null) {
            if (!isBoxOpen(AniyomiExtensionService.INSTALLED_BOX_NAME)) {
                runCatching { openBoxSafely(AniyomiExtensionService.INSTALLED_BOX_NAME) }
            }
            val alreadyInstalled = readAniyomiPkgs().toSet()
            val needed = aniPkgs.filter { it !in alreadyInstalled }.toSet()
            if (needed.isNotEmpty()) {
                val catalog = LinkedHashMap<String, AniyomiRepoEntry>()
                for (repoUrl in readAniyomiRepoUrls()) {
                    runCatching {
                        for (entry in fetchAniyomiIndex(repoUrl)) {
                            catalog.putIfAbsent(entry.pkg, entry)
                        }
                    }
                }
                for (pkg in needed) {
                    val entry = catalog[pkg]
                    if (entry == null) {
                        failures.add("Aniyomi extension: $pkg")
                        continue
                    }
                    try {
                        aniyomi.installFromRepo(entry)
                    } catch (_: Throwable) {
                        failures.add("Aniyomi extension: ${entry.name}")
                    }
                }
            }
        }

        // Mihon repos
        val mihonRepoUrls = (data["mihonRepoUrls"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (mihonRepoUrls.isNotEmpty()) {
            try {
                val box = if (isBoxOpen(MIHON_REPOS_BOX_NAME)) {
                    openBoxSafelyBlocking(MIHON_REPOS_BOX_NAME)
                } else {
                    openBoxSafely(MIHON_REPOS_BOX_NAME)
                }
                val existing = box.values.filterIsInstance<String>().toSet()
                for ((idx, url) in mihonRepoUrls.withIndex()) {
                    if (url !in existing) {
                        box.put("repo_${box.size}_$idx", url)
                    }
                }
            } catch (_: Throwable) {
                failures.add("Mihon repos")
            }
        }

        // Mihon extensions
        val mihonPkgs = (data["mihonPkgs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (mihonPkgs.isNotEmpty() && mihon != null) {
            if (!isBoxOpen(MihonExtensionService.INSTALLED_BOX_NAME)) {
                runCatching { openBoxSafely(MihonExtensionService.INSTALLED_BOX_NAME) }
            }
            val alreadyInstalled = readMihonPkgs().toSet()
            val needed = mihonPkgs.filter { it !in alreadyInstalled }.toSet()
            if (needed.isNotEmpty()) {
                val catalog = LinkedHashMap<String, AniyomiRepoEntry>()
                for (repoUrl in readMihonRepoUrls()) {
                    runCatching {
                        for (entry in fetchMihonIndex(repoUrl)) {
                            catalog.putIfAbsent(entry.pkg, entry)
                        }
                    }
                }
                for (pkg in needed) {
                    val entry = catalog[pkg]
                    if (entry == null) {
                        failures.add("Mihon extension: $pkg")
                        continue
                    }
                    try {
                        mihon.installFromRepo(entry)
                    } catch (_: Throwable) {
                        failures.add("Mihon extension: ${entry.name}")
                    }
                }
            }
        }

        // LNReader repos
        val lnrRepoUrls = (data["lnreaderRepoUrls"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (lnrRepoUrls.isNotEmpty()) {
            try {
                val box = if (isBoxOpen(LNR_REPOS_BOX_NAME)) {
                    openBoxSafelyBlocking(LNR_REPOS_BOX_NAME)
                } else {
                    openBoxSafely(LNR_REPOS_BOX_NAME)
                }
                val existing = box.values.filterIsInstance<String>().toSet()
                for ((idx, url) in lnrRepoUrls.withIndex()) {
                    if (url !in existing) {
                        box.put("repo_${box.size}_$idx", url)
                    }
                }
            } catch (_: Throwable) {
                failures.add("Novel repos")
            }
        }

        // LNReader plugins
        val lnr = lnreader
        val lnrPkgs = (data["lnreaderPkgs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        if (lnrPkgs.isNotEmpty() && lnr != null) {
            if (!isBoxOpen(LnReaderExtensionService.BOX_NAME)) {
                runCatching { openBoxSafely(LnReaderExtensionService.BOX_NAME) }
            }
            val alreadyInstalled = readLnReaderPkgs().toSet()
            val needed = lnrPkgs.filter { it !in alreadyInstalled }.toSet()
            if (needed.isNotEmpty()) {
                val catalog = LinkedHashMap<String, LnReaderPluginMeta>()
                for (repoUrl in readLnReaderRepoUrls()) {
                    runCatching {
                        for (meta in lnr.fetchIndex(repoUrl)) {
                            catalog.putIfAbsent(meta.id, meta)
                        }
                    }
                }
                for (id in needed) {
                    val meta = catalog[id]
                    if (meta == null) {
                        failures.add("Novel source: $id")
                        continue
                    }
                    try {
                        lnr.install(meta)
                    } catch (_: Throwable) {
                        failures.add("Novel source: ${meta.name}")
                    }
                }
            }
        }

        // Mangayomi repos + sources
        val mg = mangayomi
        if (mg != null) {
            val repositoryUrls = (data["mangayomiRepoUrls"] as? List<*>)
                ?.filterIsInstance<String>() ?: emptyList()
            val sourceKeys = (data["mangayomiSourceKeys"] as? List<*>)
                ?.filterIsInstance<String>() ?: emptyList()
            val wantedSources = sourceKeys.filter { mg.sourceFor(it) == null }.toSet()
            val available = LinkedHashMap<String, MangayomiSource>()
            val handledUrls = HashSet<String>()

            for (rawUrl in repositoryUrls) {
                val parsed = rawUrl.toHttpUrlOrNull()
                if (parsed == null ||
                    !parsed.isHttps ||
                    parsed.host.isEmpty() ||
                    parsed.encodedUsername.isNotEmpty() ||
                    parsed.encodedPassword.isNotEmpty() ||
                    parsed.query != null ||
                    parsed.fragment != null
                ) {
                    failures.add("Mangayomi repository: $rawUrl")
                    continue
                }
                val uri = runCatching { URI(rawUrl) }.getOrNull() ?: continue
                if (!handledUrls.add(uri.toString())) continue
                try {
                    val sources = if (mg.repositories.contains(uri)) {
                        if (wantedSources.isEmpty()) emptyList() else mg.refreshRepository(uri)
                    } else {
                        mg.addRepository(uri)
                    }
                    for (source in sources) {
                        available[source.key] = source
                    }
                } catch (_: Throwable) {
                    failures.add("Mangayomi repository: $rawUrl")
                }
            }
            for (key in wantedSources) {
                val source = available[key]
                if (source == null) {
                    failures.add("Mangayomi source: $key")
                    continue
                }
                try {
                    mg.install(source)
                } catch (_: Throwable) {
                    failures.add("Mangayomi source: ${source.name}")
                }
            }
        }

        // Installed JS providers (union)
        val providers = data["providers"] as? List<*> ?: emptyList<Any?>()
        for (raw in providers) {
            val j = raw as? Map<*, *> ?: continue
            val sourceId = (j["name"] as? String).orEmpty()
            if (sourceId.isEmpty()) continue
            if (registry.getAll().any { it.name == sourceId }) continue
            try {
                registry.install(
                    sourceId = sourceId,
                    fileUrl = (j["url"] as? String).orEmpty(),
                    repoUrl = (j["originRepoUrl"] as? String).orEmpty(),
                    displayName = (j["displayName"] as? String).orEmpty(),
                    version = (j["version"] as? String) ?: "1.0.0",
                    logoUrl = (j["logoUrl"] as? String).orEmpty(),
                )
            } catch (_: Throwable) {
                failures.add("Provider: $sourceId")
            }
        }

        // Per-source settings
        if (isBoxOpen(PS_BOX_NAME)) {
            val settings = data["settings"] as? Map<*, *>
            if (settings != null) {
                val box = openBoxSafelyBlocking(PS_BOX_NAME)
                val toWrite = LinkedHashMap<String, Any?>()
                for ((k, v) in settings) {
                    if (k != null && v is Map<*, *>) {
                        toWrite[k.toString()] = v.entries.associate { (sk, sv) -> sk.toString() to sv }
                    }
                }
                if (toWrite.isNotEmpty()) {
                    box.putAll(toWrite)
                }
            }
        }

        val nuvioState = data["nuvioState"] as? Map<*, *>
        if (nuvio != null && nuvioState != null) {
            try {
                nuvio.restoreBackup(nuvioState)
            } catch (_: Throwable) {
                failures.add("Nuvio Plugins")
            }
        }
        return failures
    }

    private fun readCsRepoUrls(): List<String> {
        if (!isBoxOpen(CloudStreamManager.BOX_NAME)) return emptyList()
        val raw = openBoxSafelyBlocking(CloudStreamManager.BOX_NAME)[CS_REPOS_KEY] as? List<*>
            ?: return emptyList()
        return raw.mapNotNull { r ->
            (r as? Map<*, *>)?.get("url")?.toString()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun installedCsPlugins(): List<Map<String, String>> {
        val manager = cs ?: return emptyList()
        val out = ArrayList<Map<String, String>>()
        for (g in manager.repoGroupsAll) {
            for (m in g.catalog) {
                if (manager.isPluginInstalled(m.internalName, repoUrl = g.url, anyProfile = true)) {
                    out.add(mapOf("internalName" to m.internalName, "repoUrl" to g.url))
                }
            }
        }
        return out
    }

    private fun mine(all: Boolean, ns: String, list: List<String>): List<String> {
        val profiles = if (all) null else sl.getOrNull<ProfileSources>()
        return profiles?.ownedOf(ns, list) ?: list
    }

    private fun readAniyomiRepoUrls(all: Boolean = false): List<String> {
        if (!isBoxOpen(ANI_REPOS_BOX_NAME)) return emptyList()
        val values = openBoxSafelyBlocking(ANI_REPOS_BOX_NAME).values.filterIsInstance<String>()
        return mine(all, ProfileSources.NS_ANI_REPO, values)
    }

    private fun readAniyomiPkgs(all: Boolean = false): List<String> {
        if (!isBoxOpen(AniyomiExtensionService.INSTALLED_BOX_NAME)) return emptyList()
        val keys = openBoxSafelyBlocking(AniyomiExtensionService.INSTALLED_BOX_NAME).keys.toList()
        return mine(all, ProfileSources.NS_ANI, keys)
    }

    private fun readMihonRepoUrls(all: Boolean = false): List<String> {
        if (!isBoxOpen(MIHON_REPOS_BOX_NAME)) return emptyList()
        val values = openBoxSafelyBlocking(MIHON_REPOS_BOX_NAME).values.filterIsInstance<String>()
        return mine(all, ProfileSources.NS_MIHON_REPO, values)
    }

    private fun readMihonPkgs(all: Boolean = false): List<String> {
        if (!isBoxOpen(MihonExtensionService.INSTALLED_BOX_NAME)) return emptyList()
        val keys = openBoxSafelyBlocking(MihonExtensionService.INSTALLED_BOX_NAME).keys.toList()
        return mine(all, ProfileSources.NS_MIHON, keys)
    }

    private fun readLnReaderRepoUrls(all: Boolean = false): List<String> {
        if (!isBoxOpen(LNR_REPOS_BOX_NAME)) return emptyList()
        val values = openBoxSafelyBlocking(LNR_REPOS_BOX_NAME).values.filterIsInstance<String>()
        return mine(all, ProfileSources.NS_LNR_REPO, values)
    }

    private fun readLnReaderPkgs(all: Boolean = false): List<String> {
        if (!isBoxOpen(LnReaderExtensionService.BOX_NAME)) return emptyList()
        val keys = openBoxSafelyBlocking(LnReaderExtensionService.BOX_NAME).keys.toList()
        return mine(all, ProfileSources.NS_LNR, keys)
    }

    private fun readProviderSettings(): Map<String, Any?> {
        if (!isBoxOpen(PS_BOX_NAME)) return emptyMap()
        val box = openBoxSafelyBlocking(PS_BOX_NAME)
        val out = LinkedHashMap<String, Any?>()
        for (k in box.keys) {
            val raw = box[k] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            out[k] = raw.entries.associate { (sk, sv) -> sk.toString() to sv }
        }
        return out
    }

    companion object {
        private const val PS_BOX_NAME = "provider_settings"
        private const val CS_REPOS_KEY = "repos"
        private const val ANI_REPOS_BOX_NAME = "aniyomi_repos"
        private const val MIHON_REPOS_BOX_NAME = "mihon_repos"
        private const val LNR_REPOS_BOX_NAME = "lnreader_repos"
    }
}
