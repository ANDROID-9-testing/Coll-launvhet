package com.cinemamod.mcef.browser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Socket client for the Sunshine Launcher WebView host, speaking the same
 * localhost protocol as DNA Mobile's WebDroid mod (reverse-engineered from
 * its jar): connect to 127.0.0.1:17864, handshake {@code WDBRIDGE/1} /
 * {@code READY}, then commands (opcodes 1,3,4,5,6,7,8,9,10,11) one way and
 * BGRA frames (opcode 100, max 1024x768) the other.
 *
 * <p>This replaces the earlier self-contained reflective-WebView backend:
 * the launcher host now owns all WebViews (one implementation serving every
 * Minecraft version), and this stub is a thin protocol client that works
 * identically on 1.21.1 and newer. Outside Sunshine Launcher nothing
 * connects and browsers simply stay blank.
 */
public final class BridgeClient {
    private static final int PORT = 17864;
    private static final int MAX_WIDTH = 1024;
    private static final int MAX_HEIGHT = 768;
    private static final int MAX_FRAME_BYTES = 3 * 1024 * 1024;

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<Integer, BrowserState> BROWSERS = new ConcurrentHashMap<>();
    private static final Object SEND_LOCK = new Object();

    private static volatile boolean started;
    private static volatile DataOutputStream writer;
    private static volatile Socket connectedSocket;

    private static class BrowserState {
        final int protocolId;
        final int requestedWidth;
        final int requestedHeight;
        volatile String url = "about:blank";
        volatile byte[] bgra;
        volatile int frameWidth;
        volatile int frameHeight;
        volatile long frameVersion;

        BrowserState(int protocolId, int width, int height) {
            this.protocolId = protocolId;
            this.requestedWidth = width;
            this.requestedHeight = height;
        }
    }

    private interface WriterOp {
        void write(DataOutputStream out) throws IOException;
    }

    private BridgeClient() {
    }

    public static int createBrowser(int width, int height) {
        ensureStarted();
        int id = NEXT_ID.getAndIncrement();
        BrowserState state = new BrowserState(id, width, height);
        BROWSERS.put(id, state);
        sendCreate(state);
        return id;
    }

    public static void loadUrl(int id, String url) {
        BrowserState state = BROWSERS.get(id);
        if (state == null) return;
        String target = url == null ? "about:blank" : url;
        state.url = target;
        send(out -> {
            out.writeByte(4);
            out.writeInt(id);
            out.writeUTF(target);
        });
    }

    public static void destroyBrowser(int id) {
        BROWSERS.remove(id);
        send(out -> {
            out.writeByte(3);
            out.writeInt(id);
        });
    }

    public static void resizeBrowser(int id, int width, int height) {
        if (BROWSERS.get(id) == null) return;
        send(out -> {
            out.writeByte(5);
            out.writeInt(id);
            out.writeInt(width);
            out.writeInt(height);
        });
    }

    public static void executeJavaScript(int id, String script) {
        if (script == null) return;
        String truncated = script.length() > 65000 ? script.substring(0, 65000) : script;
        send(out -> {
            out.writeByte(6);
            out.writeInt(id);
            out.writeUTF(truncated);
        });
    }

    public static void dispatchMouseMove(int id, int x, int y) {
        sendMouse(id, 0, x, y, 0);
    }

    public static void dispatchMousePress(int id, int x, int y, int button) {
        sendMouse(id, 1, x, y, button);
    }

    public static void dispatchMouseRelease(int id, int x, int y, int button) {
        sendMouse(id, 2, x, y, button);
    }

    private static void sendMouse(int id, int action, int x, int y, int button) {
        send(out -> {
            out.writeByte(7);
            out.writeInt(id);
            out.writeByte(action);
            out.writeInt(x);
            out.writeInt(y);
            out.writeInt(button);
        });
    }

    public static void dispatchMouseWheel(int id, int x, int y, double amount) {
        int delta = (int) Math.round(amount * -120.0);
        send(out -> {
            out.writeByte(9);
            out.writeInt(id);
            out.writeInt(0);
            out.writeInt(delta);
        });
    }

    public static void dispatchKeyPress(int id, int vkKeyCode, int scanCode, int modifiers) {
        sendKey(id, 0, vkKeyCode, modifiers, (char) 0);
    }

    public static void dispatchKeyRelease(int id, int vkKeyCode, int scanCode, int modifiers) {
        sendKey(id, 1, vkKeyCode, modifiers, (char) 0);
    }

