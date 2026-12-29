/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cf_clearance_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

data class CfClearanceRecord(
    val cookie: String,
    val ua: String? = null,
)

/**
 * Persists solved Cloudflare clearances (`cf_clearance` cookie + exact User-Agent
 * that solved it) per host, so a JS source cleared once stays cleared across
 * app restarts.
 *
 * A restored clearance is only an optimistic reuse: if a request still hits a
 * challenge the caller calls [forget] and re-solves.
 */
class CfClearanceStore {
    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    /**
     * Non-expired clearances as `host -> (cookie, ua)`. Prunes stale or
     * malformed entries as it reads.
     */
    fun restore(): Map<String, CfClearanceRecord> {
        val b = box ?: return emptyMap()
        val out = LinkedHashMap<String, CfClearanceRecord>()
        val now = System.currentTimeMillis()
        for (key in b.keys.toList()) {
            val raw = b[key]
            if (raw !is Map<*, *>) {
                b.delete(key)
                continue
            }
            val cookie = raw["cookie"] as? String
            val ts = (raw["ts"] as? Number)?.toLong()
            if (cookie.isNullOrEmpty() || ts == null) {
                b.delete(key)
                continue
            }
            if (now - ts > MAX_AGE_MS) {
                b.delete(key)
                continue
            }
            out[key] = CfClearanceRecord(cookie = cookie, ua = raw["ua"] as? String)
        }
        return out
    }

    /** Persist a freshly-solved clearance for [host]. */
    fun remember(host: String, cookie: String, ua: String?) {
        val payload = linkedMapOf<String, Any?>(
            "cookie" to cookie,
            "ts" to System.currentTimeMillis(),
        )
        if (!ua.isNullOrEmpty()) {
            payload["ua"] = ua
        }
        box?.put(host, payload)
    }

    /** Drop a clearance that turned out to be stale (got challenged on reuse). */
    fun forget(host: String) {
        box?.delete(host)
    }

    companion object {
        const val BOX_NAME = "cf_clearance"

        /** Don't reuse a persisted clearance older than 12 hours. */
        const val MAX_AGE_MS = 12 * 60 * 60 * 1000L

        /** Opens the backing box. Call once during app bootstrap. */
        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
