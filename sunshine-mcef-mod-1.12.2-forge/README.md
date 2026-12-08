# Sunshine MCEF for Minecraft 1.12.2 Forge

Drop-in replacement for Montoyo's **MCEF** mod (modid `mcef`, API 1.11)
for Minecraft **1.12.2 Forge**, so the original
[WebDisplays](https://www.curseforge.com/minecraft/mc-mods/webdisplays)
mod renders in-world screens through the **Android System WebView**
inside Sunshine Launcher instead of a downloaded Chromium/CEF runtime.

It implements the exact `net.montoyo.mcef.api.*` surface WebDisplays
calls (`MCEFApi.getAPI()`, `API`, `IBrowser`, display/JS-query handlers,
schemes) on top of the same loopback bridge protocol as the 1.21.1
Sunshine MCEF stub and WebDroid: this mod listens on
`127.0.0.1:17864`, the launcher host connects (`WDBRIDGE/1` handshake)
and streams BGRA frames back.

## Install

1. Update Sunshine Launcher to a release with the WebView host bridge
   (#43 or newer; #44+ recommended).
2. In your 1.12.2 Forge instance's `mods/` folder install:
   - **WebDisplays** (original 1.12.2 Forge build, e.g. `1.1` for
     `1.12.2-14.23.5`), and
   - **`sunshine-mcef-1.12.2-*.jar`** (this mod).
3. Do **not** install the real MCEF mod, a WebDroid `mcef` jar, or the
   1.21.1 Sunshine MCEF jar in the same instance — they share the
   `mcef` modid/API and would conflict. Exactly one `mcef` provider.

No launcher-side setup is needed. Place a screen in-game, set its URL
in the screen configurator GUI (YouTube etc.), and it renders through
the host WebView. New/blank screens preset to YouTube.

## What works / known limits (v1)

Works: browser create/resize/close, navigation (`loadURL`, in-page link
clicks inside the WebView), `runJS`, mouse move/button/wheel, keyboard
(LWJGL → VK mapping + typed chars), GL texture upload for both block
screens (`getTextureID`) and the MinePad (`draw`), back/forward via
`history.*`, `mod://` pages (WebDisplays home/blacklisted pages are
served from the mod classpath with relative assets inlined), and
`wd://` miniserv files (fetched through WebDisplays' own scheme
handler on a background thread).

Not yet: the CEF `window.mcefQuery` JS bridge (WebDisplays
redstone/upgrade/OC/CC page queries) and host→mod title/tooltip/address
events. The host protocol would need a JS-interface/query channel for
those; normal web pages and video are unaffected. `openExampleBrowser`
(F1 wiki help) loads the page into a background browser (no in-game
GUI in this backend). Page-source (`visitSource`) returns empty.

Diagnostics: every bridge hop logs `[SunshineMCEF]` lines to the game
log (`latestlog.txt`); the host additionally writes
`games/Amethyst/webdroid_host.log`. The last `[SunshineMCEF]` line
present localizes a failure (server listen → host connect → navigate →
first capture → frame received → GL upload).

## Build

```sh
bash build.sh        # needs a JDK with javac --release 8 support (8/11/17/21)
# -> build/libs/sunshine-mcef-1.12.2-1.0.0.jar
```

The build compiles only against Forge universal + LWJGL2 jars
(downloaded automatically) with **no `net.minecraft` references**, so
no SRG reobfuscation (ForgeGradle) step is required at runtime.
Compiled class files target Java 8, matching the 1.12.2 runtime.
CI: the manual `Build Sunshine WebDisplay Mod` workflow has a
`build-mcef-1122` job producing this jar as an artifact.
