/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_gateway.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import android.util.Log
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Exact Kotlin port of `DiscordGateway` from
 * `lib/core/discord/discord_gateway.dart`.
 *
 * Minimal Discord Gateway (v10) client for setting a user's Rich Presence.
 */
open class DiscordGateway(
    protected var token: String,
    protected val onAuthFailure: (suspend () -> Unit)? = null,
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mapAdapter = MOSHI.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    @Volatile
    private var socket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var seq: Int? = null

    @Volatile
    private var acked: Boolean = true

    @Volatile
    private var ready: Boolean = false

    @Volatile
    protected var closed: Boolean = false

    /** Latest presence to (re)apply once READY / after a reconnect. null = clear. */
    @Volatile
    private var pendingActivity: DiscordActivity? = null

    @Volatile
    private var pendingStatus: String = "online"

    open fun connect() {
        closed = false
        openSocket()
    }

    private fun openSocket() {
        cleanupSocket()
        ready = false
        Log.d(TAG, "[discord] gateway opening ${DiscordConfig.GATEWAY_URL}")
        try {
            val req = Request.Builder().url(DiscordConfig.GATEWAY_URL).build()
            lateinit var created: WebSocket
            created = httpClient.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (webSocket === socket) onRawMessage(text)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (webSocket === socket) onDone(code)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (webSocket !== socket) return
                        Log.d(TAG, "[discord] gateway socket error: ${t.message}")
                        onDone(response?.code)
                    }
                },
            )
            socket = created
        } catch (t: Throwable) {
            Log.d(TAG, "[discord] gateway connect failed: ${t.message}")
            scheduleReconnect()
        }
    }

    private fun onRawMessage(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: run {
            Log.d(TAG, "[discord] gateway bad json")
            return
        }
        if (!obj.isNull("s")) {
            seq = obj.optInt("s")
        }
        when (if (obj.isNull("op")) -1 else obj.optInt("op", -1)) {
            10 -> { // HELLO
                val d = obj.optJSONObject("d") ?: return
                val interval = d.optLong("heartbeat_interval", 41250L)
                Log.d(TAG, "[discord] gateway HELLO heartbeat=${interval}ms — identifying")
                startHeartbeat(interval)
                identify()
            }
            11 -> acked = true
            1 -> sendHeartbeat()
            7 -> {
                Log.d(TAG, "[discord] gateway requested reconnect (op 7)")
                reconnect()
            }
            9 -> {
                Log.d(TAG, "[discord] gateway invalid session (op 9) — token/identify rejected")
                scope.launch { onInvalidSession() }
            }
            0 -> {
                val t = obj.optString("t", "")
                if (t == "READY") {
                    ready = true
                    val user = obj.optJSONObject("d")?.optJSONObject("user")
                    val name = user?.optString("username")?.ifEmpty { null }
                        ?: user?.optString("global_name")?.ifEmpty { null }
                        ?: "?"
                    Log.d(TAG, "[discord] gateway READY as $name — pushing presence")
                    sendPresence(pendingActivity, pendingStatus)
                }
            }
        }
    }

    private fun identify() {
        Log.d(TAG, "[discord] gateway IDENTIFY")
        send(
            mapOf(
                "op" to 2,
                "d" to mapOf(
                    "token" to token,
                    "capabilities" to 0,
                    "properties" to mapOf(
                        "os" to "Android",
                        "browser" to "Discord Android",
                        "device" to DiscordConfig.APP_NAME,
                    ),
                    "presence" to mapOf(
                        "status" to "online",
                        "since" to 0,
                        "activities" to emptyList<Any>(),
                        "afk" to false,
                    ),
                    "compress" to false,
                ),
            ),
        )
    }

    /** Set (or clear, with null) the presence. Buffered until READY. */
    open fun setPresence(activity: DiscordActivity?, status: String = "online") {
        pendingActivity = activity
        pendingStatus = status
        if (ready) {
            sendPresence(activity, status)
        } else {
            val desc = if (activity == null) "clear" else "type=${activity.type} ${activity.name}"
            Log.d(TAG, "[discord] presence queued until READY: $desc")
        }
    }

    /**
     * Push an empty activity list, wait for the frame to flush, then drop the
     * socket.
     */
    open suspend fun clearThenClose() {
        if (closed) return
        setPresence(null, status = pendingStatus)
        delay(400)
        close()
    }

    private fun sendPresence(a: DiscordActivity?, status: String) {
        if (a == null) {
            Log.d(TAG, "[discord] sending presence clear")
        } else {
            Log.d(
                TAG,
                "[discord] sending presence type=${a.type} name=\"${a.name}\" " +
                    "details=${a.details} start=${a.startMs} end=${a.endMs}",
            )
        }
        send(
            mapOf(
                "op" to 3,
                "d" to discordPresenceUpdate(a, DiscordConfig.applicationId, status = status),
            ),
        )
    }

    private fun startHeartbeat(intervalMs: Long) {
        heartbeatJob?.cancel()
        acked = true
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                if (!acked) {
                    Log.d(TAG, "[discord] gateway heartbeat missed — reconnecting")
                    reconnect()
                    return@launch
                }
                sendHeartbeat()
            }
        }
    }

    private suspend fun onInvalidSession() {
        val handler = onAuthFailure
        if (handler != null) {
            handler()
            if (closed || socket == null) return
        }
        reconnect()
    }

    open fun updateToken(token: String) {
        this.token = token
        Log.d(TAG, "[discord] gateway token rotated — re-identifying")
        reconnect()
    }

    private fun sendHeartbeat() {
        acked = false
        send(mapOf("op" to 1, "d" to seq))
    }

    private fun send(data: Map<String, Any?>) {
        try {
            val encoded = mapAdapter.toJson(data)
            socket?.send(encoded)
        } catch (t: Throwable) {
            Log.d(TAG, "[discord] gateway send failed: ${t.message}")
        }
    }

    private fun onDone(code: Int?) {
        Log.d(TAG, "[discord] gateway socket closed code=$code ready=$ready closed=$closed")
        if (!closed) scheduleReconnect()
    }

    private fun scheduleReconnect() {
        cleanupSocket()
        if (closed) return
        Log.d(TAG, "[discord] gateway reconnect in 5s")
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(5000)
            if (!closed) openSocket()
        }
    }

    private fun reconnect() {
        if (closed) return
        openSocket()
    }

    private fun cleanupSocket() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        val prev = socket
        socket = null
        ready = false
        try {
            prev?.close(1000, "reconnect")
        } catch (_: Throwable) {
        }
    }

    open suspend fun close() {
        closed = true
        cleanupSocket()
        pendingActivity = null
    }

    companion object {
        private const val TAG = "DiscordGateway"
        private val MOSHI: Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }
}
