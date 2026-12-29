/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/hive/safe_box.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.hive

import android.content.Context
import android.util.Log
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Collections

private const val TAG = "SafeBox"

private val boxMoshi: Moshi = Moshi.Builder().build()
private val mapAdapter = boxMoshi.adapter<Map<String, Any?>>(
    Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
)

/**
 * Directory where box files are stored.
 *
 * [openBoxSafely] needs it to move an unreadable file aside. [initHiveForApp]
 * records it here; tests that point at a temp directory can set it directly.
 */
@Volatile
var hiveBoxDir: String? = null

/**
 * Box names whose file couldn't be read this launch and were reopened empty.
 *
 * A store that syncs to the cloud should check this after opening: an emptied
 * box needs a forced re-pull, because whatever throttles that pull lives in a
 * *different* box that survived.
 */
val quarantinedBoxes: MutableSet<String> =
    Collections.synchronizedSet(LinkedHashSet())

private val openBoxes = LinkedHashMap<String, SafeBox>()
private val registryLock = Any()

/**
 * Native Android key-value box backing stores migrated from Hive.
 *
 * Persists a JSON object to `<hiveBoxDir>/<name.lowercase()>.hive` using atomic
 * temp-file replacement so interrupted writes never leave a half-written file.
 */
class SafeBox internal constructor(
    val name: String,
    private val file: File,
    initialData: Map<String, Any?>,
) {
    private val lock = Any()
    private val data = LinkedHashMap<String, Any?>(initialData)

    val keys: Set<String>
        get() = synchronized(lock) { data.keys.toSet() }

    val values: Collection<Any?>
        get() = synchronized(lock) { data.values.toList() }

    val size: Int
        get() = synchronized(lock) { data.size }

    val isEmpty: Boolean
        get() = synchronized(lock) { data.isEmpty() }

    val isNotEmpty: Boolean
        get() = synchronized(lock) { data.isNotEmpty() }

    operator fun get(key: String): Any? = synchronized(lock) { data[key] }

    fun getString(key: String): String? = synchronized(lock) { data[key] as? String }

    fun containsKey(key: String): Boolean = synchronized(lock) { data.containsKey(key) }

    fun toMap(): Map<String, Any?> = synchronized(lock) { LinkedHashMap(data) }

    fun put(key: String, value: Any?) {
        synchronized(lock) {
            if (value == null) {
                data.remove(key)
            } else {
                data[key] = value
            }
            persistLocked()
        }
    }

    fun putAll(entries: Map<String, Any?>) {
        synchronized(lock) {
            for ((k, v) in entries) {
                if (v == null) data.remove(k) else data[k] = v
            }
            persistLocked()
        }
    }

    fun delete(key: String) {
        synchronized(lock) {
            data.remove(key)
            persistLocked()
        }
    }

    fun deleteAll(keys: Iterable<String>) {
        synchronized(lock) {
            var changed = false
            for (k in keys) {
                if (data.remove(k) != null || k in data) {
                    changed = true
                }
            }
            if (changed) persistLocked()
        }
    }

    fun clear() {
        synchronized(lock) {
            data.clear()
            persistLocked()
        }
    }

    fun flush() {
        synchronized(lock) {
            persistLocked()
        }
    }

    private fun persistLocked() {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent, "${file.name}.tmp")
        val json = mapAdapter.toJson(data)
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }
}

/**
 * Initializes the box directory under Android app-internal files storage.
 * (The upstream tvOS `Library/Caches` branch is intentionally omitted on Android.)
 */
fun initHiveForApp(context: Context) {
    val dir = File(context.applicationContext.filesDir, "hive")
    if (!dir.exists()) {
        dir.mkdirs()
    }
    hiveBoxDir = dir.absolutePath
}

fun isBoxOpen(name: String): Boolean = synchronized(registryLock) {
    openBoxes.containsKey(name)
}

fun closeBox(name: String) {
    synchronized(registryLock) {
        openBoxes.remove(name)
    }
}

/**
 * Opens a [SafeBox], self-healing if the on-disk file is unreadable.
 *
 * A corrupt box file (an interrupted write, flaky storage) would otherwise
 * abort boot and hang the splash forever. Rather than brick the app, the
 * unreadable file is **moved, never deleted**, to `<name>.hive.corrupt`
 * beside the box (one kept copy per box so repeated failures can't fill the
 * disk), [name] is added to [quarantinedBoxes], and the box is reopened empty.
 *
 * If the *reopen* itself fails (e.g. disk full), the exception is rethrown.
 */
suspend fun openBoxSafely(name: String): SafeBox = withContext(Dispatchers.IO) {
    openBoxSafelyBlocking(name)
}

/** Synchronous variant of [openBoxSafely] matching Hive's cached box lookup. */
fun openBoxSafelyBlocking(name: String): SafeBox {
    synchronized(registryLock) {
        openBoxes[name]?.let { return it }
    }
    val box = try {
        openRawBox(name)
    } catch (e: Exception) {
        Log.w(TAG, "[Hive] box \"$name\" is unreadable ($e) — quarantining it.")
        quarantine(name)
        quarantinedBoxes.add(name)
        openRawBox(name)
    }
    synchronized(registryLock) {
        openBoxes[name] = box
    }
    return box
}

private fun boxFileFor(name: String): File {
    val dir = hiveBoxDir
        ?: throw IllegalStateException("hiveBoxDir is not initialized. Call initHiveForApp(context) first.")
    val directory = File(dir)
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Could not create box directory: $dir")
    }
    // Lowercased to match upstream Hive filename conventions.
    return File(directory, "${name.lowercase()}.hive")
}

private fun openRawBox(name: String): SafeBox {
    val file = boxFileFor(name)
    val initial: Map<String, Any?> = if (file.exists() && file.length() > 0L) {
        val raw = file.readText(Charsets.UTF_8)
        mapAdapter.fromJson(raw)
            ?: throw IOException("Box \"$name\" decoded to null")
    } else {
        emptyMap()
    }
    return SafeBox(name = name, file = file, initialData = initial)
}

/**
 * Renames the unreadable file to `<name>.hive.corrupt`, falling back to
 * deleting it only if the rename fails — booting still matters more than bytes.
 */
private fun quarantine(name: String) {
    val dir = hiveBoxDir
    if (dir != null) {
        val file = File(dir, "${name.lowercase()}.hive")
        try {
            if (file.exists()) {
                val kept = File("${file.path}.corrupt")
                // One kept copy per box, so repeated failures can't fill the disk.
                if (kept.exists()) kept.delete()
                if (file.renameTo(kept)) {
                    Log.w(TAG, "[Hive] kept the unreadable \"$name\" at ${kept.path}")
                    return
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "[Hive] could not move \"$name\" aside ($e) — deleting it.")
        }
    }
    try {
        deleteBoxFromDisk(name)
    } catch (deleteError: Exception) {
        // Mirror upstream TOCTOU resilience: don't abort recovery if cleanup raced.
        Log.w(TAG, "[Hive] cleanup of \"$name\" hit $deleteError — reopening anyway.")
    }
}

fun deleteBoxFromDisk(name: String) {
    closeBox(name)
    val dir = hiveBoxDir ?: return
    val base = File(dir, "${name.lowercase()}.hive")
    if (base.exists()) base.delete()
    val lock = File(dir, "${name.lowercase()}.lock")
    if (lock.exists()) lock.delete()
}
