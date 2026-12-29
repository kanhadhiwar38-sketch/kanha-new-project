/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/settings/settings_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.AppConfig
import com.example.core.di.sl
import com.example.core.download.DownloadPrefs
import com.example.core.download.downloadDestinationLabel
import com.example.core.locale.LocaleController
import com.example.core.locale.appStrings
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PlayerUiConstants
import com.example.core.privacy.IncognitoMode
import com.example.core.profiles.ViewerProfileStore
import com.example.core.provider.ProviderRegistry
import com.example.core.theme.ThemeController
import com.example.core.tracker.TrackerHub
import com.example.core.ui.FloatingGlassCircleButton
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsPresentationHelper
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import com.example.features.auth.AuthCubit
import java.util.Locale
import kotlinx.coroutines.launch

private data class SettingsHomeItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String?,
    val keywords: String,
    val groupLabel: String,
    val iconAccent: Boolean = false,
    val action: () -> Unit,
)

/**
 * Phone settings home (Profile tab). Rows that are not [SettingsPageId] pages
 * (profiles / account / connected services / stats / history / notifications)
 * get their own callbacks; every other row routes through [onOpenPage].
 */
@Composable
fun SettingsHomeScreen(
    onOpenPage: (SettingsPageId) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenConnectedServices: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenNotifications: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    fun closeSearch() {
        searching = false
        query = ""
    }
    BackHandler(enabled = searching) { closeSearch() }

    val incognito by IncognitoMode.notifier.collectAsState()
    // Re-read subtitles when theme / language change underneath us.
    ThemeController.revision.collectAsState()
    LocaleController.revision.collectAsState()

    val groups = settingsHomeGroups(
        onOpenPage = onOpenPage,
        onOpenProfiles = onOpenProfiles,
        onOpenAccount = onOpenAccount,
        onOpenConnectedServices = onOpenConnectedServices,
        onOpenStats = onOpenStats,
        onOpenHistory = onOpenHistory,
        onOpenNotifications = onOpenNotifications,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        SettingsHomeHeader(
            searching = searching,
            query = query,
            onQueryChange = { query = it },
            incognito = incognito,
            onToggleIncognito = { scope.launch { IncognitoMode.set(!incognito) } },
            onOpenSearch = { searching = true },
            onCloseSearch = { closeSearch() },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            val trimmed = query.trim()
            if (searching && trimmed.isNotEmpty()) {
                SettingsSearchResults(
                    items = groups.flatMap { it.second },
                    query = trimmed,
                )
            } else {
                groups.forEach { (label, items) ->
                    SettingsSectionLabel(label = label)
                    SettingsCard(
                        children = items.map { item ->
                            {
                                SettingsTile(
                                    icon = item.icon,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    iconAccent = item.iconAccent,
                                    onClick = item.action,
                                )
                            }
                        },
                    )
                }
            }
            // Clearance for the floating dock.
            Spacer(modifier = Modifier.height(110.dp))
        }
    }
}

@Composable
private fun SettingsHomeHeader(
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    incognito: Boolean,
    onToggleIncognito: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = SettingsPresentationHelper.accent(scheme.background)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searching) {
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(SettingsPresentationHelper.cardColor())
                    .border(1.dp, SettingsPresentationHelper.borderColor(), RoundedCornerShape(999.dp))
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.settings_search_hint),
                            style = TextStyle(
                                color = scheme.onSurface.copy(alpha = 0.45f),
                                fontSize = 15.5.sp,
                            ),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 15.5.sp),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onQueryChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = scheme.onSurface.copy(alpha = 0.58f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            FloatingGlassCircleButton(
                icon = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cancel),
                onClick = onCloseSearch,
                size = 44.dp,
            )
        } else {
            Text(
                text = stringResource(R.string.settings_title),
                style = TextStyle(
                    color = scheme.onSurface,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                ),
                modifier = Modifier.weight(1f),
            )
            FloatingGlassCircleButton(
                icon = Icons.Outlined.VisibilityOff,
                contentDescription = stringResource(R.string.incognito_mode),
                onClick = onToggleIncognito,
                iconColor = if (incognito) accent else scheme.onSurface,
                size = 44.dp,
            )
            Spacer(modifier = Modifier.width(10.dp))
            FloatingGlassCircleButton(
                icon = Icons.Outlined.Search,
                contentDescription = stringResource(R.string.settings_search_hint),
                onClick = onOpenSearch,
                iconColor = accent,
                size = 44.dp,
            )
        }
    }
}

