/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/onboarding_pages.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.AppConfig
import com.example.core.brand.ZangetsuMark
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.localizeAuthError
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.features.auth.AuthCubit
import com.example.features.auth.AuthState
import com.example.features.auth.ForgotPasswordDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

@Composable
fun OnbReveal(
    active: Boolean,
    order: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var triggered by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active && !triggered) {
            delay(order * 90L)
            triggered = true
        }
    }
    val t by animateFloatAsState(
        targetValue = if (triggered) 1f else 0f,
        animationSpec = tween(durationMillis = 520),
        label = "onb_reveal_$order",
    )
    Box(
        modifier = modifier
            .alpha(t)
            .graphicsLayer { translationY = (1f - t) * 18.dp.toPx() },
    ) {
        content()
    }
}

@Composable
fun OnbPosterWall(
    posters: List<String>,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val cols = 5
    val loopRows = 6
    val drift = if (animate) {
        val transition = rememberInfiniteTransition(label = "poster_wall_drift")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 44_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "poster_drift_t",
        )
        anim
    } else {
        0f
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gap = 10.dp
        val colWidth = ((maxWidth - gap * (cols + 1)) / cols).coerceAtLeast(48.dp)
        val tileHeight = colWidth * 1.48f
        val loopPx = (tileHeight + gap).value * loopRows

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = gap),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (c in 0 until cols) {
                val direction = if (c % 2 == 0) -1f else 1f
                val offsetY = drift * loopPx * direction
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { translationY = offsetY.dp.toPx() },
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    val count = loopRows * 2
                    for (r in 0 until count) {
                        val idx = (c * loopRows + r)
                        val url = posters.takeIf { it.isNotEmpty() }?.let { it[idx % it.size] }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(tileHeight)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.surface.copy(alpha = 0.5f)),
                        ) {
                            if (url != null) {
                                AsyncImage(
                                    model = url,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = ColorFilter.colorMatrix(
                                        ColorMatrix().apply { setToScale(0.72f, 0.72f, 0.72f, 1f) },
                                    ),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OnbBrandPage(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val pulseTransition = rememberInfiniteTransition(label = "brand_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "brand_pulse_scale",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        OnbReveal(active = active, order = 0) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                AppColors.accent.copy(alpha = 0.35f),
                                Color.Transparent,
                            ),
                        ),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ZangetsuVectorMark(size = 86.dp)
            }
        }
        Spacer(Modifier.height(16.dp))
        OnbReveal(active = active, order = 1) {
            Text(
                text = AppConfig.APP_NAME.uppercase(),
                style = AppText.largeTitle.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 6.sp,
                ),
            )
        }
        Spacer(Modifier.height(8.dp))
        OnbReveal(active = active, order = 2) {
            Text(
                text = l10n.onboardingTvSubtitle(AppConfig.APP_NAME),
                style = AppText.body.copy(color = AppColors.textSecondary),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ZangetsuVectorMark(
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val accent = AppColors.accent
    Canvas(modifier = modifier.size(size)) {
        val factor = this.size.minDimension / ZangetsuMark.SIDE
        scale(scaleX = factor, scaleY = factor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(ZangetsuMark.crescent, color = Color.White)
            drawPath(ZangetsuMark.blade, color = Color.White)
            drawPath(ZangetsuMark.slash, color = accent)
        }
    }
}

@Composable
fun OnbAccountPage(
    active: Boolean,
    onNext: () -> Unit,
    onOpenSignup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val state by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun login() {
        val c = cubit ?: return
        scope.launch {
            val ok = c.login(email.trim(), password)
            if (ok) onNext()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 26.dp, top = 56.dp, end = 26.dp, bottom = 32.dp),
    ) {
        OnbReveal(active = active, order = 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZangetsuVectorMark(size = 40.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = AppConfig.APP_NAME.uppercase(),
                    style = AppText.title.copy(letterSpacing = 3.sp, fontWeight = FontWeight.ExtraBold),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        OnbReveal(active = active, order = 1) {
            Text(text = l10n.welcomeBack, style = AppText.largeTitle)
        }
        Spacer(Modifier.height(6.dp))
        OnbReveal(active = active, order = 1) {
            Text(
                text = l10n.signInToSyncYourListAcrossDevices,
                style = AppText.body.copy(color = AppColors.textSecondary),
            )
        }
        Spacer(Modifier.height(24.dp))

        OnbReveal(active = active, order = 2) {
            Column {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    singleLine = true,
                    placeholder = { Text(l10n.email, color = AppColors.textTertiary) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Mail, contentDescription = null, tint = AppColors.textTertiary)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.surface,
                        unfocusedContainerColor = AppColors.surface,
                        focusedBorderColor = AppColors.accent,
                        unfocusedBorderColor = AppColors.hairline,
                        focusedTextColor = AppColors.textPrimary,
                        unfocusedTextColor = AppColors.textPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onb_email_input"),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    placeholder = { Text(l10n.password, color = AppColors.textTertiary) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = AppColors.textTertiary)
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { login() }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.surface,
                        unfocusedContainerColor = AppColors.surface,
                        focusedBorderColor = AppColors.accent,
                        unfocusedBorderColor = AppColors.hairline,
                        focusedTextColor = AppColors.textPrimary,
                        unfocusedTextColor = AppColors.textPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onb_password_input"),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = { showForgot = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("onb_forgot_button"),
            ) {
                Text(l10n.forgotPassword, style = AppText.caption.copy(color = AppColors.textSecondary))
            }
            TextButton(
                onClick = onOpenSignup,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("onb_signup_button"),
            ) {
                Text(l10n.signUp, style = AppText.caption.copy(color = AppColors.accent))
            }
        }
        Spacer(Modifier.height(8.dp))

        OnbReveal(active = active, order = 3) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val err = localizeAuthError(l10n, state.error)
                if (!err.isNullOrEmpty()) {
                    Text(text = err, style = AppText.caption.copy(color = AppColors.accent))
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = ::login,
                    enabled = !state.busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.accent,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onb_login_button"),
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.4.dp,
                            color = Color.White,
                        )
                    } else {
                        Text(l10n.logIn, style = AppText.button.copy(color = Color.White))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        OnbReveal(active = active, order = 4) {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onNext,
                    border = BorderStroke(1.dp, AppColors.hairline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = AppColors.surface,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onb_continue_without_account_button"),
                ) {
                    Text("Continue without account")
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Your data will only be stored on this phone. An account syncs My List and history across devices.",
                    textAlign = TextAlign.Center,
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                )
            }
        }
    }

    if (showForgot) {
        ForgotPasswordDialog(
            initialEmail = email.trim(),
            onDismiss = { showForgot = false },
        )
    }
}

suspend fun fetchOnboardingPosters(): List<String> = withContext(Dispatchers.IO) {
    try {
        val client = if (sl.isRegistered<OkHttpClient>()) sl<OkHttpClient>() else OkHttpClient()
        val payload = JSONObject(
            mapOf(
                "query" to "{ Page(perPage: 24) { media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { coverImage { large } } } }",
            ),
        ).toString()
        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList()
            val obj = JSONObject(resp.body?.string().orEmpty())
            val media = obj.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
                ?: return@withContext emptyList()
            buildList {
                for (i in 0 until media.length()) {
                    val url = media.optJSONObject(i)?.optJSONObject("coverImage")?.optString("large")
                    if (!url.isNullOrEmpty()) add(url)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }
}
