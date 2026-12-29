/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/tiles/tile_decoder.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.tiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect as AndroidRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A decoded tile, ready to paint. */
class TileImage(
    val image: ImageBitmap,
    val spec: TileSpec,
) {
    private val byteSize = image.width.toLong() * image.height.toLong() * 4L

    @Volatile
    private var disposed = false

    init {
        liveBytesCounter.addAndGet(byteSize)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        liveBytesCounter.addAndGet(-byteSize)
        runCatching {
            val bmp = image.asAndroidBitmap()
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    companion object {
        private val liveBytesCounter = AtomicLong(0L)

        /** Decoded tile bytes currently held across every active page. */
        val liveBytes: Long
            get() = liveBytesCounter.get()
    }
}

/** Least-recently-used bookkeeping for open [BitmapRegionDecoder] handles. */
class TileLru(
    val capacity: Int,
    private val onEvict: (String) -> Unit,
) {
    init {
        require(capacity > 0) { "capacity must be > 0" }
    }

    private val order = ArrayList<String>()

    fun touch(key: String) {
        order.remove(key)
        order.add(key)
        while (order.size > capacity) {
            onEvict(order.removeAt(0))
        }
    }

    fun remove(key: String) {
        if (order.remove(key)) {
            onEvict(key)
        }
    }

    fun clear() {
        while (order.isNotEmpty()) {
            onEvict(order.removeAt(0))
        }
    }

    operator fun contains(key: String): Boolean = key in order

    val length: Int
        get() = order.size
}

/** Decoding seam for [TiledPageImage] (real region decoder or test fake). */
interface TileSource {
    val available: Boolean
    suspend fun decode(path: String, spec: TileSpec): TileImage?
    fun release(path: String)
}

/**
 * Native Android [BitmapRegionDecoder]-backed tile decoder (replaces Flutter's
 * `zangetsu/tiles` MethodChannel directly inside the same Kotlin process).
 */
class TileDecoder(
    maxOpenPages: Int = 8,
) : TileSource {
    private val lock = Any()
    private val decoders = HashMap<String, BitmapRegionDecoder>()
    private val lru = TileLru(capacity = maxOpenPages) { evictedPath ->
        val d = decoders.remove(evictedPath)
        runCatching { d?.recycle() }
    }

    @Volatile
    private var disposed = false

    override val available: Boolean
        get() = !forceUnavailableForTest

    override suspend fun decode(path: String, spec: TileSpec): TileImage? {
        if (disposed || !available) return null
        return withContext(Dispatchers.IO) {
            try {
                val decoder = synchronized(lock) {
                    if (disposed) return@withContext null
                    val existing = decoders[path]
                    if (existing != null && !existing.isRecycled) {
                        lru.touch(path)
                        existing
                    } else {
                        val file = File(path)
                        if (!file.exists() || !file.isFile) return@withContext null
                        @Suppress("DEPRECATION")
                        val created = BitmapRegionDecoder.newInstance(path, false)
                            ?: return@withContext null
                        decoders[path] = created
                        lru.touch(path)
                        created
                    }
                }

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = spec.sample.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val region = AndroidRect(
                    spec.source.left.roundToInt(),
                    spec.source.top.roundToInt(),
                    spec.source.right.roundToInt(),
                    spec.source.bottom.roundToInt(),
                )
                val bitmap = synchronized(decoder) {
                    if (decoder.isRecycled) null else decoder.decodeRegion(region, opts)
                } ?: return@withContext null

                if (disposed) {
                    bitmap.recycle()
                    return@withContext null
                }
                TileImage(bitmap.asImageBitmap(), spec)
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun release(path: String) {
        if (disposed) return
        synchronized(lock) {
            lru.remove(path)
        }
    }

    fun dispose() {
        synchronized(lock) {
            if (disposed) return
            disposed = true
            lru.clear()
            decoders.values.forEach { runCatching { it.recycle() } }
            decoders.clear()
        }
    }

    companion object {
        @Volatile
        var forceUnavailableForTest: Boolean = false
    }
}
