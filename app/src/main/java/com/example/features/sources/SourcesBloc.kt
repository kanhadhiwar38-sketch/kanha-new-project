/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/sources/bloc/sources_bloc.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.sources

import com.example.core.aniyomi.AniyomiExtensionService
import com.example.core.aniyomi.AniyomiProvider
import com.example.core.aniyomi.AniyomiRepo
import com.example.core.aniyomi.AniyomiRepoEntry
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.lnreader.LnReaderManager
import com.example.core.lnreader.LnReaderPluginMeta
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mangayomi.MangayomiSource
import com.example.core.mihon.MihonExtensionService
import com.example.core.mihon.MihonManager
import com.example.core.mihon.MihonProvider
import com.example.core.mihon.MihonRepo
import com.example.core.nuvio.NuvioManager
import com.example.core.playback.PinnedSources
import com.example.core.profiles.ProfileSources
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.CsPluginMeta
import com.example.core.provider.ProviderRegistry
import com.example.core.provider.ProviderRepo
import com.example.core.provider.ProviderReposRegistry
import com.example.core.provider.RepoSource
import com.example.core.provider.SourcesLockedException
import com.example.core.state.ActiveSourceCubit
import com.example.core.stremio.StremioManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

/**
 * Events mirroring `lib/features/sources/bloc/sources_event.dart`, widened
 * from the Zangetsu-only Dart bloc to every ecosystem the hub lists. Each
 * event delegates to the owning core manager; nothing is faked locally.
 */
sealed interface SourcesEvent {
    data object Started : SourcesEvent
    data object Refreshed : SourcesEvent
    data class SourceActivated(val row: InstalledSourceRow) : SourcesEvent
    data class SourceEnabledToggled(val row: InstalledSourceRow, val enabled: Boolean) : SourcesEvent
    data class SourcePinToggled(val row: InstalledSourceRow) : SourcesEvent
    data class SourceUninstalled(val row: InstalledSourceRow) : SourcesEvent
    data class ZangetsuSourceInstalled(val repo: ProviderRepo, val source: RepoSource) : SourcesEvent
    data class ZangetsuSourceUpdated(val key: String) : SourcesEvent
    data class ZangetsuRepoUpdated(val repoUrl: String) : SourcesEvent
    data class RepoAdded(val ecosystem: SourceEcosystem, val url: String, val customName: String? = null) : SourcesEvent
    data class RepoRefreshed(val ecosystem: SourceEcosystem, val url: String) : SourcesEvent
    data class RepoRemoved(val ecosystem: SourceEcosystem, val url: String) : SourcesEvent
    data class CloudStreamPluginInstalled(val plugin: CsPluginMeta, val repoUrl: String) : SourcesEvent
    data class ExtensionInstalled(
        val ecosystem: SourceEcosystem,
        val entry: AniyomiRepoEntry,
    ) : SourcesEvent
    data class MangayomiSourceInstalled(val source: MangayomiSource) : SourcesEvent
    data class LnReaderPluginInstalled(val meta: LnReaderPluginMeta) : SourcesEvent
    data class NoticeRequested(val message: String) : SourcesEvent
    data object LockedBannerDismissed : SourcesEvent
}

/**
 * Holds [SourcesUiState] and applies [SourcesEvent]s against the core
 * managers, re-reading the snapshot after every mutation (Dart: the bloc
 * re-read both Hive boxes on any box change).
 *
 * Known limits, documented rather than faked:
 * - Aniyomi/Mihon uninstall releases the profile claim and unregisters the
 *   providers and deletes the stored APK when this profile was the last
 *   owner (same as Dart `_confirmUninstall`); it cannot unload classes the
 *   native extension host already loaded in this process.
 * - CloudStream install/uninstall/update go through `CloudStreamHooks.host`;
 *   when the native host is not wired the manager no-ops and the row simply
 *   stays as-is after refresh.
 */