@Composable
private fun SettingsSearchResults(items: List<SettingsHomeItem>, query: String) {
    val q = query.lowercase()
    val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val results = items.withIndex()
        .filter { (_, item) ->
            val haystack = "${item.title} ${item.keywords} ${item.groupLabel}".lowercase()
            tokens.all { it in haystack }
        }
        .sortedWith(
            compareBy(
                { (_, item) ->
                    val title = item.title.lowercase()
                    when {
                        title == q -> 0
                        title.startsWith(q) -> 1
                        q in title -> 2
                        else -> 3
                    }
                },
                { (index, _) -> index },
            ),
        )
        .map { it.value }

    if (results.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.settings_no_match, query),
                style = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                    fontSize = 15.sp,
                ),
            )
        }
        return
    }
    Spacer(modifier = Modifier.height(14.dp))
    SettingsCard(
        children = results.map { item ->
            {
                SettingsTile(
                    icon = item.icon,
                    title = item.title,
                    subtitle = "${item.groupLabel} › ${item.title}",
                    iconAccent = item.iconAccent,
                    onClick = item.action,
                )
            }
        },
    )
}

/** Sections in Dart order, subtitles read from the real prefs/stores. */
@Composable
private fun settingsHomeGroups(
    onOpenPage: (SettingsPageId) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenConnectedServices: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenNotifications: () -> Unit,
): List<Pair<String, List<SettingsHomeItem>>> {
    val l10n = appStrings()
    val playback = remember { sl.getOrNull<PlaybackPrefs>() }
    val downloadPrefs = remember { DownloadPrefs() }

    val profileName = sl.getOrNull<ViewerProfileStore>()?.activeProfile?.name
    val authState = sl.getOrNull<AuthCubit>()?.state?.collectAsState()?.value
    val accountSubtitle = authState
        ?.takeIf { it.isLoggedIn }
        ?.displayName
        ?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.settings_sign_in_to_sync)
    val connectedCount = sl.getOrNull<TrackerHub>()?.connected?.size ?: 0
    val servicesSubtitle = if (connectedCount == 0) {
        stringResource(R.string.not_connected)
    } else {
        "$connectedCount · ${stringResource(R.string.connected)}"
    }
    val enabledSources = remember {
        sl.getOrNull<ProviderRegistry>()?.getAll()?.count { it.enabled }
    }
    val interfaceSubtitle = if (LocaleController.followsSystem) {
        stringResource(
            R.string.app_language_system_subtitle,
            LocaleController.nativeNameForDevice(Locale.getDefault()),
        )
    } else {
        LocaleController.nativeNameFor(LocaleController.tag) ?: LocaleController.tag
    }

    val accountGroup = SettingsGroup.ACCOUNT.label()
    val contentGroup = SettingsGroup.CONTENT.label()
    val personalisationGroup = SettingsGroup.PERSONALISATION.label()
    val readingGroup = SettingsGroup.READING.label()
    val playbackGroup = SettingsGroup.PLAYBACK.label()
    val generalGroup = SettingsGroup.GENERAL.label()

    return listOf(
        accountGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.Person,
                title = SettingsPageId.PROFILES.label(),
                subtitle = profileName,
                keywords = "profile kids switch user",
                groupLabel = accountGroup,
                action = onOpenProfiles,
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.ManageAccounts,
                title = SettingsPageId.ACCOUNT.label(),
                subtitle = accountSubtitle,
                keywords = "account sign in login sync backup",
                groupLabel = accountGroup,
                action = onOpenAccount,
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Link,
                title = SettingsPageId.SERVICES.label(),
                subtitle = servicesSubtitle,
                keywords = "anilist mal simkl tracker discord trakt connected services",
                groupLabel = accountGroup,
                action = onOpenConnectedServices,
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Bolt,
                title = "Stats",
                subtitle = "What you watched and read",
                keywords = "stats statistics watch time history activity",
                groupLabel = accountGroup,
                action = onOpenStats,
            ),
        ),
        contentGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.Dns,
                title = SettingsPageId.SOURCES.label(),
                subtitle = enabledSources?.let {
                    stringResource(R.string.providers_enabled_count, it.toString())
                },
                keywords = "sources providers extensions repos plugins",
                groupLabel = contentGroup,
                iconAccent = true,
                action = { onOpenPage(SettingsPageId.SOURCES) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.History,
                title = SettingsPageId.HISTORY.label(),
                subtitle = null,
                keywords = "history watched read continue",
                groupLabel = contentGroup,
                action = onOpenHistory,
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Download,
                title = SettingsPageId.DOWNLOADS.label(),
                subtitle = downloadDestinationLabel(
                    keepPrivate = downloadPrefs.keepPrivate,
                    locationLabel = downloadPrefs.locationLabel,
                    publicFallback = l10n.downloadsZangetsu,
                ),
                keywords = "downloads storage folder offline",
                groupLabel = contentGroup,
                action = { onOpenPage(SettingsPageId.DOWNLOADS) },
            ),
        ),
        personalisationGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.Palette,
                title = SettingsPageId.APPEARANCE.label(),
                subtitle = ThemeController.accentLabel,
                keywords = "appearance theme accent colour color dark mode",
                groupLabel = personalisationGroup,
                action = { onOpenPage(SettingsPageId.APPEARANCE) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.VideoSettings,
                title = SettingsPageId.PLAYER_APPEARANCE.label(),
                subtitle = playback?.let {
                    stringResource(
                        if (it.playerUiStyle == PlayerUiConstants.PLAYER_UI_GLASS_DOCK) {
                            R.string.player_ui_glass_dock
                        } else {
                            R.string.player_ui_classic
                        },
                    )
                },
                keywords = "player appearance ui style glass dock classic",
                groupLabel = personalisationGroup,
                action = { onOpenPage(SettingsPageId.PLAYER_APPEARANCE) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.DashboardCustomize,
                title = SettingsPageId.INTERFACE.label(),
                subtitle = interfaceSubtitle,
                keywords = "interface language locale navigation tabs dock layout",
                groupLabel = personalisationGroup,
                action = { onOpenPage(SettingsPageId.INTERFACE) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.ViewCarousel,
                title = SettingsPageId.POSTERS.label(),
                subtitle = null,
                keywords = "poster appearance artwork cards layout",
                groupLabel = personalisationGroup,
                action = { onOpenPage(SettingsPageId.POSTERS) },
            ),
        ),
        readingGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.MenuBook,
                title = SettingsPageId.MANGA.label(),
                subtitle = null,
                keywords = "manga reader pages direction",
                groupLabel = readingGroup,
                action = { onOpenPage(SettingsPageId.MANGA) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.AutoStories,
                title = SettingsPageId.NOVEL.label(),
                subtitle = null,
                keywords = "novel reader font text",
                groupLabel = readingGroup,
                action = { onOpenPage(SettingsPageId.NOVEL) },
            ),
        ),
        playbackGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.PlayCircle,
                title = SettingsPageId.PLAYBACK.label(),
                subtitle = playback?.let { speedLabel(it.defaultSpeed) },
                keywords = "playback speed quality autoplay skip",
                groupLabel = playbackGroup,
                action = { onOpenPage(SettingsPageId.PLAYBACK) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.TouchApp,
                title = SettingsPageId.PLAYER_GESTURES.label(),
                subtitle = playback?.let { "${it.doubleTapSeconds}s" },
                keywords = "gestures controls double tap seek brightness volume",
                groupLabel = playbackGroup,
                action = { onOpenPage(SettingsPageId.PLAYER_GESTURES) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Subtitles,
                title = SettingsPageId.SUBTITLES.label(),
                subtitle = playback?.let { subtitleLabel(it.subtitlePreference) },
                keywords = "subtitles captions language auto off",
                groupLabel = playbackGroup,
                action = { onOpenPage(SettingsPageId.SUBTITLES) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Memory,
                title = SettingsPageId.PLAYER_ENGINE.label(),
                subtitle = playback?.let { engineLabel(it) },
                keywords = "player engine mpv exo external decoder",
                groupLabel = playbackGroup,
                action = { onOpenPage(SettingsPageId.PLAYER_ENGINE) },
            ),
        ),
        generalGroup to listOf(
            SettingsHomeItem(
                icon = Icons.Outlined.Notifications,
                title = SettingsPageId.NOTIFICATIONS.label(),
                subtitle = null,
                keywords = "notifications alerts new episode",
                groupLabel = generalGroup,
                action = onOpenNotifications,
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Shield,
                title = SettingsPageId.PRIVACY.label(),
                subtitle = null,
                keywords = "privacy advanced incognito dns logs data",
                groupLabel = generalGroup,
                action = { onOpenPage(SettingsPageId.PRIVACY) },
            ),
            SettingsHomeItem(
                icon = Icons.Outlined.Info,
                title = SettingsPageId.ABOUT.label(),
                subtitle = "v${AppConfig.appVersion}",
                keywords = "about version update support",
                groupLabel = generalGroup,
                action = { onOpenPage(SettingsPageId.ABOUT) },
            ),
        ),
    )
}

private fun speedLabel(speed: Double): String {
    val trimmed = if (speed % 1.0 == 0.0) {
        String.format(Locale.US, "%.1f", speed)
    } else {
        String.format(Locale.US, "%.2f", speed).trimEnd('0')
    }
    return "$trimmed×"
}

@Composable
private fun subtitleLabel(preference: String): String = when {
    preference.isEmpty() -> stringResource(R.string.auto)
    preference == "off" -> stringResource(R.string.off)
    else -> Locale.forLanguageTag(preference)
        .getDisplayLanguage(Locale.ENGLISH)
        .takeIf { it.isNotBlank() && it != preference }
        ?: preference.uppercase()
}

private fun engineLabel(playback: PlaybackPrefs): String = when {
    playback.externalPlayerPackage.isEmpty() -> "mpv"
    playback.externalPlayerPackage == PlaybackPrefs.ANDROID_PLAYER_ID -> "Android Player"
    else -> playback.externalPlayerLabel.ifBlank { playback.externalPlayerPackage }
}
