/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/relay/tracker_blob.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker.relay

import org.json.JSONArray
import org.json.JSONObject

/**
 * A relayed bundle of tracker sessions. `trackers` is keyed by the stable ids
 * 'anilist' | 'mal' | 'simkl' | 'mangabaka'; each value is that service's
 * persisted session map verbatim. Only connected trackers appear.
 */
data class TrackerBlob(
    val version: Int,
    val trackers: Map<String, Map<String, Any?>>,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "v" to version,
        "trackers" to trackers,
    )

    fun encode(): String = JSONObject(toJson()).toString()

    companion object {
        const val CURRENT_VERSION = 1

        fun fromJson(json: Map<String, Any?>): TrackerBlob {
            val ver = (json["v"] as? Number)?.toInt() ?: 0
            val rawTrackers = json["trackers"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            val out = LinkedHashMap<String, Map<String, Any?>>()
            for ((k, v) in rawTrackers) {
                if (k is String && v is Map<*, *>) {
                    val inner = LinkedHashMap<String, Any?>()
                    for ((ik, iv) in v) {
                        if (ik is String) inner[ik] = iv
                    }
                    out[k] = inner
                }
            }
            return TrackerBlob(version = ver, trackers = out)
        }

        fun decode(raw: String): TrackerBlob {
            val obj = JSONObject(raw)
            return fromJson(jsonObjectToMap(obj))
        }

        private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = obj.opt(key)
                map[key] = jsonValueToKotlin(v)
            }
            return map
        }

        private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(v)
            is JSONArray -> List(v.length()) { i -> jsonValueToKotlin(v.opt(i)) }
            else -> v
        }
    }
}
