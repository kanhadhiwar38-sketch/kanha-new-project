/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/auth/auth_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import android.util.Log
import com.example.core.di.AuthStateSnapshot
import com.example.core.di.AuthStatusSnapshot
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.notify.PushService
import com.example.core.supabase.PostgrestException
import com.example.core.supabase.SupabaseService
import com.example.core.supabase.SupabaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "AuthCubit"

enum class AuthStatus {
    UNKNOWN,
    AUTHENTICATED,
    UNAUTHENTICATED,
}

data class AuthUser(
    val id: String,
    val name: String,
    val email: String,
    val avatarPath: String? = null,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "email" to email,
        "avatarPath" to avatarPath,
    )

    companion object {
        fun fromSupabase(u: SupabaseUser, profile: Map<String, Any?>? = null): AuthUser {
            val metaName = u.userMetadata["name"]?.toString().orEmpty()
            val profName = profile?.get("display_name")?.toString().orEmpty()
            val email = u.email.orEmpty()
            val resolvedName = profName.ifEmpty {
                metaName.ifEmpty {
                    email.substringBefore('@', "")
                }
            }
            val avatarPath = profile?.get("avatar_path")?.toString()?.takeIf { it.isNotEmpty() }
            return AuthUser(
                id = u.id,
                name = resolvedName,
                email = email,
                avatarPath = avatarPath,
            )
        }

        fun fromJson(json: Map<String, Any?>): AuthUser = AuthUser(
            id = json["id"]?.toString().orEmpty(),
            name = json["name"]?.toString().orEmpty(),
            email = json["email"]?.toString().orEmpty(),
            avatarPath = json["avatarPath"]?.toString()?.takeIf { it.isNotEmpty() },
        )
    }
}

data class AuthState(
    val status: AuthStatus = AuthStatus.UNKNOWN,
    val user: AuthUser? = null,
    val avatarUrl: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val needsReconnect: Boolean = false,
) {
    val isLoggedIn: Boolean
        get() = status == AuthStatus.AUTHENTICATED && user != null

    val displayName: String
        get() = user?.name?.takeIf { it.isNotBlank() } ?: user?.email.orEmpty()

    fun toSnapshot(): AuthStateSnapshot = AuthStateSnapshot(
        status = when (status) {
            AuthStatus.UNKNOWN -> AuthStatusSnapshot.UNKNOWN
            AuthStatus.AUTHENTICATED -> AuthStatusSnapshot.LOGGED_IN
            AuthStatus.UNAUTHENTICATED -> AuthStatusSnapshot.LOGGED_OUT
        },
        userId = user?.id,
    )
}

/**
 * Native Android state manager migrating `AuthCubit` (`lib/features/auth/auth_cubit.dart`).
 */
