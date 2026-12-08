package net.montoyo.mcef.client;

import net.montoyo.mcef.MCEF;
import net.montoyo.mcef.api.IBrowser;
import net.montoyo.mcef.api.IStringVisitor;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * {@link IBrowser} implementation backed by a Sunshine Launcher host
 * WebView (loopback bridge). Frames arrive as BGRA over the socket and
 * are uploaded to a GL texture (top-to-bottom, matching Montoyo MCEF's
 * CEF paint upload) for {@link #getTextureID()} / {@link #draw} use by
 * WebDisplays' screen and MinePad renderers.
 */
public class SunshineBrowser implements IBrowser {

    private static final int DEFAULT_WIDTH = 800;
    private static final int DEFAULT_HEIGHT = 600;

    private static final int[] LWJGL_LETTER_KEYS = {
            Keyboard.KEY_A, Keyboard.KEY_B, Keyboard.KEY_C, Keyboard.KEY_D,
            Keyboard.KEY_E, Keyboard.KEY_F, Keyboard.KEY_G, Keyboard.KEY_H,
            Keyboard.KEY_I, Keyboard.KEY_J, Keyboard.KEY_K, Keyboard.KEY_L,
            Keyboard.KEY_M, Keyboard.KEY_N, Keyboard.KEY_O, Keyboard.KEY_P,
            Keyboard.KEY_Q, Keyboard.KEY_R, Keyboard.KEY_S, Keyboard.KEY_T,
            Keyboard.KEY_U, Keyboard.KEY_V, Keyboard.KEY_W, Keyboard.KEY_X,
            Keyboard.KEY_Y, Keyboard.KEY_Z
    };

    final int bridgeId;
    private volatile String url;
    private int width = DEFAULT_WIDTH;
    private int height = DEFAULT_HEIGHT;
    private boolean closed;
    private boolean loading;
    private int texWidth;
    private int texHeight;

    private int glTextureId;
    private long lastUploadedFrame = -1;
    private boolean loggedWaiting;
    private boolean loggedFirstUpload;

    private final Map<Integer, Character> lastCharByKey =
            new HashMap<Integer, Character>();

    SunshineBrowser(String url, boolean transparent) {
        this.url = url == null ? "about:blank" : url;
        this.bridgeId = BridgeClient.createBrowser(
                DEFAULT_WIDTH, DEFAULT_HEIGHT, transparent);
    }

    // ---------- lifecycle / navigation ----------

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        BridgeClient.destroyBrowser(bridgeId);
        if (glTextureId != 0) {
            try {
                GL11.glDeleteTextures(glTextureId);
            } catch (Throwable ignored) {
            }
            glTextureId = 0;
        }
    }

    @Override
    public void resize(int width, int height) {
        if (closed) {
            return;
        }
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        if (w == this.width && h == this.height) {
            return;
        }
        this.width = w;
        this.height = h;
        BridgeClient.resizeBrowser(bridgeId, w, h);
    }

    @Override
    public void loadURL(String url) {
        if (closed) {
            return;
        }
        String logical = (url == null || url.trim().isEmpty())
                ? "https://www.youtube.com" : url;
        boolean changed = !logical.equals(this.url);
        this.url = logical;
        this.loading = true;
        String translated = SunshineUrlTranslator.translate(logical, this);
        if (translated != null) {
            BridgeClient.loadUrl(bridgeId, translated);
        }
        if (changed) {
            notifyAddressChange(logical);
        }
    }

    void onAsyncTranslatedUrl(String translated) {
        if (closed || translated == null) {
            return;
        }
        BridgeClient.loadUrl(bridgeId, translated);
    }

    @Override
    public String getURL() {
        return url;
    }

    @Override
    public void goBack() {
        runJS("history.back();", "");
    }

    @Override
    public void goForward() {
        runJS("history.forward();", "");
    }

    @Override
    public void runJS(String script, String frame) {
        if (closed || script == null) {
            return;
        }
        // The host bridge evaluates in the main frame; Montoyo's frame
        // argument (a frame URL, "" for the default frame) has no
        // equivalent there and is ignored.
        BridgeClient.executeJavaScript(bridgeId, script);
    }

    @Override
    public void visitSource(IStringVisitor visitor) {
        // The host protocol has no page-source return channel yet.
        // WebDisplays does not call this; report an empty source rather
        // than leaving the visitor hanging.
        if (visitor != null) {
            try {
                visitor.visit("");
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public boolean isPageLoading() {
        return loading;
    }

    // ---------- rendering ----------

    @Override
    public int getTextureID() {
        if (closed) {
            return 0;
        }
        if (glTextureId == 0) {
            glTextureId = GL11.glGenTextures();
        }
        long frameVersion = BridgeClient.getFrameVersion(bridgeId);
        if (frameVersion != lastUploadedFrame) {
            int frameWidth = BridgeClient.getFrameWidth(bridgeId);
            int frameHeight = BridgeClient.getFrameHeight(bridgeId);
            byte[] bgra = BridgeClient.getBgra(bridgeId);
            if (bgra != null && frameWidth > 0 && frameHeight > 0
                    && bgra.length == frameWidth * frameHeight * 4) {
                uploadFrame(bgra, frameWidth, frameHeight);
                lastUploadedFrame = frameVersion;
                loading = false;
                if (!loggedFirstUpload) {
                    loggedFirstUpload = true;
                    BridgeClient.logPublic("Uploaded first frame to GL texture "
                            + frameWidth + "x" + frameHeight
                            + " (browser #" + bridgeId + ")");
                }
            } else if (!loggedWaiting) {
                loggedWaiting = true;
                BridgeClient.logPublic("Waiting for first frame from host (browser #"
                        + bridgeId + ")");
            }
        }
        return glTextureId;
    }

    @Override
    public void draw(double x1, double y1, double x2, double y2) {
        if (closed) {
            return;
        }
        int tex = getTextureID();
        if (tex == 0 || texWidth == 0 || texHeight == 0) {
            return;
        }
        // Same textured-quad convention as Montoyo MCEF's CefRenderer:
        // (x1,y1) is the corner that receives texcoord (0,1).
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0.0f, 1.0f);
        GL11.glVertex2d(x1, y1);
        GL11.glTexCoord2f(1.0f, 1.0f);
        GL11.glVertex2d(x2, y1);
        GL11.glTexCoord2f(1.0f, 0.0f);
        GL11.glVertex2d(x2, y2);
        GL11.glTexCoord2f(0.0f, 0.0f);
        GL11.glVertex2d(x1, y2);
        GL11.glEnd();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
    }

    private void uploadFrame(byte[] bgraPixels, int width, int height) {
        ByteBuffer rgba = BufferUtils.createByteBuffer(width * height * 4);
        // Host frames are BGRA, top-to-bottom; upload in the same order
        // so texcoord v=0 is the top row (Montoyo CEF paint semantics).
        // Direct BGRA->RGBA byte swap avoids the intermediate int[]
        // conversion/allocation on the render thread (lag).
        for (int i = 0; i < width * height; i++) {
            int o = i * 4;
            rgba.put(bgraPixels[o + 2]);
            rgba.put(bgraPixels[o + 1]);
            rgba.put(bgraPixels[o]);
            rgba.put(bgraPixels[o + 3]);
        }
        rgba.flip();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTextureId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,
                GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,
                GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,
                GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,
                GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        int oldAlignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, oldAlignment);
        texWidth = width;
        texHeight = height;
    }

    // ---------- input ----------

    @Override
    public void injectMouseMove(int x, int y, int mods, boolean left) {
        if (!closed) {
            BridgeClient.dispatchMouseMove(bridgeId, x, y);
        }
    }

    @Override
    public void injectMouseButton(int x, int y, int mods, int btn,
                                  boolean pressed, int clickCount) {
        if (closed) {
            return;
        }
        if (pressed) {
            BridgeClient.dispatchMousePress(bridgeId, x, y, btn);
        } else {
            BridgeClient.dispatchMouseRelease(bridgeId, x, y, btn);
        }
    }

    @Override
    public void injectMouseWheel(int x, int y, int mods, int amount, int rot) {
        if (closed) {
            return;
        }
        double notches;
        if (rot != 0) {
            // LWJGL Mouse.getEventDWheel() reports 120 per notch.
            notches = Math.abs(rot) >= 60 ? rot / 120.0 : rot;
        } else {
            notches = amount;
        }
        BridgeClient.dispatchMouseWheel(bridgeId, x, y, notches);
    }

    @Override
    public void injectKeyTyped(char character, int mods) {
        if (!closed && character != 0) {
            BridgeClient.dispatchKeyTyped(bridgeId, character);
        }
    }

    @Override
    public void injectKeyPressedByKeyCode(int keyCode, char character, int mods) {
        if (closed) {
            return;
        }
        if (character != 0) {
            synchronized (lastCharByKey) {
                lastCharByKey.put(Integer.valueOf(keyCode), Character.valueOf(character));
            }
        }
        BridgeClient.dispatchKeyPress(bridgeId, toVK(keyCode, character), 0, mods);
    }

    @Override
    public void injectKeyReleasedByKeyCode(int keyCode, char character, int mods) {
        if (closed) {
            return;
        }
        char c = character;
        if (c == 0) {
            synchronized (lastCharByKey) {
                Character remembered = lastCharByKey.get(Integer.valueOf(keyCode));
                if (remembered != null) {
                    c = remembered.charValue();
                }
            }
        }
        BridgeClient.dispatchKeyRelease(bridgeId, toVK(keyCode, c), 0, mods);
    }

    /**
     * Maps an LWJGL2 key code (+ typed char) to a Windows VK code, which
     * is what the Sunshine host expects. Letters/digits come from the
     * typed character when available (shift state included); otherwise
     * from the LWJGL key code.
     */
    private static int toVK(int lwjglKey, char c) {
        if (c >= 'a' && c <= 'z') {
            return c - 32;
        }
        if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
            return c;
        }
        switch (lwjglKey) {
            case Keyboard.KEY_BACK: return 0x08;
            case Keyboard.KEY_TAB: return 0x09;
            case Keyboard.KEY_RETURN:
            case Keyboard.KEY_NUMPADENTER: return 0x0D;
            case Keyboard.KEY_ESCAPE: return 0x1B;
            case Keyboard.KEY_SPACE: return 0x20;
            case Keyboard.KEY_PRIOR: return 0x21;
            case Keyboard.KEY_NEXT: return 0x22;
            case Keyboard.KEY_END: return 0x23;
            case Keyboard.KEY_HOME: return 0x24;
            case Keyboard.KEY_LEFT: return 0x25;
            case Keyboard.KEY_UP: return 0x26;
            case Keyboard.KEY_RIGHT: return 0x27;
            case Keyboard.KEY_DOWN: return 0x28;
            case Keyboard.KEY_DELETE: return 0x2E;
            case Keyboard.KEY_LSHIFT:
            case Keyboard.KEY_RSHIFT: return 0x10;
            case Keyboard.KEY_LCONTROL:
            case Keyboard.KEY_RCONTROL: return 0x11;
            case Keyboard.KEY_LMENU:
            case Keyboard.KEY_RMENU: return 0x12;
            default: break;
        }
        for (int i = 0; i < LWJGL_LETTER_KEYS.length; i++) {
            if (lwjglKey == LWJGL_LETTER_KEYS[i]) {
                return 'A' + i;
            }
        }
        if (lwjglKey >= Keyboard.KEY_1 && lwjglKey <= Keyboard.KEY_9) {
            return '1' + (lwjglKey - Keyboard.KEY_1);
        }
        if (lwjglKey == Keyboard.KEY_0) {
            return '0';
        }
        return 0;
    }

    private void notifyAddressChange(String newUrl) {
        try {
            if (MCEF.PROXY instanceof ClientProxy) {
                ((ClientProxy) MCEF.PROXY).notifyAddressChange(this, newUrl);
            }
        } catch (Throwable ignored) {
        }
    }

    int getBridgeId() {
        return bridgeId;
    }

    String stateUrl() {
        return BridgeClient.stateUrl(bridgeId);
    }
}
