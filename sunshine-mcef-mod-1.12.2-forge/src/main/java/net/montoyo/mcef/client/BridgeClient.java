package net.montoyo.mcef.client;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Socket server side of the Sunshine WebView host protocol (the same
 * loopback protocol as the 1.21.1 Sunshine MCEF stub): this mod listens
 * on 127.0.0.1:17864, the Sunshine Launcher host connects, sends
 * {@code WDBRIDGE/1}, expects {@code READY}, then this side sends
 * create/navigate/resize/js/mouse/key/wheel commands (opcodes
 * 1/3/4/5/6/7/8/9) and receives BGRA frames (opcode 100).
 *
 * <p>Java 8 compatible (Minecraft 1.12.2 runs on a Java 8 runtime in
 * Sunshine Launcher). Every hop is logged with the
 * {@code [SunshineMCEF]} prefix so failures can be localized from
 * latestlog.txt.
 */
public final class BridgeClient {

    private static final int PORT = 17864;
    private static final int MAX_WIDTH = 1280;
    private static final int MAX_HEIGHT = 960;
    private static final int MAX_FRAME_BYTES = 6 * 1024 * 1024;

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<Integer, BrowserState> BROWSERS =
            new ConcurrentHashMap<Integer, BrowserState>();
    private static final Object SEND_LOCK = new Object();

    private static volatile boolean started;
    private static volatile DataOutputStream writer;
    private static volatile Socket connectedSocket;

    private static class BrowserState {
        final int protocolId;
        final boolean transparent;
        volatile String url = "about:blank";
        volatile int width;
        volatile int height;
        volatile byte[] bgra;
        volatile int frameWidth;
        volatile int frameHeight;
        volatile long frameVersion;
        boolean loggedFirstFrame;

        BrowserState(int protocolId, int width, int height, boolean transparent) {
            this.protocolId = protocolId;
            this.width = width;
            this.height = height;
            this.transparent = transparent;
        }
    }

    private BridgeClient() {
    }

    private static void log(String message) {
        System.out.println("[SunshineMCEF] " + message);
    }

    static void logPublic(String message) {
        log(message);
    }

