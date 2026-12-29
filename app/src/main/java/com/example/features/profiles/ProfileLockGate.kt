/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/profiles/profile_lock_gate.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.profiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.profiles.ProfileAvatarFace
import com.example.core.profiles.ProfileLockException
import com.example.core.profiles.ProfileLockStore
import com.example.core.profiles.ViewerProfile
import com.example.core.profiles.ViewerProfileStore
import com.example.core.profiles.profilePhotoForFace
import com.example.core.profiles.viewerProfileAvatarColor
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.GlobalMessenger
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Checks whether [profile] can be entered right away (not locked or already
 * active + unlocked). Otherwise requests PIN/biometric prompt via [onNeedUnlock].
 */
suspend fun checkProfileLockGate(
    profile: ViewerProfile,
    locks: ProfileLockStore? = sl.getOrNull(),
    onRequireLogin: () -> Unit = {},
    onNeedUnlock: () -> Unit = {},
): Boolean {
    if (locks == null) return true
    val locked = try {
        locks.isLocked(profile.id)
    } catch (error: ProfileLockException) {
        if (error.code == "sign_in_required") {
            onRequireLogin()
        } else {
            GlobalMessenger.showGlobalSnack(error.userMessage)
        }
        return false
    } catch (_: Throwable) {
        GlobalMessenger.showGlobalSnack("Something went wrong")
        return false
    }
    if (!locked) return true
    val activeId = sl.getOrNull<ViewerProfileStore>()?.activeId
    if (locks.isUnlocked(profile.id) && activeId == profile.id) return true
    onNeedUnlock()
    return false
}

