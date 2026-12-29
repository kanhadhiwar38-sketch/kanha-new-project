# Zangetsu Dart → Kotlin: Remaining Features Inventory

Generated 2026-12-28 from actual file/line counts (Dart original vs Kotlin project).
Line % sirf code volume hai — runtime/build verification alag se hoga. Core essentially
likha hua hai; features/screens hi asal remaining kaam hain.

**Features total: Dart 187,983 lines vs Kotlin 22,526 lines (12% by lines, is run ke naye modules se pehle).**

| Done | Module | Dart files | Dart lines | Kotlin files | Kotlin lines | Lines % | Status |
|---|---|---:|---:|---:|---:|---:|---|
| [ ] | `features/aniyomi` | 1 | 438 | 0 | 0 | 0% | MISSING |
| [ ] | `features/announce` | 1 | 255 | 0 | 0 | 0% | MISSING |
| [x] | `features/auth` | 11 | 3,929 | 7 | 3,774 | 96% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `features/backup` | 2 | 657 | 0 | 0 | 0% | MISSING |
| [ ] | `features/comments` | 17 | 6,542 | 0 | 0 | 0% | MISSING |
| [ ] | `features/community` | 1 | 212 | 0 | 0 | 0% | MISSING |
| [ ] | `features/companion` | 16 | 8,726 | 0 | 0 | 0% | MISSING |
| [ ] | `features/detail` | 25 | 19,915 | 0 | 0 | 0% | MISSING |
| [ ] | `features/downloads` | 7 | 4,116 | 0 | 0 | 0% | MISSING |
| [ ] | `features/history` | 1 | 945 | 1 | 643 | 68% | PARTIAL |
| [ ] | `features/home` | 50 | 27,339 | 37 | 9,573 | 35% | PARTIAL |
| [ ] | `features/mihon` | 1 | 443 | 0 | 0 | 0% | MISSING |
| [ ] | `features/notify` | 2 | 774 | 0 | 0 | 0% | MISSING |
| [x] | `features/onboarding` | 6 | 1,708 | 6 | 1,579 | 92% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `features/people` | 2 | 798 | 0 | 0 | 0% | MISSING |
| [ ] | `features/player` | 52 | 36,935 | 0 | 0 | 0% | MISSING |
| [ ] | `features/profiles` | 6 | 5,464 | 6 | 3,048 | 56% | PARTIAL |
| [ ] | `features/reader` | 15 | 10,797 | 0 | 0 | 0% | MISSING |
| [ ] | `features/schedule` | 3 | 2,580 | 3 | 1,345 | 52% | PARTIAL |
| [ ] | `features/search` | 15 | 6,521 | 0 | 0 | 0% | MISSING |
| [ ] | `features/settings` | 40 | 20,123 | 0 | 0 | 0% | MISSING |
| [ ] | `features/shell` | 6 | 3,425 | 6 | 1,673 | 49% | PARTIAL |
| [ ] | `features/sources` | 35 | 17,831 | 0 | 0 | 0% | MISSING |
| [ ] | `features/stats` | 2 | 1,910 | 2 | 891 | 47% | PARTIAL |
| [ ] | `features/trailer` | 1 | 280 | 0 | 0 | 0% | MISSING |
| [ ] | `features/tts` | 11 | 2,269 | 0 | 0 | 0% | MISSING |
| [ ] | `features/update` | 1 | 566 | 0 | 0 | 0% | MISSING |
| [ ] | `features/watch_together` | 10 | 2,485 | 0 | 0 | 0% | MISSING |
| [x] | `core/analytics` | 1 | 44 | 1 | 67 | 152% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/anilist` | 6 | 2,111 | 6 | 1,938 | 92% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/aniyomi` | 9 | 1,996 | 9 | 1,780 | 89% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/announce` | 2 | 440 | 2 | 460 | 105% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/app_icon` | 1 | 140 | 1 | 205 | 146% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/backup` | 8 | 1,567 | 8 | 1,401 | 89% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/brand` | 1 | 127 | 1 | 144 | 113% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/cache` | 3 | 163 | 3 | 265 | 163% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/cast` | 2 | 917 | 2 | 959 | 105% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/debrid` | 5 | 1,415 | 5 | 1,670 | 118% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `core/di` | 1 | 1,447 | 1 | 501 | 35% | PARTIAL |
| [x] | `core/discord` | 7 | 1,302 | 7 | 1,526 | 117% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/download` | 16 | 6,729 | 21 | 7,144 | 106% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/error` | 2 | 113 | 2 | 157 | 139% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/export` | 1 | 463 | 1 | 521 | 113% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/hive` | 4 | 199 | 4 | 428 | 215% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/i18n` | 1 | 228 | 1 | 234 | 103% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/lnreader` | 6 | 859 | 6 | 828 | 96% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/locale` | 2 | 356 | 4 | 2,863 | 804% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/logging` | 3 | 478 | 3 | 596 | 125% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/mangayomi` | 4 | 841 | 4 | 1,047 | 124% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/metadata` | 10 | 2,321 | 10 | 2,636 | 114% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `core/mihon` | 10 | 2,545 | 10 | 2,133 | 84% | PARTIAL |
| [x] | `core/mode` | 2 | 195 | 2 | 256 | 131% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `core/models` | 21 | 2,643 | 16 | 2,114 | 80% | PARTIAL |
| [x] | `core/network` | 3 | 418 | 3 | 838 | 200% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/notify` | 9 | 1,567 | 9 | 1,618 | 103% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/nuvio` | 10 | 2,380 | 10 | 2,647 | 111% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/platform` | 4 | 124 | 3 | 258 | 208% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/playback` | 34 | 8,969 | 35 | 8,797 | 98% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/poster_source` | 3 | 1,005 | 3 | 957 | 95% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/prefs` | 2 | 208 | 2 | 283 | 136% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/privacy` | 1 | 36 | 1 | 64 | 178% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/profiles` | 14 | 3,414 | 14 | 3,952 | 116% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/provider` | 16 | 6,361 | 18 | 5,838 | 92% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/reading` | 23 | 5,428 | 23 | 5,044 | 93% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/repository` | 6 | 2,034 | 7 | 2,047 | 101% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/schedule` | 3 | 590 | 3 | 714 | 121% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/search` | 1 | 137 | 1 | 176 | 128% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `core/share` | 4 | 506 | 4 | 409 | 81% | PARTIAL |
| [x] | `core/state` | 1 | 134 | 1 | 220 | 164% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/stats` | 3 | 538 | 3 | 669 | 124% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/storage` | 1 | 25 | 1 | 94 | 376% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/stremio` | 17 | 3,858 | 18 | 4,794 | 124% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/supabase` | 4 | 262 | 4 | 1,160 | 443% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/theme` | 6 | 693 | 6 | 1,066 | 154% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/torrent` | 4 | 260 | 4 | 406 | 156% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/tracker` | 13 | 3,654 | 13 | 3,706 | 101% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/trailer` | 2 | 589 | 2 | 671 | 114% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/translation` | 1 | 80 | 1 | 92 | 115% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/tv` | 20 | 3,128 | 20 | 2,871 | 92% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/ui` | 68 | 17,015 | 65 | 15,534 | 91% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/update` | 2 | 469 | 2 | 523 | 112% | DONE (code likha, build/runtime verify baaki) |
| [x] | `core/widget` | 1 | 120 | 2 | 405 | 338% | DONE (code likha, build/runtime verify baaki) |
| [ ] | `core/zmode` | 22 | 7,787 | 22 | 6,471 | 83% | PARTIAL |