    public static void dispatchKeyTyped(int id, char character) {
        sendKey(id, 2, 0, 0, character);
    }

    private static void sendKey(int id, int action, int keyCode, int modifiers, char character) {
        send(out -> {
            out.writeByte(8);
            out.writeInt(id);
            out.writeByte(action);
            out.writeInt(keyCode);
            out.writeInt(modifiers);
            out.writeChar(character);
        });
    }

    public static void setFocus(int id, boolean focused) {
        send(out -> {
            out.writeByte(10);
            out.writeInt(id);
            out.writeBoolean(focused);
        });
    }

    /** Latest frame converted BGRA -> ARGB ints, or null if no frame yet. */
    public static int[] getPixels(int id) {
        BrowserState state = BROWSERS.get(id);
        if (state == null || state.bgra == null) return null;
        byte[] bgra = state.bgra;
        int[] argb = new int[bgra.length / 4];
        for (int i = 0, p = 0; p < argb.length; i += 4, p++) {
            int b = bgra[i] & 0xFF;
            int g = bgra[i + 1] & 0xFF;
            int r = bgra[i + 2] & 0xFF;
            int a = bgra[i + 3] & 0xFF;
            argb[p] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return argb;
    }

    public static long getFrameVersion(int id) {
        BrowserState state = BROWSERS.get(id);
        return state != null ? state.frameVersion : 0;
    }

    public static int getFrameWidth(int id) {
        BrowserState state = BROWSERS.get(id);
        return state != null ? state.frameWidth : 0;
    }

    public static int getFrameHeight(int id) {
        BrowserState state = BROWSERS.get(id);
        return state != null ? state.frameHeight : 0;
    }

    // ---------- connection management ----------

    private static synchronized void ensureStarted() {
        if (started) return;
        started = true;
        Thread thread = new Thread(BridgeClient::connectionLoop, "SunshineMCEF-BridgeClient");
        thread.setDaemon(true);
        thread.start();
    }

    private static void connectionLoop() {
        while (true) {
            try {
                runSession();
            } catch (Throwable t) {
                System.out.println("[SunshineMCEF] Bridge session ended: " + t);
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static void runSession() throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), PORT), 5000);
        socket.setTcpNoDelay(true);
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        try {
            out.writeUTF("WDBRIDGE/1");
            out.flush();
            String greeting = in.readUTF();
            if (!"READY".equals(greeting)) {
                throw new IOException("Unexpected bridge greeting: " + greeting);
            }
            synchronized (SEND_LOCK) {
                connectedSocket = socket;
                writer = out;
                // (Re)create every browser registered before this connection.
                for (BrowserState state : new ArrayList<>(BROWSERS.values())) {
                    writeCreate(out, state);
                }
                out.flush();
            }
            System.out.println("[SunshineMCEF] Connected to Sunshine WebView host");
            while (true) {
                int opcode = in.readUnsignedByte();
                if (opcode != 100) {
                    throw new IOException("Unknown opcode from host: " + opcode);
                }
                int id = in.readInt();
                int w = in.readInt();
                int h = in.readInt();
                int len = in.readInt();
                if (w < 1 || h < 1 || w > MAX_WIDTH || h > MAX_HEIGHT || len != w * h * 4 || len > MAX_FRAME_BYTES) {
                    throw new IOException("Invalid frame dimensions");
                }
                byte[] pixels = new byte[len];
                in.readFully(pixels);
                BrowserState state = BROWSERS.get(id);
                if (state != null) {
                    state.bgra = pixels;
                    state.frameWidth = w;
                    state.frameHeight = h;
                    state.frameVersion++;
                }
            }
        } finally {
            synchronized (SEND_LOCK) {
                if (connectedSocket == socket) {
                    connectedSocket = null;
                    writer = null;
                }
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void sendCreate(BrowserState state) {
        send(out -> writeCreate(out, state));
    }

    private static void writeCreate(DataOutputStream out, BrowserState state) throws IOException {
        out.writeByte(1);
        out.writeInt(state.protocolId);
        out.writeUTF(state.url == null ? "about:blank" : state.url);
        out.writeInt(state.requestedWidth);
        out.writeInt(state.requestedHeight);
        out.writeBoolean(false);
    }

    private static void send(WriterOp op) {
        if (writer == null) return;
        synchronized (SEND_LOCK) {
            if (writer == null) return;
            try {
                op.write(writer);
                writer.flush();
            } catch (IOException e) {
                // Break the session so the reader loop reconnects and
                // recreates browsers on the new connection.
                Socket socket = connectedSocket;
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }
}
