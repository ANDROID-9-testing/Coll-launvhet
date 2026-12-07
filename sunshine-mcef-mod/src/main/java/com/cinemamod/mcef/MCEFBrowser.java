package com.cinemamod.mcef;

import com.cinemamod.mcef.browser.BridgeClient;
import com.cinemamod.mcef.browser.MCEFBrowserRenderer;
import com.cinemamod.mcef.listeners.MCEFCursorChangeListener;

/**
 * API-compatible stand-in for the real MCEF browser: forwards load, resize
 * and input events to the Sunshine Launcher WebView bridge instead of an
 * embedded Chromium instance. Signatures mirror exactly what the
 * WebDisplays mod calls reflectively.
 */
public class MCEFBrowser {
    public final int bridgeId;
    public int width;
    public int height;
    private String url = "about:blank";
    private MCEFBrowserRenderer renderer;
    private MCEFCursorChangeListener cursorChangeListener;

    public MCEFBrowser(int bridgeId, int width, int height) {
        this.bridgeId = bridgeId;
        this.width = width;
        this.height = height;
    }

    public String getURL() {
        return url;
    }

    public void loadURL(String url) {
        this.url = url;
        if (bridgeId >= 0) BridgeClient.loadUrl(bridgeId, url);
    }

    public void executeJavaScript(String code, String frame, int startLine) {
        // JavaScript runs inside the WebView itself via the bridge; executing
        // arbitrary JS from here is intentionally unsupported in v1 (the
        // audio-pause snippet WebDisplays injects is a no-op on WebView,
        // whose media can simply be heard/not heard at device level).
    }

    public void executeJavaScript(String code) {
        executeJavaScript(code, "", 0);
    }

    public void close() {
        if (bridgeId >= 0) BridgeClient.destroyBrowser(bridgeId);
    }

    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        if (bridgeId >= 0) BridgeClient.resizeBrowser(bridgeId, width, height);
    }

    public void sendMouseMove(int x, int y) {
        if (bridgeId >= 0) BridgeClient.dispatchMouseMove(bridgeId, x, y);
    }

    public void sendMousePress(int x, int y, int button) {
        if (bridgeId >= 0) BridgeClient.dispatchMousePress(bridgeId, x, y, button);
    }

    public void sendMouseRelease(int x, int y, int button) {
        if (bridgeId >= 0) BridgeClient.dispatchMouseRelease(bridgeId, x, y, button);
    }

    public void sendMouseWheel(int x, int y, double amount, int button) {
        if (bridgeId >= 0) BridgeClient.dispatchMouseWheel(bridgeId, x, y, amount);
    }

    public void sendKeyPress(int keyCode, long scanCode, int modifiers) {
        if (bridgeId >= 0) BridgeClient.dispatchKeyPress(bridgeId, keyCode, (int) scanCode, modifiers);
    }

    public void sendKeyRelease(int keyCode, long scanCode, int modifiers) {
        if (bridgeId >= 0) BridgeClient.dispatchKeyRelease(bridgeId, keyCode, (int) scanCode, modifiers);
    }

    public void sendKeyTyped(char character) {
        if (bridgeId >= 0) BridgeClient.dispatchKeyTyped(bridgeId, character);
    }

    public void setCursorChangeListener(MCEFCursorChangeListener listener) {
        this.cursorChangeListener = listener;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    /**
     * Paint callback invoked by the renderer after uploading a captured
     * WebView frame into the GL texture. WebDisplays mixes into this method
     * (PixelStoreResetMixin) to reset GL pixel-store parameters after paint,
     * so it must exist with this exact name/signature.
     */
    public void onPaint() {
    }

    public MCEFBrowserRenderer getRenderer() {
        if (renderer == null) renderer = new MCEFBrowserRenderer(this);
        return renderer;
    }
}
