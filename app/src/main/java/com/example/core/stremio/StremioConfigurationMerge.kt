/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_configuration_merge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import org.json.JSONObject

fun stremioConfigurationsEqual(a: Any?, b: Any?): Boolean {
    if (a is Map<*, *> && b is Map<*, *>) {
        if (a.size != b.size) return false
        return a.keys.all { k -> b.containsKey(k) && stremioConfigurationsEqual(a[k], b[k]) }
    }
    if (a is List<*> && b is List<*>) {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (!stremioConfigurationsEqual(a[i], b[i])) return false
        }
        return true
    }
    return a == b
}

fun emptyStremioConfiguration(): MutableMap<String, Any?> = linkedMapOf(
    "version" to 1,
    "installations" to mutableListOf<Map<String, Any?>>(),
    "aliases" to linkedMapOf<String, String>(),
    "defaultMetadataRemoved" to false,
)

private fun configEntries(state: Map<String, Any?>?): LinkedHashMap<String, MutableMap<String, Any?>> {
    val out = LinkedHashMap<String, MutableMap<String, Any?>>()
    val rawList = state?.get("installations") as? List<*> ?: return out
    for (raw in rawList) {
        val map = raw as? Map<*, *> ?: continue
        val meta = map["metadata"] as? Map<*, *> ?: continue
        val digest = meta["urlDigest"] as? String ?: continue
        val copy = LinkedHashMap<String, Any?>()
        for ((k, v) in map) {
            if (k is String) copy[k] = v
        }
        out[digest] = copy
    }
    return out
}

/**
 * Three-way merge: independent edits combine; removals and saved remote fields
 * win conflicts.
 */
fun mergeStremioConfiguration(
    base: Map<String, Any?>?,
    local: Map<String, Any?>,
    remote: Map<String, Any?>,
): MutableMap<String, Any?> {
    val before = configEntries(base)
    val here = configEntries(local)
    val there = configEntries(remote)

    val deleted = LinkedHashSet<String>().apply {
        val remoteDeleted = remote["deleted"] as? List<*>
        if (remoteDeleted != null) {
            for (d in remoteDeleted) {
                if (d is String) add(d)
            }
        }
        for (key in before.keys) {
            if (!here.containsKey(key)) add(key)
        }
    }
    val observedDeletions = (base?.get("deleted") as? List<*>)?.toSet() ?: emptySet()
    deleted.removeAll { key ->
        key in observedDeletions && here.containsKey(key) && !before.containsKey(key)
    }

    for ((key, localEntry) in here) {
        if (key in deleted) continue
        val old = before[key]
        val saved = there[key]
        val localMeta = localEntry["metadata"] as? Map<*, *> ?: continue
        if (saved == null) {
            val id = localMeta["id"]
            val idAlreadyUsed = there.values.any { (it["metadata"] as? Map<*, *>)?.get("id") == id }
            if (old == null && !idAlreadyUsed) {
                there[key] = localEntry
            }
            continue
        }
        if (old == null || stremioConfigurationsEqual(localEntry, old)) continue

        val metadata = LinkedHashMap<String, Any?>().apply {
            val savedMeta = saved["metadata"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            for ((mk, mv) in savedMeta) {
                if (mk is String) put(mk, mv)
            }
        }
        val oldMetadata = old["metadata"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        for ((fieldAny, localVal) in localMeta) {
            val field = fieldAny as? String ?: continue
            if (field in IMMUTABLE_META_FIELDS) continue
            if (field == "hiddenCatalogs") {
                val previous = ((oldMetadata[field] as? List<*>) ?: emptyList<Any?>()).toSet()
                val localHidden = ((localMeta[field] as? List<*>) ?: emptyList<Any?>()).toSet()
                val combined = ((metadata[field] as? List<*>) ?: emptyList<Any?>()).toMutableSet().apply {
                    removeAll(previous - localHidden)
                    addAll(localHidden - previous)
                }
                metadata[field] = combined.mapNotNull { it?.toString() }.sorted()
                continue
            }
            if (!stremioConfigurationsEqual(oldMetadata[field], localVal) &&
                stremioConfigurationsEqual(oldMetadata[field], metadata[field])
            ) {
                metadata[field] = localVal
            }
        }
        val updatedSaved = LinkedHashMap(saved)
        updatedSaved["metadata"] = metadata
        there[key] = updatedSaved
    }

    there.entries.removeAll { it.key in deleted }

    val ids = LinkedHashMap<String, String>()
    for ((key, hereVal) in here) {
        val thereVal = there[key] ?: continue
        val hereId = (hereVal["metadata"] as? Map<*, *>)?.get("id") as? String ?: continue
        val thereId = (thereVal["metadata"] as? Map<*, *>)?.get("id") as? String ?: continue
        ids[hereId] = thereId
    }

    val aliases = LinkedHashMap<String, String>()
    val remoteAliases = remote["aliases"] as? Map<*, *>
    if (remoteAliases != null) {
        for ((k, v) in remoteAliases) {
            if (k is String && v is String) aliases[k] = v
        }
    }
    val localAliases = local["aliases"] as? Map<*, *>
    if (localAliases != null) {
        for ((k, v) in localAliases) {
            if (k is String && v is String) aliases[k] = ids[v] ?: v
        }
    }
    for ((k, v) in ids) {
        if (k != v) aliases[k] = v
    }

    val validIds = there.values
        .mapNotNull { (it["metadata"] as? Map<*, *>)?.get("id") as? String }
        .toSet()
    aliases.entries.removeAll { (k, target) -> k in validIds || target !in validIds }

    val removedDefault = remote["defaultMetadataRemoved"] == true ||
        local["defaultMetadataRemoved"] == true

    val result = linkedMapOf<String, Any?>(
        "version" to 1,
        "installations" to there.values.toList(),
        "aliases" to aliases,
        "defaultMetadataRemoved" to removedDefault,
        "deleted" to deleted.sorted(),
    )
    if (there.size > 200 || JSONObject(result).toString().toByteArray(Charsets.UTF_8).size > 1024 * 1024) {
        throw IllegalArgumentException("Addon configuration is too large")
    }
    return result
}

private val IMMUTABLE_META_FIELDS = setOf("id", "urlDigest", "createdAt", "revision")
