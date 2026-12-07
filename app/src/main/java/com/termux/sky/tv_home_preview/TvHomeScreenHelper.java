package com.termux.sky.tv_home_preview;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.tvprovider.media.tv.PreviewChannel;
import androidx.tvprovider.media.tv.PreviewChannelHelper;
import androidx.tvprovider.media.tv.TvContractCompat;

import com.termux.R;
import com.termux.sky.hanaplayer.HanaPlayerActivity;
import com.termux.sky.plugin_parser.ChannelModel;

import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressLint("RestrictedApi")
public class TvHomeScreenHelper {

    private static final String TAG = "TvHomeScreenHelper";

    // Single-thread executor for TvProvider background operations
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    public static ExecutorService getExecutor() {
        return EXECUTOR;
    }

    public static boolean isTvProviderSupported(@NonNull Context context) {
        return context.getPackageManager().resolveContentProvider(TvContractCompat.AUTHORITY, 0) != null;
    }

    public static long createPreviewChannel(@NonNull Context context) {
        if (!isTvProviderSupported(context)) {
            Log.w(TAG, "TvProvider not found. This device likely doesn't support TV Channels.");
            return -1;
        }

        try {
            Intent appLaunchIntent = new Intent(context, HanaPlayerActivity.class);
            appLaunchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            String intentUriString = appLaunchIntent.toUri(Intent.URI_INTENT_SCHEME);

            PreviewChannel channel = new PreviewChannel.Builder()
                    .setDisplayName("Recent Channels")
                    .setDescription("Continue watching channels")
                    .setAppLinkIntentUri(Uri.parse(intentUriString))
                    .build();

            PreviewChannelHelper helper = new PreviewChannelHelper(context);
            long channelId = helper.publishChannel(channel);

            if (channelId != -1) {
                writeChannelLogo(context, channelId);
                TvContractCompat.requestChannelBrowsable(context, channelId);
            }

            return channelId;
        } catch (Exception e) {
            Log.e(TAG, "Failed to create preview channel", e);
            return -1;
        }
    }

    public static String buildDeepLink(@Nullable ChannelModel channel, @NonNull String playlistType) {
        if (channel == null) return "";

        String url = channel.url != null ? channel.url : "";
        String name = channel.name != null ? channel.name : "";
        String license = channel.licenseKey != null ? channel.licenseKey : "";
        String userAgent = channel.userAgent != null ? channel.userAgent : "";

        return "hanaplayer://play?" +
                "url=" + Uri.encode(url) +
                "&name=" + Uri.encode(name) +
                "&license=" + Uri.encode(license) +
                "&user_agent=" + Uri.encode(userAgent) +
                "&playlist_type=" + Uri.encode(playlistType);
    }

    public static void writeChannelLogo(@NonNull Context context, long channelId) {
        try {
            Drawable drawable = ContextCompat.getDrawable(context, R.mipmap.ic_launcher);
            if (drawable == null) {
                Log.e(TAG, "Could not find logo resource.");
                return;
            }

            Bitmap bitmap = getBitmapFromDrawable(drawable);
            Uri logoUri = TvContractCompat.buildChannelLogoUri(channelId);

            try (OutputStream outputStream = context.getContentResolver().openOutputStream(logoUri)) {
                if (outputStream != null) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
                    outputStream.flush();
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to write channel logo", e);
        }
    }

    public static Bitmap getBitmapFromDrawable(@NonNull Drawable drawable) {
        if (drawable instanceof BitmapDrawable) {
            return ((BitmapDrawable) drawable).getBitmap();
        }

        int width = drawable.getIntrinsicWidth() > 0 ? drawable.getIntrinsicWidth() : 256;
        int height = drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : 256;

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);

        return bitmap;
    }
}
