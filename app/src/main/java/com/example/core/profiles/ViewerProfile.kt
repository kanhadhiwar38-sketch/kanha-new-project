/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/viewer_profile.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.supabase.CloudPostgrest
import com.example.core.supabase.PostgrestClient
import com.example.core.supabase.PostgrestException
import com.example.core.supabase.SupabaseService
import com.example.core.theme.ThemeController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import java.security.SecureRandom
import kotlin.math.min

data class ViewerProfile(
    val id: String,
    val name: String,
    val bio: String = "",
    val avatar: Int = 0,
    val isKids: Boolean = false,
    val photoUrl: String? = null,
    val coverUrl: String? = null,
    val accentColor: Long? = null,
    val materialYou: Boolean? = null,
    val amoled: Boolean? = null,
) {
    val isDefault: Boolean
        get() = id == kDefaultProfileId

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "bio" to bio,
        "avatar" to avatar,
        "isKids" to isKids,
        "photoUrl" to photoUrl,
        "coverUrl" to coverUrl,
        "accentColor" to accentColor,
        "materialYou" to materialYou,
        "amoled" to amoled,
    )

    fun copyWith(
        name: String? = this.name,
        bio: String? = this.bio,
        avatar: Int? = this.avatar,
        isKids: Boolean? = this.isKids,
        photoUrl: String? = this.photoUrl,
        coverUrl: String? = this.coverUrl,
        accentColor: Long? = this.accentColor,
        materialYou: Boolean? = this.materialYou,
        amoled: Boolean? = this.amoled,
        clearPhotoUrl: Boolean = false,
        clearCoverUrl: Boolean = false,
    ): ViewerProfile = ViewerProfile(
        id = id,
        name = name ?: this.name,
        bio = bio ?: this.bio,
        avatar = avatar ?: this.avatar,
        isKids = isKids ?: this.isKids,
        photoUrl = if (clearPhotoUrl) null else (photoUrl ?: this.photoUrl),
        coverUrl = if (clearCoverUrl) null else (coverUrl ?: this.coverUrl),
        accentColor = accentColor ?: this.accentColor,
        materialYou = materialYou ?: this.materialYou,
        amoled = amoled ?: this.amoled,
    )

    companion object {
        fun fromJson(json: Map<*, *>): ViewerProfile = ViewerProfile(
            id = json["id"] as String,
            name = json["name"] as String,
            bio = json["bio"] as? String ?: "",
            avatar = (json["avatar"] as? Number)?.toInt() ?: 0,
            isKids = json["isKids"] == true,
            photoUrl = json["photoUrl"] as? String,
            coverUrl = json["coverUrl"] as? String,
            accentColor = (json["accentColor"] as? Number)?.toLong(),
            materialYou = json["materialYou"] as? Boolean,
            amoled = json["amoled"] as? Boolean,
        )
    }
}

class ViewerProfileRemote(
    service: SupabaseService,
    vpsClient: PostgrestClient? = null,
    accessToken: (() -> String?)? = null,
) {
    private val cloud = CloudPostgrest(
        service = service,
        vpsClient = vpsClient,
        accessToken = accessToken,
    )

    suspend fun listFor(userId: String): List<Map<String, Any?>> {
        val rows = cloud
            .from("viewer_profiles")
            .select()
            .eq("user_key", userId)
            .order("created_at")
            .executeList()
        return try {
            val deletions = cloud
                .from("viewer_profile_deletions")
                .select("profile_id")
                .eq("user_key", userId)
                .executeList()
            rows + deletions.map { row -> LinkedHashMap(row).apply { put("deleted", true) } }
        } catch (error: PostgrestException) {
            if (error.code != "PGRST205" && error.code != "42P01") throw error
            rows
        }
    }

    suspend fun upsert(userId: String, profile: ViewerProfile) {
        cloud.from("viewer_profiles").upsert(
            linkedMapOf<String, Any?>(
                "user_key" to userId,
                "profile_id" to profile.id,
                "name" to profile.name,
                "bio" to profile.bio,
                "avatar" to profile.avatar,
                "is_kids" to profile.isKids,
                "photo_url" to profile.photoUrl,
                // NULL means an older client omitted this field; "" means remove it.
                "cover_url" to (profile.coverUrl ?: ""),
                "accent_color" to profile.accentColor,
                "material_you" to profile.materialYou,
                "amoled" to profile.amoled,
            ),
        )
    }

    suspend fun delete(userId: String, profileId: String) {
        cloud.from("viewer_profiles").delete().match(
            linkedMapOf<String, Any?>(
                "user_key" to userId,
                "profile_id" to profileId,
            ),
        ).execute()
    }
}

