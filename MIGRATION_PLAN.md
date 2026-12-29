# Zangetsu — Native Android Migration Plan

> **Source Repository (Cloned & Scanned)**
> - URL: `https://github.com/animemovie781-cloud/Zangetsu.git`
> - Commit (`HEAD`): `05e4d466feaeaca80f1d2865228585c256d6f1b2`
> - License: **GPL-3.0** (`LICENSE`), with third-party notices preserved in `NOTICE.md`, `LICENSE-Apache-2.0.txt`, and `LICENSE-MPL-2.0.txt` (all copied verbatim to project root).
> - Attribution: Original work copyright (C) 2026 Krishna Vishwakarma (`https://github.com/Spyou`) and contributors.

> **Important Scope Note**
> In addition to the upstream `android/app/src/main/kotlin/` files (CloudStream, Tachiyomi/Mihon/Aniyomi bridges, cast, download, tiles, keyframe thumbs — to be reused/adapted cleanly), this repository contains substantial non-Kotlin code across **Dart (`lib/`)**, **XML/C++/Java/JNI (`android/`)**, **JavaScript (`extractors/`, `providers/`, `assets/js/`, `js_harness/`)**, **Backend/SQL/Workers (`server/`, `supabase/`, `cloudflare/`)**, **Assets (`assets/`)**, and **Tools/Tests**. Desktop & iOS platform directories (`ios/`, `tvos/`, `apple/`, `packages/zangetsu_ios_hls/`, `third_party/sqflite_tvos/`) are explicitly ignored.


> **Status update 2026-12-28:** The inventory table below is outdated — `lib/core/*`
> (including tv/ui/zmode) and parts of `lib/features/*` (home, shell, profiles,
> schedule, stats, history, onboarding, auth) have since been written. The accurate,
> count-based inventory now lives in `REMAINING_FEATURES.md`. This milestone adds
> Search, Detail, Sources and Downloads UI plus MainActivity/Injector wiring.

---

## Complete Repository Inventory (Scanned)

| Folder | Files | Language / Role | Status |
|---|---:|---|---|
| `lib/` (root) | 1 | `main.dart` (app bootstrap) | DONE 2026-12-28 (MainActivity + AppBootstrap) |
| `lib/core/theme/` | **6** | Theme, colors, typography, fonts, controller, repaint observer | **DONE (6/6)** |
| `lib/core/models/` | **21** | Data models (`media_item`, `episode`, `film`, `provider_info`, `video_source`, etc.) | **DONE (21/21)** |
| `lib/core/error/` | **2** | Exceptions & network failures | **DONE (2/2)** |
| `lib/core/di/` | **1** | Dependency injection container | **DONE (1/1)** |
| `lib/core/state/` | **1** | Shared state utilities | **DONE (1/1)** |
| `lib/core/storage/` | **1** | Storage abstraction | **DONE (1/1)** |
| `lib/core/hive/` | **4** | Local key-value boxes (`hive_key`, `safe_box`, icon/origin stores) | **DONE (4/4)** |
| `lib/core/cache/` | **3** | Cache helpers | **DONE (3/3)** |
| `lib/core/prefs/` | **2** | List sort & source language preferences | **DONE (2/2)** |
| `lib/core/privacy/` | **1** | Incognito mode | **DONE (1/1)** |
| `lib/core/mode/` | **2** | Content mode (`Streaming` / `Manga` / `Novel`) | **DONE (2/2)** |
| `lib/core/locale/` | **2** | App language picker & locale controller | **DONE (2/2)** |
| `lib/core/i18n/` | **1** | Source languages | **DONE (1/1)** |
| `lib/core/logging/` | **3** | App logger, crash reports, log report service | **DONE (3/3)** |
| `lib/core/analytics/` | **1** | Analytics helper | **DONE (1/1)** |
| `lib/core/announce/` | **2** | Announcements service | **DONE (2/2)** |
| `lib/core/app_icon/` | **1** | Dynamic launcher icon switcher | **DONE (1/1)** |
| `lib/core/brand/` | **1** | Brand assets config | **DONE (1/1)** |
| `lib/core/network/` | **3** | Network status, banner, source proxy | **DONE (3/3)** |
| `lib/core/platform/` | **3** *(+1 skipped `apple_tv.dart`)* | Android MPV, app paths, trusted certificates | **DONE (3/3)** |
| `lib/core/metadata/` | **10** | TMDB, logos, people, episode metadata, synopsis, badges | **DONE (10/10)** |
| `lib/core/poster_source/` | **3** | Custom poster source & URL resolver | **DONE (3/3)** |
| `lib/core/repository/` | **6** | Core repository layer | **DONE (6/6)** |
| `lib/core/provider/` | **16** | Provider registry, JS engine/bootstrap/scheduler, CloudStream, DNS, crypto | **DONE (16/16)** |
| `lib/core/playback/` | **34** | Resume store, watch history, my list, subtitles, skip/filler, MPV renderer, TV helpers | **DONE (34/34)** |
| `lib/core/download/` | **16** | HLS & chapter downloader, journals, checkpoints, subtitles | **DONE (16/16)** |
| `lib/core/reading/` | **13** | Reader settings/prefs, tap zones, crop borders, image cache/queue | **DONE (13/13)** |
| `lib/core/reading/manga_translation/` | **7** | Manga translation pipeline | **DONE (7/7)** |
| `lib/core/reading/tiles/` | **3** | Tiled page rendering | **DONE (3/3)** |
| `lib/core/export/` | **1** | EPUB writer | **DONE (1/1)** |
| `lib/core/aniyomi/` | **9** | Aniyomi extension integration | **DONE (9/9)** |
| `lib/core/mihon/` | **10** | Mihon/Tachiyomi extension integration | **DONE (10/10)** |
| `lib/core/mangayomi/` | **4** | Mangayomi extension integration | **DONE (4/4)** |
| `lib/core/lnreader/` | **6** | LNReader novel extension integration | **DONE (6/6)** |
| `lib/core/nuvio/` | **10** | Nuvio plugin runtime & Stremio mapping | **DONE (10/10)** |
| `lib/core/stremio/` | **17** | Stremio addon integration | **DONE (17/17)** |
| `lib/core/debrid/` | **5** | Debrid service integration | **DONE (5/5)** |
| `lib/core/torrent/` | **4** | Torrent streaming integration | **DONE (4/4)** |
| `lib/core/anilist/` | **6** | AniList GraphQL client & sync | **DONE (6/6)** |
| `lib/core/tracker/` (+ `relay/`) | **13** | MAL, Simkl, MangaBaka tracker sync & relay | **DONE (13/13)** |
| `lib/core/discord/` | **7** | Discord Rich Presence | **DONE (7/7)** |
| `lib/core/cast/` | **2** | Google Cast integration | **DONE (2/2)** |
| `lib/core/notify/` | **9** | Notifications, push, subscription checker | **DONE (9/9)** |
| `lib/core/profiles/` | **14** | Viewer profiles, locks, avatars, Klipy GIF | **DONE (14/14)** |
| `lib/core/backup/` | **8** | Backup & restore | **DONE (8/8)** |
| `lib/core/schedule/` | **3** | Release schedule | **DONE (3/3)** |
| `lib/core/search/` | **1** | Search utilities | **DONE (1/1)** |
| `lib/core/share/` | **4** | Share helpers | **DONE (4/4)** |
| `lib/core/stats/` | **3** | Watch/read statistics | **DONE (3/3)** |
| `lib/core/supabase/` | **4** | Supabase sync client | **DONE (4/4)** |
| `lib/core/trailer/` | **2** | Trailer player utilities | **DONE (2/2)** |
| `lib/core/translation/` | **1** | Translation helper | **DONE (1/1)** |
| `lib/core/update/` | **2** | App update checker | **DONE (2/2)** |
| `lib/core/widget/` | **1** | Home screen widget bridge | **DONE (1/1)** |
| `lib/core/tv/` | 20 | Android TV focus/navigation helpers | Pending |
| `lib/core/zmode/` | 22 | ZMode feature module | Pending |
| `lib/core/ui/` | 68 | Shared UI widgets, Glassmorphism / Liquid Glass, perf prefs | Pending |
| `lib/l10n/` | 28 | Localization `.arb` / generated files | Pending |
| `lib/features/shell/` | 6 | Main app shell & bottom nav | Pending |
| `lib/features/onboarding/` | 6 | Onboarding flow | Pending |
| `lib/features/auth/` | 11 | Authentication screens | Pending |
| `lib/features/profiles/` | 6 | Profile picker & lock UI | Pending |
| `lib/features/home/` (+ `cubit/`, `tv_search/`) | 50 | Home screen, rows, hero, TV search | Pending |
| `lib/features/detail/` (+ `cubit/`) | 25 | Media detail screen | Pending |
| `lib/features/search/` (+ `bloc/`, `cubit/`) | 15 | Global & source search | Pending |
| `lib/features/player/` (+ `engine/`) | 52 | Video player UI & engine | Pending |
| `lib/features/reader/` | 15 | Manga & light novel readers | Pending |
| `lib/features/tts/` | 11 | Novel read-aloud / TTS / Piper | Pending |
| `lib/features/downloads/` | 7 | Downloads UI | Pending |
| `lib/features/history/` | 1 | History screen | Pending |
| `lib/features/schedule/` | 3 | Schedule screen | Pending |
| `lib/features/stats/` | 2 | Stats screen | Pending |
| `lib/features/sources/` (+ `bloc/`) | 35 | Sources, repos & extension management | Pending |
| `lib/features/aniyomi/` | 1 | Aniyomi UI | Pending |
| `lib/features/mihon/` | 1 | Mihon UI | Pending |
| `lib/features/settings/` (+ `cubit/`) | 40 | Settings & Liquid Glass / appearance UI | Pending |
| `lib/features/comments/` | 17 | Comments UI | Pending |
| `lib/features/community/` | 1 | Community UI | Pending |
| `lib/features/companion/` | 16 | Companion pairing UI | Pending |
| `lib/features/watch_together/` (+ `model/`, `ui/`) | 10 | Watch Together sync room | Pending |
| `lib/features/people/` | 2 | Cast/crew people screen | Pending |
| `lib/features/trailer/` | 1 | Trailer screen | Pending |
| `lib/features/notify/` | 2 | Notification center | Pending |
| `lib/features/backup/` | 2 | Backup/restore UI | Pending |
| `lib/features/announce/` | 1 | Announcements UI | Pending |
| `lib/features/update/` | 1 | Update UI | Pending |
| `android/` (non-Kotlin + reusable Kotlin) | 515 | XML layouts (widgets, player), drawables, mipmaps, localized strings, `cpp/`, `jniLibs/`, `java/`, `trusted_roots.pem`, existing Kotlin bridges | Pending (selective reuse) |
| `assets/` | 85 | Fonts (11 `.ttf`), brand/icons/lucide SVGs, `assets/js/` (`lnreader_cheerio.js`, `lnreader_harness.js`, `nuvio_cryptojs.js`, `nuvio_harness.js`), licenses | Pending |
| `extractors/` | 6 | JS embed extractors (`doodstream`, `mp4upload`, `okru`, `streamlare`, etc.) | Pending |
| `providers/` | 4 | JS source providers (`allanime`, `netmirror`, `example`, `_template`) | Pending |
| `js_harness/` | 12 | JS test harnesses (`.mjs`) | Pending |
| `server/` | 101 | Comments & sync server code + SQL | Pending |
| `supabase/` | 21 | Edge Functions (`.ts`) & SQL migrations | Pending |
| `cloudflare/` | 7 | Log intake & VPS backup Workers (`.js`, `wrangler.toml`) | Pending |
| `tool/` & `tools/` | 14 | L10n, migration, lnreader build & Discord SDK scripts | Pending |
| `test/` | 803 | Dart unit & widget tests → port key tests to JUnit/Robolectric | Pending |

### Explicitly Ignored (Desktop / iOS / tvOS)
- `ios/`, `tvos/`, `apple/`, `packages/zangetsu_ios_hls/`, `third_party/sqflite_tvos/`, `web_reset/`, `.vscode/`, `.github/`, `lib/core/platform/apple_tv.dart`

---

## Completed Folder: `lib/core/theme/` (6/6 files — Verified)

1. [x] **`app_colors.dart`** →
   - `app/src/main/java/com/example/core/theme/AppColors.kt` *(exact 1:1 port)*
   - `app/src/main/res/values/colors.xml` *(exact XML color tokens)*
   - `app/src/main/res/drawable/bg_scrim_bottom_up.xml` *(XML gradient equivalent of `AppColors.scrim`)*
   - `app/src/main/java/com/example/ui/theme/Color.kt` *(temporary delegate for untouched template `Theme.kt`)*
