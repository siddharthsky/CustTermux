package com.termux.sky.hanaplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

public class EpgManager {

    private static final String TAG = "EpgManager";
    private static final String PREF_NAME = "epg_prefs";
    private static final String KEY_LAST_FETCH = "last_epg_fetch_time";
    private static final String CACHE_FILE_NAME = "epg_cache.json";
    private static final long ONE_DAY_MS = 24L * 60 * 60 * 1000;

    public static final String KEY_REFRESH_INTERVAL_HOURS = "epg_refresh_interval_hours";
    public static final int DEFAULT_REFRESH_INTERVAL_HOURS = 4;
    public static final int[] REFRESH_INTERVAL_OPTIONS_HOURS = {2, 4, 6, 12, 18, 24};

    public static int getRefreshIntervalHours(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_REFRESH_INTERVAL_HOURS, DEFAULT_REFRESH_INTERVAL_HOURS);
    }

    public static void setRefreshIntervalHours(Context context, int hours) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        prefs.edit().putInt(KEY_REFRESH_INTERVAL_HOURS, hours).apply();
    }

    public static long getCacheExpiryMs(Context context) {
        int hours = getRefreshIntervalHours(context);
        return hours * 60L * 60L * 1000L;
    }

    private static final Object LOCK = new Object();
    private static Map<String, List<EpgProgramItem>> memoryCache = null;
    private static volatile boolean isSyncing = false;
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static void notifyCallbackOnMainThread(EpgSyncCallback callback) {
        if (callback != null) {
            mainHandler.post(callback::onEpgUpdated);
        }
    }

    public static class EpgProgramItem {
        public final String title;
        public final long startMs;
        public final long endMs;

        public EpgProgramItem(String title, long startMs, long endMs) {
            this.title = title;
            this.startMs = startMs;
            this.endMs = endMs;
        }
    }

    public interface EpgSyncCallback {
        void onEpgUpdated();
    }

    public static void syncEpgIfNeeded(Context context, boolean forceRefresh, EpgSyncCallback callback) {
        if (isSyncing) return;

        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long lastFetch = prefs.getLong(KEY_LAST_FETCH, 0);
        File cacheFile = new File(context.getFilesDir(), CACHE_FILE_NAME);

        long cacheExpiryMs = getCacheExpiryMs(context);
        boolean isExpired = (System.currentTimeMillis() - lastFetch) > cacheExpiryMs
            || isDifferentDay(lastFetch, System.currentTimeMillis());



        if (!forceRefresh && cacheFile.exists() && !isExpired) {
            new Thread(() -> {
                ensureCacheLoaded(context);
                notifyCallbackOnMainThread(callback);
            }).start();
            return;
        }

        isSyncing = true;
        new Thread(() -> {
            try {
                
                ensureCacheLoaded(context);

                Set<String> allUrls = collectAllEpgUrls(context);
                if (allUrls.isEmpty()) {
                    Log.d(TAG, "No EPG URLs found in any playlist.");
                    return;
                }

                long now = System.currentTimeMillis();
                long windowStart = now - ONE_DAY_MS;
                long windowEnd = now + ONE_DAY_MS;

                Map<String, List<EpgProgramItem>> freshMap = new HashMap<>();

                for (String urlStr : allUrls) {
                    Log.d(TAG, "Fetching EPG: " + urlStr);
                    fetchAndParseXmltv(urlStr, windowStart, windowEnd, freshMap);
                }

                
                for (List<EpgProgramItem> list : freshMap.values()) {
                    Collections.sort(list, Comparator.comparingLong(a -> a.startMs));
                }

                if (!freshMap.isEmpty()) {
                    saveCacheToFile(context, freshMap);
                    synchronized (LOCK) {
                        memoryCache = freshMap;
                    }
                    prefs.edit().putLong(KEY_LAST_FETCH, System.currentTimeMillis()).apply();
                    Log.d(TAG, "EPG synced & cached for " + freshMap.size() + " channels.");
                }
            } catch (Exception e) {
                Log.e(TAG, "EPG sync failed", e);
            } finally {
                isSyncing = false;
                notifyCallbackOnMainThread(callback);
            }
        }).start();
    }

    private static boolean isDifferentDay(long t1, long t2) {
        if (t1 <= 0) return true;
        java.util.Calendar c1 = java.util.Calendar.getInstance();
        java.util.Calendar c2 = java.util.Calendar.getInstance();
        c1.setTimeInMillis(t1);
        c2.setTimeInMillis(t2);
        return c1.get(java.util.Calendar.YEAR) != c2.get(java.util.Calendar.YEAR)
            || c1.get(java.util.Calendar.DAY_OF_YEAR) != c2.get(java.util.Calendar.DAY_OF_YEAR);
    }

    public static String sanitizeChannelName(String name) {
        if (name == null || name.trim().isEmpty()) return "";
        String s = name.toLowerCase(Locale.US);
        s = s.replaceAll("\\[.*?\\]", " ");
        s = s.replaceAll("\\(.*?\\)", " ");
        s = s.replaceAll("^[a-z]{2,3}\\s*[:|\\-]\\s*", " ");
        s = s.replaceAll("\\b(fhd|uhd|hd|sd|4k|1080p|720p|hevc|h265|raw|vip)\\b", " ");
        s = s.replaceAll("[^a-z0-9\\s]", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    public static List<EpgProgramItem> getProgramsForChannel(Context context, ChannelModel channel) {
        ensureCacheLoaded(context);
        synchronized (LOCK) {
            if (memoryCache == null || memoryCache.isEmpty() || channel == null) {
                return Collections.emptyList();
            }

            // 1. Try tvg-id match
            if (channel.id != null && !channel.id.trim().isEmpty()) {
                String idKey = channel.id.trim().toLowerCase(Locale.US);
                List<EpgProgramItem> byId = memoryCache.get(idKey);
                if (byId != null && !byId.isEmpty()) return byId;
            }

            // 2. Try tvg-name match
            if (channel.tvgName != null && !channel.tvgName.trim().isEmpty()) {
                String tvgNameKey = channel.tvgName.trim().toLowerCase(Locale.US);
                List<EpgProgramItem> byTvgName = memoryCache.get(tvgNameKey);
                if (byTvgName != null && !byTvgName.isEmpty()) return byTvgName;
            }

            // 3. Try channel name match
            if (channel.name != null && !channel.name.trim().isEmpty()) {
                String nameKey = channel.name.trim().toLowerCase(Locale.US);
                List<EpgProgramItem> byName = memoryCache.get(nameKey);
                if (byName != null && !byName.isEmpty()) return byName;
            }

            // 4. Try sanitized tvg-id match
            if (channel.id != null && !channel.id.trim().isEmpty()) {
                String sanitizedId = sanitizeChannelName(channel.id);
                if (!sanitizedId.isEmpty()) {
                    List<EpgProgramItem> bySanId = memoryCache.get(sanitizedId);
                    if (bySanId != null && !bySanId.isEmpty()) return bySanId;
                }
            }

            // 5. Try sanitized tvg-name match
            if (channel.tvgName != null && !channel.tvgName.trim().isEmpty()) {
                String sanitizedTvg = sanitizeChannelName(channel.tvgName);
                if (!sanitizedTvg.isEmpty()) {
                    List<EpgProgramItem> bySanTvg = memoryCache.get(sanitizedTvg);
                    if (bySanTvg != null && !bySanTvg.isEmpty()) return bySanTvg;
                }
            }

            // 6. Try sanitized channel name match
            if (channel.name != null && !channel.name.trim().isEmpty()) {
                String sanitizedName = sanitizeChannelName(channel.name);
                if (!sanitizedName.isEmpty()) {
                    List<EpgProgramItem> bySanName = memoryCache.get(sanitizedName);
                    if (bySanName != null && !bySanName.isEmpty()) return bySanName;
                }
            }

            return Collections.emptyList();
        }
    }

    public static EpgProgramItem getCurrentProgram(Context context, ChannelModel channel) {
        if (channel == null) return null;
        List<EpgProgramItem> programs = getProgramsForChannel(context, channel);
        if (programs == null || programs.isEmpty()) return null;

        long now = System.currentTimeMillis();
        for (EpgProgramItem item : programs) {
            if (now >= item.startMs && now < item.endMs) {
                return item;
            }
        }
        return null;
    }

    public static EpgProgramItem getCurrentProgram(Context context, String channelId, String channelName) {
        ChannelModel temp = new ChannelModel();
        temp.id = channelId != null ? channelId : "";
        temp.name = channelName != null ? channelName : "";
        return getCurrentProgram(context, temp);
    }

    private static Set<String> collectAllEpgUrls(Context context) {
        List<Plugin> plugins = PluginStorage.load(context);
        if (plugins == null) return Collections.emptySet();

        Map<String, String> uniqueUrls = new LinkedHashMap<>();
        SharedPreferences epgPrefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);

        for (Plugin p : plugins) {
            if (p.tool != null && p.tool) continue;
            String portStr = String.valueOf(p.port);

            String migratedKey = "epg_header_checked_" + portStr;
            if (M3UParser.getEpgUrls(context, portStr).isEmpty() && !epgPrefs.getBoolean(migratedKey, false)) {
                String header = fetchM3uHeader(p.playlist);
                if (header != null && !header.isEmpty()) {
                    List<String> extracted = M3UParser.extractEpgUrls(header);
                    if (!extracted.isEmpty()) {
                        M3UParser.saveEpgUrls(context, portStr, extracted);
                    }
                    epgPrefs.edit().putBoolean(migratedKey, true).apply();
                }
            }

            List<String> portUrls = M3UParser.getAllActiveEpgUrls(context, portStr);

            for (String rawUrl : portUrls) {
                String key = normalizeUrlKey(rawUrl);
                if (!key.isEmpty() && !uniqueUrls.containsKey(key)) {
                    uniqueUrls.put(key, rawUrl.trim());
                }
            }
        }
        return new LinkedHashSet<>(uniqueUrls.values());
    }

    private static String fetchM3uHeader(String playlist) {
        if (playlist == null || playlist.trim().isEmpty()) return "";
        if (!playlist.startsWith("http")) {
            return playlist.substring(0, Math.min(playlist.length(), 1024));
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(playlist).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 400) {
                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    int linesRead = 0;
                    while ((line = reader.readLine()) != null && linesRead < 5) {
                        sb.append(line).append("\n");
                        linesRead++;
                        if (line.startsWith("#EXTINF")) break;
                    }
                    return sb.toString();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to backfill EPG header from " + playlist + ": " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return "";
    }

    private static String normalizeUrlKey(String urlStr) {
        if (urlStr == null) return "";
        String trimmed = urlStr.trim();
        if (trimmed.isEmpty()) return "";
        try {
            URL u = new URL(trimmed);
            String scheme = u.getProtocol().toLowerCase(Locale.US);
            String host = u.getHost().toLowerCase(Locale.US);
            int port = u.getPort();
            String path = u.getPath() != null ? u.getPath().replaceAll("/+$", "") : "";
            String query = u.getQuery() != null ? "?" + u.getQuery() : "";
            return scheme + "://" + host + (port != -1 ? ":" + port : "") + path + query;
        } catch (Exception e) {
            return trimmed.toLowerCase(Locale.US).replaceAll("/+$", "");
        }
    }

    private static void fetchAndParseXmltv(String urlStr, long windowStart, long windowEnd,
                                           Map<String, List<EpgProgramItem>> resultMap) {
        HttpURLConnection conn = null;
        InputStream rawStream = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                Log.w(TAG, "EPG HTTP " + code + " for " + urlStr);
                return;
            }

            rawStream = new BufferedInputStream(conn.getInputStream());
            InputStream stream = unwrapGzipIfNeeded(rawStream);

            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(stream, "UTF-8");

            int eventType = parser.getEventType();
            String currentChannel = null;
            long currentStart = -1;
            long currentEnd = -1;
            String currentTitle = null;
            boolean inProgramme = false;

            String currentChannelIdTag = null;
            boolean inChannelTag = false;

            Map<String, List<EpgProgramItem>> rawProgrammeMap = new HashMap<>();
            Map<String, String> displayNameToIdMap = new HashMap<>();

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String tag = parser.getName();
                    if ("channel".equalsIgnoreCase(tag)) {
                        currentChannelIdTag = parser.getAttributeValue(null, "id");
                        inChannelTag = (currentChannelIdTag != null && !currentChannelIdTag.trim().isEmpty());
                    } else if (inChannelTag && "display-name".equalsIgnoreCase(tag)) {
                        String displayName = parser.nextText();
                        if (displayName != null && !displayName.trim().isEmpty()) {
                            String normId = currentChannelIdTag.trim().toLowerCase(Locale.US);
                            String normName = displayName.trim().toLowerCase(Locale.US);
                            displayNameToIdMap.put(normName, normId);
                            String sanitizedName = sanitizeChannelName(displayName);
                            if (!sanitizedName.isEmpty()) {
                                displayNameToIdMap.put(sanitizedName, normId);
                            }
                        }
                    } else if ("programme".equalsIgnoreCase(tag)) {
                        currentChannel = parser.getAttributeValue(null, "channel");
                        currentStart = parseXmltvTime(parser.getAttributeValue(null, "start"));
                        currentEnd = parseXmltvTime(parser.getAttributeValue(null, "stop"));
                        currentTitle = null;
                        
                        inProgramme = (currentChannel != null && currentStart > 0 && currentEnd > currentStart
                            && currentEnd >= windowStart && currentStart <= windowEnd);
                    } else if (inProgramme && "title".equalsIgnoreCase(tag)) {
                        if (currentTitle == null) {
                            currentTitle = parser.nextText();
                        }
                    }
                } else if (eventType == XmlPullParser.END_TAG) {
                    String tag = parser.getName();
                    if ("channel".equalsIgnoreCase(tag)) {
                        inChannelTag = false;
                        currentChannelIdTag = null;
                    } else if ("programme".equalsIgnoreCase(tag) && inProgramme) {
                        if (currentTitle != null && !currentTitle.trim().isEmpty()) {
                            String key = currentChannel.trim().toLowerCase(Locale.US);
                            List<EpgProgramItem> list = rawProgrammeMap.get(key);
                            if (list == null) {
                                list = new ArrayList<>();
                                rawProgrammeMap.put(key, list);
                            }
                            list.add(new EpgProgramItem(currentTitle.trim(), currentStart, currentEnd));
                        }
                        inProgramme = false;
                    }
                }
                eventType = parser.next();
            }

            // Post-process XMLTV raw maps into resultMap
            for (Map.Entry<String, List<EpgProgramItem>> entry : rawProgrammeMap.entrySet()) {
                String xmlChannelId = entry.getKey();
                List<EpgProgramItem> items = entry.getValue();

                resultMap.put(xmlChannelId, items);

                String sanitizedXmlId = sanitizeChannelName(xmlChannelId);
                if (!sanitizedXmlId.isEmpty()) {
                    if (!resultMap.containsKey(sanitizedXmlId)) {
                        resultMap.put(sanitizedXmlId, items);
                    }
                }
            }

            for (Map.Entry<String, String> entry : displayNameToIdMap.entrySet()) {
                String displayNameKey = entry.getKey();
                String targetId = entry.getValue();
                List<EpgProgramItem> items = rawProgrammeMap.get(targetId);
                if (items != null && !items.isEmpty()) {
                    if (!resultMap.containsKey(displayNameKey)) {
                        resultMap.put(displayNameKey, items);
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed parsing EPG from " + urlStr + ": " + e.getMessage());
        } finally {
            try { if (rawStream != null) rawStream.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    private static InputStream unwrapGzipIfNeeded(InputStream input) throws Exception {
        PushbackInputStream pb = new PushbackInputStream(input, 2);
        byte[] sig = new byte[2];
        int len = pb.read(sig);
        if (len > 0) pb.unread(sig, 0, len);
        if (len == 2 && sig[0] == (byte) 0x1f && sig[1] == (byte) 0x8b) {
            return new GZIPInputStream(pb);
        }
        return pb;
    }

    private static long parseXmltvTime(String raw) {
        if (raw == null || raw.trim().isEmpty()) return -1;
        String s = raw.trim();
        try {
            // Normalize ISO 8601 offset format (e.g. "+02:00" -> "+0200")
            if (s.matches(".*[+-]\\d{2}:\\d{2}$")) {
                int colonIdx = s.lastIndexOf(':');
                s = s.substring(0, colonIdx) + s.substring(colonIdx + 1);
            }
            if (s.length() >= 19 && (s.contains("+") || s.contains("-"))) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
                Date d = sdf.parse(s);
                return d != null ? d.getTime() : -1;
            } else if (s.length() >= 14) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                sdf.setTimeZone(TimeZone.getDefault());
                Date d = sdf.parse(s.substring(0, 14));
                return d != null ? d.getTime() : -1;
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private static void saveCacheToFile(Context context, Map<String, List<EpgProgramItem>> map) {
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, List<EpgProgramItem>> entry : map.entrySet()) {
                JSONArray arr = new JSONArray();
                for (EpgProgramItem item : entry.getValue()) {
                    JSONArray tuple = new JSONArray();
                    tuple.put(item.title);
                    tuple.put(item.startMs);
                    tuple.put(item.endMs);
                    arr.put(tuple);
                }
                root.put(entry.getKey(), arr);
            }
            try (FileOutputStream fos = context.openFileOutput(CACHE_FILE_NAME, Context.MODE_PRIVATE)) {
                fos.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error saving epg_cache.json", e);
        }
    }

    private static void ensureCacheLoaded(Context context) {
        synchronized (LOCK) {
            if (memoryCache != null) return;
            memoryCache = new HashMap<>();
            File file = new File(context.getFilesDir(), CACHE_FILE_NAME);
            if (!file.exists()) return;

            try (FileInputStream fis = context.openFileInput(CACHE_FILE_NAME);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(fis, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                JSONObject root = new JSONObject(sb.toString());
                Iterator<String> keys = root.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    JSONArray arr = root.optJSONArray(key);
                    if (arr == null) continue;
                    List<EpgProgramItem> list = new ArrayList<>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        JSONArray tuple = arr.optJSONArray(i);
                        if (tuple != null && tuple.length() >= 3) {
                            list.add(new EpgProgramItem(
                                tuple.optString(0, ""),
                                tuple.optLong(1, 0),
                                tuple.optLong(2, 0)
                            ));
                        }
                    }
                    memoryCache.put(key, list);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error loading epg_cache.json", e);
            }
        }
    }

    public static void clearCache(Context context) {
        synchronized (LOCK) {
            memoryCache = null;
        }
        File file = new File(context.getFilesDir(), CACHE_FILE_NAME);
        if (file.exists()) {
            file.delete();
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply();
    }
}
