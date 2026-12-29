/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/sources/sources_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.sources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.lnreader.LnReaderManager
import com.example.core.locale.appStrings
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mihon.MihonManager
import com.example.core.nuvio.NuvioManager
import com.example.core.playback.PinnedSources
import com.example.core.profiles.SOURCES_LOCKED_MESSAGE
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.ProviderRegistry
import com.example.core.provider.ProviderReposRegistry
import com.example.core.state.ActiveSourceCubit
import com.example.core.stremio.StremioManager
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.EmptyState
import com.example.core.ui.showAppToast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Providers screen — Dart `SourcesScreen` delegating to `ProvidersHubScreen`.
 *
 * The Dart hub pushes a dedicated screen per ecosystem; this port keeps the
 * hub header/counts and renders the ecosystems as filterable sections with
 * Installed / Repositories tabs on one screen, so the exact entry signature
 * (`onBack`, `onOpenSource`) is all the shell needs. Tapping an installed
 * source makes it active via [ActiveSourceCubit] and reports it through
 * [onOpenSource]; long-press (or the pin button) pins it in the picker.
 *
 * Not ported here (documented, not faked): per-source settings/prefs screens,
 * source health probing, language sheets, Nuvio tester/settings sheets, and
 * the TV-specific layouts — those need their own routes/sheets.
 */
