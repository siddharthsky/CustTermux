package com.termux.sky.plugins_utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class PluginUpdateChecker {

    private static final String TAG = "PluginUpdateChecker";

    private static final String STABLE_BASE_URL =
        "https://raw.githubusercontent.com/siddharthsky/ctx-plugins/refs/heads/main/plugins/";
    private static final String EXPERIMENTAL_BASE_URL =
        "https://raw.githubusercontent.com/siddharthsky/Extrix/refs/heads/main/Misc/";

    private static final String CACHE_PREF = "plugin_update_cache";
    private static final String CACHE_KEY = "entries_json";

    private static final long CHECK_INTERVAL_MS = 60L * 60L * 1000L; // 1 hour

//    private static final long CHECK_INTERVAL_MS = 2L * 60L * 1000L; // 2 minutes

//    private static final long CHECK_INTERVAL_MS = 30L * 1000L; // 30 seconds


    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 3000;

    private static final ExecutorService coordinatorExecutor = Executors.newSingleThreadExecutor();
    private static final ExecutorService workerExecutor = Executors.newFixedThreadPool(3);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final Object checkLock = new Object();
    private static final List<OnUpdateCheckCompleted> pendingCallbacks = new ArrayList<>();
    private static boolean isChecking = false;

    private static final ConcurrentHashMap<Integer, CacheEntry> cacheMap = new ConcurrentHashMap<>();
    private static final Set<Integer> updatedPorts = Collections.synchronizedSet(new HashSet<>());
    private static volatile boolean cacheLoaded = false;

    private static final class CacheEntry {
        final Integer remoteVersion;
        final String etag;
        final long lastCheckedMs;
        final boolean experimental;

        CacheEntry(Integer remoteVersion, String etag, long lastCheckedMs, boolean experimental) {
            this.remoteVersion = remoteVersion;
            this.etag = etag;
            this.lastCheckedMs = lastCheckedMs;
            this.experimental = experimental;
        }
    }

    public interface OnUpdateCheckCompleted {
        void onCheckCompleted(boolean hasUpdates, Set<Integer> updatedPorts);
    }

    public static void preloadCache(Context context) {
        if (context == null || cacheLoaded) return;
        ensureCacheLoaded(context.getApplicationContext());
    }

    private static boolean isVersionMissing(String raw) {
        if (raw == null) return true;
        String trimmed = raw.trim();
        return trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || "0".equals(trimmed);
    }

    public static boolean isUpdateAvailable(Plugin plugin) {
        if (plugin == null || plugin.port <= 0) return false;
        CacheEntry entry = cacheMap.get(plugin.port);
        if (entry == null || entry.remoteVersion == null) return false;

        if (isVersionMissing(plugin.version)) {
            return true;
        }

        Integer localCode = parseVersionCode(plugin.version);
        if (localCode == null) {
            return true;
        }

        return entry.remoteVersion > localCode;
    }




    public static boolean isUpdateAvailable(int port) {
        synchronized (updatedPorts) {
            return updatedPorts.contains(port);
        }
    }

    public static boolean hasAnyUpdate() {
        synchronized (updatedPorts) {
            return !updatedPorts.isEmpty();
        }
    }

    public static Set<Integer> getUpdatedPorts() {
        synchronized (updatedPorts) {
            return new HashSet<>(updatedPorts);
        }
    }

    public static String resolveManifestUrl(int port, Boolean isExperimental) {
        String baseUrl = Boolean.TRUE.equals(isExperimental)
                ? EXPERIMENTAL_BASE_URL
                : STABLE_BASE_URL;
        return baseUrl + port + ".json";
    }

    public static Integer parseVersionCode(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || trimmed.length() > 10) return null;

        if (trimmed.toLowerCase().startsWith("v")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) return null;

        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
        }

        try {
            long value = Long.parseLong(trimmed);
            if (value < 1 || value > Integer.MAX_VALUE) {
                return null;
            }
            return (int) value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean isNewerVersion(String currentVersion, String remoteVersion) {
        Integer remoteCode = parseVersionCode(remoteVersion);
        if (remoteCode == null) {
            return false;
        }
        if (isVersionMissing(currentVersion)) {
            return true;
        }
        Integer localCode = parseVersionCode(currentVersion);
        if (localCode == null) {
            return false;
        }
        return remoteCode > localCode;
    }

    public static void checkUpdatesAsync(Context context, OnUpdateCheckCompleted callback) {
        checkUpdatesAsync(context, false, callback);
    }

    public static void checkUpdatesAsync(Context context, boolean forceRefresh, OnUpdateCheckCompleted callback) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();

        synchronized (checkLock) {
            if (callback != null) {
                pendingCallbacks.add(callback);
            }
            if (isChecking) {
                return;
            }
            isChecking = true;
        }

        coordinatorExecutor.execute(() -> {
            try {
                ensureCacheLoaded(appCtx);

                List<Plugin> plugins = PluginStorage.load(appCtx);
                long now = System.currentTimeMillis();

                Set<Integer> installedPorts = new HashSet<>();
                List<Plugin> pluginsToFetch = new ArrayList<>();

                for (Plugin p : plugins) {
                    if (p == null || p.port <= 0) continue;
                    installedPorts.add(p.port);

                    // Skip only if local version is present yet malformed; still check when missing/"null"
                    if (!isVersionMissing(p.version) && parseVersionCode(p.version) == null) {
                        continue;
                    }

                    boolean isExp = Boolean.TRUE.equals(p.experimental);
                    CacheEntry existing = cacheMap.get(p.port);
                    boolean channelChanged = existing != null && existing.experimental != isExp;
                    boolean isExpired = existing == null || (now - existing.lastCheckedMs) >= CHECK_INTERVAL_MS;

                    if (forceRefresh || channelChanged || isExpired) {
                        pluginsToFetch.add(p);
                    }
                }


                AtomicBoolean cacheDirty = new AtomicBoolean(false);

                if (!pluginsToFetch.isEmpty()) {
                    CountDownLatch latch = new CountDownLatch(pluginsToFetch.size());
                    for (Plugin plugin : pluginsToFetch) {
                        workerExecutor.execute(() -> {
                            try {
                                if (fetchAndCacheRemoteVersion(plugin, now)) {
                                    cacheDirty.set(true);
                                }
                            } finally {
                                latch.countDown();
                            }
                        });
                    }
                    latch.await();
                }

                // Prune cache entries for uninstalled plugins
                for (Integer cachedPort : new ArrayList<>(cacheMap.keySet())) {
                    if (!installedPorts.contains(cachedPort)) {
                        cacheMap.remove(cachedPort);
                        cacheDirty.set(true);
                    }
                }

                if (cacheDirty.get()) {
                    persistCache(appCtx);
                }

                Set<Integer> resultPorts = new HashSet<>();
                for (Plugin p : plugins) {
                    if (isUpdateAvailable(p)) {
                        resultPorts.add(p.port);
                    }
                }

                synchronized (updatedPorts) {
                    updatedPorts.clear();
                    updatedPorts.addAll(resultPorts);
                }

            } catch (Exception e) {
                Log.e(TAG, "Failed update check task", e);
            } finally {
                List<OnUpdateCheckCompleted> callbacksToNotify;
                synchronized (checkLock) {
                    callbacksToNotify = new ArrayList<>(pendingCallbacks);
                    pendingCallbacks.clear();
                    isChecking = false;
                }

                if (!callbacksToNotify.isEmpty()) {
                    final boolean hasUpdates;
                    final Set<Integer> copyPorts;
                    synchronized (updatedPorts) {
                        hasUpdates = !updatedPorts.isEmpty();
                        copyPorts = new HashSet<>(updatedPorts);
                    }
                    mainHandler.post(() -> {
                        for (OnUpdateCheckCompleted cb : callbacksToNotify) {
                            try {
                                cb.onCheckCompleted(hasUpdates, new HashSet<>(copyPorts));
                            } catch (Exception e) {
                                Log.e(TAG, "Error dispatching update callback", e);
                            }
                        }
                    });
                }
            }
        });
    }

    private static boolean fetchAndCacheRemoteVersion(Plugin plugin, long now) {
        boolean isExp = Boolean.TRUE.equals(plugin.experimental);
        String urlStr = resolveManifestUrl(plugin.port, plugin.experimental);
        CacheEntry prev = cacheMap.get(plugin.port);

        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");

            // Only send ETag if we already have a valid remoteVersion cached
            if (prev != null && prev.remoteVersion != null && prev.experimental == isExp && prev.etag != null && !prev.etag.isEmpty()) {
                conn.setRequestProperty("If-None-Match", prev.etag);
            }

            int code = conn.getResponseCode();

            // Follow HTTP redirects explicitly if HttpURLConnection didn't follow cross-protocol/branch redirects
            if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP || code == 307 || code == 308) {
                String newUrl = conn.getHeaderField("Location");
                if (newUrl != null && !newUrl.trim().isEmpty()) {
                    conn.disconnect();
                    url = new URL(newUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    conn.setReadTimeout(READ_TIMEOUT_MS);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");
                    code = conn.getResponseCode();
                }
            }

            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && prev != null && prev.remoteVersion != null) {
                cacheMap.put(plugin.port, new CacheEntry(prev.remoteVersion, prev.etag, now, isExp));
                return true;
            }

            if (code == HttpURLConnection.HTTP_OK) {
                String body = readResponseBody(conn);
                Plugin remote = PluginUtils.parse(body);
                Integer remoteVer = (remote != null) ? parseVersionCode(remote.version) : null;
                String etag = conn.getHeaderField("ETag");
                cacheMap.put(plugin.port, new CacheEntry(remoteVer, etag, now, isExp));
                Log.d(TAG, "Port " + plugin.port + " remote version: " + remoteVer);
                return true;
            }

            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                cacheMap.put(plugin.port, new CacheEntry(null, null, now, isExp));
                return true;
            }

            Log.w(TAG, "Unexpected HTTP " + code + " for " + urlStr);
        } catch (Exception e) {
            Log.w(TAG, "Failed to fetch plugin JSON from " + urlStr + ": " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return false;
    }

    public static Plugin fetchRemotePlugin(int port) {
        return fetchRemotePlugin(port, false);
    }

    public static Plugin fetchRemotePlugin(int port, Boolean isExperimental) {
        String urlStr = resolveManifestUrl(port, isExperimental);
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");

            int code = conn.getResponseCode();

            if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP || code == 307 || code == 308) {
                String newUrl = conn.getHeaderField("Location");
                if (newUrl != null && !newUrl.trim().isEmpty()) {
                    conn.disconnect();
                    url = new URL(newUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    conn.setReadTimeout(READ_TIMEOUT_MS);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");
                    code = conn.getResponseCode();
                }
            }

            if (code == HttpURLConnection.HTTP_OK) {
                String body = readResponseBody(conn);
                return PluginUtils.parse(body);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to fetch plugin JSON from " + urlStr + ": " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    public static void updateCachedRemoteVersion(Context context, int port, Boolean isExperimental, Integer remoteVersion) {
        if (port <= 0) return;
        boolean isExp = Boolean.TRUE.equals(isExperimental);
        CacheEntry prev = cacheMap.get(port);
        String etag = (prev != null && prev.experimental == isExp) ? prev.etag : null;
        cacheMap.put(port, new CacheEntry(remoteVersion, etag, System.currentTimeMillis(), isExp));
        if (context != null) {
            final Context appCtx = context.getApplicationContext();
            coordinatorExecutor.execute(() -> persistCache(appCtx));
        }
    }

    public static void markUpdated(int port) {
        markUpdated(null, port, null);
    }

    public static void markUpdated(Context context, int port, String newInstalledVersion) {
        synchronized (updatedPorts) {
            updatedPorts.remove(port);
        }
        Integer installedCode = parseVersionCode(newInstalledVersion);
        CacheEntry prev = cacheMap.get(port);
        if (prev != null && installedCode != null && (prev.remoteVersion == null || prev.remoteVersion <= installedCode)) {
            cacheMap.put(port, new CacheEntry(installedCode, prev.etag, System.currentTimeMillis(), prev.experimental));
            if (context != null) {
                final Context appCtx = context.getApplicationContext();
                coordinatorExecutor.execute(() -> persistCache(appCtx));
            }
        }
    }

    public static void clearPluginState(Context context, int port) {
        synchronized (updatedPorts) {
            updatedPorts.remove(port);
        }
        if (cacheMap.remove(port) != null && context != null) {
            final Context appCtx = context.getApplicationContext();
            coordinatorExecutor.execute(() -> persistCache(appCtx));
        }
    }

    private static String readResponseBody(HttpURLConnection conn) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static synchronized void ensureCacheLoaded(Context appCtx) {
        if (cacheLoaded || appCtx == null) return;
        try {
            SharedPreferences sp = appCtx.getSharedPreferences(CACHE_PREF, Context.MODE_PRIVATE);
            String raw = sp.getString(CACHE_KEY, null);
            if (raw != null && !raw.trim().isEmpty()) {
                JSONObject root = new JSONObject(raw);
                Iterator<String> keys = root.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    try {
                        int port = Integer.parseInt(key);
                        JSONObject item = root.optJSONObject(key);
                        if (item == null) continue;

                        Integer remoteVer = (!item.isNull("v") && item.has("v")) ? item.optInt("v", -1) : null;
                        if (remoteVer != null && remoteVer < 1) remoteVer = null;
                        String etag = (!item.isNull("e") && item.has("e")) ? item.optString("e", null) : null;
                        long lastChecked = item.optLong("t", 0L);
                        boolean isExp = item.optBoolean("x", false);

                        cacheMap.put(port, new CacheEntry(remoteVer, etag, lastChecked, isExp));
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to load update cache", e);
        } finally {
            cacheLoaded = true;
        }
    }

    private static void persistCache(Context appCtx) {
        if (appCtx == null) return;
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<Integer, CacheEntry> entry : cacheMap.entrySet()) {
                CacheEntry val = entry.getValue();
                if (val == null) continue;
                JSONObject obj = new JSONObject();
                if (val.remoteVersion != null) {
                    obj.put("v", val.remoteVersion);
                }
                if (val.etag != null) {
                    obj.put("e", val.etag);
                }
                obj.put("t", val.lastCheckedMs);
                obj.put("x", val.experimental);
                root.put(String.valueOf(entry.getKey()), obj);
            }
            SharedPreferences sp = appCtx.getSharedPreferences(CACHE_PREF, Context.MODE_PRIVATE);
            sp.edit().putString(CACHE_KEY, root.toString()).apply();
        } catch (Exception e) {
            Log.w(TAG, "Failed to persist update cache", e);
        }
    }
}
