/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/app_dialog.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.core.locale.appStrings
import com.example.core.tv.TvAlertAction
import com.example.core.tv.TvAlertDialog

/**
 * App-wide OK / yes-no / custom-action popups wrapping [TvAlertDialog] so
 * both phone and 10-foot D-pad TV share one consistent dialog chrome.
 */
object AppDialog {
    @Composable
    fun Show(
        title: String,
        actions: List<TvAlertAction>,
        onDismissRequest: () -> Unit,
        barrierDismissible: Boolean = true,
        body: @Composable () -> Unit,
    ) {
        TvAlertDialog(
            title = title,
            actions = actions,
            onDismissRequest = onDismissRequest,
            barrierDismissible = barrierDismissible,
            body = body,
        )
    }

    @Composable
    fun Alert(
        title: String,
        onDismiss: () -> Unit,
        message: String? = null,
        okLabel: String? = null,
        barrierDismissible: Boolean = true,
        body: (@Composable () -> Unit)? = null,
    ) {
        val label = okLabel ?: appStrings().ok
        TvAlertDialog(
            title = title,
            actions = listOf(
                TvAlertAction(
                    label = label,
                    primary = true,
                    autofocus = true,
                    onTap = onDismiss,
                ),
            ),
            onDismissRequest = onDismiss,
            barrierDismissible = barrierDismissible,
        ) {
            if (body != null) {
                body()
            } else if (message != null) {
                Text(text = message)
            }
        }
    }

    @Composable
    fun Confirm(
        title: String,
        message: String,
        onCancel: () -> Unit,
        onConfirm: () -> Unit,
        confirmLabel: String? = null,
        cancelLabel: String? = null,
        destructive: Boolean = false,
        barrierDismissible: Boolean = true,
    ) {
        val strings = appStrings()
        TvAlertDialog(
            title = title,
            actions = listOf(
                TvAlertAction(
                    label = cancelLabel ?: strings.cancel,
                    autofocus = destructive,
                    onTap = onCancel,
                ),
                TvAlertAction(
                    label = confirmLabel ?: strings.ok,
                    primary = true,
                    autofocus = !destructive,
                    onTap = onConfirm,
                ),
            ),
            onDismissRequest = onCancel,
            barrierDismissible = barrierDismissible,
        ) {
            Text(text = message)
        }
    }
}