@Composable
fun SourcesScreen(
    onBack: () -> Unit = {},
    onOpenSource: (String) -> Unit = {},
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val bloc = remember {
        SourcesBloc(
            scope = scope,
            strings = SourcesStrings(
                installed = { name -> l10n.installedName(name) },
                uninstalled = { name -> l10n.uninstalledName(name) },
                updated = { name -> l10n.updatedName(name) },
                updatedCount = { done, failed ->
                    l10n.updatedSourcesCount(done, if (failed > 0) " ($failed failed)" else "")
                },
                activeSource = { name -> l10n.activeSourceColon(name) },
                repoAdded = l10n.repoAdded,
                repoAddedWithSources = { count -> l10n.repoAddedWithSourcesAvailable(count) },
                addedCloudStream = { count -> l10n.addedCloudStreamSourcesCount(count) },
                repoRefreshed = l10n.nuvioRepoRefreshed,
                repoRemoved = l10n.removeRepository,
                lockedMessage = SOURCES_LOCKED_MESSAGE,
                unavailable = l10n.aniyomiIsnTAvailableOnThisDevice,
                repoNotFound = l10n.noSourcesInThisRepo,
                installFailed = l10n.installFailed(""),
            ),
        )
    }
    val uiState by bloc.state.collectAsState()
    val snapshot = uiState.snapshot

    val activeCubit = remember { sl.getOrNull<ActiveSourceCubit>() }
    val fallbackActiveFlow = remember { MutableStateFlow("") }
    val activeId by (activeCubit?.stateFlow ?: fallbackActiveFlow).collectAsState()
    val pinnedIds by PinnedSources.notifier.collectAsState()

    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var ecosystemFilter by remember { mutableStateOf<SourceEcosystem?>(null) }
    var addRepoFor by remember { mutableStateOf<SourceEcosystem?>(null) }
    var uninstallTarget by remember { mutableStateOf<InstalledSourceRow?>(null) }
    val collapsed = remember { mutableStateMapOf<SourceEcosystem, Boolean>() }

    BackHandler(onBack = onBack)

    LaunchedEffect(bloc) {
        bloc.add(SourcesEvent.Started)
        launch { runCatching { PinnedSources.init() } }
    }

    // Live refresh when any manager mutates (Dart ListenableBuilder merge).
    val aniRev = remember { sl.getOrNull<AniyomiManager>()?.revision }
    val csRev = remember { sl.getOrNull<CloudStreamManager>()?.revision }
    val mihonRev = remember { sl.getOrNull<MihonManager>()?.revision }
    val lnrRev = remember { sl.getOrNull<LnReaderManager>()?.revision }
    val mgRev = remember { sl.getOrNull<MangayomiManager>()?.revisionFlow }
    val nuvioRev = remember { sl.getOrNull<NuvioManager>()?.revisionFlow }
    val stremioRev = remember { sl.getOrNull<StremioManager>()?.revisionFlow }
    LaunchedEffect(aniRev, csRev, mihonRev, lnrRev, mgRev, nuvioRev, stremioRev) {
        listOfNotNull(aniRev, csRev, mihonRev, lnrRev, mgRev, nuvioRev, stremioRev)
            .forEach { flow ->
                launch {
                    var first = true
                    flow.collect {
                        if (first) {
                            first = false
                        } else {
                            bloc.refresh()
                        }
                    }
                }
            }
    }
    LaunchedEffect(Unit) {
        val registry = sl.getOrNull<ProviderRegistry>()
        val repos = sl.getOrNull<ProviderReposRegistry>()
        if (registry != null) launch { registry.watch().collect { bloc.refresh() } }
        if (repos != null) launch { repos.watch().collect { bloc.refresh() } }
    }

    // Transient notices -> toast (Dart snackbar via noticeSeq).
    LaunchedEffect(uiState.noticeSeq) {
        val notice = uiState.notice
        if (uiState.noticeSeq > 0 && !notice.isNullOrEmpty()) {
            showAppToast(context, notice)
        }
    }

    val activeName = snapshot.installed.firstOrNull { it.id == activeId }?.name
        ?: activeId.ifEmpty { l10n.noSourceLoaded }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            // Header (Dart floating glass app bar + hub header).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, top = 8.dp, end = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = l10n.back,
                        tint = AppColors.textPrimary,
                    )
                }
                Text(
                    text = l10n.providers,
                    style = AppText.largeTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 40.dp),
            ) {
                item(key = "hub-header") {
                    HubHeader(
                        total = snapshot.installed.size,
                        ecoCount = snapshot.presentEcosystems.size,
                        activeName = activeName,
                        totalUpdates = snapshot.totalUpdates,
                        l10n = l10n,
                    )
                    Spacer(Modifier.height(16.dp))
                }

                if (snapshot.locked && !snapshot.lockedBannerDismissed) {
                    item(key = "locked-banner") {
                        LockedSourcesBanner(
                            message = "This profile uses the main profile's sources. " +
                                "Turn off \"Use primary sources\" in Edit profile to keep your own.",
                            onDismiss = { bloc.add(SourcesEvent.LockedBannerDismissed) },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }

                val loadError = uiState.error ?: snapshot.loadErrors.firstOrNull()
                if (loadError != null) {
                    item(key = "error-banner") {
                        SourcesErrorBanner(
                            message = loadError,
                            retryLabel = l10n.retry,
                            onRetry = { bloc.refresh() },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }

                item(key = "search") {
                    SourcesSearchField(
                        query = query,
                        onQueryChange = { query = it },
                        hint = l10n.searchSources,
                    )
                    Spacer(Modifier.height(12.dp))
                }

                item(key = "ecosystem-filter") {
                    EcosystemFilterRow(
                        present = snapshot.presentEcosystems,
                        selected = ecosystemFilter,
                        counts = { snapshot.countFor(it) },
                        l10n = l10n,
                        onSelect = { ecosystemFilter = it },
                    )
                    Spacer(Modifier.height(8.dp))
                }

                item(key = "tabs") {
                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = Color.Transparent,
                        contentColor = AppColors.textPrimary,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                color = AppColors.accent,
                            )
                        },
                        divider = {},
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = {
                                Text(
                                    text = l10n.installed,
                                    style = AppText.button.copy(
                                        color = if (selectedTab == 0) {
                                            AppColors.textPrimary
                                        } else {
                                            AppColors.textSecondary
                                        },
                                    ),
                                )
                            },
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = {
                                Text(
                                    text = l10n.repositories,
                                    style = AppText.button.copy(
                                        color = if (selectedTab == 1) {
                                            AppColors.textPrimary
                                        } else {
                                            AppColors.textSecondary
                                        },
                                    ),
                                )
                            },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (uiState.status == SourcesStatus.INITIAL) {
                    item(key = "loading") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(color = AppColors.accent)
                            Spacer(Modifier.height(12.dp))
                            Text(text = l10n.loading, style = AppText.caption)
                        }
                    }
                } else if (selectedTab == 0) {
                    item(key = "installed-tab") {
                        InstalledTab(
                            snapshot = snapshot,
                            query = query,
                            ecosystemFilter = ecosystemFilter,
                            activeId = activeId,
                            pinnedIds = pinnedIds,
                            busyKeys = uiState.busyKeys,
                            collapsed = collapsed,
                            l10n = l10n,
                            onActivate = { row ->
                                bloc.add(SourcesEvent.SourceActivated(row))
                                if (row.ecosystem != SourceEcosystem.NUVIO) {
                                    onOpenSource(row.id)
                                }
                            },
                            onTogglePin = { row ->
                                bloc.add(SourcesEvent.SourcePinToggled(row))
                            },
                            onToggleEnabled = { row, enabled ->
                                bloc.add(SourcesEvent.SourceEnabledToggled(row, enabled))
                            },
                            onUpdate = { row ->
                                when (row.ecosystem) {
                                    SourceEcosystem.ZANGETSU -> bloc.add(
                                        SourcesEvent.ZangetsuSourceUpdated(row.actionKey),
                                    )
                                    SourceEcosystem.CLOUDSTREAM -> bloc.updateCloudStream(
                                        internalName = row.actionKey,
                                        repoUrl = row.repoUrl,
                                        displayName = row.name,
                                    )
                                    SourceEcosystem.MANGAYOMI -> {
                                        val source = snapshot.mangayomiCatalogues.values
                                            .flatten()
                                            .firstOrNull { it.key == row.actionKey }
                                        if (source != null) {
                                            bloc.add(
                                                SourcesEvent.MangayomiSourceInstalled(source),
                                            )
                                        }
                                    }
                                    SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON ->
                                        bloc.updateExtension(row.ecosystem, row.actionKey)
                                    else -> bloc.add(
                                        SourcesEvent.RepoRefreshed(row.ecosystem, row.repoUrl),
                                    )
                                }
                            },
                            onUninstall = { row -> uninstallTarget = row },
                            onBrowseRepos = { selectedTab = 1 },
                        )
                    }
                } else {
                    item(key = "repos-tab") {
                        RepositoriesTab(
                            snapshot = snapshot,
                            query = query,
                            ecosystemFilter = ecosystemFilter,
                            busyKeys = uiState.busyKeys,
                            locked = snapshot.locked,
                            l10n = l10n,
                            bloc = bloc,
                            onAddRepo = { ecosystem -> addRepoFor = ecosystem },
                        )
                    }
                }
            }
        }
    }

    addRepoFor?.let { ecosystem ->
        AddRepoDialog(
            title = when (ecosystem) {
                SourceEcosystem.ZANGETSU -> l10n.addZangetsuRepo
                SourceEcosystem.CLOUDSTREAM -> l10n.addCloudStreamRepo
                SourceEcosystem.ANIYOMI -> l10n.addAniyomiRepo
                SourceEcosystem.MIHON -> l10n.addMihonRepo
                SourceEcosystem.LNREADER -> l10n.addNovelRepo
                SourceEcosystem.NUVIO -> l10n.nuvioAddRepository
                SourceEcosystem.MANGAYOMI, SourceEcosystem.STREMIO -> l10n.addRepository
            },
            urlLabel = when (ecosystem) {
                SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON -> l10n.repoBaseUrl
                SourceEcosystem.NUVIO -> l10n.nuvioManifestUrlLabel
                else -> l10n.repoUrl
            },
            urlHint = when (ecosystem) {
                SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON -> l10n.repoBaseUrlHint
                SourceEcosystem.CLOUDSTREAM -> l10n.repoUrlOrShortcodeHint
                SourceEcosystem.NUVIO -> l10n.nuvioAddRepoHint
                else -> l10n.repoUrlHint
            },
            helperText = when (ecosystem) {
                SourceEcosystem.ZANGETSU -> l10n.pasteRepoIndexJsonUrl
                SourceEcosystem.CLOUDSTREAM -> l10n.pasteCloudStreamRepoUrlFull
                SourceEcosystem.ANIYOMI -> l10n.pasteRepoBaseUrlAniyomi
                SourceEcosystem.MIHON -> l10n.pasteRepoBaseUrlMihon
                SourceEcosystem.NUVIO -> l10n.nuvioRepoInstructions
                else -> l10n.pasteInARepositoryLink
            },
            showCustomName = ecosystem == SourceEcosystem.ZANGETSU,
            customNameLabel = l10n.customNameOptional,
            customNameHint = l10n.leaveBlankToUseTheRepoSOwnName,
            l10n = l10n,
            onDismiss = { addRepoFor = null },
            onSubmit = { url, customName ->
                bloc.add(SourcesEvent.RepoAdded(ecosystem, url, customName))
                addRepoFor = null
            },
        )
    }

    uninstallTarget?.let { row ->
        ConfirmSourceDialog(
            title = l10n.uninstallNameQuestion(row.name),
            message = l10n.thisRemovesTheSourceFromYourInstalledList,
            confirmLabel = l10n.uninstall,
            l10n = l10n,
            onDismiss = { uninstallTarget = null },
            onConfirm = {
                bloc.add(SourcesEvent.SourceUninstalled(row))
                uninstallTarget = null
            },
        )
    }
}

