/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/sources/bloc/sources_state.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.sources

import com.example.core.aniyomi.AniyomiProvider
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.lnreader.LnReaderManager
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mihon.MihonManager
import com.example.core.nuvio.NuvioManager
import com.example.core.nuvio.NuvioRepo
import com.example.core.nuvio.NuvioScraper
import com.example.core.profiles.ProfileSources
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.CsRepoGroup
import com.example.core.provider.ProviderRegistry
import com.example.core.provider.ProviderRepo
import com.example.core.provider.ProviderReposRegistry
import com.example.core.provider.isProviderVersionNewer
import com.example.core.stremio.K_STREMIO_SOURCE_ID
import com.example.core.stremio.StremioInstallation
import com.example.core.stremio.StremioManager
import java.net.URI
import java.util.Locale

/**
 * Provider ecosystems shown by the Providers hub
 * (`lib/features/sources/providers_hub_screen.dart`), in hub order:
 * Mangayomi (all), then streaming, then manga & novel.
 */
enum class SourceEcosystem {
    MANGAYOMI,
    ZANGETSU,
    NUVIO,
    STREMIO,
    CLOUDSTREAM,
    ANIYOMI,
    MIHON,
    LNREADER,
}

/**
 * One installed source, normalised across ecosystems so the Installed tab can
 * group, search, pin and activate rows uniformly. Every field comes from the
 * owning core manager — there is no placeholder data.
 *
 * [enabled] is null for ecosystems with no enable/disable concept in Dart
 * (Aniyomi, Mihon, LNReader, Mangayomi sources are always on).
 * [actionKey] is the ecosystem-specific key uninstall/enable actions need
 * (composite registry key, package name, plugin id, …).
 */
data class InstalledSourceRow(
    val id: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val subtitle: String,
    val lang: String = "",
    val version: String = "",
    val iconUrl: String? = null,
    val enabled: Boolean? = null,
    val updateVersion: String? = null,
    val actionKey: String = id,
    val repoUrl: String = "",
) {
    val hasUpdate: Boolean get() = updateVersion != null
}

/** One tracked repository / addon source, normalised across ecosystems. */
data class SourceRepoRow(
    val ecosystem: SourceEcosystem,
    val name: String,
    val url: String,
    val detail: String,
    val sourceCount: Int,
    val updateCount: Int = 0,
)

/**
 * Immutable snapshot of everything the Sources screen renders, re-read from
 * the core managers on every refresh (the Dart bloc re-read both Hive boxes
 * whenever either changed; here manager revision flows drive the refresh).
 *
 * The raw per-ecosystem collections are kept alongside the normalised rows
 * because the Repositories tab installs from them (repo manifests, CS
 * catalogues, Mangayomi catalogues, Nuvio scrapers, Stremio installations).
 */
data class SourcesSnapshot(
    val installed: List<InstalledSourceRow> = emptyList(),
    val repos: List<SourceRepoRow> = emptyList(),
    val presentEcosystems: Set<SourceEcosystem> = emptySet(),
    val zangetsuRepos: List<ProviderRepo> = emptyList(),
    val cloudStreamGroups: List<CsRepoGroup> = emptyList(),
    val mangayomiCatalogues: Map<URI, List<com.example.core.mangayomi.MangayomiSource>> = emptyMap(),
    val mangayomiInstalledKeys: Set<String> = emptySet(),
    val nuvioRepos: List<NuvioRepo> = emptyList(),
    val nuvioScrapers: List<NuvioScraper> = emptyList(),
    val nuvioGlobalEnabled: Boolean = false,
    val stremioInstallations: List<StremioInstallation> = emptyList(),
    val aniyomiRepoUrls: List<String> = emptyList(),
    val mihonRepoUrls: List<String> = emptyList(),
    val lnReaderRepoUrls: List<String> = emptyList(),
    val installedKeys: Set<String> = emptySet(),
    val locked: Boolean = false,
    val lockedBannerDismissed: Boolean = false,
    val loadErrors: List<String> = emptyList(),
) {
    val totalUpdates: Int get() = installed.count { it.hasUpdate }

    fun countFor(ecosystem: SourceEcosystem): Int =
        installed.count { it.ecosystem == ecosystem }

    fun updatesFor(ecosystem: SourceEcosystem): Int =
        installed.count { it.ecosystem == ecosystem && it.hasUpdate }
}

