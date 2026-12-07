package com.termux.sky.tv_home_preview;

import android.annotation.SuppressLint;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.tvprovider.media.tv.PreviewChannel;
import androidx.tvprovider.media.tv.PreviewChannelHelper;
import androidx.tvprovider.media.tv.PreviewProgram;
import androidx.tvprovider.media.tv.TvContractCompat;

import com.termux.sky.plugin_parser.ChannelModel;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("RestrictedApi")
public class FavoriteChannelsManager {

    private static final String TAG = "TV_FAVORITES";
    private static final String PREF_NAME = "tv_home_prefs_v3";
    private static final String KEY_FAV_CHANNEL_ID = "favorite_channel_id";

    public static void syncFavoritesToHome(final Context context, final List<ChannelModel> allChannels) {
        if (context == null || allChannels == null) return;
        final Context appContext = context.getApplicationContext();

        TvHomeScreenHelper.getExecutor().execute(() -> {
            try {
                long channelId = getOrCreateFavoriteChannelRow(appContext);
                if (channelId == -1) return;

                ContentResolver resolver = appContext.getContentResolver();
                Uri programsUri = TvContractCompat.buildPreviewProgramsUriForChannel(channelId);

                // Clear old favorite preview programs
                resolver.delete(programsUri, null, null);

                ArrayList<ContentProviderOperation> operations = new ArrayList<>();
                int weight = allChannels.size();

                for (ChannelModel channel : allChannels) {
                    if (channel != null && channel.isFavorite) {
                        String deepLink = TvHomeScreenHelper.buildDeepLink(channel, "favorites");

                        PreviewProgram.Builder builder = new PreviewProgram.Builder()
                                .setChannelId(channelId)
                                .setTitle(channel.name != null ? channel.name : "")
                                .setIntentUri(Uri.parse(deepLink))
                                .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
                                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_4_3)
                                .setWeight(weight--);

                        if (channel.logo != null && !channel.logo.trim().isEmpty()) {
                            try {
                                builder.setPosterArtUri(Uri.parse(channel.logo));
                            } catch (Exception ignored) {}
                        }

                        PreviewProgram program = builder.build();
                        operations.add(ContentProviderOperation.newInsert(TvContractCompat.PreviewPrograms.CONTENT_URI)
                                .withValues(program.toContentValues())
                                .build());
                    }
                }

                if (!operations.isEmpty()) {
                    resolver.applyBatch(TvContractCompat.AUTHORITY, operations);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error syncing favorite channel row", e);
            }
        });
    }

    private static long getOrCreateFavoriteChannelRow(@NonNull Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long id = prefs.getLong(KEY_FAV_CHANNEL_ID, -1);

        if (id == -1) {
            if (!TvHomeScreenHelper.isTvProviderSupported(context)) {
                return -1;
            }
            try {
                PreviewChannel channel = new PreviewChannel.Builder()
                        .setDisplayName("Favorite Channels")
                        .setDescription("Your top choices")
                        .build();

                PreviewChannelHelper helper = new PreviewChannelHelper(context);
                id = helper.publishChannel(channel);

                if (id != -1) {
                    prefs.edit().putLong(KEY_FAV_CHANNEL_ID, id).apply();
                    TvHomeScreenHelper.writeChannelLogo(context, id);
                    TvContractCompat.requestChannelBrowsable(context, id);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to create preview favorite channel row", e);
            }
        }
        return id;
    }
}
