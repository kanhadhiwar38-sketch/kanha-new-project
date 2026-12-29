/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/di/injector.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.di

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import com.example.core.theme.AppFontPrefs
import com.example.core.theme.ThemeController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * Manual, reflection-free service locator replacing Dart's `GetIt.instance` (`sl`).
 *
 * Keeps dependency wiring simple and explicit (no Hilt/Dagger annotation processing),
 * matching the exact singleton / lazy-singleton / dispose lifecycle of
 * `lib/core/di/injector.dart`.
 */
class ServiceLocator {
    private sealed class Registration<T : Any> {
        abstract val disposer: ((T) -> Unit)?
        abstract fun get(): T
        abstract fun disposeIfCreated()

        class Singleton<T : Any>(
            private val instance: T,
            override val disposer: ((T) -> Unit)?,
        ) : Registration<T>() {
            override fun get(): T = instance
            override fun disposeIfCreated() {
                disposer?.invoke(instance)
            }
        }

        class LazySingleton<T : Any>(
            private val factory: () -> T,
            override val disposer: ((T) -> Unit)?,
        ) : Registration<T>() {
            @Volatile
            private var instance: T? = null

            override fun get(): T {
                val existing = instance
                if (existing != null) return existing
                return synchronized(this) {
                    instance ?: factory().also { instance = it }
                }
            }

            override fun disposeIfCreated() {
                val existing = synchronized(this) {
                    instance.also { instance = null }
                }
                if (existing != null) {
                    disposer?.invoke(existing)
                }
            }
        }
    }

    private val lock = Any()
    private val registrations = LinkedHashMap<KClass<*>, Registration<*>>()

    fun <T : Any> registerSingleton(
        type: KClass<T>,
        instance: T,
        dispose: ((T) -> Unit)? = null,
    ) {
        synchronized(lock) {
            registrations[type] = Registration.Singleton(instance, dispose)
        }
    }

    inline fun <reified T : Any> registerSingleton(
        instance: T,
        noinline dispose: ((T) -> Unit)? = null,
    ) = registerSingleton(T::class, instance, dispose)

    fun <T : Any> registerLazySingleton(
        type: KClass<T>,
        factory: () -> T,
        dispose: ((T) -> Unit)? = null,
    ) {
        synchronized(lock) {
            registrations[type] = Registration.LazySingleton(factory, dispose)
        }
    }

    inline fun <reified T : Any> registerLazySingleton(
        noinline factory: () -> T,
        noinline dispose: ((T) -> Unit)? = null,
    ) = registerLazySingleton(T::class, factory, dispose)

    fun isRegistered(type: KClass<*>): Boolean = synchronized(lock) {
        registrations.containsKey(type)
    }

    inline fun <reified T : Any> isRegistered(): Boolean = isRegistered(T::class)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(type: KClass<T>): T {
        val reg = synchronized(lock) { registrations[type] }
            ?: throw IllegalStateException("Service not registered: ${type.qualifiedName}")
        return (reg as Registration<T>).get()
    }

    inline fun <reified T : Any> get(): T = get(T::class)

    inline operator fun <reified T : Any> invoke(): T = get(T::class)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrNull(type: KClass<T>): T? {
        val reg = synchronized(lock) { registrations[type] } ?: return null
        return (reg as Registration<T>).get()
    }

    inline fun <reified T : Any> getOrNull(): T? = getOrNull(T::class)

    fun unregister(type: KClass<*>) {
        val removed = synchronized(lock) { registrations.remove(type) }
        removed?.disposeIfCreated()
    }

    inline fun <reified T : Any> unregister() = unregister(T::class)

    /** Disposes instantiated services in reverse registration order and clears all entries. */
    fun reset() {
        val snapshot = synchronized(lock) {
            registrations.values.toList().also { registrations.clear() }
        }
        snapshot.asReversed().forEach { it.disposeIfCreated() }
    }
}

/** Global service locator mirroring `final GetIt sl = GetIt.instance;` in `injector.dart`. */
val sl: ServiceLocator = ServiceLocator()

/**
 * Upstream constants, channel identifiers, and header maps from
 * `lib/core/di/injector.dart`.
 */
object InjectorConstants {
    /** Native OkHttp/Conscrypt TLS channel used by LNReader fetch fallback. */
    const val NOVEL_HTTP_CHANNEL = "zangetsu/novel_http"

    /** Native device-class detection channel (replaced by `UiModeManager` on Android). */
    const val DEVICE_CHANNEL = "com.spyou.watch_app/device"

    /** Default OkHttp User-Agent matching Dio's `BaseOptions` in `injector.dart`. */
    const val DEFAULT_USER_AGENT = "Mozilla/5.0 (WATCH_APP) Chrome/120.0"

