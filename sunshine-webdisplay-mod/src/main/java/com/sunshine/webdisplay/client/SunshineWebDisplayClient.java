package com.sunshine.webdisplay.client;

import com.sunshine.webdisplay.SunshineWebDisplayMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;

public class SunshineWebDisplayClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockEntityRendererRegistry.register(
                SunshineWebDisplayMod.WEB_DISPLAY_BE_TYPE,
                context -> new WebDisplayBlockEntityRenderer());
    }
}
