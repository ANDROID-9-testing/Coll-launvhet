package com.cinemamod.mcef.listeners;

/**
 * Cursor-change callback for MCEF browsers. The Sunshine WebView backend
 * does not drive the in-game cursor from page hover state yet, so registered
 * listeners are stored but not invoked (same net effect as WebDisplays'
 * own disable-cursor proxy).
 */
public interface MCEFCursorChangeListener {
    void onCursorChanged(int cursor);
}
