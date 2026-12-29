/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/widget/continue_widget_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.widget

import android.content.Context
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.playback.WatchHistory
import com.example.core.privacy.IncognitoMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * `"Episode 12 · 9 min left"` — the widget's second line. Without a known
 * duration there is no time left to show, so it is just the episode.
 */
fun continueLine(
    number: Double? = null,
    durationMs: Long,
    positionMs: Long,
): String {
    val label = if (number == null) {
        "Episode"
    } else {
        val truncated = number.toInt()
        val numStr = if (number == truncated.toDouble()) truncated.toString() else number.toString()
        "Episode $numStr"
    }
    if (durationMs <= 0L) return label
    val leftMinutes = (durationMs - positionMs) / 60_000L
    val tail = if (leftMinutes < 1L) "under a minute" else "$leftMinutes min"
    return "$label · $tail left"
}

/**
 * Keeps the Android home-screen "Continue Watching" widget current.
 * Pushes 2 seconds after history/incognito changes and clears when incognito
 * is enabled or nothing is in progress.
 */
class ContinueWidgetService private constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null
    private var debounceJob: Job? = null
    private var incognitoJob: Job? = null
    private var lastSent: String? = null
    private var cachedCoverUrl: String? = null

    private val coverClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv) {
            return
        }
        incognitoJob?.cancel()
        incognitoJob = scope.launch {
            IncognitoMode.notifier.collectLatest {
                schedule()
            }
        }
        schedule()
    }

    /** Call whenever [WatchHistory] updates so the home widget stays in sync. */
    fun schedule() {
        val ctx = appContext ?: return
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(2_000L)
            push(ctx)
        }
    }

    private suspend fun push(context: Context) {
        try {
            val entry = if (IncognitoMode.on || !sl.isRegistered<WatchHistory>()) {
                null
            } else {
                sl.get<WatchHistory>().recent(limit = 1).firstOrNull()
            }
            if (entry == null) {
                if (lastSent == "clear") return
                lastSent = "clear"
                ContinueWidget.clear(context)
                return
            }
            val sub = continueLine(
                number = entry.episodeNumber,
                durationMs = entry.durationMs,
                positionMs = entry.positionMs,
            )
            val coverPath = coverFile(context, entry.cover, entry.coverHeaders)
            val progressPct = (entry.progress * 100.0).roundToInt()
            val signature =
                "${entry.showTitle}|$sub|$progressPct|$coverPath|${entry.sourceId}|${entry.showId}"
            if (signature == lastSent) return
            lastSent = signature
            ContinueWidget.update(
                context = context,
                title = entry.showTitle,
                sub = sub,
                progress = progressPct,
                cover = coverPath,
                source = entry.sourceId,
                show = entry.showId,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Widget refresh is best-effort; never surface an error.
        }
    }

    private suspend fun coverFile(
        context: Context,
        url: String?,
        headers: Map<String, String>?,
    ): String? = withContext(Dispatchers.IO) {
        if (url.isNullOrEmpty()) return@withContext null
        val file = File(context.filesDir, "widget_cover.img")
        if (cachedCoverUrl == url && file.exists()) return@withContext file.absolutePath
        try {
            val builder = Request.Builder().url(url).get()
            headers?.forEach { (k, v) -> builder.header(k, v) }
            coverClient.newCall(builder.build()).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body ?: return@withContext null
                body.byteStream().use { input ->
                    FileOutputStream(file).use { out ->
                        input.copyTo(out)
                    }
                }
            }
            cachedCoverUrl = url
            file.absolutePath
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        val instance: ContinueWidgetService = ContinueWidgetService()
    }
}
