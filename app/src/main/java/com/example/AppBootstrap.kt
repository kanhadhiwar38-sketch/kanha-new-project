/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/main.dart + lib/core/di/injector.dart (bootstrap order)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example

import android.content.Context
import android.util.Log
import com.example.core.di.InjectorBootHooks
import com.example.core.di.initDependencies
import com.example.core.di.sl
import com.example.core.download.ChapterDownloadStore
import com.example.core.download.ChapterDownloader
import com.example.core.download.DownloadManager
import com.example.core.download.DownloadPrefs
import com.example.core.hive.initHiveForApp
import com.example.core.announce.AnnouncementService
import com.example.core.announce.AnnouncementStore
import com.example.core.mode.ContentModeCubit
import com.example.core.notify.SubscriptionChecker
import com.example.core.notify.SubscriptionStore
import com.example.core.playback.CategoryStore
import com.example.core.playback.ListStatusStore
import com.example.core.playback.MyListStore
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.ResumeStore
import com.example.core.playback.SearchHistory
import com.example.core.playback.SearchPrefs
import com.example.core.playback.SearchSourcePrefs
import com.example.core.playback.SeriesGroupStore
import com.example.core.playback.SourceHealthStore
import com.example.core.playback.WatchHistory
import com.example.core.profiles.ProfileLockStore
import com.example.core.profiles.ViewerProfileStore
import com.example.core.reading.ReadHistory
import com.example.core.reading.ReadStore
import com.example.core.reading.ReaderPrefs
import com.example.core.repository.AniyomiManagerBridge
import com.example.core.repository.BaseProviderBridge
import com.example.core.repository.CloudStreamManagerBridge
import com.example.core.repository.ProviderManagerBridge
import com.example.core.repository.SourceRepoPlaybackPrefs
import com.example.core.repository.SourceRepository
import com.example.core.schedule.AiringService
import com.example.core.schedule.ComingSoonService
import com.example.core.search.TitleSuggestionService
import com.example.core.share.OpenLinkService
import com.example.core.state.ActiveSourceCubit
import com.example.core.supabase.SupabaseService
import com.example.core.ui.NavPrefs
import com.example.core.zmode.registerZangetsuMode
import com.example.core.metadata.EpisodeMetadataService
import com.example.core.metadata.TitleLogoService
import com.example.core.metadata.Tmdb
import com.example.core.metadata.TmdbFallbackInterceptor
import com.example.core.metadata.createMetadataEnrichment
import com.example.core.stremio.StremioProvider
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds
import com.example.core.mihon.MihonManager
import com.example.core.nuvio.NuvioManager
import com.example.core.playback.TitlePrefsStore
import com.example.core.profiles.ProfileSources
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.ProviderReposRegistry
import com.example.core.stremio.StremioManager
import com.example.features.auth.AuthCubit
import com.example.features.home.cubit.HomeCubit
import com.example.features.home.cubit.MyListCubit
import com.example.core.Environment
import com.example.core.anilist.AniListApi
import com.example.core.anilist.AniListNetworkPolicy
import com.example.core.anilist.AniListService
import com.example.core.di.AuthStateSnapshot
import com.example.core.di.AuthStatusSnapshot
import com.example.core.di.InjectorAppMode
import com.example.core.di.localSyncUserId
import com.example.core.hive.openBoxSafely
import com.example.core.lnreader.NovelLangPrefs
import com.example.core.locale.LocaleController
import com.example.core.logging.LogReportService
import com.example.core.metadata.PeopleService
import com.example.core.notify.EpisodeAlertLog
import com.example.core.nuvio.registerNuvioDependencies
import com.example.core.nuvio.refreshNuvioAfterBoot
import com.example.core.playback.ParentalGuideService
import com.example.core.playback.SkipService
import com.example.core.prefs.AnimeLangPrefs
import com.example.core.prefs.CloudStreamLangPrefs
import com.example.core.prefs.MangaLangPrefs
import com.example.core.prefs.MangayomiLangPrefs
import com.example.core.privacy.IncognitoMode
import com.example.core.reading.ReaderOverrideStore
import com.example.core.repository.SourceDomainOverrides
import com.example.core.repository.StremioManagerBridge
import com.example.core.repository.StremioProviderBridge
import com.example.core.stats.StatsActivityLog
import com.example.core.stats.StatsGenreCache
import com.example.core.stremio.StremioHomeCache
import com.example.core.debrid.TorboxInstantService
import com.example.core.debrid.TorboxPrefs
import com.example.core.torrent.TorrentDownloadService
import com.example.core.torrent.TorrentPrefs
import com.example.core.torrent.TorrentService
import com.example.core.tracker.MalService
import com.example.core.tracker.MangaBakaService
import com.example.core.tracker.SimklService
import com.example.core.tracker.TrackerBindingStore
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerSwitchPrefs
import com.example.core.tracker.relay.TrackerRelay
import com.example.core.trailer.TrailerService
import com.example.core.ui.AnimationPrefs
import com.example.core.ui.DetailPrefs
import com.example.core.ui.GlassPrefs
import com.example.core.ui.HomeRowsPrefs
import com.example.core.ui.PerformancePrefs
import com.example.core.ui.StreamingPrefs
import com.example.core.zmode.GenreCatalog
import com.example.core.zmode.SourceScoreStore
import com.example.core.zmode.ZModePrefs
import com.example.features.auth.TvPairingService
import com.example.features.home.cubit.HomeCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TAG = "ZangetsuBoot"

