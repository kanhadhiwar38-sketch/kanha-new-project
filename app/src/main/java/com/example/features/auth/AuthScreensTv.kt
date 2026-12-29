/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/auth_screens_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.localizeAuthError
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvBackHeader
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.tv.TvTextField
import com.example.core.ui.GlobalMessenger
import kotlinx.coroutines.launch

@Composable
fun LoginScreenTv(
    onBack: () -> Unit,
    onNavigateSignup: () -> Unit,
    onNavigatePairTv: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun submit() {
        val c = cubit ?: return
        scope.launch {
            val ok = c.login(email.trim(), password)
            if (ok) onBack()
        }
    }

    TvPushedScaffold(onBack = onBack) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .width(480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 48.dp, vertical = 48.dp),
            ) {
                Text(text = l10n.welcomeBack, style = AppText.largeTitle)
                Spacer(Modifier.height(8.dp))
                Text(text = l10n.signInToSyncYourListAcrossDevices, style = AppText.body)
                Spacer(Modifier.height(32.dp))

                TvTextField(
                    value = email,
                    onValueChange = { email = it },
                    hint = l10n.email,
                    autofocus = true,
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                    testTag = "tv_login_email_input",
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    value = password,
                    onValueChange = { password = it },
                    hint = l10n.password,
                    obscureText = true,
                    imeAction = ImeAction.Done,
                    onSubmitted = { submit() },
                    testTag = "tv_login_password_input",
                )
                Spacer(Modifier.height(24.dp))

                val errMsg = localizeAuthError(l10n, state.error)
                if (!errMsg.isNullOrEmpty()) {
                    Text(text = errMsg, style = AppText.caption.copy(color = AppColors.accent))
                    Spacer(Modifier.height(10.dp))
                }
                if (state.busy) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.4.dp,
                            color = AppColors.accent,
                        )
                    }
                } else {
                    TvFocusable(
                        variant = TvFocusVariant.ROW,
                        semanticLabel = l10n.logIn,
                        onTap = ::submit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_login_submit_button"),
                    ) { _ ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = l10n.logIn,
                                style = AppText.button.copy(color = Color.Black),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                TvFocusable(
                    variant = TvFocusVariant.PILL,
                    semanticLabel = l10n.signInWithYourPhone,
                    onTap = onNavigatePairTv,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_login_pair_button"),
                ) { _ ->
                    Text(
                        text = buildAnnotatedString {
                            append("${l10n.typingIsAPain}  ")
                            withStyle(SpanStyle(color = AppColors.accent, fontWeight = FontWeight.Bold)) {
                                append(l10n.signInWithYourPhone)
                            }
                        },
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                }

                Spacer(Modifier.height(8.dp))
                TvFocusable(
                    variant = TvFocusVariant.PILL,
                    semanticLabel = l10n.signUp,
                    onTap = onNavigateSignup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_login_signup_button"),
                ) { _ ->
                    Text(
                        text = buildAnnotatedString {
                            append("${l10n.dontHaveAnAccount}  ")
                            withStyle(SpanStyle(color = AppColors.accent, fontWeight = FontWeight.Bold)) {
                                append(l10n.signUp)
                            }
                        },
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SignupScreenTv(
    onBack: () -> Unit,
    onNavigateLogin: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun submit() {
        val c = cubit ?: return
        if (password.length < 8) {
            GlobalMessenger.showGlobalSnack(l10n.passwordMustBeAtLeast8Characters)
            return
        }
        scope.launch {
            val ok = c.signUp(name.trim(), email.trim(), password)
            if (ok) onBack()
        }
    }

    TvPushedScaffold(onBack = onBack) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .width(480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 48.dp, vertical = 48.dp),
            ) {
                Text(text = l10n.createAccount, style = AppText.largeTitle)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = l10n.saveYourListAndContinueWatchingAnywhere,
                    style = AppText.body,
                )
                Spacer(Modifier.height(32.dp))

                TvTextField(
                    value = name,
                    onValueChange = { name = it },
                    hint = l10n.name,
                    autofocus = true,
                    imeAction = ImeAction.Next,
                    testTag = "tv_signup_name_input",
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    value = email,
                    onValueChange = { email = it },
                    hint = l10n.email,
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                    testTag = "tv_signup_email_input",
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    value = password,
                    onValueChange = { password = it },
                    hint = l10n.password8Characters,
                    obscureText = true,
                    imeAction = ImeAction.Done,
                    onSubmitted = { submit() },
                    testTag = "tv_signup_password_input",
                )
                Spacer(Modifier.height(24.dp))

                val errMsg = localizeAuthError(l10n, state.error)
                if (!errMsg.isNullOrEmpty()) {
                    Text(text = errMsg, style = AppText.caption.copy(color = AppColors.accent))
                    Spacer(Modifier.height(10.dp))
                }
                if (state.busy) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.4.dp,
                            color = AppColors.accent,
                        )
                    }
                } else {
                    TvFocusable(
                        variant = TvFocusVariant.ROW,
                        semanticLabel = l10n.signUp,
                        onTap = ::submit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_signup_submit_button"),
                    ) { _ ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = l10n.signUp,
                                style = AppText.button.copy(color = Color.Black),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                TvFocusable(
                    variant = TvFocusVariant.PILL,
                    semanticLabel = l10n.logIn,
                    onTap = onNavigateLogin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_signup_login_button"),
                ) { _ ->
                    Text(
                        text = buildAnnotatedString {
                            append("Already have an account?  ")
                            withStyle(SpanStyle(color = AppColors.accent, fontWeight = FontWeight.Bold)) {
                                append(l10n.logIn)
                            }
                        },
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TvPushedScaffold(
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(
        containerColor = AppColors.bg,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TvBackHeader(onBack = onBack)
            Box(modifier = Modifier.weight(1f)) {
                content()
            }
        }
    }
}
