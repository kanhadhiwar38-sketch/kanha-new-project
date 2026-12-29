/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/push_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import com.example.core.announce.Announcement
import com.example.core.announce.AnnouncementStore
import com.example.core.di.sl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

data class PushRemoteMessage(
    val messageId: String? = null,
    val title: String? = null,
    val body: String? = null,
    val imageUrl: String? = null,
    val sentTimeMs: Long? = null,
    val data: Map<String, String> = emptyMap(),
)

interface PushMessagingBackend {
    val foregroundMessages: Flow<PushRemoteMessage> get() = emptyFlow()
    val openedMessages: Flow<PushRemoteMessage> get() = emptyFlow()
    val tokenRefreshes: Flow<String> get() = emptyFlow()
    suspend fun requestPermission()
    suspend fun subscribeToTopic(topic: String)
    suspend fun getToken(): String?
    suspend fun getInitialMessage(): PushRemoteMessage?
}

interface PushCommentApiBridge {
    suspend fun listUnreadCount(): Int
    suspend fun registerToken(token: String, platform: String)
    suspend fun unregisterToken(token: String)
}

interface PushAuthBridge {
    val isLoggedIn: Boolean
    val loggedInFlow: StateFlow<Boolean>
}

object PushServiceHooks {
    @Volatile
    var messagingBackend: PushMessagingBackend? = null

    @Volatile
    var commentApi: PushCommentApiBridge? = null

    @Volatile
    var authBridge: PushAuthBridge? = null

    @Volatile
    var openCommentThread: (suspend (subjectKey: String?, commentId: Int?) -> Unit)? = null
}

/**
 * Exact Kotlin port of `PushService` from
 * `lib/core/notify/push_service.dart`.
 *
 * Manages Firebase Cloud Messaging `all` topic subscriptions, foreground
 * notification rendering, comment notification token registration, and idempotent
 * recording into [AnnouncementStore].
 */
class PushService private constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var inited: Boolean = false

    @Volatile
    private var token: String? = null

    private val _commentUnread = MutableStateFlow(0)
    val commentUnread: StateFlow<Int> = _commentUnread.asStateFlow()

    private val isLoggedIn: Boolean
        get() = PushServiceHooks.authBridge?.isLoggedIn == true

    suspend fun init() {
        if (inited) return
        inited = true
        val backend = PushServiceHooks.messagingBackend ?: return

        runCatching { backend.requestPermission() }
        runCatching { backend.subscribeToTopic("all") }

        scope.launch { bindAccount(backend) }

        scope.launch {
            backend.foregroundMessages.collect { msg ->
                val hasNotif = msg.title != null || msg.body != null
                if (hasNotif && !isComment(msg)) {
                    NotificationService.instance.showMessage(
                        id = msg.hashCode() and 0x7FFFFFFF,
                        title = msg.title ?: "Zangetsu",
                        body = msg.body.orEmpty(),
                        imageUrl = msg.imageUrl,
                    )
                }
                if (isComment(msg)) {
                    scope.launch { refreshCommentUnread() }
                }
                record(msg)
            }
        }

        scope.launch {
            backend.openedMessages.collect { msg -> opened(msg) }
        }

        runCatching { backend.getInitialMessage() }.getOrNull()?.let { opened(it) }
    }

    private suspend fun bindAccount(backend: PushMessagingBackend) {
        val auth = PushServiceHooks.authBridge ?: return
        scope.launch {
            backend.tokenRefreshes.collect { t ->
                token = t
                if (isLoggedIn) scope.launch { register() }
            }
        }

        var was = auth.isLoggedIn
        if (was) scope.launch { register() }
        auth.loggedInFlow.collect { now ->
            if (now && !was) scope.launch { register() }
            was = now
        }
    }

    suspend fun refreshCommentUnread() {
        runCatching {
            val unread = PushServiceHooks.commentApi?.listUnreadCount() ?: return
            _commentUnread.value = unread
        }
    }

    private suspend fun register() {
        runCatching {
            val backend = PushServiceHooks.messagingBackend ?: return
            val t = token ?: backend.getToken()?.also { token = it } ?: return
            PushServiceHooks.commentApi?.registerToken(t, "android")
            refreshCommentUnread()
        }
    }

    suspend fun unregisterAccount() {
        val t = token ?: return
        val api = PushServiceHooks.commentApi ?: return
        withTimeoutOrNull(4_000L) {
            runCatching { api.unregisterToken(t) }
        }
    }

    private fun opened(msg: PushRemoteMessage) {
        if (!isComment(msg)) {
            record(msg)
            return
        }
        val subjectKey = msg.data["subject_key"]
        val commentId = msg.data["comment_id"]?.toIntOrNull()
        scope.launch {
            PushServiceHooks.openCommentThread?.invoke(subjectKey, commentId)
        }
    }

    fun record(msg: PushRemoteMessage) {
        if ((msg.title == null && msg.body == null) || isComment(msg)) return
        try {
            val store = sl.getOrNull<AnnouncementStore>() ?: return
            val id = "push_${msg.messageId ?: msg.hashCode().toString()}"
            if (store.has(id)) return

            val rawLink = msg.data["url"] ?: msg.data["link"]
            val link = rawLink?.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
            val whenMs = msg.sentTimeMs ?: System.currentTimeMillis()
            store.saveNew(
                Announcement(
                    id = id,
                    title = msg.title ?: "Zangetsu",
                    body = msg.body.orEmpty(),
                    actionLabel = if (link != null) "Open" else null,
                    actionUrl = link,
                    date = today(whenMs),
                    imageUrl = msg.imageUrl,
                ),
                receivedAt = whenMs,
            )
        } catch (_: Throwable) {
        }
    }

    companion object {
        val instance: PushService = PushService()
        private val COMMENT_KINDS = setOf("reply", "votes", "moderation")

        fun isComment(msg: PushRemoteMessage): Boolean =
            COMMENT_KINDS.contains(msg.data["kind"])

        private fun today(ms: Long): String {
            val cal = Calendar.getInstance().apply { timeInMillis = ms }
            return "%04d-%02d-%02d".format(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
        }
    }
}