/** Dart `_HubHeader`: total count, ecosystem count, active source, updates. */
@Composable
private fun HubHeader(
    total: Int,
    ecoCount: Int,
    activeName: String,
    totalUpdates: Int,
    l10n: com.example.core.locale.AppStrings,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(AppColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Source,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = l10n.sourcesCount(total),
                style = AppText.headline.copy(fontSize = 18.sp),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "$ecoCount · ${l10n.activeSource}: $activeName",
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (totalUpdates > 0) {
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = AppColors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = l10n.nUpdatesAvailable(totalUpdates),
                        style = AppText.caption.copy(
                            color = AppColors.accent,
                            fontWeight = FontWeight.W600,
                        ),
                    )
                }
            }
        }
    }
}

/** Ecosystem filter chips (All + each registered ecosystem with its count). */
@Composable
private fun EcosystemFilterRow(
    present: Set<SourceEcosystem>,
    selected: SourceEcosystem?,
    counts: (SourceEcosystem) -> Int,
    l10n: com.example.core.locale.AppStrings,
    onSelect: (SourceEcosystem?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(l10n.all) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = AppColors.accent.copy(alpha = 0.16f),
                selectedLabelColor = AppColors.accent,
                containerColor = AppColors.surface,
                labelColor = AppColors.textSecondary,
            ),
        )
        for (ecosystem in SourceEcosystem.entries) {
            if (ecosystem !in present) continue
            FilterChip(
                selected = selected == ecosystem,
                onClick = {
                    onSelect(if (selected == ecosystem) null else ecosystem)
                },
                label = {
                    Text("${ecosystemTitle(ecosystem, l10n)} · ${counts(ecosystem)}")
                },
                leadingIcon = {
                    Icon(
                        imageVector = ecosystemIcon(ecosystem),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AppColors.accent.copy(alpha = 0.16f),
                    selectedLabelColor = AppColors.accent,
                    containerColor = AppColors.surface,
                    labelColor = AppColors.textSecondary,
                ),
            )
        }
    }
}

