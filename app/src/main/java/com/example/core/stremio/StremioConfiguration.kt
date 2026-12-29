/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_configuration.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import org.json.JSONObject

private val SAFE_ID_REGEX = Regex("^stremio_[A-Za-z0-9_-]{1,128}$")

/**
 * Configuration URLs are sensitive; callers must encrypt this before export.
 */
suspend fun StremioManager.exportConfiguration(): LinkedHashMap<String, Any?> =
    write { exportConfigurationInternal() }

private suspend fun StremioManager.exportConfigurationInternal(): LinkedHashMap<String, Any?> {
    init()
    val box = requireBox()
    val removed = (box.get(StremioManager.DEFAULT_METADATA_REMOVED_KEY) as? Map<*, *>)?.get("removed") == true
    val mainInstallations = installationsFor(StremioManager.DEFAULT_PROFILE_ID).map { item ->
        val meta = item.toJson().toMutableMap().apply { put("revision", 0) }
        linkedMapOf<String, Any?>(
            "metadata" to meta,
            "url" to base(item.id).toString(),
        )
    }
    return linkedMapOf(
        "version" to 1,
        "defaultMetadataRemoved" to removed,
        "aliases" to LinkedHashMap(aliasesMap),
        "installations" to mainInstallations,
    )
}

suspend fun StremioManager.transitionConfiguration(
    prepare: suspend (Map<String, Any?>) -> Map<String, Any?>,
    commit: suspend () -> Unit,
    rollback: suspend () -> Unit,
) = write {
    val previous = exportConfigurationInternal()
    var applied = false
    try {
        val incoming = prepare(previous)
        restoreConfigurationInternal(incoming, merge = false)
        applied = true
        if (incoming["seedDefault"] == true) ensureDefaultMetadataInternal()
        commit()
    } catch (_: Throwable) {
        if (applied) {
            runCatching { restoreConfigurationInternal(previous, merge = false) }
        }
        runCatching { rollback() }
        throw StremioInstallException("could not switch addon configuration")
    }
}

suspend fun StremioManager.restoreConfiguration(
    configuration: Map<String, Any?>,
    merge: Boolean = true,
    expectedRevision: Int? = null,
    validateOnly: Boolean = false,
) = write {
    restoreConfigurationInternal(
        configuration = configuration,
        merge = merge,
        expectedRevision = expectedRevision,
        validateOnly = validateOnly,
    )
}

