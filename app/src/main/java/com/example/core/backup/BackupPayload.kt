/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/backup_payload.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

enum class BackupBundle(val wireName: String) {
    SOURCES("sources"),
    LIBRARY("library"),
    SETTINGS("settings"),
    NOTIFICATIONS("notifications"),
}

class BackupFormatException(override val message: String) : Exception(message) {
    override fun toString(): String = "BackupFormatException: $message"
}

private const val APP_TAG = "zangetsu"
private const val PAYLOAD_VERSION = 1

fun wrapPayload(
    bundles: Map<BackupBundle, Map<String, Any?>>,
    createdAtIso: String,
): Map<String, Any?> = linkedMapOf(
    "app" to APP_TAG,
    "version" to PAYLOAD_VERSION,
    "createdAt" to createdAtIso,
    "bundles" to linkedMapOf<String, Any?>().apply {
        for ((bundle, data) in bundles) {
            put(bundle.wireName, data)
        }
    },
)

fun unwrapPayload(raw: Map<*, *>): Map<BackupBundle, Map<String, Any?>> {
    if (raw["app"] != APP_TAG) {
        throw BackupFormatException("This isn't a Zangetsu backup.")
    }
    val version = (raw["version"] as? Number)?.toInt() ?: 0
    if (version > PAYLOAD_VERSION) {
        throw BackupFormatException("Made by a newer version of Zangetsu.")
    }
    val bundles = raw["bundles"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
    val out = LinkedHashMap<BackupBundle, Map<String, Any?>>()
    for (bundle in BackupBundle.entries) {
        val v = bundles[bundle.wireName] as? Map<*, *> ?: continue
        val copy = LinkedHashMap<String, Any?>(v.size)
        for ((k, mv) in v) {
            if (k != null) copy[k.toString()] = mv
        }
        out[bundle] = copy
    }
    return out
}