private enum class PendingProfileWrite {
    CREATE,
    UPDATE,
    ;

    val wireName: String
        get() = name.lowercase()
}

/**
 * Profiles belong to the signed-in account. Library stores read [activeId]
 * at call time (`lib/core/profiles/viewer_profile.dart`).
 */
class ViewerProfileStore(
    private val remote: ViewerProfileRemote? = null,
    private val currentUserId: (() -> String?)? = null,
    private val deleteAvatar: (suspend (String) -> Boolean)? = null,
    var onProfileDataDeleted: (suspend (owner: String, profileId: String) -> Unit)? = null,
) {
    private var loadRequest: Int = 0
    private var loadedOwner: String? = null
    private var profileList: List<ViewerProfile> = emptyList()

    private val _active = MutableStateFlow<ViewerProfile?>(null)
    val active: StateFlow<ViewerProfile?> = _active.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _contextRevision = MutableStateFlow(0)
    val contextRevision: StateFlow<Int> = _contextRevision.asStateFlow()

    val profiles: List<ViewerProfile>
        get() = profileList.toList()

    val recoverableProfiles: List<ViewerProfile>
        get() {
            val owner = loadedOwner ?: ownerKeyNow
            val dismissed = dismissedRecoveryIds(owner)
            return readProfiles(recoveryKey(owner)).filter { it.id !in dismissed }
        }

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val ownerKeyNow: String
        get() = currentUserId?.invoke() ?: "local"

    private fun profilesKey(owner: String): String = "profiles:$owner"
    private fun activeKey(owner: String): String = "active:$owner"
    private fun pendingKey(owner: String): String = "pending:$owner"
    private fun recoveryKey(owner: String): String = "recoverable:$owner"
    private fun dismissedRecoveryKey(owner: String): String = "dismissed-recovery:$owner"

    private fun dismissedRecoveryIds(owner: String): Set<String> {
        val saved = box[dismissedRecoveryKey(owner)] as? List<*> ?: return emptySet()
        return saved.filterIsInstance<String>().toSet()
    }

    suspend fun dismissRecovery(profileId: String, owner: String) {
        if (owner != ownerKeyNow || owner != (loadedOwner ?: ownerKeyNow)) return
        val next = dismissedRecoveryIds(owner).toMutableSet().apply { add(profileId) }.toList()
        box.put(dismissedRecoveryKey(owner), next)
        if (owner == ownerKeyNow) {
            _revision.value += 1
        }
    }

    val activeProfile: ViewerProfile
        get() = _active.value ?: ViewerProfile(id = kDefaultProfileId, name = "Home")

    val activeId: String
        get() = activeProfile.id

    /** Guest mode must not read a signed-in account's legacy default bucket. */
    val dataProfileId: String
        get() {
            if (currentUserId?.invoke() != null) return activeId
            val hasAccountData = box[ISOLATED_GUEST_KEY] == true ||
                box.keys.any { k ->
                    k.startsWith("profiles:") && k != profilesKey("local")
                }
            return if (hasAccountData) kGuestProfileId else activeId
        }

    suspend fun isolateGuestData() {
        if (box[ISOLATED_GUEST_KEY] == true) return
        box.put(ISOLATED_GUEST_KEY, true)
        if (currentUserId?.invoke() != null) return
        _contextRevision.value += 1
        _active.value = activeProfile.copyWith()
        _revision.value += 1
    }

    val ownerKey: String
        get() = loadedOwner ?: ownerKeyNow

    val adultMetadataAllowed: Boolean
        get() = !activeProfile.isKids

    val isLoadedForCurrentUser: Boolean
        get() = loadedOwner == ownerKeyNow

    val askOnLaunch: Boolean
        get() = (box[ASK_ON_LAUNCH_KEY] as? Boolean) ?: true

    suspend fun setAskOnLaunch(value: Boolean) {
        box.put(ASK_ON_LAUNCH_KEY, value)
        _revision.value += 1
    }

    private fun pendingMap(owner: String): MutableMap<String, PendingProfileWrite> {
        return when (val raw = box[pendingKey(owner)]) {
            is Map<*, *> -> {
                val out = LinkedHashMap<String, PendingProfileWrite>()
                for ((k, v) in raw) {
                    val id = k as? String ?: continue
                    val op = v as? String ?: continue
                    when (op) {
                        "create" -> out[id] = PendingProfileWrite.CREATE
                        "update" -> out[id] = PendingProfileWrite.UPDATE
                    }
                }
                out
            }
            is List<*> -> {
                val out = LinkedHashMap<String, PendingProfileWrite>()
                for (item in raw) {
                    if (item is String) out[item] = PendingProfileWrite.CREATE
                }
                out
            }
            else -> LinkedHashMap()
        }
    }

    private fun setPending(owner: String, id: String, operation: PendingProfileWrite?) {
        val pending = pendingMap(owner)
        if (operation == null) {
            pending.remove(id)
        } else {
            if (operation == PendingProfileWrite.CREATE ||
                pending[id] != PendingProfileWrite.CREATE
            ) {
                pending[id] = operation
            }
        }
        val wire = LinkedHashMap<String, String>(pending.size)
        for ((k, v) in pending) {
            wire[k] = v.wireName
        }
        box.put(pendingKey(owner), wire)
    }

    suspend fun loadForUser(
        displayName: String = "Home",
        attemptRemote: Boolean = true,
    ) {
        val request = ++loadRequest
        val userId = currentUserId?.invoke()
        val owner = userId ?: "local"
        if (userId != null && box[ISOLATED_GUEST_KEY] != true) {
            box.put(ISOLATED_GUEST_KEY, true)
            if (request != loadRequest || owner != ownerKeyNow) return
        }
        val local = readLocal(owner)
        val recoverable = readProfiles(recoveryKey(owner))
        val next = local.ifEmpty { listOf(defaultProfile(displayName)) }

        finishLoad(
            recoverable = recoverable,
            next = next,
            owner = owner,
            displayName = displayName,
            request = request,
        )

        val rem = remote ?: return
        if (userId == null || !attemptRemote) return
        try {
            withTimeout(10_000L) {
                mergeRemote(
                    remote = rem,
                    userId = userId,
                    local = local,
                    recoverable = recoverable,
                    owner = owner,
                    displayName = displayName,
                    request = request,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Offline or too slow: the local list applied above stays.
        }
    }

    private suspend fun mergeRemote(
        remote: ViewerProfileRemote,
        userId: String,
        local: List<ViewerProfile>,
        recoverable: List<ViewerProfile>,
        owner: String,
        displayName: String,
        request: Int,
    ) {
        fun isCurrentLoad(): Boolean = request == loadRequest && owner == ownerKeyNow
        try {
            val rows = remote.listFor(userId)
            if (!isCurrentLoad()) return

            val deletedIds = rows.mapNotNull { row ->
                val pid = row["profile_id"] as? String
                if (row["deleted"] == true && pid != null && pid != kDefaultProfileId) pid else null
            }.toSet()

            val cloud = rows.mapNotNull { row ->
                val pid = row["profile_id"] as? String
                if (pid != null && pid !in deletedIds && validRemoteProfile(row)) {
                    fromRemote(row)
                } else {
                    null
                }
            }

            val pending = pendingMap(owner)
            val cloudIds = cloud.mapTo(HashSet()) { it.id }

            val mergedRecoverableMap = LinkedHashMap<String, ViewerProfile>()
            for (profile in recoverable) {
                if (profile.id !in deletedIds && profile.id !in cloudIds) {
                    mergedRecoverableMap[profile.id] = profile
                }
            }
            for (profile in local) {
                if (profile.id != kDefaultProfileId &&
                    profile.id !in deletedIds &&
                    profile.id !in cloudIds &&
                    pending[profile.id] == null
                ) {
                    mergedRecoverableMap[profile.id] = profile
                }
            }
            val mergedRecoverable = mergedRecoverableMap.values.toList()

            val unsynced = local.filter { profile ->
                profile.id !in deletedIds && (
                    pending[profile.id] == PendingProfileWrite.CREATE ||
                        (pending[profile.id] == PendingProfileWrite.UPDATE && profile.id in cloudIds)
                    )
            }

            val deletedWhileOffline = buildSet {
                for (profile in local + recoverable) {
                    if (profile.id in deletedIds) add(profile.id)
                }
                for (profile in local) {
                    if (profile.id != kDefaultProfileId &&
                        pending[profile.id] == PendingProfileWrite.UPDATE &&
                        profile.id !in cloudIds
                    ) {
                        add(profile.id)
                    }
                }
            }

            val mergedMap = LinkedHashMap<String, ViewerProfile>()
            for (profile in cloud) mergedMap[profile.id] = profile
            for (profile in unsynced) mergedMap[profile.id] = profile
            val merged = mergedMap.values.toMutableList()

            if (merged.none { it.id == kDefaultProfileId }) {
                val fallback = local.firstOrNull { it.id == kDefaultProfileId }
                    ?: defaultProfile(displayName)
                merged.add(0, fallback)
                remote.upsert(userId, fallback)
                if (!isCurrentLoad()) return
            }

            for (profileId in deletedWhileOffline) {
                deleteLocalProfileData(profileId)
                setPending(owner, profileId, null)
                if (!isCurrentLoad()) return
            }

            for (profile in unsynced) {
                remote.upsert(userId, profile)
                if (!isCurrentLoad()) return
                setPending(owner, profile.id, null)
            }

            finishLoad(
                recoverable = mergedRecoverable,
                next = merged,
                owner = owner,
                displayName = displayName,
                request = request,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return
        }
    }

    private suspend fun finishLoad(
        recoverable: List<ViewerProfile>,
        next: List<ViewerProfile>,
        owner: String,
        displayName: String,
        request: Int,
    ) {
        fun isCurrentLoad(): Boolean = request == loadRequest && owner == ownerKeyNow
        val result = next.toMutableList()
        if (result.none { it.id == kDefaultProfileId }) {
            result.add(0, defaultProfile(displayName))
        }
        val defaultIdx = result.indexOfFirst { it.id == kDefaultProfileId }
        if (defaultIdx > 0) {
            result.add(0, result.removeAt(defaultIdx))
        }
        if (!isCurrentLoad()) return

        box.put(recoveryKey(owner), recoverable.map { it.toJson() })
        if (!isCurrentLoad()) return

        saveLocal(owner, result)
        if (!isCurrentLoad()) return

        loadedOwner = owner
        profileList = result.toList()
        val storedId = box[activeKey(owner)] as? String
        val chosen = result.firstOrNull { it.id == storedId }
            ?: result.first { it.id == kDefaultProfileId }
        _active.value = chosen
        applyTheme(chosen)
        _revision.value += 1
    }

    suspend fun create(
        name: String,
        bio: String = "",
        avatar: Int = 0,
        isKids: Boolean = false,
        photoUrl: String? = null,
        coverUrl: String? = null,
    ): ViewerProfile? {
        val normalized = name.trim()
        val normalizedBio = bio.trim()
        if (!validName(normalized) ||
            normalizedBio.codePointCount(0, normalizedBio.length) > MAX_BIO_LENGTH ||
            profileList.size >= MAX_PROFILES
        ) {
            return null
        }
        val profile = ViewerProfile(
            id = uuidV4(),
            name = normalized,
            bio = normalizedBio,
            avatar = avatar.coerceIn(0, 11),
            isKids = isKids,
            photoUrl = photoUrl,
            coverUrl = coverUrl,
        )
        profileList = profileList + profile
        saveLocal(loadedOwner ?: ownerKeyNow)
        saveRemote(profile, operation = PendingProfileWrite.CREATE)
        _revision.value += 1
        return profile
    }

    suspend fun restoreRecoverable(profileId: String): Boolean {
        val owner = loadedOwner
        val rem = remote
        if (owner == null ||
            owner != ownerKeyNow ||
            rem == null ||
            currentUserId?.invoke() == null ||
            profileList.size >= MAX_PROFILES
        ) {
            return false
        }
        val recoverable = readProfiles(recoveryKey(owner))
        val profile = recoverable.firstOrNull { it.id == profileId } ?: return false
        try {
            rem.upsert(owner, profile)
        } catch (_: Throwable) {
            return false
        }
        if (owner != ownerKeyNow) return false
        profileList = profileList + profile
        saveLocal(owner)
        box.put(
            recoveryKey(owner),
            recoverable.filter { it.id != profileId }.map { it.toJson() },
        )
        _revision.value += 1
        return true
    }

    suspend fun rename(profileId: String, name: String): Boolean {
        val normalized = name.trim()
        if (!validName(normalized) || profileList.none { it.id == profileId }) {
            return false
        }
        profileList = profileList.map { profile ->
            if (profile.id == profileId) profile.copyWith(name = normalized) else profile
        }
        saveLocal(loadedOwner ?: ownerKeyNow)
        val synced = saveRemote(profileList.first { it.id == profileId })
        refreshActive(profileId)
        return synced
    }

    suspend fun update(
        profileId: String,
        bio: String? = null,
        avatar: Int? = null,
        isKids: Boolean? = null,
        photoUrl: String? = null,
        clearPhotoUrl: Boolean = false,
        coverUrl: String? = null,
        clearCoverUrl: Boolean = false,
    ): Boolean {
        val index = profileList.indexOfFirst { it.id == profileId }
        val trimmedBio = bio?.trim()
        if (index < 0 ||
            (trimmedBio != null && trimmedBio.codePointCount(0, trimmedBio.length) > MAX_BIO_LENGTH)
        ) {
            return false
        }
        val previous = profileList[index]
        val updated = previous.copyWith(
            bio = trimmedBio,
            avatar = avatar?.coerceIn(0, 11),
            isKids = isKids,
            photoUrl = photoUrl,
            clearPhotoUrl = clearPhotoUrl,
            coverUrl = coverUrl,
            clearCoverUrl = clearCoverUrl,
        )
        val activePolicyChanged = activeId == profileId && previous.isKids != updated.isKids
        profileList = profileList.toMutableList().apply { set(index, updated) }.toList()
        saveLocal(loadedOwner ?: ownerKeyNow)
        val synced = saveRemote(updated)
        refreshActive(profileId)
        if (activePolicyChanged) _contextRevision.value += 1
        return synced
    }

    suspend fun updateTheme(
        profileId: String,
        accentColor: Long? = null,
        materialYou: Boolean? = null,
        amoled: Boolean? = null,
    ): Boolean {
        val index = profileList.indexOfFirst { it.id == profileId }
        if (index < 0) return false
        val updated = profileList[index].copyWith(
            accentColor = accentColor,
            materialYou = materialYou,
            amoled = amoled,
        )
        profileList = profileList.toMutableList().apply { set(index, updated) }.toList()
        saveLocal(loadedOwner ?: ownerKeyNow)
        if (activeId == profileId) {
            _active.value = updated
            applyTheme(updated)
        }
        _revision.value += 1
        return saveRemote(updated)
    }

    suspend fun switchTo(profileId: String) {
        val profile = profileList.firstOrNull { it.id == profileId } ?: return
        if (profile.id == activeId) return
        val owner = loadedOwner ?: ownerKeyNow
        applyTheme(profile)
        if (owner != ownerKeyNow || owner != (loadedOwner ?: ownerKeyNow)) return
        _active.value = profile
        box.put(activeKey(owner), profile.id)
        _revision.value += 1
        _contextRevision.value += 1
    }

    suspend fun delete(profileId: String): Boolean {
        val owner = loadedOwner ?: ownerKeyNow
        if (owner != ownerKeyNow ||
            profileId == kDefaultProfileId ||
            profileList.size <= 1 ||
            profileList.none { it.id == profileId }
        ) {
            return false
        }
        val profile = profileList.first { it.id == profileId }
        val photoUrl = profile.photoUrl
        val coverUrl = profile.coverUrl
        val photoIsShared = photoUrl != null &&
            profileList.any { other -> other.id != profileId && other.photoUrl == photoUrl }
        val userId = currentUserId?.invoke()
        if (userId != null && remote != null) {
            try {
                remote.delete(userId, profileId)
            } catch (_: Throwable) {
                return false
            }
        }
        if (owner != ownerKeyNow || owner != (loadedOwner ?: ownerKeyNow)) return false

        loadRequest++
        val remaining = profileList.filter { it.id != profileId }
        profileList = remaining
        saveLocal(owner, remaining)
        _revision.value += 1
        if (activeId == profileId) {
            switchTo(kDefaultProfileId)
        }
        setPending(owner, profileId, null)
        dismissRecovery(profileId, owner = owner)
        deleteLocalProfileData(profileId)
        onProfileDataDeleted?.invoke(owner, profileId)

        if (photoUrl != null && !photoIsShared) {
            runCatching { deleteAvatar?.invoke(photoUrl) }
        }
        if (coverUrl != null &&
            coverUrl != photoUrl &&
            profileList.none { other -> other.photoUrl == coverUrl || other.coverUrl == coverUrl }
        ) {
            runCatching { deleteAvatar?.invoke(coverUrl) }
        }
        return true
    }

    private fun deleteLocalProfileData(profileId: String) {
        val prefix = profileScopePrefix(profileId)
        val boxes = listOf(
            "my_list",
            "watch_history",
            "read_history",
            "resume_positions",
            "read_positions",
            "list_status",
            "list_categories",
            "library_sync_meta",
            "stats_activity",
        )
        for (name in boxes) {
            if (!isBoxOpen(name)) continue
            val b = openBoxSafelyBlocking(name)
            val toRemove = b.keys.filter { it.startsWith(prefix) }
            if (toRemove.isNotEmpty()) b.deleteAll(toRemove)
        }
    }

    private fun validName(name: String): Boolean =
        name.isNotEmpty() && name.length <= MAX_NAME_LENGTH

    private fun defaultProfile(name: String): ViewerProfile {
        val trimmed = name.trim()
        val finalName = if (trimmed.isEmpty()) {
            "Home"
        } else {
            trimmed.substring(0, min(trimmed.length, MAX_NAME_LENGTH))
        }
        return ViewerProfile(id = kDefaultProfileId, name = finalName)
    }

    private fun validRemoteProfile(row: Map<String, Any?>): Boolean {
        val pid = row["profile_id"] as? String
        val name = row["name"] as? String
        return pid != null && name != null && name.trim().isNotEmpty()
    }

    private fun fromRemote(row: Map<String, Any?>): ViewerProfile = ViewerProfile(
        id = row["profile_id"] as String,
        name = row["name"] as String,
        bio = row["bio"] as? String ?: "",
        avatar = (row["avatar"] as? Number)?.toInt() ?: 0,
        isKids = row["is_kids"] == true,
        photoUrl = row["photo_url"] as? String,
        coverUrl = (row["cover_url"] as? String)?.takeIf { it.isNotEmpty() },
        accentColor = (row["accent_color"] as? Number)?.toLong(),
        materialYou = row["material_you"] as? Boolean,
        amoled = row["amoled"] as? Boolean,
    )

    private fun applyTheme(profile: ViewerProfile) {
        ThemeController.applyProfileTheme(
            accentColor = profile.accentColor,
            materialYou = profile.materialYou,
            amoled = profile.amoled,
        )
    }

    private fun readLocal(owner: String): List<ViewerProfile> =
        readProfiles(profilesKey(owner))

    private fun readProfiles(key: String): List<ViewerProfile> {
        val raw = box[key] as? List<*> ?: return emptyList()
        val out = ArrayList<ViewerProfile>(raw.size)
        for (item in raw) {
            val map = item as? Map<*, *> ?: continue
            runCatching { ViewerProfile.fromJson(map) }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun saveLocal(owner: String, profiles: List<ViewerProfile> = profileList) {
        box.put(profilesKey(owner), profiles.map { it.toJson() })
    }

    private suspend fun saveRemote(
        profile: ViewerProfile,
        operation: PendingProfileWrite = PendingProfileWrite.UPDATE,
    ): Boolean {
        val userId = currentUserId?.invoke()
        val rem = remote
        if (userId == null || rem == null) return true
        return try {
            rem.upsert(userId, profile)
            setPending(userId, profile.id, null)
            true
        } catch (_: Throwable) {
            setPending(userId, profile.id, operation)
            false
        }
    }

    private fun refreshActive(profileId: String) {
        if (activeId == profileId) {
            _active.value = profileList.first { it.id == profileId }
        }
        _revision.value += 1
    }

    companion object {
        const val MAX_PROFILES: Int = 4
        const val MAX_NAME_LENGTH: Int = 24
        const val MAX_BIO_LENGTH: Int = 160
        const val BOX_NAME: String = "viewer_profiles"
        const val ASK_ON_LAUNCH_KEY: String = "ask_on_launch"
        private const val ISOLATED_GUEST_KEY = "isolated_guest_data"

        private val SECURE_RANDOM = SecureRandom()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        private fun uuidV4(): String {
            val bytes = ByteArray(16).also { SECURE_RANDOM.nextBytes(it) }
            bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
            fun hex(start: Int, end: Int): String = buildString((end - start) * 2) {
                for (i in start until end) {
                    val v = bytes[i].toInt() and 0xFF
                    append(Character.forDigit(v ushr 4, 16))
                    append(Character.forDigit(v and 0x0F, 16))
                }
            }
            return "${hex(0, 4)}-${hex(4, 6)}-${hex(6, 8)}-${hex(8, 10)}-${hex(10, 16)}"
        }
    }
}
