package com.termux.sky.hanaplayer;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

public class EpgDatabaseHelper extends SQLiteOpenHelper {

    private static final String TAG = "EpgDatabaseHelper";
    private static final String DATABASE_NAME = "epg_data.db";
    private static final int DATABASE_VERSION = 1;

    public static final String TABLE_PROGRAMS = "epg_programs";
    public static final String COL_ID = "id";
    public static final String COL_CHANNEL_KEY = "channel_key";
    public static final String COL_TITLE = "title";
    public static final String COL_START_MS = "start_ms";
    public static final String COL_END_MS = "end_ms";

    private static EpgDatabaseHelper instance;

    public static synchronized EpgDatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new EpgDatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }

    private EpgDatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.enableWriteAheadLogging();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_PROGRAMS + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_CHANNEL_KEY + " TEXT NOT NULL, "
                + COL_TITLE + " TEXT NOT NULL, "
                + COL_START_MS + " INTEGER NOT NULL, "
                + COL_END_MS + " INTEGER NOT NULL);";
        db.execSQL(createTable);

        String createIndex = "CREATE INDEX idx_epg_lookup ON " + TABLE_PROGRAMS
                + " (" + COL_CHANNEL_KEY + ", " + COL_START_MS + ", " + COL_END_MS + ");";
        db.execSQL(createIndex);

        String createTimeIndex = "CREATE INDEX idx_epg_end_ms ON " + TABLE_PROGRAMS
                + " (" + COL_END_MS + ");";
        db.execSQL(createTimeIndex);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_PROGRAMS);
        onCreate(db);
    }

    public void insertProgramsBatch(List<EpgProgramRecord> records) {
        if (records == null || records.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (EpgProgramRecord record : records) {
                ContentValues cv = new ContentValues();
                cv.put(COL_CHANNEL_KEY, record.channelKey);
                cv.put(COL_TITLE, record.title);
                cv.put(COL_START_MS, record.startMs);
                cv.put(COL_END_MS, record.endMs);
                db.insert(TABLE_PROGRAMS, null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<EpgManager.EpgProgramItem> getProgramsForKeys(List<String> keys, long minEndMs, long maxStartMs) {
        List<EpgManager.EpgProgramItem> result = new ArrayList<>();
        if (keys == null || keys.isEmpty()) return result;

        SQLiteDatabase db = getReadableDatabase();
        StringBuilder whereClause = new StringBuilder(COL_CHANNEL_KEY + " IN (");
        String[] args = new String[keys.size() + 2];
        for (int i = 0; i < keys.size(); i++) {
            whereClause.append(i == 0 ? "?" : ",?");
            args[i] = keys.get(i);
        }
        whereClause.append(") AND " + COL_END_MS + " >= ? AND " + COL_START_MS + " <= ?");
        args[keys.size()] = String.valueOf(minEndMs);
        args[keys.size() + 1] = String.valueOf(maxStartMs);

        try (Cursor cursor = db.query(
                TABLE_PROGRAMS,
                new String[]{COL_TITLE, COL_START_MS, COL_END_MS},
                whereClause.toString(),
                args,
                null,
                null,
                COL_START_MS + " ASC"
        )) {
            while (cursor.moveToNext()) {
                String title = cursor.getString(0);
                long startMs = cursor.getLong(1);
                long endMs = cursor.getLong(2);
                result.add(new EpgManager.EpgProgramItem(title, startMs, endMs));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying EPG programs", e);
        }
        return result;
    }

    public EpgManager.EpgProgramItem getCurrentProgramForKeys(List<String> keys, long now) {
        if (keys == null || keys.isEmpty()) return null;

        SQLiteDatabase db = getReadableDatabase();
        StringBuilder whereClause = new StringBuilder(COL_CHANNEL_KEY + " IN (");
        String[] args = new String[keys.size() + 2];
        for (int i = 0; i < keys.size(); i++) {
            whereClause.append(i == 0 ? "?" : ",?");
            args[i] = keys.get(i);
        }
        whereClause.append(") AND " + COL_START_MS + " <= ? AND " + COL_END_MS + " > ?");
        args[keys.size()] = String.valueOf(now);
        args[keys.size() + 1] = String.valueOf(now);

        try (Cursor cursor = db.query(
                TABLE_PROGRAMS,
                new String[]{COL_TITLE, COL_START_MS, COL_END_MS},
                whereClause.toString(),
                args,
                null,
                null,
                COL_START_MS + " DESC",
                "1"
        )) {
            if (cursor.moveToFirst()) {
                String title = cursor.getString(0);
                long startMs = cursor.getLong(1);
                long endMs = cursor.getLong(2);
                return new EpgManager.EpgProgramItem(title, startMs, endMs);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying current EPG program", e);
        }
        return null;
    }

    public void purgeOldPrograms(long cutoffMs) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(TABLE_PROGRAMS, COL_END_MS + " < ?", new String[]{String.valueOf(cutoffMs)});
        } catch (Exception e) {
            Log.e(TAG, "Error purging old EPG programs", e);
        }
    }

    public void clearAllData() {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(TABLE_PROGRAMS, null, null);
        } catch (Exception e) {
            Log.e(TAG, "Error clearing EPG database", e);
        }
    }

    public boolean hasPrograms() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT 1 FROM " + TABLE_PROGRAMS + " LIMIT 1", null)) {
                return c.moveToFirst();
            }
        } catch (Exception e) {
            return false;
        }
    }

    public static class EpgProgramRecord {
        public final String channelKey;
        public final String title;
        public final long startMs;
        public final long endMs;

        public EpgProgramRecord(String channelKey, String title, long startMs, long endMs) {
            this.channelKey = channelKey;
            this.title = title;
            this.startMs = startMs;
            this.endMs = endMs;
        }
    }
}
