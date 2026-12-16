package com.termux.sky.play_master;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import java.net.Inet4Address;
import java.net.InetAddress;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import android.net.Uri;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback;
import androidx.media3.exoplayer.drm.UnsupportedDrmException;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.util.EventLogger;

import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

@OptIn(markerClass = UnstableApi.class)
public class DrmActivationService extends Service {

    private static final String TAG = "DRM_SERVICE_LOGS";
    private ExoPlayer player;
    private Handler mainHandler;
    private boolean isRunning = false;
    private int targetPort = 8180;
    private String targetPlaylistUrl = "";
    
    public enum ActivationMode {
        ORIGINAL_FULL_PLAYBACK,      // Option 0: Original standard ExoPlayer behavior
        ULTRA_FAST_MINIMAL_BUFFER,   // Option 1: Fast registration (0.5s buffer + lowest quality + muted + stops instantly)
        MANIFEST_AND_DRM_ONLY        // Option 2: No A/V chunk downloads (Manifest & DRM license request only)
    }

    // SELECT YOUR DESIRED MODE HERE:
    private ActivationMode currentActivationMode = ActivationMode.ULTRA_FAST_MINIMAL_BUFFER;

    // FORCE DRM CHECK (Set to true to bypass 30-min cache & IP check, forcing activation every time):
    private boolean forceDrmCheck = false;


    private interface PlaybackCallback {
        void onSuccess();
        void onError(String reason);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        M3UParser.checkAndMigrateCacheIfNeeded(this);

        startForeground(8180, createSilentNotification());
    }

    private android.app.Notification createSilentNotification() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            android.app.NotificationChannel channel = new android.app.NotificationChannel(
                "drm_activation_channel", "Background Activation", android.app.NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Verifying premium access in the background");
            channel.setSound(null, null);
            android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }

