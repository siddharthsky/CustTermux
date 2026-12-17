package com.termux.sky.hanaplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    // LRU Memory Cache increased to 2000 channels to reduce SQLite queries during scrolling
    private static final LruCache<String, List<EpgProgramItem>> memoryCache = new LruCache<>(2000);
    private static final LruCache<String, List<String>> candidateKeysCache = new LruCache<>(2000);
    private static volatile boolean isSyncing = false;
    private static final Set<EpgStateListener> stateListeners = new java.util.concurrent.CopyOnWriteArraySet<>();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    public interface EpgStateListener {
        void onEpgSyncStateChanged(boolean isSyncing);
    }

    public static boolean isSyncing() {
        return isSyncing;
    }

    public static void addStateListener(EpgStateListener listener) {
        if (listener != null) {
            stateListeners.add(listener);
            boolean currentSyncing = isSyncing;
            mainHandler.post(() -> listener.onEpgSyncStateChanged(currentSyncing));
        }
    }

    public static void removeStateListener(EpgStateListener listener) {
        if (listener != null) {
            stateListeners.remove(listener);
        }
    }

    private static void notifyStateListeners(boolean syncing) {
        mainHandler.post(() -> {
            for (EpgStateListener l : stateListeners) {
                try {
                    l.onEpgSyncStateChanged(syncing);
                } catch (Exception ignored) {}
            }
        });
    }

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
        if (isSyncing) {
            notifyStateListeners(true);
            return;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long lastFetch = prefs.getLong(KEY_LAST_FETCH, 0);
        EpgDatabaseHelper db = EpgDatabaseHelper.getInstance(context);

        long cacheExpiryMs = getCacheExpiryMs(context);
        boolean isExpired = (System.currentTimeMillis() - lastFetch) > cacheExpiryMs
                || (lastFetch > 0 && isDifferentDay(lastFetch, System.currentTimeMillis()));

        if (!forceRefresh && !isExpired) {
            notifyStateListeners(false);
            notifyCallbackOnMainThread(callback);
            return;
        }

        isSyncing = true;
        notifyStateListeners(true);
        executor.execute(() -> {
            try {
                Set<String> allUrls = collectAllEpgUrls(context);
                if (allUrls.isEmpty()) {
                    Log.d(TAG, "No EPG URLs found in any playlist.");
                    prefs.edit().putLong(KEY_LAST_FETCH, System.currentTimeMillis()).apply();
                    return;
                }

                long now = System.currentTimeMillis();
                long windowStart = now - ONE_DAY_MS;
                long windowEnd = now + (2L * ONE_DAY_MS);

                boolean anySuccess = false;
                for (String urlStr : allUrls) {
                    Log.d(TAG, "Fetching and streaming EPG to SQLite: " + urlStr);
                    if (fetchAndStreamXmltvToDb(context, urlStr, windowStart, windowEnd)) {
                        anySuccess = true;
                    }
                }

                if (anySuccess || db.hasPrograms()) {
                    db.purgeOldPrograms(windowStart);

                    synchronized (LOCK) {
                        memoryCache.evictAll();
                        candidateKeysCache.evictAll();
                    }

                    Log.d(TAG, "EPG synced into SQLite successfully.");
                }

                prefs.edit().putLong(KEY_LAST_FETCH, System.currentTimeMillis()).apply();

                // Clean legacy epg_cache.json if present
                File legacyCache = new File(context.getFilesDir(), CACHE_FILE_NAME);
                if (legacyCache.exists()) {
                    legacyCache.delete();
                }
            } catch (Throwable e) {
                Log.e(TAG, "EPG sync failed", e);
            } finally {
                isSyncing = false;
                notifyStateListeners(false);
                notifyCallbackOnMainThread(callback);
            }
        });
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

    private static List<String> buildCandidateKeys(ChannelModel channel) {
        if (channel == null) return Collections.emptyList();
        
        String cacheKey = (channel.id != null ? channel.id : "") + "|" +
                          (channel.tvgName != null ? channel.tvgName : "") + "|" +
                          (channel.name != null ? channel.name : "");
                          
        synchronized (LOCK) {
            List<String> cached = candidateKeysCache.get(cacheKey);
            if (cached != null) return cached;
        }
        
        List<String> keys = new ArrayList<>();

        if (channel.id != null && !channel.id.trim().isEmpty()) {
            keys.add(channel.id.trim().toLowerCase(Locale.US));
        }
        if (channel.tvgName != null && !channel.tvgName.trim().isEmpty()) {
            String k = channel.tvgName.trim().toLowerCase(Locale.US);
            if (!keys.contains(k)) keys.add(k);
        }
        if (channel.name != null && !channel.name.trim().isEmpty()) {
            String k = channel.name.trim().toLowerCase(Locale.US);
            if (!keys.contains(k)) keys.add(k);
        }
        if (channel.id != null && !channel.id.trim().isEmpty()) {
            String san = sanitizeChannelName(channel.id);
            if (!san.isEmpty() && !keys.contains(san)) keys.add(san);
        }
        if (channel.tvgName != null && !channel.tvgName.trim().isEmpty()) {
            String san = sanitizeChannelName(channel.tvgName);
            if (!san.isEmpty() && !keys.contains(san)) keys.add(san);
        }
        if (channel.name != null && !channel.name.trim().isEmpty()) {
            String san = sanitizeChannelName(channel.name);
            if (!san.isEmpty() && !keys.contains(san)) keys.add(san);
        }
        
        synchronized (LOCK) {
            candidateKeysCache.put(cacheKey, keys);
        }
        return keys;
    }

    public static List<EpgProgramItem> getProgramsForChannel(Context context, ChannelModel channel) {
        long now = System.currentTimeMillis();
        long minEndMs = now - ONE_DAY_MS;
        long maxStartMs = now + (2L * ONE_DAY_MS);
        return getProgramsForChannel(context, channel, minEndMs, maxStartMs);
    }

    public static List<EpgProgramItem> getProgramsForChannel(Context context, ChannelModel channel, long minEndMs, long maxStartMs) {
        if (channel == null) return Collections.emptyList();
        List<String> candidateKeys = buildCandidateKeys(channel);
        if (candidateKeys.isEmpty()) return Collections.emptyList();

        String primaryKey = candidateKeys.get(0);
        List<EpgProgramItem> allChannelPrograms;

        synchronized (LOCK) {
            allChannelPrograms = memoryCache.get(primaryKey);
        }

        if (allChannelPrograms == null) {
            long now = System.currentTimeMillis();
            long broadMinEndMs = now - ONE_DAY_MS;
            long broadMaxStartMs = now + (2L * ONE_DAY_MS);

            allChannelPrograms = EpgDatabaseHelper.getInstance(context)
                    .getProgramsForKeys(candidateKeys, broadMinEndMs, broadMaxStartMs);

            synchronized (LOCK) {
                memoryCache.put(primaryKey, allChannelPrograms);
            }
        }

        if (allChannelPrograms == null || allChannelPrograms.isEmpty()) {
            return Collections.emptyList();
        }

        List<EpgProgramItem> filtered = new ArrayList<>();
        for (EpgProgramItem item : allChannelPrograms) {
            if (item.endMs >= minEndMs && item.startMs <= maxStartMs) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    public static EpgProgramItem getCurrentProgram(Context context, ChannelModel channel) {
        if (channel == null) return null;
        List<String> candidateKeys = buildCandidateKeys(channel);
        if (candidateKeys.isEmpty()) return null;

        long now = System.currentTimeMillis();
        String primaryKey = candidateKeys.get(0);

        // Check LRU cache first using matching primary key structure
        synchronized (LOCK) {
            List<EpgProgramItem> cached = memoryCache.get(primaryKey);
            if (cached != null && !cached.isEmpty()) {
                for (EpgProgramItem item : cached) {
                    if (now >= item.startMs && now < item.endMs) {
                        return item;
                    }
                }
            }
        }

        return EpgDatabaseHelper.getInstance(context).getCurrentProgramForKeys(candidateKeys, now);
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

    private static boolean fetchAndStreamXmltvToDb(Context context, String urlStr, long windowStart, long windowEnd) {
        HttpURLConnection conn = null;
        InputStream rawStream = null;
        boolean recordsInserted = false;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                Log.w(TAG, "EPG HTTP " + code + " for " + urlStr);
                return false;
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

            List<EpgDatabaseHelper.EpgProgramRecord> batch = new ArrayList<>();
            EpgDatabaseHelper db = EpgDatabaseHelper.getInstance(context);

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String tag = parser.getName();
                    if ("programme".equalsIgnoreCase(tag)) {
                        currentChannel = parser.getAttributeValue(null, "channel");
                        currentStart = parseXmltvTime(parser.getAttributeValue(null, "start"));
                        currentEnd = parseXmltvTime(parser.getAttributeValue(null, "stop"));
                        currentTitle = null;

                        inProgramme = (currentChannel != null && currentStart > 0 && currentEnd > currentStart
                                && currentEnd >= windowStart && currentStart <= windowEnd);
                    } else if (inProgramme && "title".equalsIgnoreCase(tag)) {
                        if (currentTitle == null) {
                            try {
                                currentTitle = parser.nextText();
                            } catch (Exception ignored) {}
                        }
                    }
                } else if (eventType == XmlPullParser.END_TAG) {
                    String tag = parser.getName();
                    if ("programme".equalsIgnoreCase(tag) && inProgramme) {
                        if (currentTitle != null && !currentTitle.trim().isEmpty()) {
                            String xmlChannelId = currentChannel.trim().toLowerCase(Locale.US);
                            String titleStr = currentTitle.trim();

                            batch.add(new EpgDatabaseHelper.EpgProgramRecord(xmlChannelId, titleStr, currentStart, currentEnd));

                            String sanitizedId = sanitizeChannelName(xmlChannelId);
                            if (!sanitizedId.isEmpty() && !sanitizedId.equals(xmlChannelId)) {
                                batch.add(new EpgDatabaseHelper.EpgProgramRecord(sanitizedId, titleStr, currentStart, currentEnd));
                            }

                            if (batch.size() >= 2000) {
                                db.insertProgramsBatch(batch);
                                batch.clear();
                                recordsInserted = true;
                            }
                        }
                        inProgramme = false;
                    }
                }
                eventType = parser.next();
            }

            if (!batch.isEmpty()) {
                db.insertProgramsBatch(batch);
                batch.clear();
                recordsInserted = true;
            }

        } catch (Exception e) {
            Log.e(TAG, "Failed streaming EPG from " + urlStr + ": " + e.getMessage());
        } finally {
            try { if (rawStream != null) rawStream.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
        return recordsInserted;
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
            // Remove colon in timezone offset (+02:00 -> +0200)
            s = s.replaceAll("([+-]\\d{2}):(\\d{2})$", "$1$2");

            // Add space before offset if missing (20231025120000+0200 -> 20231025120000 +0200)
            if (s.matches("^\\d{14}[+-]\\d{4}$")) {
                s = s.substring(0, 14) + " " + s.substring(14);
            }

            if (s.length() >= 19 && (s.contains("+") || s.contains("-"))) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
                Date d = sdf.parse(s);
                return d != null ? d.getTime() : -1;
            } else if (s.length() >= 14) {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(s.substring(0, 14));
                return d != null ? d.getTime() : -1;
            }
        } catch (Exception ignored) {}
        return -1;
    }

    public static void clearCache(Context context) {
        synchronized (LOCK) {
            memoryCache.evictAll();
            candidateKeysCache.evictAll();
        }
        EpgDatabaseHelper.getInstance(context).clearAllData();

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
