package com.sunshine.webdisplay;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;

/**
 * Holds the URL shown by one display block. Deliberately minimal for the
 * first version: in-memory only (no NBT persistence yet), which keeps this
 * compatible across mappings. Right-clicking the block cycles preset URLs.
 */
public class WebDisplayBlockEntity extends BlockEntity {
    public static final String[] PRESET_URLS = {
            "https://www.youtube.com",
            "https://example.com",
            "https://www.minecraft.net",
            "https://www.google.com"
    };

    private String url = PRESET_URLS[0];

    public WebDisplayBlockEntity(BlockPos pos, BlockState state) {
        super(SunshineWebDisplayMod.WEB_DISPLAY_BE_TYPE, pos, state);
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
        markDirty();
    }

    public void cycleUrl() {
        int index = 0;
        for (int i = 0; i < PRESET_URLS.length; i++) {
            if (PRESET_URLS[i].equals(url)) {
                index = i;
                break;
            }
        }
        setUrl(PRESET_URLS[(index + 1) % PRESET_URLS.length]);
    }
}
