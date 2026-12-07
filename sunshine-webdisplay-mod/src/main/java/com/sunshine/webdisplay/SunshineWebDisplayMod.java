package com.sunshine.webdisplay;

import net.fabricmc.api.ModInitializer;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntityType;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * Sunshine WebDisplay (common side): registers the display block and its
 * block entity. The actual web rendering lives in the client-only
 * AndroidWebViewManager, which drives the Android System WebView from
 * inside the Sunshine Launcher process — no Chromium/CEF runtime needed.
 */
public class SunshineWebDisplayMod implements ModInitializer {
    public static final String MOD_ID = "sunshine_webdisplay";

    public static final Block WEB_DISPLAY_BLOCK = Registry.register(
            Registries.BLOCK,
            Identifier.of(MOD_ID, "web_display"),
            new WebDisplayBlock(AbstractBlock.Settings.create().strength(1.5f).nonOpaque()));

    public static final BlockEntityType<WebDisplayBlockEntity> WEB_DISPLAY_BE_TYPE = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            Identifier.of(MOD_ID, "web_display"),
            BlockEntityType.Builder.create(WebDisplayBlockEntity::new, WEB_DISPLAY_BLOCK).build());

    @Override
    public void onInitialize() {
        Registry.register(
                Registries.ITEM,
                Identifier.of(MOD_ID, "web_display"),
                new BlockItem(WEB_DISPLAY_BLOCK, new Item.Settings()));

        // Without this the block only exists via commands/recipes and is
        // missing from the creative inventory entirely.
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL)
                .register(entries -> entries.add(WEB_DISPLAY_BLOCK));
    }
}
