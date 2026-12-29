/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/tv/tv_load_error_dialog.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.core.mode.ContentMode
import com.example.core.nuvio.isNuvioId

/**
 * Navigation & localization hooks for [TvPlaybackLoadErrorDialog] and
 * [TvPlaybackErrorDialog], wired when `features/sources` & `l10n` land.
 */
object TvLoadErrorHooks {
    var openProvidersHub: (() -> Unit)? = null
    var nuvioTvPlaybackHint: () -> String = {
        "Nuvio streams are fetched remotely and may occasionally time out or be unavailable."
    }
}

/**
 * Full-screen dimmed loading scrim while play-time source resolution runs.
 */
@Composable
fun TvPlaybackLoadingOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!visible) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.54f)),
    ) {
        content()
    }
}

/**
 * TV-sized alert when an episode stream fails to resolve or start.
 */
@Composable
fun TvPlaybackLoadErrorDialog(
    failure: TvPlaybackLoadFailure = TvPlaybackLoadFailure(TvPlaybackLoadFailureKind.GENERIC),
    pinnedSourceId: String? = null,
    onDismiss: () -> Unit,
    onOpenProviders: (() -> Unit)? = TvLoadErrorHooks.openProvidersHub,
) {
    val mode = failure.mode ?: ContentMode.ANIME
    val modeLabel = when (mode) {
        ContentMode.ANIME -> "Streaming"
        ContentMode.MANGA -> "Manga"
        ContentMode.NOVEL -> "Novel"
    }
    val modeNoun = when (mode) {
        ContentMode.ANIME -> "anime or video"
        ContentMode.MANGA -> "manga"
        ContentMode.NOVEL -> "novel"
    }

    val title: String
    val body: String
    val primaryLabel: String
    val showCancel = failure.kind == TvPlaybackLoadFailureKind.NO_SOURCES_INSTALLED

    when (failure.kind) {
        TvPlaybackLoadFailureKind.NO_SOURCES_INSTALLED -> {
            title = "No $modeLabel sources installed yet"
            body = "Install a $modeNoun extension in Providers to start watching or reading."
            primaryLabel = "Browse sources"
        }

        TvPlaybackLoadFailureKind.NO_SOURCE_MATCH -> {
            title = if (failure.detail == null) "Checked top sources" else "Couldn't check every source"
            body = failure.detail
                ?: "None of your installed sources have this title. Try another source from the detail screen, or install more in Providers."
            primaryLabel = "OK"
        }

        TvPlaybackLoadFailureKind.EPISODE_NOT_AVAILABLE -> {
            title = if (failure.detail == null) "Couldn't load this episode" else "Couldn't check every source"
            body = failure.detail ?: "No sources found for this episode."
            primaryLabel = "OK"
        }

        TvPlaybackLoadFailureKind.GENERIC -> {
            title = "Couldn't load this episode"
            body = "There was an issue loading this content. If this continues, try changing sources."
            primaryLabel = "OK"
        }
    }

    val actions = buildList {
        if (showCancel) {
            add(TvAlertAction(label = "Cancel", onTap = onDismiss))
        }
        add(
            TvAlertAction(
                label = primaryLabel,
                primary = true,
                autofocus = true,
                onTap = {
                    onDismiss()
                    if (failure.kind == TvPlaybackLoadFailureKind.NO_SOURCES_INSTALLED) {
                        onOpenProviders?.invoke()
                    }
                },
            ),
        )
    }

    TvAlertDialog(
        title = title,
        actions = actions,
        onDismissRequest = onDismiss,
    ) {
        Text(text = withNuvioHint(body, pinnedSourceId))
    }
}

/**
 * Symbolic result of the TV playback-error dialog.
 */
enum class TvPlaybackErrorAction {
    TRY_NEXT,
    SELECT_SOURCE,
    CLOSE,
}

/**
 * TV dialog shown when ExoPlayer reports a fatal playback error AFTER a source
 * resolved successfully (e.g. PARSING_CONTAINER_NOT_SUPPORTED).
 */
@Composable
fun TvPlaybackErrorDialog(
    errorCode: String,
    showTitle: String,
    pinnedSourceId: String? = null,
    onResult: (TvPlaybackErrorAction) -> Unit,
) {
    val rawBody = buildString {
        append(showTitle)
        append(" failed to play. The stream was found but the player couldn't decode it")
        if (errorCode.isNotEmpty()) {
            append(" (")
            append(errorCode)
            append(')')
        }
        append(". Try another source, or pick one manually.")
    }

    TvAlertDialog(
        title = "Couldn't play this source",
        onDismissRequest = { onResult(TvPlaybackErrorAction.CLOSE) },
        actions = listOf(
            TvAlertAction(
                label = "Close",
                onTap = { onResult(TvPlaybackErrorAction.CLOSE) },
            ),
            TvAlertAction(
                label = "Select Source",
                onTap = { onResult(TvPlaybackErrorAction.SELECT_SOURCE) },
            ),
            TvAlertAction(
                label = "Try Next Source",
                primary = true,
                autofocus = true,
                onTap = { onResult(TvPlaybackErrorAction.TRY_NEXT) },
            ),
        ),
    ) {
        Text(text = withNuvioHint(rawBody, pinnedSourceId))
    }
}

private fun withNuvioHint(body: String, sourceId: String?): String =
    if (sourceId != null && isNuvioId(sourceId)) {
        "$body\n\n${TvLoadErrorHooks.nuvioTvPlaybackHint()}"
    } else {
        body
    }
