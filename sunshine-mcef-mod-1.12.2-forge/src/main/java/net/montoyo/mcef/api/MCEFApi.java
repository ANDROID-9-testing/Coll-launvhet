package net.montoyo.mcef.api;

import net.minecraftforge.fml.common.Loader;

/**
 * Lookup used by dependent mods (WebDisplays calls
 * {@code MCEFApi.getAPI()} in its client pre-init). Mirrors the original
 * MCEF 1.11 behaviour: reflectively read {@code net.montoyo.mcef.MCEF.PROXY}.
 */
public class MCEFApi {

    public MCEFApi() {
    }

    public static API getAPI() {
        try {
            Class<?> clazz = Class.forName("net.montoyo.mcef.MCEF");
            Object proxy = clazz.getField("PROXY").get(null);
            return (API) proxy;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    public static boolean isMCEFLoaded() {
        return Loader.isModLoaded("mcef");
    }
}