    /** Simkl API/data host conventions (`lib/core/environment.dart`). */
    const val SIMKL_API_HOST = "api.simkl.com"
    const val SIMKL_DATA_HOST = "data.simkl.in"
    const val SIMKL_APP_NAME = "zangetsu"

    /** Default app metadata until `lib/core/app_config.dart` is migrated. */
    const val DEFAULT_APP_NAME = "Zangetsu"
    const val DEFAULT_APP_VERSION = "1.0.0"

    /** Migration flag for default Android phone player engine (`ExoPlayer`). */
    const val PLAYER_ENGINE_MIGRATION_KEY = "playerEngineMigratedV2"

    /** Repository preference store names opened alongside extension managers. */
    const val BOX_ANIYOMI_REPOS = "aniyomi_repos"
    const val BOX_LNREADER_REPOS = "lnreader_repos"
    const val BOX_MIHON_REPOS = "mihon_repos"

    /** Bundled JS embed extractors loaded before any provider calls. */
    val BUNDLED_EXTRACTORS: List<String> = listOf(
        "example_embed",
        "okru",
        "mp4upload",
        "streamlare",
        "doodstream",
    )

    /**
     * Browser-like default headers for LNReader plugin requests — mirrors
     * LNReader's `makeInit` (`src/plugins/helpers/fetch.ts`). Merged UNDER each
     * plugin's own headers so plugin-supplied User-Agent values still win.
     *
     * `Accept-Encoding` is intentionally omitted so OkHttp handles gzip
     * decompression transparently.
     */
    val lnreaderBrowserHeaders: Map<String, String> = linkedMapOf(
        "User-Agent" to (
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            ),
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Sec-Fetch-Mode" to "cors",
        "Connection" to "keep-alive",
        "Cache-Control" to "max-age=0",
    )
}

/**
 * Temporary bridge for `AuthState` / `AuthStatus` until
 * `lib/features/auth/auth_cubit.dart` is migrated.
 */
enum class AuthStatusSnapshot {
    UNKNOWN,
    LOGGED_IN,
    LOGGED_OUT,
}

data class AuthStateSnapshot(
    val status: AuthStatusSnapshot,
    val userId: String? = null,
) {
    val isLoggedIn: Boolean
        get() = status == AuthStatusSnapshot.LOGGED_IN && !userId.isNullOrEmpty()
}

/**
 * Local sync ownership follows the visible account even while its session
 * needs reconnecting. An unfinished auth restore may still use the session.
 */
fun localSyncUserId(state: AuthStateSnapshot, sessionUserId: String?): String? {
    if (state.status == AuthStatusSnapshot.UNKNOWN) return sessionUserId
    return if (state.isLoggedIn) state.userId else null
}

/** Minimal device-class container matching `AppMode` registered first in `injector.dart`. */
data class InjectorAppMode(
    val isTv: Boolean,
)

/** TV-only deferred boot work queued by [initDependencies]. */
private var deferredTvBootTask: (suspend () -> Unit)? = null

/**
 * True once [runDeferredAppleTvBootTasks] has finished (success or failure).
 * Home must not call into provider JS before this on TV.
 */
@Volatile
var tvosProvidersReady: Boolean = false

/** Queue deferred TV-only boot work to run after the splash gate completes. */
fun setDeferredTvBootTask(task: (suspend () -> Unit)?) {
    deferredTvBootTask = task
}

/**
 * Runs work queued by [initDependencies] on TV. Call only after the splash gate
 * completes. Bounded to 30 seconds so a hanging source never wedges startup.
 */