enum class SourcesStatus { INITIAL, READY }

/** Screen state, mirroring Dart `SourcesState` (+ loading/error surfacing). */
data class SourcesUiState(
    val status: SourcesStatus = SourcesStatus.INITIAL,
    val snapshot: SourcesSnapshot = SourcesSnapshot(),
    val busyKeys: Set<String> = emptySet(),
    val notice: String? = null,
    val noticeSeq: Int = 0,
    val error: String? = null,
)

/**
 * Dart `sourceSearchMatches` (`sources_search_field.dart`): case-insensitive
 * substring on the name; a query exactly equal to the language code matches.
 * Extended with subtitle/id substring so repo and ecosystem names are findable.
 */
fun sourceSearchMatches(query: String, row: InstalledSourceRow): Boolean {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return true
    if (row.name.lowercase(Locale.ROOT).contains(q)) return true
    if (row.lang.trim().lowercase(Locale.ROOT) == q) return true
    if (row.subtitle.lowercase(Locale.ROOT).contains(q)) return true
    return row.id.lowercase(Locale.ROOT).contains(q)
}

/** Repo URLs persisted in a Hive/SafeBox box, filtered to the active profile. */
internal fun repoUrlsFromBox(boxName: String, namespace: String): List<String> {
    if (!isBoxOpen(boxName)) return emptyList()
    val values = openBoxSafelyBlocking(boxName).values
        .mapNotNull { it as? String }
        .filter { it.isNotBlank() }
        .distinct()
    val profiles = sl.getOrNull<ProfileSources>() ?: return values
    return profiles.ownedOf(namespace, values)
}

/**
 * Reads the real installed sources + repos from every registered core
 * manager. A manager that throws contributes a [SourcesSnapshot.loadErrors]
 * entry instead of taking the whole screen down.
 */