2. [x] **`app_font_prefs.dart`** → `app/src/main/java/com/example/core/theme/AppFontPrefs.kt` *(exact 1:1 port using SharedPreferences + StateFlow)*
3. [x] **`app_text.dart`** →
   - `app/src/main/java/com/example/core/theme/AppText.kt` *(exact 1:1 port, wired to `AppFontPrefs`)*
   - `app/src/main/res/values/styles_text.xml` *(exact XML TextAppearance styles)*
   - Reused bundled fonts: `res/font/inter.ttf`, `res/font/nunito_regular.ttf`, `res/font/noto_sans_regular.ttf`, `res/font/rubik_semibold.ttf`
4. [x] **`app_theme.dart`** →
   - `app/src/main/java/com/example/core/theme/AppTheme.kt` *(exact 1:1 M3 dark theme, shapes, typography, performance-mode indication/transitions)*
   - `app/src/main/res/values/themes.xml` & `app/src/main/res/values-v28/themes.xml` *(window background `#0B0B0F`, transparent system bars, `shortEdges` cutout)*
   - Updated `ui/theme/Theme.kt` to delegate to `ZangetsuTheme`
5. [x] **`theme_controller.dart`** →
   - `app/src/main/java/com/example/core/theme/ThemeController.kt` *(exact 1:1 port: AMOLED, Android 12+ Material You, 8 accent presets, HSV background clamping ≤ 0.42, profile overrides, `SharedPreferences` + `StateFlow`)*
   - `app/src/main/res/values/colors_presets.xml` *(AMOLED + 8 accent preset XML resources)*
6. [x] **`theme_repaint_observer.dart`** → `app/src/main/java/com/example/core/theme/ThemeRepaintObserver.kt` *(exact 1:1 route repaint observer + Compose `LocalThemeRevision` helper)*

---

## Completed Folder: `lib/core/models/` (21/21 files — Verified)
1. [x] **`episode.dart` + `episode.g.dart`** → `app/src/main/java/com/example/core/models/Episode.kt` *(exact 1:1 port + Moshi `@JsonClass` + `fromJson`/`toJson` + `scanlatorLabel` + `seasonEpisodeOf`)*
2. [x] **`episode_title.dart`** → `app/src/main/java/com/example/core/models/EpisodeTitle.kt` *(exact 1:1 port: title cleanup, generic detection, presence line, display metadata carry)*
3. [x] **`film.dart`** → `app/src/main/java/com/example/core/models/Film.kt` *(exact 1:1 `isFilmContent` + `zmKindResolver` hook; `MediaDetail.isFilm` extension added in `MediaDetail.kt`)*
4. [x] **`home_row.dart`** → `app/src/main/java/com/example/core/models/HomeRow.kt` *(exact 1:1 sealed `HomeRow`, 6 subclasses, row IDs, `trackerRowIdsFor`, `isTrackerRowId`; `ProviderHomeRow` wired to `HomeSection`)*
5. [x] **`home_section.dart`** → `app/src/main/java/com/example/core/models/HomeSection.kt` *(exact 1:1 `HomeSection` + `BrowseMore`; wired to `MediaItem`)*
6. [x] **`media_detail.dart` + `media_detail.g.dart`** → `app/src/main/java/com/example/core/models/MediaDetail.kt` *(exact 1:1 `MediaStatus`, `MediaTag`, `MediaDetail`, Moshi `@JsonClass`, `fromJson`/`toJson`, `MediaDetail.isFilm`; wired to `CastMember` & `MediaRelation`)*
7. [x] **`media_extras.dart`** → `app/src/main/java/com/example/core/models/MediaExtras.kt` *(exact 1:1 `CastMember` + `MediaRelation`; wired to `PersonRef`)*
8. [x] **`media_item.dart` + `media_item.g.dart`** → `app/src/main/java/com/example/core/models/MediaItem.kt` *(exact 1:1 `MediaItem`, `MediaItemPage`, Moshi `@JsonClass`, `fromJson`/`toJson`, `titleIdentityMatches`, `titleMatches`, `bestTitleMatch`, `normalizeTitle` + 36-entry Latin-1 fold map)*
9. [x] **`page_content.dart`** → `app/src/main/java/com/example/core/models/PageContent.kt` *(exact 1:1 `PageImage` + `ChapterText`)*
10. [x] **`person.dart`** → `app/src/main/java/com/example/core/models/Person.kt` *(exact 1:1 `PersonSource`, `PersonRef`, `PersonProfile`, `PersonWork`; wired to `CastMember`)*
11. [x] **`provider_info.dart` + `provider_info.g.dart`** → `app/src/main/java/com/example/core/models/ProviderInfo.kt` *(exact 1:1 `ProviderType`, `ProviderInfo`, Moshi `@JsonClass`, `fromJson`/`toJson`; wired into `MediaDetail` & `MediaItem`)*
12. [x] **`provider_setting_schema.dart`** → `app/src/main/java/com/example/core/models/ProviderSettingSchema.kt` *(exact 1:1 `ProviderSettingType`, `ProviderSettingOption`, `ProviderSettingSchema`, type-safe sealed `ProviderSettingDefault`, `tryParse`, `parseAll`)*
13. [x] **`search_quality.dart`** → `app/src/main/java/com/example/core/models/SearchQuality.kt` *(exact 1:1 `qualityBadgeLabel` + `dubBadgeLabel`)*
14. [x] **`source_pref.dart`** → `app/src/main/java/com/example/core/models/SourcePref.kt` *(exact 1:1 `SourcePrefType`, `SourcePref`, `fromMap`, `canDrawAny`, `hasUndrawable`, `listFrom`)*
15. [x] **`video_source.dart` + `video_source.g.dart`** → `app/src/main/java/com/example/core/models/VideoSource.kt` *(exact 1:1 `SourceContainer`, `AudioKind`, `Subtitle`, `VideoSource`, Moshi `@JsonClass`, conditional `providerName`, `@Transient` runtime fields, `isDrm`, `withSubtitles`, Equatable `equals`/`hashCode`, wire-exact `fromJson`/`toJson`)*
16. [x] **`watch_status.dart`** → `app/src/main/java/com/example/core/models/WatchStatus.kt` *(exact 1:1 `WatchStatus`, `labelFor`, `shortLabelFor`, `malStatusFor`, `watchStatusFromName`, `watchStatusFromAniList`; wired directly into `HomeRow.kt`)*
*(16 source files + 5 generated `.g.dart` JSON serialization adapters = 21 total files)*

---

## Completed Folder: `lib/core/error/` (2/2 files — Verified)
1. [x] **`exceptions.dart`** → `app/src/main/java/com/example/core/error/Exceptions.kt` *(exact 1:1 `ProviderException`, `JsRuntimeException`, `CloudflareRequiredException`, `NetworkException`)*
2. [x] **`network_failure.dart`** → `app/src/main/java/com/example/core/error/NetworkFailure.kt` *(exact 1:1 `isOfflineError`, `isOfflineErrorConfirmed`, swappable `hasRouteOut`, 3s DNS check to `one.one.one.one`)*

---

## Completed Folder: `lib/core/di/` (1/1 file — Verified)
1. [x] **`injector.dart`** → `app/src/main/java/com/example/core/di/Injector.kt` *(reflection-free `ServiceLocator`, `InjectorConstants`, `lnreaderBrowserHeaders`, `localSyncUserId`, `detectIsAndroidTv`, `runDeferredAppleTvBootTasks`, `validateVpsSyncEndpoint`, `applySimklConventions`, `buildBaseOkHttpClient`, phased `initDependencies` wired to `ThemeController` & `AppFontPrefs`)*

---

## Completed Folder: `lib/core/state/` (1/1 file — Verified)
1. [x] **`active_source_cubit.dart`** → `app/src/main/java/com/example/core/state/ActiveSourceCubit.kt` *(exact 1:1 `ActiveSourceCubit`, `ActiveSourceStore` + `SharedPreferences`, 12s pending boot timeout, `reapplySaved`, `onRestored`, `nuvioIdMatcher` hook)*

---

## Completed Folder: `lib/core/storage/` (1/1 file — Verified)
1. [x] **`storage_info.dart`** (+ native `zangetsu/storage` handler) → `app/src/main/java/com/example/core/storage/StorageInfo.kt` *(exact 1:1 `StatFs`, `DocumentsContract`, `StorageManager` volume resolution, coroutine `freeBytes` + `freeBytesBlocking`)*

---

## Completed Folder: `lib/core/hive/` (4/4 files — Verified)
1. [x] **`hive_key.dart`** → `app/src/main/java/com/example/core/hive/HiveKey.kt` *(exact 1:1 UTF-8 byte cap + `"h:<md5>"` fallback)*
2. [x] **`safe_box.dart`** → `app/src/main/java/com/example/core/hive/SafeBox.kt` *(exact 1:1 `hiveBoxDir`, `quarantinedBoxes`, atomic JSON persistence via Moshi, quarantine-to-`.hive.corrupt` self-healing)*
3. [x] **`source_icon_store.dart`** → `app/src/main/java/com/example/core/hive/SourceIconStore.kt` *(exact 1:1 `source_icons` box via `SafeBox`, `urlFor`, `recordAll`, `SourceIconRepoEntry` bridge pending `aniyomi_repo.dart`)*
4. [x] **`source_origin_store.dart`** → `app/src/main/java/com/example/core/hive/SourceOriginStore.kt` *(exact 1:1 `source_origins` box via `SafeBox`, `repoFor`, `record`)*

---

## Completed Folder: `lib/core/cache/` (3/3 files — Verified)
1. [x] **`app_image_cache.dart`** → `app/src/main/java/com/example/core/cache/AppImageCache.kt` *(Android `cacheDir/image_cache`, 14d/400-object limits, `ImageCacheRequest`, `cacheSizeBytes`, `clear`; tvOS-only sqflite workaround omitted; Coil wiring pending UI screens)*
2. [x] **`media_cache.dart`** → `app/src/main/java/com/example/core/cache/MediaCache.kt` *(exact 1:1 `sizeBytes`, `clear`, `formatBytes`, API-24-safe symlink-guarded cacheDir traversal, `onClearMemoryImageCache` hook)*
3. [x] **`playback_memory.dart`** → `app/src/main/java/com/example/core/cache/PlaybackMemory.kt` *(exact 1:1 `shouldTrim` + Android-preserved no-op `trimForPlayback`)*

---

## Completed Folder: `lib/core/prefs/` (2/2 files — Verified)
1. [x] **`list_sort.dart`** → `app/src/main/java/com/example/core/prefs/ListSort.kt` *(exact 1:1 `ListSort`, labels, `optionsFor`, `defaultSortFor`, `sortLibrary` w/ `ListSortEntry` bridge, `ListSortPrefs` via `ui_prefs` `SafeBox`)*
2. [x] **`source_lang_prefs.dart`** → `app/src/main/java/com/example/core/prefs/SourceLangPrefs.kt` *(exact 1:1 `LangPrefs`, `MangaLangPrefs`, `AnimeLangPrefs`, `CloudStreamLangPrefs`, `MangayomiLangPrefs` via `SafeBox` + `StateFlow<Int>`)*

---

## Completed Folder: `lib/core/privacy/` (1/1 file — Verified)
1. [x] **`incognito_mode.dart`** → `app/src/main/java/com/example/core/privacy/IncognitoMode.kt` *(exact 1:1 `privacy_prefs` `SafeBox`, `StateFlow<Boolean>` `notifier`, `on`, `init`, `set`)*

---

## Completed Folder: `lib/core/mode/` (2/2 files — Verified)
1. [x] **`content_mode.dart`** → `app/src/main/java/com/example/core/mode/ContentMode.kt` *(exact 1:1 `ContentMode`, `sourceIdMatchesContentMode`, `filterSourcesForMode`, wired to `ProviderType` & Material icons, `mangayomiContentTypeResolver` hook)*
2. [x] **`content_mode_cubit.dart`** → `app/src/main/java/com/example/core/mode/ContentModeCubit.kt` *(exact 1:1 `content_mode` `SafeBox`, per-mode active source memory, TV video-only guard, `loadedSourceIdsProvider` hook pending `SourceRepository`)*

---

