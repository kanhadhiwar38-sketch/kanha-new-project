/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/reconnect.dart & lib/features/auth/auth_connection_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.l10n
import com.example.core.locale.localizeAuthError
import com.example.core.playback.MyListStore
import com.example.core.playback.WatchHistory
import com.example.core.reading.ReadHistory
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.GlobalMessenger
import com.example.core.ui.PrimaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class AuthConnectionPhase {
    IDLE,
    CONNECTING,
    CONNECTED,
    FAILED,
}

private data class LibraryPushSummary(
    val history: Int,
    val list: Int,
    val failed: Int,
)

private suspend fun pushLibrary(): LibraryPushSummary = coroutineScope {
    val whDef = async {
        if (sl.isRegistered<WatchHistory>()) sl<WatchHistory>().pushAllLocalToCloud() else null
    }
    val rhDef = async {
        if (sl.isRegistered<ReadHistory>()) sl<ReadHistory>().pushAllLocalToCloud() else null
    }
    val mlDef = async {
        if (sl.isRegistered<MyListStore>()) sl<MyListStore>().pushAllLocalToCloud() else null
    }
    val wh = whDef.await()
    val rh = rhDef.await()
    val ml = mlDef.await()
    LibraryPushSummary(
        history = (wh?.pushed ?: 0) + (rh?.pushed ?: 0),
        list = ml?.pushed ?: 0,
        failed = (wh?.failed ?: 0) + (rh?.failed ?: 0) + (ml?.failed ?: 0),
    )
}

/**
 * Ensures the app has a live session before a cloud write.
 * Shows the reconnect password dialog when cached-only.
 */
suspend fun ensureLiveSession(
    promptReconnect: suspend () -> Boolean,
): Boolean {
    if (!sl.isRegistered<AuthCubit>()) return false
    val cubit = sl<AuthCubit>()
    if (cubit.currentState.user == null) return false
    if (cubit.ensureFreshSession()) return true
    return promptReconnect()
}

/**
 * Pushes local library to cloud, showing feedback via [GlobalMessenger].
 */
suspend fun syncLibraryNow(
    context: android.content.Context,
    promptReconnect: suspend () -> Boolean,
) {
    val l10n = context.l10n
    if (!sl.isRegistered<AuthCubit>()) return
    val auth = sl<AuthCubit>()
    val userId = auth.currentState.user?.id
    if (userId == null) {
        GlobalMessenger.showGlobalSnack(l10n.signInFirst)
        return
    }
    val live = ensureLiveSession(promptReconnect)
    if (auth.currentState.user?.id != userId) return
    if (!live) {
        GlobalMessenger.showGlobalSnack(l10n.reconnectToSyncLibrary)
        return
    }
    GlobalMessenger.showGlobalSnack(l10n.syncingLibraryToCloud)
    val result = pushLibrary()
    if (auth.currentState.user?.id != userId) return
    val msg = when {
        result.failed > 0 -> "Library sync incomplete. Please try again."
        result.history == 0 && result.list == 0 -> l10n.syncLibraryAlreadySynced
        else -> l10n.syncLibraryPushed(result.history, result.list)
    }
    GlobalMessenger.showGlobalSnack(msg)
}

fun hasLocalLibraryData(): Boolean {
    val wh = if (sl.isRegistered<WatchHistory>()) sl<WatchHistory>().all().isNotEmpty() else false
    val rh = if (sl.isRegistered<ReadHistory>()) sl<ReadHistory>().all().isNotEmpty() else false
    val ml = if (sl.isRegistered<MyListStore>()) sl<MyListStore>().all().isNotEmpty() else false
    return wh || rh || ml
}

suspend fun backupAndLogout(): Boolean {
    if (!sl.isRegistered<AuthCubit>()) return false
    val auth = sl<AuthCubit>()
    val userId = auth.currentState.user?.id
    if (auth.hasLiveSession && userId != null) {
        val summary = try {
            withTimeoutOrNull(60_000L) { pushLibrary() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (summary == null || summary.failed > 0) {
            GlobalMessenger.showGlobalSnack("Library backup incomplete. Please try again.")
            return false
        }
    }
    if (auth.currentState.user?.id != userId) return false
    auth.logout()
    return true
}

@Composable
fun ReconnectDialog(
    onResult: (Boolean) -> Unit,
) {
    val l10n = appStrings()
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val email = cubit?.currentState?.user?.email.orEmpty()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy || password.isEmpty() || cubit == null) return
        busy = true
        error = null
        scope.launch {
            val ok = cubit.reconnect(password)
            if (ok) {
                onResult(true)
            } else {
                busy = false
                error = localizeAuthError(l10n, cubit.currentState.error) ?: l10n.wrongPassword
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onResult(false) },
        properties = DialogProperties(dismissOnClickOutside = !busy),
    ) {
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
            ) {
                Text(text = l10n.reconnectToSync, style = AppText.title)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Your session expired. Enter your password to reconnect ${
                        email.ifEmpty { l10n.yourAccount }
                    } and sync your library.",
                    style = AppText.caption,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    enabled = !busy,
                    singleLine = true,
                    placeholder = {
                        Text(l10n.password, color = AppColors.textTertiary)
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.surface2,
                        unfocusedContainerColor = AppColors.surface2,
                        focusedBorderColor = AppColors.accent,
                        unfocusedBorderColor = AppColors.hairline,
                        focusedTextColor = AppColors.textPrimary,
                        unfocusedTextColor = AppColors.textPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reconnect_password_input"),
                )
                if (!error.isNullOrEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error!!,
                        style = AppText.caption.copy(color = AppColors.accent),
                    )
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton(
                    label = if (busy) l10n.reconnecting else l10n.reconnect,
                    onClick = if (busy) null else ::submit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reconnect_submit_button"),
                )
            }
        }
    }
}

