<div align="center">

<a href="#">
    <img src="./.github/assets/icon.png" alt="Usanami" title="Usanami" width=20%>
</a>

<br>

**Usanami is a free and open-source video player and streaming app for Android, forked from [Usagi](https://github.com/UsagiApp/Usagi)**

![Android 5.0](https://img.shields.io/badge/android-5.0+-brightgreen)

### TODO

- [ ] **Update App Name and Icon** — currently inherits Usagi branding throughout the app
- [ ] **Implement Video Player** — replace reader with ExoPlayer/Media3 (in progress)
- [ ] **Adapt Download Manager** — strip manga-specific download logic, implement video caching
- [ ] **Replace Manga Terminology** — chapters → episodes, manga → media, reader → player
- [ ] **Update Settings Screens** — remove reader-specific options, add video playback settings
- [ ] **Plugin/Extension Integration** — wire up Aniyomi-compatible video source extensions
- [ ] **Clean Up Stubs** — remove reader activity stubs, unused reader dependencies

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
