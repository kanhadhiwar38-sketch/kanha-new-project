/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/onboarding_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.example.core.AppConfig
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SplashStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ONBOARDED_KEY = "onboarded"

fun isOnboarded(): Boolean = runCatching {
    if (!isBoxOpen(SplashStyle.BOX_NAME)) return false
    openBoxSafelyBlocking(SplashStyle.BOX_NAME).get(ONBOARDED_KEY) as? Boolean ?: false
}.getOrDefault(false)

suspend fun markOnboarded() {
    runCatching {
        openBoxSafely(SplashStyle.BOX_NAME).put(ONBOARDED_KEY, true)
    }
}

@Composable
fun SplashScreen(
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    val bankai = remember { SplashStyle.selectedId == "bankai" }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
        )
    }

    Scaffold(
        containerColor = AppColors.bg,
        modifier = modifier,
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            val t = progress.value
            if (bankai) {
                BankaiSplash(
                    progress = t,
                    size = min(maxWidth * 0.62f, 320.dp),
                )
            } else {
                val glow = ((t / 0.55f).coerceIn(0f, 1f))
                val fade = (((t - 0.12f) / 0.38f).coerceIn(0f, 1f))
                val reveal = (((t - 0.12f) / 0.88f).coerceIn(0f, 1f))
                Box(
                    modifier = Modifier
                        .size(460.dp)
                        .alpha(glow)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    AppColors.accent.copy(alpha = 0.18f),
                                    AppColors.accent.copy(alpha = 0.05f),
                                    Color.Transparent,
                                ),
                            ),
                            shape = CircleShape,
                        ),
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .alpha(fade)
                        .graphicsLayer {
                            val s = 0.94f + 0.06f * reveal
                            scaleX = s
                            scaleY = s
                        },
                ) {
                    ZangetsuVectorMark(size = 88.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = AppConfig.APP_NAME.uppercase(),
                        style = AppText.largeTitle.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 6.sp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun OnboardingScreen(
    replay: Boolean = false,
    onDone: () -> Unit,
    onOpenSignup: () -> Unit = {},
    onOpenSourcesTv: () -> Unit = {},
) {
    val isTv = remember { sl.isRegistered<InjectorAppMode>() && sl<InjectorAppMode>().isTv }
    if (isTv) {
        OnboardingScreenTv(
            onDone = onDone,
            onOpenSources = onOpenSourcesTv,
        )
        return
    }
    BackHandler(enabled = replay, onBack = onDone)

    var posters by remember { mutableStateOf<List<String>>(emptyList()) }
    var introDone by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        posters = fetchOnboardingPosters()
    }
    LaunchedEffect(Unit) {
        delay(2200L)
        introDone = true
    }

    fun complete() {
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
        ) {
            OnbPosterWall(
                posters = posters,
                animate = !introDone,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                AppColors.bg.copy(alpha = 0.25f),
                                AppColors.bg.copy(alpha = 0.80f),
                                AppColors.bg,
                            ),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                AnimatedContent(
                    targetState = introDone,
                    transitionSpec = {
                        fadeIn(tween(450)) togetherWith fadeOut(tween(450))
                    },
                    label = "onboarding_stage",
                ) { accountStep ->
                    if (accountStep) {
                        OnbAccountPage(
                            active = true,
                            onNext = ::complete,
                            onOpenSignup = onOpenSignup,
                        )
                    } else {
                        OnbBrandPage(active = true)
                    }
                }
            }
        }
    }
}
