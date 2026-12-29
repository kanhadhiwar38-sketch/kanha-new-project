/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/anilist_custom_lists_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.core.anilist.AniListService
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import kotlinx.coroutines.launch

/**
 * Dialog to create a new custom list on the user's AniList account.
 */
@Composable
fun CreateAniListListDialog(
    service: AniListService,
    kind: MediaKind,
    onDismiss: () -> Unit,
    onCreated: (List<String>) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || busy) return
        busy = true
        scope.launch {
            val next = service.createCustomList(trimmed, kind = kind)
            busy = false
            if (next == null) {
                GlobalMessenger.showGlobalSnack("Couldn't create the list on AniList")
            } else {
                onCreated(next)
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = AppColors.surface,
        title = { Text("New AniList list", style = AppText.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                enabled = !busy,
                singleLine = true,
                placeholder = { Text("Rewatching, Favourites, …") },
                textStyle = AppText.body.copy(color = AppColors.textPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("anilist_new_list_input"),
            )
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && text.trim().isNotEmpty(),
                onClick = ::submit,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                modifier = Modifier.testTag("anilist_new_list_confirm"),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text("Create", color = Color.White)
                }
            }
        },
    )
}

/**
 * Bottom sheet to toggle which AniList custom lists [item] belongs to.
 * Defers the write until the sheet closes so multiple checkboxes commit in one mutation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AniListCustomListsSheet(
    service: AniListService,
    item: MediaItem,
    current: List<String>,
    onDismiss: () -> Unit,
) {
    val kind = remember(item.type) {
        if (item.type == ProviderType.MANGA || item.type == ProviderType.NOVEL) {
            MediaKind.MANGA
        } else {
            MediaKind.ANIME
        }
    }
    var loading by remember { mutableStateOf(true) }
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    var selected by remember(current) { mutableStateOf(current.toSet()) }
    val before = remember(current) { current.toSet() }
    var showCreate by remember { mutableStateOf(false) }
    var creatingInitial by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(service, kind) {
        val loaded = service.customListNames(kind = kind)
        loading = false
        if (loaded.isEmpty()) {
            creatingInitial = true
            showCreate = true
        } else {
            names = loaded
        }
    }

    fun closeAndCommit() {
        val finalSet = selected
        onDismiss()
        if (finalSet.size == before.size && finalSet.containsAll(before)) return
        scope.launch {
            val ok = service.setCustomLists(
                malId = item.malId,
                title = item.title,
                names = finalSet.toList(),
                kind = kind,
            )
            GlobalMessenger.showGlobalSnack(
                if (ok) "Saved to AniList" else "Couldn't save to AniList",
            )
        }
    }

    if (showCreate) {
        CreateAniListListDialog(
            service = service,
            kind = kind,
            onDismiss = {
                showCreate = false
                if (creatingInitial) onDismiss()
            },
            onCreated = { made ->
                val fresh = made.filter { it !in names }
                names = made
                selected = selected + fresh
                showCreate = false
                creatingInitial = false
            },
        )
    }

    if (!creatingInitial) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = ::closeAndCommit,
            sheetState = sheetState,
            containerColor = AppColors.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Text(
                    text = "AniList custom lists",
                    style = AppText.title,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 2.dp),
                )
                Text(
                    text = "Saved to your AniList account",
                    style = AppText.caption,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
                )

                if (loading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.accent,
                            strokeWidth = 2.4.dp,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(names, key = { it }) { listName ->
                            val isChecked = listName in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        selected = if (isChecked) selected - listName else selected + listName
                                    }
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + listName else selected - listName
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AppColors.accent,
                                        checkmarkColor = Color.White,
                                    ),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = listName,
                                    style = AppText.body.copy(color = AppColors.textPrimary),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { showCreate = true }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("anilist_new_list_button"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = AppColors.accent,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "New list",
                                style = AppText.body.copy(color = AppColors.accent),
                            )
                            Text(
                                text = "Creates it on AniList",
                                style = AppText.caption,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
