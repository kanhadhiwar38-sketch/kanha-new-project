/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/profiles/profile_sources.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.provider.CsProfileSourcesBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

typealias SourcesLockedException = com.example.core.provider.SourcesLockedException

const val SOURCES_LOCKED_MESSAGE: String = "This profile uses the main profile's sources."

/**
 * Which profile has which source switched on (`lib/core/profiles/profile_sources.dart`).
 *
 * Implements [CsProfileSourcesBridge] so every extension & repo manager consumes
 * [ProfileSources] directly via [com.example.core.di.sl].
 */
class ProfileSources(
    private val activeProfileId: () -> String,
) : CsProfileSourcesBridge {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)
    val revisionFlow: StateFlow<Int> = _revision.asStateFlow()

    override val revision: Int
        get() = _revision.value

    private val views = ConcurrentHashMap<String, Map<String, List<String>>>()
    private val writeMutex = Mutex()

    @Volatile
    private var isRestoring: Boolean = false

    val activeProfile: String
        get() = activeProfileId()

    /** Call after the profile is switched. */
    fun profileChanged() {
        _revision.value += 1
    }

    fun usesPrimary(profileId: String): Boolean {
        if (profileId == kDefaultProfileId || profileId == kGuestProfileId) return false
        return (box["uses:$profileId"] as? Boolean) ?: true
    }

    suspend fun setUsesPrimary(profileId: String, value: Boolean) {
        if (profileId == kDefaultProfileId) return
        val changed = usesPrimary(profileId) != value
        box.put("uses:$profileId", value)
        if (changed) {
            box.delete("banner:$profileId")
        }
        _revision.value += 1
    }

    val bannerDismissed: Boolean
        get() = box["banner:$activeProfile"] == true

    suspend fun dismissBanner() {
        box.put("banner:$activeProfile", true)
        _revision.value += 1
    }

    override fun effective(): String = effective(null)

    fun effective(profileId: String? = null): String {
        val id = profileId ?: activeProfile
        if (id == kGuestProfileId) return kDefaultProfileId
        return if (usesPrimary(id)) kDefaultProfileId else id
    }

    override val isLocked: Boolean
        get() = usesPrimary(activeProfile)

    private fun readRecord(name: String): MutableMap<String, MutableList<String>> {
        val raw = box[name] as? Map<*, *> ?: return LinkedHashMap()
        val out = LinkedHashMap<String, MutableList<String>>(raw.size)
        for ((k, v) in raw) {
            val list = (v as? List<*>)?.map { it.toString() }?.toMutableList() ?: continue
            out[k.toString()] = list
        }
        return out
    }

    private fun view(name: String): Map<String, List<String>> =
        views.getOrPut(name) { readRecord(name) }

    private fun putRaw(name: String, value: Any?) {
        views.remove(name)
        box.put(name, value)
    }

    private fun writeRecord(name: String, data: Map<String, List<String>>) {
        putRaw(name, data)
        _revision.value += 1
    }

    private fun canonicalNs(namespace: String): String = when (namespace) {
        "csRepo" -> NS_CS_REPO
        "ani_repo" -> NS_ANI_REPO
        "mihon_repo" -> NS_MIHON_REPO
        "mg_repo" -> NS_MG_REPO
        "lnr_repo" -> NS_LNR_REPO
        "nuvio_repo" -> NS_NUVIO_REPO
        else -> namespace
    }

    fun owners(namespace: String, key: String): List<String> {
        val ns = canonicalNs(namespace)
        val v = view("owners:$ns")[key]
        return if (v.isNullOrEmpty()) listOf(kDefaultProfileId) else v
    }

    override fun isVisible(namespace: String, id: String): Boolean =
        isVisible(namespace, id, null)

    fun isVisible(namespace: String, key: String, profileId: String? = null): Boolean =
        effective(profileId) in owners(namespace, key)

    suspend fun <T> restoring(body: suspend () -> T): T {
        isRestoring = true
        return try {
            body()
        } finally {
            isRestoring = false
        }
    }

    override suspend fun addOwner(namespace: String, id: String, alreadyOnDevice: Boolean) {
        if (isRestoring) return
        val ns = canonicalNs(namespace)
        val me = effective()
        writeMutex.withLock {
            val data = readRecord("owners:$ns")
            val current = data[id]
                ?: if (alreadyOnDevice) mutableListOf(kDefaultProfileId) else mutableListOf()
            if (data.containsKey(id) && me in current) return@withLock
            data[id] = (current + me).distinct().toMutableList()
            writeRecord("owners:$ns", data)
        }
    }

    override suspend fun removeOwner(namespace: String, id: String): Boolean {
        val ns = canonicalNs(namespace)
        val me = effective()
        return writeMutex.withLock {
            val data = readRecord("owners:$ns")
            val left = (data[id] ?: listOf(kDefaultProfileId))
                .filter { it != me }
                .toMutableList()
            val off = readRecord("off:$ns")
            if (left.isEmpty()) {
                data.remove(id)
                off.remove(id)
            } else {
                data[id] = left
                off[id]?.remove(me)
            }
            putRaw("off:$ns", off)
            writeRecord("owners:$ns", data)
            left.isEmpty()
        }
    }

    fun ownedOf(namespace: String, all: Iterable<String>): List<String> =
        all.filter { isVisible(namespace, it) }

    suspend fun dropKey(namespace: String, key: String) = writeMutex.withLock {
        val ns = canonicalNs(namespace)
        val ownersMap = readRecord("owners:$ns").apply { remove(key) }
        val offMap = readRecord("off:$ns").apply { remove(key) }
        putRaw("off:$ns", offMap)
        writeRecord("owners:$ns", ownersMap)
    }

    override fun isOff(namespace: String, id: String): Boolean =
        isOff(namespace, id, null)

    fun isOff(namespace: String, key: String, profileId: String? = null): Boolean =
        effective(profileId) in (view("off:${canonicalNs(namespace)}")[key] ?: emptyList())

    override suspend fun setOff(namespace: String, id: String, off: Boolean) {
        val ns = canonicalNs(namespace)
        val me = effective()
        writeMutex.withLock {
            val data = readRecord("off:$ns")
            val set = LinkedHashSet(data[id] ?: emptyList())
            if (off) set.add(me) else set.remove(me)
            if (set.isEmpty()) {
                data.remove(id)
            } else {
                data[id] = set.toMutableList()
            }
            writeRecord("off:$ns", data)
        }
    }

    override fun anyOn(namespace: String, id: String): Boolean {
        val off = view("off:${canonicalNs(namespace)}")[id] ?: emptyList()
        return owners(namespace, id).any { it !in off }
    }

    fun exportLists(): Map<String, Any?> {
        fun pick(prefix: String): Map<String, Map<String, List<String>>> {
            val out = LinkedHashMap<String, Map<String, List<String>>>()
            for (ns in BACKED_UP) {
                val rec = readRecord("$prefix:$ns")
                if (rec.isNotEmpty()) out[ns] = rec
            }
            return out
        }

        val usesMap = LinkedHashMap<String, Boolean>()
        for (k in box.keys) {
            if (k.startsWith("uses:")) {
                val v = box[k]
                if (v is Boolean) {
                    usesMap[k.removePrefix("uses:")] = v
                }
            }
        }
        return linkedMapOf(
            "version" to 1,
            "uses" to usesMap,
            "owners" to pick("owners"),
            "off" to pick("off"),
        )
    }

    suspend fun importLists(raw: Map<*, *>) = writeMutex.withLock {
        val version = (raw["version"] as? Number)?.toInt()
        if (version != 1) return@withLock

        val uses = raw["uses"] as? Map<*, *>
        if (uses != null) {
            for ((k, v) in uses) {
                if (k !is String || v !is Boolean) continue
                if (k == kDefaultProfileId) continue
                if (!box.containsKey("uses:$k")) {
                    box.put("uses:$k", v)
                }
            }
        }

        for (prefix in listOf("owners", "off")) {
            val section = raw[prefix] as? Map<*, *> ?: continue
            for (ns in BACKED_UP) {
                val incoming = section[ns] as? Map<*, *> ?: continue
                if (incoming.isEmpty()) continue
                val local = readRecord("$prefix:$ns")
                for ((k, v) in incoming) {
                    if (k !is String || v !is List<*>) continue
                    val ids = v.filterIsInstance<String>().filter { it.isNotEmpty() }
                    if (ids.isEmpty()) continue
                    val merged = LinkedHashSet(local[k] ?: emptyList()).apply { addAll(ids) }
                    local[k] = merged.toMutableList()
                }
                putRaw("$prefix:$ns", local)
            }
        }
        _revision.value += 1
    }

    suspend fun forgetProfile(profileId: String) = writeMutex.withLock {
        for (ns in ALL_NAMESPACES) {
            for (prefix in listOf("owners", "off")) {
                val data = readRecord("$prefix:$ns")
                for (key in data.keys.toList()) {
                    val remaining = data[key]?.filter { it != profileId }?.toMutableList() ?: mutableListOf()
                    if (remaining.isEmpty() && prefix == "off") {
                        data.remove(key)
                    } else {
                        data[key] = remaining
                    }
                }
                putRaw("$prefix:$ns", data)
            }
        }
        box.delete("uses:$profileId")
        box.delete("banner:$profileId")
        _revision.value += 1
    }

    companion object {
        const val BOX_NAME: String = "profile_sources"

        const val NS_JS: String = "js"
        const val NS_REPO: String = "repo"
        const val NS_STREMIO: String = "stremio"
        const val NS_CS: String = "cs"
        const val NS_CS_REPO: String = "csrepo"
        const val NS_ANI: String = "ani"
        const val NS_ANI_REPO: String = "anirepo"
        const val NS_MIHON: String = "mihon"
        const val NS_MIHON_REPO: String = "mihonrepo"
        const val NS_MG: String = "mg"
        const val NS_MG_REPO: String = "mgrepo"
        const val NS_LNR: String = "lnr"
        const val NS_LNR_REPO: String = "lnrrepo"
        const val NS_NUVIO: String = "nuvio"
        const val NS_NUVIO_REPO: String = "nuviorepo"

        private val BACKED_UP = listOf(
            NS_JS,
            NS_REPO,
            NS_CS,
            NS_CS_REPO,
            NS_ANI,
            NS_ANI_REPO,
            NS_MIHON,
            NS_MIHON_REPO,
            NS_MG,
            NS_MG_REPO,
            NS_LNR,
            NS_LNR_REPO,
            NS_NUVIO,
            NS_NUVIO_REPO,
        )

        private val ALL_NAMESPACES = listOf(
            NS_JS,
            NS_REPO,
            NS_STREMIO,
            NS_CS,
            NS_CS_REPO,
            NS_ANI,
            NS_ANI_REPO,
            NS_MIHON,
            NS_MIHON_REPO,
            NS_MG,
            NS_MG_REPO,
            NS_LNR,
            NS_LNR_REPO,
            NS_NUVIO,
            NS_NUVIO_REPO,
        )

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }
    }
}