        return new androidx.core.app.NotificationCompat.Builder(this, "drm_activation_channel")
            .setContentTitle("Initializing Player")
            .setContentText("Please wait...")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "Service started. Sequence initiated.");

        boolean forceActivation = (intent != null && intent.getBooleanExtra("force", false)) || forceDrmCheck;
        if (intent != null) {
            targetPort = intent.getIntExtra("port", 8180);
        }

        SharedPreferences prefs = getSharedPreferences("port_" + targetPort, Context.MODE_PRIVATE);
        String savedIp = prefs.getString("drm_last_ip", "");
        boolean ipChanged = !isSavedIpStillValid(savedIp);

        long lastActivationTime = prefs.getLong("drm_activation_timestamp", 0L);
        long currentTime = System.currentTimeMillis();
        long thirtyMinutesMs = 30 * 60 * 1000L;
        boolean isExpired = (currentTime - lastActivationTime) > thirtyMinutesMs;

        if (!forceActivation && !ipChanged && !isExpired) {
            Log.d(TAG, "========================================================");
            Log.d(TAG, " [SKIPPED] DRM Activation skipped.");
            Log.d(TAG, " Reason: Already activated on current IP within last 30 minutes (IP=" + savedIp + ", age=" + ((currentTime - lastActivationTime) / 60000) + " mins).");
            Log.d(TAG, "========================================================");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        } else {
            StringBuilder reason = new StringBuilder();
            if (forceActivation) reason.append("Force flag requested (Intent extra or forceDrmCheck variable); ");
            if (ipChanged) reason.append("IP address changed or invalid (saved: ").append(savedIp).append("); ");
            if (isExpired) reason.append("30-min activation timeout expired (last active: ").append(lastActivationTime == 0L ? "never" : ((currentTime - lastActivationTime) / 60000) + " mins ago").append("); ");

            Log.d(TAG, "========================================================");
            Log.d(TAG, " [STARTED] DRM Activation required.");
            Log.d(TAG, " Reasons: " + reason);
            Log.d(TAG, "========================================================");
        }

        List<Plugin> plugins = PluginStorage.load(this);
        for (Plugin plugin : plugins) {
            if (plugin.port == targetPort) {
                targetPlaylistUrl = plugin.playlist;
                break;
            }
        }

        if (targetPlaylistUrl == null || targetPlaylistUrl.isEmpty()) {
            Log.e(TAG, "Plugin with port " + targetPort + " not found or has no playlist URL. Stopping.");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (isRunning) {
            Log.d(TAG, "Sequence is already running. Ignoring duplicate start.");
            return START_NOT_STICKY;
        }

        if (!isNetworkAvailable()) {
            Log.e(TAG, "No internet connection available. Stopping service.");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        isRunning = true;
        Log.d(TAG, "Internet is good. Starting Phase 1: Activate existing channel.");
        phase1ActivateExisting();

        return START_NOT_STICKY;
    }

    private ChannelData loadChannelData() {
        List<ChannelModel> channels = M3UParser.getFromPrefs(this, String.valueOf(targetPort));
        if (channels.isEmpty()) {
            return null;
        }
        ChannelModel ch = channels.get(0);
        ChannelData data = new ChannelData();
        data.dashManifestUrl = ch.url;
        data.clearKeyLicenseUrl = ch.licenseKey;
        data.licenseType = ch.licenseType;
        data.userAgent = ch.userAgent;
        data.cookie = ch.cookie;
        data.origin = null;
        data.referer = null;

        try {
            if (data.dashManifestUrl != null && data.dashManifestUrl.contains("|")) {
                String[] parts = data.dashManifestUrl.split("\\|");
                data.dashManifestUrl = parts[0].trim();
                for (int i = 1; i < parts.length; i++) {
                    String part = parts[i].trim();
                    String lowerPart = part.toLowerCase();
                    if (lowerPart.startsWith("origin=")) data.origin = part.substring(7);
                    else if (lowerPart.startsWith("referer=")) data.referer = part.substring(8);
                    else if (lowerPart.startsWith("user-agent=")) data.userAgent = part.substring(11);
                    else if (lowerPart.startsWith("cookie=")) data.cookie = part.substring(7);
                }
            }
            if (data.dashManifestUrl != null) {
                data.dashManifestUrl = data.dashManifestUrl.replaceAll("&$", "");
            }
        } catch (Exception e) {
            Log.e(TAG, "URL Decoding failed", e);
        }
        return data;
    }

    private static class ChannelData {
        String dashManifestUrl = "";
        String clearKeyLicenseUrl = "";
        String licenseType = "";
        String userAgent = "";
        String cookie = "";
        String origin = null;
        String referer = null;
    }

    private void phase1ActivateExisting() {
        ChannelData data = loadChannelData();

        if (data == null || data.dashManifestUrl.isEmpty() || data.clearKeyLicenseUrl.isEmpty()) {
            Log.e(TAG, "Phase 1: Existing URLs missing. Moving to Phase 2 directly.");
            phase2FetchNewData(true);
        } else {
            Log.d(TAG, "Phase 1: Found existing URLs. Attempting activation...");

            startPlaybackSequence(data.dashManifestUrl, data.clearKeyLicenseUrl, data.licenseType, data.userAgent, data.cookie, data.origin, data.referer, false, new PlaybackCallback() {
                @Override
                public void onSuccess() {
                    Log.d(TAG, "Phase 1 Success: Channel played successfully for 15s. Skipping Phase 2.");
                    stopSelf();
                }

                @Override
                public void onError(String reason) {
                    Log.w(TAG, "Phase 1 Failed (" + reason + "). Falling back to Phase 2 to fetch new URLs.");

                    phase2FetchNewData(true);
                }
            });
        }
    }

    private void phase2FetchNewData(boolean needsPhase3Activation) {
        Log.d(TAG, "Phase 2: Fetching new playlist data in background...");

        Executors.newSingleThreadExecutor().execute(() -> {
            String playlistUrl = targetPlaylistUrl;
            String portStr = String.valueOf(targetPort);
            String content = downloadUrl(playlistUrl);

            mainHandler.post(() -> {
                if (content != null && !content.isEmpty()) {
                    List<ChannelModel> channels = M3UParser.parse(content);
                    if (!channels.isEmpty()) {

                        if (M3UParser.existsInPrefs(DrmActivationService.this, portStr)) {
                            List<ChannelModel> existingChannels = M3UParser.getFromPrefs(DrmActivationService.this, portStr);
                            Set<String> favoriteUrls = new HashSet<>();
                            for (ChannelModel oldCh : existingChannels) {
                                if (oldCh.isFavorite && oldCh.url != null) {
                                    favoriteUrls.add(oldCh.url);
                                }
                            }
                            for (ChannelModel newCh : channels) {
                                if (newCh.url != null && favoriteUrls.contains(newCh.url)) {
                                    newCh.isFavorite = true;
                                }
                            }
                        }

                        M3UParser.saveToPrefs(DrmActivationService.this, portStr, channels);
                        Log.d(TAG, "Phase 2: Refresh successful! Data saved.");

                        if (needsPhase3Activation) {
                            phase3ActivateNewData();
                        } else {
                            Log.d(TAG, "Phase 2 completed silently. Service stopping.");
                            stopSelf();
                        }
                        return;
                    }
                }

                Log.e(TAG, "Phase 2: Failed to fetch or parse playlist. Stopping.");
                stopSelf();
            });
        });
    }

    private void phase3ActivateNewData() {
        ChannelData data = loadChannelData();

        if (data == null || data.dashManifestUrl.isEmpty() || data.clearKeyLicenseUrl.isEmpty()) {
            Log.e(TAG, "Phase 3: New URLs missing. Stopping service.");
            stopSelf();
        } else {
            Log.d(TAG, "Phase 3: Found new URLs. Activating...");

            startPlaybackSequence(data.dashManifestUrl, data.clearKeyLicenseUrl, data.licenseType, data.userAgent, data.cookie, data.origin, data.referer, true, new PlaybackCallback() {
                @Override
                public void onSuccess() {
                    Log.d(TAG, "Phase 3 Success: DRM Sequence Complete.");
                    stopSelf();
                }

                @Override
                public void onError(String reason) {
                    Log.e(TAG, "Phase 3 Failed (" + reason + "). Aborting.");
                    stopSelf();
                }
            });
        }
    }

    private static final int FORMAT_AUTO = -1;
    private static final int FORMAT_DASH = 0;
    private static final int FORMAT_HLS = 1;
    private static final int FORMAT_PROGRESSIVE = 2;

    private int detectInitialFormat(String videoUrl, String licenseUrl) {
        if (licenseUrl != null && !licenseUrl.trim().isEmpty()) {
            return FORMAT_DASH;
        }
        if (videoUrl != null) {
            String lower = videoUrl.toLowerCase();
            if (lower.contains(".mpd")) return FORMAT_DASH;
            if (lower.contains(".m3u8") || lower.contains("index.php") || lower.contains("stream.php")) {
                return FORMAT_HLS;
            }
            if (lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".ts")) {
                return FORMAT_PROGRESSIVE;
            }
        }
        return FORMAT_AUTO;
    }

    private boolean isWidevineUrlOrType(String licenseUrl, String licenseType) {
        if (licenseUrl == null || licenseUrl.isEmpty()) return false;
        if (licenseUrl.toLowerCase().contains("clearkey")) return false;
        return licenseUrl.toLowerCase().contains("widevine")
            || licenseUrl.toLowerCase().contains("wv")
            || licenseUrl.toLowerCase().contains("/key/")
            || licenseUrl.toLowerCase().contains("/license/")
            || licenseUrl.toLowerCase().contains("_key")
            || licenseUrl.toLowerCase().contains("allowip")
            || (licenseType != null && licenseType.toLowerCase().contains("widevine"));
    }

    private void startPlaybackSequence(String dashManifestUrl, String clearKeyLicenseUrl, String licenseType, String userAgent, String cookie, String origin, String referer, boolean isLastTry, PlaybackCallback callback) {
        SharedPreferences prefs = getSharedPreferences("port_" + targetPort, Context.MODE_PRIVATE);
        int savedFormat = prefs.getInt("ch_0_working_format", -999);
        boolean hasSavedWidevine = prefs.contains("ch_0_working_is_widevine");

        int initialFormat;
        boolean initialIsWidevine;
        boolean isUsingSavedConfig = false;

        if (savedFormat != -999 && hasSavedWidevine) {
            initialFormat = savedFormat;
            initialIsWidevine = prefs.getBoolean("ch_0_working_is_widevine", false);
            isUsingSavedConfig = true;
            Log.d(TAG, "Loaded saved working configuration: format=" + initialFormat + ", isWidevine=" + initialIsWidevine);
        } else {
            initialFormat = detectInitialFormat(dashManifestUrl, clearKeyLicenseUrl);
            initialIsWidevine = isWidevineUrlOrType(clearKeyLicenseUrl, licenseType);
            Log.d(TAG, "No saved config found. Using auto-detected config: format=" + initialFormat + ", isWidevine=" + initialIsWidevine);
        }

        startPlaybackInternal(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, isLastTry, initialFormat, initialIsWidevine, 0, isUsingSavedConfig, callback);
    }

    private void startPlaybackInternal(String dashManifestUrl, String clearKeyLicenseUrl, String licenseType, String userAgent, String cookie, String origin, String referer, boolean isLastTry, int formatTrackIndex, boolean isWidevine, int attemptCount, boolean isUsingSavedConfig, PlaybackCallback callback) {
        Log.d(TAG, "--- DRM Activation Details (Format Index: " + formatTrackIndex + ", Widevine: " + isWidevine + ", Attempt " + attemptCount + ", SavedConfig: " + isUsingSavedConfig + ") ---");
        Log.d(TAG, "URL: " + dashManifestUrl);
        Log.d(TAG, "LIC: " + clearKeyLicenseUrl);
        Log.d(TAG, "-----------------------------------------------------------------------------------------");

        releasePlayer();

        ExoPlayer.Builder playerBuilder = new ExoPlayer.Builder(this);

        if (currentActivationMode == ActivationMode.ULTRA_FAST_MINIMAL_BUFFER) {
            // Set minimal buffer durations (500ms min, 1000ms max) to save data & RAM
            androidx.media3.exoplayer.DefaultLoadControl loadControl = new androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(1000, 1500, 500, 1000)
                .build();
            playerBuilder.setLoadControl(loadControl);
        }

        player = playerBuilder.build();
        player.setVolume(0f); // Mute audio completely

        androidx.media3.common.TrackSelectionParameters.Builder trackParams = player.getTrackSelectionParameters().buildUpon();

        if (currentActivationMode == ActivationMode.MANIFEST_AND_DRM_ONLY) {
            // Disables A/V stream downloads entirely (Manifest & DRM key fetch only)
            trackParams.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true);
            trackParams.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true);
        } else if (currentActivationMode == ActivationMode.ULTRA_FAST_MINIMAL_BUFFER) {
            // Forces lowest resolution & bitrate (320x240, 100kbps) to download absolute minimal data for server registration
            trackParams.setMaxVideoSize(320, 240);
            trackParams.setMaxVideoBitrate(100_000);
        }
        // If currentActivationMode == ActivationMode.ORIGINAL_FULL_PLAYBACK, no extra track constraints or load control are applied.

        player.setTrackSelectionParameters(trackParams.build());
        player.addAnalyticsListener(new EventLogger(null, TAG + "_EVENT"));

        Runnable[] fireOnceHelper = new Runnable[1];

        // 30s timeout for saved configuration to allow Widevine DRM license acquisition & manifest download, 15s for fallback/unsaved attempts
        long timeoutMs = (attemptCount == 0 && isUsingSavedConfig) ? 30000L : 15000L;

        Runnable failsafeRunnable = () -> {
            if (fireOnceHelper[0] != null) fireOnceHelper[0].run();
            handlePlaybackFailure(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, isLastTry, formatTrackIndex, isWidevine, attemptCount, false, "Timeout within " + (timeoutMs / 1000) + "s", callback);
        };
        mainHandler.postDelayed(failsafeRunnable, timeoutMs);

        fireOnceHelper[0] = () -> {
            mainHandler.removeCallbacks(failsafeRunnable);
            releasePlayer();
            fireOnceHelper[0] = null;
        };

        player.addListener(new Player.Listener() {
            boolean isSuccessTriggered = false;

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY && !isSuccessTriggered) {
                    isSuccessTriggered = true;
                    Log.d(TAG, "Playback is READY (Format: " + formatTrackIndex + ", Widevine: " + isWidevine + "). Skipping Phase 2 immediately.");

                    SharedPreferences prefs = getSharedPreferences("port_" + targetPort, Context.MODE_PRIVATE);
                    prefs.edit()
                        .putInt("ch_0_working_format", formatTrackIndex)
                        .putBoolean("ch_0_working_is_widevine", isWidevine)
                        .putLong("drm_activation_timestamp", System.currentTimeMillis())
                        .putString("drm_last_ip", getCurrentLocalIpAddress())
                        .apply();
                    Log.d(TAG, "Saved working configuration: format=" + formatTrackIndex + ", isWidevine=" + isWidevine);

                    mainHandler.removeCallbacks(failsafeRunnable);

                    if (fireOnceHelper[0] != null) {
                        fireOnceHelper[0].run();

                        Toast.makeText(getApplicationContext(), "Activated DRM.", Toast.LENGTH_SHORT).show();
                        callback.onSuccess();
                    }
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "Player Error during attempt " + attemptCount + " (Format: " + formatTrackIndex + ", Widevine: " + isWidevine + ")", error);

                if (fireOnceHelper[0] != null) {
                    fireOnceHelper[0].run();
                    boolean isDrmErr = error.errorCode == PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR ||
                        error.getCause() instanceof androidx.media3.exoplayer.drm.DrmSession.DrmSessionException;

                    handlePlaybackFailure(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, isLastTry, formatTrackIndex, isWidevine, attemptCount, isDrmErr, error.getMessage(), callback);
                }
            }
        });

        try {
            Map<String, String> headers = new HashMap<>();
            String finalUserAgent = (userAgent != null && !userAgent.isEmpty()) ? userAgent : "Dalvik/2.1.0 (Linux; Android 13)";
            headers.put("User-Agent", finalUserAgent);
            headers.put("Accept", "*/*");
            headers.put("Connection", "keep-alive");

            if (origin != null && !origin.isEmpty()) headers.put("Origin", origin);
            if (referer != null && !referer.isEmpty()) headers.put("Referer", referer);
            if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);

            DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(finalUserAgent)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

            MediaItem.Builder mediaItemBuilder = new MediaItem.Builder().setUri(Uri.parse(dashManifestUrl));
            MediaSource mediaSource;

            DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(dataSourceFactory);

            if (clearKeyLicenseUrl != null && !clearKeyLicenseUrl.isEmpty()) {
                if (isWidevine) {
                    HttpMediaDrmCallback drmCallback = new HttpMediaDrmCallback(
                        clearKeyLicenseUrl,
                        new DefaultHttpDataSource.Factory()
                            .setConnectTimeoutMs(15000)
                            .setReadTimeoutMs(15000)
                            .setDefaultRequestProperties(headers)
                    );

                    DefaultDrmSessionManager drmSessionManager = new DefaultDrmSessionManager.Builder()
                        .setMultiSession(true)
                        .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, uuid -> {
                            try {
                                FrameworkMediaDrm drm = FrameworkMediaDrm.newInstance(uuid);
                                drm.setPropertyString("securityLevel", "L3");
                                return drm;
                            } catch (UnsupportedDrmException e) {
                                throw new IllegalStateException(e);
                            }
                        })
                        .build(drmCallback);

                    mediaSourceFactory.setDrmSessionManagerProvider(mediaItem -> drmSessionManager);
                    mediaItemBuilder.setDrmConfiguration(
                        new MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                            .setLicenseUri(clearKeyLicenseUrl)
                            .setLicenseRequestHeaders(headers)
                            .build()
                    );
                } else {
                    mediaItemBuilder.setDrmConfiguration(
                        new MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                            .setLicenseUri(clearKeyLicenseUrl)
                            .setLicenseRequestHeaders(headers)
                            .setMultiSession(true)
                            .build()
                    );
                }
            }

            switch (formatTrackIndex) {
                case FORMAT_DASH:
                    mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD);
                    mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
                    Log.d(TAG, "Attempting playback as: DASH (MPD)");
                    break;

                case FORMAT_HLS:
                    mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
                    mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
                    Log.d(TAG, "Attempting playback as: HLS (M3U8)");
                    break;

                case FORMAT_PROGRESSIVE:
                    mediaItemBuilder.setMimeType(null);
                    mediaSource = new ProgressiveMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(mediaItemBuilder.build());
                    Log.d(TAG, "Attempting playback as: Progressive");
                    break;

                case FORMAT_AUTO:
                default:
                    mediaItemBuilder.setMimeType(null);
                    mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
                    Log.d(TAG, "Attempting playback as: AUTO (Content-Type detection)");
                    break;
            }

            player.setMediaSource(mediaSource);
            player.prepare();
            player.setPlayWhenReady(true);
        } catch (Exception e) {
            Log.e(TAG, "Exception initializing ExoPlayer on format index " + formatTrackIndex, e);
            if (fireOnceHelper[0] != null) {
                fireOnceHelper[0].run();
                handlePlaybackFailure(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, isLastTry, formatTrackIndex, isWidevine, attemptCount, false, e.getMessage(), callback);
            }
        }
    }

    private void handlePlaybackFailure(String dashManifestUrl, String clearKeyLicenseUrl, String licenseType, String userAgent, String cookie, String origin, String referer, boolean isLastTry, int formatTrackIndex, boolean isWidevine, int attemptCount, boolean isDrmError, String reason, PlaybackCallback callback) {
        int nextAttemptCount = attemptCount + 1;
        if (nextAttemptCount <= 4) {
            int nextFormatIndex = formatTrackIndex;
            boolean nextIsWidevine = isWidevine;

            if (isDrmError && clearKeyLicenseUrl != null && !clearKeyLicenseUrl.isEmpty()) {
                nextIsWidevine = !isWidevine;
                Log.w(TAG, "DRM Error (" + reason + "). Toggling DRM scheme to Widevine=" + nextIsWidevine);
            } else {
                if (formatTrackIndex == FORMAT_AUTO) {
                    nextFormatIndex = (clearKeyLicenseUrl != null && !clearKeyLicenseUrl.isEmpty()) ? FORMAT_DASH : FORMAT_HLS;
                } else {
                    nextFormatIndex = (formatTrackIndex + 1) % 3;
                }
                Log.w(TAG, "Format/Container error (" + reason + "). Fallback to format index: " + nextFormatIndex);
            }

            Log.w(TAG, "Retrying playback (Attempt " + nextAttemptCount + "/4): Format=" + nextFormatIndex + ", Widevine=" + nextIsWidevine);
            startPlaybackInternal(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, isLastTry, nextFormatIndex, nextIsWidevine, nextAttemptCount, false, callback);
        } else {
            Log.e(TAG, "All DRM & Format fallbacks failed (" + reason + "). Giving up on Phase 1.");
            callback.onError(reason);
        }
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private String downloadUrl(String urlString) {
        StringBuilder result = new StringBuilder();
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Connection", "close");

            if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        result.append(line).append("\n");
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading playlist: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                try {
                    if (connection.getInputStream() != null) connection.getInputStream().close();
                } catch (Exception ignored) {}
                try {
                    if (connection.getErrorStream() != null) connection.getErrorStream().close();
                } catch (Exception ignored) {}
                connection.disconnect();
            }
        }
        return result.toString();
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            NetworkCapabilities capabilities = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return capabilities != null &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } else {
            NetworkInfo activeNetwork = cm.getActiveNetworkInfo();
            return activeNetwork != null && activeNetwork.isConnected();
        }
    }

    private String getCurrentLocalIpAddress() {
        try {
            // 1. Try WifiManager for active Wi-Fi connection IP address
            android.net.wifi.WifiManager wifiManager = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifiManager != null && wifiManager.isWifiEnabled()) {
                android.net.wifi.WifiInfo wifiInfo = wifiManager.getConnectionInfo();
                if (wifiInfo != null) {
                    int ipInt = wifiInfo.getIpAddress();
                    if (ipInt != 0) {
                        return String.format(java.util.Locale.US, "%d.%d.%d.%d",
                            (ipInt & 0xff),
                            (ipInt >> 8 & 0xff),
                            (ipInt >> 16 & 0xff),
                            (ipInt >> 24 & 0xff));
                    }
                }
            }

            // 2. Try ConnectivityManager active network LinkProperties (Android 6.0+)
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network activeNetwork = cm.getActiveNetwork();
                if (activeNetwork != null) {
                    LinkProperties lp = cm.getLinkProperties(activeNetwork);
                    if (lp != null) {
                        for (LinkAddress linkAddress : lp.getLinkAddresses()) {
                            InetAddress inetAddress = linkAddress.getAddress();
                            if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
                                String host = inetAddress.getHostAddress();
                                if (host != null && !host.isEmpty()) {
                                    return host;
                                }
                            }
                        }
                    }
                }
            }

            // 3. NetworkInterface iteration prioritizing Wi-Fi / Ethernet
            java.util.Enumeration<java.net.NetworkInterface> interfacesEnum = java.net.NetworkInterface.getNetworkInterfaces();
            if (interfacesEnum != null) {
                java.util.List<java.net.NetworkInterface> interfaces = java.util.Collections.list(interfacesEnum);

                // Pass 1: Prioritize Wi-Fi and Ethernet (wlan*, eth*)
                for (java.net.NetworkInterface netInterface : interfaces) {
                    if (!netInterface.isUp() || netInterface.isLoopback()) continue;
                    String name = netInterface.getName().toLowerCase(java.util.Locale.US);
                    if (name.startsWith("wlan") || name.startsWith("eth") || name.contains("wlan") || name.contains("eth")) {
                        for (InetAddress address : java.util.Collections.list(netInterface.getInetAddresses())) {
                            if (!address.isLoopbackAddress() && address instanceof Inet4Address) {
                                String host = address.getHostAddress();
                                if (host != null && !host.isEmpty()) {
                                    return host;
                                }
                            }
                        }
                    }
                }

                // Pass 2: Non-cellular, non-VPN
                for (java.net.NetworkInterface netInterface : interfaces) {
                    if (!netInterface.isUp() || netInterface.isLoopback()) continue;
                    String name = netInterface.getName().toLowerCase(java.util.Locale.US);
                    if (name.startsWith("rmnet") || name.startsWith("tun") || name.startsWith("dummy")
                        || name.startsWith("p2p") || name.startsWith("v4-wlan") || name.startsWith("docker")) {
                        continue;
                    }
                    for (InetAddress address : java.util.Collections.list(netInterface.getInetAddresses())) {
                        if (!address.isLoopbackAddress() && address instanceof Inet4Address) {
                            String host = address.getHostAddress();
                            if (host != null && !host.isEmpty()) {
                                return host;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting local IP address", e);
        }
        return "";
    }

    private boolean isSavedIpStillValid(String savedIp) {
        if (savedIp == null || savedIp.isEmpty()) return false;
        String currentIp = getCurrentLocalIpAddress();
        return savedIp.equals(currentIp);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopForeground(true);
        Log.d(TAG, "Service onDestroy called. Cleaning up all resources...");
        isRunning = false;

        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        releasePlayer();
    }
}
