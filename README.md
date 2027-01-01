<div align="center">

<a href="#">
    <img src="./.github/assets/icon.png" alt="Usanami" title="Usanami" width=20%>
</a>

<br>

**Usanami is a free and open-source video player and streaming app for Android, forked from [Usagi](https://github.com/UsagiApp/Usagi)**

![Android 5.0](https://img.shields.io/badge/android-5.0+-brightgreen) ![Latest release](https://img.shields.io/github/v/release/UsagiApp/Usanami?include_prereleases&color=1976d2) ![License](https://img.shields.io/badge/license-GPL--3.0-blue)

### Download

<a href="https://github.com/UsagiApp/Usanami/releases">
    <img src="./.github/assets/badge_github.png" height="70" alt="Get Usanami on GitHub">
</a>

Download the latest APK from [GitHub Releases](https://github.com/UsagiApp/Usanami/releases). Pre-release builds such as `1.0.0-alpha-1` are intended for early testing.

</div>

### About

Usanami is a fork of [Usagi](https://github.com/UsagiApp/Usagi) reimagined as a full video player and streaming application. It keeps the flexible media library and plugin architecture of its parent project while replacing the manga reader with an ExoPlayer-based video experience.

It uses [Unm-Tsuki](https://github.com/UsagiApp/Unm-Tsuki) for media models, parsers and networking, [Unm-TsukiMix](https://github.com/UsagiApp/Unm-TsukiMix) to run external Aniyomi / Tachiyomi extensions, and native Tsuki plugins for video sources. No content is bundled with the app; users add sources through plugins and extensions.

### Features

#### Video playback

* ExoPlayer (AndroidX Media3) playback with double-tap seek, brightness and volume swipe gestures, playback speed control, resize modes, fullscreen toggle and screen lock
* Picture-in-picture mode with audio-only playback and media controls, plus persistent MediaSession controls and background audio playback
* Quality selector, video server selector, subtitle track selection with font size / color settings and a playlist sheet with episode ranges
* Autoplay next episode, episode progress saving, rewatch dialog, rotate chip and smart back navigation
* DU player support through a decrypted HLS proxy and WebView captcha handling with playback retry

#### Library and discovery

* Search media by name, genres and source filters
* Favorites organized by user-defined categories, reading history, bookmarks and incognito mode
* Updates feed and notifications for new episodes
* Tracking service integration: Shikimori, AniList, MyAnimeList and Kitsu
* Backup and restore, plus app data sync between devices
* Password and fingerprint protection for the app

#### Downloads and offline use

* Download episodes with pause / resume, HTTP Range resume, ETA tracking and progress notifications
* Two-tier storage using ExoPlayer's cache and persisted downloads for offline playback

#### Sources and plugins

* Support for Aniyomi-compatible video extensions through Unm-TsukiMix
* Support for native Tsuki plugins through Unm-Tsuki
* Source catalog with search, installation and settings management

#### Interface

* Material You UI optimized for phones, tablets and Android TV, with Android 5.0+ support
* Modern and classic details screens, customizable themes and start screen options
* English and Vietnamese UI with additional translations inherited from Usagi

### Project repositories

| Repository | Description |
|---|---|
| [Usanami](https://github.com/UsagiApp/Usanami) | Main Android application |
| [Unm-Tsuki](https://github.com/UsagiApp/Unm-Tsuki) | Core library: Media / Episode / VideoSource models, parsers, networking and config |
| [Unm-TsukiMix](https://github.com/UsagiApp/Unm-TsukiMix) | Compatibility layer for loading and running Aniyomi / Tachiyomi extension JARs |
| [usanami-plugins](https://github.com/sang765/usanami-plugins) | Native Tsuki video source plugins |

### Building

Usanami requires JDK 17 and the Android SDK with compile SDK 37. From the `Usanami` directory, run:

```bash
./gradlew assembleDebug
```

The build uses Gradle composite builds to pick up sibling `Unm-Tsuki` and `Unm-TsukiMix` checkouts when present, and otherwise falls back to the published artifacts.

### License

[![GNU GPLv3 Image](https://www.gnu.org/graphics/gplv3-127x51.png)](http://www.gnu.org/licenses/gpl-3.0.en.html)

<div align="left">

All programs from the Usanami project are free, open-source programs under the GPL license. You may copy, distribute, and modify the software as long as you keep track of changes/dates in the source files. Any modifications to the software, including code licensed under the GPL (via a compiler), must also be provided under the GPL license.

</div>

### Disclaimer

<div align="left">

The developer(s) of this application do not have any affiliation with the content providers available. Any content is provided by external libraries, plugins or extensions added / imported by users; Usanami itself does not include any built-in content.

Usanami is a fork of Usagi and is not affiliated with the Usagi project or its maintainers.

</div>
