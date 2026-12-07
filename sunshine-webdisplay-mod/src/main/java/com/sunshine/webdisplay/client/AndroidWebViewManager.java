package com.sunshine.webdisplay.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/**
 * Drives the built-in Android System WebView (no Chromium/CEF download) and
 * mirrors its contents into Minecraft dynamic textures.
 *
 * <p>All Android APIs are reached reflectively: this class compiles and runs
 * on desktop (where it simply reports "unavailable"), and inside Sunshine
 * Launcher / Pojav on Android the framework classes are visible to the game
 * classloader, so the same code creates a real WebView on the Android main
 * thread, captures it to a bitmap, and hands pixels to the render thread.
 *
 * <p>First experimental version: one shared WebView, capture throttled to
 * roughly 2 fps at 854x480. Page loading, video and audio are best-effort.
 */
public final class AndroidWebViewManager {
    private AndroidWebViewManager() {
    }

    private static final int WIDTH = 854;
    private static final int HEIGHT = 480;
    private static final long CAPTURE_INTERVAL_MS = 500;

    private static boolean checked;
    private static boolean available;

    private static Object webView;
    private static Object mainHandler;
    private static String loadedUrl;
    private static long lastCaptureRequestMs;
    private static volatile int[] pendingPixels;
    private static volatile String pendingUrl;

    private static final Map<String, Identifier> TEXTURE_IDS = new HashMap<>();
    private static final Map<String, NativeImage> TEXTURE_IMAGES = new HashMap<>();
    private static final Map<String, NativeImageBackedTexture> TEXTURES = new HashMap<>();

    private static boolean isAndroidAvailable() {
        if (!checked) {
            checked = true;
            try {
                Class.forName("android.webkit.WebView");
                available = true;
                System.out.println("[SunshineWebDisplay] Android WebView available");
            } catch (Throwable t) {
                available = false;
                System.out.println("[SunshineWebDisplay] Android WebView NOT available: " + t);
            }
        }
        return available;
    }

    /**
     * Called from the render thread. Returns the texture identifier for the
     * given URL (creating it on first use), or null when Android/WebView is
     * not available. Schedules throttled captures on the Android main thread
     * and uploads finished captures here on the render thread.
     */
    public static Identifier getTexture(String url) {
        if (url == null || !isAndroidAvailable()) return null;
        try {
            Identifier id = TEXTURE_IDS.get(url);
            if (id == null) {
                id = Identifier.of("sunshine_webdisplay", "web/" + Integer.toHexString(url.hashCode()));
                NativeImage image = new NativeImage(WIDTH, HEIGHT, true);
                NativeImageBackedTexture texture = new NativeImageBackedTexture(image);
                MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
                TEXTURE_IDS.put(url, id);
                TEXTURE_IMAGES.put(url, image);
                TEXTURES.put(url, texture);
            }
            applyPendingPixels(url);
            maybeScheduleCapture(url);
            return id;
        } catch (Throwable t) {
            System.out.println("[SunshineWebDisplay] getTexture failed: " + t);
            return null;
        }
    }

