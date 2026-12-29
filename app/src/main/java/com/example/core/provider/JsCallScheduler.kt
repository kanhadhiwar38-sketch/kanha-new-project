/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/js_call_scheduler.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Which queue a provider call is waiting in.
 *
 * The JS engine is single-context (two simultaneous calls corrupt it), so every
 * call crosses the same bridge. Interactive taps overtake waiting prefetches,
 * while a running call is never interrupted.
 */
enum class CallLane {
    /** A tap: detail, search, episodes, Play. */
    INTERACTIVE,

    /** Housekeeping nobody is waiting on: prefetch, re-probes, cache warming. */
    BACKGROUND,
}

/** Raised when a queued call is dropped because its caller went away. */
class ProviderCallAbandoned : Exception("Provider call abandoned") {
    override fun toString(): String = "ProviderCallAbandoned"
}

/**
 * Thrown when a call gave up after waiting too long in the queue.
 * A retryable UI state — NOT a mark against the source's quality/health.
 */
class ProviderCallQueueTimeout(
    val sourceId: String,
    val method: String,
    val waitedMs: Long,
) : Exception("Provider call $sourceId.$method waited ${waitedMs / 1000L}s in the queue") {
    override fun toString(): String =
        "Provider call $sourceId.$method waited ${waitedMs / 1000L}s in the queue"
}

/** CoroutineContext element carrying `alive()` for superseded sweeps. */
class ProviderCallerAliveElement(
    val alive: () -> Boolean,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ProviderCallerAliveElement>
}

/** CoroutineContext element tagging fire-and-forget calls as [CallLane.BACKGROUND]. */
class ProviderBackgroundElement : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ProviderBackgroundElement>
}

/** CoroutineContext element identifying the engine slot serving the current call. */
class JsSchedulerSlotElement(
    val slot: Int,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<JsSchedulerSlotElement>
}

suspend fun <T> inProviderCaller(
    alive: () -> Boolean,
    body: suspend () -> T,
): T = withContext(ProviderCallerAliveElement(alive)) { body() }

suspend fun staleProviderCaller(): (() -> Boolean)? {
    val alive = coroutineContext[ProviderCallerAliveElement]?.alive ?: return null
    return { !alive() }
}

suspend fun <T> inProviderBackground(
    body: suspend () -> T,
): T = withContext(ProviderBackgroundElement()) { body() }

suspend fun currentProviderLane(): CallLane =
    if (coroutineContext[ProviderBackgroundElement] != null) {
        CallLane.BACKGROUND
    } else {
        CallLane.INTERACTIVE
    }

/**
 * Serializes provider calls across two lanes, interactive first.
 *
 * Every [fairnessEvery]th dispatch goes to the background lane even when
 * interactive work is waiting, preventing starvation.
 */
