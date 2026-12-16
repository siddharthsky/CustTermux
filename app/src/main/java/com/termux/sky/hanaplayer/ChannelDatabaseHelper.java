package com.termux.sky.hanaplayer;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import com.termux.sky.plugin_parser.ChannelModel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ChannelDatabaseHelper extends SQLiteOpenHelper {

    private static final String TAG = "ChannelDatabaseHelper";
    private static final String DATABASE_NAME = "channels_data.db";
    private static final int DATABASE_VERSION = 1;

    public static final String TABLE_CHANNELS = "channels";

    public static final String COL_ID = "id";
    public static final String COL_CH_ID = "ch_id";
    public static final String COL_TVG_NAME = "tvg_name";
    public static final String COL_NAME = "name";
    public static final String COL_LOGO = "logo";
    public static final String COL_GROUP = "group_title";
    public static final String COL_LANGUAGE = "language";
    public static final String COL_TYPE = "type";
    public static final String COL_URL = "url";
    public static final String COL_LICENSE_TYPE = "license_type";
    public static final String COL_LICENSE_KEY = "license_key";
    public static final String COL_MANIFEST_TYPE = "manifest_type";
    public static final String COL_USER_AGENT = "user_agent";
    public static final String COL_COOKIE = "cookie";
    public static final String COL_IS_FAVORITE = "is_favorite";
    public static final String COL_ORIGIN_PORT = "origin_port";
    public static final String COL_CATCHUP = "catchup";
    public static final String COL_CATCHUP_DAYS = "catchup_days";
    public static final String COL_CATCHUP_SOURCE = "catchup_source";
    public static final String COL_SORT_ORDER = "sort_order";

    private static ChannelDatabaseHelper instance;

    public static synchronized ChannelDatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new ChannelDatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }

    private ChannelDatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.enableWriteAheadLogging();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_CHANNELS + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_CH_ID + " TEXT, "
                + COL_TVG_NAME + " TEXT, "
                + COL_NAME + " TEXT, "
                + COL_LOGO + " TEXT, "
                + COL_GROUP + " TEXT, "
                + COL_LANGUAGE + " TEXT, "
                + COL_TYPE + " TEXT, "
                + COL_URL + " TEXT NOT NULL, "
                + COL_LICENSE_TYPE + " TEXT, "
                + COL_LICENSE_KEY + " TEXT, "
                + COL_MANIFEST_TYPE + " TEXT, "
                + COL_USER_AGENT + " TEXT, "
                + COL_COOKIE + " TEXT, "
                + COL_IS_FAVORITE + " INTEGER DEFAULT 0, "
                + COL_ORIGIN_PORT + " TEXT NOT NULL, "
                + COL_CATCHUP + " TEXT, "
                + COL_CATCHUP_DAYS + " TEXT, "
                + COL_CATCHUP_SOURCE + " TEXT, "
                + COL_SORT_ORDER + " INTEGER DEFAULT 0);";
        db.execSQL(createTable);

        db.execSQL("CREATE INDEX idx_channels_port ON " + TABLE_CHANNELS
                + " (" + COL_ORIGIN_PORT + ", " + COL_SORT_ORDER + ");");
        db.execSQL("CREATE INDEX idx_channels_fav ON " + TABLE_CHANNELS
                + " (" + COL_IS_FAVORITE + ");");
        db.execSQL("CREATE INDEX idx_channels_url ON " + TABLE_CHANNELS
                + " (" + COL_URL + ");");
        db.execSQL("CREATE INDEX idx_channels_port_group ON " + TABLE_CHANNELS
                + " (" + COL_ORIGIN_PORT + ", " + COL_GROUP + ");");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_CHANNELS);
        onCreate(db);
    }

    /**
     * Save channels for a given port in a batch transaction.
     * Preserves favorite status for matching channel URLs/names/IDs.
     */
    public synchronized void saveChannelsForPort(String port, List<ChannelModel> channels) {
        if (port == null) return;
        SQLiteDatabase db = getWritableDatabase();

        // 1. Gather existing favorite channel identifiers for this port
        Set<String> favUrls = new HashSet<>();
        Set<String> favIds = new HashSet<>();
        Set<String> favNames = new HashSet<>();

        try (Cursor cursor = db.query(TABLE_CHANNELS,
                new String[]{COL_URL, COL_CH_ID, COL_NAME},
                COL_ORIGIN_PORT + " = ? AND " + COL_IS_FAVORITE + " = 1",
                new String[]{port}, null, null, null)) {
            while (cursor.moveToNext()) {
                String u = cursor.getString(0);
                String id = cursor.getString(1);
                String n = cursor.getString(2);
                if (u != null && !u.isEmpty()) favUrls.add(u);
                if (id != null && !id.isEmpty()) favIds.add(id);
                if (n != null && !n.isEmpty()) favNames.add(n);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching existing favorites for port " + port, e);
        }

        db.beginTransaction();
        try {
            // Delete existing channels for port
            db.delete(TABLE_CHANNELS, COL_ORIGIN_PORT + " = ?", new String[]{port});

            if (channels != null && !channels.isEmpty()) {
                String insertSql = "INSERT INTO " + TABLE_CHANNELS + " ("
                        + COL_CH_ID + ", " + COL_TVG_NAME + ", " + COL_NAME + ", "
                        + COL_LOGO + ", " + COL_GROUP + ", " + COL_LANGUAGE + ", "
                        + COL_TYPE + ", " + COL_URL + ", " + COL_LICENSE_TYPE + ", "
                        + COL_LICENSE_KEY + ", " + COL_MANIFEST_TYPE + ", " + COL_USER_AGENT + ", "
                        + COL_COOKIE + ", " + COL_IS_FAVORITE + ", " + COL_ORIGIN_PORT + ", "
                        + COL_CATCHUP + ", " + COL_CATCHUP_DAYS + ", " + COL_CATCHUP_SOURCE + ", "
                        + COL_SORT_ORDER + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?);";

                SQLiteStatement stmt = db.compileStatement(insertSql);

                for (int i = 0; i < channels.size(); i++) {
                    ChannelModel cm = channels.get(i);
                    if (cm == null || cm.url == null || cm.url.isEmpty()) continue;

                    boolean isFav = cm.isFavorite
                            || (cm.url != null && favUrls.contains(cm.url))
                            || (cm.id != null && !cm.id.isEmpty() && favIds.contains(cm.id))
                            || (cm.name != null && !cm.name.isEmpty() && favNames.contains(cm.name));

                    cm.isFavorite = isFav;
                    cm.originPort = port;

                    stmt.clearBindings();
                    bindString(stmt, 1, cm.id);
                    bindString(stmt, 2, cm.tvgName);
                    bindString(stmt, 3, cm.name);
                    bindString(stmt, 4, cm.logo);
                    bindString(stmt, 5, cm.group);
                    bindString(stmt, 6, cm.language);
                    bindString(stmt, 7, cm.type);
                    bindString(stmt, 8, cm.url);
                    bindString(stmt, 9, cm.licenseType);
                    bindString(stmt, 10, cm.licenseKey);
                    bindString(stmt, 11, cm.manifestType);
                    bindString(stmt, 12, cm.userAgent);
                    bindString(stmt, 13, cm.cookie);
                    stmt.bindLong(14, isFav ? 1 : 0);
                    bindString(stmt, 15, port);
                    bindString(stmt, 16, cm.catchup);
                    bindString(stmt, 17, cm.catchupDays);
                    bindString(stmt, 18, cm.catchupSource);
                    stmt.bindLong(19, i);

                    stmt.executeInsert();
                }
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e(TAG, "Error saving channels for port " + port, e);
        } finally {
            db.endTransaction();
        }
    }

    private void bindString(SQLiteStatement stmt, int index, String value) {
        if (value != null) {
            stmt.bindString(index, value);
        } else {
            stmt.bindNull(index);
        }
    }

    /**
     * Retrieve channels for a specific port ordered by original position.
     */
    public synchronized List<ChannelModel> getChannelsForPort(String port) {
        List<ChannelModel> list = new ArrayList<>();
        if (port == null) return list;

        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_CHANNELS,
                null,
                COL_ORIGIN_PORT + " = ?",
                new String[]{port},
                null, null,
                COL_SORT_ORDER + " ASC, " + COL_ID + " ASC")) {
            while (cursor.moveToNext()) {
                list.add(cursorToChannel(cursor));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error reading channels for port " + port, e);
        }
        return list;
    }

    /**
     * Retrieve all channels across all ports.
     */
    public synchronized List<ChannelModel> getAllChannels() {
        List<ChannelModel> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_CHANNELS,
                null, null, null, null, null,
                COL_ORIGIN_PORT + " ASC, " + COL_SORT_ORDER + " ASC")) {
            while (cursor.moveToNext()) {
                list.add(cursorToChannel(cursor));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error reading all channels", e);
        }
        return list;
    }

    /**
     * Retrieve favorite channels across all ports.
     */
    public synchronized List<ChannelModel> getFavoriteChannels() {
        List<ChannelModel> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_CHANNELS,
                null,
                COL_IS_FAVORITE + " = 1",
                null, null, null,
                COL_ORIGIN_PORT + " ASC, " + COL_SORT_ORDER + " ASC")) {
            while (cursor.moveToNext()) {
                list.add(cursorToChannel(cursor));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error reading favorite channels", e);
        }
        return list;
    }

    /**
     * Update the favorite status for a specific channel URL or name.
     */
    public synchronized void updateFavoriteStatus(String url, String port, boolean isFavorite) {
        if (url == null || url.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(COL_IS_FAVORITE, isFavorite ? 1 : 0);

        String where = COL_URL + " = ?";
        String[] args = (port != null && !port.isEmpty())
                ? new String[]{url, port}
                : new String[]{url};

        if (port != null && !port.isEmpty()) {
            where += " AND " + COL_ORIGIN_PORT + " = ?";
        }

        try {
            db.update(TABLE_CHANNELS, cv, where, args);
        } catch (Exception e) {
            Log.e(TAG, "Error updating favorite status for url: " + url, e);
        }
    }

    /**
     * Update order of favorites or channels for a port.
     */
    public synchronized void updateChannelOrder(String port, List<ChannelModel> orderedList) {
        if (port == null || orderedList == null || orderedList.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String updateSql = "UPDATE " + TABLE_CHANNELS + " SET " + COL_SORT_ORDER + " = ? WHERE "
                    + COL_ORIGIN_PORT + " = ? AND " + COL_URL + " = ?;";
            SQLiteStatement stmt = db.compileStatement(updateSql);

            for (int i = 0; i < orderedList.size(); i++) {
                ChannelModel cm = orderedList.get(i);
                if (cm == null || cm.url == null) continue;
                stmt.clearBindings();
                stmt.bindLong(1, i);
                stmt.bindString(2, port);
                stmt.bindString(3, cm.url);
                stmt.executeUpdateDelete();
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e(TAG, "Error updating channel order for port " + port, e);
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Clear all favorite flags.
     */
    public synchronized void clearAllFavorites() {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(COL_IS_FAVORITE, 0);
        try {
            db.update(TABLE_CHANNELS, cv, null, null);
        } catch (Exception e) {
            Log.e(TAG, "Error clearing all favorites", e);
        }
    }

    /**
     * Clear channels for a port.
     */
    public synchronized void clearPort(String port) {
        if (port == null) return;
        SQLiteDatabase db = getWritableDatabase();
        try {
            db.delete(TABLE_CHANNELS, COL_ORIGIN_PORT + " = ?", new String[]{port});
        } catch (Exception e) {
            Log.e(TAG, "Error clearing channels for port " + port, e);
        }
    }

    /**
     * Clear all channel data.
     */
    public synchronized void clearAllData() {
        SQLiteDatabase db = getWritableDatabase();
        try {
            db.delete(TABLE_CHANNELS, null, null);
        } catch (Exception e) {
            Log.e(TAG, "Error clearing all channels database", e);
        }
    }

    /**
     * Check if port has channels stored.
     */
    public synchronized boolean hasChannelsForPort(String port) {
        if (port == null) return false;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT 1 FROM " + TABLE_CHANNELS + " WHERE " + COL_ORIGIN_PORT + " = ? LIMIT 1", new String[]{port})) {
            return c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Check if database has any channels.
     */
    public synchronized boolean hasAnyChannels() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT 1 FROM " + TABLE_CHANNELS + " LIMIT 1", null)) {
            return c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private ChannelModel cursorToChannel(Cursor c) {
        ChannelModel cm = new ChannelModel();
        cm.id = getStringOrDefault(c, COL_CH_ID);
        cm.tvgName = getStringOrDefault(c, COL_TVG_NAME);
        cm.name = getStringOrDefault(c, COL_NAME);
        cm.logo = getStringOrDefault(c, COL_LOGO);
        cm.group = getStringOrDefault(c, COL_GROUP);
        cm.language = getStringOrDefault(c, COL_LANGUAGE);
        cm.type = getStringOrDefault(c, COL_TYPE);
        cm.url = getStringOrDefault(c, COL_URL);
        cm.licenseType = getStringOrDefault(c, COL_LICENSE_TYPE);
        cm.licenseKey = getStringOrDefault(c, COL_LICENSE_KEY);
        cm.manifestType = getStringOrDefault(c, COL_MANIFEST_TYPE);
        cm.userAgent = getStringOrDefault(c, COL_USER_AGENT);
        cm.cookie = getStringOrDefault(c, COL_COOKIE);
        int favCol = c.getColumnIndex(COL_IS_FAVORITE);
        cm.isFavorite = favCol != -1 && c.getInt(favCol) == 1;
        cm.originPort = getStringOrDefault(c, COL_ORIGIN_PORT);
        cm.catchup = getStringOrDefault(c, COL_CATCHUP);
        cm.catchupDays = getStringOrDefault(c, COL_CATCHUP_DAYS);
        cm.catchupSource = getStringOrDefault(c, COL_CATCHUP_SOURCE);
        return cm;
    }

    private String getStringOrDefault(Cursor c, String colName) {
        int idx = c.getColumnIndex(colName);
        if (idx != -1 && !c.isNull(idx)) {
            return c.getString(idx);
        }
        return "";
    }
}
