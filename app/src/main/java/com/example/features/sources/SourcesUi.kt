/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/sources/sources_ui.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.sources

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.AppStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.AppDialog
import com.example.core.ui.SourceIconTile

/** Ecosystem display name (Dart hub row titles). */
internal fun ecosystemTitle(ecosystem: SourceEcosystem, l10n: AppStrings): String =
    when (ecosystem) {
        SourceEcosystem.MANGAYOMI -> "Mangayomi"
        SourceEcosystem.ZANGETSU -> l10n.zangetsu
        SourceEcosystem.NUVIO -> l10n.nuvioPluginsTitle
        SourceEcosystem.STREMIO -> "Stremio"
        SourceEcosystem.CLOUDSTREAM -> l10n.cloudStream
        SourceEcosystem.ANIYOMI -> l10n.aniyomi
        SourceEcosystem.MIHON -> l10n.mihon
        SourceEcosystem.LNREADER -> l10n.lnreader
    }

/** Ecosystem icon (Dart hub `_EcoRow` icons). */
internal fun ecosystemIcon(ecosystem: SourceEcosystem): ImageVector = when (ecosystem) {
    SourceEcosystem.MANGAYOMI -> Icons.Outlined.Extension
    SourceEcosystem.ZANGETSU -> Icons.Outlined.Source
    SourceEcosystem.NUVIO -> Icons.Outlined.Extension
    SourceEcosystem.STREMIO -> Icons.Outlined.Movie
    SourceEcosystem.CLOUDSTREAM -> Icons.Outlined.Extension
    SourceEcosystem.ANIYOMI -> Icons.Outlined.Movie
    SourceEcosystem.MIHON -> Icons.Outlined.MenuBook
    SourceEcosystem.LNREADER -> Icons.Outlined.AutoStories
}

/**
 * Shared search box (`lib/features/sources/sources_search_field.dart`).
 * Phone styling; TV focus/IME handling lives in the shell's TV picker, this
 * screen stays usable with D-pad focus on the field itself.
 */
@Composable
internal fun SourcesSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(
                text = hint,
                style = AppText.body.copy(color = AppColors.textSecondary),
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        textStyle = AppText.body.copy(color = AppColors.textPrimary),
        shape = RoundedCornerShape(28.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = AppColors.surface2,
            unfocusedContainerColor = AppColors.surface2,
            focusedBorderColor = AppColors.accent,
            unfocusedBorderColor = Color.Transparent,
            cursorColor = AppColors.accent,
        ),
    )
}

/** `lib/features/sources/locked_sources_banner.dart`. */
@Composable
internal fun LockedSourcesBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.surface2)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = AppColors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = message,
            style = AppText.caption.copy(color = AppColors.textSecondary),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = AppColors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** All-caps section label with a count (Dart `_SectionLabel` / group header). */
@Composable
internal fun SourcesSectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 4.dp, top = 4.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = title.uppercase(),
            style = AppText.overline.copy(color = AppColors.textTertiary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$count",
            style = AppText.overline.copy(color = AppColors.textTertiary),
        )
    }
}

/** Small accent pill (Dart ACTIVE tag / update badge). */
@Composable
internal fun SourceBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.accent.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = AppText.overline.copy(
                color = AppColors.accent,
                fontWeight = FontWeight.W700,
                fontSize = 10.sp,
                letterSpacing = 0.4.sp,
            ),
            maxLines = 1,
        )
    }
}