## Is milestone me port ho raha hai
- [x] `features/search` — SearchScreen
- [x] `features/detail` — DetailScreen
- [x] `features/sources` — SourcesScreen
- [x] `features/downloads` — DownloadsScreen
- [x] App wiring: MainActivity (template hatao), Injector init, ZangetsuTheme, RootShell navigation, deep links

## Uske baad baaki (priority order)
1. `features/player` (36,935 Dart lines) — Media3/MPV native dependency chahiye
2. `features/settings` (20,123)
3. `features/reader` (10,797)
4. `features/companion` (8,726), `features/comments` (6,542)
5. `features/watch_together` (2,485), `features/tts` (2,269)
6. Chhote: backup UI, people, trailer, notify, update, community, aniyomi/mihon UI, announce
7. Home baaki hissa (27,339 Dart vs maujud Kotlin), assets/JS providers, jniLibs/MPV,
   original Android native bridges, tests port (758 Dart test files)

## Update 2026-12-28 (milestone complete)
- Search 14 files/6,192 lines, Detail 9/3,600, Sources 5/3,245, Downloads 7/3,814 port hue.
- Claude se Notify (2/656), Announce (1/258), Settings part (9/3,099) bhi jud gaye.
- Full project kotlinc compile: 553 files, 0 errors. Debug APK manually packaged (d8+apksigner).
