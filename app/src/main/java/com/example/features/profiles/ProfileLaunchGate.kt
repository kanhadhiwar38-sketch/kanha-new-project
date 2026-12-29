/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/profiles/profile_launch_gate.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.profiles.ProfileLockException
import com.example.core.profiles.ProfileLockStore
import com.example.core.profiles.ProfileShellScope
import com.example.core.profiles.ViewerProfileStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.features.auth.AuthCubit
import kotlinx.coroutines.launch

/**
 * Forces the full-screen profile chooser on launch whenever the account has
 * multiple profiles or "Ask who's watching" is enabled, or when switching
 * onto an unapproved/locked profile.
 */
@Composable
fun ProfileLaunchGate(
    onOpenLogin: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val l10n = appStrings()
    val profiles = remember { sl.getOrNull<ViewerProfileStore>() }
    val locks = remember { sl.getOrNull<ProfileLockStore>() }
    val auth = remember { sl.getOrNull<AuthCubit>() }
    val scope = rememberCoroutineScope()

    if (profiles == null) {
        content()
        return
    }

    val activeProfile by profiles.active.collectAsState()
    val rev by profiles.revision.collectAsState()
    val authState = auth?.state?.collectAsState()?.value

    var deferContent by remember { mutableStateOf(true) }
    var pickerVisible by remember { mutableStateOf(false) }
    var lockError by remember { mutableStateOf<Throwable?>(null) }
    var checkGeneration by remember { mutableIntStateOf(0) }
    var prevContext by remember { mutableStateOf(profiles.ownerKey to profiles.activeId) }
    var prevUserId by remember { mutableStateOf(authState?.user?.id) }

    suspend fun evaluateGate(checkLaunchPreference: Boolean) {
        if (pickerVisible) return
        val gen = ++checkGeneration
        lockError = null
        deferContent = true

        val onlyOne = profiles.isLoadedForCurrentUser && profiles.profiles.size == 1
        if (checkLaunchPreference && profiles.askOnLaunch && !onlyOne) {
            pickerVisible = true
            return
        }

        if (locks != null) {
            val active = profiles.activeProfile
            val isLocked = try {
                locks.isLocked(active.id)
            } catch (e: ProfileLockException) {
                if (profiles.askOnLaunch) {
                    if (gen == checkGeneration) lockError = e
                    return
                }
                false
            } catch (t: Throwable) {
                if (profiles.askOnLaunch) {
                    if (gen == checkGeneration) lockError = t
                    return
                }
                false
            }
            if (gen != checkGeneration) return
            if (isLocked && !locks.isUnlocked(active.id) && profiles.askOnLaunch) {
                pickerVisible = true
                return
            }
        }
        if (gen == checkGeneration) {
            deferContent = false
        }
    }

    LaunchedEffect(Unit) {
        evaluateGate(checkLaunchPreference = true)
    }

    LaunchedEffect(authState?.user?.id) {
        val uid = authState?.user?.id
        if (uid != prevUserId) {
            prevUserId = uid
            checkGeneration++
            locks?.clearSwitchApprovals()
            locks?.lockEntry(profiles.activeId)
            deferContent = true
            lockError = null
            if (profiles.isLoadedForCurrentUser && !pickerVisible) {
                evaluateGate(checkLaunchPreference = false)
            }
        }
    }

    LaunchedEffect(activeProfile?.id, rev) {
        val next = profiles.ownerKey to profiles.activeId
        if (next != prevContext) {
            val ownerChanged = next.first != prevContext.first
            prevContext = next
            checkGeneration++
            if (ownerChanged) locks?.clearSwitchApprovals()
            val approved = locks?.consumeSwitchApproval(next.second) ?: false
            if (!approved) locks?.lockEntry(next.second)
            if (!pickerVisible) {
                deferContent = !approved
                lockError = null
                if (!approved) evaluateGate(checkLaunchPreference = false)
            }
        }
    }

    ProfileShellScope(
        deferContent = deferContent,
        deferTabs = pickerVisible,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (val err = lockError) {
                null -> content()
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AppColors.bg)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val lockEx = err as? ProfileLockException
                        Text(
                            text = lockEx?.userMessage ?: l10n.somethingWentWrong,
                            style = AppText.body,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        if (lockEx?.code == "sign_in_required") {
                            Button(
                                onClick = onOpenLogin,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                                modifier = Modifier.testTag("profile_gate_signin_button"),
                            ) {
                                Text(l10n.signIn)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Button(
                            onClick = { scope.launch { evaluateGate(checkLaunchPreference = true) } },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                            modifier = Modifier.testTag("profile_gate_retry_button"),
                        ) {
                            Text(l10n.retry)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = pickerVisible,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ViewerProfilesScreen(
                    selectionOnly = true,
                    onProfilePrepared = { deferContent = false },
                    onSelected = {
                        pickerVisible = false
                        deferContent = false
                    },
                    onOpenLogin = onOpenLogin,
                )
            }
        }
    }
}
