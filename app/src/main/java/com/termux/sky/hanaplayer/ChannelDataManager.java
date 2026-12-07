package com.termux.sky.hanaplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.HashMap;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class ChannelDataManager {

    private static final String TAG = "ChannelDataManager";
    private static final String PREF_NAME = "channel_cache_prefs";
    private static final String KEY_LAST_UPDATE = "last_channels_fetch_time";
    private static final String CACHE_FILE_NAME = "channels_cache.json";
    private static final long ONE_DAY_MILLIS = 24L * 60 * 60 * 1000;

    private static HashMap<String, Boolean> catchupCache = null;

    public static void syncChannelsIfNeeded(Context context, String pluginPort) {
        // Disabled: Channels metadata and catchup availability are parsed directly from M3U playlist content.
    }

    public static boolean isCatchupAvailable(Context context, String channelId) {
        if (channelId == null || channelId.isEmpty()) return false;
        if (catchupCache == null) {
            synchronized (ChannelDataManager.class) {
                if (catchupCache == null) {
                    HashMap<String, Boolean> tempMap = new HashMap<>();
                    File cacheFile = new File(context.getFilesDir(), CACHE_FILE_NAME);
                    if (cacheFile.exists()) {
                        try {
                            FileInputStream fis = context.openFileInput(CACHE_FILE_NAME);
                            BufferedReader reader = new BufferedReader(new InputStreamReader(fis));
                            StringBuilder sb = new StringBuilder();
                            String line;
                            while ((line = reader.readLine()) != null) {
                                sb.append(line);
                            }
                            reader.close();

                            JSONObject rootObject = new JSONObject(sb.toString());
                            JSONArray channelsArray = rootObject.getJSONArray("result");

                            for (int i = 0; i < channelsArray.length(); i++) {
                                JSONObject item = channelsArray.getJSONObject(i);
                                if (item.has("channel_id")) {
                                    tempMap.put(item.getString("channel_id"), item.optBoolean("isCatchupAvailable", false));
                                }
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Error reading cached channels: ", e);
                        }
                    }
                    catchupCache = tempMap;
                }
            }
        }
        return Boolean.TRUE.equals(catchupCache.get(channelId));
    }
}
