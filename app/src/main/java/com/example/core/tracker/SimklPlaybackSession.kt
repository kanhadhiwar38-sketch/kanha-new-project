/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/simkl_playback_session.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import com.example.core.playback.SimklPlaybackSessionBridge
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One episode's live timeline, independent of watched-history updates.
 * Implements [SimklPlaybackSessionBridge] so TV players consume it directly.
 */
class SimklPlaybackSession(
    private val send: (action: String, progress: Double) -> Unit,
) : SimklPlaybackSessionBridge {
    private var started = false
    private var playing = false
    private var stopped = false
    private var positionMs = 0L
    private var lastSentMs = 0L
    private var progress = 0.0

    override fun update(
        positionMs: Long,
        durationMs: Long,
        playing: Boolean,
        completed: Boolean,
    ) {
        if (stopped || durationMs <= 0L || positionMs < 0L) return
        // Natural ticks move ~10s (native heartbeat); only a bigger jump is a seek.
        val sought = abs(positionMs - this.positionMs) > 15_000L
        this.positionMs = positionMs
        val pct = (positionMs.toDouble() / durationMs.toDouble() * 100.0).coerceIn(0.0, 100.0)
        progress = (pct * 100.0).roundToInt() / 100.0
        if (completed) {
            stop()
            return
        }
        if (!started && !playing) return
        var sent = false
        if (playing && (!started || !this.playing || sought)) {
            send("start", progress)
            started = true
            sent = true
        } else if (!playing && this.playing) {
            send("pause", progress)
            sent = true
        } else if (playing && positionMs - lastSentMs >= 30_000L) {
            send("start", progress)
            sent = true
        }
        if (sent) lastSentMs = positionMs
        this.playing = playing
    }

    override fun stop() {
        if (stopped) return
        stopped = true
        if (started) send("stop", progress)
    }
}