## Completed Folder: `lib/core/locale/` (2/2 files — Verified)
1. [x] **`app_language_picker.dart`** → `app/src/main/java/com/example/core/locale/AppLanguagePicker.kt` *(exact 1:1 `appLanguageValueLabel`, `AppLanguagePhoneSheet`, `AppLanguageTvDialog`, strings added to `values/strings.xml`, wired directly to `LocaleController`)*
2. [x] **`locale_controller.dart`** → `app/src/main/java/com/example/core/locale/LocaleController.kt` *(exact 1:1 `locale_prefs` `SafeBox`, `StateFlow<Int>`, 12 UI locales, `localeFromTag`, `nativeNameForDevice`, `resolveAppLocale`)*

---

## Completed Folder: `lib/core/i18n/` (1/1 file — Verified)
1. [x] **`source_languages.dart`** → `app/src/main/java/com/example/core/i18n/SourceLanguages.kt` *(exact 1:1 `kSourceLanguages` 99-entry map, `sourceLangBase`, `sourceLangVisible`, `presentLangCodes`, `visibleInstalledSources`, `sortedSourceLangCodes`, `sourceLangLabel`, `defaultSourceLangs`)*

---

## Completed Folder: `lib/core/logging/` (3/3 files — Verified)
1. [x] **`app_logger.dart`** → `app/src/main/java/com/example/core/logging/AppLogger.kt` *(exact 1:1 2000-line ring buffer, compaction, serialized writer executor, `exportFile`, `redact` w/ all 4 secret regexes)*
2. [x] **`crash_reports.dart`** → `app/src/main/java/com/example/core/logging/CrashReports.kt` *(exact 1:1 safe switch, `BuildConfig.DEBUG` guard, `AppLogger.redact`, pluggable `CrashReporterBackend`)*
3. [x] **`log_report_service.dart`** → `app/src/main/java/com/example/core/logging/LogReportService.kt` *(exact 1:1 gzipped OkHttp upload, `refOf`, `ascii`, `sourcesSummary`, Android `Build` `deviceLabel`, context hooks)*

---

## Completed Folder: `lib/core/analytics/` (1/1 file — Verified)
1. [x] **`analytics.dart`** → `app/src/main/java/com/example/core/analytics/Analytics.kt` *(exact 1:1 safe switch, `log`, `logScreenView`, pluggable `AnalyticsBackend`)*

---

## Completed Folder: `lib/core/announce/` (2/2 files — Verified)
1. [x] **`announcement.dart`** → `app/src/main/java/com/example/core/announce/Announcement.kt` *(exact 1:1 `Announcement`, `AnnouncementStore` via `SafeBox` + `hiveKey` tombstones + `cleanRow` backup/sync helpers)*
2. [x] **`announcement_service.dart`** → `app/src/main/java/com/example/core/announce/AnnouncementService.kt` *(exact 1:1 OkHttp 12s feed fetch, Moshi parse, dotted-version targeting)*

---

## Completed Folder: `lib/core/app_icon/` (1/1 file — Verified)
1. [x] **`app_icon_service.dart`** (+ native `zangetsu/app_icon` handler) → `app/src/main/java/com/example/core/app_icon/AppIconService.kt` *(exact 1:1 `PackageManager` enable-first alias switching, `reconciledId`, `reconcileDuplicateAliasesAfterUpdate`, `SafeBox` `app_prefs`)*

---

## Completed Folder: `lib/core/brand/` (1/1 file — Verified)
1. [x] **`zangetsu_mark.dart`** → `app/src/main/java/com/example/core/brand/ZangetsuMark.kt` *(exact 1:1 traced `crescent`/`blade`/`slash` Compose `Path` geometry, `SIDE = 512f`, `BLADE_ANGLE_DEG = -35.1f`, `ZM`-safe `parseMarkPath`)*

---

## Completed Folder: `lib/core/network/` (3/3 files — Verified)
1. [x] **`network_banner.dart`** → `app/src/main/java/com/example/core/network/NetworkBanner.kt` *(exact 1:1 Compose pill, `Curves.easeOutCubic` 320ms slide, 240ms fade, 2.5s auto-hide, `#80000000` scrim, non-tappable, `back_online`/`no_internet` strings)*
2. [x] **`network_status.dart`** → `app/src/main/java/com/example/core/network/NetworkStatus.kt` *(exact 1:1 `StateFlow<Boolean?>`, OkHttp 4.5s dual-host reachability probe, 2s drop confirmation, single-flight rerun guard)*
3. [x] **`source_proxy.dart`** → `app/src/main/java/com/example/core/network/SourceProxy.kt` *(exact 1:1 `SourceProxyProtocol`, `SourceProxyConfig` validation & IPv4/IPv6 literal check, HTTP Basic auth + RFC 1928/1929 SOCKS5 `SocketFactory`, Android Keystore AES-256-GCM storage, dynamic hot-swapping OkHttp `Call.Factory`, 8s `HEAD` test, `nativePushHandler` hook)*

---

## Completed Folder: `lib/core/platform/` (3/3 active files — Verified; `apple_tv.dart` skipped)
1. [x] **`android_mpv.dart`** (+ native `mpvLibraryPath` handler) → `app/src/main/java/com/example/core/platform/AndroidMpv.kt` *(exact 1:1 `nativeLibraryDir/libmpv.so` resolution with ABI diagnostics & path guard)*
2. [x] **`app_paths.dart`** → `app/src/main/java/com/example/core/platform/AppPaths.kt` *(exact 1:1 Android `filesDir` writable root & named subdir helper; Apple TV branch omitted)*
3. [x] **`trusted_certificates.dart`** → `app/src/main/java/com/example/core/platform/TrustedCertificates.kt` + `res/raw/trusted_roots.pem` + `res/xml/network_security_config.xml` *(exact 1:1 Mozilla CA roots supplement alongside system roots, registered in `AndroidManifest.xml`, MPL-2.0 license ref preserved)*

---

## Completed Folder: `lib/core/metadata/` (10/10 files — Verified)
1. [x] **`episode_metadata_service.dart`** → `app/src/main/java/com/example/core/metadata/EpisodeMetadataService.kt` *(exact 1:1 `EpisodeMeta`, AniZip + parallel TMDB still backfill, `SafeBox` `episode_meta` cache, in-flight deduplication, `parseAniZip`/`parseTmdbSeason`/`absoluteEpisodeNumber`/`mergeMeta`)*
2. [x] **`metadata_enrichment.dart`** → `app/src/main/java/com/example/core/metadata/MetadataEnrichment.kt` *(exact 1:1 `seasons`, `resolveMalId`, `confidentAnimeMalId` ±1 year + season-suffix guard, 40-entry extras & 60-entry badges LRU in-flight caches, parallel TMDB/MAL/Simkl/Cinemeta enrichment; wired directly to `TitleBadges`)*
3. [x] **`people_service.dart`** → `app/src/main/java/com/example/core/metadata/PeopleService.kt` *(exact 1:1 AniList `Character`/`Staff` GraphQL + deduped `staffMedia`, TMDB `person`/`combined_credits`, `tmdbRole`, `plain` bio cleaner)*
4. [x] **`streaming_providers.dart`** → `app/src/main/java/com/example/core/metadata/StreamingProvidersService.kt` *(exact 1:1 parallel `/tv` + `/movie` fetch, dedup, popular-first sorting, session cache; wired directly to `StreamingService`)*
5. [x] **`streaming_service.dart`** → `app/src/main/java/com/example/core/metadata/StreamingService.kt` *(exact 1:1 `kPopularProviderIds`, `isSubscribableService`, `StreamingService.fromJson`, `logoUrl`)*
6. [x] **`synopsis.dart`** → `app/src/main/java/com/example/core/metadata/Synopsis.kt` *(exact 1:1 `cleanSynopsis` preserving paragraph breaks, decoding 10 HTML entities, stripping AniList markup)*
7. [x] **`title_badges.dart`** → `app/src/main/java/com/example/core/metadata/TitleBadges.kt` *(exact 1:1 `TitleBadges`, `certificationFrom`, `imdbIdFrom`, `tmdbFromFind`, `imdbRatingFrom`, `namesFrom`, `cinemetaCredits`, `tmdbCrewCredits`, `tmdbCreators`, `anilistStaffCredits`, `formatRuntime`)*
8. [x] **`title_logo_service.dart`** → `app/src/main/java/com/example/core/metadata/TitleLogoService.kt` *(exact 1:1 two-level `SafeBox` cache, sequential `prefetch`, `Mutex` `logoForPoster`, Stremio fallback, shared in-flight `/images` lookup, clean hooks)*
9. [x] **`tmdb.dart`** → `app/src/main/java/com/example/core/metadata/Tmdb.kt` *(exact 1:1 `HOST`, `BASE`, `FALLBACK_HOST`, `IMG`, `apiKeyInterceptor`, `TMDB_API_KEY` via `BuildConfig` + `.env.example` placeholder — no hardcoded key)*
10. [x] **`tmdb_fallback.dart`** → `app/src/main/java/com/example/core/metadata/TmdbFallbackInterceptor.kt` *(exact 1:1 OkHttp retry on `api.tmdb.org` only on `IOException`, rethrows original error)*

---

## Completed Folder: `lib/core/poster_source/` (3/3 files — Verified)
1. [x] **`custom_poster_prefs.dart`** → `app/src/main/java/com/example/core/poster_source/CustomPosterPrefs.kt` *(exact 1:1 `CustomPosterSurface`, `SafeBox` `custom_poster_source`, `StateFlow<Int>` `revision`, revision-cached sync reads, `reset`/`resetMemoryForTest`)*
2. [x] **`custom_poster_source.dart`** → `app/src/main/java/com/example/core/poster_source/CustomPosterSource.kt` *(exact 1:1 `urlForItem`, `idsForItem`, `contentTypeForItem`, `urlForHistory`, `idsForHistory`, `contentTypeForHistory`, `urlForRelation`, `idsForRelation`; wired directly to `CustomPosterUrlResolver`)*
3. [x] **`custom_poster_url_resolver.dart`** → `app/src/main/java/com/example/core/poster_source/CustomPosterUrlResolver.kt` *(exact 1:1 `CustomPosterIds`, 12 placeholders, optional `?`, pipe `|`, percent-decoding, RPDB host fallbacks, 32-entry cache, `validatePattern`)*

---

## In Progress Folder: `lib/core/repository/` (6 files — 5/6 done)
1. [x] **`catalogue_repository.dart`** → `app/src/main/java/com/example/core/repository/CatalogueRepository.kt` *(exact 1:1 `SourceOutcome`, `LoadedSource`, `SearchStatusResult`, `PolledSourcesResult`, `CatalogueRepository`)*
2. [x] **`catalogue_router.dart`** → `app/src/main/java/com/example/core/repository/CatalogueRouter.kt` *(exact 1:1 toggle vs `zm://` URL routing + `AppLogger` trace)*
3. [x] **`provider_settings_repository.dart`** → `app/src/main/java/com/example/core/repository/ProviderSettingsRepository.kt` *(exact 1:1 `SafeBox` `provider_settings`, `SharedFlow` `watch()`)*
4. [x] **`source_actions.dart`** → `app/src/main/java/com/example/core/repository/SourceActions.kt` *(exact 1:1 `joinChapterUrl` scheme guard, 2s `resolveExtensionSettingsMode`, `SourceActionsDelegate` hooks)*
5. [x] **`source_domain_overrides.dart`** → `app/src/main/java/com/example/core/repository/SourceDomainOverrides.kt` *(exact 1:1 `SafeBox` `source_domain_overrides`, `normalize`)*
6. [x] **`source_repository.dart`** → `app/src/main/java/com/example/core/repository/SourceRepository.kt` + `SourceRepositoryBridges.kt` *(exact 1:1 `CatalogueRepository` impl, prefetch 2m / resolved 20m / fast join 6s / search 3m / page 10m×12 LRU caches, `pickableSources` fingerprinting, language narrowing, `baseUrlFor`/`cfSolveTargetFor`, local download priority, `taggedName`, `normalizeEpisodeOrder`, clean ecosystem bridges)*

---

