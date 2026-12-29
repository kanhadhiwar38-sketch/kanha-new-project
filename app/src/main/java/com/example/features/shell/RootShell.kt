/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/root_shell.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.playback.MyListStore
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.profilePhotoForFace
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.DockScrollCollapse
import com.example.core.ui.DockTab
import com.example.core.ui.DockVisibility
import com.example.core.ui.FakeFrost
import com.example.core.ui.GlobalMessenger
import com.example.core.ui.InkSlashController
import com.example.core.ui.InkSlashOverlay
import com.example.core.ui.NavPrefs
import com.example.core.ui.TabletColumn
import com.example.core.ui.liquidNavGlassSettings
import com.example.core.zmode.StreamKind
import com.example.core.zmode.ZModePrefs
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.launch

/**
 * Resolves the localized dock label for [DockTab].
 */
@Composable
fun DockTab.localizedLabel(): String {
    val l10n = appStrings()
    return when (this) {
        DockTab.HOME -> l10n.home
        DockTab.MY_LIST -> l10n.myList
        DockTab.PROFILE -> l10n.profile
        DockTab.DOWNLOADS -> l10n.downloads
        DockTab.HISTORY -> l10n.history
        DockTab.SEARCH -> l10n.search
        DockTab.SOURCES -> l10n.sources
    }
}

