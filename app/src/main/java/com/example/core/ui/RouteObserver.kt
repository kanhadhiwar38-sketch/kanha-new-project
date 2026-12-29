/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/route_observer.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide route visibility observer so the Detail hero or Home banner can
 * pause autoplaying trailers/carousels while another destination covers them
 * and resume when popped back to the top.
 */
object AppRouteObserver {
    private val stack = ArrayList<String>()
    private val _currentRoute = MutableStateFlow<String?>(null)
    val currentRoute: StateFlow<String?> = _currentRoute.asStateFlow()

    private val _isHomeCurrent = MutableStateFlow(true)
    val isHomeCurrent: StateFlow<Boolean> = _isHomeCurrent.asStateFlow()

    private fun syncState() {
        val top = stack.lastOrNull()
        _currentRoute.value = top
        _isHomeCurrent.value = top == null || top == "home" || top == "/"
    }

    fun onPush(routeKey: String) {
        stack.add(routeKey)
        syncState()
    }

    fun onPop(routeKey: String? = null) {
        if (stack.isNotEmpty()) {
            if (routeKey == null) {
                stack.removeAt(stack.lastIndex)
            } else {
                val idx = stack.lastIndexOf(routeKey)
                if (idx >= 0) stack.removeAt(idx)
            }
        }
        syncState()
    }

    fun onReplace(routeKey: String) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        stack.add(routeKey)
        syncState()
    }

    fun isTopRoute(routeKey: String): Boolean = _currentRoute.value == routeKey
}
