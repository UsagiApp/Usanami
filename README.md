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
| 1 | **Update App Name and Icon** | 🟡 Partial | `app_name` → Usanami, package → `org.draken.usanami`. But Application class still `UsagiApp`, theme/colors still `Theme.Usagi`, icon likely still Usagi. |
| 2 | **Implement Video Player** | 🟡 Partial | Basic ExoPlayer shell works (play/pause, seek). Missing: PiP, subtitles, quality selector, gestures, speed controls, playlist. |
| 3 | **Adapt Download Manager** | 🔴 Not Started | Fully intact manga page-downloader (`DownloadProgress` tracks chapters/pages, `DownloadWorker` uses `MangaDataRepository`, `MangaChapter`). Needs full rewrite for video. |
| 4 | **Replace Manga Terminology** | 🔴 Not Started | 95+ `manga` strings, 75+ `chapter` strings in XML. Thousands of Kotlin references (`MangaRepository`, `MangaChapter`, `MangaPage`). Cross-cutting rename. |
| 5 | **Update Settings Screens** | 🔴 Not Started | Full reader settings intact (`ReaderSettingsFragment`, tap grid config, color filter). `pref_readers.xml` missing — compile error. No video playback settings. |
| 6 | **Plugin/Extension Integration** | 🔴 Not Started | Plugin infra is manga-specific (`MangaDynamicRepository`, JAR classloaders). No video source abstraction wired in. `TsukiMix` provides Aniyomi API stubs but not integrated. |
| 7 | **Clean Up Stubs** | 🟡 Partial | Reader files neutered to no-ops but not removed. `ColorFilterConfigActivity` in manifest has no source file. `UsanamiApp` class doesn't exist (manifest references it). |

**⚠️ Compile blockers:** Missing `UsanamiApp.kt` (manifest references it), missing `pref_readers.xml`, missing `ColorFilterConfigActivity` source file. App will not build until these are resolved.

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
