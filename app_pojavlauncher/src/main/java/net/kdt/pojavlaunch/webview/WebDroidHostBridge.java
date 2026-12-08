package net.kdt.pojavlaunch.webview;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Host side of the WebDroid protocol (reverse-engineered from the
 * "Web Droid For WebDisplays" CurseForge mod by DNA Mobile Applications).
 *
 * <p>That mod's {@code AndroidBrowserBridge} opens a loopback TCP server on
 * port 17864 inside the game and expects a compatible launcher host:
 * <ol>
 *   <li>host connects and sends {@code writeUTF("WDBRIDGE/1")}</li>
 *   <li>mod replies {@code writeUTF("READY")}</li>
 *   <li>mod sends commands: [op][id][payload…] — 1=create(url,w,h,transparent),
 *       3=destroy, 4=navigate, 5=resize, 6=js, 7=mouse(action,x,y,button),
 *       8=key(action,vk,mods,char), 9=wheel(id,0,delta120), 10=focus,
 *       11=keyboardFocus</li>
 *   <li>host replies frames: [100][id][w][h][byteLen][BGRA pixels],
 *       max 1024x768</li>
 * </ol>
 *
 * <p>This class reconnects in a background loop whenever the game (and its
 * bridge server) is running, drives real off-screen WebViews through
 * {@link WebDisplayBridge}, and streams captured frames back. It lets the
 * unmodified WebDisplays mod render through Android System WebView
 * instead of Chromium/CEF, with no launcher-specific classes needed in
 * the game classloader.
 */
public final class WebDroidHostBridge {
    private static final String TAG = "WebDroidHostBridge";
    private static final int PORT = 17864;
    private static final int MAX_WIDTH = 1024;
    private static final int MAX_HEIGHT = 768;

    private static boolean sStarted = false;

    private static class HostBrowser {
        int bridgeId;
        int width;
        int height;
        long lastSentFrame = -1;
    }

    private WebDroidHostBridge() {
    }

    public static synchronized void start() {
        if (sStarted) return;
        sStarted = true;
        hostLog("WebDroid host bridge started, waiting for mod server on port " + PORT);
        Thread thread = new Thread(WebDroidHostBridge::connectionLoop, "WebDroidHostBridge");
        thread.setDaemon(true);
        thread.start();
    }