suspend fun runDeferredAppleTvBootTasks() {
    val task = deferredTvBootTask
    deferredTvBootTask = null
    if (task == null) {
        tvosProvidersReady = true
        return
    }
    try {
        withTimeout(30_000L) {
            task()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Log.e("ZangetsuBoot", "[boot] TV deferred provider load failed: ${e.message}", e)
    } finally {
        tvosProvidersReady = true
    }
}

/**
 * Detects whether the current Android device is a television using
 * [UiModeManager], replacing the Flutter `com.spyou.watch_app/device` channel.
 */
fun detectIsAndroidTv(context: Context): Boolean = try {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
} catch (_: Throwable) {
    false
}

/**
 * Validates `VPS_SYNC_URL` using the exact rules from `injector.dart`:
 * HTTPS scheme, non-empty host, no userInfo, no query, no fragment.
 * Returns the normalized endpoint URL without a trailing slash.
 */
fun validateVpsSyncEndpoint(rawUrl: String): String {
    val parsed = rawUrl.toHttpUrlOrNull()
    val valid = parsed != null &&
        parsed.isHttps &&
        parsed.host.isNotEmpty() &&
        parsed.encodedUsername.isEmpty() &&
        parsed.encodedPassword.isEmpty() &&
        parsed.query == null &&
        parsed.fragment == null
    check(valid) { "VPS_SYNC_URL must be a valid HTTPS sync endpoint" }
    return rawUrl.trimEnd('/')
}

/**
 * Attaches Simkl's required conventions on every request to `api.simkl.com` or
 * `data.simkl.in` (`https://api.simkl.org/conventions/headers`).
 *
 * Callers supply [simklClientId] dynamically (e.g., from `BuildConfig`/Secrets)
 * — never hardcoded in source.
 */
fun applySimklConventions(
    request: Request,
    simklClientId: String,
    appName: String = InjectorConstants.DEFAULT_APP_NAME,
    appVersion: String = InjectorConstants.DEFAULT_APP_VERSION,
): Request {
    val host = request.url.host
    if (host != InjectorConstants.SIMKL_API_HOST && host != InjectorConstants.SIMKL_DATA_HOST) {
        return request
    }
    val updatedUrl = request.url.newBuilder()
        .setQueryParameter("client_id", simklClientId)
        .setQueryParameter("app-name", InjectorConstants.SIMKL_APP_NAME)
        .setQueryParameter("app-version", appVersion)
        .build()
    return request.newBuilder()
        .url(updatedUrl)
        .header("User-Agent", "$appName/$appVersion")
        .build()
}

/**
 * Builds the shared base [OkHttpClient] mirroring Dio's `BaseOptions` in
 * `injector.dart`: 8s connect/read timeouts and default WATCH_APP User-Agent.
 */
fun buildBaseOkHttpClient(
    simklClientIdProvider: () -> String = { "" },
    appName: String = InjectorConstants.DEFAULT_APP_NAME,
    appVersion: String = InjectorConstants.DEFAULT_APP_VERSION,
    extraInterceptors: List<Interceptor> = emptyList(),
): OkHttpClient {
    val builder = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val withUa = if (original.header("User-Agent") == null) {
                original.newBuilder()
                    .header("User-Agent", InjectorConstants.DEFAULT_USER_AGENT)
                    .build()
            } else {
                original
            }
            val simklId = simklClientIdProvider()
            val finalReq = if (simklId.isNotEmpty()) {
                applySimklConventions(withUa, simklId, appName, appVersion)
            } else {
                withUa
            }
            chain.proceed(finalReq)
        }
    extraInterceptors.forEach { builder.addInterceptor(it) }
    return builder.build()
}

/**
 * Phase hooks mirroring the exact registration order of `initDependencies` in
 * `lib/core/di/injector.dart` (all 103 singletons / lazy singletons).
 *
 * Each phase is wired directly as its corresponding module folder is migrated:
 * 1. [onCoreStorageAndAuth] — Hive/Prefs, SupabaseService, TvPairingService,
 *    ViewerProfileStore, Comments/Moderation/Admin APIs, ProfileLockStore,
 *    ProfileSources, StatsActivityLog
 * 2. [onPlaybackAndReadingStores] — ResumeStore, ReadStore, WatchHistory,
 *    ReadHistory, WatchRoomService, WatchTogetherController, ListStatusStore,
 *    CategoryStore, SeriesGroupStore, MyListStore, BackupCloud, TitlePrefsStore,
 *    PlaybackPrefs (+ v2 Android player migration), MpvPlayerPool, ReaderPrefs,
 *    ReaderOverrideStore
 * 3. [onPreferencesAndHealth] — LocaleController, ZModePrefs, GenreCatalog,
 *    HomeRowsPrefs, TrackerSwitchPrefs, StreamingPrefs, DownloadPrefs,
 *    TorrentPrefs/Services, SearchHistory, Animation/Performance/Glass/Detail prefs,
 *    IncognitoMode, PinnedSources, Lang prefs, SearchPrefs, NavPrefs,
 *    SourceHealthStore, SourceScoreStore, SourceDomainOverrides, CfClearanceStore
 * 4. [onMetadataAndTrackers] — AniListNetworkPolicy, LogReportService,
 *    Airing/ComingSoon/TitleSuggestion/DiscordRpc/Trailer/StatsGenreCache/
 *    MetadataEnrichment/EpisodeMetadata/People/TitleLogo/Skip/ParentalGuide,
 *    AniList/MAL/Simkl/MangaBaka, TrackerHub/Bindings/Relay, OpenLinkService,
 *    AuthCubit
 * 5. [onProvidersAndExtensions] — SourceProxy, ProviderManager, ProviderDownloader,
 *    CloudStreamManager, AniyomiManager, MihonManager, LnReaderExtensionService &
 *    Manager, MangayomiManager, ProviderReposRegistry, ProviderSettingsRepository,
 *    ProviderRegistry, NuvioManager, BackupService, bundled extractors
 * 6. [onCatalogAndStremio] — ActiveSourceCubit, ContentModeCubit,
 *    TorboxInstantService, Stremio stack, SourceRepository, Nuvio & ZMode deps
 * 7. [onNotificationsDownloadsCastHome] — SubscriptionStore, EpisodeAlertLog,
 *    SubscriptionChecker, AnnouncementStore, NotifySync, AnnouncementService,
 *    DownloadManager, ChapterDownloadStore, ChapterDownloader, CastController,
 *    CastProxyServer, HomeCubit
 * 8. [onDeferredExtensionBoot] — background reload of Aniyomi, Mihon, and
 *    CloudStream plugins off the splash path
 */
