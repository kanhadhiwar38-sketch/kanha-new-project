/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/auth_screens.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.localizeAuthError
import com.example.core.profiles.ProfileAvatarUploader
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.kDefaultProfileId
import com.example.core.profiles.profilePhotoForFace
import com.example.core.supabase.SupabaseService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.GlobalMessenger
import com.example.core.ui.PrimaryButton
import com.example.core.ui.SecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream

@Composable
fun LoginScreen(
    onBack: () -> Unit,
    onNavigateSignup: () -> Unit,
    onNavigatePairTv: () -> Unit = {},
) {
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    if (isTv) {
        LoginScreenTv(
            onBack = onBack,
            onNavigateSignup = onNavigateSignup,
            onNavigatePairTv = onNavigatePairTv,
        )
        return
    }
    BackHandler(onBack = onBack)

    val l10n = appStrings()
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        val c = cubit ?: return
        scope.launch {
            val ok = c.login(email.trim(), password)
            if (ok) onBack()
        }
    }

    AuthScaffold(
        title = l10n.welcomeBack,
        subtitle = l10n.signInToSyncYourListAcrossDevices,
        onBack = onBack,
    ) {
        AuthField(
            value = email,
            onValueChange = { email = it },
            hint = l10n.email,
            icon = Icons.Outlined.Mail,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            testTag = "login_email_input",
        )
        Spacer(Modifier.height(12.dp))
        AuthField(
            value = password,
            onValueChange = { password = it },
            hint = l10n.password,
            icon = Icons.Outlined.Lock,
            obscure = true,
            imeAction = ImeAction.Done,
            onDone = ::submit,
            testTag = "login_password_input",
        )
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            TextButton(
                onClick = { showForgot = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("forgot_password_button"),
            ) {
                Text(l10n.forgotPassword, style = AppText.caption.copy(color = AppColors.accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        AuthSubmitBlock(
            label = l10n.logIn,
            busy = state.busy,
            error = localizeAuthError(l10n, state.error),
            testTag = "login_submit_button",
            onClick = ::submit,
        )
        Spacer(Modifier.height(14.dp))
        AuthSwitchLink(
            prompt = l10n.dontHaveAnAccount,
            action = l10n.signUp,
            testTag = "login_to_signup_button",
            onClick = onNavigateSignup,
        )
    }

    if (showForgot) {
        ForgotPasswordDialog(
            initialEmail = email.trim(),
            onDismiss = { showForgot = false },
        )
    }
}

@Composable
fun SignupScreen(
    onBack: () -> Unit,
    onNavigateLogin: () -> Unit,
) {
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    if (isTv) {
        SignupScreenTv(
            onBack = onBack,
            onNavigateLogin = onNavigateLogin,
        )
        return
    }
    BackHandler(onBack = onBack)

    val l10n = appStrings()
    val context = LocalContext.current
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()

    val pickPhoto = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) avatarUri = uri
    }

    fun submit() {
        val c = cubit ?: return
        if (password.length < 8) {
            GlobalMessenger.showGlobalSnack(l10n.passwordMustBeAtLeast8Characters)
            return
        }
        scope.launch {
            val ok = c.signUp(name.trim(), email.trim(), password)
            if (!ok) return@launch
            val chosen = avatarUri
            if (chosen != null) {
                val bytes = readCompressedImageBytes(context, chosen, maxDim = 256, quality = 80)
                if (bytes != null) {
                    val uploaded = c.updateAvatar(bytes, "jpg")
                    if (!uploaded) {
                        GlobalMessenger.showGlobalSnack(l10n.couldntUpdatePhoto)
                    }
                }
            }
            onBack()
        }
    }

    AuthScaffold(
        title = l10n.createAccount,
        subtitle = l10n.saveYourListAndContinueWatchingAnywhere,
        onBack = onBack,
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(AppColors.surface)
                    .border(1.dp, AppColors.hairline, CircleShape)
                    .clickable {
                        pickPhoto.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }
                    .testTag("signup_avatar_picker"),
                contentAlignment = Alignment.Center,
            ) {
                if (avatarUri != null) {
                    AsyncImage(
                        model = avatarUri,
                        contentDescription = l10n.addPhoto,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = l10n.addPhoto,
                            tint = AppColors.textTertiary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = l10n.addPhoto,
                            style = AppText.caption.copy(fontSize = 10.sp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        AuthField(
            value = name,
            onValueChange = { name = it },
            hint = l10n.name,
            icon = Icons.Outlined.Person,
            imeAction = ImeAction.Next,
            testTag = "signup_name_input",
        )
        Spacer(Modifier.height(12.dp))
        AuthField(
            value = email,
            onValueChange = { email = it },
            hint = l10n.email,
            icon = Icons.Outlined.Mail,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            testTag = "signup_email_input",
        )
        Spacer(Modifier.height(12.dp))
        AuthField(
            value = password,
            onValueChange = { password = it },
            hint = l10n.password8Characters,
            icon = Icons.Outlined.Lock,
            obscure = true,
            imeAction = ImeAction.Done,
            onDone = ::submit,
            testTag = "signup_password_input",
        )
        Spacer(Modifier.height(20.dp))
        AuthSubmitBlock(
            label = l10n.signUp,
            busy = state.busy,
            error = localizeAuthError(l10n, state.error),
            testTag = "signup_submit_button",
            onClick = ::submit,
        )
        Spacer(Modifier.height(14.dp))
        AuthSwitchLink(
            prompt = "Already have an account?",
            action = l10n.logIn,
            testTag = "signup_to_login_button",
            onClick = onNavigateLogin,
        )
    }
}

@Composable
fun ForgotPasswordDialog(
    initialEmail: String = "",
    onDismiss: () -> Unit,
) {
    val l10n = appStrings()
    var email by remember { mutableStateOf(initialEmail) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun send() {
        val target = email.trim()
        if (target.isEmpty() || busy) return
        busy = true
        scope.launch {
            val cubit = if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null
            val err = cubit?.sendRecovery(target)
            GlobalMessenger.showGlobalSnack(err ?: l10n.resetLinkSent)
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        title = { Text(l10n.resetPassword, style = AppText.title) },
        text = {
            Column {
                Text(
                    "Enter your account email and we'll send a link to set a new password.",
                    style = AppText.body,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(l10n.email) },
                    placeholder = { Text(l10n.youExampleCom) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { send() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("forgot_password_email_input"),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(l10n.cancel)
            }
        },
        confirmButton = {
            TextButton(
                onClick = ::send,
                enabled = !busy,
                modifier = Modifier.testTag("forgot_password_send_button"),
            ) {
                Text(l10n.sendLink)
            }
        },
    )
}

@Composable
fun ProfileAccountSection(
    onOpenLogin: () -> Unit,
    onLoggedOut: () -> Unit = {},
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    val profilesStore = remember {
        if (sl.isRegistered<ViewerProfileStore>()) sl<ViewerProfileStore>() else null
    }
    val scope = rememberCoroutineScope()

    var avatarUploading by remember { mutableStateOf(false) }
    var editingName by remember { mutableStateOf(false) }
    var showSafeLogoutDialog by remember { mutableStateOf(false) }
    var showReconnectDialog by remember { mutableStateOf(false) }
    var loggingOutSaving by remember { mutableStateOf<Boolean?>(null) }

    val pickAvatar = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null || cubit == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = readCompressedImageBytes(
                context,
                uri,
                maxDim = ProfileAvatarUploader.MAX_AVATAR_DIMENSION,
                quality = 90,
            ) ?: return@launch
            val token = if (sl.isRegistered<SupabaseService>()) {
                sl<SupabaseService>().client.auth.currentSession?.accessToken
            } else {
                null
            }
            if (token == null) {
                GlobalMessenger.showGlobalSnack(l10n.couldntUpdatePhoto)
                return@launch
            }
            avatarUploading = true
            try {
                val http = if (sl.isRegistered<OkHttpClient>()) sl<OkHttpClient>() else OkHttpClient()
                val uploader = ProfileAvatarUploader(http)
                val uploadedUrl = uploader.upload(bytes, token)
                if (uploadedUrl == null) {
                    GlobalMessenger.showGlobalSnack(l10n.couldntUpdatePhoto)
                    return@launch
                }
                val profile = profilesStore?.profiles?.firstOrNull { it.id == kDefaultProfileId }
                if (profilesStore != null && profile != null) {
                    val synced = profilesStore.update(
                        profile.id,
                        photoUrl = uploadedUrl,
                        clearPhotoUrl = false,
                    )
                    val oldUrl = profile.photoUrl
                    if (synced && !oldUrl.isNullOrEmpty() && oldUrl != uploadedUrl) {
                        val stillUsed = profilesStore.profiles.any {
                            it.id != profile.id && it.photoUrl == oldUrl
                        }
                        if (!stillUsed) uploader.delete(oldUrl, token)
                    }
                }
            } catch (_: Throwable) {
                GlobalMessenger.showGlobalSnack(l10n.couldntUpdatePhoto)
            } finally {
                avatarUploading = false
            }
        }
    }

    if (!state.isLoggedIn) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = if (isTv) 20.dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = l10n.notSignedIn, style = AppText.body)
            Spacer(Modifier.height(12.dp))
            if (isTv) {
                TvFocusable(
                    autofocus = true,
                    variant = TvFocusVariant.ROW,
                    borderRadius = 14.dp,
                    semanticLabel = l10n.signIn,
                    onTap = onOpenLogin,
                ) { _ ->
                    Surface(
                        color = Color(0x1AFFFFFF),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.5.dp, AppColors.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Login,
                                contentDescription = null,
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                l10n.signIn,
                                style = AppText.button.copy(color = AppColors.textPrimary),
                            )
                        }
                    }
                }
            } else {
                SecondaryButton(
                    label = l10n.signIn,
                    icon = Icons.AutoMirrored.Rounded.Login,
                    onClick = onOpenLogin,
                    modifier = Modifier.testTag("profile_signin_button"),
                )
            }
        }
        return
    }

    val defaultProfile = profilesStore?.profiles?.firstOrNull { it.id == kDefaultProfileId }
    val resolvedPhotoUrl = if (defaultProfile != null) {
        profilePhotoForFace(profile = defaultProfile, accountPhotoUrl = state.avatarUrl)
    } else {
        state.avatarUrl
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val avatarSize = if (isTv) 112.dp else 96.dp
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(AppColors.surface2)
                .let { mod ->
                    if (!isTv && !avatarUploading) {
                        mod.clickable {
                            pickAvatar.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }
                    } else {
                        mod
                    }
                }
                .testTag("profile_avatar_box"),
            contentAlignment = Alignment.Center,
        ) {
            if (!resolvedPhotoUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = resolvedPhotoUrl,
                    contentDescription = state.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = state.displayName.firstOrNull()?.uppercase() ?: "?",
                    style = AppText.largeTitle,
                )
            }
            if (avatarUploading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White,
                    )
                }
            } else if (!isTv) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(AppColors.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = l10n.addPhoto,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = state.displayName.ifEmpty { l10n.notSignedIn },
                style = AppText.title,
            )
            if (!isTv) {
                IconButton(
                    onClick = { editingName = true },
                    modifier = Modifier.testTag("profile_edit_name_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = l10n.editName,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        val email = state.user?.email.orEmpty()
        if (email.isNotEmpty()) {
            Text(
                text = email,
                style = AppText.caption.copy(color = AppColors.textSecondary),
            )
        }
        Spacer(Modifier.height(20.dp))
        SecondaryButton(
            label = l10n.logOut,
            icon = Icons.AutoMirrored.Rounded.Logout,
            onClick = {
                val c = cubit ?: return@SecondaryButton
                if (hasLocalLibraryData() && !c.hasLiveSession) {
                    showSafeLogoutDialog = true
                } else {
                    scope.launch {
                        loggingOutSaving = hasLocalLibraryData() && c.hasLiveSession
                        val done = backupAndLogout()
                        loggingOutSaving = null
                        if (done) onLoggedOut()
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_logout_button"),
        )
    }

    if (editingName) {
        EditNameDialog(
            initialName = state.displayName,
            onDismiss = { editingName = false },
            onSave = { newName ->
                editingName = false
                val c = cubit ?: return@EditNameDialog
                scope.launch {
                    val defaultP = profilesStore?.profiles?.firstOrNull { it.id == kDefaultProfileId }
                    val updateAccount = c.currentState.displayName != newName
                    val updateProfile = defaultP != null && defaultP.name != newName
                    if (updateAccount && !c.updateName(newName)) {
                        GlobalMessenger.showGlobalSnack(l10n.couldnTUpdateYourName)
                        return@launch
                    }
                    if (updateProfile && defaultP != null && profilesStore != null) {
                        profilesStore.rename(defaultP.id, newName)
                    }
                }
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
                    onLoggedOut()
                }
            },
            onReconnectAndBackup = {
                showSafeLogoutDialog = false
                showReconnectDialog = true
            },
        )
    }

    if (showReconnectDialog) {
        ReconnectDialog(
            onResult = { ok ->
                showReconnectDialog = false
                if (ok) {
                    scope.launch {
                        loggingOutSaving = true
                        val done = backupAndLogout()
                        loggingOutSaving = null
                        if (done) onLoggedOut()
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
private fun EditNameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val l10n = appStrings()
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        title = { Text(l10n.editName, style = AppText.title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 40) name = it },
                placeholder = { Text(l10n.yourName) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        val trimmed = name.trim()
                        if (trimmed.isNotEmpty()) onSave(trimmed)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_name_input"),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(l10n.cancel) }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) onSave(trimmed)
                },
                modifier = Modifier.testTag("edit_name_save_button"),
            ) {
                Text(l10n.save)
            }
        },
    )
}

@Composable
internal fun AuthScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val l10n = appStrings()
    Scaffold(
        containerColor = AppColors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("auth_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = l10n.back,
                        tint = AppColors.textPrimary,
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(text = title, style = AppText.largeTitle)
                Spacer(Modifier.height(6.dp))
                Text(text = subtitle, style = AppText.body.copy(color = AppColors.textSecondary))
                Spacer(Modifier.height(28.dp))
                content()
            }
        }
    }
}

@Composable
internal fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    icon: ImageVector? = null,
    obscure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    testTag: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = { Text(hint, color = AppColors.textTertiary) },
        leadingIcon = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        visualTransformation = if (obscure) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = AppColors.surface,
            unfocusedContainerColor = AppColors.surface,
            focusedBorderColor = AppColors.accent,
            unfocusedBorderColor = AppColors.hairline,
            focusedTextColor = AppColors.textPrimary,
            unfocusedTextColor = AppColors.textPrimary,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}

@Composable
internal fun AuthSubmitBlock(
    label: String,
    busy: Boolean,
    error: String?,
    testTag: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!error.isNullOrEmpty()) {
            Text(
                text = error,
                style = AppText.caption.copy(color = AppColors.accent),
            )
            Spacer(Modifier.height(10.dp))
        }
        if (busy) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = AppColors.accent,
                )
            }
        } else {
            PrimaryButton(
                label = label,
                onClick = onClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag),
            )
        }
    }
}

@Composable
internal fun AuthSwitchLink(
    prompt: String,
    action: String,
    testTag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag(testTag),
        colors = ButtonDefaults.textButtonColors(contentColor = AppColors.textSecondary),
    ) {
        Text(
            text = buildAnnotatedString {
                append("$prompt  ")
                withStyle(SpanStyle(color = AppColors.accent, fontWeight = FontWeight.Bold)) {
                    append(action)
                }
            },
            style = AppText.caption,
            textAlign = TextAlign.Center,
        )
    }
}

internal suspend fun readCompressedImageBytes(
    context: Context,
    uri: Uri,
    maxDim: Int = 256,
    quality: Int = 80,
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext null
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@withContext raw
        val w = decoded.width
        val h = decoded.height
        val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h).coerceAtLeast(1))
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (w * scale).toInt().coerceAtLeast(1),
                (h * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
        val out = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
        if (target !== decoded) target.recycle()
        decoded.recycle()
        out.toByteArray()
    }.getOrNull()
}