@Volatile
private var bootStarted = false

/**
 * App bootstrap mirroring `main()` + `initDependencies()` in the Dart app:
 * Hive boxes first, then the phased service registrations in upstream order.
 *
 * Honest scope note: the JS provider runtime, CloudStream/Aniyomi/Mihon native
 * extension bridges and MPV are not migrated yet, so [SourceRepository] is
 * registered with empty manager bridges (no installed sources) while the
 * metadata catalogue (AniList/TMDB via [registerZangetsuMode]) provides real
 * home/search data. Nothing here fakes a source.
 */
suspend fun bootstrapZangetsu(context: Context) {
    if (bootStarted) return
    bootStarted = true
    val appContext = context.applicationContext

    // Dart: Hive.initFlutter() before runApp.
    initHiveForApp(appContext)
    if (!sl.isRegistered<Context>()) sl.registerSingleton<Context>(appContext)
    // Dart main.dart: Supabase.initialize() before initDependencies, and
    // injector.dart opens the AuthCubit cache box so restore() can read it.
    // Without these the session was never persisted and the signed-in UI
    // never restored (wiring audit 2026-12-29, C1).
    SupabaseService.initialize(appContext)
    openBoxSafely(AuthCubit.CACHE_BOX_NAME)
    val aniListPolicy = AniListNetworkPolicy()
    var supabaseRef: SupabaseService? = null
    var authCubitRef: AuthCubit? = null
    // Dart injector.dart currentUserId(): local sync identity follows the
    // visible account (localSyncUserId over AuthCubit + Supabase session).
    val currentUserId: () -> String? = {
        localSyncUserId(
            authCubitRef?.state?.value?.toSnapshot()
                ?: AuthStateSnapshot(AuthStatusSnapshot.UNKNOWN),
            supabaseRef?.currentUserId(),
        )
    }
    val bootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    initDependencies(
        context = appContext,
        hooks = InjectorBootHooks(
            // Dart shared Dio: Simkl conventions + TMDB api_key/fallback +
            // AniList 429 policy on every request (injector.dart:617-651).
            // Key values still come from BuildConfig; placeholders stay
            // empty and requests pass through keyless (no fake keys).
            simklClientIdProvider = { Environment.simklClientId },
            extraHttpInterceptors = listOf(
                aniListPolicy,
                Tmdb.apiKeyInterceptor,
                TmdbFallbackInterceptor(),
            ),
            // Phase 1: core storage, Supabase auth, profiles.
            onCoreStorageAndAuth = { _, locator ->
                val supabase = SupabaseService()
                supabaseRef = supabase
                locator.registerSingleton(supabase)
                locator.registerLazySingleton(factory = { TvPairingService(supabase) })
                val profiles = ViewerProfileStore()
                locator.registerSingleton(profiles)
                locator.registerSingleton(ProfileLockStore())
                // Dart registers ProfileSources in phase 1 so every manager
                // below can receive it (per-profile source visibility).
                locator.registerSingleton(
                    ProfileSources(activeProfileId = { profiles.activeId }),
                )
                val authCubit = AuthCubit(supabase)
                authCubitRef = authCubit
                locator.registerSingleton(authCubit)
                // Dart main.dart: AuthCubit.restore() after bootstrap wiring.
                authCubit.restore()
                locator.registerSingleton(OpenLinkService())
            },
            // Phase 2: playback, reading, watch history, my list.
            onPlaybackAndReadingStores = { _, locator ->
                val profiles = locator.getOrNull<ViewerProfileStore>()
                val profileId: () -> String? = { profiles?.activeId }
                // Dart: StatsActivityLog.init() + register, finish callbacks
                // from ResumeStore/ReadStore record into it (injector:405-424).
                StatsActivityLog.init()
                val statsLog = StatsActivityLog(
                    currentProfileId = { profiles?.activeId },
                )
                locator.registerSingleton(statsLog)
                locator.registerSingleton(WatchHistory(currentUserId = currentUserId, currentProfileId = profileId))
                locator.registerSingleton(ReadHistory(currentUserId = currentUserId, currentProfileId = profileId))
                locator.registerSingleton(MyListStore(currentUserId = currentUserId, currentProfileId = profileId))
                locator.registerSingleton(ListStatusStore(currentProfileId = profileId))
                locator.registerSingleton(CategoryStore(currentProfileId = profileId))
                locator.registerSingleton(SeriesGroupStore())
                locator.registerSingleton(
                    ResumeStore(
                        currentProfileId = profileId,
                        onEpisodeFinished = { ms ->
                            bootScope.launch { statsLog.record(episode = true, ms = ms) }
                        },
                    ),
                )
                locator.registerSingleton(
                    ReadStore(
                        currentProfileId = profileId,
                        onChapterFinished = {
                            bootScope.launch { statsLog.record(episode = false) }
                        },
                    ),
                )
                locator.registerSingleton(
                    MyListCubit(
                        store = locator.get(),
                        statusStore = locator.get(),
                        seriesStore = locator.get(),
                    ),
                )
            },
            // Phase 3: preference stores & source health.
            onPreferencesAndHealth = { _, locator ->
                locator.registerSingleton(PlaybackPrefs())
                locator.registerSingleton(ReaderPrefs())
                locator.registerSingleton(DownloadPrefs())
                locator.registerSingleton(SearchHistory())
                locator.registerSingleton(SearchPrefs())
                locator.registerSingleton(SearchSourcePrefs())
                locator.registerSingleton(NavPrefs())
                locator.registerSingleton(SourceHealthStore())
                locator.registerSingleton(TitlePrefsStore())
                locator.registerSingleton(ReaderOverrideStore())
                locator.registerSingleton(TorrentPrefs())
                locator.registerSingleton(TorrentService())
                locator.registerSingleton(TorrentDownloadService())
                // Gated prefs/stores: Dart init()s each in injector phase 3;
                // without init their boxes never open and every read returns
                // the default / every write is dropped (audit slice B).
                LocaleController.init()
                ZModePrefs.init()
                GenreCatalog.init()
                HomeRowsPrefs.init()
                TrackerSwitchPrefs.init()
                StreamingPrefs.init()
                AnimationPrefs.init()
                PerformancePrefs.init()
                GlassPrefs.init()
                DetailPrefs.init()
                IncognitoMode.init()
                NavPrefs.init()
                HomeCache.init()
                val novelLangs = NovelLangPrefs()
                NovelLangPrefs.init()
                locator.registerSingleton(novelLangs)
                val mangaLangs = MangaLangPrefs().also { it.init() }
                locator.registerSingleton(mangaLangs)
                val animeLangs = AnimeLangPrefs().also { it.init() }
                locator.registerSingleton(animeLangs)
                locator.registerSingleton(MangayomiLangPrefs().also { it.init() })
                locator.registerSingleton(CloudStreamLangPrefs().also { it.init() })
                locator.registerSingleton(SourceScoreStore.open())
                locator.registerSingleton(SourceDomainOverrides.open())
            },
            // Phase 4: metadata services & schedule.
            onMetadataAndTrackers = { _, locator, client ->
                locator.registerSingleton(aniListPolicy)
                locator.registerSingleton(LogReportService(client))
                locator.registerSingleton(AiringService(client))
                locator.registerSingleton(ComingSoonService(client))
                locator.registerSingleton(TitleSuggestionService(client))
                // One EpisodeMetadataService singleton, shared with the
                // season chain inside MetadataEnrichment (Dart injector).
                val episodeMetadata = EpisodeMetadataService(client)
                locator.registerSingleton(episodeMetadata)
                locator.registerSingleton(
                    createMetadataEnrichment(client, episodeMetadata),
                )
                locator.registerSingleton(TrailerService(client))
                StatsGenreCache.init()
                // Tracker stack (Dart injector:716-753). It was never
                // registered, so tracker sheets crashed on unguarded
                // sl.get<TrackerHub>() and Home/MyList tracker rows were
                // always empty. OAuth still needs real client IDs
                // (BuildConfig placeholders report-only).
                val isTv = locator.getOrNull<InjectorAppMode>()?.isTv == true
                val aniListService = AniListService(client, isTv = isTv)
                locator.registerSingleton(aniListService)
                bootScope.launch { aniListService.flushPending() }
                val malService = MalService(client, isTv = isTv)
                locator.registerSingleton(malService)
                val simklService = SimklService(client, isTv = isTv)
                locator.registerSingleton(simklService)
                val mangaBakaService = MangaBakaService(client, isTv = isTv)
                locator.registerSingleton(mangaBakaService)
                locator.registerSingleton(
                    StatsGenreCache(
                        AniListApi(client) { aniListService.store.token },
                        client,
                    ),
                )
                locator.registerSingleton(
                    TrackerHub(
                        listOf(aniListService, malService, simklService, mangaBakaService),
                    ),
                )
                locator.registerSingleton(TrackerBindingStore())
                locator.registerLazySingleton(factory = {
                    TrackerRelay(
                        mapOf(
                            "anilist" to aniListService,
                            "mal" to malService,
                            "simkl" to simklService,
                            "mangabaka" to mangaBakaService,
                        ),
                    )
                })
                locator.registerSingleton(PeopleService(client))
                locator.registerSingleton(SkipService(client))
                locator.registerSingleton(ParentalGuideService(client))
                // TMDB title-logo + backdrop lookup for the home/detail
                // hero (Dart injector, same phase). It was never registered
                // in the Kotlin port, so every logo/backdrop lookup silently
                // no-oped and heroes fell back to item art + text title.
                // The client carries the TMDB api_key + fallback-host
                // interceptors exactly like Dart's shared dio; with the
                // BuildConfig key still a placeholder the interceptor
                // passes requests through keyless and the service's own
                // fallbacks (addon logo, persisted cache, text title)
                // apply — no fake key is baked in.
                TitleLogoService.zmShowResolver = { url ->
                    ZmodeIds.parseShow(url)?.let { it.id to (it.kind == ZKind.TV) }
                }
                TitleLogoService.init()
                locator.registerSingleton(
                    TitleLogoService(
                        baseClient = client.newBuilder()
                            .addInterceptor(Tmdb.apiKeyInterceptor)
                            .addInterceptor(TmdbFallbackInterceptor())
                            .build(),
                        addonLogoFor = { item ->
                            locator.getOrNull<StremioProvider>()
                                ?.titleLogoFor(item)
                        },
                    ),
                )
            },
            // Phase 5/6: active source, content mode, source repository, ZMode catalogue.
            onProvidersAndExtensions = { _, locator, client ->
                val activeSource = ActiveSourceCubit()
                locator.registerSingleton(activeSource)
                val contentMode = ContentModeCubit.create(activeSource)
                locator.registerSingleton(contentMode)
                val profileSources = locator.getOrNull<ProfileSources>()
                locator.registerSingleton(CloudStreamManager(profiles = profileSources))
                locator.registerSingleton(AniyomiManager(profiles = profileSources))
                val mihonManager = MihonManager(profiles = profileSources)
                locator.registerSingleton(mihonManager)
                // Dart: Torbox lazy, StremioManager init + default metadata,
                // StremioProvider/HomeCache registered (injector:1220-1270).
                // Bare registration left installations unloaded and the
                // TitleLogo addon-logo lookup always null.
                val torboxPrefs = TorboxPrefs()
                bootScope.launch { torboxPrefs.load() }
                locator.registerLazySingleton(factory = { TorboxInstantService(torboxPrefs) })
                val stremioManager = StremioManager(profiles = profileSources)
                stremioManager.init()
                stremioManager.ensureDefaultMetadata()
                locator.registerSingleton(stremioManager)
                locator.registerSingleton<StremioManagerBridge>(stremioManager)
                val stremioProvider = StremioProvider(
                    manager = stremioManager,
                    torboxProvider = { locator.get() },
                )
                locator.registerSingleton(stremioProvider)
                locator.registerSingleton<StremioProviderBridge>(stremioProvider)
                locator.registerSingleton(StremioHomeCache())
                locator.registerSingleton(
                    ProviderReposRegistry(client, profiles = profileSources),
                )
                val nuvioManager = NuvioManager(client, profiles = profileSources)
                locator.registerSingleton(nuvioManager)
                val playbackPrefs = locator.getOrNull<PlaybackPrefs>()
                locator.registerSingleton(
                    SourceRepository(
                        manager = EmptyProviderManagerBridge,
                        csManager = EmptyCloudStreamManagerBridge,
                        aniManager = EmptyAniyomiManagerBridge,
                        activeSource = activeSource,
                        // Dart prefs: sl<PlaybackPrefs>() — NSFW toggles live.
                        prefs = object : SourceRepoPlaybackPrefs {
                            override val showNsfwAniyomi: Boolean
                                get() = playbackPrefs?.showNsfwAniyomi ?: false
                            override val nsfwSources: Boolean
                                get() = playbackPrefs?.nsfwSources ?: false
                        },
                        // Real Mihon manager (implements its bridge) and the
                        // language prefs Dart passes (injector:1272-1288);
                        // JS/CS/Aniyomi bridges stay empty until their
                        // native/JS runtimes land (documented above).
                        mihonManager = mihonManager,
                        mangaLangs = locator.getOrNull<MangaLangPrefs>(),
                        animeLangs = locator.getOrNull<AnimeLangPrefs>(),
                    ),
                )
                // Dart: registerNuvioDependencies + refresh after boot.
                // It was never called, so NuvioRuntime/Provider/bridges
                // were absent and Nuvio silently missing from sources.
                registerNuvioDependencies(
                    locator,
                    manager = nuvioManager,
                    network = client,
                    catalogue = client,
                )
                refreshNuvioAfterBoot(nuvioManager)
                contentMode.ensureSourceForMode()
            },
            onCatalogAndStremio = { _, locator, client ->
                // Real AniList/TMDB/MAL/Simkl catalogue + CatalogueRepository router.
                registerZangetsuMode(locator, client)
                locator.registerSingleton(
                    HomeCubit(
                        repo = locator.get(),
                        trackerHub = locator.getOrNull<TrackerHub>(),
                    ),
                )
                val subscriptionStore = SubscriptionStore()
                val announcementStore = AnnouncementStore()
                locator.registerSingleton(subscriptionStore)
                locator.registerSingleton(announcementStore)
                locator.registerSingleton(AnnouncementService(client, announcementStore))
                val episodeAlertLog = EpisodeAlertLog(announcementStore)
                locator.registerSingleton(episodeAlertLog)
                locator.registerSingleton(
                    SubscriptionChecker(
                        repo = locator.get(),
                        store = subscriptionStore,
                        alertLog = episodeAlertLog,
                    ),
                )
            },
            // Phase 7: downloads.
            onNotificationsDownloadsCastHome = { _, locator, _ ->
                // Dart: DownloadManager(..setup()) restores records;
                // ChapterDownloader.resumeInterrupted() unawaited.
                val downloadManager = DownloadManager(
                    repo = locator.get(),
                    downloadPrefs = locator.get(),
                    torrentSvc = locator.getOrNull<TorrentDownloadService>(),
                )
                locator.registerSingleton(downloadManager)
                downloadManager.setup()
                val chapterStore = ChapterDownloadStore()
                locator.registerSingleton(chapterStore)
                val chapterDownloader = ChapterDownloader(
                    repo = locator.get(),
                    store = chapterStore,
                )
                locator.registerSingleton(chapterDownloader)
                bootScope.launch { chapterDownloader.resumeInterrupted() }
            },
        ),
    )
    Log.i(TAG, "Bootstrap complete")
}

/** No JS providers are installed until the provider runtime is migrated. */
private object EmptyProviderManagerBridge : ProviderManagerBridge {
    override val all: List<BaseProviderBridge> = emptyList()
    override fun get(sourceId: String): BaseProviderBridge? = null
}

/** CloudStream native bridge is not migrated yet (original android/ Kotlin). */
private object EmptyCloudStreamManagerBridge : CloudStreamManagerBridge {
    override val enabled: List<BaseProviderBridge> = emptyList()
    override fun get(sourceId: String): BaseProviderBridge? = null
}

/** Aniyomi native bridge is not migrated yet (original android/ Kotlin). */
private object EmptyAniyomiManagerBridge : AniyomiManagerBridge {
    override val all: List<BaseProviderBridge> = emptyList()
    override fun get(sourceId: String): BaseProviderBridge? = null
}