class SourcesBloc(
    private val scope: CoroutineScope,
    private val strings: SourcesStrings,
) {
    private val _state = MutableStateFlow(SourcesUiState())
    val state: StateFlow<SourcesUiState> = _state.asStateFlow()

    fun add(event: SourcesEvent) {
        when (event) {
            SourcesEvent.Started, SourcesEvent.Refreshed -> refresh()
            is SourcesEvent.NoticeRequested -> notice(event.message)
            is SourcesEvent.SourceActivated -> activate(event.row)
            is SourcesEvent.SourceEnabledToggled -> runBusy(event.row.actionKey) {
                setEnabled(event.row, event.enabled)
            }
            is SourcesEvent.SourcePinToggled -> runBusy(event.row.id) {
                PinnedSources.toggle(event.row.id)
            }
            is SourcesEvent.SourceUninstalled -> runBusy(event.row.actionKey) {
                uninstall(event.row)
                notice(strings.uninstalled(event.row.name))
            }
            is SourcesEvent.ZangetsuSourceInstalled ->
                runBusy(ProviderRegistry.providerKey(event.repo.url, event.source.id)) {
                    installZangetsu(event.repo, event.source, force = false)
                    notice(strings.installed(event.source.name))
                }
            is SourcesEvent.ZangetsuSourceUpdated -> runBusy(event.key) {
                updateZangetsu(event.key)
            }
            is SourcesEvent.ZangetsuRepoUpdated -> runBusy(event.repoUrl) {
                updateZangetsuRepo(event.repoUrl)
            }
            is SourcesEvent.RepoAdded -> runBusy(event.url) {
                addRepo(event.ecosystem, event.url, event.customName)
            }
            is SourcesEvent.RepoRefreshed -> runBusy(event.url) {
                refreshRepo(event.ecosystem, event.url)
            }
            is SourcesEvent.RepoRemoved -> runBusy(event.url) {
                removeRepo(event.ecosystem, event.url)
            }
            is SourcesEvent.CloudStreamPluginInstalled -> runBusy(event.plugin.internalName) {
                val cs = sl.getOrNull<CloudStreamManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                cs.installPlugin(event.plugin, event.repoUrl)
                notice(strings.installed(event.plugin.name))
            }
            is SourcesEvent.ExtensionInstalled -> runBusy(event.entry.pkg) {
                installExtension(event.ecosystem, event.entry)
                notice(strings.installed(event.entry.name))
            }
            is SourcesEvent.MangayomiSourceInstalled -> runBusy(event.source.key) {
                val mg = sl.getOrNull<MangayomiManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                mg.install(event.source)
                notice(strings.installed(event.source.name))
            }
            is SourcesEvent.LnReaderPluginInstalled -> runBusy(event.meta.id) {
                val lnr = sl.getOrNull<LnReaderManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                lnr.install(event.meta)
                notice(strings.installed(event.meta.name))
            }
            SourcesEvent.LockedBannerDismissed -> runBusy("locked-banner") {
                sl.getOrNull<ProfileSources>()?.dismissBanner()
            }
        }
    }

    /** Re-reads every manager into a fresh snapshot (off the main thread). */
    fun refresh() {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) { loadSourcesSnapshot() }
            _state.value = _state.value.copy(
                status = SourcesStatus.READY,
                snapshot = snapshot,
            )
        }
    }

    private fun notice(message: String) {
        _state.value = _state.value.copy(
            notice = message,
            noticeSeq = _state.value.noticeSeq + 1,
        )
    }

    private fun runBusy(key: String, block: suspend () -> Unit) {
        if (key in _state.value.busyKeys) return
        _state.value = _state.value.copy(busyKeys = _state.value.busyKeys + key, error = null)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourcesLockedException) {
                notice(strings.lockedMessage)
            } catch (e: Throwable) {
                _state.value = _state.value.copy(
                    error = e.message ?: e.javaClass.simpleName,
                )
            } finally {
                _state.value = _state.value.copy(
                    busyKeys = _state.value.busyKeys - key,
                )
                refresh()
            }
        }
    }

    private fun activate(row: InstalledSourceRow) {
        // Nuvio scrapers and Stremio addons are not standalone browse sources:
        // Stremio activates the shared `stremio` id, Nuvio rows only toggle.
        if (row.ecosystem == SourceEcosystem.NUVIO) return
        sl.getOrNull<ActiveSourceCubit>()?.setSource(row.id)
        notice(strings.activeSource(row.name))
    }

    private suspend fun setEnabled(row: InstalledSourceRow, enabled: Boolean) {
        when (row.ecosystem) {
            SourceEcosystem.ZANGETSU ->
                sl.getOrNull<ProviderRegistry>()?.setEnabled(row.actionKey, enabled)
            SourceEcosystem.CLOUDSTREAM ->
                sl.getOrNull<CloudStreamManager>()?.setEnabled(row.id, enabled)
            SourceEcosystem.STREMIO ->
                sl.getOrNull<StremioManager>()?.setEnabled(row.actionKey, enabled)
            SourceEcosystem.NUVIO ->
                sl.getOrNull<NuvioManager>()?.setScraperEnabled(row.actionKey, enabled)
            // Dart: Aniyomi/Mihon/LNReader/Mangayomi have no enable toggle.
            else -> Unit
        }
    }

    private suspend fun uninstall(row: InstalledSourceRow) {
        when (row.ecosystem) {
            SourceEcosystem.ZANGETSU ->
                sl.getOrNull<ProviderRegistry>()?.uninstall(row.actionKey)
            SourceEcosystem.CLOUDSTREAM -> {
                val cs = sl.getOrNull<CloudStreamManager>() ?: return
                val plugin = _state.value.snapshot.cloudStreamGroups
                    .firstOrNull { it.url == row.repoUrl }
                    ?.catalog?.firstOrNull { it.internalName == row.actionKey }
                    ?: _state.value.snapshot.cloudStreamGroups
                        .firstNotNullOfOrNull { g ->
                            g.catalog.firstOrNull { it.internalName == row.actionKey }
                        }
                if (plugin != null) cs.uninstallPlugin(plugin, row.repoUrl)
            }
            SourceEcosystem.ANIYOMI -> uninstallAniyomi(row.actionKey)
            SourceEcosystem.MIHON -> uninstallMihon(row.actionKey)
            SourceEcosystem.LNREADER ->
                sl.getOrNull<LnReaderManager>()?.uninstall(row.actionKey)
            SourceEcosystem.MANGAYOMI ->
                sl.getOrNull<MangayomiManager>()?.uninstall(row.actionKey)
            SourceEcosystem.STREMIO ->
                sl.getOrNull<StremioManager>()?.remove(row.actionKey)
            // Nuvio scrapers belong to their repo; removing the repo removes
            // them (Dart nuvio_sources_screen has no per-scraper uninstall).
            SourceEcosystem.NUVIO -> Unit
        }
    }

    /** Dart `_AniSourceRowState._confirmUninstall`. */
    private suspend fun uninstallAniyomi(pkg: String) {
        val manager = sl.getOrNull<AniyomiManager>() ?: return
        if (!manager.releaseExtension(pkg)) return
        deleteInstalledApk("aniyomi_installed", pkg)
        manager.removeWhere { p -> p is AniyomiProvider && p.info.pkg == pkg }
    }

    private suspend fun uninstallMihon(pkg: String) {
        val manager = sl.getOrNull<MihonManager>() ?: return
        if (!manager.releaseExtension(pkg)) return
        deleteInstalledApk("mihon_installed", pkg)
        manager.removeWhere { p: MihonProvider -> p.pkg == pkg }
    }

    private fun deleteInstalledApk(boxName: String, pkg: String) {
        if (!isBoxOpen(boxName)) return
        val box = openBoxSafelyBlocking(boxName)
        val apkPath = box[pkg] as? String
        if (apkPath != null) {
            try {
                val f = File(apkPath)
                if (f.exists()) f.delete()
            } catch (_: Throwable) {
                // Best effort, same as Dart.
            }
        }
        box.delete(pkg)
    }

    private suspend fun installZangetsu(repo: ProviderRepo, source: RepoSource, force: Boolean) {
        val registry = sl.getOrNull<ProviderRegistry>()
            ?: throw IllegalStateException(strings.unavailable)
        val repos = sl.getOrNull<ProviderReposRegistry>()
        registry.install(
            sourceId = source.id,
            fileUrl = repos?.resolveFileUrl(repo, source) ?: source.file,
            repoUrl = repo.url,
            displayName = source.name,
            version = source.version,
            logoUrl = ProviderReposRegistry.resolveLogoUrl(repo, source) ?: "",
            force = force,
        )
    }

    /** Dart `SourceUpdated`: re-install from the repo's current manifest. */
    private suspend fun updateZangetsu(key: String) {
        val snapshot = _state.value.snapshot
        val repoUrl = ProviderRegistry.repoUrlOf(key)
        val sourceId = ProviderRegistry.sourceIdOf(key)
        val repo = snapshot.zangetsuRepos.firstOrNull { it.url == repoUrl }
            ?: throw IllegalStateException(strings.repoNotFound)
        val source = repo.sources.firstOrNull { it.id == sourceId }
            ?: throw IllegalStateException(strings.repoNotFound)
        installZangetsu(repo, source, force = true)
        notice(strings.updated(source.name))
    }

    /** Dart `RepoUpdated`: update every outdated installed source in a repo. */
    private suspend fun updateZangetsuRepo(repoUrl: String) {
        val snapshot = _state.value.snapshot
        val repo = snapshot.zangetsuRepos.firstOrNull { it.url == repoUrl } ?: return
        var done = 0
        var failed = 0
        for (source in repo.sources) {
            val key = ProviderRegistry.providerKey(repo.url, source.id)
            val row = snapshot.installed.firstOrNull { it.actionKey == key } ?: continue
            if (!row.hasUpdate) continue
            try {
                installZangetsu(repo, source, force = true)
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                failed++
            }
        }
        notice(strings.updatedCount(done, failed))
    }

    private suspend fun installExtension(ecosystem: SourceEcosystem, entry: AniyomiRepoEntry) {
        when (ecosystem) {
            SourceEcosystem.ANIYOMI -> {
                val providers = AniyomiExtensionService().installFromRepo(
                    entry,
                    manager = sl.getOrNull<AniyomiManager>(),
                )
                if (providers.isEmpty()) throw IllegalStateException(strings.installFailed)
                sl.getOrNull<AniyomiManager>()?.clearUpdatesForPkg(entry.pkg)
            }
            SourceEcosystem.MIHON -> {
                val providers = MihonExtensionService().installFromRepo(
                    entry,
                    manager = sl.getOrNull<MihonManager>(),
                )
                if (providers.isEmpty()) throw IllegalStateException(strings.installFailed)
                sl.getOrNull<MihonManager>()?.clearUpdatesForPkg(entry.pkg)
            }
            else -> Unit
        }
    }

    /**
     * Add-source / add-repo flow per ecosystem, using only the core APIs that
     * exist. Stremio takes an addon manifest URL; Nuvio a repo manifest URL.
     */
    private suspend fun addRepo(ecosystem: SourceEcosystem, rawUrl: String, customName: String?) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        when (ecosystem) {
            SourceEcosystem.ZANGETSU -> {
                val repos = sl.getOrNull<ProviderReposRegistry>()
                    ?: throw IllegalStateException(strings.unavailable)
                val repo = repos.fetchAndCache(url, customName = customName)
                notice(strings.repoAddedWithSources(repo.sources.size))
            }
            SourceEcosystem.CLOUDSTREAM -> {
                val cs = sl.getOrNull<CloudStreamManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                val added = cs.addRepo(url)
                notice(strings.addedCloudStream(added))
            }
            SourceEcosystem.ANIYOMI -> {
                addRepoUrlToBox("aniyomi_repos", ProfileSources.NS_ANI_REPO, url)
                // Validate + surface updates for the new repo right away.
                sl.getOrNull<AniyomiManager>()?.checkRepoUpdates(url)
                notice(strings.repoAdded)
            }
            SourceEcosystem.MIHON -> {
                addRepoUrlToBox("mihon_repos", ProfileSources.NS_MIHON_REPO, url)
                sl.getOrNull<MihonManager>()?.checkRepoUpdates(url)
                notice(strings.repoAdded)
            }
            SourceEcosystem.LNREADER -> {
                addRepoUrlToBox("lnreader_repos", ProfileSources.NS_LNR_REPO, url)
                notice(strings.repoAdded)
            }
            SourceEcosystem.MANGAYOMI -> {
                val mg = sl.getOrNull<MangayomiManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                val sources = mg.addRepository(URI(url))
                notice(strings.repoAddedWithSources(sources.size))
            }
            SourceEcosystem.STREMIO -> {
                val stremio = sl.getOrNull<StremioManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                val installation = stremio.install(url)
                notice(strings.installed(installation.name))
            }
            SourceEcosystem.NUVIO -> {
                val nuvio = sl.getOrNull<NuvioManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                nuvio.addRepo(url)
                notice(strings.repoAdded)
            }
        }
    }

    /** Dart `_addAniyomiRepo`: shared box list + per-profile ownership. */
    private suspend fun addRepoUrlToBox(boxName: String, namespace: String, url: String) {
        val profiles = sl.getOrNull<ProfileSources>()
        if (profiles?.isLocked == true) throw SourcesLockedException()
        val box = if (isBoxOpen(boxName)) openBoxSafelyBlocking(boxName) else openBoxSafely(boxName)
        val existed = box.values.any { it == url }
        if (existed && (profiles == null || profiles.isVisible(namespace, url))) return
        if (!existed) {
            // Hive `box.add(url)` used an auto-increment key; SafeBox keys are
            // strings, so key by URL (values are what readers consume).
            box.put(url, url)
        }
        profiles?.addOwner(namespace, url, alreadyOnDevice = existed)
    }

    private suspend fun refreshRepo(ecosystem: SourceEcosystem, url: String) {
        when (ecosystem) {
            SourceEcosystem.ZANGETSU -> {
                val repos = sl.getOrNull<ProviderReposRegistry>()
                    ?: throw IllegalStateException(strings.unavailable)
                repos.fetchAndCache(url, claim = false)
                notice(strings.repoRefreshed)
            }
            SourceEcosystem.CLOUDSTREAM -> {
                val cs = sl.getOrNull<CloudStreamManager>()
                    ?: throw IllegalStateException(strings.unavailable)
                cs.updateRepo(url)
                cs.checkRepoUpdates(url)
                notice(strings.repoRefreshed)
            }
            SourceEcosystem.ANIYOMI -> {
                sl.getOrNull<AniyomiManager>()?.checkRepoUpdates(url)
                notice(strings.repoRefreshed)
            }
            SourceEcosystem.MIHON -> {
                sl.getOrNull<MihonManager>()?.checkRepoUpdates(url)
                notice(strings.repoRefreshed)
            }
            SourceEcosystem.MANGAYOMI -> {
                sl.getOrNull<MangayomiManager>()?.refreshRepository(URI(url))
                notice(strings.repoRefreshed)
            }
            SourceEcosystem.NUVIO -> {
                sl.getOrNull<NuvioManager>()?.refresh(url)
                notice(strings.repoRefreshed)
            }
            // LNReader indexes and Stremio manifests are fetched on demand;
            // there is no cached repo manifest to refresh.
            SourceEcosystem.LNREADER, SourceEcosystem.STREMIO -> Unit
        }
    }

    private suspend fun removeRepo(ecosystem: SourceEcosystem, url: String) {
        when (ecosystem) {
            SourceEcosystem.ZANGETSU ->
                sl.getOrNull<ProviderReposRegistry>()?.remove(url)
            SourceEcosystem.CLOUDSTREAM ->
                sl.getOrNull<CloudStreamManager>()?.deleteRepo(url)
            SourceEcosystem.ANIYOMI ->
                removeRepoUrlFromBox("aniyomi_repos", ProfileSources.NS_ANI_REPO, url)
            SourceEcosystem.MIHON ->
                removeRepoUrlFromBox("mihon_repos", ProfileSources.NS_MIHON_REPO, url)
            SourceEcosystem.LNREADER ->
                removeRepoUrlFromBox("lnreader_repos", ProfileSources.NS_LNR_REPO, url)
            SourceEcosystem.MANGAYOMI ->
                sl.getOrNull<MangayomiManager>()?.removeRepository(URI(url))
            SourceEcosystem.NUVIO ->
                sl.getOrNull<NuvioManager>()?.removeRepo(url)
            SourceEcosystem.STREMIO -> Unit // addons are removed per-row
        }
        notice(strings.repoRemoved)
    }

    /** Dart `_removeAniyomiRepo`: drop only when no profile owns it. */
    private suspend fun removeRepoUrlFromBox(boxName: String, namespace: String, url: String) {
        if (!isBoxOpen(boxName)) return
        val profiles = sl.getOrNull<ProfileSources>()
        if (profiles?.isLocked == true) throw SourcesLockedException()
        val last = profiles == null || profiles.removeOwner(namespace, url)
        if (!last) return
        val box = openBoxSafelyBlocking(boxName)
        val keys = box.toMap().entries.filter { it.value == url }.map { it.key }
        for (key in keys) box.delete(key)
    }

    /**
     * Applies a known Aniyomi/Mihon extension update (Dart `_applyUpdate`):
     * install-from-repo with `claim = false`, then clear the update badge.
     * A failed download surfaces as an error instead of a fake success.
     */
    fun updateExtension(ecosystem: SourceEcosystem, pkg: String) {
        runBusy(pkg) {
            when (ecosystem) {
                SourceEcosystem.ANIYOMI -> {
                    val manager = sl.getOrNull<AniyomiManager>()
                    val update = manager?.updateFor(pkg)
                        as? com.example.core.aniyomi.AniyomiUpdate
                        ?: throw IllegalStateException(strings.repoNotFound)
                    val providers = AniyomiExtensionService().installFromRepo(
                        update.entry,
                        manager = manager,
                        claim = false,
                    )
                    if (providers.isEmpty()) {
                        throw IllegalStateException(strings.installFailed)
                    }
                    manager?.clearUpdatesForPkg(pkg)
                    notice(strings.updated(update.name))
                }
                SourceEcosystem.MIHON -> {
                    val manager = sl.getOrNull<MihonManager>()
                    val update = manager?.updateFor(pkg)
                        ?: throw IllegalStateException(strings.repoNotFound)
                    val providers = MihonExtensionService().installFromRepo(
                        update.entry,
                        manager = manager,
                        claim = false,
                    )
                    if (providers.isEmpty()) {
                        throw IllegalStateException(strings.installFailed)
                    }
                    manager?.clearUpdatesForPkg(pkg)
                    notice(strings.updated(update.name))
                }
                else -> Unit
            }
        }
    }

    /** Applies a known CloudStream plugin update via the native host. */
    fun updateCloudStream(internalName: String, repoUrl: String, displayName: String) {
        runBusy(internalName) {
            val cs = sl.getOrNull<CloudStreamManager>()
                ?: throw IllegalStateException(strings.unavailable)
            val update = cs.updateFor(internalName, repoUrl)
                ?: _state.value.snapshot.cloudStreamGroups.firstNotNullOfOrNull { g ->
                    cs.updateFor(internalName, g.url)?.let { it to g.url }
                }?.let { (u, url) ->
                    cs.updatePlugin(u, url)
                    notice(strings.updated(displayName))
                    return@runBusy
                }
                ?: throw IllegalStateException(strings.repoNotFound)
            cs.updatePlugin(update, repoUrl)
            notice(strings.updated(displayName))
        }
    }

    /** Nuvio master switch (`nuvio_sources_screen.dart` settings panel). */
    fun setNuvioGlobalEnabled(enabled: Boolean) {
        runBusy("nuvio-global") {
            sl.getOrNull<NuvioManager>()?.setGlobalEnabled(enabled)
        }
    }

    /** Fetches an Aniyomi/Mihon repo index for the browse list. */
    suspend fun fetchExtensionIndex(
        ecosystem: SourceEcosystem,
        repoUrl: String,
    ): List<AniyomiRepoEntry> = withContext(Dispatchers.IO) {
        when (ecosystem) {
            SourceEcosystem.ANIYOMI -> AniyomiRepo.fetchIndex(repoUrl)
            SourceEcosystem.MIHON -> MihonRepo.fetchIndex(repoUrl)
            else -> emptyList()
        }
    }

    /** Fetches an LNReader plugin index for the browse list. */
    suspend fun fetchLnReaderIndex(repoUrl: String): List<LnReaderPluginMeta> =
        withContext(Dispatchers.IO) {
            val lnr = sl.getOrNull<LnReaderManager>() ?: return@withContext emptyList()
            lnr.service.fetchIndex(repoUrl)
        }
}

/** Localised strings the bloc needs outside composition (from `appStrings()`). */
data class SourcesStrings(
    val installed: (String) -> String,
    val uninstalled: (String) -> String,
    val updated: (String) -> String,
    val updatedCount: (Int, Int) -> String,
    val activeSource: (String) -> String,
    val repoAdded: String,
    val repoAddedWithSources: (Int) -> String,
    val addedCloudStream: (Int) -> String,
    val repoRefreshed: String,
    val repoRemoved: String,
    val lockedMessage: String,
    val unavailable: String,
    val repoNotFound: String,
    val installFailed: String,
)
