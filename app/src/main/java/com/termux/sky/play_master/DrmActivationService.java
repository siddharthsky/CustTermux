package com.termux.sky.play_master;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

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
import androidx.media3.exoplayer.util.EventLogger;

import com.termux.sky.TxUtils;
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

import javax.net.ssl.HttpsURLConnection;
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

    
    private interface PlaybackCallback {
        void onSuccess();
        void onError(String reason);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "Service started. Sequence initiated.");

        if (intent != null) {
            targetPort = intent.getIntExtra("port", 8180);

            if (intent.getBooleanExtra("toast", false)) {
                Toast.makeText(this, "Activating playlist : " + targetPort, Toast.LENGTH_SHORT).show();
            }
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
            stopSelf();
            return START_NOT_STICKY;
        }

        if (isRunning) {
            Log.d(TAG, "Sequence is already running. Ignoring duplicate start.");
            return START_NOT_STICKY;
        }

        if (!isNetworkAvailable()) {
            Log.e(TAG, "No internet connection available. Stopping service.");
            stopSelf();
            return START_NOT_STICKY;
        }

        isRunning = true;
        Log.d(TAG, "Internet is good. Starting Phase 1: Activate existing channel.");
        phase1ActivateExisting();

        return START_NOT_STICKY;
    }

    private void phase1ActivateExisting() {
        SharedPreferences prefs = getSharedPreferences("port_" + targetPort, Context.MODE_PRIVATE);
        String dashManifestUrl = prefs.getString("ch_0_url", "");
        String clearKeyLicenseUrl = prefs.getString("ch_0_lic_key", "");
        String licenseType = prefs.getString("ch_0_lic_type", "");
        String userAgent = prefs.getString("ch_0_ua", "");
        String cookie = prefs.getString("ch_0_cookie", "");
        String origin = prefs.getString("ch_0_origin", "");
        String referer = prefs.getString("ch_0_referer", "");

        if (dashManifestUrl.isEmpty() || clearKeyLicenseUrl.isEmpty()) {
            Log.e(TAG, "Phase 1: Existing URLs missing. Moving to Phase 2 directly.");
            phase2FetchNewData(true); 
        } else {
            Log.d(TAG, "Phase 1: Found existing URLs. Attempting activation...");

            startPlaybackSequence(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, false, new PlaybackCallback() {
                @Override
                public void onSuccess() {
                    Log.d(TAG, "Phase 1 Success: Server activated. Fetching new data silently to update cache.");
                    
                    phase2FetchNewData(false);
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
        SharedPreferences prefs = getSharedPreferences("port_" + targetPort, Context.MODE_PRIVATE);
        String dashManifestUrl = prefs.getString("ch_0_url", "");
        String clearKeyLicenseUrl = prefs.getString("ch_0_lic_key", "");
        String licenseType = prefs.getString("ch_0_lic_type", "");
        String userAgent = prefs.getString("ch_0_ua", "");
        String cookie = prefs.getString("ch_0_cookie", "");
        String origin = prefs.getString("ch_0_origin", "");
        String referer = prefs.getString("ch_0_referer", "");

        if (dashManifestUrl.isEmpty() || clearKeyLicenseUrl.isEmpty()) {
            Log.e(TAG, "Phase 3: New URLs missing. Stopping service.");
            stopSelf();
        } else {
            Log.d(TAG, "Phase 3: Found new URLs. Activating...");

            startPlaybackSequence(dashManifestUrl, clearKeyLicenseUrl, licenseType, userAgent, cookie, origin, referer, true, new PlaybackCallback() {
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

    private void startPlaybackSequence(String dashManifestUrl, String clearKeyLicenseUrl, String licenseType, String userAgent, String cookie, String origin, String referer, boolean isLastTry, PlaybackCallback callback) {
        releasePlayer();

        player = new ExoPlayer.Builder(this).build();
        player.setVolume(0f);
        player.addAnalyticsListener(new EventLogger(null, TAG + "_EVENT"));

        
        Runnable[] fireOnceHelper = new Runnable[1];

        Runnable failsafeRunnable = () -> {
            if (fireOnceHelper[0] != null) fireOnceHelper[0].run();
            callback.onError("Timeout - Server did not respond within 10s");
        };
        mainHandler.postDelayed(failsafeRunnable, 10000);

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
                    Log.d(TAG, "Playback is READY. Keeping alive for 500ms constraint...");

                    mainHandler.removeCallbacks(failsafeRunnable);

                    mainHandler.postDelayed(() -> {
                        if (fireOnceHelper[0] != null) {
                            fireOnceHelper[0].run();

                            if (isLastTry) {
                                Toast.makeText(getApplicationContext(), "DRM Activation Successful!", Toast.LENGTH_SHORT).show();
                            }
                            callback.onSuccess();
                        }
                    }, 500);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "Player Error during sequence", error);
                if (fireOnceHelper[0] != null) {
                    fireOnceHelper[0].run();
                    callback.onError(error.getMessage());
                }
            }
        });

        try {
            boolean isWidevine = clearKeyLicenseUrl.toLowerCase().contains("widevine")
                || clearKeyLicenseUrl.toLowerCase().contains("wv")
                || clearKeyLicenseUrl.toLowerCase().contains("/key/")
                || clearKeyLicenseUrl.toLowerCase().contains("/license/")
                || clearKeyLicenseUrl.toLowerCase().contains("_key")
                || clearKeyLicenseUrl.toLowerCase().contains("allowip")
                || (licenseType != null && licenseType.toLowerCase().contains("widevine"));

            if (clearKeyLicenseUrl.toLowerCase().contains("clearkey")) {
                isWidevine = false;
            }

            java.util.UUID drmUuid = isWidevine ? C.WIDEVINE_UUID : C.CLEARKEY_UUID;

            Map<String, String> headers = new HashMap<>();
            String finalUserAgent = (userAgent != null && !userAgent.isEmpty()) ? userAgent : "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36";
            headers.put("User-Agent", finalUserAgent);
            if (origin != null && !origin.isEmpty()) headers.put("Origin", origin);
            if (referer != null && !referer.isEmpty()) headers.put("Referer", referer);
            if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);

            MediaItem.DrmConfiguration drmConfig = new MediaItem.DrmConfiguration.Builder(drmUuid)
                .setLicenseUri(clearKeyLicenseUrl)
                .setLicenseRequestHeaders(headers)
                .setMultiSession(true)
                .build();

            MediaItem mediaItem = new MediaItem.Builder()
                .setUri(dashManifestUrl)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setDrmConfiguration(drmConfig)
                .build();

            DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(finalUserAgent)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

            DashMediaSource mediaSource = new DashMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItem);

            player.setMediaSource(mediaSource);
            player.prepare();
            player.setPlayWhenReady(true);
        } catch (Exception e) {
            Log.e(TAG, "Exception initializing ExoPlayer", e);
            if (fireOnceHelper[0] != null) {
                fireOnceHelper[0].run();
                callback.onError(e.getMessage());
            }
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
            if (connection instanceof HttpsURLConnection && TxUtils.isLocalhost(url.getHost())) {
                TxUtils.bypassSslForLocalhost((HttpsURLConnection) connection);
            }
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("GET");

            if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                String line;
                while ((line = reader.readLine()) != null) {
                    result.append(line).append("\n");
                }
                reader.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading playlist: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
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

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "Service onDestroy called. Cleaning up all resources...");
        isRunning = false;

        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        releasePlayer();
    }
}