    static void ensureStarted() {
        synchronized (BridgeClient.class) {
            if (started) {
                return;
            }
            started = true;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                serverLoop();
            }
        }, "SunshineMCEF-BridgeServer");
        thread.setDaemon(true);
        thread.start();
    }

    static int createBrowser(int width, int height, boolean transparent) {
        ensureStarted();
        int id = NEXT_ID.getAndIncrement();
        BrowserState state = new BrowserState(id, width, height, transparent);
        BROWSERS.put(Integer.valueOf(id), state);
        log("createBrowser #" + id + " " + width + "x" + height
                + " transparent=" + transparent);
        sendCreate(state);
        return id;
    }

    static void loadUrl(final int id, final String url) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        if (state == null) {
            return;
        }
        final String target = url == null ? "about:blank" : url;
        state.url = target;
        log("navigate #" + id + " -> " + target);
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(4);
                out.writeInt(id);
                out.writeUTF(target);
            }
        });
    }

    static void destroyBrowser(final int id) {
        BROWSERS.remove(Integer.valueOf(id));
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(3);
                out.writeInt(id);
            }
        });
    }

    static void resizeBrowser(final int id, int width, int height) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        if (state == null) {
            return;
        }
        state.width = width;
        state.height = height;
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(5);
                out.writeInt(id);
                out.writeInt(width);
                out.writeInt(height);
            }
        });
    }

    static void executeJavaScript(final int id, String script) {
        if (script == null) {
            return;
        }
        final String truncated = script.length() > 65000
                ? script.substring(0, 65000) : script;
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(6);
                out.writeInt(id);
                out.writeUTF(truncated);
            }
        });
    }

    static void dispatchMouseMove(final int id, final int x, final int y) {
        sendMouse(id, 0, x, y, 0);
    }

    static void dispatchMousePress(final int id, final int x, final int y, final int button) {
        sendMouse(id, 1, x, y, button);
    }

    static void dispatchMouseRelease(final int id, final int x, final int y, final int button) {
        sendMouse(id, 2, x, y, button);
    }

    private static void sendMouse(final int id, final int action, final int x,
                                  final int y, final int button) {
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(7);
                out.writeInt(id);
                out.writeByte(action);
                out.writeInt(x);
                out.writeInt(y);
                out.writeInt(button);
            }
        });
    }

    static void dispatchMouseWheel(final int id, final int x, final int y, double amount) {
        final int delta = (int) Math.round(amount * -120.0);
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(9);
                out.writeInt(id);
                out.writeInt(0);
                out.writeInt(delta);
            }
        });
    }

    static void dispatchKeyPress(final int id, final int vkKeyCode,
                                 final int scanCode, final int modifiers) {
        sendKey(id, 0, vkKeyCode, modifiers, (char) 0);
    }

    static void dispatchKeyRelease(final int id, final int vkKeyCode,
                                   final int scanCode, final int modifiers) {
        sendKey(id, 1, vkKeyCode, modifiers, (char) 0);
    }

    static void dispatchKeyTyped(final int id, final char character) {
        sendKey(id, 2, 0, 0, character);
    }

    private static void sendKey(final int id, final int action, final int keyCode,
                                final int modifiers, final char character) {
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                out.writeByte(8);
                out.writeInt(id);
                out.writeByte(action);
                out.writeInt(keyCode);
                out.writeInt(modifiers);
                out.writeChar(character);
            }
        });
    }

    /** Latest frame converted BGRA to ARGB ints, or null if no frame yet. */
    static int[] getPixels(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        if (state == null || state.bgra == null) {
            return null;
        }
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

    /** Latest BGRA frame bytes (no copy/conversion), or null if none yet. */
    static byte[] getBgra(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        return state != null ? state.bgra : null;
    }

    static long getFrameVersion(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        return state != null ? state.frameVersion : 0L;
    }

    static int getFrameWidth(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        return state != null ? state.frameWidth : 0;
    }

    static int getFrameHeight(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        return state != null ? state.frameHeight : 0;
    }

    // ---------- server loop (mod side listens, host connects) ----------

    private interface WriterOp {
        void write(DataOutputStream out) throws IOException;
    }

    private static void serverLoop() {
        while (true) {
            ServerSocket serverSocket = null;
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new InetSocketAddress(
                        InetAddress.getLoopbackAddress(), PORT));
                log("Bridge listening on localhost:" + PORT
                        + " (Sunshine WebView host required)");
                Socket socket = serverSocket.accept();
                handleSession(socket);
            } catch (Throwable t) {
                log("Bridge server loop error: " + t);
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } finally {
                if (serverSocket != null) {
                    try {
                        serverSocket.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    private static void handleSession(Socket socket) throws IOException {
        socket.setTcpNoDelay(true);
        DataInputStream in = new DataInputStream(
                new BufferedInputStream(socket.getInputStream()));
        DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(socket.getOutputStream()));
        try {
            socket.setSoTimeout(5000);
            String greeting = in.readUTF();
            if (!"WDBRIDGE/1".equals(greeting)) {
                log("Bad bridge greeting: " + greeting);
                return;
            }
            synchronized (SEND_LOCK) {
                connectedSocket = socket;
                writer = out;
                out.writeUTF("READY");
                out.flush();
                log("Sunshine WebView host connected");
                for (BrowserState state : new ArrayList<BrowserState>(BROWSERS.values())) {
                    writeCreate(out, state);
                }
                out.flush();
            }
            socket.setSoTimeout(0);
            while (true) {
                int opcode = in.readUnsignedByte();
                if (opcode != 100) {
                    throw new IOException("Unknown opcode from host: " + opcode);
                }
                int id = in.readInt();
                int w = in.readInt();
                int h = in.readInt();
                int len = in.readInt();
                if (w < 1 || h < 1 || w > MAX_WIDTH || h > MAX_HEIGHT
                        || len != w * h * 4 || len > MAX_FRAME_BYTES) {
                    throw new IOException("Invalid frame dimensions");
                }
                byte[] pixels = new byte[len];
                in.readFully(pixels);
                BrowserState state = BROWSERS.get(Integer.valueOf(id));
                if (state != null) {
                    state.bgra = pixels;
                    state.frameWidth = w;
                    state.frameHeight = h;
                    state.frameVersion++;
                    if (!state.loggedFirstFrame) {
                        state.loggedFirstFrame = true;
                        log("Frame #1 received for browser #" + id + ": "
                                + w + "x" + h + " (" + len + " bytes)");
                    } else if (state.frameVersion % 100 == 0) {
                        log("Frame #" + state.frameVersion + " for browser #"
                                + id + ": " + w + "x" + h);
                    }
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
            log("Sunshine WebView host disconnected");
        }
    }

    private static void sendCreate(BrowserState state) {
        send(new WriterOp() {
            @Override
            public void write(DataOutputStream out) throws IOException {
                writeCreate(out, state);
            }
        });
    }

    private static void writeCreate(DataOutputStream out, BrowserState state)
            throws IOException {
        out.writeByte(1);
        out.writeInt(state.protocolId);
        out.writeUTF(state.url == null ? "about:blank" : state.url);
        out.writeInt(state.width);
        out.writeInt(state.height);
        out.writeBoolean(state.transparent);
    }

    private static void send(WriterOp op) {
        synchronized (SEND_LOCK) {
            if (writer == null) {
                return;
            }
            try {
                op.write(writer);
                writer.flush();
            } catch (IOException e) {
                log("Bridge write failed (disconnecting): " + e);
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

    static boolean isHostConnected() {
        return writer != null;
    }

    static String stateUrl(int id) {
        BrowserState state = BROWSERS.get(Integer.valueOf(id));
        return state != null ? state.url : null;
    }
}