/**
 * Installed tab: pinned sources first, then one collapsible group per
 * ecosystem (Dart `_AniyomiInstalledGroup` pattern for every ecosystem).
 */
@Composable
private fun InstalledTab(
    snapshot: SourcesSnapshot,
    query: String,
    ecosystemFilter: SourceEcosystem?,
    activeId: String,
    pinnedIds: List<String>,
    busyKeys: Set<String>,
    collapsed: MutableMap<SourceEcosystem, Boolean>,
    l10n: com.example.core.locale.AppStrings,
    onActivate: (InstalledSourceRow) -> Unit,
    onTogglePin: (InstalledSourceRow) -> Unit,
    onToggleEnabled: (InstalledSourceRow, Boolean) -> Unit,
    onUpdate: (InstalledSourceRow) -> Unit,
    onUninstall: (InstalledSourceRow) -> Unit,
    onBrowseRepos: () -> Unit,
) {
    val filtered = snapshot.installed.filter { row ->
        (ecosystemFilter == null || row.ecosystem == ecosystemFilter) &&
            sourceSearchMatches(query, row)
    }

    if (snapshot.installed.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.Source,
            message = l10n.noSourcesInstalledYet,
            actionLabel = l10n.browseRepositories,
            onAction = onBrowseRepos,
        )
        return
    }
    if (filtered.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.Source,
            message = if (query.isNotBlank()) {
                l10n.noInstalledProvidersMatchQuery(query.trim())
            } else {
                l10n.noSourcesInstalled
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        val pinned = filtered.filter { it.id in pinnedIds }
        if (pinned.isNotEmpty() && ecosystemFilter == null) {
            SourcesSectionHeader(
                title = l10n.pinned,
                count = pinned.size,
                expanded = true,
                onToggle = {},
            )
            SourcesCard {
                pinned.forEachIndexed { index, row ->
                    if (index > 0) SourceRowDivider()
                    InstalledRow(
                        row, activeId, pinnedIds, busyKeys, snapshot.locked, l10n,
                        onActivate, onTogglePin, onToggleEnabled, onUpdate, onUninstall,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        for (ecosystem in SourceEcosystem.entries) {
            val rows = filtered.filter { it.ecosystem == ecosystem }
            if (rows.isEmpty()) continue
            val expanded = collapsed[ecosystem] != true
            SourcesSectionHeader(
                title = ecosystemTitle(ecosystem, l10n),
                count = rows.size,
                expanded = expanded,
                onToggle = { collapsed[ecosystem] = expanded },
            )
            if (expanded) {
                SourcesCard {
                    rows.forEachIndexed { index, row ->
                        if (index > 0) SourceRowDivider()
                        InstalledRow(
                            row, activeId, pinnedIds, busyKeys, snapshot.locked, l10n,
                            onActivate, onTogglePin, onToggleEnabled, onUpdate, onUninstall,
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onBrowseRepos)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = l10n.browseRepositories,
                style = AppText.body.copy(color = AppColors.accent),
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun InstalledRow(
    row: InstalledSourceRow,
    activeId: String,
    pinnedIds: List<String>,
    busyKeys: Set<String>,
    locked: Boolean,
    l10n: com.example.core.locale.AppStrings,
    onActivate: (InstalledSourceRow) -> Unit,
    onTogglePin: (InstalledSourceRow) -> Unit,
    onToggleEnabled: (InstalledSourceRow, Boolean) -> Unit,
    onUpdate: (InstalledSourceRow) -> Unit,
    onUninstall: (InstalledSourceRow) -> Unit,
) {
    InstalledSourceRowUi(
        row = row,
        active = row.id == activeId,
        pinned = row.id in pinnedIds,
        busy = row.actionKey in busyKeys || row.id in busyKeys,
        locked = locked,
        l10n = l10n,
        onActivate = { onActivate(row) },
        onTogglePin = { onTogglePin(row) },
        onToggleEnabled = { enabled -> onToggleEnabled(row, enabled) },
        onUpdate = if (row.hasUpdate) ({ onUpdate(row) }) else null,
        onUninstall = if (row.ecosystem == SourceEcosystem.NUVIO) {
            null
        } else {
            { onUninstall(row) }
        },
    )
}
