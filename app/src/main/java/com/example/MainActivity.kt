/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/main.dart (WatchApp shell + boot gate)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.core.di.sl
import com.example.core.locale.ProvideAppLocale
import com.example.core.models.MediaItem
import com.example.core.share.OpenLinkService
import com.example.core.theme.AppColors
import com.example.core.theme.ZangetsuTheme
import com.example.core.tracker.TrackerDeepLinkBus
import com.example.core.ui.DockTab
import com.example.features.detail.DetailScreen
import com.example.features.downloads.DownloadsScreen
import com.example.features.history.HistoryScreen
import com.example.features.home.HomeScreen
import com.example.core.announce.AnnouncementService
import com.example.core.announce.AnnouncementStore
import com.example.core.di.InjectorAppMode
import com.example.core.notify.SubscriptionChecker
import com.example.core.notify.SubscriptionStore
import com.example.features.announce.MaybeShowAnnouncement
import com.example.features.home.MyListScreen
import com.example.features.notify.SubscriptionsScreen
import com.example.features.onboarding.OnboardingScreen
import com.example.features.onboarding.SplashScreen
import com.example.features.profiles.ViewerProfilesScreen
import com.example.features.search.SearchScreen
import com.example.features.settings.SettingsHost
import com.example.features.shell.RootShell
import com.example.features.sources.SourcesScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "ZangetsuMain"
private const val PREFS = "zangetsu_boot"
private const val KEY_ONBOARDED = "onboarding_done"

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLink(intent?.data)
        setContent {
            ProvideAppLocale {
                ZangetsuTheme {
                    ZangetsuRootApp()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent.data)
    }

    /**
     * Dart: `app_links` stream in main.dart routes `zangetsu://anilist-auth`
     * (and mal/simkl/mangabaka) OAuth callbacks to the tracker layer and
     * `zangetsu://open` / `pair` links to [OpenLinkService].
     */
    private fun handleDeepLink(uri: Uri?) {
        if (uri == null) return
        when (uri.host) {
            "anilist-auth", "mal-auth", "simkl-auth", "mangabaka-auth" ->
                TrackerDeepLinkBus.emit(uri)
            else -> sl.getOrNull<OpenLinkService>()?.onUriReceived(uri)
        }
    }
}

private sealed interface BootState {
    data object Loading : BootState
    data object Onboarding : BootState
    data object Ready : BootState
    data class Failed(val message: String) : BootState
}

@Composable
private fun ZangetsuRootApp() {
    val context = LocalContext.current
    var boot by remember { mutableStateOf<BootState>(BootState.Loading) }

    LaunchedEffect(Unit) {
        boot = try {
            withContext(Dispatchers.IO) { bootstrapZangetsu(context) }
            val onboarded = context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ONBOARDED, false)
            if (onboarded) BootState.Ready else BootState.Onboarding
        } catch (t: Throwable) {
            Log.e(TAG, "Bootstrap failed", t)
            BootState.Failed(t.message ?: t.javaClass.simpleName)
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        when (val state = boot) {
            BootState.Loading -> SplashScreen()
            BootState.Onboarding -> OnboardingScreen(
                onDone = {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_ONBOARDED, true).apply()
                    boot = BootState.Ready
                },
            )
            BootState.Ready -> MainShell()
            is BootState.Failed -> BootErrorContent(state.message)
        }
    }
}

