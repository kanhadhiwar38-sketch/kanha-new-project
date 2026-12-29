/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_backup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

class StremioBackup(
    private val manager: StremioManager,
    private val remote: StremioRemote,
    private val currentUserId: () -> String?,
) {
    suspend fun encode(
        password: String? = null,
        forFile: Boolean = false,
    ): Map<String, Any?> {
        val owner = currentUserId()
        val configuration = manager.exportConfiguration()
        val envelope = if (forFile) {
            if (password == null) {
                throw StremioBackupException("Choose a password to protect addon URLs.")
            }
            StremioBackupCipher.encrypt(configuration, password)
        } else {
            if (owner == null) {
                throw StremioBackupException("Sign in to back up addons.")
            }
            remote.request(owner, "seal", mapOf("configuration" to configuration))
        }
        if (currentUserId() != owner) {
            throw StremioBackupException("Account changed. Please retry the backup.")
        }
        return envelope
    }

    suspend fun sealNuvioSecrets(configuration: Map<String, Any?>): Map<String, Any?> {
        val owner = currentUserId()
            ?: throw StremioBackupException("Sign in to back up Nuvio passwords.")
        return remote.request(owner, "seal", mapOf("configuration" to configuration))
    }

    suspend fun decode(
        envelope: Map<String, Any?>,
        password: String? = null,
    ): Map<String, Any?> {
        if (envelope["format"] == StremioBackupCipher.FORMAT) {
            if (password == null) {
                throw StremioBackupException("Enter the addon backup password.")
            }
            return StremioBackupCipher.decrypt(envelope, password)
        }
        if (envelope["format"] != "stremio-server-v1") {
            throw StremioBackupException("Unsupported addon backup format.")
        }
        val owner = currentUserId()
            ?: throw StremioBackupException(
                "Sign in to the account that created this addon backup.",
            )
        val response = remote.request(owner, "open", mapOf("envelope" to envelope))
        @Suppress("UNCHECKED_CAST")
        val config = response["configuration"] as? Map<*, *>
            ?: throw StremioBackupException("Unsupported addon backup format.")
        val out = LinkedHashMap<String, Any?>(config.size)
        for ((k, v) in config) {
            if (k is String) out[k] = v
        }
        return out
    }

    suspend fun validate(configuration: Map<String, Any?>) =
        manager.restoreConfiguration(configuration, validateOnly = true)

    fun guardedRestore(): suspend (Map<String, Any?>) -> Unit {
        val owner = currentUserId()
        val revision = manager.revision
        return { configuration ->
            if (currentUserId() != owner) {
                throw StremioBackupException("Account changed. Please retry the restore.")
            }
            manager.restoreConfiguration(configuration, expectedRevision = revision)
        }
    }
}
