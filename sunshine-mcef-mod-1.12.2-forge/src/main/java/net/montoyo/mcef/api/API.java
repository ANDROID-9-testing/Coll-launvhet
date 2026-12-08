package net.montoyo.mcef.api;

/**
 * API-compatible (signatures identical to Montoyo MCEF 1.11 for
 * Minecraft 1.12.2) entry point used by mods such as WebDisplays.
 * The Sunshine implementation renders browsers through Android System
 * WebView in the Sunshine Launcher host process instead of Chromium/CEF.
 */
public interface API {

    IBrowser createBrowser(String url, boolean transparent);

    IBrowser createBrowser(String url);

    void registerDisplayHandler(IDisplayHandler handler);

    void registerJSQueryHandler(IJSQueryHandler handler);

    boolean isVirtual();

    void openExampleBrowser(String url);

    String mimeTypeFromExtension(String ext);

    void registerScheme(String name, Class<? extends IScheme> schemeClass,
                        boolean std, boolean local, boolean displayIsolated,
                        boolean secure, boolean corsEnabled,
                        boolean cspBypassing, boolean fetchEnabled);

    boolean isSchemeRegistered(String name);

    String punycode(String url);
}
