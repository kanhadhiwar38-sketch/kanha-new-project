/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/stremio/stremio_manager.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.nuvio.StremioNuvioHints
import com.example.core.provider.RegistryProfileSourcesBridge
import com.example.core.provider.SourcesLockedException
import com.example.core.reading.manga_translation.AndroidMangaTranslationSecureStorage
import com.example.core.reading.manga_translation.MangaTranslationSecureStorage
import com.example.core.repository.StremioManagerBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import java.net.URI
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Secret storage for configured addon base URLs.
 *
 * URLs can carry debrid keys or account tokens, so they never go into Hive,
 * logs, or unencrypted exports.
 */
interface StremioSecretStore {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
    suspend fun delete(key: String)
}

class StremioSecureStore(
    private val storage: MangaTranslationSecureStorage = AndroidMangaTranslationSecureStorage(),
) : StremioSecretStore {
    override suspend fun read(key: String): String? = storage.read(key)
    override suspend fun write(key: String, value: String) = storage.write(key, value)
    override suspend fun delete(key: String) = storage.delete(key)
}

class StremioInstallException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = "Stremio: $message"
}

/**
 * One installed addon. The configured URL lives in secure storage; this is
 * the public snapshot plus local state.
 */
data class StremioInstallation(
    val id: String,
    val name: String,
    val version: String,
    val manifestId: String,
    val types: List<String>,
    val idPrefixes: List<String>,
    val resources: List<StremioResourceDescriptor>,
    val catalogs: List<StremioCatalog>,
    val enabled: Boolean,
    val revision: Int,
    val createdAt: Long,
    val urlDigest: String,
    val description: String? = null,
    val logo: String? = null,
    val position: Int? = null,
    val hiddenCatalogs: List<String> = emptyList(),
    val configurationUrl: String? = null,
    val configurable: Boolean = false,
) {
    fun isCatalogVisible(type: String, catalogId: String): Boolean {
        val serialized = JSONArray(listOf(type, catalogId)).toString()
        return serialized !in hiddenCatalogs
    }

    fun supports(resource: String): Boolean = resources.any { it.name == resource }

    fun resource(name: String): StremioResourceDescriptor? =
        resources.firstOrNull { it.name == name }

    fun accepts(type: String, itemId: String, resourceName: String = "stream"): Boolean {
        if (types.isNotEmpty() && !types.contains(type)) return false
        val specific = resource(resourceName) ?: return true
        if (!specific.acceptsType(type)) return false
        return specific.acceptsId(itemId) &&
            (idPrefixes.isEmpty() || idPrefixes.any { itemId.startsWith(it) })
    }

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "version" to version,
        "manifestId" to manifestId,
        "types" to types,
        "idPrefixes" to idPrefixes,
        "resources" to resources.map { r ->
            linkedMapOf("name" to r.name, "types" to r.types, "idPrefixes" to r.idPrefixes)
        },
        "catalogs" to catalogs.map { c ->
            linkedMapOf(
                "type" to c.type,
                "id" to c.id,
                "name" to c.name,
                "extras" to c.extras.map { e ->
                    linkedMapOf(
                        "name" to e.name,
                        "isRequired" to e.isRequired,
                        "options" to e.options,
                    )
                },
            )
        },
        "enabled" to enabled,
        "revision" to revision,
        "createdAt" to createdAt,
        "urlDigest" to urlDigest,
        "description" to description,
        "logo" to logo,
        "position" to position,
        "hiddenCatalogs" to hiddenCatalogs,
        "configurationUrl" to configurationUrl,
        "configurable" to configurable,
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(json: Map<String, Any?>): StremioInstallation {
            val resources = (json["resources"] as? List<*>).orEmpty()
                .mapNotNull { raw ->
                    val r = raw as? Map<*, *> ?: return@mapNotNull null
                    val name = r["name"] as? String ?: return@mapNotNull null
                    StremioResourceDescriptor(
                        name = name,
                        types = (r["types"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                        idPrefixes = (r["idPrefixes"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                    )
                }
            val catalogs = (json["catalogs"] as? List<*>).orEmpty()
                .mapNotNull { raw ->
                    val c = raw as? Map<*, *> ?: return@mapNotNull null
                    val type = c["type"] as? String ?: return@mapNotNull null
                    val cid = c["id"] as? String ?: return@mapNotNull null
                    val cname = c["name"] as? String ?: return@mapNotNull null
                    val extras = (c["extras"] as? List<*>).orEmpty().mapNotNull { eraw ->
                        val e = eraw as? Map<*, *> ?: return@mapNotNull null
                        val ename = e["name"] as? String ?: return@mapNotNull null
                        StremioExtra(
                            name = ename,
                            isRequired = e["isRequired"] == true,
                            options = (e["options"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                        )
                    }
                    StremioCatalog(type = type, id = cid, name = cname, extras = extras)
                }
            return StremioInstallation(
                id = json["id"] as String,
                name = json["name"] as String,
                version = json["version"] as String,
                manifestId = json["manifestId"] as String,
                types = (json["types"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                idPrefixes = (json["idPrefixes"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                resources = resources,
                catalogs = catalogs,
                enabled = json["enabled"] != false,
                revision = (json["revision"] as? Number)?.toInt() ?: 0,
                createdAt = (json["createdAt"] as? Number)?.toLong() ?: 0L,
                urlDigest = json["urlDigest"] as? String ?: "",
                description = json["description"] as? String,
                logo = json["logo"] as? String,
                position = (json["position"] as? Number)?.toInt(),
                hiddenCatalogs = (json["hiddenCatalogs"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                configurationUrl = json["configurationUrl"] as? String,
                configurable = json["configurable"] == true,
            )
        }
    }
}

private class CachedEntry(
    val value: Any?,
    val expiresAtMs: Long,
)

/**
 * Owns installed Stremio addons, their secrets, bounded caches, and request
 * coalescing. The protocol client stays HTTP-only.
 */
class StremioManager(
    client: StremioClient? = null,
    secrets: StremioSecretStore? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    val manifestTtlMs: Long = 15L * 60_000L,
    val metaTtlMs: Long = 5L * 60_000L,
    val streamsTtlMs: Long = 30_000L,
    val maxCacheEntries: Int = 200,
    private val boxProvider: (() -> SafeBox)? = null,
    internal val profiles: RegistryProfileSourcesBridge? = null,
    internal val ownersLookup: ((namespace: String, id: String) -> List<String>)? = null,
    private val isVisibleForProfile: ((namespace: String, id: String, profileId: String) -> Boolean)? = null,
    private val isOffForProfile: ((namespace: String, id: String, profileId: String) -> Boolean)? = null,
) : StremioManagerBridge {

    internal val client: StremioClient = client ?: StremioClient()
    private val secrets: StremioSecretStore = secrets ?: StremioSecureStore()

    private val initMutex = Mutex()
    private val writeMutex = Mutex()
    private val cacheLock = Any()

    @Volatile
    private var box: SafeBox? = boxProvider?.invoke()

    @Volatile
    private var initialized = false

    private var sequence = 0
    private var localRevision = 0
    private val _revisionFlow = MutableStateFlow(0)
    val revisionFlow: StateFlow<Int> = _revisionFlow.asStateFlow()

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    internal val installationsMap = LinkedHashMap<String, StremioInstallation>()
    internal val aliasesMap = LinkedHashMap<String, String>()
    private val cache = LinkedHashMap<String, CachedEntry>()
    private val inflight = HashMap<String, CompletableDeferred<Any?>>()

    @Volatile
    private var observedProfileRevision: Int? = profiles?.revision

    val isInitialized: Boolean
        get() = initialized

    override val revision: Int
        get() = localRevision + (profiles?.revision ?: 0)

    val cacheSize: Int
        get() = synchronized(cacheLock) { cache.size }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        _revisionFlow.value = revision
        for (listener in listeners) {
            listener()
        }
    }

    internal suspend fun requireBox(): SafeBox {
        init()
        return box!!
    }

    internal suspend fun <T> write(operation: suspend () -> T): T = writeMutex.withLock {
        init()
        operation()
    }

    internal fun configurationChanged() {
        synchronized(cacheLock) { cache.clear() }
        localRevision++
        notifyListeners()
    }

    internal fun bumpRevision() {
        localRevision++
        notifyListeners()
    }

    val installations: List<StremioInstallation>
        get() = installationsFor(null)

    internal fun installationsFor(profileId: String?): List<StremioInstallation> {
        val p = profiles
        if (p != null) {
            val currentProfRev = p.revision
            if (observedProfileRevision != currentProfRev) {
                observedProfileRevision = currentProfRev
                synchronized(cacheLock) { cache.clear() }
                localRevision++
            }
        }
        val list = installationsMap.values
            .filter { item ->
                if (p == null || item.id == DEFAULT_METADATA_ID) {
                    true
                } else if (profileId == null) {
                    p.isVisible(NS_STREMIO, item.id)
                } else {
                    isVisibleForProfile?.invoke(NS_STREMIO, item.id, profileId)
                        ?: p.isVisible(NS_STREMIO, item.id)
                }
            }
            .map { item ->
                val isOff = when {
                    p == null -> false
                    profileId == null -> p.isOff(NS_STREMIO, item.id)
                    else -> isOffForProfile?.invoke(NS_STREMIO, item.id, profileId)
                        ?: p.isOff(NS_STREMIO, item.id)
                }
                if (isOff) item.copy(enabled = false) else item
            }
            .sortedWith { a, b ->
                val byOrder = (a.position?.toLong() ?: a.createdAt)
                    .compareTo(b.position?.toLong() ?: b.createdAt)
                if (byOrder != 0) byOrder else a.id.compareTo(b.id)
            }
        return list.toList()
    }

    override val enabled: List<StremioInstallation>
        get() = installations.filter { it.enabled }

    fun byId(id: String): StremioInstallation? = installationsMap[aliasesMap[id] ?: id]

    fun canOpen(ref: StremioRef, revision: Int? = null): Boolean {
        if (isVerifiedStremioId(ref.itemId)) return true
        val origin = byId(ref.installationId)
        return origin != null &&
            origin.enabled &&
            (revision == null || origin.revision == revision)
    }

    suspend fun init() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            val b = box ?: (boxProvider?.invoke() ?: openBoxSafely(BOX_NAME)).also { box = it }
            installationsMap.clear()
            for (key in b.keys) {
                if (key == DEFAULT_METADATA_REMOVED_KEY || key == ALIASES_KEY) continue
                @Suppress("UNCHECKED_CAST")
                val raw = b.get(key) as? Map<String, Any?> ?: continue
                val installation = StremioInstallation.fromJson(raw)
                installationsMap[installation.id] = installation
            }
            aliasesMap.clear()
            val rawAliases = b.get(ALIASES_KEY) as? Map<*, *>
            if (rawAliases != null) {
                for ((k, v) in rawAliases) {
                    if (k is String && v is String) aliasesMap[k] = v
                }
            }
            initialized = true
        }
    }

    suspend fun ensureDefaultMetadata() = write { ensureDefaultMetadataInternal() }

    internal suspend fun ensureDefaultMetadataInternal() {
        init()
        val b = box!!
        val removedFlag = (b.get(DEFAULT_METADATA_REMOVED_KEY) as? Map<*, *>)?.get("removed") == true
        if (removedFlag) return
        val current = installationsMap[DEFAULT_METADATA_ID]
        if (installationsMap.values.any {
                it.manifestId == "com.linvo.cinemeta" && it.id != DEFAULT_METADATA_ID
            } || (current != null && current.catalogs.size != 2)
        ) {
            return
        }
        val year = Calendar.getInstance().apply { timeInMillis = clockMs() }.get(Calendar.YEAR)
        val extras = listOf(StremioExtra(name = "search"), StremioExtra(name = "skip"))
        val yearExtras = listOf(
            StremioExtra(name = "genre", isRequired = true, options = listOf(year.toString())),
            StremioExtra(name = "skip"),
        )
        val catalogs = buildList {
            for (t in listOf("movie", "series")) {
                add(StremioCatalog(type = t, id = "top", name = "Popular", extras = extras))
            }
            for (t in listOf("movie", "series")) {
                add(StremioCatalog(type = t, id = "year", name = "New", extras = yearExtras))
            }
            for (t in listOf("movie", "series")) {
                add(
                    StremioCatalog(
                        type = t,
                        id = "imdbRating",
                        name = "Featured",
                        extras = listOf(StremioExtra(name = "skip")),
                    ),
                )
            }
        }
        val item = fromManifest(
            id = DEFAULT_METADATA_ID,
            manifest = StremioManifest(
                id = "com.linvo.cinemeta",
                name = "Cinemeta",
                version = "3.0.0",
                description = "Movie and series catalogues and metadata",
                types = listOf("movie", "series"),
                idPrefixes = listOf("tt"),
                resources = listOf(
                    StremioResourceDescriptor(name = "catalog"),
                    StremioResourceDescriptor(name = "meta"),
                ),
                catalogs = catalogs,
            ),
            digest = digest(URI(DEFAULT_METADATA_URL)),
            createdAt = current?.createdAt ?: 0L,
            revision = (current?.revision ?: -1) + 1,
            enabled = current?.enabled ?: true,
        ).copy(
            position = current?.position,
            hiddenCatalogs = current?.hiddenCatalogs ?: emptyList(),
        )
        b.put(item.id, item.toJson())
        installationsMap[item.id] = item
        bumpRevision()
    }

    suspend fun install(rawUrl: String): StremioInstallation = write {
        requireOwnList()
        init()
        val base = normalize(rawUrl)
        val d = digest(base)
        val existing = installationsMap.values.firstOrNull { it.urlDigest == d }
        if (existing != null) {
            val p = profiles
            if (p != null && !isVisible(existing)) {
                p.addOwner(NS_STREMIO, existing.id, alreadyOnDevice = true)
                return@write existing
            }
            throw StremioInstallException("addon is already installed")
        }
        val manifest = client.manifest(base)
        val id = "stremio_${clockMs() * 1000L}_${sequence++}"
        val installation = fromManifest(
            id = id,
            manifest = manifest,
            digest = d,
            createdAt = clockMs(),
            revision = 0,
            enabled = true,
        )
        writeSecret(id, base)
        try {
            box!!.put(id, installation.toJson())
        } catch (t: Throwable) {
            deleteSecret(id)
            throw t
        }
        installationsMap[id] = installation
        profiles?.addOwner(NS_STREMIO, id, alreadyOnDevice = false)
        synchronized(cacheLock) { cache.clear() }
        store("m|$id|0", manifest, manifestTtlMs)
        bumpRevision()
        installation
    }

    suspend fun configure(idRaw: String, rawUrl: String): StremioInstallation = write {
        init()
        val current = requireInstallation(idRaw)
        val id = current.id
        val base = normalize(rawUrl)
        val d = digest(base)
        if (installationsMap.values.any { it.id != id && it.urlDigest == d }) {
            throw StremioInstallException("addon is already installed")
        }
        val manifest = client.manifest(base)
        val oldSecret = readSecret(id)
        writeSecret(id, base)
        val updated = fromManifest(
            id = id,
            manifest = manifest,
            digest = d,
            createdAt = current.createdAt,
            revision = current.revision + 1,
            enabled = current.enabled,
        )
        val orderedUpdate = updated.copy(
            position = current.position,
            hiddenCatalogs = current.hiddenCatalogs,
        )
        try {
            box!!.put(id, orderedUpdate.toJson())
        } catch (t: Throwable) {
            if (oldSecret != null) {
                writeSecretValue(id, oldSecret)
            } else {
                deleteSecret(id)
            }
            throw t
        }
        installationsMap[id] = orderedUpdate
        invalidate(id)
        store("m|$id|${updated.revision}", manifest, manifestTtlMs)
        bumpRevision()
        orderedUpdate
    }

    suspend fun move(idRaw: String, direction: Int) = write {
        init()
        val id = aliasesMap[idRaw] ?: idRaw
        val ordered = installations.toMutableList()
        val index = ordered.indexOfFirst { it.id == id }
        val target = index + direction
        if (index < 0 || target < 0 || target >= ordered.size) return@write
        val item = ordered.removeAt(index)
        ordered.add(target, item)
        val updates = LinkedHashMap<String, Any?>(ordered.size)
        val changed = ArrayList<StremioInstallation>(ordered.size)
        for (i in ordered.indices) {
            val entry = ordered[i].copy(position = i)
            updates[entry.id] = entry.toJson()
            changed.add(entry)
        }
        box!!.putAll(updates)
        for (entry in changed) {
            installationsMap[entry.id] = entry
        }
        bumpRevision()
    }

    suspend fun setCatalogVisible(
        idRaw: String,
        type: String,
        catalogId: String,
        visible: Boolean,
    ) = write {
        init()
        val current = requireInstallation(idRaw)
        val id = current.id
        if (current.catalogs.none { it.type == type && it.id == catalogId }) {
            throw StremioInstallException("catalogue is unavailable")
        }
        if (current.isCatalogVisible(type, catalogId) == visible) return@write
        val hidden = current.hiddenCatalogs.toMutableSet()
        val key = JSONArray(listOf(type, catalogId)).toString()
        if (visible) hidden.remove(key) else hidden.add(key)
        val updated = current.copy(hiddenCatalogs = hidden.toList())
        box!!.put(id, updated.toJson())
        installationsMap[id] = updated
        bumpRevision()
    }

    suspend fun setEnabled(idRaw: String, enabled: Boolean) = write {
        requireOwnList()
        init()
        val current = requireInstallation(idRaw)
        val id = current.id
        var targetEnabled = enabled
        val p = profiles
        if (p != null && id != DEFAULT_METADATA_ID) {
            p.setOff(NS_STREMIO, id, !targetEnabled)
            targetEnabled = p.anyOn(NS_STREMIO, id)
        }
        if (current.enabled == targetEnabled) {
            bumpRevision()
            return@write
        }
        val updated = current.copy(
            enabled = targetEnabled,
            revision = current.revision + 1,
            position = current.position,
            hiddenCatalogs = current.hiddenCatalogs,
        )
        box!!.put(id, updated.toJson())
        installationsMap[id] = updated
        invalidate(id)
        bumpRevision()
    }

    fun openLinks(
        ref: StremioRef,
        inlineStreams: List<StremioStream> = emptyList(),
        activeLimit: Int = 4,
        includeNuvio: Boolean = false,
        nuvioHints: StremioNuvioHints? = null,
    ): StremioLinkSession = StremioLinkSession.start(
        manager = this,
        ref = ref,
        inlineStreams = inlineStreams,
        activeLimit = activeLimit,
        includeNuvio = includeNuvio,
        nuvioHints = nuvioHints,
    )

    suspend fun remove(idRaw: String) = write {
        requireOwnList()
        init()
        val installation = requireInstallation(idRaw)
        val id = installation.id
        val p = profiles
        if (p != null &&
            id != DEFAULT_METADATA_ID &&
            !p.removeOwner(NS_STREMIO, id)
        ) {
            bumpRevision()
            return@write
        }
        val b = box!!
        if (id == DEFAULT_METADATA_ID || installation.manifestId == "com.linvo.cinemeta") {
            b.put(DEFAULT_METADATA_REMOVED_KEY, mapOf("removed" to true))
        }
        b.delete(id)
        deleteSecret(id)
        installationsMap.remove(id)
        aliasesMap.entries.removeAll { (alias, target) -> alias == id || target == id }
        b.put(ALIASES_KEY, HashMap(aliasesMap))
        invalidate(id)
        bumpRevision()
    }

    suspend fun baseUri(idRaw: String): URI? {
        val id = aliasesMap[idRaw] ?: idRaw
        val secret = readSecret(id)
        if (secret == null && id == DEFAULT_METADATA_ID) {
            return URI(DEFAULT_METADATA_URL)
        }
        return secret?.let { runCatching { URI(it) }.getOrNull() }
    }

    suspend fun manifest(id: String): StremioManifest {
        val installation = installed(id)
        val key = "m|$id|${installation.revision}"
        val cached = cacheEntry(key)
        if (cached != null) return cached.value as StremioManifest
        return coalesce(key) {
            val manifest = client.manifest(base(id))
            store(key, manifest, manifestTtlMs)
            manifest
        }
    }

    suspend fun catalog(
        id: String,
        type: String,
        catalogId: String,
        search: String? = null,
        skip: Int? = null,
        genre: String? = null,
        forceRefresh: Boolean = false,
    ): StremioCatalogPage {
        val installation = installed(id)
        val key = "c|$id|${installation.revision}|$type|$catalogId|" +
            "${search ?: ""}|${skip ?: ""}|${genre ?: ""}"
        val cached = cacheEntry(key)
        if (!forceRefresh && cached != null) {
            return cached.value as StremioCatalogPage
        }
        return coalesce(key) {
            val page = client.catalog(
                base = base(id),
                type = type,
                catalogId = catalogId,
                search = search,
                skip = skip,
                genre = genre,
            )
            store(key, page, 5L * 60_000L)
            page
        }
    }

    suspend fun meta(
        id: String,
        type: String,
        itemId: String,
    ): StremioMeta? {
        val installation = installed(id)
        val key = "t|$id|${installation.revision}|$type|$itemId"
        val cached = cacheEntry(key)
        if (cached != null) return cached.value as StremioMeta?
        return coalesce(key) {
            val meta = client.meta(base(id), type = type, id = itemId)
            store(key, meta, metaTtlMs)
            meta
        }
    }

    suspend fun streams(
        id: String,
        type: String,
        itemId: String,
    ): List<StremioStream> {
        val installation = installed(id)
        val key = "s|$id|${installation.revision}|$type|$itemId"
        val cached = cacheEntry(key)
        if (cached != null) {
            @Suppress("UNCHECKED_CAST")
            return cached.value as List<StremioStream>
        }
        return coalesce(key) {
            val streams = client.streams(base(id), type = type, id = itemId)
            store(key, streams, streamsTtlMs)
            streams
        }
    }

    fun rememberSubtitleStream(
        ref: StremioRef,
        url: String,
        stream: StremioStream,
    ) {
        val key = "subtitle-stream|${ref.encode()}"
        @Suppress("UNCHECKED_CAST")
        val tracks = (cacheEntry(key)?.value as? MutableMap<String, StremioStream>)
            ?: LinkedHashMap()
        tracks[url] = stream
        store(key, tracks, 2L * 3600_000L)
    }

    fun subtitleStream(ref: StremioRef, url: String): StremioStream {
        @Suppress("UNCHECKED_CAST")
        val tracks = cacheEntry("subtitle-stream|${ref.encode()}")?.value as? Map<String, StremioStream>
        return tracks?.get(url) ?: StremioStream(kind = StremioStreamKind.DIRECT, url = url)
    }

    suspend fun subtitles(
        id: String,
        type: String,
        itemId: String,
        filename: String? = null,
        videoHash: String? = null,
        videoSize: Long? = null,
    ): List<StremioSubtitle> {
        installed(id)
        val key = "u|$id|$type|$itemId|${filename ?: ""}|${videoHash ?: ""}|${videoSize ?: ""}"
        return coalesce(key) {
            client.subtitles(
                base = base(id),
                type = type,
                id = itemId,
                filename = filename,
                videoHash = videoHash,
                videoSize = videoSize,
            )
        }
    }

    private fun requireOwnList() {
        if (profiles?.isLocked == true) throw SourcesLockedException()
    }

    private fun isVisible(installation: StremioInstallation): Boolean {
        val p = profiles ?: return true
        return installation.id == DEFAULT_METADATA_ID || p.isVisible(NS_STREMIO, installation.id)
    }

    private fun requireInstallation(id: String): StremioInstallation =
        byId(id) ?: throw StremioInstallException("addon is not installed")

    private suspend fun installed(id: String): StremioInstallation {
        init()
        val installation = requireInstallation(id)
        if (!installation.enabled) throw StremioInstallException("addon is disabled")
        return installation
    }

    internal suspend fun base(id: String): URI =
        baseUri(id) ?: throw StremioInstallException("addon configuration is missing")

    internal fun normalize(rawUrl: String): URI {
        val trimmed = rawUrl.trim()
        val expanded = if (trimmed.startsWith("stremio://")) {
            "https://${trimmed.removePrefix("stremio://")}"
        } else {
            trimmed
        }
        val uri = runCatching { URI(expanded) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT)
        if (uri == null ||
            (scheme != "https" && scheme != "http") ||
            uri.host.isNullOrBlank() ||
            !uri.userInfo.isNullOrEmpty() ||
            !uri.query.isNullOrEmpty() ||
            !uri.fragment.isNullOrEmpty()
        ) {
            throw StremioInstallException("invalid addon URL")
        }
        var path = (uri.rawPath ?: "").trimEnd('/')
        if (path.endsWith("/manifest.json")) {
            path = path.substring(0, path.length - "/manifest.json".length)
        }
        val normalizedPath = if (path.isEmpty()) "" else path
        return URI(scheme, null, uri.host, uri.port, normalizedPath, null, null)
    }

    internal fun digest(base: URI): String = MessageDigest.getInstance("SHA-256")
        .digest(base.toString().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    internal fun fromManifest(
        id: String,
        manifest: StremioManifest,
        digest: String,
        createdAt: Long,
        revision: Int,
        enabled: Boolean,
    ): StremioInstallation = StremioInstallation(
        id = id,
        name = manifest.name,
        version = manifest.version,
        manifestId = manifest.id,
        types = manifest.types,
        idPrefixes = manifest.idPrefixes,
        resources = manifest.resources,
        catalogs = manifest.catalogs,
        enabled = enabled,
        revision = revision,
        createdAt = createdAt,
        urlDigest = digest,
        description = manifest.description,
        logo = manifest.logo,
        configurationUrl = manifest.configurationUrl?.toString(),
        configurable = manifest.configurable,
    )

    internal suspend fun readSecret(id: String): String? =
        secrets.read("$SECRET_PREFIX$id")

    internal suspend fun writeSecret(id: String, base: URI) =
        writeSecretValue(id, base.toString())

    internal suspend fun writeSecretValue(id: String, value: String) =
        secrets.write("$SECRET_PREFIX$id", value)

    internal suspend fun deleteSecret(id: String) =
        secrets.delete("$SECRET_PREFIX$id")

    private fun cacheEntry(key: String): CachedEntry? = synchronized(cacheLock) {
        val entry = cache[key] ?: return null
        if (entry.expiresAtMs <= clockMs()) {
            cache.remove(key)
            return null
        }
        entry
    }

    private fun store(key: String, value: Any?, ttlMs: Long) {
        synchronized(cacheLock) {
            cache[key] = CachedEntry(value, clockMs() + ttlMs)
            while (cache.size > maxCacheEntries) {
                val eldest = cache.keys.firstOrNull() ?: break
                cache.remove(eldest)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> coalesce(key: String, body: suspend () -> T): T {
        val existing: CompletableDeferred<Any?>?
        val owned: CompletableDeferred<Any?>?
        synchronized(cacheLock) {
            existing = inflight[key]
            if (existing != null) {
                owned = null
            } else {
                owned = CompletableDeferred()
                inflight[key] = owned
            }
        }
        if (existing != null) return existing.await() as T
        return try {
            val result = body()
            owned!!.complete(result)
            result
        } catch (e: CancellationException) {
            owned!!.cancel(e)
            throw e
        } catch (t: Throwable) {
            owned!!.completeExceptionally(t)
            throw t
        } finally {
            synchronized(cacheLock) {
                if (inflight[key] === owned) inflight.remove(key)
            }
        }
    }

    private fun invalidate(id: String) {
        synchronized(cacheLock) {
            cache.keys.removeAll { key ->
                val parts = key.split('|')
                parts.size > 1 && parts[1] == id
            }
        }
    }

    companion object {
        const val BOX_NAME = "stremio_installations"
        const val NS_STREMIO = "stremio"
        const val DEFAULT_PROFILE_ID = "default"
        const val DEFAULT_METADATA_ID = "stremio_cinemeta"
        const val DEFAULT_METADATA_URL = "https://v3-cinemeta.strem.io"
        internal const val SECRET_PREFIX = "stremio:addon:"
        internal const val ALIASES_KEY = "__aliases__"
        internal const val DEFAULT_METADATA_REMOVED_KEY = "__default_metadata_removed__"
    }
}
