/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/hls_download_journal.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import android.util.Base64
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** App-private download queue entries that survive a worker or process restart. */
class DownloadJournal(
    val directory: File,
) {
    fun checkpoints(id: String): File = File(directory, "segments/${fileName(id)}")

    suspend fun clearCheckpoints(id: String) = withContext(Dispatchers.IO) {
        try {
            checkpoints(id).deleteRecursively()
        } catch (_: IOException) {
            // No cached segments, or cleanup can be retried later.
        }
    }

    suspend fun save(job: Map<String, Any?>) = withContext(Dispatchers.IO) {
        val id = job["id"]
        if (id !is String || id.isEmpty()) {
            throw IllegalArgumentException("Download job needs an id")
        }
        directory.mkdirs()
        val file = File(directory, "${fileName(id)}.json")
        val temporary = File("${file.absolutePath}.${System.nanoTime()}.tmp")
        val envelope = JSONObject()
            .put("savedAt", System.currentTimeMillis())
            .put("job", mapToJson(job))
        temporary.writeText(envelope.toString(), Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            if (file.exists()) file.delete()
            temporary.renameTo(file)
        }
    }

    suspend fun job(id: String): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val file = File(directory, "${fileName(id)}.json")
        if (!file.exists()) return@withContext null
        try {
            val envelope = JSONObject(file.readText(Charsets.UTF_8))
            val rawJob = envelope.optJSONObject("job") ?: return@withContext null
            jsonToMap(rawJob)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    suspend fun pending(): List<Map<String, Any?>> = withContext(Dispatchers.IO) {
        if (!directory.exists()) return@withContext emptyList()
        val children = directory.listFiles() ?: return@withContext emptyList()
        val entries = mutableListOf<Pair<Long, Map<String, Any?>>>()
        for (entity in children) {
            if (!entity.isFile || !entity.name.endsWith(".json")) continue
            try {
                val envelope = JSONObject(entity.readText(Charsets.UTF_8))
                val rawJob = envelope.optJSONObject("job")
                val id = rawJob?.opt("id")
                if (rawJob == null || id !is String || id.isEmpty()) {
                    entity.delete()
                    continue
                }
                entries.add(envelope.optLong("savedAt", 0L) to jsonToMap(rawJob))
            } catch (_: Exception) {
                // Remove malformed entries so they cannot poison future startups.
                runCatching { entity.delete() }
            }
        }
        entries.sortBy { it.first }
        entries.map { it.second }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        val file = File(directory, "${fileName(id)}.json")
        val temporary = File("${file.absolutePath}.tmp")
        for (candidate in listOf(file, temporary)) {
            try {
                if (candidate.exists()) candidate.delete()
            } catch (_: IOException) {
            }
        }
    }

    companion object {
        private fun fileName(id: String): String =
            Base64.encodeToString(
                id.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP,
            )

        private fun mapToJson(map: Map<*, *>): JSONObject {
            val obj = JSONObject()
            for ((k, v) in map) {
                if (k != null) obj.put(k.toString(), valueToJson(v))
            }
            return obj
        }

        private fun valueToJson(value: Any?): Any = when (value) {
            null -> JSONObject.NULL
            is Map<*, *> -> mapToJson(value)
            is List<*> -> JSONArray().apply { value.forEach { put(valueToJson(it)) } }
            else -> value
        }

        private fun jsonToMap(obj: JSONObject): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = jsonToValue(obj.opt(k))
            }
            return out
        }

        private fun jsonToValue(value: Any?): Any? = when (value) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonToMap(value)
            is JSONArray -> List(value.length()) { i -> jsonToValue(value.opt(i)) }
            else -> value
        }
    }
}

typealias HlsDownloadJournal = DownloadJournal
