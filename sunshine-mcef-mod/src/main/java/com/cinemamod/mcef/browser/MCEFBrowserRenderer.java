package com.cinemamod.mcef.browser;

import com.cinemamod.mcef.MCEFBrowser;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.ByteBuffer;

/**
 * Owns the GL texture that holds the latest captured WebView frame and
 * uploads new frames (from the launcher bridge) on demand. Called from
 * WebDisplays' renderer via {@code getTextureID()} on the render thread.
 */
public class MCEFBrowserRenderer {
    private final MCEFBrowser browser;
    private int glTextureId;
    private long lastUploadedFrame = -1;
    private boolean loggedWaiting;
    private boolean loggedFirstUpload;

    public MCEFBrowserRenderer(MCEFBrowser browser) {
        this.browser = browser;
    }

    public int getTextureID() {
        if (browser.bridgeId < 0) return 0;
        if (glTextureId == 0) {
            glTextureId = GL11.glGenTextures();
        }
        long frameVersion = BridgeClient.getFrameVersion(browser.bridgeId);
        if (frameVersion != lastUploadedFrame) {
            int frameWidth = BridgeClient.getFrameWidth(browser.bridgeId);
            int frameHeight = BridgeClient.getFrameHeight(browser.bridgeId);
            int[] pixels = BridgeClient.getPixels(browser.bridgeId);
            if (pixels != null && frameWidth > 0 && pixels.length == frameWidth * frameHeight) {
                uploadFrame(pixels, frameWidth, frameHeight);
                lastUploadedFrame = frameVersion;
                if (!loggedFirstUpload) {
                    loggedFirstUpload = true;
                    System.out.println("[SunshineMCEF] Uploaded first frame to GL texture "
                            + frameWidth + "x" + frameHeight + " (browser #" + browser.bridgeId + ")");
                }
            } else if (!loggedWaiting) {
                loggedWaiting = true;
                System.out.println("[SunshineMCEF] Waiting for first frame from host (browser #" + browser.bridgeId + ")");
            }
        }
        return glTextureId;
    }

    private void uploadFrame(int[] argbPixels, int width, int height) {
        ByteBuffer rgba = BufferUtils.createByteBuffer(width * height * 4);
        // WebView captures are top-left origin; GL textures are bottom-left,
        // so upload rows bottom-to-top.
        for (int y = height - 1; y >= 0; y--) {
            for (int x = 0; x < width; x++) {
                int argb = argbPixels[y * width + x];
                rgba.put((byte) (argb >>> 16));
                rgba.put((byte) (argb >>> 8));
                rgba.put((byte) argb);
                rgba.put((byte) (argb >>> 24));
            }
        }
        rgba.flip();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTextureId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        // Lets WebDisplays' PixelStoreResetMixin run its post-paint reset.
        browser.onPaint();
    }
}
