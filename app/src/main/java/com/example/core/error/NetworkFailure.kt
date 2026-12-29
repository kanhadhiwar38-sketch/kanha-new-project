/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/error/network_failure.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.error

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Exact Kotlin port of `lib/core/error/network_failure.dart`.
 *
 * Whether [error] means "the request never reached anyone" rather than "the
 * other end said no".
 *
 * Deliberately inferred from the failure instead of asking the OS whether a
 * network exists: a phone can be on wifi with no route out, on a captive
 * portal, or behind a DNS block, and every one of those reports "connected"
 * while nothing works. A request that could not open a socket is the honest
 * signal, and it costs no dependency.
 *
 * Used to tell an offline screen apart from a dead source — the two looked
 * identical before, so a train tunnel and a broken extension both read as
 * "this source returned nothing".
 */
fun isOfflineError(error: Any?): Boolean {
    if (error is SocketException ||
        error is UnknownHostException ||
        error is SocketTimeoutException
    ) {
        return true
    }

    // Retrofit/OkHttp/wrapper exceptions wrap the real cause underneath; a
    // socket/DNS/timeout failure underneath is still an offline candidate.
    if (error is Throwable) {
        val cause = error.cause
        if (cause is SocketException ||
            cause is UnknownHostException ||
            cause is SocketTimeoutException
        ) {
            return true
        }
    }

    // Providers wrap their own failures, so fall back to the message. Narrow on
    // purpose — matching loosely would label a source's own error as offline.
    val s = error?.toString() ?: ""
    return s.contains("SocketException") ||
        s.contains("Failed host lookup") ||
        s.contains("Network is unreachable") ||
        s.contains("UnknownHostException") ||
        s.contains("Unable to resolve host")
}

/**
 * [isOfflineError], confirmed against a host we don't control.
 *
 * A dead source domain fails DNS in exactly the same way a dead network
 * does, so the check above alone would tell someone with perfectly good wifi
 * that they are offline whenever an extension's domain goes down, which in
 * this app is a weekly event rather than an edge case. One lookup settles
 * it: if a name that isn't ours still resolves, the connection is fine and
 * the source is the broken part.
 *
 * Only ever runs on the error path, so a healthy load never pays for it.
 */
suspend fun isOfflineErrorConfirmed(error: Any?): Boolean {
    if (!isOfflineError(error)) return false
    return !hasRouteOut()
}

/**
 * Whether a name we don't control still resolves. Swappable so tests can
 * answer without real DNS.
 */
var hasRouteOut: suspend () -> Boolean = ::lookupSucceeds

private suspend fun lookupSucceeds(): Boolean = withContext(Dispatchers.IO) {
    try {
        val resolved = withTimeoutOrNull(3_000L) {
            InetAddress.getAllByName("one.one.one.one")
        }
        resolved != null && resolved.isNotEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }
}
