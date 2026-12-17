package com.termux.sky.plugins_utils;

import android.util.Log;

import com.termux.sky.TxUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

public class PluginUtils {

    private static final String TAG = "PluginUtils";

    public static Plugin parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            String sanitized = sanitizeJson(json);
            JSONObject o = new JSONObject(sanitized);

            Plugin p = new Plugin();
            p.title = (!o.isNull("title")) ? o.optString("title", "") : "";
            p.tool = Boolean.TRUE.equals(parseOptionalBoolean(o, "tool"));
            p.app_start_url = Boolean.TRUE.equals(parseOptionalBoolean(o, "app_start_url"));
            p.repo = parseOptionalString(o, "repo");
            p.repo_branch = parseOptionalString(o, "repo_branch");
            p.bin_download = parseOptionalString(o, "bin_download");
            p.port = (!o.isNull("port")) ? o.optInt("port", 0) : 0;
            p.playlist = parseOptionalString(o, "playlist");
            p.playlist_h = Boolean.TRUE.equals(parseOptionalBoolean(o, "playlist_h"));
            p.server_check_url = parseOptionalString(o, "server_check_url");
            p.watch_url = parseOptionalString(o, "watch_url");
            p.login_url = parseOptionalString(o, "login_url");
            p.support_url = parseOptionalString(o, "support_url");
            p.post_install_script = parseOptionalString(o, "post_install_script");
            p.uninstall_script = parseOptionalString(o, "uninstall_script");
            p.updatable = Boolean.TRUE.equals(parseOptionalBoolean(o, "updatable"));
            p.experimental = parseOptionalBoolean(o, "experimental");
            p.version = parseOptionalVersion(o, "version");
            p.changelog = parseOptionalString(o, "changelog");
            p.start = parseOptionalString(o, "start");

            if (o.has("pkg") && !o.isNull("pkg")) {
                Object pkgObj = o.get("pkg");
                if (pkgObj instanceof JSONArray) {
                    JSONArray arr = (JSONArray) pkgObj;
                    p.pkg = new String[arr.length()];
                    for (int i = 0; i < arr.length(); i++) {
                        p.pkg[i] = arr.optString(i, "").trim();
                    }
                } else if (pkgObj instanceof String) {
                    String raw = ((String) pkgObj).trim();
                    if (!raw.isEmpty()) {
                        p.pkg = raw.split("\\s+");
                    }
                }
            }

            return p;

        } catch (Exception e) {
            Log.e(TAG, "Error parsing plugin JSON: " + e.getMessage());
            return null;
        }
    }

    private static String parseOptionalString(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) return null;
        String val = o.optString(key, null);
        if (val == null || "null".equalsIgnoreCase(val.trim())) return null;
        return val;
    }

    private static Boolean parseOptionalBoolean(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) return null;
        Object raw = o.opt(key);
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
        }
        return null;
    }

    private static String sanitizeJson(String json) {
        if (json == null) return null;
        String s = json.trim();
        return s.replaceAll(",\\s*([}\\]])", "$1");
    }

    private static String parseOptionalVersion(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) return null;
        String raw = o.optString(key, "");
        if (raw.trim().isEmpty() || "null".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        Integer parsed = PluginUpdateChecker.parseVersionCode(raw);
        return parsed != null ? String.valueOf(parsed) : null;
    }

    public static boolean isRunning(String urlStr, Boolean tool) {
        if (urlStr == null || urlStr.trim().isEmpty()) return false;

        urlStr = urlStr.trim();

        if (urlStr.startsWith("content://") || urlStr.startsWith("file://") || urlStr.startsWith("/")) {
            return true;
        }

        if (Boolean.TRUE.equals(tool) && !urlStr.toLowerCase().startsWith("http")) {
            return true;
        }

        HttpURLConnection c = null;
        try {
            if (urlStr.contains(" ")) {
                urlStr = urlStr.replace(" ", "%20");
            }

            URL url = new URL(urlStr);
            c = (HttpURLConnection) url.openConnection();

            if (c instanceof HttpsURLConnection && TxUtils.isLocalhost(url.getHost())) {
                TxUtils.bypassSslForLocalhost((HttpsURLConnection) c);
            }

            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");

            c.setRequestMethod("HEAD");
            int code = c.getResponseCode();

            if (code == 405 || code == 403 || code == 501) {
                c.disconnect();

                c = (HttpURLConnection) url.openConnection();
                if (c instanceof HttpsURLConnection && TxUtils.isLocalhost(url.getHost())) {
                    TxUtils.bypassSslForLocalhost((HttpsURLConnection) c);
                }
                c.setConnectTimeout(1500);
                c.setReadTimeout(1500);
                c.setInstanceFollowRedirects(true);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");

                code = c.getResponseCode();
            }

            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[256];
                // Drain small chunk to allow connection reuse
                zisDrain(in, buf);
            } catch (Exception ignored) {}

            return code >= 200 && code < 400;

        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static void zisDrain(InputStream in, byte[] buf) {
        try {
            int len = in.read(buf);
            if (len < 0) {
                Log.v(TAG, "End of stream reached during drain");
            }
        } catch (Exception ignored) {}
    }

    public static void run(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return;
        try {
            Process process = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            byte[] buffer = new byte[512];
            try (InputStream in = process.getInputStream()) {
                while (in.read(buffer) != -1) {
                    Log.v(TAG, "Draining process stdout stream");
                }
            }
            try (InputStream err = process.getErrorStream()) {
                while (err.read(buffer) != -1) {
                    Log.v(TAG, "Draining process stderr stream");
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error executing command: " + cmd, e);
        }
    }
}
