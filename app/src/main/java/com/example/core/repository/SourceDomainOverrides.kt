/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/repository/source_domain_overrides.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A user-set base url for one source, overriding whatever the extension itself
 * reports for "open in browser" and Cloudflare solve flows.
 *
 * Deliberately narrow: does NOT mutate a running plugin's own fetch domain.
 */
class SourceDomainOverrides private constructor(
    private val box: SafeBox,
) {
    /** The override for [sourceId], or null when the user hasn't set one. */
    fun get(sourceId: String): String? {
        val v = box.getString(sourceId)?.trim()
        return if (v.isNullOrEmpty()) null else v
    }

    /**
     * Stores [url] for [sourceId]. A blank/invalid url clears the override
     * instead of storing an empty string.
     */
    fun set(sourceId: String, url: String) {
        val v = normalize(url)
        if (v == null) {
            box.delete(sourceId)
        } else {
            box.put(sourceId, v)
        }
    }

    fun clear(sourceId: String) {
        box.delete(sourceId)
    }

    companion object {
        const val BOX_NAME = "source_domain_overrides"

        suspend fun open(): SourceDomainOverrides =
            SourceDomainOverrides(openBoxSafely(BOX_NAME))

        /**
         * Returns [raw] as a storable base url, or null when it isn't one.
         * Prepends `https://` when scheme is omitted and strips trailing `/`.
         */
        fun normalize(raw: String): String? {
            var v = raw.trim()
            if (v.isEmpty()) return null
            if (!v.startsWith("http://") && !v.startsWith("https://")) {
                v = "https://$v"
            }
            val uri = v.toHttpUrlOrNull() ?: return null
            if (uri.host.isEmpty()) return null
            while (v.endsWith('/')) {
                v = v.substring(0, v.length - 1)
            }
            return v
        }
    }
}
