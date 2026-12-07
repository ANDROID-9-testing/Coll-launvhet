package com.sunshine.webdisplay.client;

import com.sunshine.webdisplay.WebDisplayBlockEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/**
 * Draws the current WebView capture on the south (+Z) face of the display
 * block. If Android/WebView is unavailable (desktop), nothing is drawn and
 * only the dark block model is visible.
 */
public class WebDisplayBlockEntityRenderer implements BlockEntityRenderer<WebDisplayBlockEntity> {

    public WebDisplayBlockEntityRenderer(BlockEntityRenderDispatcher dispatcher) {
        // Dispatcher not needed for this simple textured quad renderer.
    }

    @Override
    public void render(WebDisplayBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light, int overlay) {
        Identifier texture = AndroidWebViewManager.getTexture(entity.getUrl());
        if (texture == null) return;

        float w = 0.84f;
        float h = 0.47f;
        matrices.push();
        matrices.translate(0.5, 0.5, 0.5015);
        VertexConsumer consumer = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        MatrixStack.Entry entry = matrices.peek();
        consumer.vertex(entry, -w / 2, h / 2, 0).color(255, 255, 255, 255).texture(0, 1).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, w / 2, h / 2, 0).color(255, 255, 255, 255).texture(1, 1).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, w / 2, -h / 2, 0).color(255, 255, 255, 255).texture(1, 0).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, -w / 2, -h / 2, 0).color(255, 255, 255, 255).texture(0, 0).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        matrices.pop();
    }
}
