package com.sunshine.webdisplay.client;

import com.sunshine.webdisplay.WebDisplayBlock;
import com.sunshine.webdisplay.WebDisplayBlockEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;

/**
 * Draws the current WebView capture on the south (+Z) face of the display
 * block. If Android/WebView is unavailable (desktop), nothing is drawn and
 * only the dark block model is visible.
 */
public class WebDisplayBlockEntityRenderer implements BlockEntityRenderer<WebDisplayBlockEntity> {

    @Override
    public void render(WebDisplayBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light, int overlay) {
        Identifier texture = AndroidWebViewManager.getTexture(entity.getUrl());
        if (texture == null) return;

        float w = 0.84f;
        float h = 0.47f;
        matrices.push();
        matrices.translate(0.5, 0.5, 0.5);
        Direction facing = entity.getCachedState().get(WebDisplayBlock.FACING);
        float yaw = switch (facing) {
            case NORTH -> 180f;
            case EAST -> 270f;
            case WEST -> 90f;
            default -> 0f;
        };
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yaw));
        matrices.translate(0, 0, 0.5015);
        VertexConsumer consumer = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        MatrixStack.Entry entry = matrices.peek();
        consumer.vertex(entry, -w / 2, h / 2, 0).color(255, 255, 255, 255).texture(0, 1).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, w / 2, h / 2, 0).color(255, 255, 255, 255).texture(1, 1).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, w / 2, -h / 2, 0).color(255, 255, 255, 255).texture(1, 0).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        consumer.vertex(entry, -w / 2, -h / 2, 0).color(255, 255, 255, 255).texture(0, 0).overlay(overlay).light(light).normal(entry, 0, 0, 1);
        matrices.pop();
    }
}
