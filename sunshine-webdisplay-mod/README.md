# Sunshine WebDisplay mod

A Fabric 1.21.1 mod that shows web pages on an in-game display block using the
**built-in Android System WebView** instead of a bundled Chromium/CEF browser
(the way MCEF-based WebDisplay mods work on desktop). Inside Sunshine Launcher
the game runs in the Android app process, so the mod can drive a real Android
`WebView`: it loads the page on the Android main thread, captures it to a
bitmap about twice a second, and uploads it as a Minecraft dynamic texture
rendered on the block's south face. No Chromium download, no extra runtime.

## Status

Experimental first version. Known limitations:

- Only in Sunshine Launcher on Android (on desktop the mod loads but shows
  only the dark block — there is no `android.webkit.WebView` there).
- URLs are chosen by right-clicking the block (cycles preset pages). There is
  no in-game URL entry GUI yet, and the URL is not saved to NBT yet.
- Capture is 854x480 at roughly 2 fps; video plays best-effort. Audio from
  the WebView is not routed into the game.
- Texture orientation may need flipping depending on device/GL path — adjust
  the UVs in `WebDisplayBlockEntityRenderer` if the image appears inverted.

## Build

Requires JDK 21. From this directory:

```bash
gradle build
# or, once a wrapper is generated:
./gradlew build
```

The jar lands in `build/libs/sunshine-webdisplay-1.0.0.jar`. You can also use
the manually-triggered **Build Sunshine WebDisplay Mod** GitHub Actions
workflow in the parent repository, which builds it on a GitHub runner and
offers the jar as a workflow artifact.

## Use

Minecraft 1.21.1 + Fabric Loader, in Sunshine Launcher:

1. Put the jar into the instance's `mods/` folder.
2. Craft/find the **Sunshine WebDisplay** block and place it.
3. Right-click it to cycle the shown page: example.com → minecraft.net → google.com.
