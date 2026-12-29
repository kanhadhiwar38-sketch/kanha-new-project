/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/announce/announcement_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.announce

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.announce.Announcement
import com.example.core.announce.AnnouncementService
import com.example.core.announce.AnnouncementStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/**
 * Call once from the home screen. Shows the newest fresh announcement, then
 * marks every fresh one as seen (they stay in Notifications history).
 */
@Composable
fun MaybeShowAnnouncement(
    service: AnnouncementService,
    store: AnnouncementStore,
    isTv: Boolean,
) {
    var fresh by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    LaunchedEffect(service) {
        fresh = try {
            service.check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    fresh.firstOrNull()?.let { first ->
        AnnouncementSheet(
            a = first,
            isTv = isTv,
            onDismiss = {
                fresh.forEach { store.markSeen(it.id) }
                fresh = emptyList()
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementSheet(a: Announcement, isTv: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gotIt = remember { FocusRequester() }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    val accent = MaterialTheme.colorScheme.primary
    val (icon, tint) = when (a.type) {
        "warning" -> Icons.Rounded.WarningAmber to Color(0xFFF2B01E)
        "update" -> Icons.Rounded.SystemUpdate to accent
        else -> Icons.Rounded.Campaign to accent
    }

    fun close() {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 20.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 18.dp)
                    .size(40.dp, 4.dp)
                    .background(AppColors.hairline, RoundedCornerShape(2.dp)),
            )
            // Header + body scroll together; the buttons stay pinned below.
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row {
                    Box(
                        Modifier
                            .background(tint.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                            .padding(9.dp),
                    ) {
                        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            a.title,
                            style = AppText.headline.copy(
                                color = AppColors.textPrimary,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        val date = a.date
                        if (!date.isNullOrEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(date, style = AppText.caption)
                        }
                    }
                }
                if (!a.imageUrl.isNullOrEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    AsyncImage(
                        model = a.imageUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.FillWidth,
                    )
                }
                if (a.body.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        a.body,
                        style = AppText.body.copy(
                            color = AppColors.textSecondary,
                            lineHeight = AppText.body.fontSize * 1.4f,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                val label = a.actionLabel
                val url = a.actionUrl
                if (label != null && url != null) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            close()
                        },
                        modifier = Modifier.tvButtonRing(isTv),
                        border = BorderStroke(1.dp, AppColors.hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = AppColors.textPrimary,
                        ),
                    ) { Text(label) }
                }
                Button(
                    onClick = { close() },
                    modifier = Modifier.focusRequester(gotIt).tvButtonRing(isTv),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = Color.White,
                    ),
                ) { Text(stringResource(R.string.got_it)) }
            }
        }
        // Inside the sheet's own window, so the D-pad stays within it.
        if (isTv) {
            LaunchedEffect(a.id) {
                withFrameNanos { }
                runCatching { gotIt.requestFocus() }
            }
        }
    }
}

@Composable
private fun Modifier.tvButtonRing(isTv: Boolean): Modifier {
    if (!isTv) return this
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .border(
            2.dp,
            if (focused) Color.White else Color.Transparent,
            RoundedCornerShape(50),
        )
}
