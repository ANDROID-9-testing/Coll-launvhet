package net.kdt.pojavlaunch.webview;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.net.Uri;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Host-side bridge that lets in-game mods drive a real Android System
 * WebView instead of a Chromium/CEF browser (MCEF).
 *
 * <p>Sunshine Launcher runs the game JVM in this app's process, so the
 * companion stub mod ({@code com.cinemamod.mcef} API-compatible jar in
 * {@code sunshine-mcef-mod}) reaches this class reflectively, forwards
 * load/mouse/keyboard events to off-screen WebViews owned here on the
 * Android main thread, and reads back captured ARGB pixels to upload
 * into its GL texture. No CEF runtime is ever downloaded.
 *
 * <p>First experimental version: one WebView per browser, capture at
 * roughly 5 fps, touch-based mouse emulation, subset key mapping.
 */
public final class WebDisplayBridge {
    private static final String TAG = "WebDisplayBridge";
    private static final long CAPTURE_INTERVAL_MS = 41;
    // Fixed WebView viewport so pages render consistently; the in-game
    // screen block scales the captured frame to its own size.
    private static final int VIEWPORT_W = 960;
    private static final int VIEWPORT_H = 540;

    /**
     * Mirrors every &lt;video&gt; element into a fixed-position 2D canvas
     * overlay via drawImage(). The video's own composited overlay
     * surface is invisible to our behind-the-game capture (screen
     * shows only page-drawn content such as YouTube's ambient-mode
     * glow), but a canvas element is ordinary page content and is
     * captured normally. Injected before each capture; the drawn
     * frame appears in the following capture.
     */
    private static final String MIRROR_VIDEO_SCRIPT =
            "(function(){var vs=document.querySelectorAll('video');"
            + "var ex=document.querySelectorAll('[data-sunshine-mirror]');"
            + "for(var j=ex.length-1;j>=vs.length;j--){ex[j].remove();}"
            + "var dbg={n:vs.length};"
            + "for(var i=0;i<vs.length;i++){var v=vs[i];"
            + "if(i===0&&v){dbg.rs=v.readyState;dbg.vw=v.videoWidth;dbg.vh=v.videoHeight;dbg.p=v.paused;}"
            + "if(!v||v.readyState<2||!v.videoWidth||!v.videoHeight){dbg['s'+i]='notready';continue;}"
            + "var wasHidden=v.style.display==='none';if(wasHidden){v.style.display='';}"
            + "var r=v.getBoundingClientRect();"
            + "if(i===0){dbg.rw=Math.round(r.width);dbg.rh=Math.round(r.height);}"
            + "if(r.width<10||r.height<10){v.style.display='none';dbg['s'+i]='small';continue;}"
            + "var c=ex[i];if(!c){c=document.createElement('canvas');c.setAttribute('data-sunshine-mirror','1');"
            + "c.style.cssText='position:fixed;pointer-events:none;background:black;z-index:2;';"
            + "document.documentElement.appendChild(c);}"
            + "var dpr=window.devicePixelRatio||1;var bw=Math.max(2,Math.round(r.width*dpr)),bh=Math.max(2,Math.round(r.height*dpr));"
            + "if(c.width!==bw||c.height!==bh){c.width=bw;c.height=bh;}"
            + "c.style.left=r.left+'px';c.style.top=r.top+'px';c.style.width=r.width+'px';c.style.height=r.height+'px';"
            + "try{var x=c.getContext('2d');x.clearRect(0,0,bw,bh);"
            + "v.style.display='none';"
            + "var sc=Math.min(bw/v.videoWidth,bh/v.videoHeight);var dw=v.videoWidth*sc,dh=v.videoHeight*sc;"
            + "x.drawImage(v,(bw-dw)/2,(bh-dh)/2,dw,dh);dbg['s'+i]='ok';"
            + "try{var d=x.getImageData(Math.max(0,(bw/2|0)-4),Math.max(0,(bh/2|0)-4),8,8).data;"
            + "var sm=[0,0,0,0];for(var k=0;k<d.length;k++)sm[k%4]+=d[k];"
            + "dbg.px=sm.map(function(vv){return (vv/(d.length/4))|0;});}"
            + "catch(pe){dbg.pxErr=''+pe;}}"
            + "catch(e){dbg['s'+i]='err:'+(e&&e.name?e.name:'?');}}"
            + "return JSON.stringify(dbg);})();";