internal fun loadSourcesSnapshot(): SourcesSnapshot {
    val errors = ArrayList<String>()
    val installed = ArrayList<InstalledSourceRow>()
    val repos = ArrayList<SourceRepoRow>()
    val present = LinkedHashSet<SourceEcosystem>()

    fun <T> guard(label: String, block: () -> T): T? = try {
        block()
    } catch (e: Throwable) {
        errors.add("$label: ${e.message ?: e.javaClass.simpleName}")
        null
    }

    // --- Zangetsu JS providers (ProviderRegistry + ProviderReposRegistry) ---
    var zangetsuRepos: List<ProviderRepo> = emptyList()
    var installedKeys: Set<String> = emptySet()
    val registry = sl.getOrNull<ProviderRegistry>()
    val reposRegistry = sl.getOrNull<ProviderReposRegistry>()
    if (registry != null) {
        present.add(SourceEcosystem.ZANGETSU)
        guard("Zangetsu") {
            zangetsuRepos = reposRegistry?.getAll() ?: emptyList()
            val entries = registry.getAll()
            installedKeys = entries
                .map { ProviderRegistry.providerKey(it.originRepoUrl, it.name) }
                .toSet()
            // Dart SourcesState.manifestVersions / hasUpdate.
            val manifestVersions = HashMap<String, String>()
            val manifestLangs = HashMap<String, String>()
            for (repo in zangetsuRepos) {
                for (s in repo.sources) {
                    val key = ProviderRegistry.providerKey(repo.url, s.id)
                    manifestVersions[key] = s.version
                    manifestLangs[key] = s.lang
                }
            }
            val logos = registry.manifestMapsOf().logos
            for (e in entries) {
                val key = ProviderRegistry.providerKey(e.originRepoUrl, e.name)
                val manifestV = manifestVersions[key]
                val update = if (manifestV != null && isProviderVersionNewer(manifestV, e.version)) {
                    manifestV
                } else {
                    null
                }
                installed.add(
                    InstalledSourceRow(
                        id = e.name,
                        name = e.displayName.ifEmpty { e.name },
                        ecosystem = SourceEcosystem.ZANGETSU,
                        subtitle = listOfNotNull(
                            "zangetsu",
                            manifestLangs[key]?.takeIf { it.isNotEmpty() },
                            e.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                        ).joinToString(" · "),
                        lang = manifestLangs[key] ?: "",
                        version = e.version,
                        iconUrl = e.logoUrl.ifEmpty { logos[key] ?: logos[e.name] },
                        enabled = e.enabled,
                        updateVersion = update,
                        actionKey = key,
                        repoUrl = e.originRepoUrl,
                    ),
                )
            }
            for (repo in zangetsuRepos) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.ZANGETSU,
                        name = repo.displayName,
                        url = repo.url,
                        detail = repo.description.ifEmpty { repo.url },
                        sourceCount = repo.sources.size,
                        updateCount = repo.sources.count { s ->
                            val key = ProviderRegistry.providerKey(repo.url, s.id)
                            val cur = entries.firstOrNull {
                                ProviderRegistry.providerKey(it.originRepoUrl, it.name) == key
                            }
                            cur != null && isProviderVersionNewer(s.version, cur.version)
                        },
                    ),
                )
            }
        }
    }

    // --- CloudStream ---
    var csGroups: List<CsRepoGroup> = emptyList()
    sl.getOrNull<CloudStreamManager>()?.let { cs ->
        present.add(SourceEcosystem.CLOUDSTREAM)
        guard("CloudStream") {
            csGroups = cs.repoGroups
            val iconBySource = HashMap<String, String>()
            for (g in csGroups) {
                for (s in g.sources) {
                    val internal = s.sourcePlugin?.substringBefore('@') ?: continue
                    g.catalog.firstOrNull { it.internalName == internal }
                        ?.iconUrl?.takeIf { it.isNotEmpty() }
                        ?.let { iconBySource[s.sourceId] = it }
                }
            }
            for (p in cs.all) {
                val repoName = cs.repoNameForSourceId(p.sourceId)
                val internal = p.sourcePlugin?.substringBefore('@')
                val update = if (internal != null) {
                    csGroups.firstNotNullOfOrNull { g -> cs.updateFor(internal, g.url) }
                } else {
                    null
                }
                installed.add(
                    InstalledSourceRow(
                        id = p.sourceId,
                        name = p.displayName,
                        ecosystem = SourceEcosystem.CLOUDSTREAM,
                        subtitle = listOfNotNull(
                            "cloudstream",
                            p.lang.takeIf { it.isNotEmpty() },
                            repoName,
                        ).joinToString(" · "),
                        lang = p.lang,
                        iconUrl = iconBySource[p.sourceId],
                        enabled = cs.isEnabled(p.sourceId),
                        updateVersion = update?.let { "v${it.onlineVersion}" },
                        actionKey = internal ?: p.sourceId,
                        repoUrl = csGroups.firstOrNull { g ->
                            g.sources.any { it.sourceId == p.sourceId }
                        }?.url ?: "",
                    ),
                )
            }
            for (g in csGroups) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.CLOUDSTREAM,
                        name = g.name.ifEmpty { g.url },
                        url = g.url,
                        detail = g.owner.ifEmpty { g.url },
                        sourceCount = g.sources.size,
                        updateCount = cs.updatesFor(g.url).size,
                    ),
                )
            }
        }
    }

    // --- Aniyomi (always on, no enable toggle — Dart _AniSourceRow) ---
    var aniyomiRepoUrls: List<String> = emptyList()
    sl.getOrNull<AniyomiManager>()?.let { ani ->
        present.add(SourceEcosystem.ANIYOMI)
        guard("Aniyomi") {
            for (p in ani.all) {
                val info = (p as? AniyomiProvider)?.info
                val update = info?.let { ani.updateFor(it.pkg) }
                installed.add(
                    InstalledSourceRow(
                        id = p.sourceId,
                        name = p.displayName,
                        ecosystem = SourceEcosystem.ANIYOMI,
                        subtitle = if (!info?.lang.isNullOrEmpty()) {
                            "aniyomi · ${info?.lang}"
                        } else {
                            "aniyomi"
                        },
                        lang = info?.lang ?: "",
                        version = info?.version ?: "",
                        updateVersion = (update as? com.example.core.aniyomi.AniyomiUpdate)
                            ?.availableVersion,
                        actionKey = info?.pkg ?: p.sourceId,
                    ),
                )
            }
            aniyomiRepoUrls = repoUrlsFromBox("aniyomi_repos", ProfileSources.NS_ANI_REPO)
            for (url in aniyomiRepoUrls) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.ANIYOMI,
                        name = url,
                        url = url,
                        detail = url,
                        sourceCount = 0,
                        updateCount = ani.updatesFor(url).size,
                    ),
                )
            }
        }
    }

    // --- Mihon (always on) ---
    var mihonRepoUrls: List<String> = emptyList()
    sl.getOrNull<MihonManager>()?.let { mihon ->
        present.add(SourceEcosystem.MIHON)
        guard("Mihon") {
            for (p in mihon.all) {
                val update = mihon.updateFor(p.pkg)
                installed.add(
                    InstalledSourceRow(
                        id = p.sourceId,
                        name = p.displayName,
                        ecosystem = SourceEcosystem.MIHON,
                        subtitle = listOfNotNull(
                            "mihon",
                            p.info.lang.takeIf { it.isNotEmpty() },
                            p.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                        ).joinToString(" · "),
                        lang = p.info.lang,
                        version = p.version,
                        updateVersion = update?.availableVersion,
                        actionKey = p.pkg,
                    ),
                )
            }
            mihonRepoUrls = repoUrlsFromBox("mihon_repos", ProfileSources.NS_MIHON_REPO)
            for (url in mihonRepoUrls) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.MIHON,
                        name = url,
                        url = url,
                        detail = url,
                        sourceCount = 0,
                        updateCount = mihon.updatesFor(url).size,
                    ),
                )
            }
        }
    }

    // --- LNReader (always on) ---
    var lnReaderRepoUrls: List<String> = emptyList()
    sl.getOrNull<LnReaderManager>()?.let { lnr ->
        present.add(SourceEcosystem.LNREADER)
        guard("LNReader") {
            for (meta in lnr.installedMetas()) {
                installed.add(
                    InstalledSourceRow(
                        id = "lnr:${meta.id}",
                        name = meta.name,
                        ecosystem = SourceEcosystem.LNREADER,
                        subtitle = listOfNotNull(
                            "lnreader",
                            meta.lang.takeIf { it.isNotEmpty() },
                            meta.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                        ).joinToString(" · "),
                        lang = meta.lang,
                        version = meta.version,
                        iconUrl = meta.iconUrl.takeIf { it.isNotEmpty() },
                        actionKey = meta.id,
                    ),
                )
            }
            lnReaderRepoUrls = repoUrlsFromBox("lnreader_repos", ProfileSources.NS_LNR_REPO)
            for (url in lnReaderRepoUrls) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.LNREADER,
                        name = url,
                        url = url,
                        detail = url,
                        sourceCount = 0,
                    ),
                )
            }
        }
    }

    // --- Mangayomi (always on) ---
    var mangayomiCatalogues: Map<URI, List<com.example.core.mangayomi.MangayomiSource>> = emptyMap()
    var mangayomiInstalledKeys: Set<String> = emptySet()
    sl.getOrNull<MangayomiManager>()?.let { mg ->
        present.add(SourceEcosystem.MANGAYOMI)
        guard("Mangayomi") {
            val updateKeys = mg.updates.map { it.key }.toSet()
            val updateVersions = mg.updates.associate { it.key to it.version }
            mangayomiInstalledKeys = mg.installed.map { it.source.key }.toSet()
            for (item in mg.installed) {
                val s = item.source
                installed.add(
                    InstalledSourceRow(
                        id = s.key,
                        name = s.name,
                        ecosystem = SourceEcosystem.MANGAYOMI,
                        subtitle = listOfNotNull(
                            "mangayomi",
                            s.language.takeIf { it.isNotEmpty() },
                            s.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                        ).joinToString(" · "),
                        lang = s.language,
                        version = s.version,
                        iconUrl = s.iconUrl?.toString(),
                        updateVersion = if (s.key in updateKeys) {
                            updateVersions[s.key]?.takeIf { it.isNotEmpty() } ?: ""
                        } else {
                            null
                        },
                        actionKey = s.key,
                    ),
                )
            }
            mangayomiCatalogues = mg.repositories.associateWith { mg.catalogueFor(it) }
            for (uri in mg.repositories) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.MANGAYOMI,
                        name = uri.host ?: uri.toString(),
                        url = uri.toString(),
                        detail = uri.toString(),
                        sourceCount = mangayomiCatalogues[uri]?.size ?: 0,
                    ),
                )
            }
        }
    }

    // --- Stremio addons (enable/disable + remove; active id is `stremio`) ---
    var stremioInstallations: List<StremioInstallation> = emptyList()
    sl.getOrNull<StremioManager>()?.let { stremio ->
        present.add(SourceEcosystem.STREMIO)
        guard("Stremio") {
            stremioInstallations = stremio.installations
            for (inst in stremioInstallations) {
                installed.add(
                    InstalledSourceRow(
                        id = K_STREMIO_SOURCE_ID,
                        name = inst.name,
                        ecosystem = SourceEcosystem.STREMIO,
                        subtitle = listOfNotNull(
                            "stremio",
                            inst.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                            inst.types.joinToString(", ").takeIf { it.isNotEmpty() },
                        ).joinToString(" · "),
                        version = inst.version,
                        iconUrl = inst.logo,
                        enabled = inst.enabled,
                        actionKey = inst.id,
                    ),
                )
            }
        }
    }

    // --- Nuvio plugins (scrapers; enable/disable per scraper + global) ---
    var nuvioRepos: List<NuvioRepo> = emptyList()
    var nuvioScrapers: List<NuvioScraper> = emptyList()
    var nuvioGlobalEnabled = false
    sl.getOrNull<NuvioManager>()?.let { nuvio ->
        present.add(SourceEcosystem.NUVIO)
        guard("Nuvio") {
            nuvioRepos = nuvio.repos
            nuvioScrapers = nuvio.scrapers
            nuvioGlobalEnabled = nuvio.globalEnabled
            for (scraper in nuvioScrapers) {
                installed.add(
                    InstalledSourceRow(
                        id = scraper.uid,
                        name = scraper.name,
                        ecosystem = SourceEcosystem.NUVIO,
                        subtitle = listOfNotNull(
                            "nuvio",
                            scraper.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                            scraper.supportedTypes.joinToString(", ")
                                .takeIf { it.isNotEmpty() },
                        ).joinToString(" · "),
                        version = scraper.version,
                        iconUrl = scraper.logo,
                        enabled = scraper.enabled,
                        actionKey = scraper.uid,
                        repoUrl = scraper.repoUrl,
                    ),
                )
            }
            for (repo in nuvioRepos) {
                repos.add(
                    SourceRepoRow(
                        ecosystem = SourceEcosystem.NUVIO,
                        name = repo.name,
                        url = repo.manifestUrl,
                        detail = repo.error ?: repo.description ?: repo.manifestUrl,
                        sourceCount = nuvioScrapers.count { it.repoUrl == repo.manifestUrl },
                    ),
                )
            }
        }
    }

    val profiles = sl.getOrNull<ProfileSources>()
    return SourcesSnapshot(
        installed = installed.sortedWith(
            compareBy<InstalledSourceRow> { it.ecosystem.ordinal }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        ),
        repos = repos,
        presentEcosystems = present,
        zangetsuRepos = zangetsuRepos,
        cloudStreamGroups = csGroups,
        mangayomiCatalogues = mangayomiCatalogues,
        mangayomiInstalledKeys = mangayomiInstalledKeys,
        nuvioRepos = nuvioRepos,
        nuvioScrapers = nuvioScrapers,
        nuvioGlobalEnabled = nuvioGlobalEnabled,
        stremioInstallations = stremioInstallations,
        aniyomiRepoUrls = aniyomiRepoUrls,
        mihonRepoUrls = mihonRepoUrls,
        lnReaderRepoUrls = lnReaderRepoUrls,
        installedKeys = installedKeys,
        locked = profiles?.isLocked ?: false,
        lockedBannerDismissed = profiles?.bannerDismissed ?: false,
        loadErrors = errors,
    )
}
