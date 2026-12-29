/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/arrange_tabs_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.locale.appStrings
import com.example.core.models.WatchStatus
import com.example.core.models.shortLabelFor
import com.example.core.playback.ListCategory
import com.example.core.profiles.kDefaultProfileId
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassClusterAction
import com.example.core.ui.FloatingGlassHeaderBar

/**
 * Lets the user put My List's tabs (All, Watching, Completed...) in their own order.
 */
@Composable
fun ArrangeTabsScreen(
    reading: Boolean,
    categories: List<ListCategory>,
    onDone: (saved: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    profileId: String = kDefaultProfileId,
) {
    BackHandler { onBack() }

    val l10n = appStrings()
    val catMap = remember(categories) {
        categories.associate { "cat:${it.id}" to it.name }
    }
    val ids = remember(categories, profileId) {
        val ordered = orderLibraryTabs(
            defaultLibraryTabIds + catMap.keys,
            { it },
            profileId = profileId,
        )
        mutableStateListOf<String>().apply { addAll(ordered) }
    }

    fun labelFor(id: String): String {
        if (id == "all") return l10n.all
        catMap[id]?.let { return it }
        val status = WatchStatus.entries.firstOrNull { "status:${it.key}" == id }
        return if (status != null) shortLabelFor(status, reading = reading) else id
    }

    fun move(from: Int, to: Int) {
        if (to < 0 || to >= ids.size) return
        val item = ids.removeAt(from)
        ids.add(to, item)
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.bg,
        contentWindowInsets = WindowInsets(0.dp),
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = statusTop + 64.dp,
                    bottom = navBottom + 24.dp,
                ),
            ) {
                itemsIndexed(
                    items = ids,
                    key = { _, id -> id },
                ) { i, id ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = "Reorder handle",
                            tint = AppColors.textSecondary,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = labelFor(id),
                            style = AppText.body.copy(color = AppColors.textPrimary),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { move(i, i - 1) },
                            enabled = i > 0,
                            modifier = Modifier.testTag("arrange_tab_up_$id"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Move up",
                                tint = if (i > 0) AppColors.textPrimary else AppColors.textTertiary,
                            )
                        }
                        IconButton(
                            onClick = { move(i, i + 1) },
                            enabled = i < ids.size - 1,
                            modifier = Modifier.testTag("arrange_tab_down_$id"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Move down",
                                tint = if (i < ids.size - 1) AppColors.textPrimary else AppColors.textTertiary,
                            )
                        }
                    }
                }
            }

            FloatingGlassHeaderBar(
                title = "Arrange tabs",
                showBack = true,
                onBack = onBack,
                actions = {
                    FloatingGlassClusterAction(
                        icon = Icons.Rounded.Check,
                        contentDescription = l10n.done,
                        testTagName = "arrange_tabs_done_button",
                        onClick = {
                            LibraryTabPrefs.save(ids.toList(), profileId = profileId)
                            onDone(true)
                        },
                    )
                },
            )
        }
    }
}