## Attribution & Change Log
- **Folder 01 (Project Setup)**: App name `Zangetsu`, `applicationId = "com.aistudio.zangetsu.kqxmpz"`, custom adaptive icon, and copied verbatim `LICENSE`, `NOTICE.md`, `LICENSE-Apache-2.0.txt`, `LICENSE-MPL-2.0.txt`.
- **Scan Complete**: Cloned exact repo `https://github.com/animemovie781-cloud/Zangetsu.git` (`05e4d466feaeaca80f1d2865228585c256d6f1b2`) and mapped all relevant non-Kotlin & Android folders (2,400+ files total).
- **Folder 02 / File 01 (`lib/core/theme/app_colors.dart`)**: Replaced initial placeholder colors with exact upstream values (`#0B0B0F` bg, `#16161C` surface, `#20212A` surface2, `#FF4D57` coral-red default accent, `settingsCard` lerp, `accentSoft`, `scrim`).
- **Folder 02 / File 02 (`lib/core/theme/app_font_prefs.dart`)**: Migrated 1:1 to `AppFontPrefs.kt` (`AppFont`, 9 exact font entries, `SharedPreferences` replacing Hive, `StateFlow<Int>` replacing `ValueNotifier<int>`, plus hooks for `SubtitleFontService` and `AppText`).
- **Folder 02 / File 03 (`lib/core/theme/app_text.dart`)**: Migrated 1:1 to `AppText.kt` and `styles_text.xml`, copied 4 bundled fonts (`inter.ttf`, `nunito_regular.ttf`, `noto_sans_regular.ttf`, `rubik_semibold.ttf`) from upstream `assets/fonts/`, and wired `AppFontPrefs.onFamilyApplied` to `AppText.fontFamily`.
- **Folder 02 / File 04 (`lib/core/theme/app_theme.dart`)**: Migrated 1:1 to `AppTheme.kt`, `values/themes.xml`, and `values-v28/themes.xml` (dark M3 scheme, 20dp bottom-sheet radius, 0.5dp divider, performance-mode no-splash & instant transitions hook, `shortEdges` cutout).
- **Folder 02 / File 05 (`lib/core/theme/theme_controller.dart`)**: Migrated 1:1 to `ThemeController.kt` and `colors_presets.xml` (AMOLED palette, 8 exact accent presets, Android 12+ `dynamicDarkColorScheme`, custom background HSV value clamp `0.42f`, adaptive colour / title logo toggles, per-profile theme overrides).
- **Folder 02 / File 06 (`lib/core/theme/theme_repaint_observer.dart`)**: Migrated 1:1 to `ThemeRepaintObserver.kt` (`ThemeRepaintableRoute`, `didPush`/`didPop`/`didRemove`/`didReplace`, `StateFlow` observation, plus Compose `LocalThemeRevision` helper). **Folder `lib/core/theme/` is 6/6 COMPLETE.**
- **Folder 03 / Files 01–02 (`lib/core/models/episode.dart` + `episode.g.dart`)**: Migrated 1:1 to `Episode.kt` (Moshi `@JsonClass`, `scanlatorLabel`, `seasonEpisodeOf`, wire-exact `fromJson`/`toJson`).
- **Folder 03 / File 03 (`lib/core/models/episode_title.dart`)**: Migrated 1:1 to `EpisodeTitle.kt` (`cleanTitle`, `stripGenericEpisodePrefix`, `episodeNumberInt`, `episodeDisplayTitle`, `episodeCardName`, `episodePresenceDetails`, `isGenericEpisodeTitle`, `carryEpisodeDisplayMeta`).
- **Folder 03 / File 04 (`lib/core/models/film.dart`)**: Migrated 1:1 to `Film.kt` (`isFilmContent` with exact precedence and single-episode heuristic + `zmKindResolver` hook; `MediaDetail.isFilm` extension pending `media_detail.dart` & `provider_info.dart`).
- **Folder 03 / File 05 (`lib/core/models/home_row.dart`)**: Migrated 1:1 to `HomeRow.kt` (sealed `HomeRow` with all 6 row types, fixed IDs, `trackerListRowStatuses`, `trackerRowIds`, `trackerRowIdsFor`, `isTrackerRowId`).
- **Folder 03 / File 06 (`lib/core/models/home_section.dart`)**: Migrated 1:1 to `HomeSection.kt` (`HomeSection` + `BrowseMore`) and wired `ProviderHomeRow` directly to `HomeSection`.
- **Folder 03 / Files 07–08 (`lib/core/models/media_detail.dart` + `media_detail.g.dart`)**: Migrated 1:1 to `MediaDetail.kt` (`MediaStatus`, `MediaTag`, `MediaDetail`, Moshi `@JsonClass`, `fromJson`/`toJson`, and `MediaDetail.isFilm`).
- **Folder 03 / File 09 (`lib/core/models/media_extras.dart`)**: Migrated 1:1 to `MediaExtras.kt` (`CastMember`, `MediaRelation`) and wired directly into `MediaDetail`.
- **Folder 03 / Files 10–11 (`lib/core/models/media_item.dart` + `media_item.g.dart`)**: Migrated 1:1 to `MediaItem.kt` (`MediaItem`, `MediaItemPage`, Moshi `@JsonClass`, `fromJson`/`toJson`, title normalization & matching helpers) and wired directly into `HomeSection`.
- **Folder 03 / File 12 (`lib/core/models/page_content.dart`)**: Migrated 1:1 to `PageContent.kt` (`PageImage` + `ChapterText`).
- **Folder 03 / File 13 (`lib/core/models/person.dart`)**: Migrated 1:1 to `Person.kt` (`PersonSource`, `PersonRef`, `PersonProfile`, `PersonWork`) and wired directly into `CastMember`.
- **Folder 03 / Files 14–15 (`lib/core/models/provider_info.dart` + `provider_info.g.dart`)**: Migrated 1:1 to `ProviderInfo.kt` (`ProviderType`, `ProviderInfo`, Moshi `@JsonClass`, `fromJson`/`toJson`) and replaced temporary `MediaProviderType` bridge across `MediaDetail.kt` and `MediaItem.kt`.
- **Folder 03 / File 16 (`lib/core/models/provider_setting_schema.dart`)**: Migrated 1:1 to `ProviderSettingSchema.kt` (`ProviderSettingType`, `ProviderSettingOption`, sealed `ProviderSettingDefault`, tolerant `tryParse`/`parseAll`).
- **Folder 03 / File 17 (`lib/core/models/search_quality.dart`)**: Migrated 1:1 to `SearchQuality.kt` (`qualityBadgeLabel` with all 16 CloudStream qualities + `dubBadgeLabel`).
- **Folder 03 / File 18 (`lib/core/models/source_pref.dart`)**: Migrated 1:1 to `SourcePref.kt` (`SourcePrefType`, `SourcePref`, `fromMap`, `canDrawAny`, `hasUndrawable`, `listFrom`).
- **Folder 03 / Files 19–20 (`lib/core/models/video_source.dart` + `video_source.g.dart`)**: Migrated 1:1 to `VideoSource.kt` (`SourceContainer`, `AudioKind`, `Subtitle`, `VideoSource`, Moshi `@JsonClass`, `@Json(name = "default")`, conditional `providerName`, `@Transient` runtime fields, `isDrm`, `withSubtitles`, Equatable `equals`/`hashCode`, wire-exact `fromJson`/`toJson`).
- **Folder 03 / File 21 (`lib/core/models/watch_status.dart`)**: Migrated 1:1 to `WatchStatus.kt` (`WatchStatus`, `labelFor`, `shortLabelFor`, `malStatusFor`, `watchStatusFromName`, `watchStatusFromAniList`), wired directly into `HomeRow.kt` (removing `HomeRowWatchStatus` & unused `HomeRowSectionRef`). **Folder `lib/core/models/` is 21/21 COMPLETE.**
- **Folder 04 / File 01 (`lib/core/error/exceptions.dart`)**: Migrated 1:1 to `Exceptions.kt` (`ProviderException`, `JsRuntimeException`, `CloudflareRequiredException`, `NetworkException`).
- **Folder 04 / File 02 (`lib/core/error/network_failure.dart`)**: Migrated 1:1 to `NetworkFailure.kt` (`isOfflineError`, `isOfflineErrorConfirmed`, swappable `hasRouteOut`, 3s `one.one.one.one` DNS lookup). **Folder `lib/core/error/` is 2/2 COMPLETE.**
- **Folder 05 / File 01 (`lib/core/di/injector.dart`)**: Migrated to `Injector.kt` (manual `ServiceLocator` replacing GetIt, `InjectorConstants`, `lnreaderBrowserHeaders`, `localSyncUserId`, Android `UiModeManager` TV detection, `validateVpsSyncEndpoint`, `applySimklConventions`, OkHttp 8s base client, phased `initDependencies` covering all 103 upstream registrations). **Folder `lib/core/di/` is 1/1 COMPLETE.**
- **Folder 06 / File 01 (`lib/core/state/active_source_cubit.dart`)**: Migrated 1:1 to `ActiveSourceCubit.kt` (`StateFlow<String>`, `SharedPreferences` `app_prefs` store, 12s pending boot timeout, `reapplySaved`, `onRestored`, `nuvioIdMatcher` hook). **Folder `lib/core/state/` is 1/1 COMPLETE.**
- **Folder 07 / File 01 (`lib/core/storage/storage_info.dart` + native `zangetsu/storage`)**: Migrated 1:1 to `StorageInfo.kt` (direct `StatFs`, `DocumentsContract`, `StorageManager` volume resolution). **Folder `lib/core/storage/` is 1/1 COMPLETE.**
- **Folder 08 / File 01 (`lib/core/hive/hive_key.dart`)**: Migrated 1:1 to `HiveKey.kt` (exact UTF-8 byte limit + `"h:<lowercase-md5-hex>"` hash for oversized keys).
- **Folder 08 / File 02 (`lib/core/hive/safe_box.dart`)**: Migrated 1:1 to `SafeBox.kt` (atomic Moshi JSON box storage under `filesDir/hive`, `quarantinedBoxes`, self-healing rename to `<name>.hive.corrupt`).
- **Folder 08 / File 03 (`lib/core/hive/source_icon_store.dart`)**: Migrated 1:1 to `SourceIconStore.kt` (`source_icons` `SafeBox`, `urlFor`, `recordAll`, `SourceIconRepoEntry` bridge pending `aniyomi_repo.dart`).
- **Folder 08 / File 04 (`lib/core/hive/source_origin_store.dart`)**: Migrated 1:1 to `SourceOriginStore.kt` (`source_origins` `SafeBox`, `repoFor`, `record`). **Folder `lib/core/hive/` is 4/4 COMPLETE.**
- **Folder 09 / File 01 (`lib/core/cache/app_image_cache.dart`)**: Migrated to `AppImageCache.kt` (Android `cacheDir/image_cache`, 14-day/400-object config, `ImageCacheRequest`, `cacheSizeBytes`, `clear`; Coil to be wired when UI screens land).
- **Folder 09 / File 02 (`lib/core/cache/media_cache.dart`)**: Migrated 1:1 to `MediaCache.kt` (`sizeBytes`, `clear`, `formatBytes`, API-24-safe symlink-guarded `cacheDir` traversal, `onClearMemoryImageCache` hook).
- **Folder 09 / File 03 (`lib/core/cache/playback_memory.dart`)**: Migrated 1:1 to `PlaybackMemory.kt` (`shouldTrim` + Android no-op `trimForPlayback`). **Folder `lib/core/cache/` is 3/3 COMPLETE.**
- **Folder 10 / File 01 (`lib/core/prefs/list_sort.dart`)**: Migrated 1:1 to `ListSort.kt` (`ListSort`, `listSortLabel`, `listSortDirectionLabel`, `optionsFor`, `defaultSortFor`, `sortLibrary`, `ListSortPrefs` via `ui_prefs` `SafeBox`).
- **Folder 10 / File 02 (`lib/core/prefs/source_lang_prefs.dart`)**: Migrated 1:1 to `SourceLangPrefs.kt` (`LangPrefs`, `MangaLangPrefs`, `AnimeLangPrefs`, `CloudStreamLangPrefs`, `MangayomiLangPrefs` via `SafeBox` + `StateFlow<Int>`). **Folder `lib/core/prefs/` is 2/2 COMPLETE.**
- **Folder 11 / File 01 (`lib/core/privacy/incognito_mode.dart`)**: Migrated 1:1 to `IncognitoMode.kt` (`privacy_prefs` `SafeBox`, `StateFlow<Boolean>` `notifier`, `on`, `init`, `set`). **Folder `lib/core/privacy/` is 1/1 COMPLETE.**
- **Folder 12 / File 01 (`lib/core/mode/content_mode.dart`)**: Migrated 1:1 to `ContentMode.kt` (`ContentMode`, Material icons, `matchesProvider`, `sourceIdMatchesContentMode`, `filterSourcesForMode`, `mangayomiContentTypeResolver` hook).
- **Folder 12 / File 02 (`lib/core/mode/content_mode_cubit.dart`)**: Migrated 1:1 to `ContentModeCubit.kt` (`content_mode` `SafeBox`, per-mode remembered source, TV video-only guard, `loadedSourceIdsProvider` hook). **Folder `lib/core/mode/` is 2/2 COMPLETE.**
- **Folder 13 / File 01 (`lib/core/locale/app_language_picker.dart`)**: Migrated 1:1 to `AppLanguagePicker.kt` (`appLanguageValueLabel`, phone `ModalBottomSheet`, TV D-pad `Dialog`, exact `app_en.arb` strings added to `res/values/strings.xml`, `LocaleControllerBridge` pending `locale_controller.dart`).
- **Folder 13 / File 02 (`lib/core/locale/locale_controller.dart`)**: Migrated 1:1 to `LocaleController.kt` (`locale_prefs` `SafeBox`, `StateFlow<Int>`, 12 locales, `localeFromTag`, `nativeNameForDevice`, `resolveAppLocale`), wired directly into `AppLanguagePicker.kt` (removing `LocaleControllerBridge`). **Folder `lib/core/locale/` is 2/2 COMPLETE.**
- **Folder 14 / File 01 (`lib/core/i18n/source_languages.dart`)**: Migrated 1:1 to `SourceLanguages.kt` (all 99 ISO language entries and exact filtering/default helpers). **Folder `lib/core/i18n/` is 1/1 COMPLETE.**
- **Folder 15 / File 01 (`lib/core/logging/app_logger.dart`)**: Migrated 1:1 to `AppLogger.kt` (2000-line ring buffer, compaction every 2000 lines, serialized background writer, `exportFile`, and 4-regex secret redaction).
- **Folder 15 / File 02 (`lib/core/logging/crash_reports.dart`)**: Migrated 1:1 to `CrashReports.kt` (safe switch, `BuildConfig.DEBUG` guard, `AppLogger.redact`, pluggable `CrashReporterBackend`).
- **Folder 15 / File 03 (`lib/core/logging/log_report_service.dart`)**: Migrated 1:1 to `LogReportService.kt` (gzipped OkHttp upload, `refOf`, `ascii`, `sourcesSummary`, Android `Build` `deviceLabel`). **Folder `lib/core/logging/` is 3/3 COMPLETE.**
- **Folder 16 / File 01 (`lib/core/analytics/analytics.dart`)**: Migrated 1:1 to `Analytics.kt` (safe `enabled` switch, `log`, `logScreenView`, pluggable `AnalyticsBackend`). **Folder `lib/core/analytics/` is 1/1 COMPLETE.**
- **Folder 17 / Files 01–02 (`lib/core/announce/announcement.dart`, `announcement_service.dart`)**: Migrated 1:1 to `Announcement.kt` (`SafeBox`, `hiveKey` tombstones, `ContentMode` check, backup/sync helpers) and `AnnouncementService.kt` (OkHttp 12s feed fetch, version-window targeting). **Folder `lib/core/announce/` is 2/2 COMPLETE.**
- **Folder 18 / File 01 (`lib/core/app_icon/app_icon_service.dart` + native `zangetsu/app_icon`)**: Migrated 1:1 to `AppIconService.kt` (`PackageManager` enable-first alias switching, `reconciledId`, duplicate-alias reconciliation, `SafeBox` `app_prefs`). **Folder `lib/core/app_icon/` is 1/1 COMPLETE.**
- **Folder 19 / File 01 (`lib/core/brand/zangetsu_mark.dart`)**: Migrated 1:1 to `ZangetsuMark.kt` (exact traced Compose `Path` geometry + `ZM`-safe `M`/`L`/`Z` parser). **Folder `lib/core/brand/` is 1/1 COMPLETE.**
- **Folder 20 / Files 01–02 (`lib/core/network/network_banner.dart`, `network_status.dart`)**: Migrated 1:1 to `NetworkBanner.kt` (exact slide/opacity animation, `Curves.easeOutCubic`, `2500ms` auto-hide, `zangetsu_network_banner_scrim` color, `back_online`/`no_internet` strings, `LiveRegionMode.Polite`, `testTag`) and `NetworkStatus.kt` (`StateFlow<Boolean?>`, OkHttp 4.5s dual-host probe, 2s drop confirmation, race-free single-flight rerun); added `android.permission.INTERNET` to `AndroidManifest.xml`.
- **Folder 20 / File 03 (`lib/core/network/source_proxy.dart`)**: Migrated 1:1 to `SourceProxy.kt` (`SourceProxyProtocol`, `SourceProxyConfig` validation & non-DNS IPv4/IPv6 check, HTTP Basic auth + RFC 1928/1929 SOCKS5 `SocketFactory`, Android Keystore AES-256-GCM storage, dynamic hot-swap OkHttp `Call.Factory`, 8s `HEAD` test, `nativePushHandler` hook). **Folder `lib/core/network/` is 3/3 COMPLETE.**
- **Folder 21 / File 01 (`lib/core/platform/android_mpv.dart` + native `mpvLibraryPath`)**: Migrated 1:1 to `AndroidMpv.kt` (direct `nativeLibraryDir/libmpv.so` resolution with ABI diagnostics and path validation; `apple_tv.dart` skipped).
- **Folder 21 / Files 02–03 (`lib/core/platform/app_paths.dart`, `trusted_certificates.dart`)**: Migrated 1:1 to `AppPaths.kt` (`filesDir` root & subdir helpers) and `TrustedCertificates.kt` (`CompositeX509TrustManager` + `SSLSocketFactory` + OkHttp helper), copied `res/raw/trusted_roots.pem` and `res/xml/network_security_config.xml`, and wired `android:networkSecurityConfig` in `AndroidManifest.xml`. **Folder `lib/core/platform/` is 3/3 COMPLETE.**
- **Folder 22 / Files 01–02 (`lib/core/metadata/episode_metadata_service.dart`, `metadata_enrichment.dart`)**: Migrated 1:1 to `EpisodeMetadataService.kt` (AniZip/TMDB parsers, parallel still backfill, `SafeBox` disk cache, in-flight dedup, `mergeMeta`) and `MetadataEnrichment.kt` (`confidentAnimeMalId`, 40/60-entry LRU in-flight caches, parallel TMDB/MAL/Simkl/Cinemeta enrichment, clean bridges & injected client IDs).
- **Folder 22 / Files 03–04 (`lib/core/metadata/people_service.dart`, `streaming_providers.dart`)**: Migrated 1:1 to `PeopleService.kt` (AniList `Character`/`Staff` GraphQL + deduped `staffMedia`, TMDB `person`/`combined_credits`, `tmdbRole`, `plain`) and `StreamingProvidersService.kt` (parallel `/tv` + `/movie` fetch, dedup, popular-first sort, session cache, `TmdbGet` alias, bridge pending `streaming_service.dart`).
- **Folder 22 / Files 05–06 (`lib/core/metadata/streaming_service.dart`, `synopsis.dart`)**: Migrated 1:1 to `StreamingService.kt` (`kPopularProviderIds`, `isSubscribableService`, `StreamingService.fromJson`, `logoUrl`; wired directly into `StreamingProvidersService.kt` removing temporary bridges) and `Synopsis.kt` (`cleanSynopsis`).
- **Folder 22 / Files 07–08 (`lib/core/metadata/title_badges.dart`, `title_logo_service.dart`)**: Migrated 1:1 to `TitleBadges.kt` (all badge/credit/runtime helpers; wired directly into `MetadataEnrichment.kt` removing temporary badge bridges) and `TitleLogoService.kt` (two-level `SafeBox` cache, sequential `prefetch`, `Mutex`-serialized `logoForPoster`, Stremio addon fallback, shared in-flight `/images` fetch, clean hooks).
- **Folder 22 / Files 09–10 (`lib/core/metadata/tmdb.dart`, `tmdb_fallback.dart`)**: Migrated 1:1 to `Tmdb.kt` (reading `TMDB_API_KEY` from `BuildConfig` via `.env.example` placeholder — no hardcoded API key; `apiKeyInterceptor` + synced `StreamingService`/`TitleLogoService` base constants) and `TmdbFallbackInterceptor.kt` (OkHttp retry on `api.tmdb.org` on `IOException`, preserving original error). **Folder `lib/core/metadata/` is 10/10 COMPLETE.**
- **Folder 23 / Files 01–02 (`lib/core/poster_source/custom_poster_prefs.dart`, `custom_poster_source.dart`)**: Migrated 1:1 to `CustomPosterPrefs.kt` (`SafeBox` `custom_poster_source`, `StateFlow<Int>` revision-cached sync reads) and `CustomPosterSource.kt` (`urlForItem`, `urlForHistory`, `urlForRelation` + ID/type helpers; bridges pending `custom_poster_url_resolver.dart`, `watch_history.dart`, `zmode_ids.dart`).
- **Folder 23 / File 03 (`lib/core/poster_source/custom_poster_url_resolver.dart`)**: Migrated 1:1 to `CustomPosterUrlResolver.kt` (`CustomPosterIds`, 12 placeholders, optional/pipe/percent syntax, RPDB cross-namespace fallback, 32-entry cache, `validatePattern`); wired directly into `CustomPosterSource.kt` removing temporary resolver bridges. **Folder `lib/core/poster_source/` is 3/3 COMPLETE.**
- **Folder 24 / Files 01–05 (`lib/core/repository/{catalogue_repository,catalogue_router,provider_settings_repository,source_actions,source_domain_overrides}.dart`)**: Migrated 1:1 to Kotlin with `SourceOutcome` (exact 6 states), `CatalogueRepository`, `CatalogueRouter`, `ProviderSettingsRepository` (`SafeBox` + `SharedFlow`), `SourceActions` (strict `joinChapterUrl` scheme guard + 2s settings timeout + `SourceActionsDelegate`), and `SourceDomainOverrides` (`SafeBox` + `normalize`).
- **Folder 24 / File 06 (`lib/core/repository/source_repository.dart`)**: Migrated 1:1 to `SourceRepository.kt` + `SourceRepositoryBridges.kt` (full `CatalogueRepository` impl with 2m prefetch / 20m resolved / 6s fast join / 3m search / 10m×12 LRU page caches, in-flight dedup, `invalidateSources` reload counter, `pickableSources` ID/revision fingerprinting, language narrowing, `cfSolveTargetFor`, `browseMore` including `stremio_catalog`, local download priority, `taggedName`, `normalizeEpisodeOrder`, clean ecosystem bridge interfaces & hooks). **Folder `lib/core/repository/` is 6/6 COMPLETE.**
- **Folder 25 / Files 01–07 (`lib/core/provider/{link_patience,reading_provider,crypto_ops,cs_dns,base_provider,cf_solve_needed,cf_clearance_store}.dart`)**: Migrated 1:1 to Kotlin (`PatientLinksElement`/`withPatientLinks`/`isPatientLinks`, `ReadingProvider`, `sha256Hex`/`aesCtrDecryptToString` via JCA, `CsDns` w/ `SharedPreferences` fallback + native hooks, `BaseProvider`, `CfSolveNeeded` thread-safe map + wired directly into `SourceRepositoryHooks.cfSolveUrlFor`, `CfClearanceStore` w/ `SafeBox` `"cf_clearance"` & 12h expiry pruning). **Folder `lib/core/provider/` is 7/16 IN PROGRESS.**
- **Folder 25 / Files 08–11 (`lib/core/provider/{provider_downloader,cs_repo_url,provider_repo_registry,js_call_scheduler}.dart`)**: Migrated 1:1 to Kotlin (`ProviderDownloader` w/ `SafeBox` `"provider_js_cache"`, 24h TTL, cache-buster & stale fallback; `CsRepoUrl` normalization, shortcode resolution & Cloudflare DoH retry w/ SNI preserved; `ProviderReposRegistry` w/ `SafeBox` `"provider_repos"`, `SharedFlow` watch & profile ownership bridge; `JsCallScheduler` two-lane fairness queue, 25s real deadline jobs, coroutine-context caller/background/slot keys, `ProviderCallAbandoned`). **Folder `lib/core/provider/` is 11/16 IN PROGRESS.**
- **Folder 25 / Files 12–13 (`lib/core/provider/{js_bootstrap,js_engine}.dart`)**: Migrated 1:1 to Kotlin (`K_JS_BOOTSTRAP`, `wrapProviderSource`, `wrapExtractorSource` verbatim; `JsEngine` interface, `JsRuntimeBackend` pluggable native adapter, `jsPoolSizeFor`/`jsPoolSize` reading `/proc/meminfo`, `InProcessJsEngine` & `WorkerThreadJsEngine` FIFO worker-thread engine). **Folder `lib/core/provider/` is 13/16 IN PROGRESS.**
- **Folder 25 / File 14 (`lib/core/provider/provider_registry.dart`)**: Migrated 1:1 to `ProviderRegistry.kt` (`isProviderVersionNewer`, `ProviderRegistryEntry`, composite key `repoUrl::sourceId`, `SafeBox` `"provider_registry"`, revision counter + `SharedFlow` watch, `nsfwSourceIds`/`typeOf`/`typeMapOf`/`manifestMapsOf`, `installFromBundled`, `install` w/ rollback & `newerThanMs` guard, `purgeBundled`, `uninstall`, `setEnabled`, `loadAll`, in-flight deduped `ensureRuntimeLoaded`/`loadRegisteredEntry`, clean `ProviderRuntimeLoader`/`RegistryProfileSourcesBridge` bridges). **Folder `lib/core/provider/` is 14/16 IN PROGRESS.**
- **Folder 25 / File 15 (`lib/core/provider/provider_manager.dart`)**: Migrated 1:1 to `ProviderManager.kt` + `AniyomiManager.kt` (`ProviderHealthStatus`, `looksLikeCloudflareBlock`, `looksLikeCfChallenge`, `JsHost` w/ engine pool, two-lane scheduler, in-flight fetch dedup, 25s fetch/call caps, OWNER-DISABLED raw fetch passthrough, manual `solveForUi`, crypto/timer/console channels; `JsProvider` w/ `decodeBigJson` >20KB, Sozo Read compat aliases, `homeSectionsFromJson`; `ProviderManager` implementing `ProviderRuntimeLoader`; `AniyomiManager` w/ `StateFlow` revision & 30m update TTL). **Folder `lib/core/provider/` is 15/16 IN PROGRESS.**
- **Folder 25 / File 16 (`lib/core/provider/cloudstream_provider.dart`)**: Migrated 1:1 to `CloudStreamProvider.kt` + `CloudStreamManager.kt` (`CloudStreamHostBridge`, `CloudStreamHooks`, `csMainPageCategoryId`/`csMainPageCategory`, `csPluginHasSettings`/`csPluginOpenSettings`/`csPluginResetData`/`csPluginLiveMainUrl`, exact Java `String.hashCode()` hex `csRepoTag`, `CloudStreamProvider : BaseProvider` w/ `hostKey`, `searchWithStatus`, `getDetail`, `patientLinks` polling, `cancelInFlightLinks`, `pollVideoSources`, `sourcesFromResult` w/ Referer slash fix & ClearKey DRM, in-flight deduped `getHome` & off-main decode >20KB, `browseMainPage`; `CsPluginMeta`, `CsUpdate`, `CsRepoGroup`, `CloudStreamManager` w/ `SafeBox` `"cs_repos"`, `StateFlow<Int>` revision, 30m update TTL, `CfSolveNeeded` push handling, `isComicSite` TV guard, `CsProfileSourcesBridge`). Wired `SourceRepositoryHooks.csPluginLiveMainUrl` directly to `csPluginLiveMainUrl`. **Folder `lib/core/provider/` is 16/16 COMPLETE.**
- **Folder 26 / Files 01–07 (`lib/core/playback/{search_scope,pinned_sources,search_history,subtitle_font_stage,subtitle_shift,link_warmup,list_status_store}.dart`)**: Migrated 1:1 to `SearchScope.kt`, `PinnedSources.kt` (`SafeBox` `"pinned_sources"` + `StateFlow`), `SearchHistory.kt` (`SafeBox` `"search_history"`, max 12, `IncognitoMode` guard), `SubtitleFontStage.kt` (`AppPaths.writableAppSubdir("sub_fonts")` + asset copy + `SubtitleFontStageHooks`), `SubtitleShift.kt` (SRT/VTT/ASS timing shifter), `LinkWarmup.kt` (OkHttp 64KB playlist / 1KB Range warm-up), and `ListStatusStore.kt` (`SafeBox` `"list_status"`, `StateFlow` revision, `hiveKey` + `profileScopedKey` hook). **Folder `lib/core/playback/` is 7/34 IN PROGRESS.**
- **Folder 26 / Files 08–13 (`lib/core/playback/{mpv_renderer,search_source_prefs,font_family_name,tv_playback_helpers,tv_playback_tracker,filler_service}.dart`)**: Migrated 1:1 to `MpvRenderer.kt` (`ActivityManager` low-RAM/RAM + `Build.HARDWARE` `mt67xx` detection, `AppLogger` logging, hooks for `PlaybackPrefs`), `SearchSourcePrefs.kt` (`SafeBox` `"search_prefs"` + `StateFlow` revision), `FontFamilyName.kt` (SFNT binary `name` table parser preferring ID 16 over 1), `TvPlaybackHelpers.kt` (`K_TV_SPEEDS`, `volumeBoostToMillibels`, `shouldScrobble`, `activeSkipInterval`, `maybeAutoAddToMyList`, `mediaItemForPlayback`), `TvPlaybackTracker.kt` (session-scoped Simkl live/scrobble/watching bridge), and `FillerService.kt` (`isFillerEpisode`, `nextAutoplayIndex`, OkHttp Tenrai client w/ in-flight dedup, 20-page cap & 550ms paging). **Folder `lib/core/playback/` is 13/34 IN PROGRESS.**
- **Folder 26 / Files 14–18 (`lib/core/playback/{parental_guide_service,history_merge,search_prefs,subtitle_translate_service,source_selection}.dart`) + `lib/core/translation/plain_text_translation_service.dart`**: Migrated 1:1 to `ParentalGuideService.kt` (Tiffara/TMDB IMDb resolution, 200-entry cache, worst-first sort), `HistoryMerge.kt` (`HistoryCanonicalMerge.runOnce` w/ `IncognitoMode` guard & MAL-only exact merge bridges), `SearchPrefs.kt` (`SearchLayout`, `SafeBox` `"search_view_prefs"`, `StateFlow` revision), `PlainTextTranslationService.kt` (Google keyless translate endpoint + response parser; **`lib/core/translation/` 1/1 COMPLETE**), `SubtitleTranslateService.kt` (wired directly to `PlainTextTranslationService`, concurrency 6, SRT/VTT cue parser), and `SourceSelection.kt` (`qualityRank`, `sortByQuality`, `availableKinds`, `sourcesForKind`, `resolutionPx`, `pickDefault`, `waitForPreferredQuality` reusing `PolledSourcesResult`, `awaitOrEmpty`). **Folder `lib/core/playback/` is 18/34 IN PROGRESS.**
- **Folder 26 / Files 19–23 (`lib/core/playback/{resume_store,external_player,subtitle_language,skip_service,subtitle_encode_skew}.dart`)**: Migrated 1:1 to `ResumeStore.kt` (`SafeBox` `"resume_positions"`, `IncognitoMode` guard, `finishedSummary` w/ 60s floor), `ExternalPlayer.kt` (`ExternalPlayerHostBridge`/`ExternalPlayerHooks`, `safeUrl`, `AppLogger` logging), `SubtitleLanguage.kt` (all 25 languages, ISO-639-1/2B/2T/native/aliases matchers), `SkipService.kt` (`SkipInterval : SkipIntervalRef`, `isEndingSkip`/`isRecapSkip`/`skipLabel`/`autoSkipAt`, OkHttp AniList/AniSkip/IntroDB client), and `SubtitleEncodeSkew.kt` (VTT OP gap refinement, pack intro fallback, cue shifting, `materializeSkewedSubtitles` under `cacheDir/zangetsu_sub_skew`). **Folder `lib/core/playback/` is 23/34 IN PROGRESS.**
- **Folder 26 / Files 24–26 (`lib/core/playback/{title_prefs,source_health_store,tv_track_helpers}.dart`)**: Migrated 1:1 to `TitlePrefsStore.kt` (`SafeBox` `"title_prefs"`, `sha256Hex` Stremio link hash, bingeGroup, subtitle/audio/quality/speed/favorite, `IncognitoMode` guard), `SourceHealthStore.kt` (`SafeBox` `"source_health"`, reusing `SourceOutcome` from `CatalogueRepository`, separate search & 14d/6-title playback health records, `StateFlow` revision), and `TvTrackHelpers.kt` (`TvTrack`, `TvSubtitleConfig`, `TvSubDecision`, Media3 edge/color/size/bg/pos buckets, `decideDefaultQuality` w/ `HlsVariantRef`, `decideSubtitle`, `subtitleFontFileName`/`subtitleFontAsset`, `parseSubtitleColor`, `captionStyleFromPrefs`). Wired `SubtitleFontStageHooks` directly to `TvTrackHelpers.kt`. **Folder `lib/core/playback/` is 26/34 IN PROGRESS.**
- **Folder 26 / Files 27–28 (`lib/core/playback/{hls,subtitle_download_service}.dart`)**: Migrated 1:1 to `Hls.kt` (`HlsVariant : HlsVariantRef`, `parseHlsMaster`, `HlsAudioRendition`, `hlsAttr`, `parseHlsAudioRenditions`, `hlsAudioForVariant`, `buildTrimmedMaster`, `looksLikeHlsUrl`, `fetchHlsVariants` via OkHttp w/ `sniff` 64 KB Range, `HlsSubtitleTrack`, `parseHlsSubtitles`) and `SubtitleDownloadService.kt` (`SubtitleSearchHit`, `SubtitleDownloadHooks` w/ no hardcoded SubDL key, two-tier Stremio OpenSubtitles v3 + SubDL lookup, native `ZipInputStream` extraction w/ `.txt` SRT sniffing & filename sanitization, `resolveImdbId`/`searchTmdbId` using `Tmdb.BASE`). **Folder `lib/core/playback/` is 28/34 IN PROGRESS.**
- **Folder 26 / Files 29–30 (`lib/core/playback/{subtitle_search_service,series_groups}.dart`)**: Migrated 1:1 to `SubtitleSearchService.kt` (`SubtitleSource`, `SubtitleSearchResult`, `SubtitleSearchException`, `SubtitleSearchHooks` w/ no hardcoded key, parallel interleaved OpenSubtitles + SubDL search, 3-step OpenSubtitles fallback, season-pack filter, `POST /download` + local file save) and `SeriesGroups.kt` (`SeriesCoverMode`, `SeriesGroup`, `SeriesGroupRemote` bridge targeting `mylist_series_groups`, `SeriesGroupStore` w/ `SafeBox` `"my_list_series_groups"`, `StateFlow<Int>` revision, exclusive membership, pending flush queue, owner adoption & stale pull). **Folder `lib/core/playback/` is 30/34 IN PROGRESS.**
- **Folder 26 / File 31 (`lib/core/playback/category_store.dart`)**: Migrated 1:1 to `CategoryStore.kt` (`ListCategory` w/ device-local `kind`, `CategoryRemote` bridge for `list_categories`/`profile_list_categories`/`mylist_categories`/`profile_mylist_categories`, `CategoryStore` w/ profile-scoped `SafeBox` `"list_categories"`, `library_sync_meta` stale pull throttle, write-before-delete cloud sync, `StateFlow<Int>` revision). **Folder `lib/core/playback/` is 31/34 IN PROGRESS.**
- **Folder 26 / File 32 (`lib/core/playback/watch_history.dart`)**: Migrated 1:1 to `WatchHistory.kt` (`HistoryEntry` w/ 0.92 `finished` threshold & `progress`, `HistoryPushResult`, `HistoryRemote` bridge for `history`/`profile_history`, `WatchHistory` w/ `IncognitoMode` guard, `SafeBox` `"watch_history"`, quarantine recovery on `library_sync_meta`, 2-min cloud push throttle + forced flush, `retryPending`, paged non-destructive cloud merge, `seedCloudIfNeeded`, `clearLocal` vs `clearAll`). **Folder `lib/core/playback/` is 32/34 IN PROGRESS.**
- **Folder 26 / File 33 (`lib/core/playback/my_list.dart`)**: Migrated 1:1 to `MyList.kt` (`MyListPushResult`, `MyListTrackerIds`, `MyListHooks`, `MyListRemote` bridge for `mylist`/`profile_mylist`/`mylist_sync_clock`/`mylist_sync_tombstones`, `MyListStore` w/ `SafeBox` `"my_list"`, `StateFlow<Int>` revision, incremental cursor sync + snapshot replay, persistent pending-add/pending-delete retry queues, quarantine recovery, tolerant `itemFromHive`). **Folder `lib/core/playback/` is 33/34 IN PROGRESS.**
- **Folder 26 / File 34 (`lib/core/playback/playback_prefs.dart`)**: Migrated 1:1 to `PlaybackPrefsConfig.kt` (`K_BUNDLED_SUBTITLE_FONTS`, `K_PLAYER_INFO_FIELDS`, `providerInfoLabel`, `resolveVideoOutput`, `mpvScalerOptions`, `DecoderPlatform`, `TvDecoderMode`, `resolveHwdec`, poster/player enums, `activityOrientationFor`, `resolveDefaultPlayerPackage`, `PlaybackPrefsHooks`, `PlaybackBufferParams`, `PlayerUiConstants`) and `PlaybackPrefs.kt` (`SafeBox` `"playback_prefs"`, legacy `experimentalExoPlayer` & `hw`/`hw+` migrations, `StateFlow<Int>` `remoteSkipChanges`/`posterRevision`, `bindPlaybackHooks()` wiring `MpvRendererHooks`, `SubtitleFontStageHooks`, `SubtitleDownloadHooks`, `SubtitleSearchHooks`, and `TvPlaybackHelperHooks`). **Folder `lib/core/playback/` is 34/34 COMPLETE.**
- **Folder 27 / Files 01–06 (`lib/core/download/{hls_segment_checkpoint,video_destination,download_subtitles,hls_download_journal,download_prefs,webvtt_merge}.dart`)**: Migrated 1:1 to `HlsSegmentCheckpoint.kt` (SHA-256 verified atomic segment cache), `VideoDestination.kt`, `DownloadPrefs.kt` (`SafeBox` `"download_prefs"`, `isUriPath`, `downloadDestinationLabel`, SAF URI & worker-pool limits), `HlsDownloadJournal.kt` (atomic base64url JSON queue journal + malformed cleanup), `WebVttMerge.kt` (WebVTT segment merger detecting relative vs media timeline cues), and `DownloadSubtitles.kt` (OkHttp sidecar downloader + `DownloadSubtitlesHooks` bridge for HLS tracks & `OfflineSubtitle`). **Folder `lib/core/download/` is 6/16 IN PROGRESS.**
- **Folder 27 / Files 07–11 (`lib/core/download/{cbz_image,external_subtitle_export,chapter_download,download_size_estimate,download_record}.dart`)**: Migrated 1:1 to `CbzImage.kt` (native `ZipFile` cached handle reader, `cbz:` scheme parser, `cbzPageCount`, `releaseCbz`), `ExternalSubtitleExport.kt` (SAF/public/private routing, `externalSubtitleFileName`, `webVttToSrt`), `ChapterDownload.kt` (`ChapterDownloadStatus`, `ChapterDownload` w/ `ContentMode`), `DownloadSizeEstimate.kt` (OkHttp HEAD & 1 MB-capped HLS playlist estimator), and `DownloadRecord.kt` (`DownloadStatus` camelCase wire names, `OfflineSubtitle`, `DownloadRecord`). Updated `DownloadSubtitles.kt` to return `List<OfflineSubtitle>` directly. **Folder `lib/core/download/` is 11/16 IN PROGRESS.**
- **Folder 27 / Files 12–13 (`lib/core/download/{chapter_download_store,chapter_downloader}.dart`)**: Migrated 1:1 to `ChapterDownloadStore.kt` (`SafeBox` `"chapter_downloads"`, `StateFlow<Int>` `revision`, cached `all()` & `countDone()`, `ownedFolder`, `dirFor`, `localPages`, `localText`, `publish` w/ pluggable `sharedStorageMover` & rollback, `zipPages` using native `ZipOutputStream` `STORED` + `CRC32`, `safeName`, SHA-1 path hash) and `ChapterDownloader.kt` (sequential chapter queue + concurrent page workers w/ `AtomicInteger`/`AtomicLong`, `StateFlow` `revision`/`inFlightFlow`, `resumeInterrupted`, `enqueue`/`enqueueMany`, `cancel`/`cancelAll`/`clearFailed`, novel inline `<img>` downloader/rewriter, 3-attempt page retry skipping HTTP 4xx, atomic `.part` writes, 500ms throttled persistence, `humanError`). **Folder `lib/core/download/` is 13/16 IN PROGRESS.**
- **Folder 27 / File 14 (`lib/core/download/download_service.dart`)**: Migrated 1:1 to `DownloadService.kt` + `DownloadWorker.kt` (`HLS_AUDIO_SUFFIX = ".audio"`, `MutableSharedFlow` event bus, `resultsDir`/`directJournal`/`jobJournal`, `DownloadServiceHooks` for Android ForegroundService / `TsRemuxer` / SAF / `MediaStore` / `HlsDownloader`, parallel job pump bounded by `DownloadPrefs.PARALLEL_MAX`, retry loop & offline wait, WebVTT/sidecar subtitles, atomic `.results` JSON markers). **Folder `lib/core/download/` is 14/16 IN PROGRESS.**
- **Folder 27 / File 15 (`lib/core/download/hls_downloader.dart`)**: Migrated 1:1 to `HlsDownloader.kt` (master/media playlist resolution, separate demuxed audio track fetch, AES-128-CBC PKCS7 decrypt, 188-byte TS sync strip, SHA-256 segment checkpointing, byte-range support, 3-attempt segment retries skipping HTTP 4xx, WebVTT rendition merger, wired into `DownloadService.initialize()` & `DownloadSubtitlesHooks`) + `HlsInspect.kt` (`mpegTsInspect` w/ unsigned byte math, `fmp4BaseMediaTimeSeconds`, `isoMdhdTimescale`/`isoTfdt`, `hlsUnwrapSegment`, `hlsLeadingExtinfSkew`, `hlsExtinfFingerprint`, `hlsCdnSwapEncode`). **Folder `lib/core/download/` is 15/16 IN PROGRESS.**
- **Folder 27 / File 16 (`lib/core/download/download_manager.dart`)**: Migrated 1:1 to `DownloadManagerBridges.kt`, `DirectDownloadEngine.kt` (concurrency-throttled OkHttp Range-resumable MP4/MKV engine + SAF streaming), `ExternalSubtitlePublisher.kt` (public SRT sidecar publisher), and `DownloadManager.kt` (`SafeBox` `"downloads"`, `StateFlow` `revision`/`recordsFlow`, mirror fallbacks, zmode sweep bridge, HLS TS->MP4 finalize hook, SAF/MediaStore/volume routing, torrent client bridge, `pruneMissing`, `reconcileBackgroundResults`, `finishedForEpisode`). **Folder `lib/core/download/` is 16/16 COMPLETE.**
- **Folder 28 / Files 01–13 (`lib/core/reading/*.dart`)**: Migrated 1:1 to `ChapterNav.kt`, `CropBorders.kt` (unsigned `Byte` margin scanner), `ReaderImageBudget.kt` (`ActivityManager.MemoryInfo` scaled ceilings), `VolumeKeys.kt` (Activity dispatch bridge), `TapZones.kt` (`ReaderAction`, `TapZone`, `TapZoneLayout`), `ReaderSettings.kt` (`FitMode`, `ContentScale`, Compose `ColorFilter`/`BlendMode`, `pairPages`), `ReaderPageQueue.kt` (sequential `TreeSet` priority queue), `ReaderPageImage.kt` (gapless Coil `AsyncImagePainter`), `PageFileCache.kt` (`cbz:`/`file`/`x-mihon-src`/`x-ani-src`/cache lookup + LRU trim), `ReaderPrefs.kt` (`SafeBox` `"reader_prefs"` + `StateFlow` + `tapZones`), `ReaderOverrides.kt` (`SafeBox` `"reader_overrides"`), `ReadStore.kt` (`SafeBox` `"read_positions"`, bookmarks, 95% threshold, `IncognitoMode` guard), and `ReadHistory.kt` (`SafeBox` `"read_history"`, offline pending queue, `ReadingHistoryRemote` cloud sync seam). **Folder `lib/core/reading/` is 13/13 COMPLETE.**
- **Folder 29 / Files 01–07 (`lib/core/reading/manga_translation/*.dart`)**: Migrated 1:1 to `MangaPageTranslationModels.kt`, `MangaTranslationCredentialStore.kt` (Android Keystore AES-256-GCM encrypted store), `MangaTranslationPlatform.kt` (`MangaTranslationPlatformHooks` native OCR/offline translate bridge), `MangaOnlineTranslationService.kt` (Google keyless + user-BYOK Gemini/Groq adapters + redacted diagnostics), `MangaPageTranslationService.kt` (12-page LRU + deduped in-flight requests), `MangaPageTranslationOverlay.kt` (Compose collision-avoiding speech bubble overlay), and `MangaTranslationLanguages.kt` (136-language catalog + script/code intersections). **Folder `lib/core/reading/manga_translation/` is 7/7 COMPLETE.**
- **Folder 30 / Files 01–03 (`lib/core/reading/tiles/*.dart`)**: Migrated 1:1 to `TilePyramid.kt`, `TileDecoder.kt` (native `BitmapRegionDecoder` + `TileLru` + `TileImage.liveBytes`), and `TiledPageImage.kt` (Compose `Canvas` viewport-driven subsampling + fallback). **Folder `lib/core/reading/tiles/` is 3/3 COMPLETE.**
- **Folder 31 / File 01 (`lib/core/export/epub_writer.dart`)**: Migrated 1:1 to `EpubWriter.kt` (`STORED` mimetype, `EPUB3` nav + `EPUB2` NCX, lenient HTML-to-XHTML sanitizer stripping `<script>`/`<style>`/`on*` and broken `<img>` refs). **Folder `lib/core/export/` is 1/1 COMPLETE.**
- **Folder 32 / Files 01–09 (`lib/core/aniyomi/*.dart`)**: Migrated 1:1 to `AniyomiSourceInfo.kt`, `AniyomiFilters.kt`, `AniyomiMapping.kt`, `AniyomiRepo.kt` (`index.pb` -> `index.json` -> `index.min.json` + jsDelivr mirror + `SourceIconStore`), `AniyomiUpdate.kt` (`AniyomiUpdateRef`), `ApkReplace.kt` (atomic swap & `.old` rollback + `ApkInstallQueue`), `AniyomiImageProvider.kt` (`AniyomiCoilFetcher` routing `x-ani-src`), `AniyomiProvider.kt`, and `AniyomiExtensionService.kt`. Wired `AniyomiManager` default update checker. **Folder `lib/core/aniyomi/` is 9/9 COMPLETE.**
- **Folder 33 / Files 01–10 (`lib/core/mihon/*.dart`)**: Migrated 1:1 to `MihonPbIndex.kt` (wire decoder + `GZIPInputStream` w/ unsigned bytes), `MihonRepo.kt`, `MihonSourceInfo.kt`, `MihonFilters.kt`, `MihonUpdate.kt`, `MihonMapping.kt`, `MihonImageProvider.kt` (`MihonCoilFetcher` routing `x-mihon-src`), `MihonProvider.kt` (`clearMihonHttpCache`), `MihonExtensionService.kt`, and `MihonManager.kt`. Wired real `AniyomiSourceInfo`/`MihonSourceInfo`/`clearMihonHttpCache` in `SourceRepositoryBridges.kt` and widened `PageFileCache` native sourceId to `Long`. **Folder `lib/core/mihon/` is 10/10 COMPLETE.**
- **Folder 34 / Files 01–04 (`lib/core/mangayomi/*.dart`)**: Migrated 1:1 to `MangayomiSourceId.kt` (`MangayomiContentType`, `mangayomiContentTypeOf`, domain contracts), `MangayomiCloudflare.kt`, `MangayomiProvider.kt`, and `MangayomiManager.kt` (LRU max-2 worker pool + encrypted settings). Wired real `MangayomiSource` into `SourceRepositoryBridges.kt` and `mangayomiContentTypeResolver` in `ContentMode.kt`. **Folder `lib/core/mangayomi/` is 4/4 COMPLETE.**
- **Folder 35 / Files 01–06 (`lib/core/lnreader/*.dart`)**: Migrated 1:1 to `NovelCloudflare.kt`, `NovelLangPrefs.kt`, `LnReaderExtensionService.kt` (`SafeBox` `"lnreader_plugins"`), `LnReaderRuntime.kt`, `LnReaderProvider.kt`, and `LnReaderManager.kt` (lazy QuickJS runtime construction invariant). **Folder `lib/core/lnreader/` is 6/6 COMPLETE.**
- **Folder 36 / Files 01–04 (`lib/core/torrent/*.dart`)**: Migrated 1:1 to `TorrentUtil.kt` (`isTorrentUrl`, `isValidTorrentHash`, `buildTorrentMagnet`), `TorrentPrefs.kt` (`SafeBox` `"torrent_prefs"`, `allowMobileData`), `TorrentService.kt` (serialized single-active stream lifecycle + native bridge), and `TorrentDownloadService.kt` (`: TorrentDownloadClient` w/ native bridge & progress stream). **Folder `lib/core/torrent/` is 4/4 COMPLETE.**
- **Folder 37 / Files 01–05 (`lib/core/debrid/*.dart`)**: Migrated 1:1 to `TorboxPrefs.kt` (filters, templates, Keystore API key), `TorboxApiClient.kt` (base32->hex hash normalizer, OkHttp w/ redacted auth logs), `TorboxFileSelector.kt`, `TorboxInstantService.kt` (5m availability / 15m link TTL caches, in-flight dedup, `prepareTopCached`), and `TorboxStreamFormatter.kt` (AIOStreams template engine + tag extractor). **Folder `lib/core/debrid/` is 5/5 COMPLETE.**
- **Folder 38 / Files 01–10 (`lib/core/nuvio/*.dart`)**: Migrated 1:1 to `NuvioModels.kt`, `NuvioScriptStore.kt`, `NuvioAnimeMapping.kt`, `NuvioRuntime.kt` (QuickJS microtask/HTTP pump driving `lnreader_cheerio`/`nuvio_harness`/`nuvio_cryptojs`), `NuvioManager.kt` (`: NuvioManagerBridge`, `SafeBox` repos/scrapers/prefs, profile scoping, password redaction), `NuvioProvider.kt` (`: BaseProvider, NuvioProviderBridge`, fast race + 10m×128 recent-success ordering), `NuvioStremioQuery.kt`, `NuvioStremioLinks.kt`, `NuvioPickerRows.kt`, and `NuvioBootstrap.kt`. **Folder `lib/core/nuvio/` is 10/10 COMPLETE.**
- **Folder 39 / Files 01–17 (`lib/core/stremio/*.dart`)**: Migrated 1:1 to `StremioBridgeModels.kt` (native OkHttp Stremio addon client + manifest/meta/stream/subtitle models), `StremioRef.kt`, `StremioAddonIcon.kt`, `StremioLibraryBadge.kt`, `StremioPosterShape.kt`, `StremioConfigurationMerge.kt` (3-way sync merge), `StremioBackupCipher.kt` (API-24-safe PBKDF2-HMAC-SHA256 + AES-256-GCM), `StremioManager.kt` (`: StremioManagerBridge`, Keystore secrets, LRU cache max 200, in-flight coalescing, Cinemeta seeding, profile scoping), `StremioConfiguration.kt`, `StremioLinkSession.kt` (bounded 4-request pool + Nuvio/YouTube integration), `StremioSubtitles.kt`, `StremioTorbox.kt`, `StremioStreamMapping.kt`, `StremioProvider.kt` (`: BaseProvider, StremioProviderBridge`, TorBox resolution, searchAddons Flow), `StremioRemote.kt`, `StremioBackup.kt`, `StremioSync.kt`, and `StremioHomeCache.kt` (encrypted atomic file cache). **Folder `lib/core/stremio/` is 17/17 COMPLETE.**
- **Folder 40 / Files 01–06 (`lib/core/anilist/*.dart`)**: Migrated 1:1 to `AniListGraphql.kt`, `AniListNetworkPolicy.kt` (`AniListRateLimited` + 429 `Retry-After` interceptor), `AniListTitle.kt` (`TitleLanguage`, `TitleLanguageHooks`, title resolvers), `AniListStore.kt` (`SafeBox` `"anilist"`, kind-namespaced ID/episode caches, high-water `scrobbled`, offline `pending` queue), `AniListApi.kt` (OkHttp GraphQL client + `EnrichmentAniListGateway`), and `AniListService.kt` (`: BaseTrackerListenable(), Tracker`, implicit OAuth via `TrackerDeepLinkBus`, scrobble + `flushPending`, custom lists, `exportSession`/`importSession`). **Folder `lib/core/anilist/` is 6/6 COMPLETE.**
- **Folder 41 / Files 01–13 (`lib/core/tracker/*.dart` & `relay/*.dart`)**: Migrated 1:1 to `Tracker.kt` (`MediaKind`, `Tracker`, `BaseTrackerListenable`, `TrackerOAuthConfig` via `BuildConfig`, `TrackerDeepLinkBus`, `TrackerPlatformHooks`), `TrackerBindingStore.kt`, `TrackerItemUrl.kt` (`wireMyListHook()`), `TrackerSwitchPrefs.kt`, `AiringCountdown.kt`, `SimklPlaybackSession.kt`, `relay/TrackerBlob.kt`, `relay/TrackerRelayCrypto.kt` (`wireStremioHomeCacheCrypto()`), `relay/TrackerRelay.kt`, `MalService.kt` (plain PKCE + token refresh, API-24-safe ISO parser), `MangaBakaService.kt` (S256 PKCE, JWT decode, `/v1/my/library`), `SimklService.kt` (5-min `fetchList` cache, `playbackSession`, `watchedBody`), and `TrackerHub.kt` (`asTvPlaybackTrackerHubBridge()`); added `.env.example` OAuth placeholders & `zangetsu://` deep-link intent filters in `AndroidManifest.xml`. **Folder `lib/core/tracker/` is 13/13 COMPLETE.**
- **Folder 42 / Files 01–07 (`lib/core/discord/*.dart`)**: Migrated 1:1 to `DiscordTokenStore.kt` (Android Keystore AES-256-GCM store), `DiscordConfig.kt` (reading `BuildConfig.DISCORD_APPLICATION_ID` via `.env.example` placeholder), `DiscordAuth.kt` (S256 PKCE via `MessageDigest`/`okio`), `DiscordPresence.kt` (`DiscordActivity`, progress timestamps, title/episode/app line mapping), `DiscordGateway.kt` (OkHttp WebSocket v10 heartbeat/reconnect), `DiscordSdkGateway.kt` (native Social SDK hook), and `DiscordRpc.kt` (`SafeBox` `"discord"`, `IncognitoMode` & `TrackerDeepLinkBus` wiring, token refresh, debounced presence & external-assets). **Folder `lib/core/discord/` is 7/7 COMPLETE.**
- **Folder 43 / Files 01–02 (`lib/core/cast/*.dart`)**: Migrated 1:1 to `CastController.kt` (`CastState`, `CastNativeBridge` MediaRouter/Cast hook, `castSubtitleMaps`, `castMimeFor`, `AppLogger` transition traces) and `CastProxy.kt` (pure Kotlin `ServerSocket` + OkHttp LAN HTTP server with token gate, CORS, Wi-Fi-first `_lanIp`, gzip/deflate decode, HLS playlist rewrite, decoy unwrapping, SRT->WebVTT conversion, and HTTP `206` byte-range slicing). **Folder `lib/core/cast/` is 2/2 COMPLETE.**
- **Folder 44 / Files 01–09 (`lib/core/notify/*.dart`)**: Migrated 1:1 to `SubscriptionStore.kt` (`SafeBox` `"subscriptions"` w/ `hiveKey` & deletion tombstones + `SharedFlow` changes), `CsNotify.kt`, `EpisodeAlertLog.kt`, `NotificationRouter.kt`, `NotificationService.kt` (Android channels, `NotificationManagerCompat`, `BigPictureStyle` OkHttp image fetch, `POST_NOTIFICATIONS` permission in manifest), `HomeInAppMessaging.kt` (Compose lifecycle + TV suppression), `PushService.kt`, `SubscriptionChecker.kt`, and `NotifySync.kt` (timestamped two-way cloud reconcile + reactive push). **Folder `lib/core/notify/` is 9/9 COMPLETE.**
- **Core Root Config (`lib/core/{environment,app_config}.dart`)**: Migrated 1:1 to `Environment.kt` (reading tracker OAuth IDs & `SUPABASE_ANON_KEY` via `BuildConfig` + `.env.example`, no hardcoded secrets) and `AppConfig.kt` (`PackageManager` init, `APP_ID`, `MANIFEST_SCHEMA_VERSION`, `LOG_INTAKE_URL`, `ANNOUNCEMENTS_URL`, `tmdbApiKey`).
- **Folder 45 / Files 01–04 (`lib/core/supabase/*.dart`)**: Migrated 1:1 to `AuthRoute.kt` (OkHttp + `SharedPreferences` + `okio` JWT validation), `AuthUser.kt`, `SupabaseService.kt` (OkHttp-backed `PostgrestClient`/`SupabaseAuthClient`/`SupabaseStorageClient`), and `CloudPostgrest.kt` + `asNotifyBridge()`. **Folder `lib/core/supabase/` is 4/4 COMPLETE.**
- **Folder 46 / Files 01–14 (`lib/core/profiles/*.dart`)**: Migrated 1:1 to `ProfileScope.kt`, `ProfileShellScope.kt`, `ProfileAvatarReference.kt`, `KlipyGifService.kt`, `ProfileLocalData.kt`, `ProfilePickerArtwork.kt`, `ProfileLockRemote.kt`, `OfflineProfilePin.kt` (API-24-safe PBKDF2-HMAC-SHA256 over `Mac`), `ProfileLockStore.kt` (Android Keystore AES-256-GCM), `SyncedProfileLockStore.kt`, `ProfileSources.kt` (`CsProfileSourcesBridge`), `ProfileAvatarUploader.kt` (`ExifInterface`, `Movie` GIF decoder + `SimpleGifEncoder`), `ViewerProfile.kt`, and `ViewerProfileAvatar.kt` (Coil + M3). **Folder `lib/core/profiles/` is 14/14 COMPLETE.**
- **Folder 47 / Files 01–08 (`lib/core/backup/*.dart`)**: Migrated 1:1 to `BackupPayload.kt`, `BackupCloud.kt`, `BackupFile.kt` (`MediaStore.Downloads` / SAF), `LibraryBackup.kt`, `NotificationsBackup.kt`, `SettingsBackup.kt`, `SourcesBackup.kt`, and `BackupService.kt` (wired to Stremio & Nuvio). **Folder `lib/core/backup/` is 8/8 COMPLETE.**
- **Folder 48 / Files 01–03 (`lib/core/schedule/*.dart`)**: Migrated 1:1 to `ScheduleModels.kt`, `AiringService.kt` (AniList 7-day parallel schedule + `FollowedShows`), and `ComingSoonService.kt` (Simkl calendar CDN + TMDB Discover fallback). **Folder `lib/core/schedule/` is 3/3 COMPLETE.**
- **Folder 49 / File 01 (`lib/core/search/title_suggestion_service.dart`)**: Migrated 1:1 to `TitleSuggestionService.kt` (parallel 4s AniList + TMDB autocomplete). **Folder `lib/core/search/` is 1/1 COMPLETE.**
- **Folder 50 / Files 01–04 (`lib/core/share/*.dart`)**: Migrated 1:1 to `LocalVideoLink.kt`, `PairLink.kt`, `ShareLink.kt`, and `OpenLinkService.kt` (`OpenLinkHooks` & `OpenLinkNavigator` seams). **Folder `lib/core/share/` is 4/4 COMPLETE.**
- **Folder 51 / Files 01–03 (`lib/core/stats/*.dart`)**: Migrated 1:1 to `ActivityLog.kt` (`SafeBox` `"stats_activity"` + profile scoping), `GenreCache.kt` (`SafeBox` `"stats_genres"` AniList/TMDB TTL cache), and `StatsModel.kt` (`computeTrackStats`, 12-week grid, streaks, `watchTimeText`). **Folder `lib/core/stats/` is 3/3 COMPLETE.**
- **Folder 52 / Files 01–02 (`lib/core/trailer/*.dart`)**: Migrated 1:1 to `YoutubeHls.kt` (visionOS HLS extractor + master/low/HD selector) and `TrailerService.kt` (AniList/TMDB lookup + InnerTube `ANDROID_VR` muxed/adaptive fallback). **Folder `lib/core/trailer/` is 2/2 COMPLETE.**
- **Folder 53 / Files 01–02 (`lib/core/update/*.dart`)**: Migrated 1:1 to `ExtensionAutoUpdater.kt` (JS/CloudStream/Aniyomi updates) and `UpdateService.kt` (GitHub/Codeberg release checker, ABI picker, OkHttp APK downloader). **Folder `lib/core/update/` is 2/2 COMPLETE.**
- **Folder 54 / File 01 (`lib/core/widget/continue_widget_service.dart` + native `ContinueWidget.kt` & widget XMLs)**: Migrated 1:1 to `ContinueWidgetService.kt` and `ContinueWidget.kt` (`ContinueWidgetWide`/`ContinueWidgetSmall` registered in `AndroidManifest.xml`). **Folder `lib/core/widget/` is 1/1 COMPLETE.**