@Composable
fun RootShell(
    onOpenProfileSwitcher: () -> Unit = {},
    onOpenSourcesTv: () -> Unit = {},
    onOpenLoginTv: () -> Unit = {},
    onModeChanged: (ContentMode) -> Unit = {},
    pageContent: @Composable (tab: DockTab, searchFocusSignal: State<Int>) -> Unit,
) {
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    if (isTv) {
        RootShellTv(
            onOpenProfileSwitcher = onOpenProfileSwitcher,
            onOpenSources = onOpenSourcesTv,
            onOpenLogin = onOpenLoginTv,
            pageContent = { index, menuOpen, searchFocusSignal ->
                val tab = when (index) {
                    0 -> DockTab.HOME
                    1 -> DockTab.SEARCH
                    2 -> DockTab.MY_LIST
                    3 -> DockTab.DOWNLOADS
                    4 -> DockTab.HISTORY
                    else -> DockTab.PROFILE
                }
                pageContent(tab, searchFocusSignal)
            },
        )
        return
    }

    val l10n = appStrings()
    val context = LocalContext.current
    val navPrefs = remember { sl.getOrNull<NavPrefs>() }
    val navRevision = navPrefs?.revision?.collectAsState()?.value ?: 0
    val visibleTabs = remember(navRevision) {
        navPrefs?.tabs ?: listOf(DockTab.HOME, DockTab.MY_LIST, DockTab.PROFILE)
    }
    val initialTab = remember {
        val start = navPrefs?.startTab ?: DockTab.HOME
        if (start in visibleTabs) start else visibleTabs.first()
    }
    var selectedTab by remember { mutableStateOf(initialTab) }
    LaunchedEffect(visibleTabs) {
        if (selectedTab !in visibleTabs) selectedTab = visibleTabs.first()
    }

    val dockHiddenBySection by DockVisibility.dockHiddenBySection.collectAsState()
    val shellBackIntercepted by DockVisibility.shellBackIntercepted.collectAsState()
    val dockCollapsed by DockVisibility.dockCollapsedByScroll.collectAsState()
    var modeBarOpen by remember { mutableStateOf(false) }
    val searchFocusSignal = remember { mutableIntStateOf(0) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    val currentMode = sl.getOrNull<ContentModeCubit>()?.stateFlow?.collectAsState()?.value ?: ContentMode.ANIME
    val zRevision by ZModePrefs.revision.collectAsState()
    val currentKind = remember(zRevision) { ZModePrefs.streamKind }
    val modesEnabled = remember(zRevision) { ZModePrefs.enabled }

    BackHandler(enabled = !shellBackIntercepted) {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2_000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackPressMs = now
            GlobalMessenger.showGlobalSnack(l10n.pressBackAgainToExit)
        }
    }

    suspend fun pickMode(mode: ContentMode, kind: StreamKind) {
        val choiceLabel = modeChoices.firstOrNull {
            it.mode == mode && (it.mode != ContentMode.ANIME || it.kind == kind)
        }?.labelProvider?.invoke(l10n) ?: l10n.modeAnime
        val sameMode = mode == currentMode && (mode != ContentMode.ANIME || kind == currentKind)
        val apply = suspend {
            ZModePrefs.setStreamKind(kind)
            sl.getOrNull<ContentModeCubit>()?.setMode(mode)
            onModeChanged(mode)
        }
        if (sameMode) {
            apply()
        } else {
            InkSlashController.play(
                label = choiceLabel,
                onCovered = { apply() },
            )
        }
    }

    // Scroll-down collapses the dock to the icon pill, scroll-up/top
    // expands it again (Dart dock behaviour). Wired once here around the
    // active tab body so every tab's scroll container drives it;
    // keepDockExpanded opts out entirely.
    val dockCollapseConnection = remember(navPrefs) {
        DockScrollCollapse.nestedScrollConnection(
            enabledProvider = { !(navPrefs?.keepDockExpanded ?: false) },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(dockCollapseConnection),
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "shell_tab_content",
            ) { activeTab ->
                pageContent(activeTab, searchFocusSignal)
            }
        }

        if (!dockHiddenBySection) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(WindowInsets.navigationBars.asPaddingValues())
                    .padding(bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (modesEnabled) {
                    ModeBar(
                        open = modeBarOpen,
                        currentMode = currentMode,
                        currentKind = currentKind,
                        onPicked = { m, k ->
                            modeBarOpen = false
                            scope.launch { pickMode(m, k) }
                        },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }

                FloatingDockRow(
                    tabs = visibleTabs,
                    selectedTab = selectedTab,
                    collapsed = dockCollapsed && !(navPrefs?.keepDockExpanded ?: false),
                    modesEnabled = modesEnabled,
                    modeBarOpen = modeBarOpen,
                    modeIcon = iconForMode(currentMode, currentKind),
                    onSelectTab = { tab ->
                        if (tab == DockTab.SEARCH) searchFocusSignal.intValue++
                        if (tab != selectedTab) {
                            DockScrollCollapse.reset()
                            selectedTab = tab
                            if (tab == DockTab.MY_LIST && sl.isRegistered<MyListStore>()) {
                                scope.launch { sl<MyListStore>().pullFromCloud() }
                            }
                        }
                    },
                    onLongPressProfile = onOpenProfileSwitcher,
                    onExpandDock = { DockScrollCollapse.reset() },
                    onToggleModeBar = { modeBarOpen = !modeBarOpen },
                )
            }
        }

        // Mode-switch ink slash, above content and dock. Without this mount
        // InkSlashController.play() never fired onCovered and the first
        // mode pick was swallowed.
        InkSlashOverlay()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FloatingDockRow(
    tabs: List<DockTab>,
    selectedTab: DockTab,
    collapsed: Boolean,
    modesEnabled: Boolean,
    modeBarOpen: Boolean,
    modeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onSelectTab: (DockTab) -> Unit,
    onLongPressProfile: () -> Unit,
    onExpandDock: () -> Unit,
    onToggleModeBar: () -> Unit,
) {
    val navPrefs = remember { sl.getOrNull<NavPrefs>() }
    val glassTint = (navPrefs?.glassTint ?: NavPrefs.DEFAULT_GLASS_TINT).toFloat()
    val glassVisibility = (navPrefs?.glassVisibility ?: 0.0).toFloat()
    val glassBlur = navPrefs?.glassBlurEnabled ?: true
    val glass = remember(glassTint, glassVisibility, glassBlur) {
        liquidNavGlassSettings(
            tint = glassTint,
            extraBlur = glassBlur,
            glassVisibility = glassVisibility,
        )
    }

    if (collapsed) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            FakeFrost(
                shape = CircleShape,
                opacity = 0.72f,
                padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    .combinedClickable(onClick = onExpandDock)
                    .testTag("collapsed_dock_pill"),
            ) {
                DockTabIcon(tab = selectedTab, selected = true, color = AppColors.accent)
            }
        }
        return
    }

    TabletColumn(maxWidth = 544.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FakeFrost(
                shape = RoundedCornerShape(28.dp),
                opacity = glass.glassColor.alpha.coerceIn(0.45f, 0.92f),
                padding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .shadow(12.dp, RoundedCornerShape(28.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(28.dp))
                    .testTag("main_floating_dock"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        val isSelected = tab == selectedTab
                        val tint = if (isSelected) AppColors.accent else AppColors.textSecondary
                        val label = tab.localizedLabel()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    if (isSelected) AppColors.accent.copy(alpha = 0.14f)
                                    else Color.Transparent,
                                )
                                .combinedClickable(
                                    onClick = { onSelectTab(tab) },
                                    onLongClick = {
                                        if (tab == DockTab.PROFILE) onLongPressProfile()
                                    },
                                )
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                .testTag("dock_tab_${tab.wireName}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            DockTabIcon(tab = tab, selected = isSelected, color = tint)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = label,
                                style = AppText.caption.copy(
                                    color = tint,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (modesEnabled) {
                ModeFab(
                    open = modeBarOpen,
                    icon = modeIcon,
                    onTap = onToggleModeBar,
                )
            }
        }
    }
}

@Composable
private fun DockTabIcon(
    tab: DockTab,
    selected: Boolean,
    color: Color,
) {
    if (tab == DockTab.PROFILE) {
        val store = remember { sl.getOrNull<ViewerProfileStore>() }
        val activeProfile = store?.active?.collectAsState()?.value
        val accountPhoto = sl.getOrNull<AuthCubit>()?.state?.collectAsState()?.value?.avatarUrl
        val photoUrl = if (activeProfile != null) {
            profilePhotoForFace(activeProfile, accountPhoto)
        } else {
            accountPhoto
        }
        if (!photoUrl.isNullOrEmpty()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = tab.localizedLabel(),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 1.5.dp else 0.5.dp,
                        color = if (selected) AppColors.accent else Color.White.copy(alpha = 0.2f),
                        shape = CircleShape,
                    ),
            )
            return
        }
    }

    val glyph = dockGlyphFor(tab)
    if (glyph != null) {
        DockIcon(glyph = glyph, color = color, filled = selected, size = 23.dp)
        return
    }

    val vector = when (tab) {
        DockTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        DockTab.MY_LIST -> if (selected) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder
        DockTab.PROFILE -> if (selected) Icons.Rounded.Person else Icons.Outlined.PersonOutline
        DockTab.DOWNLOADS -> if (selected) Icons.Rounded.Download else Icons.Outlined.Download
        DockTab.HISTORY -> if (selected) Icons.Rounded.History else Icons.Outlined.History
        DockTab.SEARCH -> if (selected) Icons.Rounded.Search else Icons.Outlined.Search
        DockTab.SOURCES -> if (selected) Icons.Rounded.Explore else Icons.Outlined.Explore
    }
    Icon(
        imageVector = vector,
        contentDescription = tab.localizedLabel(),
        tint = color,
        modifier = Modifier.size(23.dp),
    )
}
