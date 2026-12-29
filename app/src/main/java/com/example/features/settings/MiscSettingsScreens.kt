/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/poster_card_settings_screen.dart,
 * settings_privacy.dart, settings_about.dart, connected_services_screen.dart
 * and the Interface landing in settings_mobile.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-29), reviewed against core APIs.
 * Note: rows that only navigate to screens with no Kotlin counterpart yet
 * (contributors, donate, Discord settings, home rows, app face, DNS/proxy,
 * backup, logs, storage) are omitted rather than faked; every control below
 * reads and writes a real core pref or service.
 */
package com.example.features.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined._18UpRating
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LabelOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NoAdultContent
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AppConfig
import com.example.core.anilist.AniListService
import com.example.core.di.sl
import com.example.core.discord.DiscordRpc
import com.example.core.locale.AppLanguagePhoneSheet
import com.example.core.locale.appLanguageValueLabel
import com.example.core.locale.appStrings
import com.example.core.locale.localizedLabel
import com.example.core.playback.PosterBadgeStyle
import com.example.core.playback.PosterCardLayout
import com.example.core.playback.PosterCardSize
import com.example.core.playback.PosterTitlePlacement
import com.example.core.playback.PosterTitleStyle
import com.example.core.playback.SearchLayout
import com.example.core.playback.SearchPrefs
import com.example.core.poster_source.CustomPosterPrefs
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.poster_source.CustomPosterUrlResolver
import com.example.core.privacy.IncognitoMode
import com.example.core.theme.AppText
import com.example.core.tracker.MalService
import com.example.core.tracker.MangaBakaService
import com.example.core.tracker.SimklService
import com.example.core.tracker.Tracker
import com.example.core.ui.AppDialog
import com.example.core.ui.PerformancePrefs
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import com.example.core.update.UpdateService
import com.example.core.zmode.MetadataProviderPrefs
import com.example.core.zmode.TitleLanguage
import java.util.Calendar
import kotlinx.coroutines.launch

// ── Poster appearance ────────────────────────────────────────────────────────

@Composable
fun PosterAppearanceSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    val wide = prefs.posterCardLayout == PosterCardLayout.WIDE

    SettingsPageColumn(title = l.settingsPosterAppearance, onBack = onBack) {
        SettingsSectionLabel(l.settingsPosterShape, first = true)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Image,
                    title = l.settingsPosterShape,
                    options = listOf(
                        PosterCardLayout.PORTRAIT to "Portrait",
                        PosterCardLayout.WIDE to "Landscape",
                    ),
                    current = prefs.posterCardLayout,
                    onPicked = { prefs.posterCardLayout = it; bump() },
                    subtitle = "Landscape uses a backdrop when available. " +
                        "Otherwise the full poster fits without cropping.",
                    searchId = "settingsPosterShape",
                )
            },
        ))

        SettingsSectionLabel(l.subtitleSize)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Image,
                    title = l.settingsPortraitSize,
                    options = posterSizeOptions(),
                    current = prefs.posterPortraitSize,
                    onPicked = { prefs.posterPortraitSize = it; bump() },
                    searchId = "settingsPortraitSize",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Image,
                    title = l.settingsLandscapeSize,
                    options = posterSizeOptions(),
                    current = prefs.posterLandscapeSize,
                    onPicked = { prefs.posterLandscapeSize = it; bump() },
                    searchId = "settingsLandscapeSize",
                )
            },
        ))

        SettingsSectionLabel(l.settingsTitlePlacement)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Title,
                    title = l.settingsTitlePlacement,
                    options = listOf(
                        PosterTitlePlacement.ADAPTIVE to l.auto,
                        PosterTitlePlacement.INSIDE to l.settingsInsideImage,
                        PosterTitlePlacement.BELOW to l.settingsBelowImage,
                    ),
                    current = prefs.posterTitlePlacement,
                    onPicked = { prefs.posterTitlePlacement = it; bump() },
                    searchId = "settingsTitlePlacement",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Title, l.settingsTitleArtwork,
                    prefs.posterTitleStyle == PosterTitleStyle.ARTWORK,
                    {
                        prefs.posterTitleStyle =
                            if (it) PosterTitleStyle.ARTWORK else PosterTitleStyle.TEXT
                        bump()
                    },
                    subtitle = "Use the real logo when available; otherwise show text",
                    searchId = "settingsTitleArtwork",
                )
            },
        ))

        SettingsSectionLabel(l.settingsPosterBadgeStyle)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Hd,
                    title = l.settingsPosterBadgeStyle,
                    options = listOf(
                        PosterBadgeStyle.TINTED to l.settingsPosterBadgeTinted,
                        PosterBadgeStyle.CLASSIC to l.settingsPosterBadgeClassic,
                    ),
                    current = prefs.posterBadgeStyle,
                    onPicked = { prefs.posterBadgeStyle = it; bump() },
                    subtitle = if (prefs.posterBadgeStyle == PosterBadgeStyle.TINTED) {
                        l.settingsPosterBadgeTintedDescription
                    } else {
                        l.settingsPosterBadgeClassicDescription
                    },
                    searchId = "settingsPosterBadgeStyle",
                )
            },
        ))

        SettingsSectionLabel(l.settingsPosterLabels)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.Hd, l.quality, prefs.posterQualityBadge,
                    { prefs.posterQualityBadge = it; bump() },
                    subtitle = "Shown when the source reports it", searchId = "quality",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Subtitles, l.settingsPosterAudioLabel,
                    prefs.posterAudioBadge,
                    { prefs.posterAudioBadge = it; bump() },
                    subtitle = "Shown when the source reports it",
                    searchId = "settingsPosterAudioLabel",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.StarBorder, l.score, prefs.posterScoreBadge,
                    { prefs.posterScoreBadge = it; bump() },
                    subtitle = "Catalogue rating when available", searchId = "score",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Category, l.genres, prefs.posterGenreBadge,
                    { prefs.posterGenreBadge = it; bump() },
                    subtitle = if (wide) "First available genre"
                    else "Only available on landscape cards",
                    enabled = wide, searchId = "genres",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined._18UpRating, l.settingsPosterAdultLabel,
                    prefs.posterAdultBadge,
                    { prefs.posterAdultBadge = it; bump() },
                    subtitle = "Only for titles explicitly marked adult",
                    searchId = "settingsPosterAdultLabel",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Timelapse, l.settingsPosterProgress,
                    prefs.posterProgressBadge,
                    { prefs.posterProgressBadge = it; bump() },
                    subtitle = "Only where your tracker supplies a watched count",
                    searchId = "settingsPosterProgress",
                )
            },
        ))

        SettingsSectionLabel(l.customPosterSection)
        CustomPosterSection()
    }
}

