package com.termux.sky.plugins_utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PluginUpdateChecker {

    private static final String TAG = "PluginUpdateChecker";
    private static final ExecutorService executor = Executors.newFixedThreadPool(2);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Set<Integer> updatedPorts = Collections.synchronizedSet(new HashSet<>());
    private static boolean isChecking = false;

    public interface OnUpdateCheckCompleted {
        void onCheckCompleted(boolean hasUpdates, Set<Integer> updatedPorts);
    }

    public static boolean isUpdateAvailable(int port) {
        return updatedPorts.contains(port);
    }

    public static boolean hasAnyUpdate() {
        return !updatedPorts.isEmpty();
    }

    public static Set<Integer> getUpdatedPorts() {
        return new HashSet<>(updatedPorts);
    }

    public static void checkUpdatesAsync(Context context, OnUpdateCheckCompleted callback) {
        if (context == null || isChecking) return;
        isChecking = true;

        executor.execute(() -> {
            Set<Integer> resultPorts = new HashSet<>();
            try {
                List<Plugin> plugins = PluginStorage.load(context);
                for (Plugin p : plugins) {
                    if (p == null || p.port <= 0 || !Boolean.TRUE.equals(p.updatable)) {
                        continue;
                    }

                    Plugin remotePlugin = fetchRemotePlugin(p.port, p.experimental);
                    if (remotePlugin != null && isNewerVersion(p.version, remotePlugin.version)) {
                        resultPorts.add(p.port);
                    }
                }

                updatedPorts.clear();
                updatedPorts.addAll(resultPorts);

            } catch (Exception e) {
                Log.e(TAG, "Failed update check task", e);
            } finally {
                isChecking = false;
                if (callback != null) {
                    final boolean hasUpdates = !updatedPorts.isEmpty();
                    final Set<Integer> copyPorts = new HashSet<>(updatedPorts);
                    mainHandler.post(() -> callback.onCheckCompleted(hasUpdates, copyPorts));
                }
            }
        });
    }

    public static boolean isNewerVersion(String currentVersion, String remoteVersion) {
        if (remoteVersion == null || remoteVersion.trim().isEmpty()) {
            return false;
        }
        if (currentVersion == null || currentVersion.trim().isEmpty()) {
            return true;
        }

        String cur = currentVersion.trim().replaceAll("(?i)^v", "");
        String rem = remoteVersion.trim().replaceAll("(?i)^v", "");

        if (cur.equalsIgnoreCase(rem)) {
            return false;
        }

        try {
            String[] curParts = cur.split("\\.");
            String[] remParts = rem.split("\\.");
            int maxLen = Math.max(curParts.length, remParts.length);

            for (int i = 0; i < maxLen; i++) {
                int curNum = i < curParts.length ? Integer.parseInt(curParts[i].replaceAll("[^0-9]", "")) : 0;
                int remNum = i < remParts.length ? Integer.parseInt(remParts[i].replaceAll("[^0-9]", "")) : 0;

                if (remNum > curNum) return true;
                if (remNum < curNum) return false;
            }
        } catch (Exception e) {
            return !cur.equalsIgnoreCase(rem);
        }

        return false;
    }

    public static Plugin fetchRemotePlugin(int port) {
        return fetchRemotePlugin(port, false);
    }

    public static Plugin fetchRemotePlugin(int port, Boolean isExperimental) {
        String stableUrl = "https://raw.githubusercontent.com/siddharthsky/ctx-plugins/refs/heads/main/plugins/" + port + ".json";
        String expUrl = "https://raw.githubusercontent.com/siddharthsky/Extrix/refs/heads/main/Misc/" + port + ".json";

        String[] urls = Boolean.TRUE.equals(isExperimental)
                ? new String[]{expUrl, stableUrl}
                : new String[]{stableUrl, expUrl};

        for (String urlStr : urls) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);
                if (conn.getResponseCode() == 200) {
                    try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                        Plugin p = PluginUtils.parse(sb.toString());
                        if (p != null) return p;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to fetch plugin JSON from " + urlStr + ": " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    public static void markUpdated(int port) {
        updatedPorts.remove(port);
    }
}