class JsCallScheduler(
    val backgroundWaitCeilingMs: Long = 25_000L,
    val interactiveWaitCeilingMs: Long = 25_000L,
    val fairnessEvery: Int = 4,
    concurrency: Int = 1,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    init {
        require(concurrency >= 1) { "concurrency must be >= 1" }
    }

    private class Entry<T>(
        val sourceId: String,
        val method: String,
        val action: suspend () -> T,
        val done: CompletableDeferred<T>,
        val lane: CallLane,
        val enqueuedAtMs: Long,
        val abandoned: (() -> Boolean)?,
    ) {
        @Volatile
        var deadline: Job? = null

        fun complete(value: T) {
            deadline?.cancel()
            done.complete(value)
        }

        fun fail(error: Throwable) {
            deadline?.cancel()
            done.completeExceptionally(error)
        }
    }

    private val lock = Any()
    private val interactive = ArrayDeque<Entry<*>>()
    private val background = ArrayDeque<Entry<*>>()
    private var sinceBackground = 0
    private val freeSlots = MutableList(concurrency) { it }

    suspend fun <T> enqueue(
        sourceId: String,
        method: String,
        lane: CallLane = CallLane.INTERACTIVE,
        abandoned: (() -> Boolean)? = null,
        action: suspend () -> T,
    ): T {
        val done = CompletableDeferred<T>()
        val isAbandoned = staleProviderCaller()
        val combinedAbandoned: () -> Boolean = {
            (abandoned?.invoke() == true) || (isAbandoned?.invoke() == true)
        }
        val entry = Entry(
            sourceId = sourceId,
            method = method,
            action = action,
            done = done,
            lane = lane,
            enqueuedAtMs = clockMs(),
            abandoned = combinedAbandoned,
        )
        val ceilingMs = if (lane == CallLane.BACKGROUND) {
            backgroundWaitCeilingMs
        } else {
            interactiveWaitCeilingMs
        }
        synchronized(lock) {
            if (lane == CallLane.BACKGROUND) {
                background.addLast(entry)
            } else {
                interactive.addLast(entry)
            }
        }
        entry.deadline = scope.launch {
            delay(ceilingMs)
            expire(entry, ceilingMs)
        }
        drain()
        return done.await()
    }

    private fun expire(entry: Entry<*>, ceilingMs: Long) {
        val removed = synchronized(lock) {
            val q = if (entry.lane == CallLane.BACKGROUND) background else interactive
            q.remove(entry)
        }
        if (!removed) return
        entry.fail(ProviderCallQueueTimeout(entry.sourceId, entry.method, ceilingMs))
        drain()
    }

    private fun drain() {
        val slotsToStart = ArrayList<Int>()
        synchronized(lock) {
            while (freeSlots.isNotEmpty() && (interactive.isNotEmpty() || background.isNotEmpty())) {
                slotsToStart.add(freeSlots.removeAt(0))
            }
        }
        for (slot in slotsToStart) {
            scope.launch { work(slot) }
        }
    }

    /**
     * One worker = one slot = one call at a time. Guarantees a JS engine slot
     * is never entered concurrently.
     */
    private suspend fun work(slot: Int) {
        while (true) {
            val entry = take()
            if (entry == null) {
                synchronized(lock) {
                    freeSlots.add(slot)
                    freeSlots.sort()
                }
                return
            }
            withContext(JsSchedulerSlotElement(slot)) {
                serve(entry)
            }
        }
    }

    private fun take(): Entry<*>? {
        val now = clockMs()
        val expired = ArrayList<Pair<Entry<*>, Long>>()
        val picked: Entry<*>?
        synchronized(lock) {
            for (q in arrayOf(interactive, background)) {
                while (q.isNotEmpty()) {
                    val e = q.first()
                    val ceilingMs = if (e.lane == CallLane.BACKGROUND) {
                        backgroundWaitCeilingMs
                    } else {
                        interactiveWaitCeilingMs
                    }
                    val waited = now - e.enqueuedAtMs
                    if (waited < ceilingMs) break
                    q.removeFirst()
                    expired.add(e to waited)
                }
            }
            picked = when {
                background.isEmpty() -> if (interactive.isEmpty()) null else interactive.removeFirst()
                interactive.isEmpty() -> background.removeFirst()
                ++sinceBackground >= fairnessEvery -> {
                    sinceBackground = 0
                    background.removeFirst()
                }
                else -> interactive.removeFirst()
            }
        }
        for ((e, waited) in expired) {
            e.fail(ProviderCallQueueTimeout(e.sourceId, e.method, waited))
        }
        return picked
    }

    private suspend fun <T> serve(entry: Entry<T>) {
        if (entry.abandoned?.invoke() == true) {
            entry.fail(ProviderCallAbandoned())
            return
        }
        val waited = clockMs() - entry.enqueuedAtMs
        if (waited > 250L) {
            val counts = synchronized(lock) { interactive.size to background.size }
            debugLog?.invoke(
                "call ${entry.sourceId}.${entry.method} ${entry.lane.name.lowercase()} " +
                    "waited ${waited}ms in the queue " +
                    "(interactive ${counts.first}, background ${counts.second})",
            )
        }
        try {
            entry.complete(entry.action())
        } catch (e: Throwable) {
            entry.fail(e)
        }
    }

    companion object {
        /** Logs queue waits > 250ms to help diagnose freezes. */
        var debugLog: ((String) -> Unit)? = null

        /** The slot serving the current coroutine call (0 outside a served call). */
        suspend fun currentSlot(): Int =
            coroutineContext[JsSchedulerSlotElement]?.slot ?: 0
    }
}
