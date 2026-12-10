<h1 align="center">Sunshine Launcher</h1>

<img src="app_pojavlauncher/src/main/res/mipmap-xxxhdpi/ic_launcher.png" align="left" width="130" height="130" alt="Sunshine Launcher logo">

[![Android CI](https://github.com/ANDROID-9-testing/Sunshine-Launcher/actions/workflows/android.yml/badge.svg)](https://github.com/ANDROID-9-testing/Sunshine-Launcher/actions)

Sunshine Launcher is a free, open-source launcher for **Minecraft: Java Edition** on Android. It is a customized edition built on top of the PojavLauncher lineage of Android launchers (see the credits below), extended with a built-in modding workflow and Ely.by account support.

## Table of Contents

* [Features](#features)
* [Screenshots](#screenshots)
* [Getting Sunshine Launcher](#getting-sunshine-launcher)
* [Building](#building)
    * [Quick Build (Recommended)](#quick-build-recommended)
    * [Detailed Build](#detailed-build)
* [Current Status](#current-status)
* [Known Issues](#known-issues)
* [FAQ](#faq)
* [Contributing](#contributing)
* [Support](#support)
* [License](#license)
* [Credits & Dependencies](#credits--dependencies)
* [Roadmap](#roadmap)

## Features

* Run a very wide range of Java Edition versions, from the earliest classic-era builds right up to the newest snapshots, directly on your Android device.
* Create separate instances/profiles, each with its own version, game directory, controls, and Java runtime settings.
* Install and use the popular mod loaders — Forge, Fabric, Quilt, and NeoForge — and play modded instances with your mods folder.
* Sign in with an **Ely.by** account (password sign-in, with session refresh/validation and automatic `authlib-injector` setup at launch), alongside the other account types the launcher already supports.
* Browse and download mods without leaving the app: the built-in mod browser searches Modrinth and CurseForge, filtered by your instance's Minecraft version and mod loader (or any combination you pick in the filters). Required dependencies are downloaded automatically with the mod.
* Manage installed mods per instance from the profile editor — see what is installed, enable/disable jars, and delete the ones you no longer want.
* Touch controls, gamepad support, custom control layouts, multiple renderer options, and local/online account handling all carry over from the base launcher.

## Screenshots

<p align="center">
  <img src="README%20screenshot/Screenshot_2026-12-10-16-45-45-294_org.angelauramc.amethyst.debug.jpg" width="240" alt="Main launcher menu">
  <img src="README%20screenshot/Screenshot_2026-12-10-16-45-55-374_org.angelauramc.amethyst.debug.jpg" width="240" alt="Built-in mod downloader">
</p>
<p align="center">
  <img src="README%20screenshot/Screenshot_2026-12-10-16-52-57-771_org.angelauramc.amethyst.debug.jpg" width="240" alt="WebDisplay in-game (screen 1)">
  <img src="README%20screenshot/Screenshot_2026-12-10-16-49-46-443_org.angelauramc.amethyst.debug.jpg" width="240" alt="WebDisplay in-game (screen 2)">
</p>

<p align="center"><em>Main menu, built-in mod downloader, and WebDisplay in-game.</em></p>

## Getting Sunshine Launcher

You can get Sunshine Launcher in two ways:

1. **Releases:** Download the latest `sunshine-launcher-debug.apk` from this repository's [Releases](https://github.com/ANDROID-9-testing/Sunshine-Launcher/releases) page (published as prereleases by CI), or grab an older build from the [Actions](https://github.com/ANDROID-9-testing/Sunshine-Launcher/actions) artifacts.
2. **Build from Source:** Follow the [building instructions](#building) below.

## Building

### Pre-requisites

<details>

<summary>Preparing your build environment</summary>

1. ⚠️ Because of an upstream [issue](https://github.com/android/ndk/issues/1400#issuecomment-744620270) with ndk-build, do not clone the repository into any directory whose absolute path contains spaces. Doing so will result in a build failure.

2. You must have a JDK installation, [Temurin](https://adoptium.net/temurin/releases) or [OpenJDK](https://openjdk.org/install/) are recommended, and a `JAVA_HOME` system environment variable configured for compiling your builds.

</details>

### Quick Build (Recommended)

The easiest way to build Sunshine Launcher is to use the pre-built JREs provided by CI:

1. Clone the repository: `git clone --recursive https://github.com/ANDROID-9-testing/Sunshine-Launcher.git`
2. Build the launcher: `./gradlew :app_pojavlauncher:assembleDebug` (use `gradlew.bat` on Windows)

The built APK will be located in `app_pojavlauncher/build/outputs/apk/debug/`.

### Detailed Build

If you need more control over the build process, follow these steps:

1. **Java Runtime Environment (JRE):** Download the `jre8-pojav` artifact from the upstream [CI auto builds](https://github.com/AngelAuraMC/openjdk-build-multiarch/actions), unzip it, and paste the contents into `app_pojavlauncher/src/main/assets/components/jre/` (create the folder if it does not exist). This package contains pre-built JREs for all supported architectures. If you need to build the JRE yourself, follow the instructions in the [android-openjdk-build-multiarch](https://github.com/AngelAuraMC/openjdk-build-multiarch) repository.

2. **LWJGL:** The build instructions for the custom LWJGL are available over the [LWJGL repository](https://github.com/AngelAuraMC/lwjgl3).

3. **Language List:** Because languages are auto-added by Crowdin, you need to run the language list generator before building. In the project directory, run:
   * Linux/macOS:
     ```bash
     chmod +x scripts/languagelist_updater.sh
     bash scripts/languagelist_updater.sh
     ```
   * Windows:
     ```batch
     scripts\languagelist_updater.bat
     ```

4. **Build GLFW stub:** `./gradlew :jre_lwjgl3glfw:build`

5. **Build the launcher:** `./gradlew :app_pojavlauncher:assembleDebug` (replace `gradlew` with `gradlew.bat` on Windows).

## Current Status

* [x] OpenJDK 8 Mobile port: ARM32, ARM64, x86, x86_64
* [x] OpenJDK 17 Mobile port: ARM32, ARM64, x86, x86_64
* [x] OpenJDK 21 Mobile port: ARM32, ARM64, x86, x86_64
* [x] Headless mod installer
* [x] Mod installer with GUI
* [x] OpenGL in OpenJDK environment
* [x] OpenAL (works on most devices)
* [x] Support for Minecraft 1.12.2 and below
* [x] Support for Minecraft 1.13 and above
* [x] Support for Minecraft 1.17 (22w13a) and above
* [x] Game surface zooming
* [x] New input pipe rewritten to native code
* [x] Rewritten entire controls system
* [x] WebDisplay support (in-game browser/video) in recent releases
* [ ] More to come!

## WebDisplay / MCEF setup

To use WebDisplay in-game, install the Sunshine MCEF mod that matches your Minecraft version:

- [ ] Download the MCEF jar for your Minecraft version
- [ ] Put the jar in your instance `mods/` folder (or install it from the launcher)
- [ ] Launch the instance with a compatible mod loader (Forge/Fabric as required by that version)
- [ ] Open a WebDisplay screen and test a link (YouTube or a direct `.mp4`)

**Downloads (latest):**
- Minecraft **1.12.2 (Forge)**: [sunshine-mcef-1.12.2-1.0.4.jar](https://github.com/ANDROID-9-testing/Sunshine-Launcher/releases/latest/download/sunshine-mcef-1.12.2-1.0.4.jar)
- Minecraft **1.21.1**: [sunshine-mcef-1.2.2.jar](https://github.com/ANDROID-9-testing/Sunshine-Launcher/releases/latest/download/sunshine-mcef-1.2.2.jar)

> Tip: use only one MCEF provider at a time. If you use the original WebDisplays mod, don't install another MCEF provider jar alongside the Sunshine MCEF jar.

## Known Issues

See this repository's [issue tracker](https://github.com/ANDROID-9-testing/Sunshine-Launcher/issues) for known issues and their current status.

## FAQ

For frequently asked questions, check the upstream documentation linked in the credits below, or open an issue in this repository if you cannot find an answer.

## Contributing

Contributions to Sunshine Launcher are welcome — code, testing, translations, bug reports, and feature requests all help. Please open an issue first for larger changes so we can discuss the approach, then submit your work as a pull request describing what it does and how to test it.

## Support

For help with Sunshine Launcher itself, please open an issue in this repository's [issue tracker](https://github.com/ANDROID-9-testing/Sunshine-Launcher/issues) and include your device, instance version/loader, and (if relevant) your launcher log.

## License

this project based on Amethyst is licensed under [GNU LGPLv3](https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/LICENSE).

## Credits & Dependencies

* [Boardwalk](https://github.com/zhuowei/Boardwalk) (JVM Launcher): Unknown License/[Apache License 2.0](https://github.com/zhuowei/Boardwalk/blob/master/LICENSE) or GNU GPLv2.
* [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher): [GLGPL](https://github.com/PojavLauncherTeam/PojavLauncher/blob/v3_openjdk/LICENSE)
* Android Support Libraries: [Apache License 2.0](https://android.googlesource.com/platform/prebuilts/maven_repo/android/+/master/NOTICE.txt).
* [GL4ES](https://github.com/AngelAuraMC/gl4es): [MIT License](https://github.com/ptitSeb/gl4es/blob/master/LICENSE).
* [MobileGlues](https://github.com/MobileGL-Dev/MobileGlues): [LGPL-2.1 License](https://github.com/MobileGL-Dev/MobileGlues/blob/dev-es/LICENSE).
* [Krypton Wrapper](https://github.com/BZLZHH/NG-GL4ES): [MIT License](https://github.com/BZLZHH/NG-GL4ES/blob/main/LICENSE)
* [ANGLE](https://chromium.googlesource.com/angle/angle): [All Rights Reserved](app_pojavlauncher/src/main/assets/licenses/ANGLE_LICENSE).
* [OpenJDK](https://github.com/AngelAuraMC/openjdk-multiarch-jdk8u): [GNU GPLv2 License](https://openjdk.java.net/legal/gplv2+ce.html).
* [LWJGL3](https://github.com/AngelAuraMC/lwjgl3): [BSD-3 License](https://github.com/LWJGL/lwjgl3/blob/master/LICENSE.md).
* [LWJGLX](https://github.com/AngelAuraMC/lwjglx) (LWJGL2 API compatibility layer for LWJGL3): unknown license.
* [Mesa 3D Graphics Library](https://gitlab.freedesktop.org/mesa/mesa): [MIT License](https://docs.mesa3d.org/license.html).
* [bhook](https://github.com/bytedance/bhook) (Used for exit code trapping): [MIT license](https://github.com/bytedance/bhook/blob/main/LICENSE).
* [libepoxy](https://github.com/anholt/libepoxy): [MIT License](https://github.com/anholt/libepoxy/blob/master/COPYING).
* [virglrenderer](https://github.com/AngelAuraMC/virglrenderer): [MIT License](https://gitlab.freedesktop.org/virgl/virglrenderer/-/blob/master/COPYING).
* [OpenAL-Soft](https://github.com/kcat/openal-soft): [GNU GPLv2](app_pojavlauncher/src/main/assets/licenses/OPENAL-SOFT_GPL2)
  * [oboe](https://github.com/google/oboe): [Apache License 2.0](app_pojavlauncher/src/main/assets/licenses/OBOE_APACHE2).
  * [pfffft](https://bitbucket.org/jpommier/pffft/src/master/): [ARR](app_pojavlauncher/src/main/assets/licenses/PFFFT_LICENSE)
* [SDL3](https://github.com/libsdl-org/SDL): [zlib License](https://github.com/libsdl-org/SDL/blob/main/LICENSE.txt)
* [sdl2-compat](https://github.com/libsdl-org/sdl2-compat): [zlib License](https://github.com/libsdl-org/sdl2-compat/blob/main/LICENSE.txt)
* Thanks to [MCHeads](https://mc-heads.net) for providing Minecraft avatars.

## Roadmap

Areas we want to keep improving in Sunshine Launcher:

* Day-to-day stability and performance across more devices.
* The modding experience: browsing, installing, and managing mods (including dependencies) directly from the launcher.
* Exploring newer rendering technologies.

Suggestions are welcome — please open a feature request in this repository's [issue tracker](https://github.com/ANDROID-9-testing/Sunshine-Launcher/issues).
