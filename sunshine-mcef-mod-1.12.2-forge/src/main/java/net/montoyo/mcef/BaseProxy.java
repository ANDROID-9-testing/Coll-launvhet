package net.montoyo.mcef;

import net.montoyo.mcef.api.API;
import net.montoyo.mcef.api.IBrowser;
import net.montoyo.mcef.api.IDisplayHandler;
import net.montoyo.mcef.api.IJSQueryHandler;
import net.montoyo.mcef.api.IScheme;

import java.net.IDN;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side proxy: holds the shared handler/scheme registries and
 * provides the implementation-independent API behaviour (punycode,
 * mime types) used on both sides. Creating browsers is client-only;
 * the client subclass ({@code net.montoyo.mcef.client.ClientProxy})
 * overrides it with the Sunshine WebView bridge.
 *
 * <p>This class deliberately references no Minecraft or LWJGL classes
 * so it is safe to load on a dedicated server, and so the whole mod can
 * be compiled without Minecraft classes (Forge/LWJGL/Java only) and
 * therefore needs no SRG reobfuscation step.
 */
public class BaseProxy implements API {

    protected final List<IDisplayHandler> displayHandlers =
            Collections.synchronizedList(new ArrayList<IDisplayHandler>());
    protected volatile IJSQueryHandler jsQueryHandler;
    protected final Map<String, Class<? extends IScheme>> schemes =
            new ConcurrentHashMap<String, Class<? extends IScheme>>();

    public BaseProxy() {
    }

    public static void log(String message) {
        System.out.println("[SunshineMCEF] " + message);
    }

    public void onPreInit() {
    }

    public void onInit() {
        log("MCEF (Sunshine WebView) running on server side; browsers are client-only.");
    }

    public void onShutdown() {
    }

    @Override
    public IBrowser createBrowser(String url, boolean transparent) {
        log("API.createBrowser() called on the server side; returning null.");
        return null;
    }

    @Override
    public IBrowser createBrowser(String url) {
        return createBrowser(url, false);
    }

    @Override
    public void registerDisplayHandler(IDisplayHandler handler) {
        if (handler != null && !displayHandlers.contains(handler)) {
            displayHandlers.add(handler);
        }
    }

    @Override
    public boolean isVirtual() {
        return true;
    }

    @Override
    public void openExampleBrowser(String url) {
        log("openExampleBrowser() on the server side; ignoring: " + url);
    }

    @Override
    public void registerJSQueryHandler(IJSQueryHandler handler) {
        this.jsQueryHandler = handler;
    }

    @Override
    public String mimeTypeFromExtension(String ext) {
        if (ext == null) {
            return null;
        }
        String e = ext.toLowerCase(Locale.ROOT);
        if (e.equals("html") || e.equals("htm")) return "text/html";
        if (e.equals("css")) return "text/css";
        if (e.equals("js")) return "application/javascript";
        if (e.equals("png")) return "image/png";
        if (e.equals("jpg") || e.equals("jpeg")) return "image/jpeg";
        if (e.equals("gif")) return "image/gif";
        if (e.equals("svg")) return "image/svg+xml";
        if (e.equals("json")) return "application/json";
        if (e.equals("txt")) return "text/plain";
        if (e.equals("xml")) return "text/xml";
        if (e.equals("mp4")) return "video/mp4";
        if (e.equals("webm")) return "video/webm";
        if (e.equals("mp3")) return "audio/mpeg";
        if (e.equals("ogg")) return "audio/ogg";
        if (e.equals("wav")) return "audio/wav";
        if (e.equals("pdf")) return "application/pdf";
        if (e.equals("ico")) return "image/x-icon";
        if (e.equals("woff")) return "font/woff";
        if (e.equals("woff2")) return "font/woff2";
        if (e.equals("ttf")) return "font/ttf";
        return null;
    }

    @Override
    public void registerScheme(String name, Class<? extends IScheme> schemeClass,
                               boolean std, boolean local, boolean displayIsolated,
                               boolean secure, boolean corsEnabled,
                               boolean cspBypassing, boolean fetchEnabled) {
        if (name != null && schemeClass != null) {
            schemes.put(name.toLowerCase(Locale.ROOT), schemeClass);
        }
    }

    @Override
    public boolean isSchemeRegistered(String name) {
        return name != null && schemes.containsKey(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public String punycode(String url) {
        if (url == null) {
            return null;
        }
        int protoEnd = url.indexOf("://");
        int hostStart = protoEnd < 0 ? 0 : protoEnd + 3;
        int hostEnd = url.length();
        for (int i = hostStart; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                hostEnd = i;
                break;
            }
        }
        String authority = url.substring(hostStart, hostEnd);
        String userinfo = "";
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            userinfo = authority.substring(0, at + 1);
            authority = authority.substring(at + 1);
        }
        String port = "";
        int colon = authority.lastIndexOf(':');
        if (colon >= 0 && authority.indexOf(']') < colon) {
            String maybePort = authority.substring(colon + 1);
            boolean digits = !maybePort.isEmpty();
            for (int i = 0; i < maybePort.length(); i++) {
                if (!Character.isDigit(maybePort.charAt(i))) {
                    digits = false;
                    break;
                }
            }
            if (digits) {
                port = authority.substring(colon);
                authority = authority.substring(0, colon);
            }
        }
        boolean needsTransform = false;
        for (int i = 0; i < authority.length(); i++) {
            if (authority.charAt(i) >= 128) {
                needsTransform = true;
                break;
            }
        }
        if (!needsTransform) {
            return url;
        }
        String[] parts = authority.split("\\.", -1);
        StringBuilder sb = new StringBuilder();
        sb.append(url, 0, hostStart);
        sb.append(userinfo);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append('.');
            }
            String label = parts[i];
            boolean labelNeeds = false;
            for (int j = 0; j < label.length(); j++) {
                if (label.charAt(j) >= 128) {
                    labelNeeds = true;
                    break;
                }
            }
            if (labelNeeds) {
                try {
                    sb.append(IDN.toASCII(label, IDN.ALLOW_UNASSIGNED));
                } catch (Throwable t) {
                    sb.append(label);
                }
            } else {
                sb.append(label);
            }
        }
        sb.append(port);
        sb.append(url.substring(hostEnd));
        return sb.toString();
    }
}