@Suppress("UNCHECKED_CAST")
private suspend fun StremioManager.restoreConfigurationInternal(
    configuration: Map<String, Any?>,
    merge: Boolean = true,
    expectedRevision: Int? = null,
    validateOnly: Boolean = false,
) {
    init()
    if (expectedRevision != null && expectedRevision != revision) {
        throw StremioInstallException("addon configuration changed; retry")
    }
    val entries = configuration["installations"] as? List<*>
    val serializedSize = runCatching {
        JSONObject(configuration).toString().toByteArray(Charsets.UTF_8).size
    }.getOrElse { Int.MAX_VALUE }
    if (configuration["version"] != 1 ||
        entries == null ||
        entries.size > 200 ||
        serializedSize > 1024 * 1024
    ) {
        throw StremioInstallException("invalid addon configuration")
    }
    val box = requireBox()
    val previous = LinkedHashMap<String, Any?>(box.toMap())

    // Account sync describes the main profile's list. Replacing it must not
    // wipe addons that only another profile has.
    val others = LinkedHashMap<String, StremioInstallation>()
    if (!merge && profiles != null) {
        for ((k, v) in installationsMap) {
            if (k == StremioManager.DEFAULT_METADATA_ID) continue
            val owners = ownersLookup?.invoke(StremioManager.NS_STREMIO, k)
            if (owners != null && !owners.contains(StremioManager.DEFAULT_PROFILE_ID)) {
                others[k] = v
            }
        }
    }

    val next = if (merge) {
        LinkedHashMap(installationsMap)
    } else {
        LinkedHashMap(others)
    }
    val nextAliases = if (merge) LinkedHashMap(aliasesMap) else LinkedHashMap()
    val urls = LinkedHashMap<String, java.net.URI>()
    val mappedIds = LinkedHashMap<String, String>()

    try {
        for (raw in entries) {
            val map = raw as? Map<*, *> ?: throw IllegalArgumentException()
            val rawMeta = map["metadata"] as? Map<*, *> ?: throw IllegalArgumentException()
            val rawUrl = map["url"] as? String ?: throw IllegalArgumentException()
            val metadata = LinkedHashMap<String, Any?>()
            for ((mk, mv) in rawMeta) {
                if (mk is String) metadata[mk] = mv
            }
            val id = metadata["id"] as? String ?: throw IllegalArgumentException()
            if (!SAFE_ID_REGEX.matches(id) || mappedIds.containsKey(id)) {
                throw IllegalArgumentException()
            }
            val url = normalize(rawUrl)
            val d = digest(url)
            if (metadata["urlDigest"] != d) throw IllegalArgumentException()
            val duplicate = next.values.firstOrNull { it.urlDigest == d }
            val target = duplicate?.id ?: id
            mappedIds[id] = target
            if (target != id) nextAliases[id] = target
            val existing = next[id]
            if (existing != null && existing.urlDigest != d) {
                throw IllegalArgumentException()
            }
            metadata["id"] = target
            metadata["revision"] = (installationsMap[target]?.revision ?: -1) + 1
            val item = StremioInstallation.fromJson(metadata)
            next[target] = item
            urls[target] = url
        }

        val importedAliases = configuration["aliases"]
        if (importedAliases != null) {
            val aliasMap = importedAliases as? Map<*, *> ?: throw IllegalArgumentException()
            if (aliasMap.size > 1000) throw IllegalArgumentException()
            for ((k, v) in aliasMap) {
                val aliasKey = k as? String ?: throw IllegalArgumentException()
                val rawTarget = v as? String ?: throw IllegalArgumentException()
                val target = mappedIds[rawTarget] ?: rawTarget
                if (!next.containsKey(target) || !SAFE_ID_REGEX.matches(aliasKey)) {
                    throw IllegalArgumentException()
                }
                if (aliasKey != target) nextAliases[aliasKey] = target
            }
        }
    } catch (_: Throwable) {
        throw StremioInstallException("invalid addon configuration")
    }

    val prevRemoved = (previous[StremioManager.DEFAULT_METADATA_REMOVED_KEY] as? Map<*, *>)?.get("removed") == true
    val removed = configuration["defaultMetadataRemoved"] == true || (merge && prevRemoved)
    if (removed && !mappedIds.containsKey(StremioManager.DEFAULT_METADATA_ID)) {
        next.remove(StremioManager.DEFAULT_METADATA_ID)
        urls.remove(StremioManager.DEFAULT_METADATA_ID)
    }
    nextAliases.entries.removeAll { (key, value) ->
        next.containsKey(key) || !next.containsKey(value)
    }
    if (validateOnly) return

    val oldSecrets = LinkedHashMap<String, String?>()
    try {
        for ((id, uri) in urls) {
            oldSecrets[id] = readSecret(id)
            writeSecret(id, uri)
        }
        val payload = LinkedHashMap<String, Any?>()
        for (item in next.values) {
            payload[item.id] = item.toJson()
        }
        payload[StremioManager.ALIASES_KEY] = nextAliases
        payload[StremioManager.DEFAULT_METADATA_REMOVED_KEY] = mapOf("removed" to removed)
        box.putAll(payload)
        val deletedIds = installationsMap.keys.filter { !next.containsKey(it) }
        if (deletedIds.isNotEmpty()) {
            box.deleteAll(deletedIds)
        }
    } catch (_: Throwable) {
        for ((id, oldValue) in oldSecrets) {
            runCatching {
                if (oldValue == null) deleteSecret(id) else writeSecretValue(id, oldValue)
            }
        }
        runCatching {
            val added = next.keys.filter { !installationsMap.containsKey(it) }
            if (added.isNotEmpty()) box.deleteAll(added)
            box.putAll(previous)
        }
        throw StremioInstallException("could not save addon configuration")
    }

    val obsolete = installationsMap.keys.filter { !next.containsKey(it) }
    installationsMap.clear()
    installationsMap.putAll(next)
    aliasesMap.clear()
    aliasesMap.putAll(nextAliases)
    configurationChanged()

    for (id in obsolete) {
        runCatching { deleteSecret(id) }
    }
}
