/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/notification_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.R
import com.example.core.di.sl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Exact Kotlin port of `NotificationService` from
 * `lib/core/notify/notification_service.dart`.
 *
 * Native Android notification channel manager + tray dispatcher replacing
 * `flutter_local_notifications`.
 */
class NotificationService private constructor() {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var inited: Boolean = false

    @Volatile
    var pendingLaunchPayload: String? = null

    private fun appContext(): Context? = sl.getOrNull<Context>()?.applicationContext

    val canShowAlerts: Boolean
        get() {
            val ctx = appContext() ?: return false
            return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }

    fun init() {
        if (inited) return
        val ctx = appContext() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.createNotificationChannels(
                listOf(
                    NotificationChannel(
                        "comments",
                        "Comments",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply { description = "Replies to your comments" },
                    NotificationChannel(
                        "new_episodes",
                        "New episodes",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Alerts when a subscribed show has a new episode available"
                    },
                    NotificationChannel(
                        "new_chapters",
                        "New chapters",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description =
                            "Alerts when a subscribed manga or novel has a new chapter"
                    },
                    NotificationChannel(
                        "source_updates",
                        "Source updates",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Alerts when installed sources have updates available"
                    },
                    NotificationChannel(
                        "announcements",
                        "Announcements",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply { description = "News and updates from Zangetsu" },
                ),
            )
        }
        inited = true
    }

    /**
     * Route any pending notification payload from cold launch or warm intent.
     */
    suspend fun handleLaunch(launchIntent: Intent? = null) {
        if (!inited) init()
        val payload = launchIntent?.getStringExtra(EXTRA_NOTIF_PAYLOAD) ?: pendingLaunchPayload
        pendingLaunchPayload = null
        if (!payload.isNullOrEmpty()) {
            openShowFromNotification(payload)
        }
    }

    fun showNewEpisode(
        id: Int,
        title: String,
        episode: Int,
        payload: String? = null,
        reading: Boolean = false,
    ) {
        val ctx = appContext() ?: return
        if (!inited) init()
        val channelId = if (reading) "new_chapters" else "new_episodes"
        val unit = if (reading) "Chapter" else "Episode"
        val builder = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("$unit $episode is out")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        contentIntentFor(ctx, id, payload)?.let { builder.setContentIntent(it) }
        notifySafely(ctx, id, builder)
    }

    fun showSourceUpdates(count: Int) {
        if (count <= 0) return
        val ctx = appContext() ?: return
        if (!inited) init()
        val text = if (count == 1) "1 source has an update" else "$count sources have updates"
        val builder = NotificationCompat.Builder(ctx, "source_updates")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Source updates available")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
        contentIntentFor(ctx, SOURCE_UPDATES_NOTIF_ID, null)?.let { builder.setContentIntent(it) }
        notifySafely(ctx, SOURCE_UPDATES_NOTIF_ID, builder)
    }

    suspend fun showMessage(
        id: Int,
        title: String,
        body: String,
        imageUrl: String? = null,
        payload: String? = null,
    ) {
        val ctx = appContext() ?: return
        if (!inited) init()
        val builder = NotificationCompat.Builder(ctx, "announcements")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (!imageUrl.isNullOrEmpty()) {
            val bitmap = downloadBitmap(imageUrl)
            if (bitmap != null) {
                builder.setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(bitmap)
                        .setBigContentTitle(title)
                        .setSummaryText(body)
                        .bigLargeIcon(null as Bitmap?),
                )
            }
        }
        contentIntentFor(ctx, id, payload)?.let { builder.setContentIntent(it) }
        notifySafely(ctx, id, builder)
    }

    private fun contentIntentFor(
        ctx: Context,
        requestCode: Int,
        payload: String?,
    ): PendingIntent? {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
        launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (payload != null) {
            launch.putExtra(EXTRA_NOTIF_PAYLOAD, payload)
        }
        return PendingIntent.getActivity(
            ctx,
            requestCode,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun notifySafely(
        ctx: Context,
        id: Int,
        builder: NotificationCompat.Builder,
    ) {
        val mgr = NotificationManagerCompat.from(ctx)
        if (!mgr.areNotificationsEnabled()) return
        try {
            mgr.notify(id, builder.build())
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied by user on Android 13+.
        }
    }

    private suspend fun downloadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val bytes = res.body?.bytes() ?: return@use null
                if (bytes.isEmpty()) return@use null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }

    companion object {
        val instance: NotificationService = NotificationService()
        private const val SOURCE_UPDATES_NOTIF_ID = 90001
        const val EXTRA_NOTIF_PAYLOAD = "notif_payload"
    }
}
