/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_page_queue.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import java.util.TreeSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** How badly a page is wanted. Higher wins. */
enum class PagePriority(val rank: Int) {
    /** Read ahead. Queued behind anything the reader is actually waiting for. */
    ADJACENT(0),

    /** The page on screen. */
    CURRENT(1),

    /** A person tapped retry, so it jumps everything. */
    RETRY(2),
}

/**
 * Fetches page images one at a time, in the order they are wanted.
 *
 * Firing the whole preload window simultaneously lets a slow or rate-limited
 * source resolve pages out of order while the currently visible page stalls
 * behind preloads. Routing through a single worker and a priority queue fetches
 * the visible page first, then ahead in insertion order.
 */
class ReaderPageQueue(
    private val fetch: suspend (String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private data class Entry(
        val key: String,
        val priority: PagePriority,
        val seq: Int,
    ) : Comparable<Entry> {
        override fun compareTo(other: Entry): Int {
            val p = other.priority.rank.compareTo(priority.rank)
            return if (p != 0) p else seq.compareTo(other.seq)
        }
    }

    private val lock = Any()
    private val pending = TreeSet<Entry>()
    private val queued = HashSet<String>()
    private val done = HashSet<String>()
    private var seq = 0
    private var busy = false
    private var closed = false

    /** Pages waiting, in the order they will be fetched. Test seam. */
    val pendingKeys: List<String>
        get() = synchronized(lock) { pending.map { it.key } }

    /**
     * Adds [key] unless it is already queued or already fetched.
     *
     * Re-queueing at a HIGHER priority promotes it so scrolling onto a
     * read-ahead page jumps it ahead of other preloads.
     */
    fun add(key: String, priority: PagePriority) {
        var shouldPump = false
        synchronized(lock) {
            if (closed || key in done) return
            if (key in queued) {
                val existing = pending.firstOrNull { it.key == key } ?: return
                if (existing.priority.rank >= priority.rank) return
                pending.remove(existing)
                pending.add(Entry(key, priority, existing.seq))
                return
            }
            queued.add(key)
            pending.add(Entry(key, priority, seq++))
            if (!busy) {
                busy = true
                shouldPump = true
            }
        }
        if (shouldPump) {
            scope.launch { pump() }
        }
    }

    /**
     * Drops anything still waiting whose key isn't in [keep]. The fetch already
     * in flight is left alone so partial work is not discarded.
     */
    fun keepOnly(keep: Set<String>) {
        synchronized(lock) {
            if (closed) return
            val iter = pending.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key !in keep) {
                    iter.remove()
                    queued.remove(entry.key)
                }
            }
        }
    }

    /** Forget that [key] was fetched so it can be requested again. */
    fun forget(key: String) {
        synchronized(lock) {
            done.remove(key)
        }
    }

    fun dispose() {
        synchronized(lock) {
            closed = true
            pending.clear()
            queued.clear()
        }
        scope.cancel()
    }

    private suspend fun pump() {
        try {
            while (true) {
                val next = synchronized(lock) {
                    if (closed || pending.isEmpty()) {
                        busy = false
                        null
                    } else {
                        val first = pending.first()
                        pending.remove(first)
                        queued.remove(first.key)
                        first
                    }
                } ?: return

                try {
                    fetch(next.key)
                } catch (_: Throwable) {
                    // Best effort: the page shows its own error state.
                }

                synchronized(lock) {
                    if (!closed) {
                        done.add(next.key)
                    }
                }
            }
        } finally {
            synchronized(lock) {
                busy = false
            }
        }
    }
}
