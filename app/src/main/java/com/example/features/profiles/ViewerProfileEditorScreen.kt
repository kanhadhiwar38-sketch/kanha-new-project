/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/profiles/viewer_profile_editor_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.profiles

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.profiles.KlipyGifService
import com.example.core.profiles.ProfileAvatarUploader
import com.example.core.profiles.ProfileLockException
import com.example.core.profiles.ProfileLockStore
import com.example.core.profiles.ProfileSources
import com.example.core.profiles.ViewerProfile
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.viewerProfileAvatarColor
import com.example.core.profiles.viewerProfileAvatarIcon
import com.example.core.profiles.viewerProfileAvatarIcons
import com.example.core.supabase.SupabaseService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.unit.sp
import com.example.core.ui.AppDialog
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.GlobalMessenger
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

data class ProfileEditorResult(
    val name: String,
    val bio: String,
    val avatar: Int,
    val isKids: Boolean,
    val photoUrl: String? = null,
    val coverUrl: String? = null,
    val usesPrimarySources: Boolean = true,
)

suspend fun commitProfileEditorResult(
    profiles: ViewerProfileStore,
    existing: ViewerProfile?,
    result: ProfileEditorResult,
): Boolean {
    val auth = sl.getOrNull<AuthCubit>()
    val profileSources = sl.getOrNull<ProfileSources>()
    val uploader = sl.getOrNull<OkHttpClient>()?.let { ProfileAvatarUploader(it) }
    val token = sl.getOrNull<SupabaseService>()?.client?.auth?.currentSession?.accessToken

    if (existing == null) {
        val created = profiles.create(
            name = result.name,
            bio = result.bio,
            avatar = result.avatar,
            isKids = result.isKids,
            photoUrl = result.photoUrl,
            coverUrl = result.coverUrl,
        )
        if (created != null && !result.usesPrimarySources) {
            profileSources?.setUsesPrimary(created.id, false)
        }
        if (created == null && token != null && uploader != null) {
            listOfNotNull(result.photoUrl, result.coverUrl).distinct().forEach { url ->
                uploader.delete(url = url, token = token)
            }
            return false
        }
        return created != null
    } else {
        val syncAccountName = existing.isDefault &&
            result.name != existing.name &&
            auth != null &&
            auth.state.value.isLoggedIn
        val oldAccountName = auth?.state?.value?.displayName
        if (syncAccountName && !auth!!.updateName(result.name)) {
            GlobalMessenger.showGlobalSnack("Could not update account name")
            return false
        }
        val renamed = profiles.rename(existing.id, result.name)
        if (!renamed && syncAccountName && auth != null) {
            profiles.rename(existing.id, existing.name)
            val restored = oldAccountName != null && auth.updateName(oldAccountName)
            GlobalMessenger.showGlobalSnack(
                if (restored) {
                    "Could not update profile name"
                } else {
                    "Could not restore account name; check your connection"
                },
            )
            return false
        }
        if (!existing.isDefault) {
            profileSources?.setUsesPrimary(existing.id, result.usesPrimarySources)
        }
        val synced = profiles.update(
            profileId = existing.id,
            bio = result.bio,
            avatar = result.avatar,
            isKids = result.isKids,
            photoUrl = result.photoUrl,
            clearPhotoUrl = result.photoUrl == null,
            coverUrl = result.coverUrl,
            clearCoverUrl = result.coverUrl == null,
        )
        if (!synced) {
            GlobalMessenger.showGlobalSnack("Saved on this device; cloud sync will retry.")
        } else if (token != null && uploader != null) {
            val prevPhoto = existing.photoUrl
            if (prevPhoto != null && prevPhoto != result.photoUrl &&
                profiles.profiles.none { it.id != existing.id && it.photoUrl == prevPhoto }
            ) {
                uploader.delete(url = prevPhoto, token = token)
            }
            val prevCover = existing.coverUrl
            if (prevCover != null && prevCover != result.coverUrl &&
                profiles.profiles.none {
                    it.id != existing.id && (it.coverUrl == prevCover || it.photoUrl == prevCover)
                }
            ) {
                uploader.delete(url = prevCover, token = token)
            }
        }
        return true
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewerProfileEditorScreen(
    profile: ViewerProfile? = null,
    initialAvatar: Int = 0,
    onSaved: (ProfileEditorResult) -> Unit,
    onDelete: (suspend () -> Boolean)? = null,
    onBack: () -> Unit,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locks = remember { sl.getOrNull<ProfileLockStore>() }
    val profileSources = remember { sl.getOrNull<ProfileSources>() }
    val klipy = remember { KlipyGifService.shared }
    val uploader = remember {
        sl.getOrNull<OkHttpClient>()?.let { ProfileAvatarUploader(it) }
            ?: ProfileAvatarUploader(OkHttpClient())
    }

    val isCreate = profile == null
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var bio by remember { mutableStateOf(profile?.bio.orEmpty()) }
    var avatar by remember { mutableIntStateOf((profile?.avatar ?: initialAvatar).coerceIn(0, viewerProfileAvatarIcons.lastIndex)) }
    var isKids by remember { mutableStateOf(profile?.isKids ?: false) }
    var photoUrl by remember { mutableStateOf(profile?.photoUrl) }
    var coverUrl by remember { mutableStateOf(profile?.coverUrl) }
    var usesPrimarySources by remember {
        mutableStateOf(
            if (profile == null || profile.isDefault) true else (profileSources?.usesPrimary(profile.id) ?: true),
        )
    }

    var uploadingPhoto by remember { mutableStateOf(false) }
    var uploadingCover by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showGifPicker by remember { mutableStateOf(false) }
    var showPinSetup by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var isLocked by remember { mutableStateOf(false) }
    var biometricOn by remember { mutableStateOf(false) }
    var canUseBiometrics by remember { mutableStateOf(false) }

    val unsavedUploads = remember { mutableListOf<String>() }

    LaunchedEffect(profile?.id) {
        if (profile != null && locks != null) {
            isLocked = runCatching { locks.isLocked(profile.id) }.getOrDefault(false)
            biometricOn = if (isLocked) runCatching { locks.biometricEnabled(profile.id) }.getOrDefault(false) else false
            canUseBiometrics = runCatching { locks.canUseBiometrics() }.getOrDefault(false)
        }
    }

    fun cleanupAbandonedUploads() {
        val token = sl.getOrNull<SupabaseService>()?.client?.auth?.currentSession?.accessToken ?: return
        val abandoned = unsavedUploads.toList()
        if (abandoned.isEmpty()) return
        scope.launch {
            abandoned.forEach { uploader.delete(url = it, token = token) }
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val token = sl.getOrNull<SupabaseService>()?.client?.auth?.currentSession?.accessToken
        if (token == null) {
            GlobalMessenger.showGlobalSnack("Sign in to upload a profile photo.")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            uploadingPhoto = true
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            val uploaded = if (bytes != null) uploader.upload(bytes, token) else null
            uploadingPhoto = false
            if (uploaded != null) {
                unsavedUploads.add(uploaded)
                photoUrl = uploaded
            } else {
                GlobalMessenger.showGlobalSnack(l10n.couldntUpdatePhoto)
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val token = sl.getOrNull<SupabaseService>()?.client?.auth?.currentSession?.accessToken
        if (token == null) {
            GlobalMessenger.showGlobalSnack("Sign in to upload a profile cover.")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            uploadingCover = true
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            val uploaded = if (bytes != null) uploader.uploadCover(bytes, token) else null
            uploadingCover = false
            if (uploaded != null) {
                unsavedUploads.add(uploaded)
                coverUrl = uploaded
            } else {
                GlobalMessenger.showGlobalSnack("Could not upload cover image.")
            }
        }
    }

    BackHandler {
        cleanupAbandonedUploads()
        onBack()
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = {
            FloatingGlassHeaderBar(
                title = if (isCreate) l10n.settingsAddProfile else l10n.settingsEditProfile,
                showBack = true,
                onBack = {
                    cleanupAbandonedUploads()
                    onBack()
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Cover + Avatar preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(AppColors.settingsCard),
                ) {
                    if (!coverUrl.isNullOrEmpty()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = "Profile cover",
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
                                            AppColors.accent.copy(alpha = 0.25f),
                                            AppColors.surface,
                                        ),
                                    ),
                                ),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!coverUrl.isNullOrEmpty()) {
                            OutlinedButton(
                                onClick = { coverUrl = null },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("profile_cover_remove_button"),
                            ) { Text("Remove cover") }
                        }
                        Button(
                            enabled = !uploadingCover,
                            onClick = {
                                coverPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.bg.copy(alpha = 0.85f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("profile_cover_pick_button"),
                        ) {
                            if (uploadingCover) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cover")
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(14.dp)
                            .size(82.dp)
                            .clip(CircleShape)
                            .background(viewerProfileAvatarColor(avatar))
                            .border(3.dp, AppColors.bg, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = viewerProfileAvatarIcon(avatar),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(38.dp),
                        )
                        if (!photoUrl.isNullOrEmpty()) {
                            AsyncImage(
                                model = photoUrl,
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }
                    }
                }

                // Photo / GIF pickers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !uploadingPhoto,
                        onClick = {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("profile_photo_pick_button"),
                    ) {
                        if (uploadingPhoto) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photo")
                        }
                    }
                    if (klipy.isConfigured) {
                        OutlinedButton(
                            onClick = { showGifPicker = true },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("profile_gif_pick_button"),
                        ) {
                            Icon(Icons.Outlined.GifBox, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("GIF")
                        }
                    }
                    if (!photoUrl.isNullOrEmpty()) {
                        TextButton(
                            onClick = { photoUrl = null },
                            modifier = Modifier.height(48.dp).testTag("profile_photo_remove_button"),
                        ) {
                            Text("Clear", color = AppColors.accent)
                        }
                    }
                }

                // Icon palette
                Text(
                    text = "OR PICK AN ICON",
                    style = AppText.caption.copy(letterSpacing = 1.2f.sp, color = AppColors.textSecondary),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    viewerProfileAvatarIcons.forEachIndexed { idx, icon ->
                        val selected = photoUrl.isNullOrEmpty() && avatar == idx
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(viewerProfileAvatarColor(idx))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) AppColors.accent else AppColors.hairline,
                                    shape = CircleShape,
                                )
                                .clickable {
                                    avatar = idx
                                    photoUrl = null
                                }
                                .testTag("profile_avatar_icon_$idx"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, contentDescription = "Avatar $idx", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 24) name = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_editor_name_input"),
                )

                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 160) bio = it },
                    label = { Text("Bio") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("profile_editor_bio_input"),
                )

                SettingsCard(
                    children = buildList {
                        add {
                            SettingsTile(
                                title = "Kids profile",
                                subtitle = "Limit browsing to family-friendly titles",
                                icon = Icons.Outlined.ChildCare,
                                onClick = { isKids = !isKids },
                                trailing = {
                                    Switch(
                                        checked = isKids,
                                        onCheckedChange = { isKids = it },
                                        colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent),
                                    )
                                },
                            )
                        }
                        if (profile == null || !profile.isDefault) {
                            add {
                                SettingsTile(
                                    title = "Use main profile's sources",
                                    subtitle = "Turn off for an independent source list on this profile.",
                                    icon = Icons.Outlined.DynamicFeed,
                                    onClick = { usesPrimarySources = !usesPrimarySources },
                                    trailing = {
                                        Switch(
                                            checked = usesPrimarySources,
                                            onCheckedChange = { usesPrimarySources = it },
                                            colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent),
                                        )
                                    },
                                )
                            }
                        }
                    },
                )

                if (profile != null && locks != null) {
                    SettingsSectionLabel("SECURITY")
                    SettingsCard(
                        children = buildList {
                            add {
                                SettingsTile(
                                    icon = Icons.Outlined.Lock,
                                    title = if (isLocked) "Profile PIN is on" else "Set a profile PIN",
                                    subtitle = if (isLocked) "Tap to change or remove PIN" else "Require a PIN when switching to this profile",
                                    onClick = { showPinSetup = true },
                                )
                            }
                            if (isLocked && canUseBiometrics) {
                                add {
                                    SettingsTile(
                                        title = "Unlock with biometrics",
                                        subtitle = "Use fingerprint or face unlock for this profile.",
                                        icon = Icons.Outlined.Fingerprint,
                                        onClick = {
                                            val next = !biometricOn
                                            scope.launch {
                                                runCatching {
                                                    locks.setBiometricEnabled(profile.id, next)
                                                    biometricOn = next
                                                }.onFailure { err ->
                                                    GlobalMessenger.showGlobalSnack(
                                                        (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong,
                                                    )
                                                }
                                            }
                                        },
                                        trailing = {
                                            Switch(
                                                checked = biometricOn,
                                                onCheckedChange = { enabled ->
                                                    scope.launch {
                                                        runCatching {
                                                            locks.setBiometricEnabled(profile.id, enabled)
                                                            biometricOn = enabled
                                                        }.onFailure { err ->
                                                            GlobalMessenger.showGlobalSnack(
                                                                (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong,
                                                            )
                                                        }
                                                    }
                                                },
                                                colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent),
                                            )
                                        },
                                    )
                                }
                            }
                        },
                    )
                }

                val canSave = name.trim().isNotEmpty() && !saving && !uploadingPhoto && !uploadingCover
                Button(
                    enabled = canSave,
                    onClick = {
                        saving = true
                        unsavedUploads.removeAll(setOfNotNull(photoUrl, coverUrl))
                        val abandoned = unsavedUploads.toList()
                        val token = sl.getOrNull<SupabaseService>()?.client?.auth?.currentSession?.accessToken
                        if (token != null && abandoned.isNotEmpty()) {
                            scope.launch { abandoned.forEach { uploader.delete(it, token) } }
                        }
                        onSaved(
                            ProfileEditorResult(
                                name = name.trim(),
                                bio = bio.trim(),
                                avatar = avatar,
                                isKids = isKids,
                                photoUrl = photoUrl,
                                coverUrl = coverUrl,
                                usesPrimarySources = usesPrimarySources,
                            ),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("profile_editor_save_button"),
                ) {
                    Text(l10n.save, fontWeight = FontWeight.SemiBold)
                }

                if (profile != null && !profile.isDefault && onDelete != null) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("profile_editor_delete_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = AppColors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Delete profile", color = AppColors.accent)
                    }
                }
            }
        }
    }

    if (showGifPicker) {
        KlipyGifPickerSheet(
            service = klipy,
            onSelect = { gif ->
                photoUrl = gif.avatarUrl
                showGifPicker = false
            },
            onDismiss = { showGifPicker = false },
        )
    }

    if (showPinSetup && profile != null && locks != null) {
        PinSetupDialog(
            profileId = profile.id,
            profileName = profile.name,
            locks = locks,
            openChange = isLocked,
            onResult = { newLocked ->
                showPinSetup = false
                if (newLocked != null) {
                    isLocked = newLocked
                    if (!newLocked) biometricOn = false
                }
            },
        )
    }

    if (confirmDelete && profile != null && onDelete != null) {
        AppDialog.Confirm(
            title = "Delete profile?",
            message = "Delete ${profile.name}? Watch history and list data for this profile will be removed.",
            confirmLabel = l10n.delete,
            destructive = true,
            onCancel = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    val deleted = onDelete()
                    if (deleted) onBack()
                }
            },
        )
    }
}
