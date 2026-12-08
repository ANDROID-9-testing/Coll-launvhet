package net.montoyo.mcef.api;

public interface ISchemeResponseHeaders {
    void setMimeType(String mimeType);

    void setStatus(int status);

    void setStatusText(String statusText);

    void setResponseLength(int responseLength);

    void setRedirectURL(String redirectUrl);
}
