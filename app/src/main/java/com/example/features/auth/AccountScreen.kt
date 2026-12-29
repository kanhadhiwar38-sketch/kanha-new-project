/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/account_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.profiles.ViewerProfileStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SettingsAppBar
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsPresentation
import com.example.core.ui.SettingsPresentationHelper
import com.example.core.ui.SettingsTile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenPairTv: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val context = LocalContext.current
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val auth by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    val scope = rememberCoroutineScope()

    var pendingReconnect by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var showSafeLogoutDialog by remember { mutableStateOf(false) }
    var loggingOutSaving by remember { mutableStateOf<Boolean?>(null) }

    suspend fun promptReconnect(): Boolean {
        val d = CompletableDeferred<Boolean>()
        pendingReconnect = d
        return d.await()
    }

    SettingsPresentation {
        Scaffold(
            containerColor = AppColors.bg,
            topBar = {
                SettingsAppBar(
                    title = if (isTv) "Zangetsu account" else l10n.settingsAccountName,
                    onBack = onBack,
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 36.dp),
            ) {
                AccountHeaderCard(auth = auth, isTv = isTv)

                SettingsCard(
                    radius = 26.dp,
                    children = buildList {
                        if (!auth.isLoggedIn) {
                            add {
                                SettingsTile(
                                    icon = Icons.AutoMirrored.Rounded.Login,
                                    iconAccent = true,
                                    searchId = "signIn",
                                    title = l10n.signIn,
                                    subtitle = l10n.signInSubtitle,
                                    autofocus = isTv,
                                    onClick = onOpenLogin,
                                )
                            }
                        } else {
                            add {
                                SettingsTile(
                                    icon = Icons.Outlined.CloudUpload,
                                    searchId = "syncLibraryToCloud",
                                    title = l10n.syncLibraryToCloud,
                                    subtitle = l10n.syncLibraryToCloudSubtitle,
                                    subtitleMaxLines = 2,
                                    autofocus = isTv,
                                    onClick = {
                                        scope.launch {
                                            syncLibraryNow(context, ::promptReconnect)
                                        }
                                    },
                                )
                            }
                        }
                        add {
                            SettingsTile(
                                icon = Icons.Outlined.CloudSync,
                                title = l10n.backupAndRestore,
                                subtitle = l10n.backupAndRestoreSubtitle,
                                subtitleMaxLines = 2,
                                onClick = onOpenBackup,
                            )
                        }
                        if (auth.isLoggedIn && !isTv) {
                            add {
                                SettingsTile(
                                    icon = Icons.Rounded.Tv,
                                    searchId = "pairATV",
                                    title = l10n.pairATV,
                                    onClick = onOpenPairTv,
                                )
                            }
                        }
                        if (auth.isLoggedIn) {
                            add {
                                SettingsTile(
                                    icon = Icons.AutoMirrored.Rounded.Logout,
                                    searchId = "logOut",
                                    title = l10n.logOut,
                                    destructive = true,
                                    onClick = {
                                        val c = cubit ?: return@SettingsTile
                                        if (hasLocalLibraryData() && !c.hasLiveSession) {
                                            showSafeLogoutDialog = true
                                        } else {
                                            scope.launch {
                                                loggingOutSaving = hasLocalLibraryData() && c.hasLiveSession
                                                val done = backupAndLogout()
                                                loggingOutSaving = null
                                                if (done) onBack()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    if (pendingReconnect != null) {
        ReconnectDialog(
            onResult = { ok ->
                pendingReconnect?.complete(ok)
                pendingReconnect = null
            },
        )
    }

    if (showSafeLogoutDialog) {
        SafeLogoutConfirmDialog(
            onCancel = { showSafeLogoutDialog = false },
            onLogoutAnyway = {
                showSafeLogoutDialog = false
                scope.launch {
                    loggingOutSaving = false
                    cubit?.logout()
                    loggingOutSaving = null
                    onBack()
                }
            },
            onReconnectAndBackup = {
                showSafeLogoutDialog = false
                scope.launch {
                    val ok = promptReconnect()
                    if (ok) {
                        loggingOutSaving = true
                        val done = backupAndLogout()
                        loggingOutSaving = null
                        if (done) onBack()
                    }
                }
            },
        )
    }

    loggingOutSaving?.let { saving ->
        LogoutProgressDialog(saving = saving)
    }
}

@Composable
private fun AccountHeaderCard(
    auth: AuthState,
    isTv: Boolean,
) {
    val l10n = appStrings()
    val signedIn = auth.isLoggedIn
    val email = auth.user?.email
    val name = auth.displayName
    val defaultViewerPhoto = remember {
        if (sl.isRegistered<ViewerProfileStore>()) {
            sl<ViewerProfileStore>().profiles.firstOrNull { it.isDefault }?.photoUrl
        } else {
            null
        }
    }
    val photoUrl = auth.avatarUrl?.takeIf { it.isNotEmpty() } ?: defaultViewerPhoto
    val hasHttpPhoto = photoUrl != null &&
        (photoUrl.startsWith("https://") || photoUrl.startsWith("http://"))

    val mobile = SettingsPresentationHelper.useMobile()
    val scheme = MaterialTheme.colorScheme
    val cardBg = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.surface2
    val onSurface = if (mobile) scheme.onSurface else AppColors.textPrimary
    val secondary = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    val accent = if (mobile) SettingsPresentationHelper.accent(cardBg) else AppColors.accent

    val statusText = if (auth.needsReconnect) l10n.reconnectToSyncLibrary else "Signed in"

    Surface(
        color = cardBg,
        shape = RoundedCornerShape(if (mobile) 22.dp else 28.dp),
        border = if (mobile) BorderStroke(1.dp, SettingsPresentationHelper.borderColor()) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isTv) 28.dp else 16.dp,
                end = if (isTv) 20.dp else 16.dp,
                bottom = 18.dp,
            )
            .testTag("account_header_card"),
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(if (mobile) accent.copy(alpha = 0.16f) else AppColors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                if (signedIn && hasHttpPhoto) {
                    AsyncImage(
                        model = photoUrl,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (signedIn && name.isNotEmpty()) {
                    Text(
                        text = name.first().uppercase(),
                        style = AppText.title.copy(color = onSurface),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PersonOutline,
                        contentDescription = null,
                        tint = if (mobile) accent else onSurface,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        signedIn && name.isNotEmpty() -> name
                        signedIn -> statusText
                        else -> l10n.notSignedIn
                    },
                    style = AppText.title.copy(color = onSurface),
                )
                if (signedIn && !email.isNullOrEmpty() && email != name) {
                    Text(
                        text = email,
                        style = AppText.caption.copy(color = secondary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (signedIn && name.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = statusText,
                        style = AppText.caption.copy(color = secondary),
                    )
                }
            }
        }
    }
}
