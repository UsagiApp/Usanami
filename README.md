<div align="center">

<a href="#">
    <img src="./.github/assets/icon.png" alt="Usanami" title="Usanami" width=20%>
</a>

<br>

**Usanami is a free and open-source video player and streaming app for Android, forked from [Usagi](https://github.com/UsagiApp/Usagi)**

![Android 5.0](https://img.shields.io/badge/android-5.0+-brightgreen)

### TODO

| # | Item | Status | Notes |
|---|---|---|---|
| 1 | **Update App Name and Icon** | 🟢 Done | `app_name` → Usanami, package → `org.draken.usanami`, `UsanamiApp.kt` created (debug+release), Theme.Usagi → Theme.Usanami (395 refs), colors usagi_* → usanami_*, deep link schemes → usanami. Icon still needs visual replacement. |
| 2 | **Implement Video Player** | 🟢 Done | ExoPlayer + gestures (double-tap seek, brightness/volume swipe), speed dialog, resize cycling, fullscreen toggle, lock toggle. PiP mode (auto-enter on home, manual button, PiP actions). Quality selector (track-based dialog). Playlist with bottom sheet (episode list, prev/next, repeat/shuffle). Subtitle track selection (on/off, language pick) + settings (font size, color, enable/disable). |
| 3 | **Adapt Download Manager** | 🟢 Done | VideoDownloadWorker with pause/resume, HTTP Range resume, ETA tracking. VideoCacheManager with two-tier storage (ExoPlayer SimpleCache + persisted downloads). Notifications, WorkManager scheduling. |
| 4 | **Replace Manga Terminology** | 🟢 Done | Full rename: 469 files changed (5038+/5038-). Entities, DAOs, repositories, UI adapters, ViewModels, XML layouts, imports all renamed. DB table names preserved (TABLE_MANGA, TABLE_CHAPTERS) to avoid Room migrations. Tsuki imports updated (MangaLoaderContext→MediaLoaderContext, etc.). |
| 5 | **Update Settings Screens** | 🟢 Done | PlayerSettingsFragment added with playback speed, autoplay, HW accel, subtitles. pref_readers.xml + pref_reader.xml stubs created for compilation. Reader settings entry replaced with Player settings. |
| 6 | **Plugin/Extension Integration** | 🟢 Done | `AnimeSourceParser` adapter bridges Aniyomi `AnimeSource` → Tsuki `MediaParser`. `MediaDynamicRepository` auto-detects Aniyomi extensions from JARs. Model mapping: `SAnime`↔`Media`, `SEpisode`↔`Episode`, `Video`/`Hoster`↔`VideoSource`. `AnimeCatalogueSource` support for search/popular. |
| 7 | **Clean Up Stubs** | 🟡 Partial | Reader stubs kept as compilation stubs (14 files, referenced by 20+ other files). Manifest stripped of 1176 lines of manga deep links (1697→528 lines). ColorFilterConfigActivity + ReaderTapGridConfigActivity commented out in manifest. |

**✅ Compile blockers resolved:** `UsanamiApp.kt` created, `pref_readers.xml`/`pref_reader.xml` created, `ColorFilterConfigActivity` removed from manifest.

### Step 6 — Plugin/Extension Integration (Detailed)

#### Aniyomi Extension API

Aniyomi extensions use the `AnimeSource` interface from the `source-api` module. Each extension implements:

```kotlin
interface AnimeSource {
    val id: Long
    val name: String
    val lang: String
    suspend fun getAnimeDetails(anime: SAnime): SAnime
    suspend fun getEpisodeList(anime: SAnime): List<SEpisode>
    suspend fun getSeasonList(anime: SAnime): List<SAnime>
    suspend fun getHosterList(episode: SEpisode): List<Hoster>
    suspend fun getVideoList(hoster: Hoster): List<Video>
}
```

**Data flow:** `AnimeSource` → `getEpisodeList()` → `getHosterList(episode)` → `getVideoList(hoster)` → playback.

The `AnimeHttpSource` base class handles HTTP parsing, while extensions override `getVideoList()` to extract streaming URLs from HTML/JSON.

#### TsukiMix Compatibility Layer

`TsukiMix` bridges Aniyomi-style extensions to the Tsuki core library by mapping:
- `SAnime` → `Media`
- `SEpisode` → `Episode`
- `Video` / `Hoster` → `VideoSource`
- `AnimeSource` → `MediaParser` (via adapter)

This allows existing Aniyomi extensions to work with the Tsuki model system without modification.

#### Usanami Plugin Loading Architecture

Usanami has **three plugin loading mechanisms**:

1. **JAR Plugin Loading (Primary)** — `MediaDynamicRepository`:
   - Loads `.jar` files from `plugins/` directory at startup
   - Creates `PluginClassLoader` (extends `DexClassLoader`) per JAR
   - Reflectively instantiates parsers via `MediaParserFactoryKt`
   - Registers sources in `MediaSourceRegistry` (in-memory singleton)
   - At runtime, `MediaRepository.Factory.create()` dispatches to the correct parser

2. **External ContentProvider Plugins** — `external/` package:
   - Discovers APKs declaring `Intent("app.kotatsu.parser.PROVIDE_MANGA")`
   - No class loading — queries ContentResolver for manga/episode data
   - Auto-discovers installs/uninstalls via broadcast receivers

3. **Video Source System** — `player/source/` package:
   - `AnimeSourceAdapter` wraps `eu.kanade.tachiyomi.animesource.AnimeSource` into `VideoSource`
   - Used by `PlayerViewModel` for ExoPlayer playback
   - **Currently disconnected** from the plugin loading system

#### What's Done ✅

- [x] `TsukiMix` implements full Aniyomi extension API (`SAnime`, `SEpisode`, `Hoster`, `Video`, `AnimeHttpSource`)
- [x] `MediaDynamicRepository` loads JAR plugins with classloader isolation
- [x] `PluginClassLoader` handles `tsuki.*` delegation and legacy `org.koitharu.kotatsu.parsers.*` compat
- [x] `MediaSourceRegistry` tracks all loaded sources with `SharedFlow` updates
- [x] `MediaSourcesRepository` assimilates sources into Room DB, handles enable/disable/pin
- [x] `PlayerViewModel` plays video via ExoPlayer with HLS, caching, and quality selection
- [x] `AnimeSourceAdapter` bridges `AnimeSource` → `VideoSource` interface
- [x] **`AnimeSourceParser`** — New adapter class wrapping `AnimeSource` as `MediaParser`
- [x] **`MediaDynamicRepository`** — Now detects and loads Aniyomi-style extensions from JARs
- [x] **Model mapping** — `SAnime`↔`Media`, `SEpisode`↔`Episode`, `Video`/`Hoster`↔`VideoSource`
- [x] **AnimeCatalogueSource support** — Uses `getPopularAnime()`/`getSearchAnime()` when available

#### What's Remaining 🟡

- [ ] End-to-end testing with real Aniyomi extensions
- [ ] Handle extension-specific HTTP headers and cookies in the player
- [ ] UI for managing Aniyomi extensions (install/uninstall)
- [ ] Handle extension authentication/login flows

### About

Usanami is a fork of [Usagi](https://github.com/UsagiApp/Usagi) reimagined as a video streaming application. It uses the [Tsuki](https://github.com/UsanamiApp/Tsuki) core library (forked with Media/Episode/VideoSource models) and [Aniyomi](https://github.com/aniyomiorg/aniyomi)-compatible extension plugins for video sources.

### Project Repositories

| Repository | Description |
|---|---|
| [Usanami](https://github.com/UsagiApp/Usanami) | Main application — this repo |
| [Tsuki](https://github.com/UsanamiApp/Tsuki) | Core library (Media models, networking, database) |
| [plugins](https://github.com/UsanamiApp/plugins) | Video source extension framework |
| [TsukiMix](https://github.com/UsanamiApp/TsukiMix) | Aniyomi extension API compatibility layer |

### License

[![GNU GPLv3 Image](https://www.gnu.org/graphics/gplv3-127x51.png)](http://www.gnu.org/licenses/gpl-3.0.en.html)

<div align="left">

All programs from the Usanami project are free, open-source programs under the GPL license. You may copy, distribute, and modify the software as long as you keep track of changes/dates in the source files.

</div>
