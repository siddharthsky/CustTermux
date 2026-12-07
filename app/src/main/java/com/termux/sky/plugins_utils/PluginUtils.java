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
            JSONObject o = new JSONObject(json);

            Plugin p = new Plugin();
            p.title = o.optString("title", "");
            p.tool = o.has("tool") && o.getBoolean("tool");
            p.app_start_url = o.has("app_start_url") && o.getBoolean("app_start_url");
            p.repo = o.has("repo") ? o.getString("repo") : null;
            p.repo_branch = o.has("repo_branch") ? o.getString("repo_branch") : null;
            p.bin_download = o.has("bin_download") ? o.getString("bin_download") : null;
            p.port = o.optInt("port", 0);
            p.playlist = o.has("playlist") ? o.getString("playlist") : null;
            p.playlist_h = o.has("playlist_h") && o.getBoolean("playlist_h");
            p.server_check_url = o.has("server_check_url") ? o.getString("server_check_url") : null;
            p.watch_url = o.has("watch_url") ? o.getString("watch_url") : null;
            p.login_url = o.has("login_url") ? o.getString("login_url") : null;
            p.support_url = o.has("support_url") ? o.getString("support_url") : null;
            p.post_install_script = o.has("post_install_script") ? o.getString("post_install_script") : null;
            p.uninstall_script = o.has("uninstall_script") ? o.getString("uninstall_script") : null;
            p.updatable = o.has("updatable") && o.getBoolean("updatable");
            p.experimental = o.has("experimental") && o.getBoolean("experimental");
            p.version = o.has("version") ? o.getString("version") : null;
            p.start = o.has("start") ? o.getString("start") : null;

            if (o.has("pkg") && !o.isNull("pkg")) {
                Object pkgObj = o.get("pkg");
                if (pkgObj instanceof JSONArray) {
                    JSONArray arr = (JSONArray) pkgObj;
                    p.pkg = new String[arr.length()];
                    for (int i = 0; i < arr.length(); i++) {
                        p.pkg[i] = arr.getString(i).trim();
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
