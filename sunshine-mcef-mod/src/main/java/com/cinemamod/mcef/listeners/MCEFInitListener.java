package com.cinemamod.mcef.listeners;

/**
 * Callback for {@code MCEF.scheduleForInit}. The WebDisplays mod registers a
 * proxy of this interface and waits for {@link #onInit(boolean)}.
 */
public interface MCEFInitListener {
    void onInit(boolean success);
}