    private static Context sContext;
    private static Activity sResumedActivity;
    private static Handler sHandler;
    private static final Map<Integer, BrowserHandle> sBrowsers = new HashMap<>();
    private static int sNextId = 1;
    private static boolean sCaptureScheduled = false;

    private static class BrowserHandle {
        WebView webView;
        int width;
        int height;
        Bitmap bitmap;
        Canvas canvas;
        volatile int[] pixels;
        volatile long frameVersion;
        long downTime;
        ByteBuffer hardwareBuffer;
        int hardwareBlackStreak;
        int hardwareCooldown;
        int mirrorLogCountdown;
    }

    private WebDisplayBridge() {
    }

    public static synchronized void init(Context context) {
        if (sContext == null) {
            sContext = context.getApplicationContext();
            sHandler = new Handler(Looper.getMainLooper());
            // Track the resumed activity so WebViews can be attached to a
            // real window (required for video frames to be composited;
            // purely off-screen WebViews capture black for <video>).
            ((Application) sContext).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity activity) {
                }

                @Override
                public void onActivityResumed(Activity activity) {
                    synchronized (WebDisplayBridge.class) {
                        sResumedActivity = activity;
                    }
                }

                @Override
                public void onActivityPaused(Activity activity) {
                    synchronized (WebDisplayBridge.class) {
                        if (sResumedActivity == activity) sResumedActivity = null;
                    }
                }

                @Override
                public void onActivityStopped(Activity activity) {
                }

                @Override
                public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
                }

