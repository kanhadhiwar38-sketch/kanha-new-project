/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Debug crash reporter: installs an uncaught-exception handler as early as
 * possible (Application.attachBaseContext, before provider init and
 * Application.onCreate) and shows the full stacktrace on screen in
 * CrashActivity so it can be read/copied without logcat.
 */
package com.example

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

class ZangetsuApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        CrashReporter.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Re-install in case something replaced the handler during init.
        CrashReporter.install(this)
    }
}

object CrashReporter {

    const val EXTRA_TRACE = "crash_trace"
    private const val FILE_NAME = "last_crash.txt"

    @Volatile
    private var installed = false

    @Volatile
    private var handling = false

    fun install(app: Application) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (handling) {
                // Crash while reporting a crash: don't loop.
                previous?.uncaughtException(thread, throwable)
                killProcess()
                return@setDefaultUncaughtExceptionHandler
            }
            handling = true
            try {
                val trace = buildTrace(thread, throwable)
                runCatching {
                    File(app.filesDir, FILE_NAME).writeText(trace)
                }
                val intent = Intent(app, CrashActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION,
                    )
                    putExtra(EXTRA_TRACE, trace)
                }
                app.startActivity(intent)
            } catch (_: Throwable) {
                // Never let the reporter itself mask the original crash.
            }
            killProcess()
        }
    }

    private fun buildTrace(thread: Thread, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return "Zangetsu crash\n" +
            "Thread: ${thread.name}\n" +
            "Time: ${java.util.Date()}\n\n" +
            sw.toString()
    }

    private fun killProcess() {
        Process.killProcess(Process.myPid())
        exitProcess(10)
    }
}

class CrashActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent?.getStringExtra(CrashReporter.EXTRA_TRACE)
            ?: runCatching {
                File(filesDir, "last_crash.txt").readText()
            }.getOrNull()
            ?: "Crash hua lekin stacktrace nahi mila."

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val title = TextView(this).apply {
            text = "Zangetsu crash ho gaya"
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(4))
        }
        val hint = TextView(this).apply {
            text = "Neeche poora error hai. \"Copy\" dabakar Muse ko bhej do."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        val body = TextView(this).apply {
            text = trace
            textSize = 12f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        val copy = Button(this).apply {
            text = "Copy error"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Zangetsu crash", trace))
                Toast.makeText(this@CrashActivity, "Copy ho gaya", Toast.LENGTH_SHORT).show()
            }
        }
        val close = Button(this).apply {
            text = "Close"
            setOnClickListener { finish() }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(16))
            addView(copy)
            addView(close)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(24, 24, 28))
            addView(title)
            addView(hint)
            addView(scroll)
            addView(buttons)
        }
        setContentView(root)
    }
}
