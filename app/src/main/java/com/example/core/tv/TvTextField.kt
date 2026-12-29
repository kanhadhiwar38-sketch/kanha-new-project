/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_text_field.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * A TextField that stays D-pad navigable on Android TV:
 * 1) A navigation [FocusRequester] that autofocus/D-pad land on without opening IME.
 * 2) An inner editable [FocusRequester] that raises the keyboard only on OK/tap.
 *
 * Also registers with [TvKeyboardBridge] so the paired phone companion keyboard
 * can mirror and edit this field remotely.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    navFocusRequester: FocusRequester = remember { FocusRequester() },
    autofocus: Boolean = false,
    enabled: Boolean = true,
    obscureText: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    maxLength: Int? = null,
    textStyle: TextStyle = AppText.body.copy(color = AppColors.textPrimary),
    cursorColor: Color = AppColors.accent,
    testTag: String = "tv_text_field",
    onSubmitted: ((String) -> Unit)? = null,
) {
    val editFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var navFocused by remember { mutableStateOf(false) }
    var editFocused by remember { mutableStateOf(false) }
    val chromeFocused = navFocused || editFocused

    var latestValue by remember { mutableStateOf(value) }
    latestValue = value

    fun applyInput(raw: String) {
        if (!enabled) return
        val clipped = if (maxLength != null && maxLength > 0) {
            TvKeyboardBridge.clipGraphemes(raw, maxLength)
        } else {
            raw
        }
        if (clipped != latestValue) {
            onValueChange(clipped)
        }
    }

    fun openIme() {
        if (!enabled) return
        runCatching { editFocusRequester.requestFocus() }
        keyboardController?.show()
    }

    val bridgeTarget = remember(enabled, hint, obscureText, imeAction, keyboardType, singleLine, maxLength) {
        object : TvKeyboardTarget {
            override val focused: Boolean get() = navFocused || editFocused
            override val editing: Boolean get() = editFocused
            override val text: String get() = latestValue
            override val hint: String get() = hint
            override val secure: Boolean get() = obscureText
            override val inputAction: ImeAction get() = imeAction
            override val inputType: KeyboardType get() = keyboardType
            override val multiline: Boolean get() = !singleLine && !obscureText
            override val maxLength: Int? get() = maxLength

            override fun setText(text: String) {
                applyInput(text)
            }

            override fun submit() {
                if (!enabled) return
                onSubmitted?.invoke(latestValue)
                if (editFocused) {
                    keyboardController?.hide()
                    runCatching { navFocusRequester.requestFocus() }
                }
            }

            override fun dismiss() {
                if (editFocused) {
                    keyboardController?.hide()
                    runCatching { navFocusRequester.requestFocus() }
                }
            }
        }
    }

    DisposableEffect(bridgeTarget) {
        TvKeyboardBridge.instance.register(bridgeTarget)
        onDispose { TvKeyboardBridge.instance.unregister(bridgeTarget) }
    }

    LaunchedEffect(value, navFocused, editFocused) {
        TvKeyboardBridge.instance.changed()
    }

    LaunchedEffect(autofocus) {
        if (autofocus) {
            runCatching { navFocusRequester.requestFocus() }
        }
    }

    val shape = RoundedCornerShape(12.dp)
    val borderColor = when {
        editFocused -> AppColors.accent
        chromeFocused -> Color.White
        else -> AppColors.hairline
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag(testTag)
            .tvRowNavTarget(navFocusRequester, chromeFocused)
            .focusRequester(navFocusRequester)
            .onFocusChanged { navFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || editFocused) return@onPreviewKeyEvent false
                if (event.key.isTvOkKey()) {
                    openIme()
                    true
                } else {
                    false
                }
            }
            .focusable(enabled = enabled)
            .background(AppColors.surface2, shape)
            .border(if (chromeFocused) 2.dp else 1.dp, borderColor, shape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { openIme() }
            .semantics {
                contentDescription = hint.ifBlank { "Text input" }
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty() && hint.isNotEmpty()) {
            Text(
                text = hint,
                style = textStyle.copy(color = AppColors.textTertiary),
                maxLines = 1,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = { applyInput(it) },
            enabled = enabled,
            singleLine = singleLine,
            maxLines = if (obscureText) 1 else maxLines,
            textStyle = textStyle,
            cursorBrush = SolidColor(cursorColor),
            visualTransformation = if (obscureText) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                capitalization = capitalization,
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions(
                onAny = {
                    onSubmitted?.invoke(latestValue)
                    keyboardController?.hide()
                    runCatching { navFocusRequester.requestFocus() }
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(editFocusRequester)
                .onFocusChanged { editFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || !editFocused) return@onPreviewKeyEvent false
                    when {
                        event.key.isTvOkKey() -> {
                            openIme()
                            true
                        }
                        singleLine && event.key == Key.DirectionUp -> {
                            keyboardController?.hide()
                            runCatching { navFocusRequester.requestFocus() }
                            focusManager.moveFocus(FocusDirection.Up)
                            true
                        }
                        singleLine && event.key == Key.DirectionDown -> {
                            keyboardController?.hide()
                            runCatching { navFocusRequester.requestFocus() }
                            focusManager.moveFocus(FocusDirection.Down)
                            true
                        }
                        else -> false
                    }
                },
        )
    }
}
