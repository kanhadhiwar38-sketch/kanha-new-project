/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/update/extension_auto_updater.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.update

import com.example.core.aniyomi.AniyomiExtensionService
import com.example.core.aniyomi.AniyomiUpdate
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.ProviderRegistry
import com.example.core.provider.ProviderRegistryEntry
import com.example.core.provider.ProviderReposRegistry
import com.example.core.provider.isProviderVersionNewer
import kotlinx.coroutines.CancellationException

/**
 * Background auto-updater for installed extensions across all three ecosystems
 * (Zangetsu JS, CloudStream `.cs3`, Aniyomi). Best-effort: never throws.
 */
object ExtensionAutoUpdater {
    // Kept in sync with InjectorConstants.BOX_ANIYOMI_REPOS to avoid core -> features coupling.
    private const val ANIYOMI_REPOS_BOX = "aniyomi_repos"

    suspend fun run(): Int {
        var updated = 0
        updated += updateZangetsu()
        updated += updateCloudStream()
        updated += updateAniyomi()
        return updated
    }

    private suspend fun updateZangetsu(): Int {
        if (!sl.isRegistered<ProviderReposRegistry>() || !sl.isRegistered<ProviderRegistry>()) {
            return 0
        }
        return try {
            val repos = sl.get<ProviderReposRegistry>()
            val registry = sl.get<ProviderRegistry>()
            var count = 0
            for (tracked in repos.getAllRaw()) {
                val repo = try {
                    repos.fetchAndCache(tracked.url, claim = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    continue
                }
                val installed = LinkedHashMap<String, ProviderRegistryEntry>()
                for (e in registry.getAllInstalled()) {
                    installed[ProviderRegistry.providerKey(e.originRepoUrl, e.name)] = e
                }
                for (source in repo.sources) {
                    val entry = installed[ProviderRegistry.providerKey(repo.url, source.id)] ?: continue
                    if (!isProviderVersionNewer(source.version, entry.version)) continue
                    try {
                        registry.install(
                            sourceId = source.id,
                            fileUrl = repos.resolveFileUrl(repo, source),
                            logoUrl = ProviderReposRegistry.resolveLogoUrl(repo, source).orEmpty(),
                            repoUrl = repo.url,
                            displayName = source.name,
                            version = source.version,
                            force = true,
                            claim = false,
                        )
                        count++
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // keep the working version
                    }
                }
            }
            count
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            0
        }
    }

    private suspend fun updateCloudStream(): Int {
        if (!sl.isRegistered<CloudStreamManager>()) return 0
        return try {
            val mgr = sl.get<CloudStreamManager>()
            val urls = LinkedHashSet<String>()
            for (g in mgr.repoGroups) {
                if (g.url.isNotEmpty()) urls.add(g.url)
            }
            var count = 0
            for (url in urls) {
                try {
                    count += mgr.updateRepo(url)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // skip this repo
                }
            }
            count
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            0
        }
    }

    private suspend fun updateAniyomi(): Int {
        if (!sl.isRegistered<AniyomiManager>()) return 0
        return try {
            val repoUrls = if (isBoxOpen(ANIYOMI_REPOS_BOX)) {
                openBoxSafelyBlocking(ANIYOMI_REPOS_BOX).values.mapNotNull { it?.toString() }
            } else {
                emptyList()
            }
            if (repoUrls.isEmpty()) return 0
            val mgr = sl.get<AniyomiManager>()
            mgr.checkAllUpdates(repoUrls, force = true)
            val svc = AniyomiExtensionService()
            var count = 0
            for (url in repoUrls) {
                val list = mgr.updatesFor(url).toList()
                for (update in list) {
                    if (update !is AniyomiUpdate) continue
                    try {
                        val res = svc.installFromRepo(
                            entry = update.entry,
                            manager = mgr,
                            claim = false,
                        )
                        if (res.isNotEmpty()) {
                            mgr.clearUpdatesForPkg(update.pkg)
                            count++
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // keep the working version
                    }
                }
            }
            count
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            0
        }
    }
}
