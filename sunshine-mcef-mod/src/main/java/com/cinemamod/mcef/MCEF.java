package com.cinemamod.mcef;

import com.cinemamod.mcef.browser.BridgeClient;
import com.cinemamod.mcef.listeners.MCEFInitListener;
import net.fabricmc.api.ModInitializer;

/**
 * Drop-in, API-compatible replacement for the MCEF (Minecraft Chromium
 * Embedded Framework) mod entry point, backed by the Android System
 * WebView through Sunshine Launcher's WebDisplayBridge instead of a
 * downloaded Chromium/CEF runtime.
 *
 * <p>Only the API surface that the WebDisplays mod actually calls
 * (verified by inspecting its reflective MCEFHelper) is implemented:
 * {@link #isInitialized()}, {@link #scheduleForInit(MCEFInitListener)} and
 * {@link #createBrowser(String, boolean, int, int)} plus the browser
 * instance methods on {@link MCEFBrowser}.
 */
public class MCEF implements ModInitializer {
    private static volatile boolean initialized;

    public static boolean isInitialized() {
        return initialized;
    }

    public static void scheduleForInit(MCEFInitListener listener) {
        initialized = true;
        if (listener != null) {
            try {
                listener.onInit(true);
            } catch (Throwable ignored) {
            }
        }
    }

    public static MCEFBrowser createBrowser(String url, boolean transparent, int width, int height) {
        int bridgeId = BridgeClient.createBrowser(width, height);
        MCEFBrowser browser = new MCEFBrowser(bridgeId, width, height);
        // First power-on preset: screens that have no URL set yet (newly
        // placed screen) open YouTube instead of staying blank. URLs the
        // user configured later are passed through unchanged on recreate.
        String initialUrl = (url == null || url.isBlank() || url.equals("about:blank"))
                ? "https://www.youtube.com" : url;
        browser.loadURL(initialUrl);
        return browser;
    }

    @Override
    public void onInitialize() {
        // No CEF to initialize: the Android WebView is provided by the host
        // launcher process. Browsers created before the bridge is ready
        // simply stay blank (bridge id -1) instead of crashing.
    }
}