private fun posterSizeOptions(): List<Pair<PosterCardSize, String>> = listOf(
    PosterCardSize.SMALL to "Small",
    PosterCardSize.STANDARD to "Default",
    PosterCardSize.LARGE to "Large",
)

@Composable
private fun CustomPosterSection() {
    val l = appStrings()
    @Suppress("UNUSED_VARIABLE")
    val revision by CustomPosterPrefs.revision.collectAsState()
    var pattern by remember { mutableStateOf(CustomPosterPrefs.pattern) }
    val error = remember(pattern) { CustomPosterUrlResolver.validatePattern(pattern) }
    val dirty = pattern != CustomPosterPrefs.pattern

    SettingsCard(children = listOf(
        {
            SettingsToggleRow(
                Icons.Outlined.Image, l.customPosterUse, CustomPosterPrefs.enabled,
                { CustomPosterPrefs.setEnabled(it) },
                subtitle = l.customPosterUseSub, searchId = "customPosterUse",
            )
        },
        {
            SettingsToggleRow(
                Icons.Outlined.LabelOff, l.customPosterHideLabels,
                CustomPosterPrefs.hideLabelsOnCustom,
                { CustomPosterPrefs.setHideLabelsOnCustom(it) },
                subtitle = l.customPosterHideLabelsSub, searchId = "customPosterHideLabels",
            )
        },
        {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    l.customPosterHelp("{imdb_id}, {tmdb_id}, {id}, {type}, {shape}"),
                    style = AppText.caption,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(l.customPosterUrlLabel) },
                    placeholder = {
                        Text("https://example.com/poster?id={imdb_id}&type={type}")
                    },
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (dirty && error == null) {
                    TextButton(onClick = {
                        CustomPosterPrefs.setPattern(pattern)
                        pattern = CustomPosterPrefs.pattern
                    }) { Text(l.save) }
                }
                if (CustomPosterPrefs.pattern.isNotEmpty()) {
                    TextButton(onClick = {
                        CustomPosterPrefs.clearPattern()
                        pattern = ""
                    }) { Text(l.clear) }
                }
            }
        },
        {
            Column {
                for (surface in CustomPosterSurface.entries) {
                    SettingsToggleRow(
                        Icons.Outlined.Image,
                        surface.key.replace('_', ' ')
                            .replaceFirstChar { it.uppercase() },
                        CustomPosterPrefs.isSurfaceEnabled(surface),
                        { CustomPosterPrefs.setSurfaceEnabled(surface, it) },
                        searchId = "customPosterSurface_${surface.key}",
                    )
                }
            }
        },
    ))
}

