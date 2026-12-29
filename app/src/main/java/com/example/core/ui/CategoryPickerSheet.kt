/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/category_picker_sheet.dart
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.playback.CategoryStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * Modal bottom sheet to file [item] into one or more user-defined library
 * categories. If no categories exist yet, opens the "New category" dialog first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val store = remember { sl.getOrNull<CategoryStore>() }
    if (store == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    var revision by remember { mutableIntStateOf(0) }
    val categories = remember(revision) { store.all() }
    var showCreateDialog by remember { mutableStateOf(categories.isEmpty()) }
    var awaitingInitialCreate by remember { mutableStateOf(categories.isEmpty()) }

    if (showCreateDialog) {
        NewCategoryDialog(
            onCancel = {
                showCreateDialog = false
                if (awaitingInitialCreate) onDismiss()
            },
            onCreate = { rawName ->
                val made = store.create(rawName)
                showCreateDialog = false
                if (made != null) {
                    if (!awaitingInitialCreate) {
                        store.setMembership(item, made.id, true)
                    }
                    awaitingInitialCreate = false
                    revision++
                } else if (awaitingInitialCreate) {
                    onDismiss()
                }
            },
        )
    }

    if (!awaitingInitialCreate) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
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
                    text = "Categories",
                    style = AppText.title,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    items(categories, key = { it.id }) { cat ->
                        val checked = remember(revision, cat.id) { store.isIn(item, cat.id) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    store.setMembership(item, cat.id, !checked)
                                    revision++
                                }
                                .padding(horizontal = 20.dp, vertical = 6.dp)
                                .testTag("category_row_${cat.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { v ->
                                    store.setMembership(item, cat.id, v)
                                    revision++
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = AppColors.accent,
                                    checkmarkColor = Color.White,
                                ),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = cat.name,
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
                        .clickable { showCreateDialog = true }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("category_new_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = AppColors.accent,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "New category",
                        style = AppText.body.copy(color = AppColors.accent),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun NewCategoryDialog(
    onCancel: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = AppColors.surface,
        title = { Text(text = "New category", style = AppText.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text("Persona, Gym, …") },
                textStyle = AppText.body.copy(color = AppColors.textPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onCreate(text) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("new_category_input"),
            )
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(text) },
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                modifier = Modifier.testTag("new_category_confirm"),
            ) {
                Text("Create", color = Color.White)
            }
        },
    )
}