    /** Best-effort diagnostic log in shared storage (games/Amethyst/webdroid_host.log), visible even when app Log lines are not captured in latestlog. */
    private static void hostLog(String message) {
        try {
            java.io.File logFile = new java.io.File(net.kdt.pojavlaunch.Tools.DIR_GAME_HOME, "webdroid_host.log");
            java.io.File parent = logFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            String line = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date()) + " " + message + "\n";
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(logFile, true)) {
                out.write(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
        Log.i(TAG, message);
    }

    private static void connectionLoop() {
        while (true) {
            try {
                runSession();
            } catch (Throwable t) {
                hostLog("WebDroid session ended: " + t);
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static Socket connectToModServer() throws IOException {
        // The mod JVM and the host app may disagree on loopback family
        // (127.0.0.1 vs ::1); try both explicitly.
        String[] candidates = {"127.0.0.1", "::1"};
        IOException lastError = null;
        for (String host : candidates) {
            try {
                Socket socket = new Socket();
                socket.connect(new InetSocketAddress(InetAddress.getByName(host), PORT), 2000);
                hostLog("Connected to WebDroid bridge at " + host + ":" + PORT);
                return socket;
            } catch (IOException e) {
                lastError = e;
            }
        }
        throw lastError != null ? lastError : new IOException("Could not connect to WebDroid bridge");
    }

    private static void runSession() throws IOException {
        Socket socket = connectToModServer();
        socket.setTcpNoDelay(true);
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        Map<Integer, HostBrowser> browsers = new HashMap<>();
        Object sendLock = new Object();
        java.util.concurrent.atomic.AtomicBoolean sessionActive = new java.util.concurrent.atomic.AtomicBoolean(true);

        out.writeUTF("WDBRIDGE/1");
        out.flush();
        String greeting = in.readUTF();
        if (!"READY".equals(greeting)) {
            closeQuietly(socket);
            return;
        }
        hostLog("WebDroid host connected (READY)");
        Thread frameSender = new Thread(() -> frameLoop(browsers, out, sendLock, sessionActive), "WebDroidFrameSender");
        frameSender.setDaemon(true);
        frameSender.start();

        try {
            while (true) {
                int opcode = in.readUnsignedByte();
                switch (opcode) {
                    case 1: { // create: id, url, w, h, transparent
                        int id = in.readInt();
                        String url = in.readUTF();
                        int w = in.readInt();
                        int h = in.readInt();
                        boolean transparent = in.readBoolean();
                        onCreateBrowser(browsers, id, url, w, h);
                        break;
                    }
                    case 3: { // destroy: id
                        int id = in.readInt();
                        onDestroyBrowser(browsers, id);
                        break;
                    }
                    case 4: { // navigate: id, url
                        int id = in.readInt();
                        String url = in.readUTF();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) WebDisplayBridge.loadUrl(browser.bridgeId, url);
                        break;
                    }
                    case 5: { // resize: id, w, h
                        int id = in.readInt();
                        int w = in.readInt();
                        int h = in.readInt();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) {
                            int[] clamped = clampSize(w, h);
                            browser.width = clamped[0];
                            browser.height = clamped[1];
                            browser.lastSentFrame = -1;
                            WebDisplayBridge.resizeBrowser(browser.bridgeId, clamped[0], clamped[1]);
                        }
                        break;
                    }
                    case 6: { // js: id, script
                        int id = in.readInt();
                        String script = in.readUTF();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) WebDisplayBridge.executeJavaScript(browser.bridgeId, script);
                        break;
                    }
                    case 7: { // mouse: id, action(0 move,1 press,2 release), x, y, button
                        int id = in.readInt();
                        int action = in.readByte();
                        int x = in.readInt();
                        int y = in.readInt();
                        int button = in.readInt();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) {
                            if (action == 0) {
                                WebDisplayBridge.dispatchMouseMove(browser.bridgeId, x, y);
                            } else if (action == 1) {
                                WebDisplayBridge.dispatchMousePress(browser.bridgeId, x, y, button);
                            } else if (action == 2) {
                                WebDisplayBridge.dispatchMouseRelease(browser.bridgeId, x, y, button);
                            }
                        }
                        break;
                    }
                    case 8: { // key: id, action(0 press,1 release,2 typed), vk, mods, ch
                        int id = in.readInt();
                        int action = in.readByte();
                        int keyCode = in.readInt();
                        int modifiers = in.readInt();
                        char character = in.readChar();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) {
                            if (action == 0) {
                                WebDisplayBridge.dispatchKeyPress(browser.bridgeId, keyCode, 0, modifiers);
                            } else if (action == 1) {
                                WebDisplayBridge.dispatchKeyRelease(browser.bridgeId, keyCode, 0, modifiers);
                            } else if (action == 2) {
                                WebDisplayBridge.dispatchKeyTyped(browser.bridgeId, character);
                            }
                        }
                        break;
                    }
                    case 9: { // wheel: id, unused(0), delta120
                        int id = in.readInt();
                        in.readInt();
                        int delta120 = in.readInt();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) {
                            WebDisplayBridge.dispatchMouseWheel(browser.bridgeId, 0, 0, delta120 / 120.0);
                        }
                        break;
                    }
                    case 10: // focus: id, boolean
                    case 11: { // keyboard focus: id, boolean
                        int id = in.readInt();
                        boolean focused = in.readBoolean();
                        HostBrowser browser = browsers.get(id);
                        if (browser != null) WebDisplayBridge.setFocused(browser.bridgeId, focused);
                        break;
                    }
                    default:
                        throw new IOException("Unknown WebDroid opcode: " + opcode);
                }
            }
        } catch (EOFException e) {
            // Mod side closed (game exited / world unloaded): normal end of session.
            Log.i(TAG, "WebDroid mod disconnected");
        } finally {
            sessionActive.set(false);
            for (HostBrowser browser : new ArrayList<>(browsers.values())) {
                WebDisplayBridge.destroyBrowser(browser.bridgeId);
            }
            browsers.clear();
            closeQuietly(socket);
        }
    }

    private static void onCreateBrowser(Map<Integer, HostBrowser> browsers, int protocolId, String url, int width, int height) {
        int[] clamped = clampSize(width, height);
        int bridgeId = WebDisplayBridge.createBrowser(clamped[0], clamped[1]);
        if (bridgeId < 0) {
            Log.w(TAG, "Bridge createBrowser failed for protocol id " + protocolId);
            return;
        }
        HostBrowser browser = new HostBrowser();
        browser.bridgeId = bridgeId;
        browser.width = clamped[0];
        browser.height = clamped[1];
        browsers.put(protocolId, browser);
        if (url != null && !url.isEmpty() && !"about:blank".equals(url)) {
            WebDisplayBridge.loadUrl(bridgeId, url);
        }
        hostLog("Created WebView browser protocolId=" + protocolId + " bridgeId=" + bridgeId
                + " size=" + clamped[0] + "x" + clamped[1] + " url=" + url);
    }

    private static void onDestroyBrowser(Map<Integer, HostBrowser> browsers, int protocolId) {
        HostBrowser browser = browsers.remove(protocolId);
        if (browser != null) {
            WebDisplayBridge.destroyBrowser(browser.bridgeId);
        }
    }

    /** Frame sender: polls bridge captures and writes opcode-100 frames (BGRA, top-to-bottom). */
    private static void frameLoop(Map<Integer, HostBrowser> browsers, DataOutputStream out,
                                  Object sendLock, java.util.concurrent.atomic.AtomicBoolean sessionActive) {
        while (sessionActive.get()) {
            try {
                List<Map.Entry<Integer, HostBrowser>> snapshot;
                synchronized (browsers) {
                    snapshot = new ArrayList<>(browsers.entrySet());
                }
                for (Map.Entry<Integer, HostBrowser> entry : snapshot) {
                    HostBrowser browser = entry.getValue();
                    long version = WebDisplayBridge.getFrameVersion(browser.bridgeId);
                    if (version == browser.lastSentFrame) continue;
                    int[] pixels = WebDisplayBridge.getPixels(browser.bridgeId);
                    if (pixels == null || pixels.length != browser.width * browser.height) continue;
                    byte[] bgra = new byte[pixels.length * 4];
                    for (int i = 0; i < pixels.length; i++) {
                        int argb = pixels[i];
                        int o = i * 4;
                        bgra[o] = (byte) argb;          // blue
                        bgra[o + 1] = (byte) (argb >>> 8);   // green
                        bgra[o + 2] = (byte) (argb >>> 16);  // red
                        bgra[o + 3] = (byte) (argb >>> 24);  // alpha
                    }
                    synchronized (sendLock) {
                        out.writeByte(100);
                        out.writeInt(entry.getKey());
                        out.writeInt(browser.width);
                        out.writeInt(browser.height);
                        out.writeInt(bgra.length);
                        out.write(bgra);
                        out.flush();
                    }
                    boolean firstFrame = browser.lastSentFrame < 0;
                    browser.lastSentFrame = version;
                    if (firstFrame) {
                        hostLog("Sent first frame for protocol id " + entry.getKey()
                                + " (" + browser.width + "x" + browser.height + ")");
                    }
                }
                Thread.sleep(100);
            } catch (Throwable t) {
                if (sessionActive.get()) {
                    Log.w(TAG, "Frame sender stopped: " + t);
                }
                sessionActive.set(false);
                return;
            }
        }
    }

    private static int[] clampSize(int width, int height) {
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        float scale = Math.min(1f, Math.min(MAX_WIDTH / (float) w, MAX_HEIGHT / (float) h));
        return new int[]{Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale))};
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
