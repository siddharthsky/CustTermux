package com.termux.sky.play_master;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import androidx.media3.common.util.UnstableApi;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

import com.termux.R;
import com.termux.sky.TxUtils;

public class PlaybackNotificationHelper {

    private static final String CHANNEL_ID = "hana_channel_playback_channel";
    private static final String CHANNEL_NAME = "Hana Media Playback";
    private static final int NOTIFICATION_ID = 50060;

    public static final String ACTION_PIP_PREV = "com.termux.sky.play_master.PIP_PREV";
    public static final String ACTION_PIP_NEXT = "com.termux.sky.play_master.PIP_NEXT";
    public static final String ACTION_PIP_PLAY_PAUSE = "com.termux.sky.play_master.PIP_PLAY_PAUSE";

    private static MediaSessionCompat mediaSession;

    public interface MediaSessionActionListener {
        void onPlay();
        void onPause();
        void onSkipToPrevious();
        void onSkipToNext();
    }

    private static MediaSessionActionListener actionListener;

    public static void setMediaSessionActionListener(MediaSessionActionListener listener) {
        actionListener = listener;
    }

    /**
     * Shows or updates the native Android System Media Player notification (MediaSession + MediaStyle)
     * with Play/Pause, Previous, Next actions for phone/tablet devices. TV devices are ignored.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static void showPlayingNotification(Context context, String channelName, String logoUrl, boolean isPlaying) {
        if (context == null) return;

        // Only show status bar media notification on phone / tablet
        if (TxUtils.isTVDevice(context)) {
            return;
        }

        String displayTitle = (channelName != null && !channelName.trim().isEmpty())
            ? channelName
            : "Channel Stream";

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Shows system media controls when playing a channel");
            nm.createNotificationChannel(channel);
        }

        // Initialize MediaSessionCompat for Android System Media Controls
        if (mediaSession == null) {
            mediaSession = new MediaSessionCompat(context.getApplicationContext(), "HanaPlayerMediaSession");
            mediaSession.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
            mediaSession.setCallback(new MediaSessionCompat.Callback() {
                @Override
                public void onPlay() {
                    if (actionListener != null) {
                        actionListener.onPlay();
                    } else {
                        Intent i = new Intent(ACTION_PIP_PLAY_PAUSE).setPackage(context.getPackageName());
                        context.sendBroadcast(i);
                    }
                }

                @Override
                public void onPause() {
                    if (actionListener != null) {
                        actionListener.onPause();
                    } else {
                        Intent i = new Intent(ACTION_PIP_PLAY_PAUSE).setPackage(context.getPackageName());
                        context.sendBroadcast(i);
                    }
                }

                @Override
                public void onSkipToPrevious() {
                    if (actionListener != null) {
                        actionListener.onSkipToPrevious();
                    } else {
                        Intent i = new Intent(ACTION_PIP_PREV).setPackage(context.getPackageName());
                        context.sendBroadcast(i);
                    }
                }

                @Override
                public void onSkipToNext() {
                    if (actionListener != null) {
                        actionListener.onSkipToNext();
                    } else {
                        Intent i = new Intent(ACTION_PIP_NEXT).setPackage(context.getPackageName());
                        context.sendBroadcast(i);
                    }
                }

                @Override
                public void onStop() {
                    cancelPlayingNotification(context);
                }
            });
        }

        // Update MediaSession PlaybackState
        long actions = PlaybackStateCompat.ACTION_PLAY
            | PlaybackStateCompat.ACTION_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
            | PlaybackStateCompat.ACTION_STOP;

        int playbackState = isPlaying ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED;
        PlaybackStateCompat state = new PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(playbackState, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
            .build();
        mediaSession.setPlaybackState(state);

        // Update MediaSession Metadata
        MediaMetadataCompat.Builder metaBuilder = new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, displayTitle)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Hana Player")
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Live Channel");
        mediaSession.setMetadata(metaBuilder.build());

        if (!mediaSession.isActive()) {
            mediaSession.setActive(true);
        }

        // PendingIntent to launch/return to ExoPlayerActivityDRM
        Intent contentIntent = new Intent(context, ExoPlayerActivityDRM.class);
        contentIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pendingContentIntent = PendingIntent.getActivity(context, 0, contentIntent, pendingFlags);

        // PendingIntents for Notification Action buttons
        Intent prevIntent = new Intent(ACTION_PIP_PREV).setPackage(context.getPackageName());
        PendingIntent pPrev = PendingIntent.getBroadcast(context, 101, prevIntent, pendingFlags);

        Intent playPauseIntent = new Intent(ACTION_PIP_PLAY_PAUSE).setPackage(context.getPackageName());
        PendingIntent pPlayPause = PendingIntent.getBroadcast(context, 102, playPauseIntent, pendingFlags);

        Intent nextIntent = new Intent(ACTION_PIP_NEXT).setPackage(context.getPackageName());
        PendingIntent pNext = PendingIntent.getBroadcast(context, 103, nextIntent, pendingFlags);

        NotificationCompat.Action actionPrev = new NotificationCompat.Action(
            R.drawable.tx_prev_exo, "Previous", pPrev);

        NotificationCompat.Action actionPlayPause = new NotificationCompat.Action(
            isPlaying ? R.drawable.tx_pause_exo : R.drawable.tx_play_exo,
            isPlaying ? "Pause" : "Play",
            pPlayPause);

        NotificationCompat.Action actionNext = new NotificationCompat.Action(
            R.drawable.tx_next_exo, "Next", pNext);

        MediaStyle mediaStyle = new MediaStyle()
            .setMediaSession(mediaSession.getSessionToken())
            .setShowActionsInCompactView(0, 1, 2);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.tx_hana_player_sm)
            .setContentTitle(displayTitle)
            .setContentText(isPlaying ? "Playing • Live Channel" : "Paused • Live Channel")
            .setSubText("Hana Player")
            .setContentIntent(pendingContentIntent)
            .setOngoing(isPlaying)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(actionPrev)
            .addAction(actionPlayPause)
            .addAction(actionNext)
            .setStyle(mediaStyle);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }

        nm.notify(NOTIFICATION_ID, builder.build());

        // Asynchronously load channel logo for Large Icon and Media Metadata Album Art
        if (logoUrl != null && !logoUrl.trim().isEmpty()) {
            try {
                Glide.with(context.getApplicationContext())
                    .asBitmap()
                    .load(logoUrl.trim())
                    .into(new CustomTarget<Bitmap>() {
                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                            try {
                                builder.setLargeIcon(resource);
                                nm.notify(NOTIFICATION_ID, builder.build());

                                if (mediaSession != null) {
                                    MediaMetadataCompat.Builder currentMeta = new MediaMetadataCompat.Builder()
                                        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, displayTitle)
                                        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Hana Player")
                                        .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Live Channel")
                                        .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, resource)
                                        .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, resource);
                                    mediaSession.setMetadata(currentMeta.build());
                                }
                            } catch (Exception ignored) {}
                        }

                        @Override
                        public void onLoadCleared(@Nullable Drawable placeholder) {}
                    });
            } catch (Exception ignored) {}
        }
    }

    public static void showPlayingNotification(Context context, String channelName) {
        showPlayingNotification(context, channelName, null, true);
    }

    /**
     * Cancels the playing notification and releases the native MediaSession.
     */
    public static void cancelPlayingNotification(Context context) {
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
                mediaSession.release();
            } catch (Exception ignored) {}
            mediaSession = null;
        }

        if (context == null) return;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.cancel(NOTIFICATION_ID);
            } catch (Exception ignored) {}
        }
    }
}