@Composable
private fun BootErrorContent(message: String) {
    // BootErrorScreen exists in features/onboarding; keep a minimal inline
    // fallback here so a bootstrap failure never leaves a blank screen.
    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        androidx.compose.material3.Text(
            text = message,
            color = AppColors.textSecondary,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun MainShell() {
    // Detail navigation stack (Dart: Navigator push of DetailScreen).
    var detailStack by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val openDetail: (MediaItem) -> Unit = { item -> detailStack = detailStack + item }
    var showSubscriptions by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    // Home floating-header shortcuts (Dart pushes these as routes over Home).
    var showSearch by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        sl.getOrNull<OpenLinkService>()?.markAppShellReady()
    }

    val currentDetail = detailStack.lastOrNull()
    if (currentDetail != null) {
        BackHandler { detailStack = detailStack.dropLast(1) }
        // A pushed detail is a fresh page (Dart Navigator.push): keying by
        // url+sourceId stops the previous title's remembered state —
        // logo, tab, sheets, toast — surviving into the next title that
        // happens to occupy the same composition slot.
        key(currentDetail.url + currentDetail.sourceId) {
            DetailScreen(
                item = currentDetail,
                onBack = { detailStack = detailStack.dropLast(1) },
                onOpenDetail = openDetail,
            )
        }
        return
    }

    // Announcement sheet on home (Dart: MaybeShowAnnouncement after shell ready).
    val announcementService = remember { sl.getOrNull<AnnouncementService>() }
    val announcementStore = remember { sl.getOrNull<AnnouncementStore>() }
    if (announcementService != null && announcementStore != null) {
        MaybeShowAnnouncement(
            service = announcementService,
            store = announcementStore,
            isTv = sl.getOrNull<InjectorAppMode>()?.isTv == true,
        )
    }

    if (showSubscriptions) {
        val subscriptionStore = remember { sl.getOrNull<SubscriptionStore>() }
        val checker = remember { sl.getOrNull<SubscriptionChecker>() }
        if (subscriptionStore != null && announcementStore != null && checker != null) {
            BackHandler { showSubscriptions = false }
            SubscriptionsScreen(
                subscriptionStore = subscriptionStore,
                announcementStore = announcementStore,
                subscriptionChecker = checker,
                isTv = sl.getOrNull<InjectorAppMode>()?.isTv == true,
                isSourceInstalled = { true },
                onOpenDetail = { item -> showSubscriptions = false; openDetail(item) },
                onOpenSources = { showSubscriptions = false; showSources = true },
                onBack = { showSubscriptions = false },
            )
            return
        }
    }
    if (showSources) {
        BackHandler { showSources = false }
        SourcesScreen(onBack = { showSources = false })
        return
    }
    if (showSearch) {
        BackHandler { showSearch = false }
        SearchScreen(
            onOpenDetail = { item -> showSearch = false; openDetail(item) },
            onBack = { showSearch = false },
        )
        return
    }
    if (showDownloads) {
        BackHandler { showDownloads = false }
        DownloadsScreen(
            onBack = { showDownloads = false },
            onOpenDetail = { item -> showDownloads = false; openDetail(item) },
        )
        return
    }
    if (showHistory) {
        BackHandler { showHistory = false }
        HistoryScreen(
            showBack = true,
            onOpenDetail = { item -> showHistory = false; openDetail(item) },
            onBack = { showHistory = false },
        )
        return
    }

    RootShell(
        pageContent = { tab, searchFocusSignal ->
            when (tab) {
                DockTab.HOME -> HomeScreen(
                    onOpenDetail = openDetail,
                    onOpenSearch = { showSearch = true },
                    onOpenDownloads = { showDownloads = true },
                    onOpenNotifications = { showSubscriptions = true },
                    onOpenHistory = { showHistory = true },
                )
                DockTab.MY_LIST -> MyListScreen(
                    onOpenDetail = { item, _ -> openDetail(item) },
                    onOpenSearch = { /* Search tab is in the dock */ },
                    onOpenLogin = { /* Auth flow wiring: profile tab */ },
                    onOpenSeries = { _, members -> members.firstOrNull()?.let(openDetail) },
                    onOpenArrangeTabs = { _, _, _ -> },
                )
                DockTab.SEARCH -> SearchScreen(
                    onOpenDetail = openDetail,
                    onBack = { },
                    focusSignal = searchFocusSignal.value,
                )
                DockTab.SOURCES -> SourcesScreen()
                DockTab.DOWNLOADS -> DownloadsScreen(onOpenDetail = openDetail)
                DockTab.HISTORY -> HistoryScreen(
                    showBack = false,
                    onOpenDetail = openDetail,
                )
                DockTab.PROFILE -> SettingsHost(
                    onOpenHistory = { showHistory = true },
                    onOpenNotifications = { showSubscriptions = true },
                )
            }
        },
    )
}
