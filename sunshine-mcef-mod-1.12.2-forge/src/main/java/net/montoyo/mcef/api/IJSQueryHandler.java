package net.montoyo.mcef.api;

public interface IJSQueryHandler {
    boolean handleQuery(IBrowser browser, long queryId, String query,
                        boolean persistent, IJSQueryCallback callback);

    void cancelQuery(IBrowser browser, long queryId);
}
