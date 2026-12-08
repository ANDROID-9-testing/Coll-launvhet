package net.montoyo.mcef;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

import javax.net.ssl.SSLSocketFactory;

/**
 * Drop-in replacement for Montoyo's MCEF mod (modid {@code mcef}) for
 * Minecraft 1.12.2 Forge. WebDisplays declares
 * {@code required-after:mcef@[1.0,2.0)}, so this mod keeps the same
 * modid and a compatible version, but browsers are rendered by the
 * Android System WebView inside Sunshine Launcher (via the loopback
 * bridge on port 17864) instead of a downloaded Chromium/CEF runtime.
 *
 * <p>Do not install the real MCEF mod (or a WebDroid mcef provider) at
 * the same time: two mods with modid {@code mcef} conflict.
 */
@Mod(modid = "mcef", name = "MCEF (Sunshine WebView)", version = "1.12.2-1.11")
public class MCEF {

    public static final String VERSION = "1.12.2-1.11";

    // Compatibility fields other MCEF consumers may reference. The
    // CEF-related ones are inert: there is no CEF runtime in this backend.
    public static boolean ENABLE_EXAMPLE = false;
    public static boolean SKIP_UPDATES = true;
    public static boolean WARN_UPDATES = false;
    public static boolean USE_FORGE_SPLASH = false;
    public static String FORCE_MIRROR = "";
    public static String HOME_PAGE = "https://www.youtube.com";
    public static String[] CEF_ARGS = new String[0];
    public static boolean CHECK_VRAM_LEAK = false;
    public static SSLSocketFactory SSL_SOCKET_FACTORY = null;
    public static boolean SHUTDOWN_JCEF = false;
    public static boolean SECURE_MIRRORS_ONLY = true;

    @Mod.Instance("mcef")
    public static MCEF INSTANCE;

    @SidedProxy(
            clientSide = "net.montoyo.mcef.client.ClientProxy",
            serverSide = "net.montoyo.mcef.BaseProxy")
    public static BaseProxy PROXY;

    public MCEF() {
    }

    @Mod.EventHandler
    public void onPreInit(FMLPreInitializationEvent event) {
        if (PROXY != null) {
            PROXY.onPreInit();
        }
    }

    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        if (PROXY != null) {
            PROXY.onInit();
        }
    }

    public static void onMinecraftShutdown() {
        if (PROXY != null) {
            PROXY.onShutdown();
        }
    }
}
