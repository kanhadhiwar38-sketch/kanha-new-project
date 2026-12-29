/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/notify/subscriptions_screen_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.notify

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.models.MediaItem
import com.example.core.notify.SubscriptionStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

@Composable
private fun Modifier.tvFocusRing(): Modifier {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val ring = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent
    return this
        .onFocusChanged { focused = it.hasFocus }
        .border(2.dp, ring, shape)
        .clip(shape)
}

@Composable
fun SubscriptionsScreenTv(
    subscriptionStore: SubscriptionStore,
    isSourceInstalled: (String) -> Boolean,
    onOpenDetail: (MediaItem) -> Unit,
    onBack: () -> Unit,
) {
    // Re-read on entry, so an unsubscribe done from the detail is reflected.
    var subs by remember { mutableStateOf(subscriptionStore.all()) }
    LaunchedEffect(subscriptionStore) {
        subs = subscriptionStore.all()
        subscriptionStore.changes.collect { subs = subscriptionStore.all() }
    }

    val firstRow = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    LaunchedEffect(subs.isEmpty()) {
        withFrameNanos { }
        runCatching { if (subs.isEmpty()) back.requestFocus() else firstRow.requestFocus() }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(16.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.focusRequester(back).tvFocusRing(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.notifications),
                    style = AppText.title.copy(color = AppColors.textPrimary),
                )
            }

            if (subs.isEmpty()) {
                NotifyEmptyState(stringResource(R.string.tv_notifications_empty))
            } else {
                LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    itemsIndexed(subs, key = { _, s -> s.key }) { i, s ->
                        if (i > 0) HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
                        SubscriptionRow(
                            s = s,
                            missing = !isSourceInstalled(s.sourceId),
                            modifier = Modifier
                                .then(if (i == 0) Modifier.focusRequester(firstRow) else Modifier)
                                .tvFocusRing()
                                .semantics { contentDescription = s.title }
                                .clickable { onOpenDetail(s.toDetailItem()) },
                        )
                    }
                }
            }
        }
    }
}
