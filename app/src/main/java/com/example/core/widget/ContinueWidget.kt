/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: android/app/src/main/kotlin/com/spyou/watch_app/ContinueWidget.kt
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import java.io.File

/**
 * Continue Watching home-screen widget. Reads only what [ContinueWidgetService]
 * writes to SharedPreferences and refreshes on explicit push or launcher resize.
 */
object ContinueWidget {
    private const val PREFS = "continue_widget"
    private val covers = HashMap<String, Pair<Long, Bitmap>>()

    fun update(
        context: Context,
        title: String,
        sub: String,
        progress: Int,
        cover: String?,
        source: String,
        show: String,
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("title", title)
            .putString("sub", sub)
            .putInt("progress", progress)
            .putString("cover", cover)
            .putString("source", source)
            .putString("show", show)
            .apply()
        refresh(context.applicationContext)
    }

    fun clear(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        refresh(context.applicationContext)
    }

    fun refresh(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        for ((cls, small) in listOf(
            ContinueWidgetWide::class.java to false,
            ContinueWidgetSmall::class.java to true,
        )) {
            for (id in mgr.getAppWidgetIds(ComponentName(context, cls))) {
                val opts = mgr.getAppWidgetOptions(id)
                val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110)
                val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
                mgr.updateAppWidget(id, build(context, small, wDp, hDp))
            }
        }
    }

    private fun build(context: Context, small: Boolean, wDp: Int, hDp: Int): RemoteViews {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val title = prefs.getString("title", null)
        val views = RemoteViews(
            context.packageName,
            if (small) R.layout.widget_continue_small else R.layout.widget_continue_wide,
        )
        val has = !title.isNullOrEmpty()
        if (has) {
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_sub, prefs.getString("sub", ""))
            views.setProgressBar(R.id.widget_progress, 100, prefs.getInt("progress", 0), false)
            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
            val bmp = loadCover(context, prefs.getString("cover", null), small, wDp, hDp)
            views.setImageViewBitmap(R.id.widget_cover, bmp)
            val uri = Uri.Builder()
                .scheme("zangetsu")
                .authority("resume")
                .appendQueryParameter("s", prefs.getString("source", ""))
                .appendQueryParameter("id", prefs.getString("show", ""))
                .build()
            val open = Intent(Intent.ACTION_VIEW, uri)
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context,
                    if (small) 1 else 2,
                    open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_empty_title))
            views.setTextViewText(R.id.widget_sub, context.getString(R.string.widget_empty_sub))
            views.setViewVisibility(R.id.widget_progress, View.GONE)
            views.setImageViewBitmap(R.id.widget_cover, null)
            if (small) {
                views.setViewVisibility(R.id.widget_shade, View.GONE)
                views.setTextColor(R.id.widget_title, context.getColor(R.color.w_on_surface))
                views.setTextColor(R.id.widget_sub, context.getColor(R.color.w_on_surface_variant))
            }
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            if (launch != null) {
                views.setOnClickPendingIntent(
                    R.id.widget_root,
                    PendingIntent.getActivity(
                        context,
                        3,
                        launch,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
        }
        return views
    }

    private fun loadCover(
        context: Context,
        path: String?,
        small: Boolean,
        wDp: Int,
        hDp: Int,
    ): Bitmap? {
        if (path.isNullOrEmpty()) return null
        val file = File(path)
        if (!file.exists()) return null
        val key = "$small-$wDp-$hDp"
        val stamp = file.lastModified()
        synchronized(covers) {
            covers[key]?.let { if (it.first == stamp) return it.second }
        }
        return try {
            val density = context.resources.displayMetrics.density
            val w = (minOf(if (small) wDp else 64, 320) * density).toInt().coerceAtLeast(1)
            val h = (minOf(if (small) hDp else maxOf(hDp - 20, 40), 320) * density).toInt().coerceAtLeast(1)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) {
                sample *= 2
            }
            val src = BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val want = w.toFloat() / h
            val have = src.width.toFloat() / src.height
            val cw = if (have > want) (src.height * want).toInt() else src.width
            val ch = if (have > want) src.height else (src.width / want).toInt()
            val crop = Rect(
                (src.width - cw) / 2,
                (src.height - ch) / 2,
                (src.width + cw) / 2,
                (src.height + ch) / 2,
            )
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val radius = context.resources.getDimension(
                if (small) R.dimen.w_radius else R.dimen.w_inner_radius,
            )
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(src, crop, Rect(0, 0, w, h), paint)
            src.recycle()
            synchronized(covers) {
                if (covers.size >= 4) covers.clear()
                covers[key] = stamp to out
            }
            out
        } catch (_: Throwable) {
            null
        }
    }
}

class ContinueWidgetWide : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        ContinueWidget.refresh(context)

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) = ContinueWidget.refresh(context)
}

class ContinueWidgetSmall : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        ContinueWidget.refresh(context)

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) = ContinueWidget.refresh(context)
}