@Composable
fun SafeLogoutConfirmDialog(
    onCancel: () -> Unit,
    onLogoutAnyway: () -> Unit,
    onReconnectAndBackup: () -> Unit,
) {
    val l10n = appStrings()
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = AppColors.surface,
        title = {
            Text(text = l10n.backUpBeforeLoggingOut, style = AppText.title)
        },
        text = {
            Text(
                text = "Your library isn't saved to the cloud yet, so logging out will remove it from this device. Reconnect to back it up first?",
                style = AppText.caption,
            )
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("logout_cancel_button"),
                ) {
                    Text(l10n.cancel, style = AppText.button)
                }
                TextButton(
                    onClick = onLogoutAnyway,
                    modifier = Modifier.testTag("logout_anyway_button"),
                ) {
                    Text(
                        l10n.logOutAnyway,
                        style = AppText.button.copy(color = AppColors.textSecondary),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onReconnectAndBackup,
                modifier = Modifier.testTag("logout_reconnect_button"),
            ) {
                Text(
                    l10n.reconnect,
                    style = AppText.button.copy(color = AppColors.accent),
                )
            }
        },
    )
}

@Composable
fun LogoutProgressDialog(saving: Boolean) {
    val l10n = appStrings()
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(16.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = AppColors.accent,
                )
                Spacer(Modifier.width(20.dp))
                Column {
                    Text(l10n.logOut, style = AppText.button)
                    if (saving) {
                        Spacer(Modifier.height(4.dp))
                        Text(l10n.syncingLibraryToCloud, style = AppText.caption)
                    }
                }
            }
        }
    }
}

object AuthConnectionState {
    private val _phase = MutableStateFlow(AuthConnectionPhase.IDLE)
    val phase: StateFlow<AuthConnectionPhase> = _phase.asStateFlow()

    fun set(phase: AuthConnectionPhase) {
        _phase.value = phase
    }
}

@Composable
fun AuthConnectionOverlay(
    phaseFlow: StateFlow<AuthConnectionPhase> = AuthConnectionState.phase,
    onContinue: () -> Unit = { AuthConnectionState.set(AuthConnectionPhase.IDLE) },
    content: @Composable () -> Unit,
) {
    val phase by phaseFlow.collectAsState()
    Box(modifier = Modifier.fillMaxSize()) {
        content()
        if (phase != AuthConnectionPhase.IDLE) {
            AuthConnectionScreen(
                phase = phase,
                onContinue = onContinue,
            )
        }
    }
}

@Composable
fun AuthConnectionScreen(
    phase: AuthConnectionPhase,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val titleAndSub: Pair<String, String> = when (phase) {
        AuthConnectionPhase.CONNECTING -> l10n.connectingEllipsis to "Finishing sign-in…"
        AuthConnectionPhase.CONNECTED -> l10n.connected to "You can close this window."
        AuthConnectionPhase.FAILED -> "Couldn't connect" to "Please try again."
        AuthConnectionPhase.IDLE -> "" to ""
    }
    val title = titleAndSub.first
    val subtitle = titleAndSub.second

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            when (phase) {
                AuthConnectionPhase.CONNECTING, AuthConnectionPhase.IDLE -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        strokeWidth = 2.5.dp,
                        color = AppColors.textPrimary,
                    )
                }
                AuthConnectionPhase.CONNECTED -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = l10n.connected,
                        tint = AppColors.textPrimary,
                        modifier = Modifier.size(56.dp),
                    )
                }
                AuthConnectionPhase.FAILED -> {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = title,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(56.dp),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = title,
                style = AppText.title.copy(fontSize = 24.spFallback(), fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = subtitle,
                style = AppText.body.copy(color = AppColors.textSecondary),
                textAlign = TextAlign.Center,
            )
            if (phase == AuthConnectionPhase.CONNECTED || phase == AuthConnectionPhase.FAILED) {
                Spacer(Modifier.height(32.dp))
                PrimaryButton(
                    label = l10n.continueLabel,
                    onClick = onContinue,
                    modifier = Modifier.testTag("auth_connection_continue_button"),
                )
            }
        }
    }
}

private fun Int.spFallback() = androidx.compose.ui.unit.TextUnit(24f, androidx.compose.ui.unit.TextUnitType.Sp)
