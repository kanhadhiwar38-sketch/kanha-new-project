/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/supabase/cloud_postgrest.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.supabase

import com.example.core.notify.NotifyCloudQueryBridge

/**
 * Sends app cloud-data table access to the VPS using a Supabase access token.
 *
 * Exact Kotlin port of `lib/core/supabase/cloud_postgrest.dart`.
 */
class CloudPostgrest(
    private val service: SupabaseService,
    private val vpsClient: PostgrestClient? = null,
    private val accessToken: (() -> String?)? = null,
) {
    fun from(table: String): PostgrestQueryBuilder {
        val client = vpsClient
            ?: throw IllegalStateException("VPS cloud backend is not configured")
        val token = (accessToken ?: { service.client.auth.currentSession?.accessToken })()
            ?.trim()
        if (token.isNullOrEmpty()) {
            throw IllegalStateException("A signed-in session is required for cloud sync")
        }
        return client.setAuth(token).from(table)
    }

    /** Adapter wiring [CloudPostgrest] into [com.example.core.notify.NotifySync]. */
    fun asNotifyBridge(): NotifyCloudQueryBridge = object : NotifyCloudQueryBridge {
        override suspend fun selectPaged(
            table: String,
            uid: String,
            from: Int,
            to: Int,
        ): List<Map<String, Any?>> =
            from(table)
                .select()
                .eq("user_key", uid)
                .range(from, to)
                .executeList()

        override suspend fun upsert(table: String, rows: List<Map<String, Any?>>) {
            from(table).upsert(rows)
        }
    }
}
