/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/profiles/viewer_profile_home_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.WatchStatus
import com.example.core.playback.ListStatusStore
import com.example.core.playback.MyListStore
import com.example.core.profiles.ProfileAvatarFace
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.profilePhotoForFace
import com.example.core.profiles.viewerProfileAvatarColor
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsTile
import com.example.features.auth.AuthCubit
import com.example.features.auth.AuthStatus
import com.example.features.auth.ProfileAccountSection
import kotlinx.coroutines.launch

@Composable
fun ViewerProfileHomeScreen(
    onOpenSettings: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenCompanionSettings: () -> Unit = {},
    onOpenLogin: () -> Unit = {},
    onOpenSignup: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onProfileSelected: (() -> Unit)? = null,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val auth = remember { sl.getOrNull<AuthCubit>() }
    val profiles = remember { sl<ViewerProfileStore>() }
    val myList = remember { sl.getOrNull<MyListStore>() }
    val statuses = remember { sl.getOrNull<ListStatusStore>() }

    val authState = auth?.state?.collectAsState()?.value
    val profileRev by profiles.revision.collectAsState()
    val myListRev = myList?.revision?.collectAsState()?.value ?: 0
    val statusRev = statuses?.revision?.collectAsState()?.value ?: 0

    var showChooser by remember { mutableStateOf(false) }
    var editingActive by remember { mutableStateOf(false) }

    if (showChooser) {
        ViewerProfilesScreen(
            selectionOnly = true,
            onProfilePrepared = onProfileSelected,
            onSelected = { showChooser = false },
            onOpenLogin = onOpenLogin,
            onBack = { showChooser = false },
        )
        return
    }

    if (editingActive) {
        val current = profiles.activeProfile
        ViewerProfileEditorScreen(
            profile = current,
            onSaved = { result ->
                scope.launch {
                    commitProfileEditorResult(profiles, current, result)
                    editingActive = false
                }
            },
            onDelete = if (!current.isDefault) {
                { profiles.delete(current.id) }
            } else null,
            onBack = { editingActive = false },
        )
        return
    }

    if (authState?.status == AuthStatus.UNKNOWN) {
        Scaffold(containerColor = AppColors.bg) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = AppColors.accent)
            }
        }
        return
    }

    if (authState != null && !authState.isLoggedIn) {
        Scaffold(containerColor = AppColors.bg) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .statusBarsPadding()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("profile_signed_out_settings_button"),
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = l10n.settingsTitle, tint = AppColors.textPrimary)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("Sign in to sync your profile", style = AppText.title, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        l10n.saveYourListAndContinueWatchingAnywhere,
                        style = AppText.body.copy(color = AppColors.textSecondary),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = onOpenLogin,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_signin_button"),
                    ) { Text(l10n.signIn) }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenSignup,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_signup_button"),
                    ) { Text(l10n.createAccount) }
                }
            }
        }
        return
    }

    val profile = remember(profileRev) { profiles.activeProfile }
    val saved = remember(myListRev, profileRev) { myList?.all().orEmpty() }
    val inProgress = remember(saved, statusRev) {
        if (statuses == null) 0 else saved.count { statuses.statusOf(it) == WatchStatus.WATCHING }
    }
    val completed = remember(saved, statusRev) {
        if (statuses == null) 0 else saved.count { statuses.statusOf(it) == WatchStatus.COMPLETED }
    }
    val photoUrl = profilePhotoForFace(profile, authState?.avatarUrl)

    Scaffold(containerColor = AppColors.bg) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 124.dp),
            ) {
                // Hero cover + top bar + overlapping avatar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp)
                            .background(AppColors.settingsCard),
                    ) {
                        if (!profile.coverUrl.isNullOrEmpty()) {
                            AsyncImage(
                                model = profile.coverUrl,
                                contentDescription = "Cover image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                AppColors.accent.copy(alpha = 0.28f),
                                                AppColors.surface,
                                            ),
                                        ),
                                    ),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, AppColors.bg),
                                    ),
                                ),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            IconButton(
                                onClick = { showChooser = true },
                                modifier = Modifier.testTag("profile_home_switch_icon"),
                            ) {
                                Icon(Icons.Outlined.SwitchAccount, contentDescription = l10n.changeProfile, tint = Color.White)
                            }
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("profile_home_settings_icon"),
                            ) {
                                Icon(Icons.Outlined.Settings, contentDescription = l10n.settingsTitle, tint = Color.White)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 20.dp)
                            .size(86.dp)
                            .clip(CircleShape)
                            .background(viewerProfileAvatarColor(profile.avatar))
                            .border(3.dp, AppColors.bg, CircleShape)
                            .clickable { editingActive = true }
                            .testTag("profile_home_avatar"),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProfileAvatarFace(
                            profile = profile,
                            iconSize = 40.dp,
                            photoDiameter = 86.dp,
                            photoUrl = photoUrl,
                        )
                    }
                }

                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = profile.name,
                                style = AppText.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { editingActive = true },
                                modifier = Modifier.testTag("profile_home_edit_button"),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = l10n.settingsEditProfile, tint = AppColors.textSecondary)
                            }
                        }
                        if (profile.isKids) {
                            Text("Kids profile", style = AppText.caption.copy(color = AppColors.accent))
                        }
                        Text(
                            text = profile.bio.ifEmpty { "Add a bio" },
                            style = AppText.body.copy(
                                color = if (profile.bio.isEmpty()) AppColors.textTertiary else AppColors.textSecondary,
                            ),
                            modifier = Modifier
                                .clickable { editingActive = true }
                                .padding(vertical = 4.dp),
                        )
                    }

                    // Mini counts card
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProfileStatBadge("Saved", saved.size, Modifier.weight(1f))
                        ProfileStatBadge("Watching", inProgress, Modifier.weight(1f))
                        ProfileStatBadge("Completed", completed, Modifier.weight(1f))
                    }

                    SettingsCard(
                        children = listOf(
                            {
                                SettingsTile(
                                    icon = Icons.Outlined.BarChart,
                                    title = "Stats",
                                    subtitle = "Watching & reading activity insights",
                                    onClick = onOpenStats,
                                )
                            },
                            {
                                SettingsTile(
                                    icon = Icons.Outlined.SwitchAccount,
                                    title = l10n.changeProfile,
                                    subtitle = l10n.chooseWhoIsWatching,
                                    onClick = { showChooser = true },
                                )
                            },
                            {
                                SettingsTile(
                                    icon = Icons.Outlined.PhoneAndroid,
                                    title = "Phone Companion",
                                    subtitle = "Remote keyboard & quick pairing",
                                    onClick = onOpenCompanionSettings,
                                )
                            },
                        ),
                    )

                    ProfileAccountSection(
                        onOpenLogin = onOpenLogin,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileStatBadge(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = AppColors.settingsCard,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(count.toString(), style = AppText.title.copy(color = AppColors.accent))
            Spacer(Modifier.height(2.dp))
            Text(label, style = AppText.caption.copy(color = AppColors.textSecondary))
        }
    }
}
