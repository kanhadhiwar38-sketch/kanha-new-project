/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/share/pair_link.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.share

import android.net.Uri
import com.example.core.Environment
import com.example.core.supabase.AuthRoute

/**
 * Encodes TV pairing links and parses incoming pair URLs from either the
 * website (`https://zangetsu.online/pair/...`) or the `zangetsu://pair` deeplink.
 */
data class PairLink(
    val code: String? = null,
    val nonce: String? = null,
    /** When true this is the trackers-only QR (Flow B), not account sign-in. */
    val trackers: Boolean = false,
    val authority: String = "cloud",
) {
    companion object {
        private val TRAILING_SLASHES = Regex("/+$")

        fun qrData(
            code: String,
            nonce: String? = null,
            trackers: Boolean = false,
            authority: String? = null,
        ): String {
            val builder = Uri.parse(Environment.SITE_PAIR_URL).buildUpon()
            for ((k, v) in query(code = code, nonce = nonce, trackers = trackers, authority = authority)) {
                builder.appendQueryParameter(k, v)
            }
            return builder.build().toString()
        }

        fun deepLink(
            code: String,
            nonce: String? = null,
            trackers: Boolean = false,
            authority: String? = null,
        ): String {
            val builder = Uri.Builder()
                .scheme(Environment.TRACKER_REDIRECT_SCHEME)
                .authority(Environment.PAIR_LINK_HOST)
            for ((k, v) in query(code = code, nonce = nonce, trackers = trackers, authority = authority)) {
                builder.appendQueryParameter(k, v)
            }
            return builder.build().toString()
        }

        fun trackerWebLink(
            code: String,
            nonce: String,
            tracker: String,
            authority: String? = null,
        ): String {
            val builder = Uri.parse("${Environment.SITE_BASE_URL}/tv-connect/").buildUpon()
            for ((k, v) in query(code = code, nonce = nonce, authority = authority)) {
                builder.appendQueryParameter(k, v)
            }
            builder.appendQueryParameter("tracker", tracker)
            return builder.build().toString()
        }

        private fun query(
            code: String,
            nonce: String? = null,
            trackers: Boolean = false,
            authority: String? = null,
        ): Map<String, String> = buildMap {
            put("code", code)
            if ((authority ?: AuthRoute.active.authority) == "vps") {
                put("auth", "vps")
            }
            if (!nonce.isNullOrEmpty()) {
                put("nonce", nonce)
            }
            if (trackers) {
                put("trackers", "1")
            }
        }

        fun parse(uri: Uri): PairLink? {
            if (!isPairUri(uri)) return null
            if (uri.getQueryParameters("auth").size > 1) return null
            val authority = uri.getQueryParameter("auth") ?: "cloud"
            if (authority != "cloud" && authority != "vps") return null
            return PairLink(
                code = uri.getQueryParameter("code"),
                nonce = uri.getQueryParameter("nonce"),
                trackers = uri.getQueryParameter("trackers") == "1",
                authority = authority,
            )
        }

        private fun isPairUri(uri: Uri): Boolean {
            if (uri.scheme == Environment.TRACKER_REDIRECT_SCHEME &&
                uri.host == Environment.PAIR_LINK_HOST
            ) {
                return true
            }
            val site = Uri.parse(Environment.SITE_PAIR_URL)
            if ((uri.scheme == "http" || uri.scheme == "https") && uri.host == site.host) {
                val path = uri.path.orEmpty().replace(TRAILING_SLASHES, "")
                val sitePath = site.path.orEmpty().replace(TRAILING_SLASHES, "")
                return path == sitePath
            }
            return false
        }
    }
}
