package com.cinemamod.mcef.browser;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Self-contained Android WebView backend for the Sunshine MCEF stub.
 *
 * <p>Earlier versions of this stub delegated reflectively to a host bridge
 * class in the Sunshine Launcher APK ({@code net.kdt.pojavlaunch.webview}).
 * That cannot work: the game runs on its own classloader (Fabric Knot on
 * top of the in-process JVM's application classloader) whose classpath is
 * the game jars + mods — the host app's dex classes are not visible, so
 * {@code Class.forName} for the bridge always failed silently and every
 * browser stayed black.
 *
 * <p>This version talks to {@code android.webkit.WebView} directly via
 * reflection (framework classes ARE visible to game code in Sunshine
 * Launcher, which is how the standalone Sunshine WebDisplay mod works).
 * It compiles and loads on desktop, where Android classes are absent and
 * every call simply no-ops with browser id -1.
 */
public final class BridgeClient {
    private static final String TAG = "[SunshineMCEF] ";
    private static final long CAPTURE_INTERVAL_MS = 200;

    private static boolean checked;
    private static boolean available;
    private static Object mainHandler;
    private static final Map<Integer, BrowserState> BROWSERS = new HashMap<>();
    private static int nextId = 1;
    private static boolean captureScheduled = false;

    private static class BrowserState {
        Object webView;
        int width;
        int height;
        Object bitmap;
        Object canvas;
        volatile int[] pixels;
        volatile long frameVersion;
        long downTime;
    }

    private BridgeClient() {
    }

    private static boolean isAvailable() {
        if (!checked) {
            checked = true;
            try {
                Class.forName("android.webkit.WebView");
                available = true;
            } catch (Throwable t) {
                available = false;
                System.out.println(TAG + "Android WebView unavailable (" + t + ") - browsers will stay blank (expected outside Sunshine Launcher/Android)");
            }
        }
        return available;
    }

    // ---------- reflection helpers (android.* reached reflectively) ----------

    private static Object invoke(Object target, String name, Class<?>[] paramTypes, Object... args) throws Exception {
        Method m = target.getClass().getMethod(name, paramTypes);
        return m.invoke(target, args);
    }

    private static Object invokeStatic(Class<?> cls, String name, Class<?>[] paramTypes, Object... args) throws Exception {
        Method m = cls.getMethod(name, paramTypes);
        return m.invoke(null, args);
    }

    private static Object applicationContext() throws Exception {
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        return activityThread.getMethod("currentApplication").invoke(null);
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

    private static void postToMain(Runnable task) throws Exception {
        Object handler = mainHandler();
        handler.getClass().getMethod("post", Runnable.class).invoke(handler, task);
    }

    private static void postDelayed(Runnable task, long delayMs) throws Exception {
        Object handler = mainHandler();
        handler.getClass().getMethod("postDelayed", Runnable.class, long.class).invoke(handler, task, delayMs);
    }

    private static Runnable proxyRunnable(Runnable delegate) {
        return (Runnable) Proxy.newProxyInstance(
                BridgeClient.class.getClassLoader(),
                new Class<?>[]{Runnable.class},
                (InvocationHandler) (proxy, method, args) -> {
                    if ("run".equals(method.getName())) delegate.run();
                    return null;
                });
    }

    // ---------- browser lifecycle ----------

    public static int createBrowser(int width, int height) {
        if (!isAvailable() || width <= 0 || height <= 0) return -1;
        final BrowserState state = new BrowserState();
        state.width = width;
        state.height = height;
        state.pixels = new int[width * height];
        final int id;
        synchronized (BROWSERS) {
            id = nextId++;
            BROWSERS.put(id, state);
        }
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            postToMain(proxyRunnable(() -> {
                try {
                    state.webView = createWebView(width, height);
                } catch (Throwable t) {
                    System.out.println(TAG + "Failed to create WebView: " + t);
                } finally {
                    latch.countDown();
                }
            }));
            latch.await(10, TimeUnit.SECONDS);
        } catch (Throwable t) {
            System.out.println(TAG + "createBrowser failed: " + t);
        }
        if (state.webView == null) {
            synchronized (BROWSERS) {
                BROWSERS.remove(id);
            }
            return -1;
        }
        scheduleCaptureLoop();
        return id;
    }

    private static Object createWebView(int width, int height) throws Exception {
        Class<?> webViewClass = Class.forName("android.webkit.WebView");
        Class<?> contextClass = Class.forName("android.content.Context");
        Object webView = webViewClass.getConstructor(contextClass).newInstance(applicationContext());
        Object settings = invoke(webView, "getSettings", new Class<?>[0]);
        if (settings != null) {
            invoke(settings, "setJavaScriptEnabled", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setDomStorageEnabled", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setLoadsImagesAutomatically", new Class<?>[]{boolean.class}, true);
            invoke(settings, "setMediaPlaybackRequiresUserGesture", new Class<?>[]{boolean.class}, false);
        }
        // Software layer: off-screen WebViews frequently capture as black
        // with hardware acceleration.
        invoke(webView, "setLayerType", new Class<?>[]{int.class, Class.forName("android.graphics.Paint")}, 2, null);
        try {
            invoke(webView, "setLayerType", new Class<?>[]{int.class, Class.forName("android.graphics.Paint")}, 2, null);
        } catch (Throwable ignored) {
        }
        invoke(webView, "onResume", new Class<?>[0]);
        invoke(webView, "resumeTimers", new Class<?>[0]);
        invoke(webView, "setFocusable", new Class<?>[]{boolean.class}, true);
        invoke(webView, "setFocusableInTouchMode", new Class<?>[]{boolean.class}, true);
        layoutWebView(webView, width, height);
        invoke(webView, "resumeTimers", new Class<?>[0]);
        return webView;
    }

    private static void layoutWebView(Object webView, int width, int height) throws Exception {
        Class<?> viewClass = Class.forName("android.view.View");
        Class<?> specClass = Class.forName("android.view.View$MeasureSpec");
        Method makeSpec = specClass.getMethod("makeMeasureSpec", int.class, int.class);
        int atMost = 0x40000000;
        Object specW = makeSpec.invoke(null, width, atMost);
        Object specH = makeSpec.invoke(null, height, atMost);
        viewClass.getMethod("measure", int.class, int.class).invoke(webView, specW, specH);
        viewClass.getMethod("layout", int.class, int.class, int.class, int.class).invoke(webView, 0, 0, width, height);
    }

    public static void loadUrl(int id, String url) {
        BrowserState state = getState(id);
        if (state == null || url == null) return;
        try {
            postToMain(proxyRunnable(() -> {
                try {
                    if (state.webView != null) {
                        invoke(state.webView, "onResume", new Class<?>[0]);
                        invoke(state.webView, "resumeTimers", new Class<?>[0]);
                        invoke(state.webView, "loadUrl", new Class<?>[]{String.class}, url);
                    }
                } catch (Throwable t) {
                    System.out.println(TAG + "loadUrl failed: " + t);
                }
            }));
        } catch (Throwable ignored) {
        }
    }

    public static void destroyBrowser(int id) {
        BrowserState state;
        synchronized (BROWSERS) {
            state = BROWSERS.remove(id);
        }
        if (state == null) return;
        try {
            postToMain(proxyRunnable(() -> {
                try {
                    if (state.webView != null) {
                        invoke(state.webView, "onPause", new Class<?>[0]);
                        invoke(state.webView, "destroy", new Class<?>[0]);
                        state.webView = null;
                    }
                } catch (Throwable ignored) {
                }
            }));
        } catch (Throwable ignored) {
        }
    }

    public static void resizeBrowser(int id, int width, int height) {
        BrowserState state = getState(id);
        if (state == null || width <= 0 || height <= 0) return;
        state.width = width;
        state.height = height;
        state.pixels = new int[width * height];
        state.bitmap = null;
        state.canvas = null;
        try {
            postToMain(proxyRunnable(() -> {
                try {
                    if (state.webView != null) layoutWebView(state.webView, width, height);
                } catch (Throwable ignored) {
                }
            }));
        } catch (Throwable ignored) {
        }
    }

    public static int[] getPixels(int id) {
        BrowserState state = getState(id);
        return state != null ? state.pixels : null;
    }

    public static long getFrameVersion(int id) {
        BrowserState state = getState(id);
        return state != null ? state.frameVersion : 0;
    }

    private static BrowserState getState(int id) {
        synchronized (BROWSERS) {
            return BROWSERS.get(id);
        }
    }

    // ---------- events ----------

    public static void dispatchMouseMove(int id, int x, int y) {
        BrowserState state = getState(id);
        if (state == null) return;
        postEvent(state, () -> dispatchTouch(state, 2, x, y, state.downTime)); // ACTION_MOVE = 2
    }

    public static void dispatchMousePress(int id, int x, int y, int button) {
        BrowserState state = getState(id);
        if (state == null) return;
        postEvent(state, () -> {
            state.downTime = uptimeMillis();
            dispatchTouch(state, 0, x, y, state.downTime); // ACTION_DOWN = 0
        });
    }

    public static void dispatchMouseRelease(int id, int x, int y, int button) {
        BrowserState state = getState(id);
        if (state == null) return;
        postEvent(state, () -> dispatchTouch(state, 1, x, y, state.downTime)); // ACTION_UP = 1
    }

    public static void dispatchMouseWheel(int id, int x, int y, double deltaY) {
        BrowserState state = getState(id);
        if (state == null) return;
        postEvent(state, () -> {
            try {
                if (state.webView == null) return;
                long now = uptimeMillis();
                Class<?> motionClass = Class.forName("android.view.MotionEvent");
                Object event = motionClass.getMethod("obtain", long.class, long.class, int.class, float.class, float.class, int.class)
                        .invoke(null, now, now, 8, (float) x, (float) y, 0); // ACTION_SCROLL = 8
                invoke(event, "setSource", new Class<?>[]{int.class}, 2); // SOURCE_MOUSE = 2
                try {
                    motionClass.getMethod("setAxisValue", int.class, float.class)
                            .invoke(event, 26, (float) deltaY); // AXIS_VSCROLL = 26 (hidden API)
                } catch (Throwable ignored) {
                }
                invoke(state.webView, "dispatchGenericMotionEvent", new Class<?>[]{motionClass}, event);
                invoke(event, "recycle", new Class<?>[0]);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void dispatchKeyPress(int id, int vkKeyCode, int scanCode, int modifiers) {
        dispatchKey(id, vkKeyCode, 0); // ACTION_DOWN
    }

    public static void dispatchKeyRelease(int id, int vkKeyCode, int scanCode, int modifiers) {
        dispatchKey(id, vkKeyCode, 1); // ACTION_UP
    }

    private static void dispatchKey(int id, int vkKeyCode, int action) {
        BrowserState state = getState(id);
        if (state == null) return;
        int androidKeyCode = vkToAndroidKeyCode(vkKeyCode);
        postEvent(state, () -> {
            try {
                if (state.webView == null) return;
                long now = uptimeMillis();
                Class<?> keyEventClass = Class.forName("android.view.KeyEvent");
                Object event = keyEventClass.getConstructor(long.class, long.class, int.class, int.class, int.class, int.class)
                        .newInstance(now, now, action, androidKeyCode, 0, 0);
                invoke(event, "setSource", new Class<?>[]{int.class}, 0x101); // SOURCE_KEYBOARD = 257
                invoke(state.webView, "dispatchKeyEvent", new Class<?>[]{keyEventClass}, event);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void dispatchKeyTyped(int id, char character) {
        BrowserState state = getState(id);
        if (state == null) return;
        postEvent(state, () -> {
            try {
                if (state.webView == null) return;
                long now = uptimeMillis();
                Class<?> keyEventClass = Class.forName("android.view.KeyEvent");
                // ACTION_DOWN(0) with KEYCODE_UNKNOWN(0) and the unicode char
                Object event = keyEventClass.getConstructor(long.class, long.class, int.class, int.class, int.class, int.class)
                        .newInstance(now, now, 0, 0, 0, (int) character);
                invoke(state.webView, "dispatchKeyEvent", new Class<?>[]{keyEventClass}, event);
            } catch (Throwable ignored) {
            }
        });
    }

    private static void postEvent(BrowserState state, Runnable task) {
        try {
            postToMain(proxyRunnable(task));
        } catch (Throwable ignored) {
        }
    }

    private static long uptimeMillis() {
        try {
            return (Long) Class.forName("android.os.SystemClock").getMethod("uptimeMillis").invoke(null);
        } catch (Throwable ignored) {
            return System.currentTimeMillis();
        }
    }

    private static void dispatchTouch(BrowserState state, int action, int x, int y, long downTime) {
        try {
            if (state.webView == null) return;
            Class<?> motionClass = Class.forName("android.view.MotionEvent");
            long now = uptimeMillis();
            Object event = motionClass.getMethod("obtain", long.class, long.class, int.class, float.class, float.class, int.class)
                    .invoke(null, downTime != 0 ? downTime : now, now, action, (float) x, (float) y, 0);
            invoke(event, "setSource", new Class<?>[]{int.class}, 0x1002); // SOURCE_TOUCHSCREEN = 4098
            invoke(state.webView, "dispatchTouchEvent", new Class<?>[]{motionClass}, event);
            invoke(event, "recycle", new Class<?>[0]);
        } catch (Throwable ignored) {
        }
    }

    /** Best-effort subset mapping from Windows VK codes (what MCEF sends) to Android key codes. */
    private static int vkToAndroidKeyCode(int vk) {
        if (vk >= 'A' && vk <= 'Z') return vk - 36; // KEYCODE_A = 29
        if (vk >= '0' && vk <= '9') return vk - 41; // KEYCODE_0 = 7
        switch (vk) {
            case 8: return 67;   // KEYCODE_DEL (backspace)
            case 9: return 61;   // KEYCODE_TAB
            case 13: return 66;  // KEYCODE_ENTER
            case 27: return 111; // KEYCODE_ESCAPE
            case 32: return 62;  // KEYCODE_SPACE
            case 37: return 21;  // KEYCODE_DPAD_LEFT
            case 38: return 19;  // KEYCODE_DPAD_UP
            case 39: return 22;  // KEYCODE_DPAD_RIGHT
            case 40: return 20;  // KEYCODE_DPAD_DOWN
            case 46: return 112; // KEYCODE_FORWARD_DEL
            case 36: return 122; // KEYCODE_MOVE_HOME
            case 35: return 123; // KEYCODE_MOVE_END
            case 33: return 92;  // KEYCODE_PAGE_UP
            case 34: return 93;  // KEYCODE_PAGE_DOWN
            default: return 0;   // KEYCODE_UNKNOWN
        }
    }

    // ---------- capture loop (Android main thread) ----------

    private static void scheduleCaptureLoop() {
        synchronized (BROWSERS) {
            if (captureScheduled) return;
            captureScheduled = true;
        }
        try {
            postDelayed(proxyRunnable(BridgeClient::captureAllOnMainThread), CAPTURE_INTERVAL_MS);
        } catch (Throwable t) {
            System.out.println(TAG + "Failed to schedule capture loop: " + t);
            synchronized (BROWSERS) {
                captureScheduled = false;
            }
        }
    }

    private static void captureAllOnMainThread() {
        List<BrowserState> states;
        synchronized (BROWSERS) {
            states = new ArrayList<>(BROWSERS.values());
        }
        for (BrowserState state : states) {
            try {
                captureOne(state);
            } catch (Throwable t) {
                System.out.println(TAG + "Capture failed: " + t);
            }
        }
        synchronized (BROWSERS) {
            if (!BROWSERS.isEmpty()) {
                try {
                    postDelayed(proxyRunnable(BridgeClient::captureAllOnMainThread), CAPTURE_INTERVAL_MS);
                } catch (Throwable ignored) {
                    captureScheduled = false;
                }
            } else {
                captureScheduled = false;
            }
        }
    }

    private static void captureOne(BrowserState state) throws Exception {
        if (state.webView == null) return;
        Class<?> bitmapClass = Class.forName("android.graphics.Bitmap");
        if (state.bitmap == null) {
            Class<?> configClass = Class.forName("android.graphics.Bitmap$Config");
            Object config = configClass.getField("ARGB_8888").get(null);
            state.bitmap = bitmapClass.getMethod("createBitmap", int.class, int.class, configClass)
                    .invoke(null, state.width, state.height, config);
            state.canvas = Class.forName("android.graphics.Canvas")
                    .getConstructor(bitmapClass).newInstance(state.bitmap);
        }
        invoke(state.webView, "draw", new Class<?>[]{Class.forName("android.graphics.Canvas")}, state.canvas);
        int[] pixels = new int[state.width * state.height];
        bitmapClass.getMethod("getPixels", int[].class, int.class, int.class, int.class, int.class, int.class)
                .invoke(state.bitmap, pixels, state.width, 0, 0, state.width, state.height);
        state.pixels = pixels;
        if (state.frameVersion == 0) {
            System.out.println(TAG + "Captured first WebView frame " + state.width + "x" + state.height);
        }
        state.frameVersion++;
    }
}