/**
 * One installed-source row (Dart `SourceRow` / `_AniSourceRow`): tap makes it
 * the active source, long-press pins it to the top of the picker, the switch
 * enables/disables where the ecosystem supports it, and an update button
 * appears when a newer version is known.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InstalledSourceRowUi(
    row: InstalledSourceRow,
    active: Boolean,
    pinned: Boolean,
    busy: Boolean,
    locked: Boolean,
    l10n: AppStrings,
    onActivate: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onUpdate: (() -> Unit)?,
    onUninstall: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val nameColor = if (active) AppColors.accent else AppColors.textPrimary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onActivate, onLongClick = onTogglePin)
            .padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceIconTile(name = row.name, icon = row.iconUrl, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    style = AppText.headline.copy(
                        fontSize = 15.sp,
                        color = nameColor,
                        fontWeight = if (active) FontWeight.W600 else null,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Spacer(Modifier.width(8.dp))
                    SourceBadge("ACTIVE")
                }
                if (pinned) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = l10n.pinned,
                        tint = AppColors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = row.subtitle,
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (busy) {
            CircularProgressIndicator(
                color = AppColors.accent,
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
        } else if (row.hasUpdate && onUpdate != null) {
            Button(
                onClick = onUpdate,
                enabled = !locked,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = row.updateVersion?.takeIf { it.isNotEmpty() }
                        ?.let { "${l10n.update} $it" } ?: l10n.update,
                    style = AppText.button,
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onTogglePin) {
            Icon(
                imageVector = if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (pinned) l10n.unpinHomeRow else l10n.pinAsHomeRow,
                tint = if (pinned) AppColors.accent else AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        if (row.enabled != null) {
            Switch(
                checked = row.enabled,
                onCheckedChange = onToggleEnabled,
                enabled = !locked && !busy,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppColors.accent,
                    uncheckedThumbColor = AppColors.textSecondary,
                    uncheckedTrackColor = AppColors.surface2,
                    uncheckedBorderColor = AppColors.hairline,
                ),
            )
        }
        if (onUninstall != null) {
            IconButton(onClick = onUninstall, enabled = !locked && !busy) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = l10n.uninstall,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Divider inside a grouped card (Dart hairline divider). */
@Composable
internal fun SourceRowDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = AppColors.hairline)
}

/** Grouped card container for a section's rows. */
@Composable
internal fun SourcesCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.surface),
    ) {
        content()
    }
}

/**
 * Add-repo dialog (Dart `AniyomiAddRepoDialog` shape, shared by every
 * ecosystem): URL field, optional custom name for Zangetsu repos, hint text.
 */
@Composable
internal fun AddRepoDialog(
    title: String,
    urlLabel: String,
    urlHint: String,
    helperText: String,
    showCustomName: Boolean,
    customNameLabel: String,
    customNameHint: String,
    l10n: AppStrings,
    onDismiss: () -> Unit,
    onSubmit: (url: String, customName: String?) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }
    AppDialog.Show(
        title = title,
        actions = listOf(
            com.example.core.tv.TvAlertAction(
                label = l10n.cancel,
                onTap = onDismiss,
            ),
            com.example.core.tv.TvAlertAction(
                label = l10n.add,
                primary = true,
                autofocus = true,
                onTap = {
                    val trimmed = url.trim()
                    if (trimmed.isNotEmpty()) {
                        onSubmit(trimmed, customName.trim().takeIf { it.isNotEmpty() })
                    }
                },
            ),
        ),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                label = { Text(urlLabel) },
                placeholder = { Text(urlHint) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                textStyle = AppText.body.copy(color = AppColors.textPrimary),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppColors.accent,
                    cursorColor = AppColors.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (showCustomName) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    singleLine = true,
                    label = { Text(customNameLabel) },
                    placeholder = { Text(customNameHint) },
                    textStyle = AppText.body.copy(color = AppColors.textPrimary),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.accent,
                        cursorColor = AppColors.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(text = helperText, style = AppText.caption)
        }
    }
}

/** Confirm dialog for destructive actions (Dart `AppDialog.confirm`). */
@Composable
internal fun ConfirmSourceDialog(
    title: String,
    message: String,
    confirmLabel: String,
    l10n: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialog.Confirm(
        title = title,
        message = message,
        onCancel = onDismiss,
        onConfirm = onConfirm,
        confirmLabel = confirmLabel,
        cancelLabel = l10n.cancel,
        destructive = true,
    )
}

/** Inline error banner with retry (loading/empty/error states). */
@Composable
internal fun SourcesErrorBanner(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.accent.copy(alpha = 0.12f))
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = AppText.caption.copy(color = AppColors.textPrimary),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(text = retryLabel, style = AppText.button.copy(color = AppColors.accent))
        }
    }
}

/** Check mark shown on already-installed repo entries. */
@Composable
internal fun InstalledCheckBadge(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = AppText.caption.copy(
                color = AppColors.accent,
                fontWeight = FontWeight.W600,
            ),
        )
    }
}