class AuthCubit(
    private val sb: SupabaseService,
    private val offlineCheck: () -> Boolean = { false },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AuthState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    val currentState: AuthState
        get() = _state.value

    val hasLiveSession: Boolean
        get() = runCatching {
            sb.client.auth.currentSession != null && sb.client.auth.currentUser != null
        }.getOrDefault(false)

    private var revalidating = false
    private var lastRevalidateMs: Long = 0L

    private fun box(): SafeBox? = runCatching {
        if (isBoxOpen(CACHE_BOX_NAME)) openBoxSafelyBlocking(CACHE_BOX_NAME) else null
    }.getOrNull()

    fun restore() {
        val currentUser = runCatching { sb.client.auth.currentUser }.getOrNull()
        if (currentUser != null) {
            val cached = readCachedUser()
            val optimistic = if (cached != null && cached.id == currentUser.id) {
                cached
            } else {
                AuthUser.fromSupabase(currentUser)
            }
            _state.value = AuthState(
                status = AuthStatus.AUTHENTICATED,
                user = optimistic,
                avatarUrl = avatarFromUser(optimistic),
            )
            scope.launch { validateAndRefresh(currentUser) }
            return
        }

        val cached = readCachedUser()
        if (cached != null) {
            _state.value = AuthState(
                status = AuthStatus.AUTHENTICATED,
                user = cached,
                avatarUrl = avatarFromUser(cached),
                needsReconnect = true,
            )
            return
        }

        _state.value = AuthState(status = AuthStatus.UNAUTHENTICATED)
    }

    private suspend fun validateAndRefresh(authUser: SupabaseUser) {
        if (offlineCheck()) return

        var tokenValid = true
        try {
            val refreshed = withTimeoutOrNull(8_000L) {
                sb.client.auth.refreshSession()
            }
            if (refreshed == null && sb.client.auth.currentSession != null) {
                tokenValid = false
            }
        } catch (e: PostgrestException) {
            val code = e.statusCode ?: 0
            if (code in 400..499) {
                tokenValid = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Network timeout/IO — keep optimistic session; don't nag.
        }

        val activeUser = sb.client.auth.currentUser
        if (!tokenValid || activeUser == null) {
            val cached = readCachedUser() ?: AuthUser.fromSupabase(authUser)
            _state.value = _state.value.copy(
                status = AuthStatus.AUTHENTICATED,
                user = cached,
                avatarUrl = avatarFromUser(cached),
                needsReconnect = true,
            )
            return
        }

        val profile = loadProfile(activeUser.id)
        val fresh = AuthUser.fromSupabase(activeUser, profile)
        writeCachedUser(fresh)
        _state.value = _state.value.copy(
            status = AuthStatus.AUTHENTICATED,
            user = fresh,
            avatarUrl = avatarFromUser(fresh),
            needsReconnect = false,
            error = null,
        )
    }

    suspend fun adoptCurrentSession() {
        val currentUser = sb.client.auth.currentUser ?: return
        val profile = loadProfile(currentUser.id)
        val fresh = AuthUser.fromSupabase(currentUser, profile)
        writeCachedUser(fresh)
        _state.value = AuthState(
            status = AuthStatus.AUTHENTICATED,
            user = fresh,
            avatarUrl = avatarFromUser(fresh),
            needsReconnect = false,
        )
    }

    private suspend fun loadProfile(userId: String): Map<String, Any?>? {
        return try {
            withTimeoutOrNull(6_000L) {
                sb.client.postgrest
                    .from("profiles")
                    .select()
                    .eq("id", userId)
                    .maybeSingle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun login(email: String, password: String): Boolean {
        _state.value = _state.value.copy(busy = true, error = null)
        return try {
            sb.client.auth.signInWithPassword(email, password)
            emitFromCurrentUser()
        } catch (e: PostgrestException) {
            _state.value = _state.value.copy(busy = false, error = e.message)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.value = _state.value.copy(busy = false, error = "Something went wrong")
            false
        }
    }

    suspend fun reconnect(password: String): Boolean {
        val email = _state.value.user?.email.orEmpty()
        if (email.isEmpty()) return false
        _state.value = _state.value.copy(busy = true, error = null)
        return try {
            sb.client.auth.signInWithPassword(email, password)
            val ok = emitFromCurrentUser()
            if (ok) {
                _state.value = _state.value.copy(needsReconnect = false)
            }
            ok
        } catch (e: PostgrestException) {
            _state.value = _state.value.copy(busy = false, error = e.message)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.value = _state.value.copy(busy = false, error = "Something went wrong")
            false
        }
    }

    suspend fun ensureFreshSession(): Boolean {
        if (_state.value.user == null) return false
        if (offlineCheck()) return hasLiveSession
        val session = sb.client.auth.currentSession
        if (session == null || session.refreshToken.isNullOrEmpty()) return false
        return try {
            val res = withTimeoutOrNull(8_000L) { sb.client.auth.refreshSession() }
            if (res == null || sb.client.auth.currentUser == null) return false
            if (_state.value.needsReconnect) {
                _state.value = _state.value.copy(needsReconnect = false)
            }
            true
        } catch (e: PostgrestException) {
            val code = e.statusCode ?: 0
            if (code in 400..499) false else hasLiveSession
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            hasLiveSession
        }
    }

    suspend fun revalidateIfFlagged(force: Boolean = false) {
        if (!_state.value.needsReconnect || revalidating) return
        val now = System.currentTimeMillis()
        if (!force && lastRevalidateMs > 0L && now - lastRevalidateMs < REVALIDATE_COOLOFF_MS) {
            return
        }
        revalidating = true
        lastRevalidateMs = now
        try {
            ensureFreshSession()
        } finally {
            revalidating = false
        }
    }

    private suspend fun emitFromCurrentUser(): Boolean {
        val authUser = sb.client.auth.currentUser
        if (authUser == null) {
            _state.value = _state.value.copy(busy = false, error = "Authentication failed")
            return false
        }
        val profile = loadProfile(authUser.id)
        val u = AuthUser.fromSupabase(authUser, profile)
        writeCachedUser(u)
        _state.value = AuthState(
            status = AuthStatus.AUTHENTICATED,
            user = u,
            avatarUrl = avatarFromUser(u),
            busy = false,
            error = null,
            needsReconnect = false,
        )
        return true
    }

    suspend fun signUp(name: String, email: String, password: String): Boolean {
        _state.value = _state.value.copy(busy = true, error = null)
        return try {
            sb.client.auth.signUp(
                email = email,
                password = password,
                data = mapOf("name" to name),
            )
            val authUser = sb.client.auth.currentUser
            if (authUser == null) {
                _state.value = _state.value.copy(busy = false, error = "Sign up failed")
                return false
            }
            sb.client.postgrest.from("profiles").upsert(
                mapOf(
                    "id" to authUser.id,
                    "display_name" to name,
                ),
            )
            val u = AuthUser.fromSupabase(authUser, mapOf("display_name" to name))
            writeCachedUser(u)
            _state.value = AuthState(
                status = AuthStatus.AUTHENTICATED,
                user = u,
                avatarUrl = avatarFromUser(u),
                busy = false,
                error = null,
                needsReconnect = false,
            )
            true
        } catch (e: PostgrestException) {
            _state.value = _state.value.copy(busy = false, error = e.message)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.value = _state.value.copy(busy = false, error = "Something went wrong")
            false
        }
    }

    suspend fun sendRecovery(email: String): String? {
        return try {
            sb.client.auth.resetPasswordForEmail(email)
            null
        } catch (e: PostgrestException) {
            e.message
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            "Could not send the reset email"
        }
    }

    suspend fun logout() {
        runCatching { PushService.instance.unregisterAccount() }
        runCatching {
            withTimeoutOrNull(5_000L) {
                sb.client.auth.signOut()
            }
        }
        clearCachedUser()
        _state.value = AuthState(status = AuthStatus.UNAUTHENTICATED)
    }

    suspend fun updateName(name: String): Boolean {
        return try {
            val uid = sb.currentUserId() ?: return false
            sb.client.postgrest.from("profiles").upsert(
                mapOf(
                    "id" to uid,
                    "display_name" to name,
                ),
            )
            sb.client.auth.updateUser(mapOf("name" to name))
            val current = _state.value.user ?: return false
            val u = current.copy(name = name)
            writeCachedUser(u)
            _state.value = _state.value.copy(user = u)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun updateAvatar(bytes: ByteArray, ext: String = "jpg"): Boolean {
        _state.value = _state.value.copy(busy = true, error = null)
        return try {
            val uid = sb.currentUserId()
            if (uid == null) {
                _state.value = _state.value.copy(busy = false, error = "Couldn't update photo")
                return false
            }
            val oldPath = _state.value.user?.avatarPath
            val safeExt = ext.lowercase().takeIf { it.isNotBlank() } ?: "jpg"
            val name = "${System.currentTimeMillis()}_${bytes.contentHashCode().toUInt()}"
            val objectPath = "$uid/$name.$safeExt"
            val mime = when (safeExt) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            sb.client.storage.from("avatars").upload(objectPath, bytes, mime)
            sb.client.postgrest.from("profiles").upsert(
                mapOf(
                    "id" to uid,
                    "avatar_path" to objectPath,
                ),
            )
            val current = _state.value.user
            val u = current?.copy(avatarPath = objectPath)
            if (u != null) writeCachedUser(u)
            _state.value = _state.value.copy(
                user = u,
                avatarUrl = sb.avatarUrl(objectPath),
                busy = false,
            )
            if (!oldPath.isNullOrEmpty() && oldPath != objectPath) {
                runCatching { sb.client.storage.from("avatars").remove(listOf(oldPath)) }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "updateAvatar failed: ${e.message}")
            _state.value = _state.value.copy(busy = false, error = "Couldn't update photo")
            false
        }
    }

    private fun avatarFromUser(u: AuthUser): String? {
        val path = u.avatarPath ?: return null
        if (path.isEmpty()) return null
        val url = sb.avatarUrl(path)
        if (url in deadAvatars) return null
        scope.launch { verifyAvatar(url) }
        return url
    }

    private suspend fun verifyAvatar(url: String) {
        if (!checkedAvatars.add(url)) return
        val statusCode = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).head().build()
                avatarCheckClient.newCall(req).execute().use { it.code }
            }.getOrNull()
        }
        if (statusCode != null && statusCode in 400..499) {
            deadAvatars.add(url)
            if (_state.value.avatarUrl == url) {
                _state.value = _state.value.copy(avatarUrl = null)
            }
        }
    }

    private fun readCachedUser(): AuthUser? {
        return try {
            val raw = box()?.get(USER_KEY) as? String ?: return null
            if (raw.isEmpty()) return null
            val obj = JSONObject(raw)
            val map = buildMap<String, Any?> {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, if (obj.isNull(k)) null else obj.opt(k))
                }
            }
            AuthUser.fromJson(map)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeCachedUser(u: AuthUser) {
        runCatching {
            val json = JSONObject(u.toJson()).toString()
            box()?.put(USER_KEY, json)
        }
    }

    private fun clearCachedUser() {
        runCatching { box()?.delete(USER_KEY) }
    }

    companion object {
        const val CACHE_BOX_NAME = "auth_cache"
        private const val USER_KEY = "user"
        private const val REVALIDATE_COOLOFF_MS = 60_000L

        private val deadAvatars = HashSet<String>()
        private val checkedAvatars = HashSet<String>()

        private val avatarCheckClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        }
    }
}