data class InjectorBootHooks(
    val onCoreStorageAndAuth: (suspend (Context, ServiceLocator) -> Unit)? = null,
    val onPlaybackAndReadingStores: (suspend (Context, ServiceLocator) -> Unit)? = null,
    val onPreferencesAndHealth: (suspend (Context, ServiceLocator) -> Unit)? = null,
    val onMetadataAndTrackers: (suspend (Context, ServiceLocator, OkHttpClient) -> Unit)? = null,
    val onProvidersAndExtensions: (suspend (Context, ServiceLocator, OkHttpClient) -> Unit)? = null,
    val onCatalogAndStremio: (suspend (Context, ServiceLocator, OkHttpClient) -> Unit)? = null,
    val onNotificationsDownloadsCastHome: (suspend (Context, ServiceLocator, OkHttpClient) -> Unit)? = null,
    val onDeferredExtensionBoot: (suspend (Context, ServiceLocator) -> Unit)? = null,
    val extraHttpInterceptors: List<Interceptor> = emptyList(),
    val simklClientIdProvider: () -> String = { "" },
    val isTvOverride: Boolean? = null,
)

private val bootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * One-time app bootstrap mirroring `Future<void> initDependencies(...)` from
 * `lib/core/di/injector.dart`.
 *
 * Registers already-migrated Android core services directly (`InjectorAppMode`,
 * `ThemeController`, `AppFontPrefs`, shared `OkHttpClient`), and invokes each
 * [InjectorBootHooks] phase in upstream order as remaining modules land.
 */
suspend fun initDependencies(
    context: Context,
    @Suppress("UNUSED_PARAMETER") isOffline: () -> Boolean = { false },
    hooks: InjectorBootHooks = InjectorBootHooks(),
) {
    val appContext = context.applicationContext

    // Detect device class first so every subsequent registration can gate on it.
    val isTv = hooks.isTvOverride ?: detectIsAndroidTv(appContext)
    if (isTv) tvosProvidersReady = false
    sl.registerSingleton(InjectorAppMode(isTv = isTv))

    // Phase 1: core storage, Supabase/VPS auth, profiles, comments, stats log.
    hooks.onCoreStorageAndAuth?.invoke(appContext, sl)

    // Phase 2: playback, reading, watch history, my list, backups.
    hooks.onPlaybackAndReadingStores?.invoke(appContext, sl)

    // Apply saved theme & font preferences before the first frame paints.
    ThemeController.init(appContext)
    AppFontPrefs.init(appContext)

    // Phase 3: remaining preference stores & source health.
    hooks.onPreferencesAndHealth?.invoke(appContext, sl)

    // Shared HTTP client (replaces Dio with identical 8s timeouts + UA + Simkl conventions).
    val httpClient = buildBaseOkHttpClient(
        simklClientIdProvider = hooks.simklClientIdProvider,
        extraInterceptors = hooks.extraHttpInterceptors,
    )
    sl.registerSingleton(httpClient)

    // Phase 4: metadata services, trackers, Discord RPC, AuthCubit.
    hooks.onMetadataAndTrackers?.invoke(appContext, sl, httpClient)

    // Phase 5: source proxy, JS runtime, extension managers, BackupService, extractors.
    hooks.onProvidersAndExtensions?.invoke(appContext, sl, httpClient)

    // Phase 6: ActiveSourceCubit, ContentModeCubit, Stremio, SourceRepository, Nuvio, ZMode.
    hooks.onCatalogAndStremio?.invoke(appContext, sl, httpClient)

    // Phase 7: subscriptions, announcements, downloads, Cast (phone only), HomeCubit.
    hooks.onNotificationsDownloadsCastHome?.invoke(appContext, sl, httpClient)

    // Phase 8: deferred extension loading off the splash path (non-fatal).
    val deferred = hooks.onDeferredExtensionBoot
    if (deferred != null) {
        bootScope.launch {
            try {
                deferred(appContext, sl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("ZangetsuBoot", "Deferred extension load failed (non-fatal): ${e.message}", e)
            }
        }
    }
}
