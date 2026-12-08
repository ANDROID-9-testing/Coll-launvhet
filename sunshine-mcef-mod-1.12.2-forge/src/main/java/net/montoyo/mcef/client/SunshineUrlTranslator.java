package net.montoyo.mcef.client;

import net.montoyo.mcef.api.ISchemeResponseData;
import net.montoyo.mcef.api.ISchemeResponseHeaders;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates URLs that Android WebView cannot load directly:
 *
 * <ul>
 *   <li>{@code mod://<modid>/<path>} (used by WebDisplays for its home
 *       and blacklisted pages, and by MCEF itself for its home page):
 *       served from the mod classpath ({@code /assets/<modid>/<path>})
 *       as an inlined data: URL, with relative src/href/url()
 *       references inlined recursively.</li>
 *   <li>{@code wd://<uuid>/<file>} (WebDisplays miniserv files): fetched
 *       by reflectively driving WebDisplays' own
 *       {@code net.montoyo.wd.client.WDScheme} handler (no compile-time
 *       dependency on WebDisplays), on a background thread, then loaded
 *       as a data: URL with relative references inlined the same way.</li>
 *   <li>Blank / about:blank: preset to YouTube (same first-power-on
 *       behaviour as the 1.21.1 Sunshine MCEF stub).</li>
 * </ul>
 * Everything else (http/https) is passed through unchanged.
 */
final class SunshineUrlTranslator {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Pattern SRC_HREF =
            Pattern.compile("(?i)\\b(src|href)(\\s*=\\s*)\"([^\"]*)\"");
    private static final Pattern URL_FN =
            Pattern.compile("(?i)url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)]*))\\s*\\)");
    private static final int MAX_INLINE_BYTES = 16 * 1024 * 1024;

    private SunshineUrlTranslator() {
    }

    private interface ResourceResolver {
        byte[] fetch(String ref);
    }

    private static class WdResult {
        byte[] data;
        String mime;
    }

    private static class CaptureHeaders implements ISchemeResponseHeaders {
        String mimeType;
        int status;
        String statusText;
        int responseLength = -1;
        String redirectUrl;

        @Override
        public void setMimeType(String mimeType) {
            this.mimeType = mimeType;
        }

        @Override
        public void setStatus(int status) {
            this.status = status;
        }

        @Override
        public void setStatusText(String statusText) {
            this.statusText = statusText;
        }

        @Override
        public void setResponseLength(int responseLength) {
            this.responseLength = responseLength;
        }

        @Override
        public void setRedirectURL(String redirectUrl) {
            this.redirectUrl = redirectUrl;
        }
    }

    private static class CaptureData implements ISchemeResponseData {
        final byte[] buffer = new byte[16384];
        int amountRead;

        @Override
        public byte[] getDataArray() {
            return buffer;
        }

        @Override
        public int getBytesToRead() {
            return buffer.length;
        }

        @Override
        public void setAmountRead(int amountRead) {
            this.amountRead = amountRead;
        }
    }

    /**
     * @return the URL to actually load in the host WebView, or null if an
     *         asynchronous wd:// fetch was started (the result is pushed
     *         to the browser when ready).
     */
    static String translate(final String url, final SunshineBrowser browser) {
        if (url == null || url.trim().isEmpty() || url.equals("about:blank")) {
            return "https://www.youtube.com";
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("mod://")) {
            return translateMod(url);
        }
        if (lower.startsWith("wd://")) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    String translated;
                    try {
                        translated = translateWd(url);
                    } catch (Throwable t) {
                        BridgeClient.logPublic("wd:// fetch failed for " + url + ": " + t);
                        translated = dataText("Sunshine MCEF: could not load " + url);
                    }
                    browser.onAsyncTranslatedUrl(translated);
                }
            }, "SunshineMCEF-WdFetch");
            thread.setDaemon(true);
            thread.start();
            return null;
        }
        return url;
    }

    private static String translateMod(String url) {
        int schemeEnd = url.indexOf("://") + 3;
        int slash = url.indexOf('/', schemeEnd);
        if (slash < 0) {
            return dataText("Sunshine MCEF: bad mod URL: " + url);
        }
        String modid = url.substring(schemeEnd, slash);
        String path = url.substring(slash + 1);
        // Montoyo's ModScheme resolves mod://<id>/<path> to
        // /assets/<id>/html/<path> (lower-cased); fall back to the
        // direct /assets/<id>/<path> layout for other mods.
        String resource = "/assets/" + modid.toLowerCase(Locale.ROOT)
                + "/html/" + path.toLowerCase(Locale.ROOT);
        byte[] data = readResource(resource);
        if (data == null) {
            String direct = "/assets/" + modid + "/" + path;
            byte[] directData = readResource(direct);
            if (directData != null) {
                resource = direct;
                data = directData;
            }
        }
        if (data == null) {
            BridgeClient.logPublic("mod:// resource not found: " + resource);
            return dataText("Sunshine MCEF: resource not found: " + url);
        }
        String mime = guessMime(path);
        if (isHtml(path, mime)) {
            String html = new String(data, UTF8);
            final String dir = resource.substring(0, resource.lastIndexOf('/') + 1);
            html = inlineRefs(html, new ResourceResolver() {
                @Override
                public byte[] fetch(String ref) {
                    String res = ref.startsWith("/")
                            ? normalizePath(ref)
                            : normalizePath(dir + ref);
                    return readResource(res);
                }
            });
            html = fixHtml(html);
            return dataUrl("text/html", html.getBytes(UTF8));
        }
        return dataUrl(mime, data);
    }

    private static String translateWd(String url) {
        WdResult result = fetchWd(url);
        if (result == null || result.data == null) {
            return dataText("Sunshine MCEF: miniserv file not found: " + url);
        }
        String mime = result.mime == null ? guessMime(url) : result.mime;
        if (isHtml(url, mime)) {
            String html = new String(result.data, UTF8);
            final String baseDir = url.substring(0, url.lastIndexOf('/') + 1);
            html = inlineRefs(html, new ResourceResolver() {
                @Override
                public byte[] fetch(String ref) {
                    String target = resolveWdRef(baseDir, ref);
                    WdResult sub = fetchWd(target);
                    return sub != null ? sub.data : null;
                }
            });
            html = fixHtml(html);
            return dataUrl("text/html", html.getBytes(UTF8));
        }
        return dataUrl(mime, result.data);
    }

    private static String resolveWdRef(String baseDir, String ref) {
        String combined;
        if (ref.startsWith("/")) {
            combined = "wd://" + ref;
        } else {
            combined = baseDir + ref;
        }
        return normalizeWdUrl(combined);
    }

    private static String normalizeWdUrl(String url) {
        int schemeEnd = url.indexOf("://") + 3;
        String prefix = url.substring(0, schemeEnd);
        String rest = url.substring(schemeEnd);
        String normalized = normalizePath("/" + rest);
        return prefix + normalized.substring(1);
    }

    private static WdResult fetchWd(String url) {
        try {
            Class<?> cls = Class.forName("net.montoyo.wd.client.WDScheme");
            Object scheme = cls.getConstructor().newInstance();
            Method process = cls.getMethod("processRequest", String.class);
            Object pre = process.invoke(scheme, url);
            if (pre == null || !"HANDLED_CONTINUE".equals(pre.toString())) {
                return null;
            }
            CaptureHeaders headers = new CaptureHeaders();
            Method getHeaders = cls.getMethod("getResponseHeaders",
                    ISchemeResponseHeaders.class);
            getHeaders.invoke(scheme, headers);
            CaptureData data = new CaptureData();
            Method read = cls.getMethod("readResponse", ISchemeResponseData.class);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            while (true) {
                data.amountRead = 0;
                read.invoke(scheme, data);
                int n = data.amountRead;
                if (n > 0) {
                    out.write(data.buffer, 0, Math.min(n, data.buffer.length));
                }
                if (n <= 0 || out.size() > MAX_INLINE_BYTES) {
                    break;
                }
            }
            WdResult result = new WdResult();
            result.data = out.toByteArray();
            result.mime = headers.mimeType;
            if ((result.mime == null || result.mime.isEmpty())
                    && headers.status >= 400) {
                result.mime = "text/html";
            }
            return result;
        } catch (Throwable t) {
            BridgeClient.logPublic("wd:// reflective fetch failed for " + url + ": " + t);
            return null;
        }
    }

    /**
     * Makes translated HTML pages lay out in the (desktop-mode) host
     * WebView correctly: ensures a viewport meta tag, and centers
     * WebDisplays' home-page cube/table with absolute positioning.
     * The original page uses {@code margin-top: 50vh} +
     * {@code translateY(-50px)}, but in an off-screen WebView the
     * layout viewport height can differ from the captured view
     * height, which pushed the rotating cube to the bottom edge
     * (mostly off-screen in release #46 screenshots).
     */
    private static String fixHtml(String html) {
        if (html == null) {
            return "";
        }
        String out = html;
        String lower = out.toLowerCase(Locale.ROOT);
        if (!lower.contains("name=\"viewport\"")
                && !lower.contains("name='viewport'")) {
            String meta = "<meta name=\"viewport\" "
                    + "content=\"width=device-width, initial-scale=1\">";
            Matcher head = Pattern.compile("(?i)<head[^>]*>").matcher(out);
            if (head.find()) {
                out = out.substring(0, head.end()) + meta + out.substring(head.end());
            } else {
                out = meta + out;
            }
        }
        String css = "<style>/* Sunshine MCEF centering fix */"
                + "#centercube{position:absolute!important;top:50%!important;"
                + "left:50%!important;margin:0!important;"
                + "transform:translate(-50%,-50%)!important}"
                + "#wd img{max-width:55vw!important;height:auto!important}</style>";
        Matcher endHead = Pattern.compile("(?i)</head\\s*>").matcher(out);
        if (endHead.find()) {
            out = out.substring(0, endHead.start()) + css + out.substring(endHead.start());
        } else {
            out = css + out;
        }
        return out;
    }

    private static String inlineRefs(String html, ResourceResolver resolver) {
        StringBuffer sb = new StringBuffer();
        Matcher m = SRC_HREF.matcher(html);
        while (m.find()) {
            String ref = m.group(3);
            String replacement = inlineOne(ref, resolver);
            if (replacement == null) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(
                        m.group(1) + m.group(2) + "\"" + replacement + "\""));
            }
        }
        m.appendTail(sb);
        html = sb.toString();

        sb = new StringBuffer();
        m = URL_FN.matcher(html);
        while (m.find()) {
            String ref = m.group(1) != null ? m.group(1)
                    : m.group(2) != null ? m.group(2) : m.group(3);
            String replacement = inlineOne(ref == null ? "" : ref.trim(), resolver);
            if (replacement == null) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(
                        "url(\"" + replacement + "\")"));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String inlineOne(String ref, ResourceResolver resolver) {
        if (ref == null) {
            return null;
        }
        String r = ref.trim();
        if (r.isEmpty() || r.startsWith("#")) {
            return null;
        }
        String lower = r.toLowerCase(Locale.ROOT);
        if (lower.startsWith("data:") || lower.startsWith("http://")
                || lower.startsWith("https://") || lower.startsWith("//")
                || lower.startsWith("javascript:") || lower.startsWith("mailto:")
                || lower.startsWith("tel:") || lower.startsWith("blob:")
                || lower.startsWith("about:") || lower.startsWith("mod://")
                || lower.startsWith("wd://")) {
            return null;
        }
        try {
            byte[] bytes = resolver.fetch(r);
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            return dataUrl(guessMime(r), bytes);
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] readResource(String resource) {
        InputStream in = null;
        try {
            in = SunshineUrlTranslator.class.getResourceAsStream(resource);
            if (in == null) {
                ClassLoader cl = Thread.currentThread().getContextClassLoader();
                if (cl != null) {
                    in = cl.getResourceAsStream(resource.substring(1));
                }
            }
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) >= 0) {
                out.write(buf, 0, read);
                if (out.size() > MAX_INLINE_BYTES) {
                    break;
                }
            }
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String normalizePath(String path) {
        Deque<String> parts = new ArrayDeque<String>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (!parts.isEmpty()) {
                    parts.removeLast();
                }
            } else {
                parts.addLast(part);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append('/').append(p);
        }
        return sb.length() == 0 ? "/" : sb.toString();
    }

    private static boolean isHtml(String pathOrUrl, String mime) {
        if (mime != null && mime.toLowerCase(Locale.ROOT).contains("html")) {
            return true;
        }
        String lower = pathOrUrl.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) {
            lower = lower.substring(0, q);
        }
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }

    private static String guessMime(String pathOrUrl) {
        String lower = pathOrUrl.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) {
            lower = lower.substring(0, q);
        }
        int dot = lower.lastIndexOf('.');
        String ext = dot >= 0 ? lower.substring(dot + 1) : "";
        if (ext.equals("html") || ext.equals("htm")) return "text/html";
        if (ext.equals("css")) return "text/css";
        if (ext.equals("js")) return "application/javascript";
        if (ext.equals("png")) return "image/png";
        if (ext.equals("jpg") || ext.equals("jpeg")) return "image/jpeg";
        if (ext.equals("gif")) return "image/gif";
        if (ext.equals("svg")) return "image/svg+xml";
        if (ext.equals("json")) return "application/json";
        if (ext.equals("txt")) return "text/plain";
        if (ext.equals("xml")) return "text/xml";
        if (ext.equals("mp4")) return "video/mp4";
        if (ext.equals("webm")) return "video/webm";
        if (ext.equals("mp3")) return "audio/mpeg";
        if (ext.equals("ogg")) return "audio/ogg";
        if (ext.equals("wav")) return "audio/wav";
        if (ext.equals("pdf")) return "application/pdf";
        if (ext.equals("ico")) return "image/x-icon";
        if (ext.equals("woff")) return "font/woff";
        if (ext.equals("woff2")) return "font/woff2";
        if (ext.equals("ttf")) return "font/ttf";
        return "application/octet-stream";
    }

    private static String dataUrl(String mime, byte[] bytes) {
        return "data:" + mime + ";base64,"
                + Base64.getEncoder().encodeToString(bytes);
    }

    private static String dataText(String message) {
        String escaped = message.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
        String html = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"></head>"
                + "<body style=\"font-family:sans-serif;background:#111;color:#eee\">"
                + "<h2>Sunshine MCEF</h2><p>" + escaped + "</p></body></html>";
        return dataUrl("text/html", html.getBytes(UTF8));
    }
}
