package com.termux.sky.tv_home_preview;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.tvprovider.media.tv.PreviewProgram;
import androidx.tvprovider.media.tv.TvContractCompat;

import com.termux.sky.plugin_parser.ChannelModel;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("RestrictedApi")
public class RecentChannelsManager {

    private static final String TAG = "TV_HOME";
    private static final int MAX_RECENT_CHANNELS = 10;
    private static final String PREF_NAME = "tv_home_prefs_v3";
    private static final String KEY_CHANNEL_ID = "recent_channel_id";

    public static void addChannelToHome(final Context context, final ChannelModel channel) {
        if (context == null || channel == null || channel.url == null) return;
        final Context appContext = context.getApplicationContext();

        TvHomeScreenHelper.getExecutor().execute(() -> {
            try {
                long channelId = getOrCreateChannel(appContext);
                if (channelId == -1) return;

                ContentResolver resolver = appContext.getContentResolver();

                // Remove existing entry for the same channel name if present
                Uri channelUri = TvContractCompat.buildPreviewProgramsUriForChannel(channelId);
                String[] projection = {BaseColumns._ID, TvContractCompat.PreviewPrograms.COLUMN_TITLE};

                try (Cursor cursor = resolver.query(channelUri, projection, null, null, null)) {
                    if (cursor != null) {
                        while (cursor.moveToNext()) {
                            String existingTitle = cursor.getString(cursor.getColumnIndexOrThrow(TvContractCompat.PreviewPrograms.COLUMN_TITLE));
                            if (channel.name != null && channel.name.equals(existingTitle)) {
                                long internalId = cursor.getLong(cursor.getColumnIndexOrThrow(BaseColumns._ID));
                                resolver.delete(TvContractCompat.buildPreviewProgramUri(internalId), null, null);
                            }
                        }
                    }
                }

                String deepLink = TvHomeScreenHelper.buildDeepLink(channel, "recents");
                int currentTimestampSeconds = (int) (System.currentTimeMillis() / 1000);

                PreviewProgram.Builder builder = new PreviewProgram.Builder()
                        .setChannelId(channelId)
                        .setTitle(channel.name != null ? channel.name : "")
                        .setIntentUri(Uri.parse(deepLink))
                        .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
                        .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_4_3)
                        .setWeight(currentTimestampSeconds);

                if (channel.logo != null && !channel.logo.trim().isEmpty()) {
                    try {
                        builder.setPosterArtUri(Uri.parse(channel.logo));
                    } catch (Exception ignored) {}
                }

                PreviewProgram program = builder.build();
                resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, program.toContentValues());

                pruneOldPrograms(appContext, channelId);

            } catch (IllegalArgumentException e) {
                Log.e(TAG, "Unknown URL: device likely missing TvProvider", e);
            } catch (Exception e) {
                Log.e(TAG, "Error adding channel to home screen", e);
            }
        });
    }

    private static long getOrCreateChannel(@NonNull Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long id = prefs.getLong(KEY_CHANNEL_ID, -1);
        if (id == -1) {
            id = TvHomeScreenHelper.createPreviewChannel(context);
            if (id != -1) {
                prefs.edit().putLong(KEY_CHANNEL_ID, id).apply();
            }
        }
        return id;
    }

    private static void pruneOldPrograms(@NonNull Context context, long channelId) {
        ContentResolver resolver = context.getContentResolver();
        Uri uri = TvContractCompat.buildPreviewProgramsUriForChannel(channelId);
        try (Cursor cursor = resolver.query(uri, new String[]{BaseColumns._ID}, null, null, BaseColumns._ID + " DESC")) {
            if (cursor != null && cursor.getCount() > MAX_RECENT_CHANNELS) {
                cursor.moveToPosition(MAX_RECENT_CHANNELS - 1);
                while (cursor.moveToNext()) {
                    long idToDelete = cursor.getLong(0);
                    resolver.delete(TvContractCompat.buildPreviewProgramUri(idToDelete), null, null);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error pruning old preview programs", e);
        }
    }

    @NonNull
    public static List<ChannelModel> getRecentChannels(@NonNull Context context) {
        List<ChannelModel> recentList = new ArrayList<>();
        try {
            long channelId = getOrCreateChannel(context);
            if (channelId == -1) return recentList;

            ContentResolver resolver = context.getContentResolver();
            Uri channelUri = TvContractCompat.buildPreviewProgramsUriForChannel(channelId);

            try (Cursor cursor = resolver.query(channelUri, null, null, null, "weight DESC")) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        try {
                            PreviewProgram program = PreviewProgram.fromCursor(cursor);
                            Uri intentUri = program.getIntentUri();
                            if (intentUri != null) {
                                ChannelModel model = new ChannelModel();
                                model.url = intentUri.getQueryParameter("url");
                                model.name = intentUri.getQueryParameter("name");
                                model.licenseKey = intentUri.getQueryParameter("license");
                                model.userAgent = intentUri.getQueryParameter("user_agent");
                                Uri posterUri = program.getPosterArtUri();
                                model.logo = posterUri != null ? posterUri.toString() : null;

                                if (model.url != null && !model.url.isEmpty()) {
                                    recentList.add(model);
                                }
                            }
                        } catch (Exception e) {
                            Log.w(TAG, "Failed to parse preview program from cursor", e);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching recent channels", e);
        }
        return recentList;
    }
}
