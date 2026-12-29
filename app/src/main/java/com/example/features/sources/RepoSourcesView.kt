/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/sources/repo_sources_view.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.aniyomi.AniyomiRepoEntry
import com.example.core.lnreader.LnReaderPluginMeta
import com.example.core.locale.AppStrings
import com.example.core.provider.ProviderRegistry
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.EmptyState
import com.example.core.ui.SourceIconTile
import java.util.Locale

/** Fetch state for a lazily-loaded repo index (Aniyomi/Mihon/LNReader). */
private sealed interface IndexState<out T> {
    data object Loading : IndexState<Nothing>
    data class Loaded<T>(val items: List<T>) : IndexState<T>
    data class Failed(val message: String) : IndexState<Nothing>
}

/**
 * Repositories tab: every tracked repo grouped by ecosystem, expandable to
 * its available sources with Install / Update / Installed state, plus
 * refresh and remove. Mirrors Dart `RepoSourcesView` (Zangetsu) and the
 * per-ecosystem repo tabs (CloudStream/Aniyomi/Mihon/LNReader/Mangayomi/
 * Nuvio/Stremio).
 */
@Composable
internal fun RepositoriesTab(
    snapshot: SourcesSnapshot,
    query: String,
    ecosystemFilter: SourceEcosystem?,
    busyKeys: Set<String>,
    locked: Boolean,
    l10n: AppStrings,
    bloc: SourcesBloc,
    onAddRepo: (SourceEcosystem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ecosystems = SourceEcosystem.entries.filter {
        it in snapshot.presentEcosystems &&
            (ecosystemFilter == null || ecosystemFilter == it)
    }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<Pair<SourceEcosystem, String>?>(null) }
    val extensionIndexes = remember { mutableStateMapOf<String, IndexState<AniyomiRepoEntry>>() }
    val lnReaderIndexes = remember { mutableStateMapOf<String, IndexState<LnReaderPluginMeta>>() }

    // Lazily fetch the index of an expanded Aniyomi/Mihon/LNReader repo.
    LaunchedEffect(expandedKey) {
        val key = expandedKey ?: return@LaunchedEffect
        val parts = key.split(":", limit = 2)
        if (parts.size != 2) return@LaunchedEffect
        val ecosystem = SourceEcosystem.entries.firstOrNull { it.name == parts[0] }
            ?: return@LaunchedEffect
        val url = parts[1]
        when (ecosystem) {
            SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON -> {
                if (extensionIndexes[key] is IndexState.Loaded) return@LaunchedEffect
                extensionIndexes[key] = IndexState.Loading
                extensionIndexes[key] = try {
                    IndexState.Loaded(bloc.fetchExtensionIndex(ecosystem, url))
                } catch (e: Throwable) {
                    IndexState.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
            SourceEcosystem.LNREADER -> {
                if (lnReaderIndexes[key] is IndexState.Loaded) return@LaunchedEffect
                lnReaderIndexes[key] = IndexState.Loading
                lnReaderIndexes[key] = try {
                    IndexState.Loaded(bloc.fetchLnReaderIndex(url))
                } catch (e: Throwable) {
                    IndexState.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
            else -> Unit
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (ecosystems.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Add,
                message = l10n.noSourcesInstalled,
            )
            return@Column
        }
        for (ecosystem in ecosystems) {
            val repos = snapshot.repos.filter { it.ecosystem == ecosystem }
            SourcesSectionHeader(
                title = ecosystemTitle(ecosystem, l10n),
                count = repos.size,
                expanded = true,
                onToggle = {},
            )
            if (ecosystem == SourceEcosystem.NUVIO && snapshot.nuvioRepos.isNotEmpty()) {
                NuvioGlobalToggle(snapshot, locked, l10n, bloc)
                Spacer(Modifier.height(12.dp))
            }
            if (repos.isEmpty() && ecosystem != SourceEcosystem.STREMIO) {
                Text(
                    text = when (ecosystem) {
                        SourceEcosystem.ANIYOMI -> l10n.noAniyomiReposAddedYetNTapAddAniyomiRepoToAddOne
                        SourceEcosystem.MIHON -> l10n.noMihonReposAddedYetNTapAddMihonRepoToAddOne
                        SourceEcosystem.CLOUDSTREAM ->
                            l10n.noCloudStreamReposAddedYetTap(l10n.addCloudStreamRepo)
                        else -> l10n.noReposAddedYetTap(l10n.addRepo)
                    },
                    style = AppText.caption,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            for (repo in repos) {
                val key = "${ecosystem.name}:${repo.url}"
                RepoCard(
                    repo = repo,
                    expanded = expandedKey == key,
                    busy = repo.url in busyKeys,
                    locked = locked,
                    l10n = l10n,
                    onToggleExpand = {
                        expandedKey = if (expandedKey == key) null else key
                    },
                    onRefresh = { bloc.add(SourcesEvent.RepoRefreshed(ecosystem, repo.url)) },
                    onRemove = { removeTarget = ecosystem to repo.url },
                    onUpdateAll = if (ecosystem == SourceEcosystem.ZANGETSU && repo.updateCount > 0) {
                        { bloc.add(SourcesEvent.ZangetsuRepoUpdated(repo.url)) }
                    } else {
                        null
                    },
                ) {
                    RepoAvailableSources(
                        ecosystem = ecosystem,
                        repo = repo,
                        snapshot = snapshot,
                        query = query,
                        busyKeys = busyKeys,
                        locked = locked,
                        l10n = l10n,
                        bloc = bloc,
                        extensionIndex = extensionIndexes[key],
                        lnReaderIndex = lnReaderIndexes[key],
                        onRetryIndex = {
                            extensionIndexes.remove(key)
                            lnReaderIndexes.remove(key)
                            expandedKey = null
                            expandedKey = key
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (ecosystem == SourceEcosystem.STREMIO) {
                Text(
                    text = l10n.pasteInARepositoryLink,
                    style = AppText.caption,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(
                onClick = { onAddRepo(ecosystem) },
                enabled = !locked,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = AppColors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when (ecosystem) {
                        SourceEcosystem.ZANGETSU -> l10n.addZangetsuRepo
                        SourceEcosystem.CLOUDSTREAM -> l10n.addCloudStreamRepo
                        SourceEcosystem.ANIYOMI -> l10n.addAniyomiRepo
                        SourceEcosystem.MIHON -> l10n.addMihonRepo
                        SourceEcosystem.LNREADER -> l10n.addNovelRepo
                        SourceEcosystem.NUVIO -> l10n.nuvioAddRepository
                        SourceEcosystem.MANGAYOMI, SourceEcosystem.STREMIO -> l10n.addRepository
                    },
                    style = AppText.button.copy(color = AppColors.accent),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    removeTarget?.let { (ecosystem, url) ->
        ConfirmSourceDialog(
            title = l10n.removeRepository,
            message = when (ecosystem) {
                SourceEcosystem.ZANGETSU, SourceEcosystem.ANIYOMI,
                SourceEcosystem.MIHON, SourceEcosystem.LNREADER,
                -> l10n.alreadyInstalledSourcesStay
                else -> l10n.removeThisRepositoryAndItsSources
            },
            confirmLabel = l10n.removeRepo,
            l10n = l10n,
            onDismiss = { removeTarget = null },
            onConfirm = {
                bloc.add(SourcesEvent.RepoRemoved(ecosystem, url))
                removeTarget = null
            },
        )
    }
}

@Composable
private fun NuvioGlobalToggle(
    snapshot: SourcesSnapshot,
    locked: Boolean,
    l10n: AppStrings,
    bloc: SourcesBloc,
) {
    SourcesCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = l10n.nuvioGlobalToggle,
                    style = AppText.headline.copy(fontSize = 15.sp),
                )
                Text(text = l10n.nuvioGlobalToggleSubtitle, style = AppText.caption)
            }
            Switch(
                checked = snapshot.nuvioGlobalEnabled,
                onCheckedChange = { enabled -> bloc.setNuvioGlobalEnabled(enabled) },
                enabled = !locked,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppColors.accent,
                    uncheckedThumbColor = AppColors.textSecondary,
                    uncheckedTrackColor = AppColors.surface2,
                    uncheckedBorderColor = AppColors.hairline,
                ),
            )
        }
    }
}

@Composable
private fun RepoCard(
    repo: SourceRepoRow,
    expanded: Boolean,
    busy: Boolean,
    locked: Boolean,
    l10n: AppStrings,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
    onUpdateAll: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    SourcesCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 16.dp, top = 12.dp, end = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = repo.name,
                        style = AppText.headline.copy(fontSize = 15.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (repo.updateCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        SourceBadge(l10n.nUpdatesAvailable(repo.updateCount))
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOfNotNull(
                        if (repo.sourceCount > 0) l10n.sourcesCount(repo.sourceCount) else null,
                        repo.detail.takeIf { it.isNotEmpty() && it != repo.name },
                    ).joinToString(" · "),
                    style = AppText.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                CircularProgressIndicator(
                    color = AppColors.accent,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                if (onUpdateAll != null) {
                    Button(
                        onClick = onUpdateAll,
                        enabled = !locked,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.accent,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(text = l10n.update, style = AppText.button)
                    }
                }
                IconButton(onClick = onRefresh, enabled = !locked) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = l10n.refresh,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onRemove, enabled = !locked) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = l10n.removeRepo,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(20.dp),
            )
        }
        if (expanded) {
            SourceRowDivider()
            content()
        }
    }
}

/** Available (installable) sources inside an expanded repo card. */
@Composable
private fun RepoAvailableSources(
    ecosystem: SourceEcosystem,
    repo: SourceRepoRow,
    snapshot: SourcesSnapshot,
    query: String,
    busyKeys: Set<String>,
    locked: Boolean,
    l10n: AppStrings,
    bloc: SourcesBloc,
    extensionIndex: IndexState<AniyomiRepoEntry>?,
    lnReaderIndex: IndexState<LnReaderPluginMeta>?,
    onRetryIndex: () -> Unit,
) {
    val q = query.trim().lowercase(Locale.ROOT)
    fun matches(name: String, lang: String = ""): Boolean =
        q.isEmpty() || name.lowercase(Locale.ROOT).contains(q) ||
            lang.trim().lowercase(Locale.ROOT) == q

    when (ecosystem) {
        SourceEcosystem.ZANGETSU -> {
            val providerRepo = snapshot.zangetsuRepos.firstOrNull { it.url == repo.url }
            val sources = providerRepo?.sources?.filter { matches(it.name, it.lang) }
                ?: emptyList()
            if (sources.isEmpty()) {
                RepoEmptyText(l10n.noSourcesInThisRepo)
            }
            sources.forEachIndexed { index, source ->
                if (index > 0) SourceRowDivider()
                val key = ProviderRegistry.providerKey(repo.url, source.id)
                val installedRow = snapshot.installed.firstOrNull { it.actionKey == key }
                AvailableSourceRow(
                    name = source.name,
                    subtitle = listOfNotNull(
                        source.type,
                        source.lang.takeIf { it.isNotEmpty() },
                        "v${source.version}",
                    ).joinToString(" · "),
                    iconUrl = providerRepo?.let {
                        com.example.core.provider.ProviderReposRegistry
                            .resolveLogoUrl(it, source)
                    },
                    installed = installedRow != null && !installedRow.hasUpdate,
                    hasUpdate = installedRow?.hasUpdate == true,
                    busy = key in busyKeys,
                    locked = locked,
                    l10n = l10n,
                    onInstall = {
                        if (providerRepo != null) {
                            if (installedRow?.hasUpdate == true) {
                                bloc.add(SourcesEvent.ZangetsuSourceUpdated(key))
                            } else {
                                bloc.add(
                                    SourcesEvent.ZangetsuSourceInstalled(providerRepo, source),
                                )
                            }
                        }
                    },
                )
            }
        }
        SourceEcosystem.CLOUDSTREAM -> {
            val group = snapshot.cloudStreamGroups.firstOrNull { it.url == repo.url }
            val catalog = group?.catalog?.filter { matches(it.name, it.language ?: "") }
                ?: emptyList()
            if (catalog.isEmpty()) {
                RepoEmptyText(l10n.noInstallableSourcesFoundInThisRepo)
            }
            catalog.forEachIndexed { index, plugin ->
                if (index > 0) SourceRowDivider()
                val installed = group?.sources?.any {
                    it.sourcePlugin?.substringBefore('@') == plugin.internalName
                } == true
                AvailableSourceRow(
                    name = plugin.name,
                    subtitle = listOfNotNull(
                        plugin.language,
                        "v${plugin.version}",
                        plugin.tvTypes.joinToString(", ").takeIf { it.isNotEmpty() },
                    ).joinToString(" · "),
                    iconUrl = plugin.iconUrl,
                    installed = installed,
                    hasUpdate = false,
                    busy = plugin.internalName in busyKeys,
                    locked = locked,
                    l10n = l10n,
                    onInstall = {
                        bloc.add(
                            SourcesEvent.CloudStreamPluginInstalled(plugin, repo.url),
                        )
                    },
                )
            }
        }
        SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON -> {
            when (extensionIndex) {
                null, IndexState.Loading -> RepoLoadingRow(l10n.loading)
                is IndexState.Failed -> SourcesErrorBanner(
                    message = extensionIndex.message,
                    retryLabel = l10n.retry,
                    onRetry = onRetryIndex,
                    modifier = Modifier.padding(12.dp),
                )
                is IndexState.Loaded -> {
                    val entries = extensionIndex.items.filter { matches(it.name, it.lang) }
                    if (entries.isEmpty()) RepoEmptyText(l10n.noExtensionsFoundInThisRepo)
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) SourceRowDivider()
                        val installed = snapshot.installed.any {
                            it.ecosystem == ecosystem && it.actionKey == entry.pkg
                        }
                        AvailableSourceRow(
                            name = entry.name,
                            subtitle = listOfNotNull(
                                entry.lang.takeIf { it.isNotEmpty() },
                                "v${entry.version}",
                                entry.sources.size.takeIf { it > 0 }
                                    ?.let { l10n.sourcesCount(it) },
                            ).joinToString(" · "),
                            iconUrl = entry.iconUrl,
                            installed = installed,
                            hasUpdate = false,
                            busy = entry.pkg in busyKeys,
                            locked = locked,
                            l10n = l10n,
                            onInstall = {
                                bloc.add(SourcesEvent.ExtensionInstalled(ecosystem, entry))
                            },
                        )
                    }
                }
            }
        }
        SourceEcosystem.LNREADER -> {
            when (lnReaderIndex) {
                null, IndexState.Loading -> RepoLoadingRow(l10n.loading)
                is IndexState.Failed -> SourcesErrorBanner(
                    message = lnReaderIndex.message,
                    retryLabel = l10n.retry,
                    onRetry = onRetryIndex,
                    modifier = Modifier.padding(12.dp),
                )
                is IndexState.Loaded -> {
                    val metas = lnReaderIndex.items.filter { matches(it.name, it.lang) }
                    if (metas.isEmpty()) RepoEmptyText(l10n.noSourcesInThisRepo)
                    metas.forEachIndexed { index, meta ->
                        if (index > 0) SourceRowDivider()
                        val installed = snapshot.installed.any {
                            it.ecosystem == SourceEcosystem.LNREADER &&
                                it.actionKey == meta.id
                        }
                        AvailableSourceRow(
                            name = meta.name,
                            subtitle = listOfNotNull(
                                meta.lang.takeIf { it.isNotEmpty() },
                                meta.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                                meta.site.takeIf { it.isNotEmpty() },
                            ).joinToString(" · "),
                            iconUrl = meta.iconUrl.takeIf { it.isNotEmpty() },
                            installed = installed,
                            hasUpdate = false,
                            busy = meta.id in busyKeys,
                            locked = locked,
                            l10n = l10n,
                            onInstall = {
                                bloc.add(SourcesEvent.LnReaderPluginInstalled(meta))
                            },
                        )
                    }
                }
            }
        }
        SourceEcosystem.MANGAYOMI -> {
            val catalogue = snapshot.mangayomiCatalogues.entries
                .firstOrNull { it.key.toString() == repo.url }?.value
                ?.filter { matches(it.name, it.language) }
                ?: emptyList()
            if (catalogue.isEmpty()) {
                RepoEmptyText(l10n.noSourcesInThisRepoYet)
            }
            catalogue.forEachIndexed { index, source ->
                if (index > 0) SourceRowDivider()
                AvailableSourceRow(
                    name = source.name,
                    subtitle = listOfNotNull(
                        source.language.takeIf { it.isNotEmpty() },
                        source.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                    ).joinToString(" · "),
                    iconUrl = source.iconUrl?.toString(),
                    installed = source.key in snapshot.mangayomiInstalledKeys,
                    hasUpdate = snapshot.installed.any {
                        it.actionKey == source.key && it.hasUpdate
                    },
                    busy = source.key in busyKeys,
                    locked = locked,
                    l10n = l10n,
                    onInstall = {
                        bloc.add(SourcesEvent.MangayomiSourceInstalled(source))
                    },
                )
            }
        }
        SourceEcosystem.NUVIO -> {
            val scrapers = snapshot.nuvioScrapers
                .filter { it.repoUrl == repo.url && matches(it.name) }
            if (scrapers.isEmpty()) RepoEmptyText(l10n.nuvioRepoEmpty)
            scrapers.forEachIndexed { index, scraper ->
                if (index > 0) SourceRowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SourceIconTile(name = scraper.name, icon = scraper.logo, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = scraper.name,
                            style = AppText.headline.copy(fontSize = 15.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                scraper.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                                scraper.supportedTypes.joinToString(", ")
                                    .takeIf { it.isNotEmpty() },
                            ).joinToString(" · "),
                            style = AppText.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = scraper.enabled,
                        onCheckedChange = { enabled ->
                            bloc.add(
                                SourcesEvent.SourceEnabledToggled(
                                    row = InstalledSourceRow(
                                        id = scraper.uid,
                                        name = scraper.name,
                                        ecosystem = SourceEcosystem.NUVIO,
                                        subtitle = "",
                                        enabled = scraper.enabled,
                                        actionKey = scraper.uid,
                                    ),
                                    enabled = enabled,
                                ),
                            )
                        },
                        enabled = !locked,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AppColors.accent,
                            uncheckedThumbColor = AppColors.textSecondary,
                            uncheckedTrackColor = AppColors.surface2,
                            uncheckedBorderColor = AppColors.hairline,
                        ),
                    )
                }
            }
        }
        SourceEcosystem.STREMIO -> Unit // addons are managed from Installed
    }
}

@Composable
private fun AvailableSourceRow(
    name: String,
    subtitle: String,
    iconUrl: String?,
    installed: Boolean,
    hasUpdate: Boolean,
    busy: Boolean,
    locked: Boolean,
    l10n: AppStrings,
    onInstall: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceIconTile(name = name, icon = iconUrl, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = AppText.headline.copy(
                    fontSize = 15.sp,
                    fontWeight = if (installed) FontWeight.W600 else null,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            busy -> CircularProgressIndicator(
                color = AppColors.accent,
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            installed && !hasUpdate -> InstalledCheckBadge(l10n.installed)
            else -> Button(
                onClick = onInstall,
                enabled = !locked,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (hasUpdate) l10n.update else l10n.install,
                    style = AppText.button,
                )
            }
        }
    }
}

@Composable
private fun RepoEmptyText(message: String) {
    Text(
        text = message,
        style = AppText.caption,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun RepoLoadingRow(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            color = AppColors.accent,
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(text = message, style = AppText.caption)
    }
}
