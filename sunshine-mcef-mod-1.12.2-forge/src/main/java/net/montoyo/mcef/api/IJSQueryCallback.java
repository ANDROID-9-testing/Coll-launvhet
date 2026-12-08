package net.montoyo.mcef.api;

public interface IJSQueryCallback {
    void success(String response);

    void failure(int errorCode, String errorMessage);
}
