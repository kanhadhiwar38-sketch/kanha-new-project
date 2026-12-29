/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/logging/app_logger.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.logging

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Exact Kotlin port of `AppLogger` from `lib/core/logging/app_logger.dart`.
 *
 * Lightweight in-app logger: a capped ring buffer that users can export and
 * share to debug reported issues. Secrets (tokens, keys, emails, JWTs) are
 * redacted before anything is stored or printed.
 */
class AppLogger private constructor() {
    private val lock = Any()
    private val buffer = ArrayList<String>()
    private var file: File? = null
    private var appended: Int = 0

    // Strictly serialize file writes so an append can never interleave with compaction.
    private val writerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "zangetsu-logger").apply { isDaemon = true }
    }

    /**
     * How many times the whole log file has been rewritten (compacted).
     * Exposed for tests verifying append-first persistence.
     */
    @Volatile
    var compactions: Int = 0
        private set

    /** Open the on-disk log (best-effort). Safe to skip in tests. */
    suspend fun init(context: Context) = withContext(Dispatchers.IO) {
        try {
            val dir = context.applicationContext.filesDir
            openAt(File(dir, LOG_FILE_NAME))
        } catch (_: Throwable) {
            synchronized(lock) {
                file = null
            }
        }
    }

    /** [init] against an explicit file, so tests don't need an Android [Context]. */
    fun initAt(f: File) {
        openAt(f)
    }

    private fun openAt(f: File) {
        val loaded = if (f.exists()) {
            val lines = f.readLines(Charsets.UTF_8)
            if (lines.size > MAX_LINES) lines.subList(lines.size - MAX_LINES, lines.size) else lines
        } else {
            emptyList()
        }
        synchronized(lock) {
            file = f
            appended = 0
            buffer.clear()
            buffer.addAll(loaded)
        }
    }

    fun log(message: String, level: String = "I") {
        val fresh = ArrayList<String>()
        val stamp = timestamp()
        val redactedLines = redact(message).split('\n')

        val snapshotForCompact: String?
        val targetFile: File?
        synchronized(lock) {
            for (raw in redactedLines) {
                val line = "$stamp $level $raw"
                fresh.add(line)
                buffer.add(line)
                // Errors also go to logcat (already redacted).
                if (level == "E") {
                    Log.e(TAG, "[app] $raw")
                }
            }
            if (buffer.size > MAX_LINES) {
                buffer.subList(0, buffer.size - MAX_LINES).clear()
            }
            targetFile = file
            if (targetFile != null && fresh.isNotEmpty()) {
                appended += fresh.size
                if (appended >= COMPACT_EVERY) {
                    appended = 0
                    compactions += 1
                    snapshotForCompact = buffer.joinToString("\n") + "\n"
                } else {
                    snapshotForCompact = null
                }
            } else {
                snapshotForCompact = null
            }
        }

        if (targetFile != null && fresh.isNotEmpty()) {
            if (snapshotForCompact != null) {
                enqueueWrite {
                    targetFile.parentFile?.mkdirs()
                    targetFile.writeText(snapshotForCompact, Charsets.UTF_8)
                }
            } else {
                val chunk = fresh.joinToString("\n") + "\n"
                enqueueWrite {
                    targetFile.parentFile?.mkdirs()
                    targetFile.appendText(chunk, Charsets.UTF_8)
                }
            }
        }
    }

    fun logError(error: Throwable, stack: String? = error.stackTraceToString()) {
        log(error.toString(), level = "E")
        if (stack != null) {
            log(stack.lineSequence().take(12).joinToString("\n"), level = "E")
        }
    }

    val contents: String
        get() = synchronized(lock) { buffer.joinToString("\n") }

    /** Write the current buffer to a shareable cache file; returns `null` on failure. */
    suspend fun exportFile(context: Context): File? = withContext(Dispatchers.IO) {
        try {
            val f = File(context.applicationContext.cacheDir, EXPORT_FILE_NAME)
            f.writeText("Zangetsu logs\n\n$contents\n", Charsets.UTF_8)
            f
        } catch (_: Throwable) {
            null
        }
    }

    /** Resets everything, including the file handle (for unit tests). */
    fun clearForTest() {
        flushBlocking()
        synchronized(lock) {
            buffer.clear()
            file = null
            appended = 0
            compactions = 0
        }
    }

    /** Waits for all queued writes to land on disk. */
    suspend fun flush() = withContext(Dispatchers.IO) {
        flushBlocking()
    }

    fun flushBlocking() {
        try {
            writerExecutor.submit {}.get()
        } catch (_: Throwable) {
        }
    }

    private fun enqueueWrite(op: () -> Unit) {
        try {
            writerExecutor.execute {
                try {
                    op()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "ZangetsuApp"
        private const val LOG_FILE_NAME = "zangetsu.log"
        private const val EXPORT_FILE_NAME = "zangetsu-logs.txt"
        private const val MAX_LINES = 2000
        private const val COMPACT_EVERY = 2000

        val instance: AppLogger = AppLogger()

        private val EMAIL_REGEX =
            Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        private val STANDARD_KEY_REGEX =
            Regex("""\bstandard_[A-Fa-f0-9]{16,}\b""")
        private val JWT_REGEX =
            Regex("""\bey[A-Za-z0-9_-]{6,}\.[A-Za-z0-9_-]{6,}\.[A-Za-z0-9_-]{4,}""")
        private val SECRET_KV_REGEX = Regex(
            """\b(authorization|bearer|token|password|passwd|session|api[_-]?key)\b(["\s:=]+)(\S+)""",
            RegexOption.IGNORE_CASE,
        )

        private fun timestamp(): String {
            val cal = Calendar.getInstance()
            val h = cal.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
            val m = cal.get(Calendar.MINUTE).toString().padStart(2, '0')
            val s = cal.get(Calendar.SECOND).toString().padStart(2, '0')
            val ms = cal.get(Calendar.MILLISECOND).toString().padStart(3, '0')
            return "$h:$m:$s.$ms"
        }

        /**
         * Strip secrets so a shared log or crash report never leaks a
         * session/token/key/email/JWT.
         */
        fun redact(s: String): String {
            var out = s
            out = EMAIL_REGEX.replace(out, "<email>")
            out = STANDARD_KEY_REGEX.replace(out, "<key>")
            out = JWT_REGEX.replace(out, "<jwt>")
            out = SECRET_KV_REGEX.replace(out) { m ->
                "${m.groupValues[1]}${m.groupValues[2]}<redacted>"
            }
            return out
        }
    }
}
