package com.sunshine.webdisplay.client;

import com.sunshine.webdisplay.SunshineWebDisplayMod;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.render.block.entity.BlockEntityRenderers;

public class SunshineWebDisplayClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BlockEntityRenderers.register(
                SunshineWebDisplayMod.WEB_DISPLAY_BE_TYPE,
                WebDisplayBlockEntityRenderer::new);
    }
}