// ── Privacy & advanced ───────────────────────────────────────────────────────

@Composable
fun PrivacySettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    val incognito by IncognitoMode.notifier.collectAsState()
    @Suppress("UNUSED_VARIABLE")
    val perfRevision by PerformancePrefs.revision.collectAsState()
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmTitle by remember { mutableStateOf("") }
    var confirmBody by remember { mutableStateOf("") }

    fun gated(title: String, body: String, apply: () -> Unit) {
        confirmTitle = title
        confirmBody = body
        confirm = apply
    }

    SettingsPageColumn(title = l.settingsPrivacyAdvanced, onBack = onBack) {
        SettingsSectionLabel(l.settingsPerformance, first = true)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.Shield, l.performanceMode, PerformancePrefs.enabled,
                    { value ->
                        if (value) {
                            gated(l.performanceModeDialogTitle, l.performanceModeDialogBody) {
                                scope.launch { PerformancePrefs.setEnabled(true); bump() }
                            }
                        } else {
                            scope.launch { PerformancePrefs.setEnabled(false); bump() }
                        }
                    },
                    subtitle = l.performanceModeSubtitle, searchId = "performanceMode",
                )
            },
        ))

        SettingsSectionLabel(l.privacy)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.VisibilityOff, l.incognitoMode, incognito,
                    { value -> scope.launch { IncognitoMode.set(value) } },
                    subtitle = l.pauseHistoryTrackingDiscordPresence,
                    searchId = "incognitoMode",
                )
            },
        ))
        Text(
            l.incognitoModeBlurb,
            style = AppText.caption,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.Shield, l.enableNSFWSources2, prefs.nsfwSources,
                    { value ->
                        if (value) {
                            gated(l.enableNSFWSources, l.enableNsfwSourcesBody) {
                                prefs.nsfwSources = true; bump()
                            }
                        } else {
                            prefs.nsfwSources = false; bump()
                        }
                    },
                    subtitle = l.showSourcesMarked18, searchId = "enableNSFWSources2",
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.NoAdultContent,
                    title = l.adultCatalogue,
                    subtitle = l.adultCatalogueSubtitle,
                    subtitleMaxLines = null,
                    searchId = "adultCatalogue",
                    onClick = {
                        val value = !prefs.adultMetadata
                        if (value) {
                            gated(l.enableAdultCatalogue, l.enableAdultCatalogueBody) {
                                prefs.adultMetadata = true; bump()
                            }
                        } else {
                            prefs.adultMetadata = false; bump()
                        }
                    },
                    trailing = {
                        Checkbox(
                            checked = prefs.adultMetadata,
                            onCheckedChange = { value ->
                                if (value) {
                                    gated(l.enableAdultCatalogue, l.enableAdultCatalogueBody) {
                                        prefs.adultMetadata = true; bump()
                                    }
                                } else {
                                    prefs.adultMetadata = false; bump()
                                }
                            },
                        )
                    },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Extension, l.showNSFWSources, prefs.showNsfwAniyomi,
                    { value ->
                        if (value) {
                            gated(l.showNSFWAniyomiSources, l.showNsfwAniyomiSourcesBody) {
                                prefs.showNsfwAniyomi = true; bump()
                            }
                        } else {
                            prefs.showNsfwAniyomi = false; bump()
                        }
                    },
                    subtitle = l.adultAniyomiExtensions, searchId = "showNSFWSources",
                )
            },
        ))
        Text(
            l.sourcesMarked18Hidden,
            style = AppText.caption,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )

        SettingsSectionLabel(l.settingsNetwork)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.Language, l.chooseLinkFirst, prefs.chooseLinkFirst,
                    { prefs.chooseLinkFirst = it; bump() },
                    subtitle = l.chooseLinkFirstSubtitle, searchId = "chooseLinkFirst",
                )
            },
        ))
    }

    confirm?.let { apply ->
        AppDialog.Confirm(
            title = confirmTitle,
            message = confirmBody,
            confirmLabel = l.enable,
            onCancel = { confirm = null },
            onConfirm = { confirm = null; apply() },
        )
    }
}

// ── About ────────────────────────────────────────────────────────────────────

