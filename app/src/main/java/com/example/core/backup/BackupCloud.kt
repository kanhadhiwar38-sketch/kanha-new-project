/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/backup/backup_cloud.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.backup

import com.example.core.notify.NotifySync
import com.example.core.supabase.CloudPostgrest
import com.example.core.supabase.PostgrestClient
import com.example.core.supabase.SupabaseService
import com.example.core.supabase.jsonFromMap
import com.example.core.supabase.mapFromJson
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

open class BackupRemote(
    service: SupabaseService,
    vpsClient: PostgrestClient? = null,
    accessToken: (() -> String?)? = null,
) {
    private val cloud = CloudPostgrest(
        service = service,
        vpsClient = vpsClient,
        accessToken = accessToken,
    )

    open suspend fun upsertRow(row: Map<String, Any?>) {
        cloud.from("backups").upsert(row)
    }

    open suspend fun getRow(userKey: String): Map<String, Any?>? =
        cloud.from("backups")
            .select()
            .eq("user_key", userKey)
            .maybeSingle()
}

/**
 * Cloud transport for full-app backups (`lib/core/backup/backup_cloud.dart`).
 *
 * Each signed-in account gets one row in the `backups` table, keyed by `user_key`.
 */
class BackupCloud(
    service: SupabaseService,
    remote: BackupRemote? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val remoteClient: BackupRemote = remote ?: BackupRemote(service)

    suspend fun upload(userId: String, payload: Map<String, Any?>) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(clock()))
        remoteClient.upsertRow(
            linkedMapOf(
                "user_key" to userId,
                "payload" to jsonFromMap(payload).toString(),
                "updated_at" to iso,
            ),
        )
    }

    suspend fun download(userId: String): Map<String, Any?>? {
        val row = remoteClient.getRow(userId) ?: return null
        val rawPayload = row["payload"] as? String ?: return null
        return mapFromJson(JSONObject(rawPayload))
    }

    suspend fun lastBackupAtMs(userId: String): Long? {
        val row = remoteClient.getRow(userId) ?: return null
        return NotifySync.parseIsoMs(row["updated_at"])
    }
}