                @Override
                public void onActivityDestroyed(Activity activity) {
                    synchronized (WebDisplayBridge.class) {
                        if (sResumedActivity == activity) sResumedActivity = null;
                    }
                }
            });
        }
    }

    public static boolean isAvailable() {
        return sContext != null;
    }

    /** Start listening for the WebDroid mod's bridge server (no-op if already started). */
    public static void startWebDroidHost() {
        WebDroidHostBridge.start();
    }

    public static int createBrowser(int width, int height) {
        if (sContext == null || width <= 0 || height <= 0) return -1;
        final int vw = VIEWPORT_W;
        final int vh = VIEWPORT_H;
        final BrowserHandle handle = new BrowserHandle();
        handle.width = vw;
        handle.height = vh;
        handle.pixels = new int[vw * vh];
        final int id;
        synchronized (WebDisplayBridge.class) {
            id = sNextId++;
            sBrowsers.put(id, handle);
        }
        final CountDownLatch latch = new CountDownLatch(1);
        sHandler.post(() -> {
            try {
                handle.webView = createWebView(vw, vh);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to create WebView", t);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (handle.webView == null) {
            synchronized (WebDisplayBridge.class) {
                sBrowsers.remove(id);
            }
            return -1;
        }
        scheduleCaptureLoop();
        return id;
    }

    public static void loadUrl(int id, String url) {
        BrowserHandle handle = getHandle(id);
        if (handle == null || url == null) return;
        final String target = wrapDirectMediaUrl(url);
        sHandler.post(() -> {
            if (handle.webView != null) {
                handle.webView.onResume();
                handle.webView.resumeTimers();
                handle.webView.loadUrl(target);
            }
        });
    }

    public static void destroyBrowser(int id) {
        final BrowserHandle handle;
        synchronized (WebDisplayBridge.class) {
            handle = sBrowsers.remove(id);
        }
        if (handle == null) return;
        sHandler.post(() -> {
            if (handle.webView != null) {
                try {
                    ViewGroup parent = (ViewGroup) handle.webView.getParent();
                    if (parent != null) parent.removeView(handle.webView);
                } catch (Throwable ignored) {
                }
                handle.webView.onPause();
                handle.webView.destroy();
                handle.webView = null;
            }
        });
    }

    public static void resizeBrowser(int id, int width, int height) {
        BrowserHandle handle = getHandle(id);
        if (handle == null || width <= 0 || height <= 0) return;
        // Keep a fixed viewport/capture size so pages render consistently;
        // the in-game block scales the captured frame to fit.
        final int vw = VIEWPORT_W;
        final int vh = VIEWPORT_H;
        handle.width = vw;
        handle.height = vh;
        handle.pixels = new int[vw * vh];
        handle.bitmap = null;
        handle.canvas = null;
        handle.hardwareBlackStreak = 0;
        handle.hardwareCooldown = 0;
        sHandler.post(() -> {
            if (handle.webView != null) {
                layoutWebView(handle.webView, vw, vh);
                handle.webView.scrollTo(0, 0);
                // The overview (fit-to-width) scale is computed at load
                // time for the initial browser size. After a resize,
                // reload so the scale is recomputed for the fixed viewport.
                if (handle.webView.getUrl() != null) {
                    handle.webView.reload();
                }
            }
        });
    }

    public static int[] getPixels(int id) {
        BrowserHandle handle = getHandle(id);
        return handle != null ? handle.pixels : null;
    }

    public static long getFrameVersion(int id) {
        BrowserHandle handle = getHandle(id);
        return handle != null ? handle.frameVersion : 0;
    }

    public static void dispatchMouseMove(int id, int x, int y) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        sHandler.post(() -> dispatchTouch(handle, MotionEvent.ACTION_MOVE, x, y, handle.downTime));
    }

    public static void dispatchMousePress(int id, int x, int y, int button) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        sHandler.post(() -> {
            handle.downTime = SystemClock.uptimeMillis();
            dispatchTouch(handle, MotionEvent.ACTION_DOWN, x, y, handle.downTime);
        });
    }

    public static void dispatchMouseRelease(int id, int x, int y, int button) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        sHandler.post(() -> dispatchTouch(handle, MotionEvent.ACTION_UP, x, y, handle.downTime));
    }

    public static void dispatchMouseWheel(int id, int x, int y, double deltaY) {
        BrowserHandle handle = getHandle(id);
        if (handle == null || Build.VERSION.SDK_INT < 23) return;
        sHandler.post(() -> {
            if (handle.webView == null) return;
            long now = SystemClock.uptimeMillis();
            MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, x, y, 0);
            event.setSource(InputDevice.SOURCE_MOUSE);
            try {
                // MotionEvent.setAxisValue is a hidden (@SystemApi) method, hence reflection.
                MotionEvent.class.getMethod("setAxisValue", int.class, float.class)
                        .invoke(event, MotionEvent.AXIS_VSCROLL, (float) deltaY);
            } catch (Exception ignored) {
            }
            handle.webView.dispatchGenericMotionEvent(event);
            event.recycle();
        });
    }

    public static void dispatchKeyPress(int id, int vkKeyCode, int scanCode, int modifiers) {
        dispatchKey(id, vkKeyCode, KeyEvent.ACTION_DOWN);
    }

    public static void dispatchKeyRelease(int id, int vkKeyCode, int scanCode, int modifiers) {
        dispatchKey(id, vkKeyCode, KeyEvent.ACTION_UP);
    }

    public static void executeJavaScript(int id, String script) {
        BrowserHandle handle = getHandle(id);
        if (handle == null || script == null) return;
        sHandler.post(() -> {
            if (handle.webView != null) handle.webView.evaluateJavascript(script, null);
        });
    }

    public static void setFocused(int id, boolean focused) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        sHandler.post(() -> {
            if (handle.webView == null) return;
            if (focused) {
                handle.webView.requestFocus();
            } else {
                handle.webView.clearFocus();
            }
        });
    }

    public static void dispatchKeyTyped(int id, char character) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        sHandler.post(() -> {
            if (handle.webView == null) return;
            long now = SystemClock.uptimeMillis();
            KeyEvent event = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0, character);
            handle.webView.dispatchKeyEvent(event);
        });
    }

    private static void dispatchKey(int id, int vkKeyCode, int action) {
        BrowserHandle handle = getHandle(id);
        if (handle == null) return;
        int androidKeyCode = vkToAndroidKeyCode(vkKeyCode);
        sHandler.post(() -> {
            if (handle.webView == null) return;
            long now = SystemClock.uptimeMillis();
            KeyEvent event = new KeyEvent(now, now, action, androidKeyCode, 0, 0,
                    -1, 0, 0, InputDevice.SOURCE_KEYBOARD);
            handle.webView.dispatchKeyEvent(event);
        });
    }

    /** Best-effort subset mapping from Windows VK codes (what MCEF sends) to Android key codes. */
    private static int vkToAndroidKeyCode(int vk) {
        if (vk >= 'A' && vk <= 'Z') return vk - 36; // KEYCODE_A = 29
        if (vk >= '0' && vk <= '9') return vk - 41; // KEYCODE_0 = 7
        switch (vk) {
            case 8: return KeyEvent.KEYCODE_DEL;
            case 9: return KeyEvent.KEYCODE_TAB;
            case 13: return KeyEvent.KEYCODE_ENTER;
            case 27: return KeyEvent.KEYCODE_ESCAPE;
            case 32: return KeyEvent.KEYCODE_SPACE;
            case 37: return KeyEvent.KEYCODE_DPAD_LEFT;
            case 38: return KeyEvent.KEYCODE_DPAD_UP;
            case 39: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case 40: return KeyEvent.KEYCODE_DPAD_DOWN;
            case 46: return KeyEvent.KEYCODE_FORWARD_DEL;
            case 36: return KeyEvent.KEYCODE_MOVE_HOME;
            case 35: return KeyEvent.KEYCODE_MOVE_END;
            case 33: return KeyEvent.KEYCODE_PAGE_UP;
            case 34: return KeyEvent.KEYCODE_PAGE_DOWN;
            default: return KeyEvent.KEYCODE_UNKNOWN;
        }
    }

    private static BrowserHandle getHandle(int id) {
        synchronized (WebDisplayBridge.class) {
            return sBrowsers.get(id);
        }
    }

    private static WebView createWebView(int width, int height) {
        Activity activity;
        synchronized (WebDisplayBridge.class) {
            activity = sResumedActivity;
        }
        WebView webView = new WebView(activity != null ? activity : sContext);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        // Desktop mode (like desktop Chrome's "Desktop site" toggle):
        // without this, sites serve their mobile layout / a narrow
        // viewport to the WebView's mobile user-agent, which looks
        // broken and portrait-cropped on landscape in-game screens.
        // A desktop UA (no "Mobile" token) plus wide viewport +
        // overview scaling makes pages lay out at desktop width and
        // scale to fit the screen, in landscape.
        settings.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/124.0.0.0 Safari/537.36");
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        // Keep navigations inside the WebView: without a client, the
        // default WebView handling hands non-http(s) schemes to the
        // system, so YouTube's app deep-links (intent://,
        // vnd.youtube://) open the YouTube app instead of playing
        // in the in-game screen.
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(view, url);
            }
        });
        // Block window.open() popups from handing off to external
        // apps (e.g. YouTube intent redirects) from in-game screens.
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture, Message resultMsg) {
                return false;
            }
        });
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        // Hardware layer: capture now tries a hardware bitmap first
        // (which includes composited <video> layers that a software
        // draw() capture misses, leaving the video black) and falls
        // back to a software draw. A forced software layer also makes
        // the whole page CPU-rasterized every frame, adding lag.
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        layoutWebView(webView, width, height);
        webView.resumeTimers();
        if (activity != null) {
            // Attach under the game content (index 0 = bottom of the decor
            // hierarchy): the window-attached WebView gets real compositor
            // frames (including <video> surfaces, which stay black when the
            // WebView is detached/off-screen).
            try {
                ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
                params.gravity = Gravity.TOP | Gravity.LEFT;
                decor.addView(webView, 0, params);
                Log.i(TAG, "Attached WebView to activity window");
            } catch (Throwable t) {
                Log.w(TAG, "Failed to attach WebView to activity window", t);
            }
        }
        return webView;
    }

    /**
     * Navigation policy for in-game screens: web schemes load in the
     * WebView; YouTube app deep-links are rewritten to their web URLs;
     * {@code intent://} links use their embedded http(s) target (or
     * {@code browser_fallback_url}); every other external scheme
     * (market:, tel:, ...) is swallowed instead of opening another
     * app over the game.
     *
     * @return true if the navigation was handled (do not load as-is)
     */
    /**
     * A raw media-file URL (.mp4/.webm/.m3u8/...) is not played as an
     * in-page &lt;video&gt; by WebView: Chromium hands it to the native
     * media viewer / a separate surface, which a visible WebView app
     * displays fine but our behind-the-game capture cannot see
     * (black screen; observed in r16 logs navigating straight to a
     * .mp4). Wrap such URLs in a minimal HTML page with an in-page
     * &lt;video autoplay controls&gt; element so playback goes through
     * the capturable page-composited path (same as YouTube).
     */
    private static boolean isDirectMediaUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(java.util.Locale.US);
        int query = lower.indexOf('?');
        if (query >= 0) {
            lower = lower.substring(0, query);
        }
        int fragment = lower.indexOf('#');
        if (fragment >= 0) {
            lower = lower.substring(0, fragment);
        }
        return lower.endsWith(".mp4") || lower.endsWith(".webm")
                || lower.endsWith(".mov") || lower.endsWith(".m4v")
                || lower.endsWith(".3gp") || lower.endsWith(".mkv")
                || lower.endsWith(".m3u8");
    }

    private static String wrapDirectMediaUrl(String url) {
        if (!isDirectMediaUrl(url)) {
            return url;
        }
        String escaped = url.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        String html = "<!DOCTYPE html><html><head>"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<style>html,body{margin:0;padding:0;height:100%;background:#000}"
                + "video{display:block;width:100%;height:100%;object-fit:contain;background:#000}</style>"
                + "</head><body>"
                + "<video controls autoplay loop playsinline src=\"" + escaped + "\"></video>"
                + "<script>var v=document.querySelector('video');"
                + "if(v){var p=v.play();if(p&&p.catch){p.catch(function(){});}}</script>"
                + "</body></html>";
        return "data:text/html;base64," + Base64.encodeToString(
                html.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Base64.NO_WRAP);
    }

    private static boolean handleNavigation(WebView view, String url) {
        if (url == null) {
            return true;
        }
        Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (Exception e) {
            return true;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        if ((scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                && isDirectMediaUrl(url)) {
            Log.i(TAG, "Wrapping direct media link in <video> page: " + url);
            view.loadUrl(wrapDirectMediaUrl(url));
            return true;
        }
        if (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")
                || scheme.equalsIgnoreCase("about")
                || scheme.equalsIgnoreCase("data")
                || scheme.equalsIgnoreCase("blob")) {
            return false;
        }
        if (scheme.equalsIgnoreCase("vnd.youtube")
                || scheme.equalsIgnoreCase("youtube")
                || scheme.toLowerCase(java.util.Locale.US).contains("youtube")) {
            String target = youtubeWebUrl(uri);
            Log.i(TAG, "Rewriting YouTube app link in WebView: " + url + " -> " + target);
            view.loadUrl(target);
            return true;
        }
        if (scheme.equalsIgnoreCase("intent")) {
            String target = intentHttpTarget(url);
            if (target != null) {
                Log.i(TAG, "Rewriting intent link in WebView: " + url + " -> " + target);
                view.loadUrl(wrapDirectMediaUrl(target));
            } else {
                Log.i(TAG, "Blocked intent link in WebView: " + url);
            }
            return true;
        }
        Log.i(TAG, "Blocked external navigation in WebView: " + url);
        return true;
    }

    private static String intentHttpTarget(String url) {
        try {
            Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            String fallback = intent.getStringExtra("browser_fallback_url");
            if (isHttpUrl(fallback)) {
                return fallback;
            }
            String data = intent.getDataString();
            if (isHttpUrl(data)) {
                return data;
            }
            Uri dataUri = intent.getData();
            if (dataUri != null && dataUri.getScheme() != null
                    && dataUri.getScheme().toLowerCase(java.util.Locale.US).contains("youtube")) {
                return youtubeWebUrl(dataUri);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private static String youtubeWebUrl(Uri uri) {
        String videoId = uri.getQueryParameter("v");
        if (videoId == null || videoId.isEmpty()) {
            videoId = uri.getQueryParameter("video_id");
        }
        if (videoId != null && !videoId.isEmpty()) {
            return "https://www.youtube.com/watch?v=" + videoId;
        }
        String host = uri.getHost();
        String path = uri.getPath();
        if (host != null && (host.equalsIgnoreCase("youtu.be")
                || host.equalsIgnoreCase("www.youtube.com")
                || host.equalsIgnoreCase("m.youtube.com")
                || host.equalsIgnoreCase("youtube.com"))) {
            if (host.equalsIgnoreCase("youtu.be") && path != null && path.length() > 1) {
                return "https://www.youtube.com/watch?v=" + path.substring(1);
            }
            StringBuilder sb = new StringBuilder("https://www.youtube.com");
            sb.append(path == null || path.isEmpty() ? "/" : path);
            String query = uri.getQuery();
            if (query != null && !query.isEmpty()) {
                sb.append('?').append(query);
            }
            return sb.toString();
        }
        // vnd.youtube://<videoId> style: the id is in the host part.
        if (host != null && host.length() > 3
                && (path == null || path.isEmpty() || path.equals("/"))) {
            return "https://www.youtube.com/watch?v=" + host;
        }
        if (path != null && path.startsWith("/watch")) {
            String query = uri.getQuery();
            return "https://www.youtube.com/watch" + (query != null ? "?" + query : "");
        }
        return "https://www.youtube.com";
    }

    private static void layoutWebView(WebView webView, int width, int height) {
        // Use a fixed viewport size so the page renders consistently
        // (the mod scales the captured frame to the in-game screen block).
        int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        webView.measure(widthSpec, heightSpec);
        webView.layout(0, 0, width, height);
    }

    private static void dispatchTouch(BrowserHandle handle, int action, int x, int y, long downTime) {
        if (handle.webView == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(downTime != 0 ? downTime : now, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        handle.webView.dispatchTouchEvent(event);
        event.recycle();
    }

    private static void scheduleCaptureLoop() {
        synchronized (WebDisplayBridge.class) {
            if (sCaptureScheduled) return;
            sCaptureScheduled = true;
        }
        sHandler.postDelayed(WebDisplayBridge::captureAllOnMainThread, CAPTURE_INTERVAL_MS);
    }

    /**
     * Captures one frame: software draw first (it replays the page
     * display list including the mirror canvas drawn from the
     * &lt;video&gt; element), falling back to a hardware bitmap when
     * the software frame is mostly black (the hardware readback can
     * include composited video layers on some devices). The
     * hardware fallback backs off for a while after failing so it
     * does not double capture cost every frame.
     */
    private static int[] capturePixels(BrowserHandle handle) {
        int w = handle.width;
        int h = handle.height;
        if (w <= 0 || h <= 0) {
            return null;
        }
        if (Build.VERSION.SDK_INT >= 26 && handle.hardwareCooldown <= 0) {
            int[] hardware = captureHardware(handle, w, h);
            if (hardware != null && !isMostlyBlack(hardware)) {
                return hardware;
            }
            handle.hardwareCooldown = 20;
        } else if (handle.hardwareCooldown > 0) {
            handle.hardwareCooldown--;
        }
        int[] software = captureSoftware(handle, w, h);
        if (software != null && !isMostlyBlack(software)) {
            return software;
        }
        return software;
    }

    private static int[] captureHardware(BrowserHandle handle, int w, int h) {
        Bitmap hardwareBitmap = null;
        try {
            // View.createHardwareBitmap() (API 26) invoked reflectively
            // so this compiles against the project's compile SDK.
            java.lang.reflect.Method createHardwareBitmap =
                    View.class.getMethod("createHardwareBitmap");
            hardwareBitmap = (Bitmap) createHardwareBitmap.invoke(handle.webView);
            if (hardwareBitmap == null || hardwareBitmap.getWidth() != w
                    || hardwareBitmap.getHeight() != h) {
                return null;
            }
            int needed = w * h * 4;
            ByteBuffer buffer = handle.hardwareBuffer;
            if (buffer == null || buffer.capacity() < needed) {
                buffer = ByteBuffer.allocateDirect(needed);
                handle.hardwareBuffer = buffer;
            }
            buffer.clear();
            hardwareBitmap.copyPixelsToBuffer(buffer);
            buffer.rewind();
            buffer.order(ByteOrder.nativeOrder());
            int[] pixels = new int[w * h];
            // Bulk readback (one native copy) + in-place R/B swap loop
            // over ints. Per-byte ByteBuffer.get() here measured
            // ~140ms/frame at 1024x672 on a low-end Adreno — the main
            // cause of capture stalls / choppy pacing despite a high
            // game FPS counter.
            buffer.asIntBuffer().get(pixels);
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                pixels[i] = (p & 0xFF000000)
                        | ((p & 0x000000FF) << 16)
                        | (p & 0x0000FF00)
                        | ((p >> 16) & 0x000000FF);
            }
            return pixels;
        } catch (Throwable t) {
            Log.w(TAG, "Hardware bitmap capture unavailable; using software draw", t);
            return null;
        } finally {
            if (hardwareBitmap != null) {
                try {
                    hardwareBitmap.recycle();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static int[] captureSoftware(BrowserHandle handle, int w, int h) {
        if (handle.bitmap == null || handle.bitmap.getWidth() != w
                || handle.bitmap.getHeight() != h) {
            handle.bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            handle.canvas = new Canvas(handle.bitmap);
        }
        handle.webView.draw(handle.canvas);
        int[] pixels = new int[w * h];
        handle.bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        return pixels;
    }

    private static boolean isMostlyBlack(int[] pixels) {
        if (pixels == null || pixels.length == 0) {
            return true;
        }
        int step = Math.max(1, pixels.length / 4096);
        int sampled = 0;
        int black = 0;
        for (int i = 0; i < pixels.length; i += step, sampled++) {
            int p = pixels[i];
            if ((p >>> 24) != 0 && (p & 0xFFFFFF) == 0) {
                black++;
            }
        }
        return sampled > 0 && black == sampled;
    }

    private static void captureAllOnMainThread() {
        List<BrowserHandle> handles;
        synchronized (WebDisplayBridge.class) {
            handles = new ArrayList<>(sBrowsers.values());
        }
        for (BrowserHandle handle : handles) {
            try {
                if (handle.webView == null) continue;
                try {
                    final BrowserHandle handleRef = handle;
                    handle.webView.evaluateJavascript(MIRROR_VIDEO_SCRIPT,
                            new ValueCallback<String>() {
                                @Override
                                public void onReceiveValue(String result) {
                                    if (handleRef.mirrorLogCountdown-- <= 0) {
                                        WebDroidHostBridge.hostLog("MirrorJS: " + result);
                                        handleRef.mirrorLogCountdown = 200;
                                    }
                                }
                            });
                } catch (Throwable ignored) {
                }
                int[] pixels = capturePixels(handle);
                if (pixels == null) continue;
                handle.pixels = pixels;
                if (handle.frameVersion == 0) {
                    int opaqueBlack = 0, transparent = 0, sampled = 0;
                    for (int i = 0; i < pixels.length && sampled < 4096; i += 997, sampled++) {
                        int p = pixels[i];
                        if ((p >>> 24) == 0) transparent++;
                        else if ((p & 0xFFFFFF) == 0) opaqueBlack++;
                    }
                    String classification = sampled == 0 ? "no samples"
                            : String.format(java.util.Locale.US, "opaqueBlack=%.0f%% transparent=%.0f%%",
                                    opaqueBlack * 100f / sampled, transparent * 100f / sampled);
                    Log.i(TAG, "Captured first WebView frame " + handle.width + "x" + handle.height + " (" + classification + ")");
                    WebDroidHostBridge.hostLog("First WebView capture " + handle.width + "x" + handle.height + ": " + classification);
                }
                handle.frameVersion++;
            } catch (Throwable t) {
                Log.w(TAG, "WebView capture failed", t);
            }
        }
        synchronized (WebDisplayBridge.class) {
            if (!sBrowsers.isEmpty()) {
                sHandler.postDelayed(WebDisplayBridge::captureAllOnMainThread, CAPTURE_INTERVAL_MS);
            } else {
                sCaptureScheduled = false;
            }
        }
    }
}
