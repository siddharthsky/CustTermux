package com.termux.sky.plugin_parser;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class M3UParser {

    /**
     * Parses M3U content and extracts metadata, DRM info, cookies, and stream URLs.
     */
    public static List<ChannelModel> parse(String content) {
        List<ChannelModel> channels = new ArrayList<>();
        if (content == null || content.trim().isEmpty()) {
            return channels;
        }

        String[] lines = content.split("\\r?\\n");

        ChannelModel current = new ChannelModel();

        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("#EXTINF")) {
                if (line.contains(",")) {
                    current.name = line.substring(line.lastIndexOf(",") + 1).trim();
                }
                current.id = getAttribute(line, "tvg-id");
                current.tvgName = getAttribute(line, "tvg-name");
                current.logo = getAttribute(line, "tvg-logo");
                current.group = getAttribute(line, "group-title");
                current.language = getAttribute(line, "tvg-language");
                current.type = getAttribute(line, "tvg-type");
                current.catchup = getAttribute(line, "catchup");
                current.catchupDays = getAttribute(line, "catchup-days");
                current.catchupSource = getAttribute(line, "catchup-source");
            } else if (line.startsWith("#KODIPROP:inputstream.adaptive.license_type")) {
                current.licenseType = getValue(line);
//            } else if (line.startsWith("#KODIPROP:inputstream.adaptive.license_key")) {
//                current.licenseKey = getValue(line);
            } else if (line.startsWith("#KODIPROP:inputstream.adaptive.license_key")) {
            String rawKey = getValue(line);
            if (rawKey.contains("|")) {
                current.licenseKey = rawKey.substring(0, rawKey.indexOf("|")).trim();
            } else {
                current.licenseKey = rawKey;
            }
            } else if (line.startsWith("#KODIPROP:inputstream.adaptive.manifest_type")) {
                current.manifestType = getValue(line);
            } else if (line.startsWith("#EXTVLCOPT:http-user-agent")) {
                current.userAgent = getValue(line);
            } else if (line.startsWith("#EXTVLCOPT:http-cookie")) {
                current.cookie = getValue(line);
            } else if (!line.startsWith("#") && (line.startsWith("http") || line.startsWith("https"))) {
                current.url = line;

                if (line.contains("|")) {
                    String[] parts = line.split("\\|");

                    for (int i = 1; i < parts.length; i++) {
                        String part = parts[i].trim();
                        if (part.toLowerCase().startsWith("cookie=")) {
                            current.cookie = part.substring(7);
                        } else if (part.toLowerCase().startsWith("user-agent=")) {
                            current.userAgent = part.substring(11);
                        }
                    }
                }

                channels.add(current);

                current = new ChannelModel();
            }
        }
        return channels;
    }

    private static String getValue(String line) {
        if (line.contains("=")) {
            return line.substring(line.indexOf("=") + 1).trim();
        }
        return "";
    }

    private static String getAttribute(String line, String key) {
        Pattern pattern = Pattern.compile(key + "=(?:\"([^\"]*)\"|([^\\s,]+))");
        Matcher matcher = pattern.matcher(line);
        if (matcher.find()) {
            String val = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return val != null ? val.trim() : "";
        }
        return "";
    }

    public static List<String> extractEpgUrls(String content) {
        List<String> urls = new ArrayList<>();
        if (content == null || content.isEmpty()) return urls;

        Pattern pattern = Pattern.compile("(?:x-tvg-url|url-tvg)=(?:\"([^\"]+)\"|([^\\s,]+))", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            String raw = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (raw != null) {
                for (String part : raw.split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty() && !urls.contains(trimmed)) {
                        urls.add(trimmed);
                    }
                }
            }
        }
        return urls;
    }

    public static void saveEpgUrls(Context context, String port, List<String> urls) {
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        if (urls == null || urls.isEmpty()) {
            prefs.edit().remove("epg_urls").apply();
        } else {
            prefs.edit().putString("epg_urls", android.text.TextUtils.join(",", urls)).apply();
        }
    }

    public static List<String> getEpgUrls(Context context, String port) {
        List<String> urls = new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        String raw = prefs.getString("epg_urls", "");
        if (raw != null && !raw.trim().isEmpty()) {
            for (String part : raw.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    urls.add(trimmed);
                }
            }
        }
        return urls;
    }

    public static class CustomEpgItem {
        public String url;
        public boolean enabled;

        public CustomEpgItem(String url, boolean enabled) {
            this.url = url;
            this.enabled = enabled;
        }
    }

    public static boolean isBuiltInEpgDisabled(Context context, String port) {
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        return prefs.getBoolean("builtin_epg_disabled", false);
    }

    public static void setBuiltInEpgDisabled(Context context, String port, boolean disabled) {
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        prefs.edit().putBoolean("builtin_epg_disabled", disabled).apply();
    }

    public static List<CustomEpgItem> getCustomEpgItems(Context context, String port) {
        List<CustomEpgItem> list = new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        String raw = prefs.getString("custom_epg_items_json", "");
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                org.json.JSONArray array = new org.json.JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    org.json.JSONObject obj = array.optJSONObject(i);
                    if (obj != null) {
                        String url = obj.optString("url", "").trim();
                        boolean enabled = obj.optBoolean("enabled", true);
                        if (!url.isEmpty()) {
                            list.add(new CustomEpgItem(url, enabled));
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return list;
    }

    public static void saveCustomEpgItems(Context context, String port, List<CustomEpgItem> items) {
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        if (items == null || items.isEmpty()) {
            prefs.edit().remove("custom_epg_items_json").apply();
            return;
        }
        org.json.JSONArray array = new org.json.JSONArray();
        for (CustomEpgItem item : items) {
            if (item.url != null && !item.url.trim().isEmpty()) {
                try {
                    org.json.JSONObject obj = new org.json.JSONObject();
                    obj.put("url", item.url.trim());
                    obj.put("enabled", item.enabled);
                    array.put(obj);
                } catch (Exception ignored) {}
            }
        }
        prefs.edit().putString("custom_epg_items_json", array.toString()).apply();
    }

    public static List<String> getAllActiveEpgUrls(Context context, String port) {
        List<String> activeUrls = new ArrayList<>();

        if (!isBuiltInEpgDisabled(context, port)) {
            List<String> builtin = getEpgUrls(context, port);
            if (builtin != null) {
                for (String u : builtin) {
                    if (u != null && !u.trim().isEmpty() && !activeUrls.contains(u.trim())) {
                        activeUrls.add(u.trim());
                    }
                }
            }
        }

        List<CustomEpgItem> customItems = getCustomEpgItems(context, port);
        for (CustomEpgItem item : customItems) {
            if (item.enabled && item.url != null && !item.url.trim().isEmpty()) {
                String trimmed = item.url.trim();
                if (!activeUrls.contains(trimmed)) {
                    activeUrls.add(trimmed);
                }
            }
        }

        return activeUrls;
    }

    // ==========================================
    // SHAREDPREFERENCES
    // ==========================================

    private static final java.util.concurrent.ConcurrentHashMap<String, List<ChannelModel>> memoryCache = new java.util.concurrent.ConcurrentHashMap<>();

    public static final int CURRENT_CACHE_VERSION = 2;

    public static void checkAndMigrateCacheIfNeeded(Context context) {
        if (context == null) return;
        SharedPreferences globalPrefs = context.getSharedPreferences("m3u_parser_global", Context.MODE_PRIVATE);
        int version = globalPrefs.getInt("cache_version", 0);
        if (version < CURRENT_CACHE_VERSION) {
            clearMemoryCache();
            File cacheDir = context.getCacheDir();
            if (cacheDir != null && cacheDir.exists()) {
                File[] files = cacheDir.listFiles((dir, name) -> name.startsWith("playlist_") && name.endsWith(".json"));
                if (files != null) {
                    for (File f : files) {
                        try {
                            f.delete();
                        } catch (Exception ignored) {}
                    }
                }
            }
            globalPrefs.edit().putInt("cache_version", CURRENT_CACHE_VERSION).apply();
            try {
                com.termux.sky.TxUtils.updateAllPlaylistsInBackground(context);
            } catch (Exception e) {
                Log.e("M3UParser", "Error triggering background update during cache migration", e);
            }
        }
    }

    public static void clearMemoryCache() {
        memoryCache.clear();
    }

    public static void saveToPrefs(Context context, String port, List<ChannelModel> channels) {
        if (channels == null || channels.isEmpty()) {
            if (existsInPrefs(context, port)) {
                Log.w("M3UParser", "Not overwriting existing valid prefs/cache with empty channels for port " + port);
                return;
            }
        }
        if (channels == null) channels = new ArrayList<>();

        if (existsInPrefs(context, port)) {
            List<ChannelModel> existing = getFromPrefs(context, port);
            if (existing != null && !existing.isEmpty()) {
                java.util.Set<String> favUrls = new java.util.HashSet<>();
                java.util.Set<String> favIds = new java.util.HashSet<>();
                java.util.Set<String> favNames = new java.util.HashSet<>();
                for (ChannelModel oldCh : existing) {
                    if (oldCh.isFavorite) {
                        if (oldCh.url != null && !oldCh.url.isEmpty()) favUrls.add(oldCh.url);
                        if (oldCh.id != null && !oldCh.id.isEmpty()) favIds.add(oldCh.id);
                        if (oldCh.name != null && !oldCh.name.isEmpty()) favNames.add(oldCh.name);
                    }
                }
                for (ChannelModel newCh : channels) {
                    if (!newCh.isFavorite) {
                        if ((newCh.url != null && favUrls.contains(newCh.url)) ||
                            (newCh.id != null && !newCh.id.isEmpty() && favIds.contains(newCh.id)) ||
                            (newCh.name != null && !newCh.name.isEmpty() && favNames.contains(newCh.name))) {
                            newCh.isFavorite = true;
                        }
                    }
                }
            }
        }

        saveToCache(context, port, channels);
        memoryCache.put(port, new ArrayList<>(channels));

        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();

        editor.putInt("count", channels.size());
        editor.apply();
    }

    public static boolean existsInPrefs(Context context, String port) {
        if (memoryCache.containsKey(port) && memoryCache.get(port) != null && !memoryCache.get(port).isEmpty()) {
            return true;
        }
        if (existsInCache(context, port)) {
            List<ChannelModel> fromDisk = getFromCache(context, port);
            if (fromDisk != null && !fromDisk.isEmpty()) {
                return true;
            }
        }
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);
        return prefs.contains("count") && prefs.getInt("count", 0) > 0;
    }

    public static List<ChannelModel> getFromPrefs(Context context, String port) {
        List<ChannelModel> cachedMemory = memoryCache.get(port);
        if (cachedMemory != null && !cachedMemory.isEmpty()) {
            return new ArrayList<>(cachedMemory);
        }

        if (existsInCache(context, port)) {
            List<ChannelModel> fromDisk = getFromCache(context, port);
            if (fromDisk != null && !fromDisk.isEmpty()) {
                memoryCache.put(port, new ArrayList<>(fromDisk));
                return fromDisk;
            }
        }

        List<ChannelModel> channels = new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences("port_" + port, Context.MODE_PRIVATE);

        if (!prefs.contains("ch_0_url") && !prefs.contains("ch_0_name")) {
            return channels;
        }

        int count = prefs.getInt("count", 0);

        for (int i = 0; i < count; i++) {
            ChannelModel ch = new ChannelModel();
            String prefix = "ch_" + i + "_";

            ch.name = prefs.getString(prefix + "name", "");
            ch.id = prefs.getString(prefix + "id", "");
            ch.tvgName = prefs.getString(prefix + "tvg_name", "");
            ch.url = prefs.getString(prefix + "url", "");
            ch.logo = prefs.getString(prefix + "logo", "");
            ch.group = prefs.getString(prefix + "group", "");
            ch.language = prefs.getString(prefix + "lang", "");
            ch.type = prefs.getString(prefix + "type", "");
            ch.licenseType = prefs.getString(prefix + "lic_type", "");
            ch.licenseKey = prefs.getString(prefix + "lic_key", "");
            ch.manifestType = prefs.getString(prefix + "man_type", "");
            ch.userAgent = prefs.getString(prefix + "ua", "");
            ch.cookie = prefs.getString(prefix + "cookie", "");
            ch.catchup = prefs.getString(prefix + "catchup", "");
            ch.catchupDays = prefs.getString(prefix + "catchup_days", "");
            ch.catchupSource = prefs.getString(prefix + "catchup_source", "");
            ch.isFavorite = prefs.getBoolean(prefix + "is_fav", false);

            if (ch.url != null && !ch.url.isEmpty()) {
                channels.add(ch);
            }
        }

        if (!channels.isEmpty()) {
            saveToCache(context, port, channels);
            memoryCache.put(port, new ArrayList<>(channels));
            // Clear legacy individual keys to save memory & disk
            prefs.edit().clear().putInt("count", channels.size()).apply();
        }

        return channels;
    }

    // ==========================================
    // JSON FILE CACHE
    // ==========================================

    public static boolean existsInCache(Context context, String port) {
        File file = new File(context.getCacheDir(), "playlist_" + port + ".json");
        return file.exists() && file.length() > 2;
    }

    public static void saveToCache(Context context, String port, List<ChannelModel> channels) {
        if (channels == null || channels.isEmpty()) {
            if (existsInCache(context, port)) {
                Log.w("M3UParser", "Not overwriting existing valid cache file with empty channels for port " + port);
                return;
            }
        }
        File file = new File(context.getCacheDir(), "playlist_" + port + ".json");

        try (FileWriter writer = new FileWriter(file)) {
            JSONArray array = new JSONArray();
            if (channels != null) {
                for (ChannelModel ch : channels) {
                    JSONObject obj = new JSONObject();
                    obj.put("name", ch.name != null ? ch.name : "");
                    obj.put("id", ch.id != null ? ch.id : "");
                    obj.put("tvg_name", ch.tvgName != null ? ch.tvgName : "");
                    obj.put("url", ch.url != null ? ch.url : "");
                    obj.put("logo", ch.logo != null ? ch.logo : "");
                    obj.put("group", ch.group != null ? ch.group : "");
                    obj.put("lang", ch.language != null ? ch.language : "");
                    obj.put("type", ch.type != null ? ch.type : "");
                    obj.put("originPort", ch.originPort != null ? ch.originPort : "");

                    // DRM Info & Headers
                    obj.put("lic_type", ch.licenseType != null ? ch.licenseType : "");
                    obj.put("lic_key", ch.licenseKey != null ? ch.licenseKey : "");
                    obj.put("man_type", ch.manifestType != null ? ch.manifestType : "");
                    obj.put("ua", ch.userAgent != null ? ch.userAgent : "");
                    obj.put("cookie", ch.cookie != null ? ch.cookie : "");

                    // Catchup Info
                    obj.put("catchup", ch.catchup != null ? ch.catchup : "");
                    obj.put("catchup_days", ch.catchupDays != null ? ch.catchupDays : "");
                    obj.put("catchup_source", ch.catchupSource != null ? ch.catchupSource : "");

                    obj.put("is_fav", ch.isFavorite);

                    array.put(obj);
                }
            }
            writer.write(array.toString());
        } catch (Exception e) {
            Log.e("M3UParser", "Error saving playlist cache", e);
        }
    }

    public static List<ChannelModel> getFromCache(Context context, String port) {
        List<ChannelModel> channels = new ArrayList<>();
        File file = new File(context.getCacheDir(), "playlist_" + port + ".json");

        if (!file.exists()) return channels;

        try {
            int length = (int) file.length();
            byte[] bytes = new byte[length];
            try (FileInputStream fis = new FileInputStream(file)) {
                int read = 0;
                while (read < length) {
                    int r = fis.read(bytes, read, length - read);
                    if (r == -1) break;
                    read += r;
                }
            }

            String jsonStr = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            JSONArray array = new JSONArray(jsonStr);
            int len = array.length();
            for (int i = 0; i < len; i++) {
                JSONObject obj = array.getJSONObject(i);
                ChannelModel ch = new ChannelModel();

                ch.name = obj.optString("name", "");
                ch.id = obj.optString("id", "");
                ch.tvgName = obj.optString("tvg_name", "");
                ch.url = obj.optString("url", "");
                ch.logo = obj.optString("logo", "");
                ch.group = obj.optString("group", "");
                ch.language = obj.optString("lang", "");
                ch.type = obj.optString("type", "");
                ch.originPort = obj.optString("originPort", "");

                // DRM Info & Headers
                ch.licenseType = obj.optString("lic_type", "");
                ch.licenseKey = obj.optString("lic_key", "");
                ch.manifestType = obj.optString("man_type", "");
                ch.userAgent = obj.optString("ua", "");
                ch.cookie = obj.optString("cookie", "");

                // Catchup Info
                ch.catchup = obj.optString("catchup", "");
                ch.catchupDays = obj.optString("catchup_days", "");
                ch.catchupSource = obj.optString("catchup_source", "");

                ch.isFavorite = obj.optBoolean("is_fav", false);

                if (ch.url != null && !ch.url.isEmpty()) {
                    channels.add(ch);
                }
            }
        } catch (Exception e) {
            Log.e("M3UParser", "Error reading playlist cache", e);
        }
        return channels;
    }
}
