/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/boot_error_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.hive.deleteBoxFromDisk
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.AppDialog
import com.example.core.ui.GlobalMessenger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BootErrorScreen(
    details: String,
    onRetry: (() -> Unit)? = null,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    val scope = rememberCoroutineScope()

    var showDetails by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var resetDoneAlert by remember { mutableStateOf(false) }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = AppColors.accent,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(18.dp))
                Text(text = l10n.bootErrorTitle, style = AppText.headline)
                Spacer(Modifier.height(10.dp))
                Text(text = l10n.bootErrorBody, style = AppText.body)
                Spacer(Modifier.height(24.dp))

                if (onRetry != null) {
                    BootFocusButton(
                        isTv = isTv,
                        enabled = !resetting,
                        autofocus = true,
                        onTap = onRetry,
                    ) {
                        Button(
                            onClick = onRetry,
                            enabled = !resetting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.accent,
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("boot_error_retry_button"),
                        ) {
                            Text(l10n.tryAgain)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                BootFocusButton(
                    isTv = isTv,
                    enabled = !resetting,
                    autofocus = onRetry == null,
                    onTap = { confirmReset = true },
                ) {
                    OutlinedButton(
                        onClick = { confirmReset = true },
                        enabled = !resetting,
                        border = BorderStroke(1.dp, AppColors.hairline),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("boot_error_reset_button"),
                    ) {
                        if (resetting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(l10n.resetAppData)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                BootFocusButton(
                    isTv = isTv,
                    enabled = true,
                    autofocus = false,
                    onTap = { showDetails = !showDetails },
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { showDetails = !showDetails }
                            .padding(vertical = 8.dp)
                            .testTag("boot_error_details_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (showDetails) l10n.hideDetails else l10n.showDetails,
                            style = AppText.caption.copy(color = AppColors.textTertiary),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = AppColors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (showDetails) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.surface)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = details,
                            style = AppText.caption.copy(
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                color = AppColors.textSecondary,
                            ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    BootFocusButton(
                        isTv = isTv,
                        enabled = true,
                        autofocus = false,
                        onTap = {
                            clipboard.setText(AnnotatedString(details))
                            GlobalMessenger.showGlobalSnack(l10n.detailsCopied)
                        },
                    ) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(details))
                                GlobalMessenger.showGlobalSnack(l10n.detailsCopied)
                            },
                            modifier = Modifier.testTag("boot_error_copy_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(l10n.copyDetails)
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AppDialog.Confirm(
            title = l10n.resetAppDataTitle,
            message = l10n.resetAppDataBody,
            confirmLabel = l10n.reset,
            destructive = true,
            onCancel = { confirmReset = false },
            onConfirm = {
                confirmReset = false
                resetting = true
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            context.filesDir.resolve("hive").deleteRecursively()
                            deleteBoxFromDisk("app_prefs")
                        }
                    }
                    resetting = false
                    resetDoneAlert = true
                }
            },
        )
    }

    if (resetDoneAlert) {
        AppDialog.Alert(
            title = l10n.done,
            message = l10n.resetAppDataDone,
            onDismiss = { resetDoneAlert = false },
        )
    }
}

@Composable
private fun BootFocusButton(
    isTv: Boolean,
    enabled: Boolean,
    autofocus: Boolean,
    onTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (isTv && enabled) {
        TvFocusable(
            autofocus = autofocus,
            variant = TvFocusVariant.ROW,
            onTap = onTap,
            modifier = Modifier.fillMaxWidth(),
        ) { _ ->
            content()
        }
    } else {
        content()
    }
}
