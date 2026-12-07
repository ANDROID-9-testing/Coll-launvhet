package com.cinemamod.mcef.browser;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Reflective client for the Sunshine Launcher host bridge
 * ({@code net.kdt.pojavlaunch.webview.WebDisplayBridge}). Everything is
 * reflective so this mod compiles and loads on desktop too — outside
 * Sunshine Launcher the bridge class is simply absent and every call
 * becomes a no-op (browser id -1).
 */
public final class BridgeClient {
    private static final String BRIDGE_CLASS = "net.kdt.pojavlaunch.webview.WebDisplayBridge";
    private static final Map<String, Method> METHODS = new HashMap<>();

    private static boolean checked;
    private static boolean available;
    private static Class<?> bridgeClass;

    private BridgeClient() {
    }

    public static boolean isAvailable() {
        if (!checked) {
            checked = true;
            try {
                bridgeClass = Class.forName(BRIDGE_CLASS);
                available = true;
            } catch (Throwable ignored) {
                available = false;
            }
        }
        return available;
    }

    private static Method method(String key, String name, Class<?>... paramTypes) {
        if (!isAvailable()) return null;
        Method method = METHODS.get(key);
        if (method == null) {
            try {
                method = bridgeClass.getMethod(name, paramTypes);
                METHODS.put(key, method);
            } catch (Throwable ignored) {
                available = false;
                return null;
            }
        }
        return method;
    }

    private static Object invoke(Method method, Object... args) {
        if (method == null) return null;
        try {
            return method.invoke(null, args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int createBrowser(int width, int height) {
        Method m = method("createBrowser", "createBrowser", int.class, int.class);
        Object result = invoke(m, width, height);
        return result instanceof Number ? ((Number) result).intValue() : -1;
    }

    public static void loadUrl(int id, String url) {
        invoke(method("loadUrl", "loadUrl", int.class, String.class), id, url);
    }

    public static void destroyBrowser(int id) {
        invoke(method("destroyBrowser", "destroyBrowser", int.class), id);
    }

    public static void resizeBrowser(int id, int width, int height) {
        invoke(method("resizeBrowser", "resizeBrowser", int.class, int.class, int.class), id, width, height);
    }

    public static void dispatchMouseMove(int id, int x, int y) {
        invoke(method("dispatchMouseMove", "dispatchMouseMove", int.class, int.class, int.class), id, x, y);
    }

    public static void dispatchMousePress(int id, int x, int y, int button) {
        invoke(method("dispatchMousePress", "dispatchMousePress", int.class, int.class, int.class, int.class), id, x, y, button);
    }

    public static void dispatchMouseRelease(int id, int x, int y, int button) {
        invoke(method("dispatchMouseRelease", "dispatchMouseRelease", int.class, int.class, int.class, int.class), id, x, y, button);
    }

    public static void dispatchMouseWheel(int id, int x, int y, double deltaY) {
        invoke(method("dispatchMouseWheel", "dispatchMouseWheel", int.class, int.class, int.class, double.class), id, x, y, deltaY);
    }

    public static void dispatchKeyPress(int id, int vkKeyCode, int scanCode, int modifiers) {
        invoke(method("dispatchKeyPress", "dispatchKeyPress", int.class, int.class, int.class, int.class), id, vkKeyCode, scanCode, modifiers);
    }

    public static void dispatchKeyRelease(int id, int vkKeyCode, int scanCode, int modifiers) {
        invoke(method("dispatchKeyRelease", "dispatchKeyRelease", int.class, int.class, int.class, int.class), id, vkKeyCode, scanCode, modifiers);
    }

    public static void dispatchKeyTyped(int id, char character) {
        invoke(method("dispatchKeyTyped", "dispatchKeyTyped", int.class, char.class), id, character);
    }

    public static int[] getPixels(int id) {
        Object result = invoke(method("getPixels", "getPixels", int.class), id);
        return result instanceof int[] ? (int[]) result : null;
    }

    public static long getFrameVersion(int id) {
        Object result = invoke(method("getFrameVersion", "getFrameVersion", int.class), id);
        return result instanceof Number ? ((Number) result).longValue() : 0L;
    }
}
