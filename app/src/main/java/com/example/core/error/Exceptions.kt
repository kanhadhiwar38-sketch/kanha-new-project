/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/error/exceptions.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.error

/** Thrown when the JS runtime or a provider call fails. */
class ProviderException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = "ProviderException: $message"
}

/** Thrown when the embedded QuickJS runtime rejects an eval or a call. */
class JsRuntimeException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = "JsRuntimeException: $message"
}

/**
 * Thrown when a source is blocked by a Cloudflare challenge the headless
 * solver couldn't pass (an interactive Turnstile — Cloudflare serves these to
 * networks it doesn't trust, so a hidden WebView with nobody to click it can
 * never get through). [url] is the page to open in the visible WebView solve.
 *
 * Native extension bridges and the Mangayomi worker report challenges in
 * different ways; providers normalize them to this so the UI can offer a
 * "Solve Cloudflare" action instead of a generic source error. The visible
 * WebView stores its clearance cookie for later source and media requests.
 */
class CloudflareRequiredException(
    /** The page URL to load in the solve WebView. */
    val url: String,
) : Exception("CloudflareRequiredException($url)") {
    override fun toString(): String = "CloudflareRequiredException($url)"
}

/** Thrown when a network download (provider/extractor JS, manifest) fails. */
class NetworkException(
    override val message: String,
    val statusCode: Int? = null,
) : Exception(message) {
    override fun toString(): String = "NetworkException($statusCode): $message"
}