@Composable
fun AboutSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updateService = remember { UpdateService(context) }
    var beta by remember { mutableStateOf(false) }
    var confirmBeta by remember { mutableStateOf(false) }
    var updateText by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { beta = updateService.betaOptIn() }

    fun open(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    SettingsPageColumn(title = l.about, onBack = onBack) {
        Spacer(Modifier.height(6.dp))
        Text(
            AppConfig.APP_NAME,
            style = AppText.largeTitle.copy(fontSize = 25.sp, fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "v${AppConfig.appVersion}",
            style = AppText.caption,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 20.dp),
        )
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.Code,
                    title = "Spyou",
                    subtitle = l.leadDeveloper,
                    onClick = { open("https://github.com/spyou") },
                )
            },
        ))

        SettingsSectionLabel(l.social, muted = true)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.Language,
                    title = l.website,
                    subtitle = "zangetsu.online",
                    searchId = "website",
                    onClick = { open("https://zangetsu.online") },
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Send,
                    title = l.telegram,
                    subtitle = l.communityChat,
                    searchId = "telegram",
                    onClick = { open("https://t.me/+9mQlsdvDlo83Mjk1") },
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Gamepad,
                    title = l.discord,
                    subtitle = l.joinTheServer,
                    searchId = "discord",
                    onClick = { open(AppConfig.DISCORD_INVITE_URL) },
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Code,
                    title = l.github,
                    subtitle = l.viewTheSourceCode,
                    searchId = "github",
                    onClick = { open("https://github.com/Spyou/Zangetsu") },
                )
            },
        ))

        SettingsSectionLabel(l.appSection, muted = true)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.SystemUpdate,
                    title = l.checkForUpdates,
                    subtitle = l.checkForUpdatesSubtitle,
                    searchId = "checkForUpdates",
                    onClick = {
                        Toast.makeText(context, l.checkingForUpdates, Toast.LENGTH_SHORT)
                            .show()
                        scope.launch {
                            val info = updateService.checkForUpdate()
                            if (info == null) {
                                updateText = l.checkForUpdatesSubtitle
                                updateUrl = null
                            } else {
                                updateText = "v${info.version}\n${info.notes}"
                                updateUrl = info.apkUrl
                            }
                        }
                    },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Science, l.betaUpdates, beta,
                    { value ->
                        if (value) {
                            confirmBeta = true
                        } else {
                            scope.launch {
                                updateService.setBetaOptIn(false)
                                beta = false
                            }
                        }
                    },
                    subtitle = l.betaUpdatesSubtitle, searchId = "betaUpdates",
                )
            },
        ))
        Spacer(Modifier.height(24.dp))
        Text(
            "© ${Calendar.getInstance().get(Calendar.YEAR)}  ${AppConfig.APP_NAME}",
            style = AppText.caption,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmBeta) {
        AppDialog.Confirm(
            title = l.betaUpdates,
            message = l.betaUpdatesSubtitle,
            onCancel = { confirmBeta = false },
            onConfirm = {
                confirmBeta = false
                scope.launch {
                    updateService.setBetaOptIn(true)
                    beta = true
                }
            },
        )
    }
    updateText?.let { text ->
        AlertDialog(
            onDismissRequest = { updateText = null },
            title = { Text(l.checkForUpdates) },
            text = { Text(text) },
            confirmButton = {
                if (updateUrl != null) {
                    TextButton(onClick = {
                        updateUrl?.let { open(it) }
                        updateText = null
                    }) { Text(l.downloads) }
                } else {
                    TextButton(onClick = { updateText = null }) { Text(l.ok) }
                }
            },
            dismissButton = {
                TextButton(onClick = { updateText = null }) { Text(l.cancel) }
            },
        )
    }
}

// ── Connected services ───────────────────────────────────────────────────────

