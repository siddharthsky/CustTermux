package com.termux.sky.plugins_utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.util.ArrayList;
import java.util.List;

public class PluginStorage {

    private static final String TAG = "PluginStorage";
    private static final String PREF = "plugins_pref";
    private static final String KEY = "plugins";

    private static volatile List<Plugin> cachedPlugins = null;

    public static synchronized void save(Context ctx, List<Plugin> list) {
        if (ctx == null) return;
        cachedPlugins = list != null ? new ArrayList<>(list) : new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putString(KEY, new Gson().toJson(cachedPlugins)).apply();
        } catch (Exception e) {
            Log.e(TAG, "Failed to save plugins to SharedPreferences", e);
        }
    }

    public static synchronized List<Plugin> load(Context ctx) {
        if (cachedPlugins != null) {
            return new ArrayList<>(cachedPlugins);
        }
        if (ctx == null) {
            return new ArrayList<>();
        }

        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
            String json = sp.getString(KEY, null);

            if (json == null || json.trim().isEmpty()) {
                cachedPlugins = new ArrayList<>();
            } else {
                List<Plugin> loaded = new Gson().fromJson(json, new TypeToken<List<Plugin>>(){}.getType());
                cachedPlugins = loaded != null ? new ArrayList<>(loaded) : new ArrayList<>();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error loading plugins from storage, resetting cache", e);
            cachedPlugins = new ArrayList<>();
        }

        return new ArrayList<>(cachedPlugins);
    }

    public static synchronized void invalidateCache() {
        cachedPlugins = null;
    }
}
