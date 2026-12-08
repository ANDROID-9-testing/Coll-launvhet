package net.montoyo.mcef.api;

/**
 * One web view. Method signatures are identical to Montoyo MCEF 1.11;
 * key codes passed to the key methods are LWJGL2 key codes.
 */
public interface IBrowser {

    void close();

    void resize(int width, int height);

    void draw(double x1, double y1, double x2, double y2);

    int getTextureID();

    void injectMouseMove(int x, int y, int mods, boolean left);

    void injectMouseButton(int x, int y, int mods, int btn, boolean pressed, int clickCount);

    void injectKeyTyped(char character, int mods);

    void injectKeyPressedByKeyCode(int keyCode, char character, int mods);

    void injectKeyReleasedByKeyCode(int keyCode, char character, int mods);

    void injectMouseWheel(int x, int y, int mods, int amount, int rot);

    void runJS(String script, String frame);

    void loadURL(String url);

    void goBack();

    void goForward();

    String getURL();

    void visitSource(IStringVisitor visitor);

    boolean isPageLoading();
}
