package com.termux.sky.plugin_parser;

public class ChannelModel {
    public String id = "";
    public String tvgName = "";
    public String name = "";
    public String logo = "";
    public String group = "";
    public String language = "";
    public String type = "";
    public String url = "";

    // DRM & Header properties
    public String licenseType = "";
    public String licenseKey = "";
    public String manifestType = "";
    public String userAgent = "";
    public String cookie = "";

    public boolean isFavorite = false;
    public String originPort;

    // Catchup properties
    public String catchup = "";
    public String catchupDays = "";
    public String catchupSource = "";

    public boolean hasCatchup() {
        return (catchupSource != null && !catchupSource.trim().isEmpty())
                || (catchup != null && !catchup.trim().isEmpty() && !"null".equalsIgnoreCase(catchup.trim()));
    }
}
