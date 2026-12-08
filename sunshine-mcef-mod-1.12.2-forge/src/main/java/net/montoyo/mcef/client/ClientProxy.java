package net.montoyo.mcef.client;

import net.montoyo.mcef.BaseProxy;
import net.montoyo.mcef.api.IBrowser;
import net.montoyo.mcef.api.IDisplayHandler;
import net.montoyo.mcef.api.IJSQueryCallback;
import net.montoyo.mcef.api.IJSQueryHandler;
import net.montoyo.mcef.api.IScheme;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Client-side API implementation: browsers are Sunshine host WebViews
 * reached over the loopback bridge (port 17864). No Chromium/CEF
 * runtime is downloaded or started.
 */
public class ClientProxy extends BaseProxy {

    private volatile SunshineBrowser exampleBrowser;

    public ClientProxy() {
    }

    @Override
    public void onPreInit() {
        super.onPreInit();
        BridgeClient.ensureStarted();
        log("Sunshine MCEF client ready (bridge server on 127.0.0.1:17864)");
    }

    @Override
    public void onInit() {
        super.onInit();
        log("Sunshine MCEF initialized for Minecraft 1.12.2 Forge");
    }

    @Override
    public void onShutdown() {
        log("Sunshine MCEF shutting down");
    }

    @Override
    public IBrowser createBrowser(String url, boolean transparent) {
        SunshineBrowser browser = new SunshineBrowser(url, transparent);
        browser.loadURL(url);
        return browser;
    }

    @Override
    public IBrowser createBrowser(String url) {
        return createBrowser(url, false);
    }

    @Override
    public void registerDisplayHandler(IDisplayHandler handler) {
        if (handler != null && !displayHandlers.contains(handler)) {
            displayHandlers.add(handler);
            log("Registered display handler: " + handler.getClass().getName());
        }
    }

    @Override
    public void registerJSQueryHandler(IJSQueryHandler handler) {
        super.registerJSQueryHandler(handler);
        if (handler != null) {
            log("Registered JS query handler: " + handler.getClass().getName()
                    + " (queries arrive once the host JS bridge is wired;"
                    + " video/input/runJS work without it)");
        }
    }

    @Override
    public boolean isVirtual() {
        return false;
    }

    @Override
    public void openExampleBrowser(String url) {
        // WebDisplays uses this for its F1 wiki help. The Sunshine 1.12.2
        // stub has no in-game GUI of its own (avoiding Minecraft-class
        // references keeps the jar free of any SRG reobfuscation step),
        // so the page is loaded into a background browser instead.
        log("openExampleBrowser -> loading in background browser: " + url);
        exampleBrowser = (SunshineBrowser) createBrowser(url, false);
    }

    @Override
    public void registerScheme(String name, Class<? extends IScheme> schemeClass,
                               boolean std, boolean local, boolean displayIsolated,
                               boolean secure, boolean corsEnabled,
                               boolean cspBypassing, boolean fetchEnabled) {
        super.registerScheme(name, schemeClass, std, local, displayIsolated,
                secure, corsEnabled, cspBypassing, fetchEnabled);
        if (name != null) {
            log("Registered scheme \"" + name.toLowerCase(Locale.ROOT) + "\" -> "
                    + (schemeClass == null ? "null" : schemeClass.getName())
                    + " (mod:// and wd:// URLs are translated by the Sunshine"
                    + " browser; see SunshineUrlTranslator)");
        }
    }

    void notifyAddressChange(IBrowser browser, String url) {
        java.util.List<IDisplayHandler> snapshot;
        synchronized (displayHandlers) {
            snapshot = new ArrayList<IDisplayHandler>(displayHandlers);
        }
        for (IDisplayHandler handler : snapshot) {
            try {
                handler.onAddressChange(browser, url);
            } catch (Throwable t) {
                log("Display handler onAddressChange failed: " + t);
            }
        }
    }

    /**
     * Entry point for the (future) host JS-query channel: forwards a
     * page query (window.mcefQuery) to the registered handler, e.g.
     * WebDisplays' query dispatcher for redstone/upgrades/OC/CC.
     */
    boolean handleJsQuery(IBrowser browser, long queryId, String query,
                          boolean persistent) {
        IJSQueryHandler handler = jsQueryHandler;
        if (handler == null) {
            return false;
        }
        try {
            return handler.handleQuery(browser, queryId, query, persistent,
                    new SunshineJsCallback(browser, queryId));
        } catch (Throwable t) {
            log("JS query handler failed: " + t);
            return false;
        }
    }

    private static class SunshineJsCallback implements IJSQueryCallback {
        private final IBrowser browser;
        private final long queryId;

        SunshineJsCallback(IBrowser browser, long queryId) {
            this.browser = browser;
            this.queryId = queryId;
        }

        @Override
        public void success(String response) {
            // No host return channel for JS queries yet (see
            // registerJSQueryHandler log line); log for diagnosis.
            log("JS query #" + queryId + " success (host return channel not"
                    + " wired yet): " + response);
        }

        @Override
        public void failure(int errorCode, String errorMessage) {
            log("JS query #" + queryId + " failure " + errorCode + ": " + errorMessage);
        }
    }
}
