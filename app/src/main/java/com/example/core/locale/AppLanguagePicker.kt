/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/locale/app_language_picker.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.locale

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import java.util.Locale

private fun deviceLocaleOf(context: Context): Locale {
    val config: Configuration = context.resources.configuration
    return config.locales.get(0) ?: Locale.getDefault()
}

/** Trailing label for the App language settings row. */
fun appLanguageValueLabel(context: Context): String {
    val device = deviceLocaleOf(context)
    return if (LocaleController.followsSystem) {
        context.getString(
            R.string.app_language_system_subtitle,
            LocaleController.nativeNameForDevice(device),
        )
    } else {
        val tag = LocaleController.tag
        LocaleController.nativeNameFor(tag) ?: tag
    }
}

/**
 * Phone: Material 3 bottom sheet with System (auto) + fixed locale list.
 *
 * Exact visual port of `pickAppLanguagePhone` from
 * `lib/core/locale/app_language_picker.dart`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLanguagePhoneSheet(
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit,
) {
    val context = LocalContext.current
    val current = LocaleController.tag
    val systemSubtitle = stringResource(
        R.string.app_language_system_subtitle,
        LocaleController.nativeNameForDevice(deviceLocaleOf(context)),
    )
    val options = remember { LocaleController.options }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.textTertiary.copy(alpha = 0.5f)),
            )
        },
        modifier = Modifier.testTag("app_language_phone_sheet"),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxSheetHeight = maxHeight * 0.75f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .navigationBarsPadding(),
            ) {
                Text(
                    text = stringResource(R.string.app_language),
                    style = AppText.headline,
                    color = AppColors.textPrimary,
                    modifier = Modifier.padding(
                        start = 20.dp,
                        top = 4.dp,
                        end = 20.dp,
                        bottom = 4.dp,
                    ),
                )
                HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)

                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    item(key = LocaleController.SYSTEM_TAG) {
                        val isSelected = current == LocaleController.SYSTEM_TAG
                        val systemLabel = stringResource(R.string.app_language_system)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable {
                                    if (!isSelected) onPicked(LocaleController.SYSTEM_TAG)
                                    onDismiss()
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                .testTag("app_language_option_system"),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = systemLabel,
                                    style = AppText.body,
                                    color = AppColors.textPrimary,
                                )
                                Text(
                                    text = systemSubtitle,
                                    style = AppText.caption,
                                    color = AppColors.textTertiary,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = systemLabel,
                                    tint = AppColors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    items(items = options, key = { it.first }) { (tag, name) ->
                        val isSelected = tag == current
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    if (!isSelected) onPicked(tag)
                                    onDismiss()
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                .testTag("app_language_option_$tag"),
                        ) {
                            Text(
                                text = name,
                                style = AppText.body,
                                color = AppColors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = name,
                                    tint = AppColors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/**
 * TV: D-pad dialog with the same options as [AppLanguagePhoneSheet].
 *
 * Exact visual port of `pickAppLanguageTv` from
 * `lib/core/locale/app_language_picker.dart`.
 */
@Composable
fun AppLanguageTvDialog(
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit,
) {
    val context = LocalContext.current
    val current = LocaleController.tag
    val systemLabel = stringResource(R.string.app_language_system)
    val systemSubtitle = stringResource(
        R.string.app_language_system_subtitle,
        LocaleController.nativeNameForDevice(deviceLocaleOf(context)),
    )
    val options = remember(systemLabel) {
        buildList {
            add(LocaleController.SYSTEM_TAG to systemLabel)
            addAll(LocaleController.options)
        }
    }
    val initialFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { initialFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 80.dp, vertical = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxDialogHeight = maxHeight
            val headerExtent = 80.dp
            Surface(
                color = AppColors.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .widthIn(max = 400.dp)
                    .heightIn(max = maxDialogHeight)
                    .testTag("app_language_tv_dialog"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.app_language),
                        style = AppText.title,
                        color = AppColors.textPrimary,
                        modifier = Modifier.padding(
                            start = 24.dp,
                            top = 20.dp,
                            end = 24.dp,
                            bottom = 12.dp,
                        ),
                    )
                    HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = (maxDialogHeight - headerExtent).coerceAtLeast(120.dp)),
                    ) {
                        items(items = options, key = { it.first }) { (tag, label) ->
                            val isSelected = tag == current
                            val focusMod = if (isSelected) {
                                Modifier.focusRequester(initialFocusRequester)
                            } else {
                                Modifier
                            }
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .then(focusMod)
                                    .focusable()
                                    .semantics { contentDescription = label }
                                    .clickable {
                                        if (!isSelected) onPicked(tag)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 24.dp, vertical = 14.dp)
                                    .testTag("app_language_tv_option_$tag"),
                            ) {
                                if (tag == LocaleController.SYSTEM_TAG) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = systemLabel,
                                            style = AppText.headline,
                                            color = AppColors.textPrimary,
                                        )
                                        Text(
                                            text = systemSubtitle,
                                            style = AppText.caption,
                                            color = AppColors.textTertiary,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = label,
                                        style = AppText.headline,
                                        color = AppColors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = label,
                                        tint = AppColors.accent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
