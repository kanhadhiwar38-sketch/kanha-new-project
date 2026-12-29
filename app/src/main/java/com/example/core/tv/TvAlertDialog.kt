/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_alert_dialog.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.delay
import java.util.Locale

data class TvAlertAction(
    val label: String,
    val onTap: () -> Unit,
    val primary: Boolean = false,
    val autofocus: Boolean = false,
)

private val ActionRadius = 24.dp

/**
 * TV-first blocking confirm / result dialog that keeps D-pad focus trapped
 * on its action row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvAlertDialog(
    title: String,
    actions: List<TvAlertAction>,
    onDismissRequest: () -> Unit = {},
    barrierDismissible: Boolean = true,
    body: @Composable () -> Unit,
) {
    val isTv = remember { sl.getOrNull<InjectorAppMode>()?.isTv == true }
    val wide = isTv || LocalConfiguration.current.screenWidthDp >= 600
    val actionRequesters = remember(actions.size) {
        List(actions.size) { FocusRequester() }
    }
    val autofocusIdx = remember(actions) {
        val i = actions.indexOfFirst { it.autofocus }
        if (i >= 0) i else 0
    }

    LaunchedEffect(isTv, actions.size, autofocusIdx) {
        if (isTv && actionRequesters.isNotEmpty()) {
            runCatching { actionRequesters[autofocusIdx].requestFocus() }
            delay(48)
            runCatching { actionRequesters[autofocusIdx].requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = { if (barrierDismissible) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = barrierDismissible,
            dismissOnClickOutside = barrierDismissible,
            usePlatformDefaultWidth = false,
        ),
    ) {
        val maxHeightDp = (LocalConfiguration.current.screenHeightDp * 0.75f).dp
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .padding(
                    horizontal = if (wide) 96.dp else 24.dp,
                    vertical = if (wide) 64.dp else 24.dp,
                )
                .widthIn(min = if (wide) 560.dp else 0.dp, max = if (wide) 680.dp else 400.dp)
                .heightIn(max = maxHeightDp),
        ) {
            Column(
                modifier = Modifier.padding(
                    start = if (wide) 40.dp else 24.dp,
                    top = if (wide) 36.dp else 24.dp,
                    end = if (wide) 40.dp else 24.dp,
                    bottom = if (wide) 28.dp else 20.dp,
                ),
            ) {
                Text(
                    text = title,
                    style = if (wide) AppText.largeTitle.copy(fontSize = 28.sp) else AppText.title,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val bodyStyle = AppText.body.copy(
                        fontSize = if (wide) 18.sp else 15.sp,
                        lineHeight = (if (wide) 18f else 15f).let { it * 1.45f }.sp,
                        color = AppColors.textSecondary,
                    )
                    CompositionLocalProvider(
                        LocalTextStyle provides bodyStyle,
                        LocalContentColor provides AppColors.textSecondary,
                    ) {
                        body()
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    actions.forEachIndexed { index, action ->
                        TvAlertActionButton(
                            action = action,
                            isTv = wide,
                            focusRequester = actionRequesters[index],
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvAlertActionButton(
    action: TvAlertAction,
    isTv: Boolean,
    focusRequester: FocusRequester,
) {
    val bg = if (action.primary) AppColors.accent else AppColors.surface2
    val horizontalPad = when {
        isTv && action.primary -> 36.dp
        isTv -> 28.dp
        action.primary -> 24.dp
        else -> 20.dp
    }
    val verticalPad = if (isTv) 14.dp else 12.dp
    val shape = RoundedCornerShape(ActionRadius)
    val tag = "tv_alert_btn_${action.label.lowercase(Locale.US).replace(' ', '_')}"

    TvFocusable(
        onTap = action.onTap,
        autofocus = action.autofocus,
        focusRequester = focusRequester,
        variant = TvFocusVariant.NONE,
        semanticLabel = action.label,
        testTag = tag,
    ) { focused ->
        val borderColor = when {
            focused -> Color.White
            action.primary -> Color.Transparent
            else -> AppColors.hairline
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .background(bg, shape)
                .border(2.5.dp, borderColor, shape)
                .padding(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            Text(
                text = action.label,
                style = AppText.headline.copy(
                    fontSize = if (isTv) 18.sp else 16.sp,
                    color = Color.White,
                ),
            )
        }
    }
}

/**
 * Keeps D-pad focus inside a TV popup (dialog or sheet) by requesting focus
 * on the first target in priority order after mount.
 */
@Composable
fun TvFocusClaim(
    targets: List<FocusRequester>,
    content: @Composable () -> Unit,
) {
    LaunchedEffect(targets) {
        for (target in targets) {
            val ok = runCatching {
                target.requestFocus()
                true
            }.getOrDefault(false)
            if (ok) break
        }
    }
    content()
}