@Composable
fun ConnectedServicesSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    var manage by remember { mutableStateOf<Tracker?>(null) }
    var busy by remember { mutableStateOf(false) }

    val trackers: List<Pair<String, Tracker?>> = listOf(
        "AniList" to sl.getOrNull<AniListService>(),
        "MyAnimeList" to sl.getOrNull<MalService>(),
        "Simkl" to sl.getOrNull<SimklService>(),
        "MangaBaka" to sl.getOrNull<MangaBakaService>(),
    )
    val discord = sl.getOrNull<DiscordRpc>()

    SettingsPageColumn(title = l.settingsConnectedServices, onBack = onBack) {
        SettingsSectionLabel(l.settingsWatchTracking, first = true)
        SettingsCard(children = trackers.map { (name, tracker) ->
            {
                val connected = tracker?.isConnected == true
                val viewer = tracker?.viewerName
                SettingsTile(
                    icon = Icons.Outlined.MenuBook,
                    title = name,
                    subtitle = when {
                        tracker == null -> l.notConnected
                        connected && !viewer.isNullOrEmpty() -> viewer
                        connected -> l.connected
                        else -> l.notConnected
                    },
                    semanticLabel = "$name, " + when {
                        connected && !viewer.isNullOrEmpty() -> l.connectedAs(viewer)
                        connected -> l.connected
                        else -> l.notConnected
                    },
                    trailing = if (connected) {
                        { SettingsStatusBadge(label = l.connected) }
                    } else {
                        null
                    },
                    onClick = if (tracker != null) ({ manage = tracker }) else null,
                )
            }
        })

        if (discord != null) {
            SettingsSectionLabel(l.discord)
            SettingsCard(children = listOf(
                {
                    SettingsTile(
                        icon = Icons.Outlined.Gamepad,
                        title = l.discord,
                        subtitle = if (discord.loggedIn && discord.enabled) l.on else l.off,
                        semanticLabel = "${l.discord}, " +
                            if (discord.loggedIn && discord.enabled) l.on else l.off,
                    )
                },
            ))
        }
    }

    manage?.let { tracker ->
        AlertDialog(
            onDismissRequest = { if (!busy) manage = null },
            title = { Text(tracker.displayName) },
            text = {
                Column {
                    Text(
                        when {
                            tracker.isConnected && !tracker.viewerName.isNullOrEmpty() ->
                                l.connectedAs(tracker.viewerName ?: "")
                            tracker.isConnected -> l.connected
                            else -> l.notConnected
                        },
                    )
                    if (tracker.isConnected) {
                        SettingsToggleRow(
                            Icons.Outlined.MenuBook, l.autoSync, tracker.autoSync,
                            { tracker.autoSync = it; bump() },
                        )
                    }
                }
            },
            confirmButton = {
                if (tracker.isConnected) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                tracker.disconnect()
                                busy = false
                                manage = null
                                bump()
                            }
                        },
                    ) { Text(l.disconnect) }
                } else {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                tracker.connect()
                                busy = false
                                manage = null
                                bump()
                            }
                        },
                    ) { Text(l.connect) }
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { manage = null }) {
                    Text(l.cancel)
                }
            },
        )
    }
}

// ── Interface landing ────────────────────────────────────────────────────────

@Composable
fun InterfaceSettingsScreen(
    onBack: () -> Unit,
    onOpenNavTabs: () -> Unit,
    appearanceContent: @Composable () -> Unit,
) {
    val l = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = rememberPlaybackPrefs()
    val searchPrefs = remember { sl.getOrNull<SearchPrefs>() ?: SearchPrefs() }
    val providerPrefs = remember { MetadataProviderPrefs.openBlocking() }
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    var languageOpen by remember { mutableStateOf(false) }

    SettingsPageColumn(title = l.settingsSectionInterface, onBack = onBack) {
        SettingsSectionLabel(l.display, first = true)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.DashboardCustomize,
                    title = l.navigationBar,
                    subtitle = l.navigationBarSubtitle,
                    searchId = "navigation",
                    onClick = onOpenNavTabs,
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.GridView,
                    title = l.searchLayout,
                    options = SearchLayout.entries.map { it to it.localizedLabel(l) },
                    current = searchPrefs.layout,
                    onPicked = { layout ->
                        scope.launch { searchPrefs.setLayout(layout); bump() }
                    },
                    subtitle = l.searchLayoutBlurb,
                    searchId = "searchLayout",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Download,
                    title = l.batchDownloadStyle,
                    options = listOf(
                        "classic" to l.batchDownloadClassic,
                        "minimal" to l.batchDownloadMinimal,
                    ),
                    current = prefs.batchDownloadStyle,
                    onPicked = { prefs.batchDownloadStyle = it; bump() },
                    subtitle = l.batchDownloadStyleBlurb,
                    searchId = "batchDownloadStyle",
                )
            },
        ))

        SettingsSectionLabel(l.languages)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Translate,
                    title = l.titleLanguage,
                    options = listOf(
                        TitleLanguage.ROMAJI to "Romaji",
                        TitleLanguage.ENGLISH to "English",
                        TitleLanguage.NATIVE to l.titleLanguageNative,
                    ),
                    current = providerPrefs.titleLanguage,
                    onPicked = { providerPrefs.setTitleLanguage(it); bump() },
                    subtitle = l.titleLanguageSubtitle,
                    searchId = "titleLanguage",
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Language,
                    title = l.appLanguage,
                    subtitle = l.appLanguageSubtitle,
                    searchId = "appLanguage",
                    valueText = appLanguageValueLabel(context),
                    onClick = { languageOpen = true },
                )
            },
        ))

        appearanceContent()
    }

    if (languageOpen) {
        AppLanguagePhoneSheet(
            onDismiss = { languageOpen = false },
            onPicked = { languageOpen = false; bump() },
        )
    }
}
