package net.montoyo.mcef.api;

public interface IDisplayHandler {
    void onAddressChange(IBrowser browser, String url);

    void onTitleChange(IBrowser browser, String title);

    void onTooltip(IBrowser browser, String text);

    void onStatusMessage(IBrowser browser, String value);
}
