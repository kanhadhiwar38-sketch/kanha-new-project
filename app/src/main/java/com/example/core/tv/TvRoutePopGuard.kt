/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_route_pop_guard.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

/**
 * Suppresses stray [TvFocusable] activations right after a route is popped.
 *
 * On Android TV the remote Back often pops on KeyDown while the KeyUp (or a
 * paired OK release) lands on the screen below and re-triggers the control
 * that pushed the route — e.g. detail closes then immediately re-opens.
 */
object TvRoutePopGuard {
    @Volatile
    private var suppressActivateUntilMs: Long = 0L

    /** True while [TvFocusable] should ignore OK/tap activations. */
    val suppressActivate: Boolean
        get() = System.currentTimeMillis() < suppressActivateUntilMs

    /** Call when any route is popped so the screen underneath ignores ghost keys. */
    fun markPopped(windowMs: Long = 400L) {
        suppressActivateUntilMs = System.currentTimeMillis() + windowMs
    }
}
