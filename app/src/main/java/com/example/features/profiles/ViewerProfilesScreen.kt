/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/profiles/viewer_profiles_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.profiles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.AppConfig
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.locale.appStrings
import com.example.core.profiles.ProfileLockStore
import com.example.core.profiles.ProfilePickerArtwork
import com.example.core.profiles.ProfileAvatarFace
import com.example.core.profiles.ViewerProfile
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.defaultAvatarForNewProfile
import com.example.core.profiles.profilePhotoForFace
import com.example.core.profiles.viewerProfileAvatarColor
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.GlobalMessenger
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewerProfilesScreen(
    selectionOnly: Boolean = false,
    onSelected: (() -> Unit)? = null,
    onProfilePrepared: (() -> Unit)? = null,
    onSwitchProfile: (() -> Unit)? = null,
    onOpenLogin: () -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    val profiles = remember { sl<ViewerProfileStore>() }
    val locks = remember { sl.getOrNull<ProfileLockStore>() }
    val auth = remember { sl.getOrNull<AuthCubit>() }

    val revision by profiles.revision.collectAsState()
    val active by profiles.active.collectAsState()
    val authState = auth?.state?.collectAsState()?.value

    val allProfiles = remember(revision) { profiles.profiles }
    val recoverable = remember(revision) { profiles.recoverableProfiles }
    val activeId = active?.id ?: profiles.activeId
    val accountPhoto = authState?.avatarUrl

    var lockedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var managing by remember { mutableStateOf(false) }
    var switchingId by remember { mutableStateOf<String?>(null) }
    var pendingPinProfile by remember { mutableStateOf<ViewerProfile?>(null) }
    var editingProfile by remember { mutableStateOf<ViewerProfile?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var artworkUrl by remember { mutableStateOf<String?>(null) }

    if (onBack != null && !selectionOnly) {
        BackHandler { onBack() }
    }

    LaunchedEffect(revision, allProfiles.size) {
        if (locks != null && allProfiles.isNotEmpty()) {
            lockedIds = runCatching { locks.lockedProfileIds(allProfiles.map { it.id }) }
                .getOrDefault(emptySet())
        }
    }

    LaunchedEffect(selectionOnly) {
        if (selectionOnly && isBoxOpen(ViewerProfileStore.BOX_NAME)) {
            val client = sl.getOrNull<OkHttpClient>()
            if (client != null) {
                val artwork = ProfilePickerArtwork(
                    box = openBoxSafelyBlocking(ViewerProfileStore.BOX_NAME),
                    fetchManifest = {
                        withContext(Dispatchers.IO) {
                            val req = Request.Builder().url(AppConfig.PROFILE_PICKER_ARTWORK_MANIFEST_URL).get().build()
                            client.newCall(req).execute().use { resp ->
                                val raw = resp.body?.string().orEmpty()
                                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@use null
                                val arr = obj.optJSONArray("images")
                                val list = buildList {
                                    if (arr != null) {
                                        for (i in 0 until arr.length()) add(arr.optString(i))
                                    }
                                }
                                mapOf("images" to list)
                            }
                        }
                    },
                )
                artworkUrl = artwork.cachedUrl ?: artwork.next()
                if (artwork.canRotate) {
                    delay(12_000)
                    artworkUrl = artwork.next()
                }
            }
        }
    }

    suspend fun finishSelect(profile: ViewerProfile) {
        switchingId = profile.id
        locks?.approveSwitch(profile.id)
        profiles.switchTo(profile.id)
        onProfilePrepared?.invoke()
        onSwitchProfile?.invoke()
        onSelected?.invoke()
        switchingId = null
    }

    fun selectProfile(profile: ViewerProfile) {
        if (switchingId != null) return
        if (managing) {
            editingProfile = profile
            return
        }
        scope.launch {
            val ok = checkProfileLockGate(
                profile = profile,
                locks = locks,
                onRequireLogin = onOpenLogin,
                onNeedUnlock = { pendingPinProfile = profile },
            )
            if (ok) {
                finishSelect(profile)
            }
        }
    }

    if (creatingNew || editingProfile != null) {
        val target = editingProfile
        ViewerProfileEditorScreen(
            profile = target,
            initialAvatar = defaultAvatarForNewProfile(allProfiles.size),
            onSaved = { result ->
                scope.launch {
                    commitProfileEditorResult(profiles, target, result)
                    creatingNew = false
                    editingProfile = null
                }
            },
            onDelete = if (target != null && !target.isDefault) {
                { profiles.delete(target.id) }
            } else null,
            onBack = {
                creatingNew = false
                editingProfile = null
            },
        )
        return
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = if (!selectionOnly) {
            {
                FloatingGlassHeaderBar(
                    title = l10n.settingsProfiles,
                    showBack = onBack != null,
                    onBack = onBack,
                    actions = {
                        TextButton(
                            onClick = { managing = !managing },
                            modifier = Modifier.testTag("profiles_manage_toggle"),
                        ) {
                            Text(
                                text = if (managing) l10n.done else "Manage",
                                color = AppColors.accent,
                            )
                        }
                    },
                )
            }
        } else {
            {}
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (selectionOnly && !artworkUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    AppColors.bg.copy(alpha = 0.72f),
                                    AppColors.bg.copy(alpha = 0.92f),
                                    AppColors.bg,
                                ),
                            ),
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (selectionOnly) Arrangement.Center else Arrangement.Top,
            ) {
                if (selectionOnly) {
                    Row(
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = l10n.chooseWhoIsWatching,
                            style = AppText.largeTitle,
                        )
                        TextButton(
                            onClick = { managing = !managing },
                            modifier = Modifier.testTag("profiles_picker_manage_toggle"),
                        ) {
                            Text(
                                text = if (managing) l10n.done else "Manage",
                                color = AppColors.accent,
                            )
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }

                FlowRow(
                    modifier = Modifier.widthIn(max = 680.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    allProfiles.forEachIndexed { idx, profile ->
                        val isSelected = profile.id == activeId
                        val isLocked = profile.id in lockedIds
                        val isBusy = switchingId == profile.id
                        val photo = profilePhotoForFace(profile, accountPhoto)

                        val card: @Composable (Boolean) -> Unit = { focused ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(116.dp)
                                    .clickable { selectProfile(profile) }
                                    .testTag("profile_tile_${profile.id}"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(100.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(viewerProfileAvatarColor(profile.avatar))
                                        .border(
                                            width = if (focused || (isSelected && !managing)) 2.5.dp else 1.dp,
                                            color = if (focused || (isSelected && !managing)) AppColors.accent else AppColors.hairline,
                                            shape = RoundedCornerShape(22.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ProfileAvatarFace(
                                        profile = profile,
                                        iconSize = 44.dp,
                                        photoDiameter = 100.dp,
                                        photoUrl = photo,
                                        photoShape = RoundedCornerShape(22.dp),
                                    )
                                    if (isBusy) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(AppColors.bg.copy(alpha = 0.6f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CircularProgressIndicator(
                                                color = AppColors.accent,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    } else if (managing) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(AppColors.bg.copy(alpha = 0.45f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = l10n.settingsEditProfile,
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    } else if (isLocked) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(AppColors.bg.copy(alpha = 0.85f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Lock,
                                                contentDescription = "Locked",
                                                tint = AppColors.textPrimary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = profile.name,
                                    style = AppText.body.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) AppColors.textPrimary else AppColors.textSecondary,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                                if (profile.isKids) {
                                    Text(
                                        text = "KIDS",
                                        style = AppText.caption.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = 1.sp,
                                            color = AppColors.accent,
                                        ),
                                    )
                                }
                            }
                        }

                        if (isTv) {
                            TvFocusable(
                                autofocus = idx == 0,
                                variant = TvFocusVariant.FLOAT,
                                borderRadius = 22.dp,
                                onTap = { selectProfile(profile) },
                            ) { focused -> card(focused) }
                        } else {
                            card(false)
                        }
                    }

                    if (allProfiles.size < ViewerProfileStore.MAX_PROFILES) {
                        val addCard: @Composable (Boolean) -> Unit = { focused ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(116.dp)
                                    .clickable { creatingNew = true }
                                    .testTag("profile_add_button"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(100.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(AppColors.settingsCard)
                                        .border(
                                            width = if (focused) 2.5.dp else 1.dp,
                                            color = if (focused) AppColors.accent else AppColors.hairline,
                                            shape = RoundedCornerShape(22.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = l10n.settingsAddProfile,
                                        tint = AppColors.textSecondary,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = l10n.settingsAddProfile,
                                    style = AppText.body.copy(color = AppColors.textSecondary),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        if (isTv) {
                            TvFocusable(variant = TvFocusVariant.FLOAT, borderRadius = 22.dp, onTap = { creatingNew = true }) { focused ->
                                addCard(focused)
                            }
                        } else {
                            addCard(false)
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                Surface(
                    color = AppColors.settingsCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(l10n.settingsProfileAskOnLaunch, style = AppText.body.copy(fontWeight = FontWeight.Medium))
                            Text(
                                l10n.chooseWhoIsWatching,
                                style = AppText.caption.copy(color = AppColors.textSecondary),
                            )
                        }
                        Switch(
                            checked = profiles.askOnLaunch,
                            onCheckedChange = { checked ->
                                scope.launch { profiles.setAskOnLaunch(checked) }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent),
                            modifier = Modifier.testTag("profiles_ask_on_launch_switch"),
                        )
                    }
                }

                if (recoverable.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Column(
                        modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "RECOVERABLE PROFILES",
                            style = AppText.caption.copy(letterSpacing = 1.2.sp, color = AppColors.textSecondary),
                        )
                        recoverable.forEach { rec ->
                            Surface(
                                color = AppColors.settingsCard,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(rec.name, style = AppText.body, modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val ok = profiles.restoreRecoverable(rec.id)
                                                if (!ok) GlobalMessenger.showGlobalSnack("Could not restore profile")
                                            }
                                        },
                                        modifier = Modifier.testTag("profile_restore_${rec.id}"),
                                    ) {
                                        Icon(Icons.Rounded.Restore, contentDescription = "Restore", tint = AppColors.accent)
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch { profiles.dismissRecovery(rec.id, profiles.ownerKey) }
                                        },
                                        modifier = Modifier.testTag("profile_dismiss_recovery_${rec.id}"),
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = AppColors.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pinTarget = pendingPinProfile
    if (pinTarget != null && locks != null) {
        PinUnlockDialog(
            profile = pinTarget,
            locks = locks,
            onResult = { ok ->
                pendingPinProfile = null
                if (ok) {
                    scope.launch { finishSelect(pinTarget) }
                }
            },
        )
    }
}
