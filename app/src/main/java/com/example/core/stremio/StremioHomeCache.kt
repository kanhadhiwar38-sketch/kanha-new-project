/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_home_cache.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.di.sl
import com.example.core.models.BrowseMore
import com.example.core.models.HomeSection
import com.example.core.models.MediaItem
import com.example.core.platform.AppPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Crypto hook for [StremioHomeCache]. Wired to `TrackerRelayCrypto` once
 * `lib/core/tracker/relay/` lands; defaults to AES-256-GCM using the same
 * wire envelope (`nonce.ciphertext`).
 */
object StremioHomeCacheCryptoHooks {
    private val secureRandom = SecureRandom()

    @Volatile
    var generateKey: () -> String = {
        val bytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        bytes.toByteString().base64()
    }

    @Volatile
    var encrypt: (plain: String, key: String) -> String = { plain, key ->
        val rawKey = key.decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid cache key")
        val nonce = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, nonce))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        "${nonce.toByteString().base64()}.${encrypted.toByteString().base64()}"
    }

    @Volatile
    var decrypt: (payload: String, key: String) -> String = { payload, key ->
        val dot = payload.indexOf('.')
        require(dot > 0) { "Corrupt cache envelope" }
        val nonce = payload.substring(0, dot).decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid nonce")
        val ciphertext = payload.substring(dot + 1).decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid ciphertext")
        val rawKey = key.decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid cache key")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, nonce))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}

/**
 * Encrypted last-good Stremio home preview stored as one small atomic file per
 * scope under `<filesDir>/stremio_home_cache`.
 */
class StremioHomeCache(
    private val secrets: StremioSecretStore = StremioSecureStore(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val directory: File? = null,
) {
    private val writeMutex = Mutex()
    private val keyMutex = Mutex()

    @Volatile
    private var cachedKey: String? = null

    private fun resolveFolder(): File? = directory
        ?: sl.getOrNull<android.content.Context>()?.let { ctx ->
            AppPaths.writableAppSubdir(ctx, BOX_NAME)
        }

    private fun fileFor(id: String): File? = resolveFolder()?.let { File(it, "$id.bin") }

    private suspend fun getOrCreateKey(): String {
        cachedKey?.let { return it }
        return keyMutex.withLock {
            cachedKey?.let { return@withLock it }
            val saved = secrets.read(KEY_NAME)
            val resolved = if (saved != null) {
                saved
            } else {
                val created = StremioHomeCacheCryptoHooks.generateKey()
                secrets.write(KEY_NAME, created)
                created
            }
            cachedKey = resolved
            resolved
        }
    }

    suspend fun read(scope: String): List<HomeSection>? = withContext(Dispatchers.IO) {
        try {
            val id = digest(scope)
            val file = fileFor(id) ?: return@withContext null
            if (!file.exists()) return@withContext null
            val data = file.readText(Charsets.UTF_8)
            if (data.length > MAX_BYTES * 2) return@withContext null
            val key = getOrCreateKey()
            val now = clockMs()
            decode(data, key, id, now)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun write(scope: String, sections: List<HomeSection>) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val id = digest(scope)
                    val file = fileFor(id) ?: return@withContext
                    if (sections.isEmpty()) {
                        if (file.exists()) file.delete()
                        return@withContext
                    }
                    val at = clockMs()
                    val key = getOrCreateKey()
                    val data = encode(sections, id, at, key) ?: return@withContext
                    val parent = file.parentFile ?: return@withContext
                    if (!parent.exists()) parent.mkdirs()
                    val tmp = File("${file.path}.tmp")
                    tmp.writeText(data, Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                    evictOldest(parent)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // A cache write must never block browsing or change saved user data.
                }
            }
        }
    }

    private fun evictOldest(folder: File) {
        val files = folder.listFiles { entry -> entry.isFile && entry.name.endsWith(".bin") }
            ?.sortedBy { it.lastModified() }
            ?: return
        if (files.size <= KEEP_COUNT) return
        for (old in files.take(files.size - KEEP_COUNT)) {
            old.delete()
        }
    }

    companion object {
        const val BOX_NAME = "stremio_home_cache"
        private const val KEEP_COUNT = 8
        private const val KEY_NAME = "stremio:home-cache:key"
        private const val MAX_BYTES = 2 * 1024 * 1024
        private const val MAX_AGE_MS = 7L * 24 * 3600_000L

        fun scope(
            owner: String,
            profile: String,
            addons: Iterable<StremioInstallation>,
        ): String {
            val payload = JSONArray(
                listOf(
                    owner,
                    profile,
                    addons.map { it.toJson() },
                ),
            ).toString()
            return digest(payload)
        }

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        @Suppress("UNCHECKED_CAST")
        private fun decode(
            data: String,
            key: String,
            id: String,
            nowMs: Long,
        ): List<HomeSection>? {
            val plain = StremioHomeCacheCryptoHooks.decrypt(data, key)
            val snapshot = jsonObjectToMap(JSONObject(plain))
            val at = (snapshot["at"] as? Number)?.toLong() ?: return null
            val age = nowMs - at
            if (snapshot["scope"] != id ||
                (snapshot["version"] as? Number)?.toInt() != 1 ||
                age < 0L ||
                age > MAX_AGE_MS
            ) {
                return null
            }
            val rawSections = snapshot["sections"] as? List<*> ?: return null
            return rawSections.mapNotNull { rawSec ->
                val secMap = rawSec as? Map<*, *> ?: return@mapNotNull null
                val title = secMap["title"] as? String ?: return@mapNotNull null
                val rawItems = secMap["items"] as? List<*> ?: emptyList<Any?>()
                val items = rawItems.mapNotNull { rawItem ->
                    val itemMap = rawItem as? Map<String, Any?> ?: return@mapNotNull null
                    MediaItem.fromJson(itemMap).copy(
                        titleLogo = itemMap["titleLogo"] as? String,
                        posterShape = itemMap["posterShape"] as? String,
                        landscapePoster = itemMap["landscapePoster"] as? String,
                    )
                }
                val rawMore = secMap["more"] as? Map<*, *>
                val more = rawMore?.let {
                    val src = it["sourceId"] as? String ?: return@let null
                    val kind = it["kind"] as? String ?: return@let null
                    BrowseMore(
                        sourceId = src,
                        kind = kind,
                        categoryId = it["categoryId"] as? String,
                    )
                }
                HomeSection(title = title, items = items, more = more)
            }
        }

        private fun encode(
            sections: List<HomeSection>,
            id: String,
            atMs: Long,
            key: String,
        ): String? {
            val rows = ArrayList<Map<String, Any?>>()
            var bytes = 1024
            for (section in sections.take(100)) {
                val row = linkedMapOf<String, Any?>(
                    "title" to section.title,
                    "items" to section.items.map { item ->
                        LinkedHashMap(item.toJson()).apply {
                            put("titleLogo", item.titleLogo)
                            put("posterShape", item.posterShape)
                            put("landscapePoster", item.landscapePoster)
                        }
                    },
                    "more" to section.more?.let { m ->
                        linkedMapOf(
                            "sourceId" to m.sourceId,
                            "kind" to m.kind,
                            "categoryId" to m.categoryId,
                        )
                    },
                )
                bytes += JSONObject(row).toString().toByteArray(Charsets.UTF_8).size
                if (bytes > MAX_BYTES) break
                rows.add(row)
            }
            if (rows.isEmpty()) return null
            val snapshot = linkedMapOf<String, Any?>(
                "version" to 1,
                "scope" to id,
                "at" to atMs,
                "sections" to rows,
            )
            val encoded = JSONObject(snapshot).toString()
            if (encoded.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
            return StremioHomeCacheCryptoHooks.encrypt(encoded, key)
        }
    }
}