@Composable
fun PinUnlockDialog(
    profile: ViewerProfile,
    locks: ProfileLockStore,
    onResult: (Boolean) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }

    var pin by remember { mutableStateOf("") }
    var expectedLength by remember { mutableIntStateOf(6) }
    var legacy by remember { mutableStateOf(false) }
    var canBio by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recoveryMode by remember { mutableStateOf(false) }
    var recoveryCode by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    val shakeX = remember { Animatable(0f) }

    val accountPhoto = remember {
        sl.getOrNull<AuthCubit>()?.state?.value?.avatarUrl
    }

    LaunchedEffect(profile.id) {
        val len = runCatching { locks.pinLength(profile.id) }.getOrNull()
        val isLeg = runCatching { locks.needsLegacyPin(profile.id) }.getOrDefault(false)
        val bio = runCatching { locks.canUnlockWithBiometrics(profile.id) }.getOrDefault(false)
        if (len == 4 || len == 6) expectedLength = len
        legacy = isLeg
        canBio = bio
        if (bio && !isLeg) {
            delay(180)
            val ok = runCatching {
                locks.authenticateBiometric(l10n.enterProfilePin(profile.name), profileId = profile.id)
            }.getOrDefault(false)
            if (ok) onResult(true)
        }
    }

    suspend fun triggerShake() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        for (offset in listOf(-14f, 14f, -10f, 10f, -6f, 6f, 0f)) {
            shakeX.animateTo(offset, tween(35))
        }
    }

    fun submitPin(value: String = pin) {
        if (busy || value.length < 4) return
        scope.launch {
            busy = true
            error = null
            val ok = runCatching { locks.verify(profile.id, value) }
                .onFailure { err ->
                    error = (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong
                }
                .getOrDefault(false)
            busy = false
            if (ok) {
                onResult(true)
            } else {
                if (error == null) error = l10n.wrongPin
                pin = ""
                triggerShake()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onResult(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = AppColors.bg,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .testTag("pin_unlock_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        onClick = { if (!busy) onResult(false) },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .testTag("pin_unlock_close_button"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = l10n.cancel, tint = AppColors.textSecondary)
                    }
                }

                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(viewerProfileAvatarColor(profile.avatar)),
                    contentAlignment = Alignment.Center,
                ) {
                    ProfileAvatarFace(
                        profile = profile,
                        iconSize = 36.dp,
                        photoDiameter = 72.dp,
                        photoUrl = profilePhotoForFace(profile, accountPhoto),
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(profile.name, style = AppText.title)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (recoveryMode) "Reset PIN with recovery code" else l10n.enterProfilePin(profile.name),
                    style = AppText.body.copy(color = AppColors.textSecondary),
                    textAlign = TextAlign.Center,
                )

                if (recoveryMode) {
                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = recoveryCode,
                        onValueChange = { recoveryCode = it },
                        label = { Text("Recovery code") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_recovery_code_input"),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { v -> newPin = v.filter { it.isDigit() }.take(6) },
                        label = { Text("New PIN (4 or 6 digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_recovery_new_pin_input"),
                    )
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(error!!, style = AppText.caption.copy(color = AppColors.accent))
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { recoveryMode = false; error = null },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text(l10n.back) }
                        Button(
                            enabled = !busy && recoveryCode.isNotBlank() && ProfileLockStore.isValidNewPin(newPin),
                            onClick = {
                                scope.launch {
                                    busy = true
                                    error = null
                                    val ok = runCatching {
                                        locks.recover(profile.id, recoveryCode.trim(), newPin)
                                    }.onFailure { err ->
                                        error = (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong
                                    }.getOrDefault(false)
                                    busy = false
                                    if (ok) {
                                        onResult(true)
                                    } else if (error == null) {
                                        error = "Invalid recovery code"
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text("Reset PIN") }
                    }
                } else {
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier
                            .offset { IntOffset(shakeX.value.roundToInt(), 0) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val dotCount = if (legacy) maxOf(4, pin.length) else expectedLength
                        repeat(dotCount) { index ->
                            val filled = index < pin.length
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(if (filled) AppColors.accent else Color.Transparent)
                                    .border(
                                        width = 1.5.dp,
                                        color = if (filled) AppColors.accent else AppColors.textTertiary,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(modifier = Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                        if (busy) {
                            CircularProgressIndicator(
                                color = AppColors.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        } else if (error != null) {
                            Text(
                                text = error!!,
                                style = AppText.caption.copy(color = AppColors.accent),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    PinKeypad(
                        isTv = isTv,
                        showBiometric = canBio && !legacy,
                        onDigit = { digit ->
                            if (busy) return@PinKeypad
                            error = null
                            if (pin.length < (if (legacy) 12 else expectedLength)) {
                                val next = pin + digit
                                pin = next
                                if (!legacy && next.length == expectedLength) {
                                    submitPin(next)
                                }
                            }
                        },
                        onBackspace = {
                            if (!busy && pin.isNotEmpty()) {
                                pin = pin.dropLast(1)
                            }
                        },
                        onBiometric = {
                            scope.launch {
                                val ok = runCatching {
                                    locks.authenticateBiometric(l10n.enterProfilePin(profile.name), profileId = profile.id)
                                }.getOrDefault(false)
                                if (ok) onResult(true)
                            }
                        },
                    )

                    if (legacy || pin.length >= 4) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { submitPin() },
                            enabled = !busy && pin.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text(l10n.confirm)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            recoveryMode = true
                            error = null
                        },
                        modifier = Modifier.testTag("pin_forgot_button"),
                    ) {
                        Text("Forgot PIN?")
                    }
                }
            }
        }
    }
}

@Composable
fun PinSetupDialog(
    profileId: String,
    profileName: String,
    locks: ProfileLockStore,
    openChange: Boolean = false,
    onResult: (Boolean?) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }

    var alreadyLocked by remember { mutableStateOf(false) }
    var currentPin by remember { mutableStateOf("") }
    var verifiedCurrent by remember { mutableStateOf(false) }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var pinDigits by remember { mutableIntStateOf(4) }
    var recoveryCode by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(profileId) {
        alreadyLocked = runCatching { locks.isLocked(profileId) }.getOrDefault(false)
        verifiedCurrent = !alreadyLocked
    }

    if (recoveryCode != null) {
        RecoveryCodeDialog(
            code = recoveryCode!!,
            onDismiss = { onResult(true) },
        )
        return
    }

    Dialog(
        onDismissRequest = { if (!busy) onResult(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = AppColors.bg,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .testTag("pin_setup_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = when {
                        !verifiedCurrent -> "Verify current PIN"
                        alreadyLocked && !openChange -> "$profileName PIN lock"
                        alreadyLocked -> "Change PIN for $profileName"
                        else -> "Set PIN for $profileName"
                    },
                    style = AppText.title,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))

                if (!verifiedCurrent) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { currentPin = it.filter(Char::isDigit).take(8); error = null },
                        label = { Text("Current PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("pin_setup_current_input"),
                    )
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(error!!, style = AppText.caption.copy(color = AppColors.accent))
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onResult(null) },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text(l10n.cancel) }
                        Button(
                            enabled = !busy && currentPin.length >= 4,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val ok = runCatching { locks.verify(profileId, currentPin) }.getOrDefault(false)
                                    busy = false
                                    if (ok) {
                                        verifiedCurrent = true
                                    } else {
                                        error = l10n.wrongPin
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text(l10n.confirm) }
                    }
                    if (alreadyLocked) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            enabled = !busy && currentPin.length >= 4,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val ok = runCatching {
                                        locks.clear(profileId, pin = currentPin)
                                        true
                                    }.onFailure { err ->
                                        error = (err as? ProfileLockException)?.userMessage ?: l10n.wrongPin
                                    }.getOrDefault(false)
                                    busy = false
                                    if (ok) onResult(false)
                                }
                            },
                            modifier = Modifier.testTag("pin_remove_button"),
                        ) {
                            Text("Remove PIN", color = AppColors.accent)
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(4, 6).forEach { digits ->
                            val selected = pinDigits == digits
                            Surface(
                                color = if (selected) AppColors.accent else AppColors.settingsCard,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        pinDigits = digits
                                        newPin = newPin.take(digits)
                                        confirmPin = confirmPin.take(digits)
                                    }
                                    .testTag("pin_length_$digits"),
                            ) {
                                Text(
                                    text = "$digits digits",
                                    style = AppText.caption.copy(
                                        color = if (selected) Color.White else AppColors.textSecondary,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(pinDigits); error = null },
                        label = { Text("New PIN ($pinDigits digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("pin_setup_new_input"),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter(Char::isDigit).take(pinDigits); error = null },
                        label = { Text("Confirm PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = {}),
                        modifier = Modifier.fillMaxWidth().testTag("pin_setup_confirm_input"),
                    )

                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(error!!, style = AppText.caption.copy(color = AppColors.accent))
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onResult(null) },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text(l10n.cancel) }
                        Button(
                            enabled = !busy && newPin.length == pinDigits && confirmPin.length == pinDigits,
                            onClick = {
                                if (newPin != confirmPin) {
                                    error = l10n.pinMismatch
                                    return@Button
                                }
                                scope.launch {
                                    busy = true
                                    error = null
                                    val saved = runCatching {
                                        locks.setPin(
                                            profileId = profileId,
                                            pin = newPin,
                                            currentPin = currentPin.takeIf { alreadyLocked && it.isNotEmpty() },
                                        )
                                    }.onFailure { err ->
                                        error = (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong
                                    }.getOrDefault(false)
                                    busy = false
                                    if (saved) {
                                        val code = locks.takeRecoveryCode(profileId)
                                        if (code != null) {
                                            recoveryCode = code
                                        } else {
                                            onResult(true)
                                        }
                                    } else if (error == null) {
                                        error = "Could not save PIN"
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("pin_setup_save_button"),
                        ) { Text(l10n.save) }
                    }

                    if (alreadyLocked) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    runCatching {
                                        locks.clear(profileId, pin = currentPin.takeIf { it.isNotEmpty() })
                                    }.onSuccess { onResult(false) }
                                        .onFailure { err ->
                                            error = (err as? ProfileLockException)?.userMessage ?: l10n.somethingWentWrong
                                        }
                                    busy = false
                                }
                            },
                        ) {
                            Text("Turn off PIN lock", color = AppColors.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryCodeDialog(
    code: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = {},
        containerColor = AppColors.surface,
        title = { Text("Save your recovery code", style = AppText.title) },
        text = {
            Column {
                Text(
                    "Keep this code private. You will need it if you forget this profile’s PIN. Changing the PIN replaces this code.",
                    style = AppText.body.copy(color = AppColors.textSecondary),
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    color = AppColors.bg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = code,
                        style = AppText.title.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(14.dp).testTag("pin_recovery_code_text"),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    GlobalMessenger.showGlobalSnack("Copied")
                },
                modifier = Modifier.testTag("pin_recovery_copy_button"),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy")
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("pin_recovery_saved_button"),
            ) {
                Text("I saved it", color = AppColors.accent)
            }
        },
    )
}

@Composable
private fun PinKeypad(
    isTv: Boolean,
    showBiometric: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onBiometric: () -> Unit,
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { ch ->
                    KeypadButton(isTv = isTv, label = ch.toString(), onClick = { onDigit(ch) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showBiometric) {
                KeypadIconButton(
                    isTv = isTv,
                    icon = Icons.Outlined.Fingerprint,
                    contentDescription = "Unlock with biometrics",
                    testTag = "pin_biometric_button",
                    onClick = onBiometric,
                )
            } else {
                Spacer(Modifier.size(64.dp))
            }
            KeypadButton(isTv = isTv, label = "0", onClick = { onDigit('0') })
            KeypadIconButton(
                isTv = isTv,
                icon = Icons.AutoMirrored.Rounded.Backspace,
                contentDescription = "Backspace",
                testTag = "pin_backspace_button",
                onClick = onBackspace,
            )
        }
    }
}

@Composable
private fun KeypadButton(
    isTv: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val body: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(AppColors.settingsCard)
                .clickable(onClick = onClick)
                .testTag("pin_key_$label"),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = AppText.title.copy(fontSize = 22.sp))
        }
    }
    if (isTv) {
        TvFocusable(variant = TvFocusVariant.PILL, borderRadius = 32.dp, onTap = onClick) { _ -> body() }
    } else {
        body()
    }
}

@Composable
private fun KeypadIconButton(
    isTv: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
) {
    val body: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(AppColors.settingsCard.copy(alpha = 0.6f))
                .clickable(onClick = onClick)
                .testTag(testTag),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = contentDescription, tint = AppColors.textPrimary)
        }
    }
    if (isTv) {
        TvFocusable(variant = TvFocusVariant.PILL, borderRadius = 32.dp, onTap = onClick) { _ -> body() }
    } else {
        body()
    }
}