    private static void applyPendingPixels(String url) {
        int[] pixels = pendingPixels;
        if (pixels == null || !url.equals(pendingUrl)) return;
        pendingPixels = null;
        NativeImage image = TEXTURE_IMAGES.get(url);
        NativeImageBackedTexture texture = TEXTURES.get(url);
        if (image == null || texture == null) return;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int argb = pixels[y * WIDTH + x];
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                image.setColor(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        texture.upload();
    }

    private static void maybeScheduleCapture(String url) throws Exception {
        long now = System.currentTimeMillis();
        if (now - lastCaptureRequestMs < CAPTURE_INTERVAL_MS) return;
        lastCaptureRequestMs = now;
        Object handler = mainHandler();
        Runnable captureTask = (Runnable) Proxy.newProxyInstance(
                AndroidWebViewManager.class.getClassLoader(),
                new Class<?>[]{Runnable.class},
                (InvocationHandler) (proxy, method, args) -> {
                    if ("run".equals(method.getName())) captureOnMainThread(url);
                    return null;
                });
        handler.getClass().getMethod("postDelayed", Runnable.class, long.class)
                .invoke(handler, captureTask, 0L);
    }

    private static Object mainHandler() throws Exception {
        if (mainHandler == null) {
            Class<?> looperClass = Class.forName("android.os.Looper");
            Object mainLooper = looperClass.getMethod("getMainLooper").invoke(null);
            Class<?> handlerClass = Class.forName("android.os.Handler");
            mainHandler = handlerClass.getConstructor(looperClass).newInstance(mainLooper);
        }
        return mainHandler;
    }

    /** Runs on the Android main thread: (re)load if needed, layout, draw, read pixels. */
    private static void captureOnMainThread(String url) {
        try {
            ensureWebView();
            if (webView == null) return;
            if (!url.equals(loadedUrl)) {
                invoke(webView, "onResume", new Class<?>[0]);
                invoke(webView, "resumeTimers", new Class<?>[0]);
                invoke(webView, "loadUrl", new Class<?>[]{String.class}, url);
                loadedUrl = url;
                System.out.println("[SunshineWebDisplay] Loading " + url);
                // Give the page a moment to start rendering; the next
                // scheduled capture will pick up the loaded content.
                return;
            }
            Class<?> viewClass = Class.forName("android.view.View");
            Class<?> specClass = Class.forName("android.view.View$MeasureSpec");
            Method makeSpec = specClass.getMethod("makeMeasureSpec", int.class, int.class);
            int atMost = 0x40000000;
            Object specW = makeSpec.invoke(null, WIDTH, atMost);
            Object specH = makeSpec.invoke(null, HEIGHT, atMost);
            viewClass.getMethod("measure", int.class, int.class).invoke(webView, specW, specH);
            viewClass.getMethod("layout", int.class, int.class, int.class, int.class)
                    .invoke(webView, 0, 0, WIDTH, HEIGHT);

            Class<?> bitmapClass = Class.forName("android.graphics.Bitmap");
            Class<?> configClass = Class.forName("android.graphics.Bitmap$Config");
            Object config = configClass.getField("ARGB_8888").get(null);
            Object bitmap = bitmapClass.getMethod("createBitmap", int.class, int.class, configClass)
                    .invoke(null, WIDTH, HEIGHT, config);
            Class<?> canvasClass = Class.forName("android.graphics.Canvas");
            Object canvas = canvasClass.getConstructor(bitmapClass).newInstance(bitmap);
            viewClass.getMethod("draw", canvasClass).invoke(webView, canvas);

            int[] pixels = new int[WIDTH * HEIGHT];
            bitmapClass.getMethod("getPixels", int[].class, int.class, int.class, int.class, int.class, int.class)
                    .invoke(bitmap, pixels, WIDTH, 0, 0, WIDTH, HEIGHT);
            pendingPixels = pixels;
            pendingUrl = url;
            if (!captureLogged) {
                captureLogged = true;
                System.out.println("[SunshineWebDisplay] Captured first frame " + WIDTH + "x" + HEIGHT);
            }
        } catch (Throwable t) {
            if (!captureLogged) {
                captureLogged = true;
                System.out.println("[SunshineWebDisplay] Capture failed: " + t);
                t.printStackTrace();
            }
        }
    }

    private static boolean captureLogged;

    private static void ensureWebView() throws Exception {
        if (webView != null) return;
        Class<?> contextClass = Class.forName("android.content.Context");
        Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
        Object application = activityThreadClass.getMethod("currentApplication").invoke(null);
        System.out.println("[SunshineWebDisplay] Application context: " + application);
        Class<?> webViewClass = Class.forName("android.webkit.WebView");
        webView = webViewClass.getConstructor(contextClass).newInstance(application);
        // Software layer: off-screen WebViews often capture as black with
        // hardware acceleration enabled.
        try {
            invoke(webView, "setLayerType", new Class<?>[]{int.class, Class.forName("android.graphics.Paint")}, 2, null);
        } catch (Throwable ignored) {
        }
        invoke(webView, "onResume", new Class<?>[0]);
        invoke(webView, "resumeTimers", new Class<?>[0]);
        System.out.println("[SunshineWebDisplay] WebView created");

        Object settings = invoke(webView, "getSettings", new Class<?>[0]);
        if (settings != null) {
            invoke(settings, "setJavaScriptEnabled", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setDomStorageEnabled", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setLoadsImagesAutomatically", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setMediaPlaybackRequiresUserGesture", new Class<?>[]{boolean.class}, false);
        }
        loadedUrl = null;
    }

    private static Object invoke(Object target, String method, Class<?>[] paramTypes, Object... args) throws Exception {
        Method m = target.getClass().getMethod(method, paramTypes);
        return m.invoke(target, args);
    }
}
