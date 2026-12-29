/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/backup_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import android.util.Log
import com.example.core.nuvio.NuvioManager
import com.example.core.nuvio.NuvioSettingsLayoutLoader
import com.example.core.stremio.StremioBackup
import com.example.core.stremio.StremioBackupCipher
import com.example.core.stremio.StremioBackupException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class RestoreReport(
    val restored: Set<BackupBundle>,
    val failures: List<String>,
) {
    val hasFailures: Boolean
        get() = failures.isNotEmpty()
}

class BackupService(
    private val sources: SourcesBackup,
    private val library: LibraryBackup,
    private val settings: SettingsBackup,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val authorizeCallback: (suspend () -> Unit)? = null,
    private val stremio: (() -> StremioBackup)? = null,
    private val notifications: NotificationsBackup? = null,
    private val nuvio: NuvioManager? = null,
    private val nuvioSettingsLayout: NuvioSettingsLayoutLoader? = null,
) {
    @Volatile
    private var authorized: Boolean = false

    suspend fun authorize() {
        authorized = false
        authorizeCallback?.invoke()
        authorized = true
    }

    @Suppress("UNCHECKED_CAST")
    fun build(bundles: Set<BackupBundle>): MutableMap<String, Any?> {
        if (authorizeCallback != null && !authorized) {
            throw IllegalStateException(
                "Profile authorization is required before exporting a backup",
            )
        }
        authorized = false
        val out = LinkedHashMap<BackupBundle, Map<String, Any?>>()
        if (BackupBundle.SOURCES in bundles) {
            out[BackupBundle.SOURCES] = sources.build()
        }
        if (BackupBundle.LIBRARY in bundles) {
            out[BackupBundle.LIBRARY] = library.build()
        }
        if (BackupBundle.SETTINGS in bundles) {
            out[BackupBundle.SETTINGS] = settings.build()
        }
        if (BackupBundle.NOTIFICATIONS in bundles && notifications != null) {
            out[BackupBundle.NOTIFICATIONS] = notifications.build()
        }
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(nowMs()))
        return wrapPayload(out, createdAtIso = iso).toMutableMap()
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun buildProtected(
        bundles: Set<BackupBundle>,
        password: String? = null,
        forFile: Boolean = false,
    ): Map<String, Any?> {
        val payload = build(bundles)
        val bundlesMap = (payload["bundles"] as? Map<*, *>)?.entries
            ?.associate { (k, v) -> k.toString() to v }
            ?.toMutableMap()
            ?: return payload
        val sourcesMap = (bundlesMap["sources"] as? Map<*, *>)?.entries
            ?.associate { (k, v) -> k.toString() to v }
            ?.toMutableMap()

        if (BackupBundle.SOURCES in bundles && stremio != null && sourcesMap != null) {
            val envelope = stremio.invoke().encode(password = password, forFile = forFile)
            sourcesMap["stremio"] = envelope
        }
        if (nuvio != null &&
            BackupBundle.SOURCES in bundles &&
            sourcesMap != null &&
            (if (forFile) !password.isNullOrEmpty() else stremio != null)
        ) {
            val exportedSettings = nuvio.exportPasswordSettings(loadLayout = nuvioSettingsLayout)
            if (exportedSettings.isNotEmpty()) {
                val configuration = mapOf("nuvioPasswordSettings" to exportedSettings)
                try {
                    sourcesMap["nuvioSecrets"] = if (forFile) {
                        StremioBackupCipher.encrypt(configuration, password!!)
                    } else {
                        stremio!!.invoke().sealNuvioSecrets(configuration)
                    }
                } catch (e: Throwable) {
                    Log.d("BackupService", "[backup] Nuvio passwords not included: $e")
                }
            }
        }
        if (sourcesMap != null) {
            bundlesMap["sources"] = sourcesMap
            payload["bundles"] = bundlesMap
        }
        return payload
    }

    suspend fun restore(
        payload: Map<String, Any?>,
        bundles: Set<BackupBundle>,
        password: String? = null,
    ): RestoreReport {
        authorize()
        authorized = false
        val data = unwrapPayload(payload)

        var addonConfiguration: Map<String, Any?>? = null
        var restoreAddons: (suspend (Map<String, Any?>) -> Unit)? = null

        val envelope = data[BackupBundle.SOURCES]?.get("stremio")
        val nuvioEnvelope = data[BackupBundle.SOURCES]?.get("nuvioSecrets")
        val combinedFile = nuvio != null &&
            nuvioEnvelope is Map<*, *> &&
            nuvioEnvelope["format"] == StremioBackupCipher.FORMAT &&
            envelope is Map<*, *> &&
            envelope["format"] == StremioBackupCipher.FORMAT

        val failures = ArrayList<String>()
        if (BackupBundle.SOURCES in bundles && envelope != null) {
            val stremioFactory = stremio
            if (stremioFactory == null || envelope !is Map<*, *>) {
                throw BackupFormatException("This build cannot restore the addon backup.")
            }
            val s = stremioFactory()
            restoreAddons = s.guardedRestore()
            try {
                val envelopeMap = envelope.entries.associate { (k, v) -> k.toString() to v }
                val configuration = s.decode(envelopeMap, password = password)
                s.validate(configuration)
                addonConfiguration = configuration
            } catch (e: StremioBackupException) {
                if (!combinedFile) throw e
                failures.add("Stremio addons could not be restored. Current addons were kept.")
            }
        }

        val restored = LinkedHashSet<BackupBundle>()
        for (b in bundles) {
            val d = data[b] ?: continue
            when (b) {
                BackupBundle.SOURCES -> {
                    failures.addAll(sources.merge(d))
                    if (addonConfiguration != null && restoreAddons != null) {
                        try {
                            restoreAddons(addonConfiguration)
                        } catch (_: Throwable) {
                            failures.add("Stremio addons could not be restored. Current addons were kept.")
                        }
                    }
                    if (nuvio != null && nuvioEnvelope != null) {
                        try {
                            restoreNuvioSecrets(nuvioEnvelope, password)
                        } catch (_: Throwable) {
                            val isCipher = nuvioEnvelope is Map<*, *> &&
                                nuvioEnvelope["format"] == StremioBackupCipher.FORMAT
                            failures.add(
                                if (isCipher) {
                                    "Incorrect backup password or damaged Nuvio password backup."
                                } else {
                                    "Nuvio passwords could not be restored."
                                },
                            )
                        }
                    }
                    restored.add(b)
                }
                BackupBundle.LIBRARY -> {
                    library.merge(d)
                    restored.add(b)
                }
                BackupBundle.SETTINGS -> {
                    settings.merge(d)
                    restored.add(b)
                }
                BackupBundle.NOTIFICATIONS -> {
                    val n = notifications ?: continue
                    failures.addAll(n.merge(d))
                    restored.add(b)
                }
            }
        }
        Log.d(
            "BackupService",
            "[backup] restore · ${restored.joinToString(", ") { it.wireName }} · ${failures.size} failed",
        )
        return RestoreReport(restored = restored, failures = failures)
    }

    private suspend fun restoreNuvioSecrets(envelope: Any, password: String?) {
        val rawMap = envelope as Map<*, *>
        val data = rawMap.entries.associate { (k, v) -> k.toString() to v }
        val configuration = if (data["format"] == StremioBackupCipher.FORMAT) {
            StremioBackupCipher.decrypt(data, password ?: "")
        } else {
            stremio!!().decode(data)
        }
        val pwMap = configuration["nuvioPasswordSettings"] as Map<*, *>
        nuvio!!.restorePasswordSettings(
            pwMap.entries.associate { (k, v) -> k.toString() to v },
            loadLayout = nuvioSettingsLayout,
        )
    }
}
