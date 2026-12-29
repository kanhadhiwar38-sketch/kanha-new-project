/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/onboarding_screen_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.AppConfig
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreenTv(
    onDone: () -> Unit,
    onOpenSources: () -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()

    fun addSourcesNow() {
        scope.launch {
            markOnboarded()
            onDone()
            onOpenSources()
        }
    }

    fun later() {
        scope.launch {
            markOnboarded()
            onDone()
        }
    }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.width(560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(2f))
                Text(
                    text = l10n.welcomeToApp(AppConfig.APP_NAME),
                    style = AppText.title,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = l10n.onboardingTvSubtitle(AppConfig.APP_NAME),
                    style = AppText.body.copy(color = AppColors.textSecondary),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(26.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    TvBullet(Icons.Outlined.Explore, l10n.openProviders)
                    TvBullet(Icons.Outlined.Category, l10n.onboardingPickEcosystem)
                    TvBullet(Icons.Rounded.Link, l10n.onboardingAddRepository)
                    TvBullet(Icons.Outlined.Download, l10n.onboardingBrowseAndInstall)
                }
                Spacer(Modifier.weight(3f))

                TvFocusable(
                    autofocus = true,
                    variant = TvFocusVariant.ROW,
                    semanticLabel = l10n.addSourcesNow,
                    onTap = ::addSourcesNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_onb_add_sources_button"),
                ) { _ ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = l10n.addSourcesNow,
                            style = AppText.button.copy(color = Color.White),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                TvFocusable(
                    autofocus = false,
                    variant = TvFocusVariant.PILL,
                    semanticLabel = l10n.illDoItLater,
                    onTap = ::later,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_onb_later_button"),
                ) { _ ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = l10n.illDoItLater,
                            style = AppText.caption.copy(color = AppColors.textTertiary),
                        )
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun TvBullet(icon: ImageVector, label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AppColors.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = AppText.body.copy(color = AppColors.textPrimary),
        )
    }
}
