/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/how_it_works.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SettingsAppBar

@Composable
fun HowItWorksView(
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 24.dp),
    ) {
        Text(
            text = l10n.howToUseTheApp,
            style = AppText.title.copy(fontSize = 20.sp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = l10n.aFewTapsToAnything,
            style = AppText.caption.copy(color = AppColors.textTertiary),
        )
        Spacer(Modifier.height(18.dp))
        HowTip(icon = Icons.Rounded.Search, title = l10n.findSomething, body = l10n.scrollRowsOrSearch)
        HowTip(icon = Icons.Outlined.PlayCircle, title = l10n.watchIt, body = l10n.openTitleAndPlay)
        HowTip(icon = Icons.Rounded.SwapHoriz, title = l10n.ifItWontLoad, body = l10n.switchSourceAtTop)
        HowTip(icon = Icons.Outlined.Download, title = l10n.saveForOffline, body = l10n.tapDownloadForOffline)
        Spacer(Modifier.height(24.dp))
        Text(
            text = l10n.commonQuestions,
            style = AppText.body.copy(fontWeight = FontWeight.Bold),
        )
        Spacer(Modifier.height(8.dp))
        HowFaq(q = l10n.faqSourceNotWorkingQ, a = l10n.faqSourceNotWorkingA)
        HowFaq(q = l10n.faqSubOrDubQ, a = l10n.faqSubOrDubA)
        HowFaq(q = l10n.faqDownloadsQ, a = l10n.faqDownloadsA)
    }
}

@Composable
private fun HowTip(
    icon: ImageVector,
    title: String,
    body: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.body.copy(fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = body,
                style = AppText.caption.copy(color = AppColors.textSecondary, lineHeight = 18.sp),
            )
        }
    }
}

@Composable
private fun HowFaq(q: String, a: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
    ) {
        Text(
            text = q,
            style = AppText.body.copy(fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = a,
            style = AppText.caption.copy(color = AppColors.textSecondary, lineHeight = 18.sp),
        )
    }
}

@Composable
fun HowItWorksScreen(
    onBack: () -> Unit,
    onReplayOnboarding: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    Scaffold(
        containerColor = AppColors.bg,
        topBar = {
            SettingsAppBar(title = l10n.howItWorks, onBack = onBack)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                HowItWorksView()
            }
            OutlinedButton(
                onClick = onReplayOnboarding,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("replay_onboarding_button"),
            ) {
                Icon(imageVector = Icons.Rounded.Replay, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Replay onboarding")
            }
        }
    }
}
