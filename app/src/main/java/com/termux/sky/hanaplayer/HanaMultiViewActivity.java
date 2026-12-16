package com.termux.sky.hanaplayer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback;
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback;
import androidx.media3.exoplayer.drm.UnsupportedDrmException;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.BehindLiveWindowException;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.TxVerify;
import com.termux.sky.play_master.ExoPlayerActivityDRM;
import com.termux.sky.play_master.PlaybackNotificationHelper;
import com.termux.sky.plugin_parser.ChannelModel;

import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import okhttp3.ConnectionPool;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Dispatcher;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

@OptIn(markerClass = UnstableApi.class)
public class HanaMultiViewActivity extends AppCompatActivity {

    private static final String TAG = "HanaMultiViewActivity";
    private static final int MAX_SLOTS = 4;

    private static final int LAYOUT_1 = 0;
    private static final int LAYOUT_2 = 1;
    private static final int LAYOUT_3 = 2;
    private static final int LAYOUT_4_GRID = 3;
    private static final int LAYOUT_4_SPOTLIGHT = 4;

    private static final long STAGGER_DELAY_MS = 80L;
    private static final long RESUME_STAGGER_MS = 50L;
    private static final long OVERLAY_AUTO_HIDE_MS = 4_000L;
    private static final long SERVER_CHECK_COOLDOWN_MS = 30_000L;
    private static final long[] RETRY_DELAYS_MS = {3_000L, 6_000L, 12_000L};

    private GridLayout gridLayout;
    private View headerView;
    private int currentLayoutMode = LAYOUT_4_GRID;
    private int currentGridCount = 4;
    private int activeAudioSlotIndex = 0;

    private final SlotViewHolder[] slots = new SlotViewHolder[MAX_SLOTS];

    private float density;
    private boolean isTvDevice;
    private int maxHardwareSlots = 2;
    private long lastServerCheckMs = 0L;

    private DefaultBandwidthMeter sharedBandwidthMeter;
    private OkHttpClient sharedOkHttpClient;

    private long timeLeftSeconds;
    private int timerTicksSinceFlush = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable timerRunnable;
    private Runnable headerAutoHideRunnable;

    private TextView tvTimer;
    private Button btnPremiumHeader;
    private Button btnLayout;
    private Button btnGroups;
    private ImageButton btnSaveGroup;
    private ImageButton btnClearAll;
    private LinearLayout overlay;

    private static class SlotViewHolder {
        int index;
        FrameLayout container;
        AspectRatioFrameLayout aspectLayout;
        PlayerView playerView;
        ExoPlayer player;
        ChannelModel channel;
        SlotPlayerBridge bridge;

        LinearLayout emptyStateView;
        LinearLayout controlOverlay;
        LinearLayout errorOverlay;

        TextView tvTitle;
        TextView tvLiveBadge;
        TextView tvStreamStats;
        TextView tvErrorMessage;
        Button btnRetryError;

        ImageView imgAudioStatus;
        LinearLayout persistentAudioBadge;

        ProgressBar progressBar;
        ImageButton btnAudio;
        ImageButton btnFullscreen;
        ImageButton btnRefresh;
        ImageButton btnRemove;

        boolean isPlaying = false;
        boolean playerBuiltForSoftware = false;
        boolean usingSoftwareCodec = false;
        int retryCount = 0;
        int videoWidth = 0;
        int videoHeight = 0;
        String activeDecoderName = "";

        Runnable pendingStartRunnable;
        Runnable pendingRetryRunnable;
        Runnable hideOverlayRunnable;
    }

    /**
     * Mutable bridge attached to an ExoPlayer instance so zero-rebuffer slot swaps
     * redirect callbacks to the newly bound SlotViewHolder without recreating the player.
     */
    private class SlotPlayerBridge implements Player.Listener, AnalyticsListener {
        SlotViewHolder slot;

        SlotPlayerBridge(SlotViewHolder slot) {
            this.slot = slot;
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            SlotViewHolder holder = this.slot;
            if (holder == null || holder.player == null) return;

            if (playbackState == Player.STATE_BUFFERING) {
                holder.progressBar.setVisibility(View.VISIBLE);
            } else if (playbackState == Player.STATE_READY) {
                holder.progressBar.setVisibility(View.GONE);
                holder.errorOverlay.setVisibility(View.GONE);
                holder.isPlaying = true;
                holder.retryCount = 0;
                cancelSlotRetry(holder);
                scheduleOverlayAutoHide(holder);
                scheduleHeaderAutoHide();
                PlaybackNotificationHelper.showPlayingNotification(HanaMultiViewActivity.this, "Hana MultiView");
            } else if (playbackState == Player.STATE_ENDED) {
                holder.progressBar.setVisibility(View.GONE);
            }
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            SlotViewHolder holder = this.slot;
            if (holder == null) return;
            if (videoSize.width > 0 && videoSize.height > 0) {
                holder.videoWidth = videoSize.width;
                holder.videoHeight = videoSize.height;
                updateStreamStatsBadge(holder);
            }
        }

        @Override
        public void onVideoDecoderInitialized(
            @NonNull EventTime eventTime,
            @NonNull String decoderName,
            long initializedTimestampMs,
            long initializationDurationMs) {
            SlotViewHolder holder = this.slot;
            if (holder == null) return;
            holder.activeDecoderName = decoderName;
            String lower = decoderName.toLowerCase(Locale.US);
            holder.usingSoftwareCodec = lower.contains("google")
                || lower.contains("c2.android")
                || lower.contains("ffmpeg")
                || lower.contains("sw");
            mainHandler.post(() -> updateStreamStatsBadge(holder));
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            SlotViewHolder holder = this.slot;
            if (holder == null) return;

            Log.e(TAG, "Slot #" + (holder.index + 1) + " player error: ", error);
            holder.progressBar.setVisibility(View.GONE);

            Throwable cause = error.getCause();
            if (cause instanceof BehindLiveWindowException) {
                Log.w(TAG, "BehindLiveWindowException on Slot #" + (holder.index + 1) + ". Seeking to live edge.");
                if (holder.player != null) {
                    holder.player.seekToDefaultPosition();
                    holder.player.prepare();
                }
                return;
            }

            String errorMsg = error.getMessage() != null ? error.getMessage() : "";
            String causeMsg = (cause != null && cause.getMessage() != null) ? cause.getMessage() : "";

            boolean isCodecMemoryError = errorMsg.contains("NO_MEMORY") || causeMsg.contains("NO_MEMORY")
                || errorMsg.contains("DecoderInitException") || causeMsg.contains("CodecException")
                || (cause instanceof MediaCodecRenderer.DecoderInitializationException);

            if (!holder.playerBuiltForSoftware && isCodecMemoryError) {
                Log.w(TAG, "Hardware decoder limit hit on Slot #" + (holder.index + 1) + ". Switching to software decoder...");
                holder.usingSoftwareCodec = true;
                preparePlayerForSlot(holder, true);
                return;
            }

            if (holder.retryCount < RETRY_DELAYS_MS.length && holder.channel != null) {
                long delayMs = RETRY_DELAYS_MS[holder.retryCount];
                int attempt = holder.retryCount + 1;
                holder.retryCount++;

                showSlotError(holder, "Reconnecting (" + attempt + "/" + RETRY_DELAYS_MS.length + ")...", true);
                cancelSlotRetry(holder);
                holder.pendingRetryRunnable = () -> {
                    if (!isFinishing() && !isDestroyed() && holder.channel != null) {
                        preparePlayerForSlot(holder, holder.playerBuiltForSoftware);
                    }
                };
                mainHandler.postDelayed(holder.pendingRetryRunnable, delayMs);
            } else {
                showSlotError(holder, "Stream Interrupted\nSelect to Retry", false);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        disableSSLCertificateChecking();
        enableStickyFullscreen();

        try {
            CookieManager cookieManager = new CookieManager();
            cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER);
            if (CookieHandler.getDefault() != cookieManager) {
                CookieHandler.setDefault(cookieManager);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize CookieManager", e);
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        );

        density = getResources().getDisplayMetrics().density;
        isTvDevice = TxUtils.isTVDevice(this);

        sharedBandwidthMeter = new DefaultBandwidthMeter.Builder(this)
            .setInitialBitrateEstimate(450_000L)
            .build();
        sharedOkHttpClient = buildSharedOkHttpClient();
        detectHardwareDecoderBudget();

        int orientation = getResources().getConfiguration().orientation;
        currentLayoutMode = (orientation == Configuration.ORIENTATION_PORTRAIT)
            ? LAYOUT_2
            : LAYOUT_4_GRID;
        currentGridCount = getSlotCountForLayout(currentLayoutMode);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#08080E"));
        root.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        SharedPreferences prefs = getSharedPreferences("multi_view_prefs", MODE_PRIVATE);
        timeLeftSeconds = prefs.getLong("time_left", 3600);

        headerView = createHeaderBar();
        root.addView(headerView);

        FrameLayout gridContainer = new FrameLayout(this);
        LinearLayout.LayoutParams gridContainerParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        gridContainerParams.setMargins((int) (4 * density), (int) (4 * density), (int) (4 * density), (int) (4 * density));
        gridContainer.setLayoutParams(gridContainerParams);

        gridLayout = new GridLayout(this);
        gridLayout.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        gridContainer.addView(gridLayout);

        overlay = createPremiumExpiredOverlay();
        gridContainer.addView(overlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        headerAutoHideRunnable = () -> {
            if (headerView != null && !headerView.hasFocus() && hasAnyActiveChannel()) {
                headerView.setVisibility(View.GONE);
            }
        };

        timerRunnable = new Runnable() {
            @Override
            public void run() {
                if (TxVerify.isPremium(HanaMultiViewActivity.this)) {
                    updatePremiumUI();
                    return;
                }
                boolean anyPlaying = false;
                for (SlotViewHolder slot : slots) {
                    if (slot != null && slot.player != null && slot.player.isPlaying()) {
                        anyPlaying = true;
                        break;
                    }
                }

                if (anyPlaying) {
                    timeLeftSeconds--;
                    timerTicksSinceFlush++;
                    if (timerTicksSinceFlush >= 15 || timeLeftSeconds <= 0) {
                        flushTimerToPrefs();
                    }

                    if (tvTimer != null) {
                        long mins = Math.max(0, timeLeftSeconds / 60);
                        long secs = Math.max(0, timeLeftSeconds % 60);
                        tvTimer.setText(String.format(Locale.US, "Free: %02d:%02d", mins, secs));
                    }

                    if (timeLeftSeconds <= 0) {
                        updatePremiumUI();
                        return;
                    }
                }
                mainHandler.postDelayed(this, 1000);
            }
        };

        root.addView(gridContainer);
        setContentView(root);

        initSlots();
        updateGridLayout(currentLayoutMode);
        updatePremiumUI();
    }

    private OkHttpClient buildSharedOkHttpClient() {
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(64);
        dispatcher.setMaxRequestsPerHost(24); // Avoid queueing when 4 streams share one CDN / 127.0.0.1

        ConnectionPool connectionPool = new ConnectionPool(16, 2, TimeUnit.MINUTES);

        CookieJar hostCookieJar = new CookieJar() {
            private final ConcurrentHashMap<String, List<Cookie>> store = new ConcurrentHashMap<>();

            @Override
            public void saveFromResponse(@NonNull HttpUrl url, @NonNull List<Cookie> cookies) {
                if (!cookies.isEmpty()) {
                    store.put(url.host(), cookies);
                }
            }

            @NonNull
            @Override
            public List<Cookie> loadForRequest(@NonNull HttpUrl url) {
                List<Cookie> cookies = store.get(url.host());
                return cookies != null ? cookies : Collections.emptyList();
            }
        };

        OkHttpClient.Builder builder = new OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .cookieJar(hostCookieJar)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true);

        try {
            X509TrustManager trustAllManager = new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            };
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{trustAllManager}, new java.security.SecureRandom());

            builder.sslSocketFactory(sslContext.getSocketFactory(), trustAllManager)
                .hostnameVerifier((hostname, session) -> true);
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply OkHttp SSL bypass", e);
        }

        return builder.build();
    }

    private OkHttpDataSource.Factory createSlotHttpFactory(String userAgent, Map<String, String> headers) {
        return new OkHttpDataSource.Factory(sharedOkHttpClient)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(headers);
    }

    private DefaultDrmSessionManager buildDrmSessionManager(
        String licenseUrl,
        String licenseType,
        OkHttpDataSource.Factory slotHttpFactory) {
        if (licenseUrl == null || licenseUrl.trim().isEmpty()) {
            return null;
        }

        String cleanKey = licenseUrl.trim();
        String lowerLic = cleanKey.toLowerCase(Locale.US);
        String lowerType = licenseType != null ? licenseType.toLowerCase(Locale.US) : "";

        boolean isHttpUrl = lowerLic.startsWith("http://") || lowerLic.startsWith("https://");
        boolean isClearKey = lowerLic.contains("clearkey")
            || lowerType.contains("clearkey")
            || cleanKey.startsWith("{")
            || (!isHttpUrl && cleanKey.contains(":"));

        boolean isWidevine = !isClearKey && (lowerLic.contains("widevine")
            || lowerLic.contains("wv")
            || lowerLic.contains("/key/")
            || lowerLic.contains("/license/")
            || lowerLic.contains("_key")
            || lowerLic.contains("allowip")
            || lowerType.contains("widevine"));

        if (isWidevine) {
            HttpMediaDrmCallback drmCallback = new HttpMediaDrmCallback(cleanKey, slotHttpFactory);
            return new DefaultDrmSessionManager.Builder()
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
        }

        // ClearKey via HTTP license server
        if (isHttpUrl) {
            HttpMediaDrmCallback drmCallback = new HttpMediaDrmCallback(cleanKey, slotHttpFactory);
            return new DefaultDrmSessionManager.Builder()
                .setMultiSession(true)
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .build(drmCallback);
        }

        // ClearKey via inline JWK JSON or hex "kid:key" pair(s)
        String jwkJson = cleanKey.startsWith("{") ? cleanKey : buildClearKeyJwkJson(cleanKey);
        LocalMediaDrmCallback localCallback = new LocalMediaDrmCallback(jwkJson.getBytes(StandardCharsets.UTF_8));
        return new DefaultDrmSessionManager.Builder()
            .setMultiSession(true)
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .build(localCallback);
    }

    private String buildClearKeyJwkJson(String kidKeyPairs) {
        StringBuilder keysArray = new StringBuilder();
        String[] pairs = kidKeyPairs.split(",");
        for (String pair : pairs) {
            String[] parts = pair.trim().split(":");
            if (parts.length == 2) {
                String kidB64 = hexToBase64Url(parts[0].trim());
                String keyB64 = hexToBase64Url(parts[1].trim());
                if (kidB64 != null && keyB64 != null) {
                    if (keysArray.length() > 0) keysArray.append(",");
                    keysArray.append("{\"kty\":\"oct\",\"k\":\"").append(keyB64)
                        .append("\",\"kid\":\"").append(kidB64).append("\"}");
                }
            }
        }
        return "{\"keys\":[" + keysArray + "],\"type\":\"temporary\"}";
    }

    private String hexToBase64Url(String hex) {
        String clean = hex.replace("-", "").trim();
        int len = clean.length();
        if (len == 0 || (len % 2 != 0)) return null;
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(clean.charAt(i), 16);
            int lo = Character.digit(clean.charAt(i + 1), 16);
            if (hi == -1 || lo == -1) return null;
            data[i / 2] = (byte) ((hi << 4) + lo);
        }
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    private LinearLayout createPremiumExpiredOverlay() {
        LinearLayout lockOverlay = new LinearLayout(this);
        lockOverlay.setOrientation(LinearLayout.VERTICAL);
        lockOverlay.setGravity(Gravity.CENTER);
        lockOverlay.setBackgroundColor(Color.parseColor("#E6000000"));
        lockOverlay.setClickable(true);
        lockOverlay.setFocusable(true);

        TextView tvPremium = new TextView(this);
        tvPremium.setText("Multi-View Free Time Expired!");
        tvPremium.setTextColor(Color.WHITE);
        tvPremium.setTextSize(18);
        tvPremium.setTypeface(null, Typeface.BOLD);
        tvPremium.setGravity(Gravity.CENTER);
        lockOverlay.addView(tvPremium);

        Button btnPremium = new Button(this);
        btnPremium.setText("Activate Premium to Continue");
        btnPremium.setBackgroundResource(R.drawable.golden_focus_selector);
        btnPremium.setTextColor(Color.WHITE);
        btnPremium.setFocusable(true);
        btnPremium.setClickable(true);
        btnPremium.setPadding((int) (16 * density), (int) (8 * density), (int) (16 * density), (int) (8 * density));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.setMargins(0, (int) (16 * density), 0, 0);
        btnPremium.setLayoutParams(btnLp);
        btnPremium.setOnClickListener(v -> {
            Intent intent = new Intent(HanaMultiViewActivity.this, com.termux.sky.TxPremiumDialogActivity.class);
            startActivity(intent);
        });
        lockOverlay.addView(btnPremium);
        return lockOverlay;
    }

    private void detectHardwareDecoderBudget() {
        try {
            List<MediaCodecInfo> avcDecoders = MediaCodecUtil.getDecoderInfos(
                MimeTypes.VIDEO_H264, false, false);
            for (MediaCodecInfo info : avcDecoders) {
                if (info.hardwareAccelerated && info.capabilities != null) {
                    String name = info.name.toLowerCase(Locale.US);
                    boolean isConservativeChip = name.contains("realtek") || name.contains("mtk");
                    int maxInst = 2;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        maxInst = info.capabilities.getMaxSupportedInstances();
                    }
                    int safeLimit = Math.max(1, maxInst - 1);
                    maxHardwareSlots = isConservativeChip
                        ? Math.min(safeLimit, 2)
                        : Math.min(safeLimit, MAX_SLOTS);
                    Log.i(TAG, "HW Decoder: " + info.name + " maxInstances=" + maxInst
                        + " -> budget=" + maxHardwareSlots);
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not query HW decoder instances, defaulting to 2", e);
        }
        maxHardwareSlots = isTvDevice ? 2 : 3;
    }

    private View createHeaderBar() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setFillViewport(true);

        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.setMargins((int) (6 * density), (int) (6 * density), (int) (6 * density), (int) (4 * density));
        hsv.setLayoutParams(hsvLp);

        GradientDrawable headerBg = new GradientDrawable();
        headerBg.setCornerRadius(12 * density);
        headerBg.setColor(Color.parseColor("#12121D"));
        headerBg.setStroke((int) (1 * density), Color.parseColor("#222234"));
        hsv.setBackground(headerBg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding((int) (12 * density), (int) (6 * density), (int) (12 * density), (int) (6 * density));

        hsv.addView(header, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView appTitle = new TextView(this);
        appTitle.setText("🌸 Hana Multi-View");
        appTitle.setTextColor(Color.WHITE);
        appTitle.setTextSize(13);
        appTitle.setTypeface(null, Typeface.BOLD);
        appTitle.setSingleLine(true);
        appTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);

        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        titleLp.setMargins(0, 0, (int) (12 * density), 0);
        appTitle.setLayoutParams(titleLp);
        header.addView(appTitle);

        tvTimer = new TextView(this);
        tvTimer.setTextColor(Color.parseColor("#FFD700"));
        tvTimer.setTextSize(13);
        tvTimer.setTypeface(null, Typeface.BOLD);
        tvTimer.setPadding((int) (8 * density), 0, (int) (8 * density), 0);
        long mins = Math.max(0, timeLeftSeconds / 60);
        long secs = Math.max(0, timeLeftSeconds % 60);
        tvTimer.setText(String.format(Locale.US, "Free: %02d:%02d", mins, secs));
        header.addView(tvTimer);

        btnPremiumHeader = createHeaderTextButton("Activate Premium", v -> {
            Intent intent = new Intent(HanaMultiViewActivity.this, com.termux.sky.TxPremiumDialogActivity.class);
            startActivity(intent);
        });
        btnPremiumHeader.setTextColor(Color.parseColor("#FFD700"));
        header.addView(btnPremiumHeader);

        btnLayout = createHeaderTextButton(getLayoutLabel(currentLayoutMode), v -> cycleLayoutMode());
        btnLayout.setTextColor(Color.parseColor("#00E5FF"));
        header.addView(btnLayout);

        btnGroups = createHeaderTextButton("Groups", v -> openGroupsPicker());
        header.addView(btnGroups);

        btnSaveGroup = createHeaderIconButton(R.drawable.tx_save_group, "Save Group", v -> saveCurrentAsGroup());
        header.addView(btnSaveGroup);

        btnClearAll = createHeaderIconButton(R.drawable.tx_clear_all, "Clear All", v -> clearAllSlots());
        header.addView(btnClearAll);

        ImageButton btnExit = createHeaderIconButton(R.drawable.tx_m_exit, "Exit Studio", v -> finish());
        header.addView(btnExit);

        return hsv;
    }

    private Button createHeaderTextButton(String label, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(12);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setBackgroundResource(R.drawable.golden_focus_selector);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) cancelHeaderAutoHide();
            else scheduleHeaderAutoHide();
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, (int) (36 * density));
        lp.setMargins((int) (4 * density), 0, (int) (4 * density), 0);
        btn.setLayoutParams(lp);
        btn.setPadding((int) (10 * density), 0, (int) (10 * density), 0);
        btn.setOnClickListener(v -> {
            revealHeaderTemporarily();
            listener.onClick(v);
        });
        return btn;
    }

    private ImageButton createHeaderIconButton(int iconResId, String title, View.OnClickListener listener) {
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(iconResId);
        btn.setBackgroundResource(R.drawable.img_btn_selector);
        btn.setColorFilter(Color.WHITE);
        btn.setPadding((int) (8 * density), (int) (8 * density), (int) (8 * density), (int) (8 * density));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (38 * density), (int) (38 * density));
        lp.setMargins((int) (4 * density), 0, 0, 0);
        btn.setLayoutParams(lp);

        btn.setContentDescription(title);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) cancelHeaderAutoHide();
            else scheduleHeaderAutoHide();
        });
        btn.setOnClickListener(v -> {
            revealHeaderTemporarily();
            listener.onClick(v);
        });
        return btn;
    }

    private String getLayoutLabel(int mode) {
        switch (mode) {
            case LAYOUT_1: return "1×1";
            case LAYOUT_2: return "1×2";
            case LAYOUT_3: return "1+2";
            case LAYOUT_4_SPOTLIGHT: return "1+3";
            case LAYOUT_4_GRID:
            default: return "2×2";
        }
    }

    private int getSlotCountForLayout(int mode) {
        switch (mode) {
            case LAYOUT_1: return 1;
            case LAYOUT_2: return 2;
            case LAYOUT_3: return 3;
            case LAYOUT_4_GRID:
            case LAYOUT_4_SPOTLIGHT:
            default: return 4;
        }
    }

    private void cycleLayoutMode() {
        int nextMode = (currentLayoutMode + 1) % 5;
        updateGridLayout(nextMode);
        Toast.makeText(this, "Layout: " + getLayoutLabel(nextMode), Toast.LENGTH_SHORT).show();
    }

    private void initSlots() {
        for (int i = 0; i < MAX_SLOTS; i++) {
            slots[i] = createSlotViewHolder(i);
        }
    }

    private SlotViewHolder createSlotViewHolder(final int index) {
        final SlotViewHolder holder = new SlotViewHolder();
        holder.index = index;

        FrameLayout container = new FrameLayout(this);
        container.setFocusable(true);
        container.setClickable(true);
        container.setPadding((int) (2.5f * density), (int) (2.5f * density), (int) (2.5f * density), (int) (2.5f * density));

        AspectRatioFrameLayout aspectLayout = new AspectRatioFrameLayout(this);
        aspectLayout.setAspectRatio(16f / 9f);
        aspectLayout.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);

        PlayerView playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setFocusable(false);
        aspectLayout.addView(playerView, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        holder.playerView = playerView;
        holder.aspectLayout = aspectLayout;

        FrameLayout.LayoutParams aspectLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        aspectLp.gravity = Gravity.CENTER;
        container.addView(aspectLayout, aspectLp);

        ProgressBar progressBar = new ProgressBar(this);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
            (int) (34 * density), (int) (34 * density));
        pbLp.gravity = Gravity.CENTER;
        container.addView(progressBar, pbLp);
        holder.progressBar = progressBar;

        // Empty state view (+ Add Channel)
        LinearLayout emptyState = new LinearLayout(this);
        emptyState.setOrientation(LinearLayout.VERTICAL);
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setBackgroundColor(Color.parseColor("#12121A"));
        emptyState.setFocusable(false);

        TextView addIcon = new TextView(this);
        addIcon.setText("+");
        addIcon.setTextColor(Color.parseColor("#00E5FF"));
        addIcon.setTextSize(24);
        addIcon.setTypeface(null, Typeface.BOLD);
        addIcon.setGravity(Gravity.CENTER);
        emptyState.addView(addIcon);

        TextView addLabel = new TextView(this);
        addLabel.setText("Slot #" + (index + 1) + "\nAdd Channel");
        addLabel.setTextColor(Color.parseColor("#BBBBCC"));
        addLabel.setTextSize(11);
        addLabel.setGravity(Gravity.CENTER);
        emptyState.addView(addLabel);

        container.addView(emptyState, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        holder.emptyStateView = emptyState;

        // Inline Error / Auto-Retry Overlay
        LinearLayout errorOverlay = new LinearLayout(this);
        errorOverlay.setOrientation(LinearLayout.VERTICAL);
        errorOverlay.setGravity(Gravity.CENTER);
        errorOverlay.setBackgroundColor(Color.parseColor("#CC0C0C14"));
        errorOverlay.setPadding((int) (10 * density), (int) (10 * density), (int) (10 * density), (int) (10 * density));
        errorOverlay.setVisibility(View.GONE);
        errorOverlay.setFocusable(false);

        TextView tvError = new TextView(this);
        tvError.setTextColor(Color.parseColor("#FF8A80"));
        tvError.setTextSize(12);
        tvError.setTypeface(null, Typeface.BOLD);
        tvError.setGravity(Gravity.CENTER);
        errorOverlay.addView(tvError);
        holder.tvErrorMessage = tvError;

        Button btnRetry = new Button(this);
        btnRetry.setText("Retry Now");
        btnRetry.setTextColor(Color.WHITE);
        btnRetry.setTextSize(11);
        btnRetry.setBackgroundResource(R.drawable.golden_focus_selector);
        btnRetry.setFocusable(!isTvDevice);
        btnRetry.setPadding((int) (12 * density), (int) (4 * density), (int) (12 * density), (int) (4 * density));
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, (int) (32 * density));
        retryLp.topMargin = (int) (8 * density);
        btnRetry.setLayoutParams(retryLp);
        btnRetry.setOnClickListener(v -> reloadSlotStream(holder));
        errorOverlay.addView(btnRetry);
        holder.btnRetryError = btnRetry;

        container.addView(errorOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        holder.errorOverlay = errorOverlay;

        // Persistent compact audio badge (visible even when overlay auto-hides)
        LinearLayout audioBadge = new LinearLayout(this);
        audioBadge.setOrientation(LinearLayout.HORIZONTAL);
        audioBadge.setGravity(Gravity.CENTER_VERTICAL);
        audioBadge.setPadding((int) (6 * density), (int) (3 * density), (int) (6 * density), (int) (3 * density));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(10 * density);
        badgeBg.setColor(Color.parseColor("#CC0A1924"));
        badgeBg.setStroke((int) (1 * density), Color.parseColor("#00E5FF"));
        audioBadge.setBackground(badgeBg);

        ImageView badgeIcon = new ImageView(this);
        badgeIcon.setImageResource(R.drawable.tx_audio);
        badgeIcon.setColorFilter(Color.parseColor("#00E5FF"));
        audioBadge.addView(badgeIcon, new LinearLayout.LayoutParams((int) (13 * density), (int) (13 * density)));

        TextView badgeText = new TextView(this);
        badgeText.setText(" AUDIO");
        badgeText.setTextColor(Color.parseColor("#00E5FF"));
        badgeText.setTextSize(9);
        badgeText.setTypeface(null, Typeface.BOLD);
        audioBadge.addView(badgeText);

        audioBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams audioBadgeLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        audioBadgeLp.gravity = Gravity.BOTTOM | Gravity.END;
        audioBadgeLp.setMargins(0, 0, (int) (8 * density), (int) (8 * density));
        container.addView(audioBadge, audioBadgeLp);
        holder.persistentAudioBadge = audioBadge;

        // Top Control Overlay inside tile
        LinearLayout controlOverlay = new LinearLayout(this);
        controlOverlay.setOrientation(LinearLayout.VERTICAL);
        controlOverlay.setBackgroundColor(Color.parseColor("#A6080810"));
        controlOverlay.setPadding((int) (6 * density), (int) (4 * density), (int) (6 * density), (int) (4 * density));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvLive = new TextView(this);
        tvLive.setText("LIVE");
        tvLive.setTextColor(Color.parseColor("#FF1744"));
        tvLive.setTextSize(9);
        tvLive.setTypeface(null, Typeface.BOLD);
        tvLive.setPadding(0, 0, (int) (5 * density), 0);
        topRow.addView(tvLive);
        holder.tvLiveBadge = tvLive;

        ImageView imgAudio = new ImageView(this);
        imgAudio.setImageResource(R.drawable.tx_audio);
        imgAudio.setColorFilter(Color.parseColor("#00E5FF"));
        imgAudio.setVisibility(View.GONE);
        LinearLayout.LayoutParams audioLp = new LinearLayout.LayoutParams(
            (int) (14 * density), (int) (14 * density));
        audioLp.setMargins(0, 0, (int) (5 * density), 0);
        topRow.addView(imgAudio, audioLp);
        holder.imgAudioStatus = imgAudio;

        TextView tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(11);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvTitle.setText("Slot #" + (index + 1));
        topRow.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        holder.tvTitle = tvTitle;

        TextView tvStats = new TextView(this);
        tvStats.setTextColor(Color.parseColor("#A0C4D8"));
        tvStats.setTextSize(9);
        tvStats.setTypeface(null, Typeface.BOLD);
        tvStats.setPadding((int) (4 * density), 0, (int) (4 * density), 0);
        tvStats.setVisibility(View.GONE);
        topRow.addView(tvStats);
        holder.tvStreamStats = tvStats;

        ImageButton btnFullscreen = createCellActionButton(R.drawable.tx_resize);
        btnFullscreen.setOnClickListener(v -> launchFullscreen(holder));
        topRow.addView(btnFullscreen);
        holder.btnFullscreen = btnFullscreen;

        ImageButton btnAudio = createCellActionButton(R.drawable.tx_audio);
        btnAudio.setOnClickListener(v -> setActiveAudioSlot(holder.index));
        topRow.addView(btnAudio);
        holder.btnAudio = btnAudio;

        ImageButton btnRefresh = createCellActionButton(R.drawable.tx_reload);
        btnRefresh.setOnClickListener(v -> reloadSlotStream(holder));
        topRow.addView(btnRefresh);
        holder.btnRefresh = btnRefresh;

        ImageButton btnRemove = createCellActionButton(R.drawable.tx_cancel_r);
        btnRemove.setOnClickListener(v -> clearSlot(holder.index));
        topRow.addView(btnRemove);
        holder.btnRemove = btnRemove;

        controlOverlay.addView(topRow);
        controlOverlay.setVisibility(View.GONE);

        container.addView(controlOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.controlOverlay = controlOverlay;
        holder.container = container;

        updateTileVisualState(holder);

        container.setOnFocusChangeListener((v, hasFocus) -> {
            updateTileVisualState(holder);
            if (hasFocus) {
                if (holder.channel != null) {
                    setActiveAudioSlot(holder.index);
                    holder.controlOverlay.setVisibility(View.VISIBLE);
                    scheduleOverlayAutoHide(holder);
                }
            } else {
                cancelOverlayAutoHide(holder);
                if (holder.channel != null) {
                    holder.controlOverlay.setVisibility(View.GONE);
                }
            }
        });

        container.setOnClickListener(v -> {
            if (holder.channel == null) {
                openChannelPicker(holder.index);
                return;
            }
            if (holder.errorOverlay.getVisibility() == View.VISIBLE) {
                reloadSlotStream(holder);
                return;
            }
            boolean wasActive = (activeAudioSlotIndex == holder.index);
            setActiveAudioSlot(holder.index);
            revealHeaderTemporarily();

            if (!wasActive) {
                holder.controlOverlay.setVisibility(View.VISIBLE);
                scheduleOverlayAutoHide(holder);
            } else {
                if (holder.controlOverlay.getVisibility() == View.VISIBLE) {
                    cancelOverlayAutoHide(holder);
                    holder.controlOverlay.setVisibility(View.GONE);
                } else {
                    holder.controlOverlay.setVisibility(View.VISIBLE);
                    scheduleOverlayAutoHide(holder);
                }
            }
        });

        container.setOnLongClickListener(v -> {
            showSlotContextMenu(holder);
            return true;
        });

        emptyState.setOnClickListener(v -> openChannelPicker(holder.index));

        return holder;
    }

    private ImageButton createCellActionButton(int iconResId) {
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(iconResId);
        btn.setColorFilter(Color.WHITE);
        btn.setBackgroundResource(R.drawable.img_btn_selector);
        btn.setPadding((int) (3 * density), (int) (3 * density), (int) (3 * density), (int) (3 * density));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            (int) (26 * density), (int) (26 * density));
        lp.setMargins((int) (2 * density), 0, (int) (2 * density), 0);
        btn.setLayoutParams(lp);

        // Keep TV D-pad jumping cleanly from tile to tile instead of getting trapped inside tiny icons
        btn.setFocusable(!isTvDevice);
        btn.setFocusableInTouchMode(false);
        return btn;
    }

    private void updateTileVisualState(SlotViewHolder holder) {
        if (holder == null || holder.container == null) return;

        boolean isFocused = holder.container.hasFocus();
        boolean isActiveAudio = (holder.index == activeAudioSlotIndex) && (holder.channel != null);

        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(10 * density);
        shape.setColor(Color.parseColor("#0C0C14"));

        if (isFocused) {
            shape.setStroke((int) (3.0f * density), Color.parseColor("#FFD700"));
        } else if (isActiveAudio) {
            shape.setStroke((int) (2.5f * density), Color.parseColor("#00E5FF"));
        } else {
            shape.setStroke((int) (1.0f * density), Color.parseColor("#222232"));
        }
        holder.container.setBackground(shape);

        if (holder.imgAudioStatus != null) {
            holder.imgAudioStatus.setVisibility(isActiveAudio ? View.VISIBLE : View.GONE);
        }
        if (holder.persistentAudioBadge != null) {
            holder.persistentAudioBadge.setVisibility(isActiveAudio ? View.VISIBLE : View.GONE);
        }
    }

    private void showSlotContextMenu(SlotViewHolder holder) {
        if (holder == null) return;

        List<String> optionList = new ArrayList<>();
        if (holder.channel != null) {
            optionList.add("Set Active Audio");
            if (currentGridCount > 1 && holder.index != 0) {
                optionList.add("Swap to Main Spotlight");
            }
            optionList.add("Maximize Fullscreen");
            optionList.add("Refresh Stream");
            optionList.add("Change Channel");
            optionList.add("Close Stream Slot");
        } else {
            optionList.add("Add Channel");
        }

        CharSequence[] options = optionList.toArray(new CharSequence[0]);

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle(holder.channel != null ? holder.channel.name : "Slot #" + (holder.index + 1))
            .setItems(options, (dialog, which) -> {
                String selected = optionList.get(which);
                switch (selected) {
                    case "Set Active Audio":
                        setActiveAudioSlot(holder.index);
                        break;
                    case "Swap to Main Spotlight":
                        swapSlots(holder.index, 0);
                        break;
                    case "Maximize Fullscreen":
                        launchFullscreen(holder);
                        break;
                    case "Refresh Stream":
                        reloadSlotStream(holder);
                        break;
                    case "Change Channel":
                    case "Add Channel":
                        openChannelPicker(holder.index);
                        break;
                    case "Close Stream Slot":
                        clearSlot(holder.index);
                        break;
                }
            })
            .show();
    }

    /**
     * Zero-rebuffer swap between two slots by detaching and rebinding ExoPlayer surfaces
     * and redirecting the mutable SlotPlayerBridge without stopping active decoders.
     */
    private void swapSlots(int fromIndex, int toIndex) {
        if (fromIndex == toIndex || fromIndex < 0 || toIndex < 0
            || fromIndex >= currentGridCount || toIndex >= currentGridCount) {
            return;
        }

        SlotViewHolder a = slots[fromIndex];
        SlotViewHolder b = slots[toIndex];

        cancelSlotPendingStart(a);
        cancelSlotPendingStart(b);
        cancelSlotRetry(a);
        cancelSlotRetry(b);

        ExoPlayer playerA = a.player;
        ExoPlayer playerB = b.player;

        a.playerView.setPlayer(null);
        b.playerView.setPlayer(null);

        a.player = playerB;
        b.player = playerA;

        SlotPlayerBridge bridgeA = a.bridge;
        SlotPlayerBridge bridgeB = b.bridge;
        a.bridge = bridgeB;
        b.bridge = bridgeA;
        if (a.bridge != null) a.bridge.slot = a;
        if (b.bridge != null) b.bridge.slot = b;

        ChannelModel chA = a.channel;
        a.channel = b.channel;
        b.channel = chA;

        boolean playingA = a.isPlaying;
        a.isPlaying = b.isPlaying;
        b.isPlaying = playingA;

        boolean builtSwA = a.playerBuiltForSoftware;
        a.playerBuiltForSoftware = b.playerBuiltForSoftware;
        b.playerBuiltForSoftware = builtSwA;

        boolean usingSwA = a.usingSoftwareCodec;
        a.usingSoftwareCodec = b.usingSoftwareCodec;
        b.usingSoftwareCodec = usingSwA;

        int wA = a.videoWidth, hA = a.videoHeight;
        a.videoWidth = b.videoWidth;
        a.videoHeight = b.videoHeight;
        b.videoWidth = wA;
        b.videoHeight = hA;

        String decA = a.activeDecoderName;
        a.activeDecoderName = b.activeDecoderName;
        b.activeDecoderName = decA;

        a.retryCount = 0;
        b.retryCount = 0;

        if (a.player != null) a.playerView.setPlayer(a.player);
        if (b.player != null) b.playerView.setPlayer(b.player);

        syncSlotChromeAfterSwap(a);
        syncSlotChromeAfterSwap(b);

        setActiveAudioSlot(toIndex);
        applyDynamicTrackConstraints(a);
        applyDynamicTrackConstraints(b);

        if (b.container != null) {
            b.container.requestFocus();
        }
    }

    private void syncSlotChromeAfterSwap(SlotViewHolder holder) {
        if (holder.channel != null) {
            holder.tvTitle.setText(holder.channel.name != null ? holder.channel.name : "Slot #" + (holder.index + 1));
            holder.emptyStateView.setVisibility(View.GONE);
            holder.errorOverlay.setVisibility(View.GONE);
            holder.progressBar.setVisibility(
                holder.player != null && holder.player.getPlaybackState() == Player.STATE_BUFFERING
                    ? View.VISIBLE : View.GONE);
            updateStreamStatsBadge(holder);
        } else {
            holder.tvTitle.setText("Slot #" + (holder.index + 1));
            holder.emptyStateView.setVisibility(View.VISIBLE);
            holder.controlOverlay.setVisibility(View.GONE);
            holder.errorOverlay.setVisibility(View.GONE);
            holder.progressBar.setVisibility(View.GONE);
            holder.tvStreamStats.setVisibility(View.GONE);
        }
        updateTileVisualState(holder);
    }

    private void updateGridLayout(int layoutMode) {
        this.currentLayoutMode = layoutMode;
        int count = getSlotCountForLayout(layoutMode);
        this.currentGridCount = count;

        if (btnLayout != null) {
            btnLayout.setText(getLayoutLabel(layoutMode));
        }

        gridLayout.removeAllViews();

        boolean isPortrait = (getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT);

        int cols;
        int rows;
        switch (layoutMode) {
            case LAYOUT_1:
                cols = 1;
                rows = 1;
                break;
            case LAYOUT_2:
                cols = isPortrait ? 1 : 2;
                rows = isPortrait ? 2 : 1;
                break;
            case LAYOUT_3:
                cols = 2;
                rows = 2;
                break;
            case LAYOUT_4_SPOTLIGHT:
                cols = isPortrait ? 3 : 4;
                rows = 3;
                break;
            case LAYOUT_4_GRID:
            default:
                cols = 2;
                rows = 2;
                break;
        }

        gridLayout.setColumnCount(cols);
        gridLayout.setRowCount(rows);

        int marginPx = (int) (3 * density);

        for (int i = 0; i < MAX_SLOTS; i++) {
            SlotViewHolder holder = slots[i];
            if (holder.container.getParent() != null) {
                ((ViewGroup) holder.container.getParent()).removeView(holder.container);
            }

            if (i < count) {
                GridLayout.LayoutParams params = new GridLayout.LayoutParams();
                params.width = 0;
                params.height = 0;

                if (layoutMode == LAYOUT_1) {
                    params.columnSpec = GridLayout.spec(0, 1, 1f);
                    params.rowSpec = GridLayout.spec(0, 1, 1f);
                } else if (layoutMode == LAYOUT_2) {
                    if (isPortrait) {
                        params.columnSpec = GridLayout.spec(0, 1, 1f);
                        params.rowSpec = GridLayout.spec(i, 1, 1f);
                    } else {
                        params.columnSpec = GridLayout.spec(i, 1, 1f);
                        params.rowSpec = GridLayout.spec(0, 1, 1f);
                    }
                } else if (layoutMode == LAYOUT_3) {
                    if (isPortrait) {
                        if (i == 0) {
                            params.columnSpec = GridLayout.spec(0, 2, 2f);
                            params.rowSpec = GridLayout.spec(0, 1, 1f);
                        } else {
                            params.columnSpec = GridLayout.spec(i - 1, 1, 1f);
                            params.rowSpec = GridLayout.spec(1, 1, 1f);
                        }
                    } else {
                        if (i == 0) {
                            params.columnSpec = GridLayout.spec(0, 1, 1.35f);
                            params.rowSpec = GridLayout.spec(0, 2, 2f);
                        } else {
                            params.columnSpec = GridLayout.spec(1, 1, 1f);
                            params.rowSpec = GridLayout.spec(i - 1, 1, 1f);
                        }
                    }
                } else if (layoutMode == LAYOUT_4_SPOTLIGHT) {
                    if (isPortrait) {
                        if (i == 0) {
                            params.columnSpec = GridLayout.spec(0, 3, 3f);
                            params.rowSpec = GridLayout.spec(0, 2, 2f);
                        } else {
                            params.columnSpec = GridLayout.spec(i - 1, 1, 1f);
                            params.rowSpec = GridLayout.spec(2, 1, 1f);
                        }
                    } else {
                        if (i == 0) {
                            params.columnSpec = GridLayout.spec(0, 3, 3f);
                            params.rowSpec = GridLayout.spec(0, 3, 3f);
                        } else {
                            params.columnSpec = GridLayout.spec(3, 1, 1f);
                            params.rowSpec = GridLayout.spec(i - 1, 1, 1f);
                        }
                    }
                } else {
                    int c = i % 2;
                    int r = i / 2;
                    params.columnSpec = GridLayout.spec(c, 1, 1f);
                    params.rowSpec = GridLayout.spec(r, 1, 1f);
                }

                params.setMargins(marginPx, marginPx, marginPx, marginPx);
                params.setGravity(Gravity.FILL);

                holder.container.setLayoutParams(params);
                holder.container.setVisibility(View.VISIBLE);
                gridLayout.addView(holder.container);

                if (holder.player != null) {
                    applyDynamicTrackConstraints(holder);
                }
            } else {
                holder.container.setVisibility(View.GONE);
                cancelSlotPendingStart(holder);
                cancelSlotRetry(holder);
                releasePlayer(holder);
            }
        }

        if (activeAudioSlotIndex >= count) {
            activeAudioSlotIndex = 0;
            setActiveAudioSlot(0);
        }
    }

    private void openChannelPicker(int slotIndex) {
        HanaChannelPickerBottomSheet picker = new HanaChannelPickerBottomSheet(
            this, slotIndex, new HanaChannelPickerBottomSheet.OnChannelSelectedListener() {
            @Override
            public void onChannelSelected(ChannelModel channel) {
                loadChannelIntoSlot(slotIndex, channel, 0L);
            }

            @Override
            public void onGroupSelected(MultiViewGroupManager.MultiViewGroup group) {
                loadGroupStreams(group);
            }
        });
        picker.show();
    }

    private void openGroupsPicker() {
        HanaChannelPickerBottomSheet picker = new HanaChannelPickerBottomSheet(
            this, 0, "GROUPS", new HanaChannelPickerBottomSheet.OnChannelSelectedListener() {
            @Override
            public void onChannelSelected(ChannelModel channel) {
                loadChannelIntoSlot(0, channel, 0L);
            }

            @Override
            public void onGroupSelected(MultiViewGroupManager.MultiViewGroup group) {
                loadGroupStreams(group);
            }
        });
        picker.show();
    }

    private void saveCurrentAsGroup() {
        List<ChannelModel> activeChannels = new ArrayList<>();
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < currentGridCount; i++) {
            if (slots[i] != null && slots[i].channel != null) {
                activeChannels.add(slots[i].channel);
                if (sb.length() > 0) sb.append(", ");
                sb.append(slots[i].channel.name != null ? slots[i].channel.name : "Channel " + (i + 1));
            }
        }

        if (activeChannels.isEmpty()) {
            Toast.makeText(this, "No active streams to save as group!", Toast.LENGTH_SHORT).show();
            return;
        }

        List<MultiViewGroupManager.MultiViewGroup> existingGroups = MultiViewGroupManager.getSavedGroups(this);
        String defaultTitle = "Group " + (existingGroups.size() + 1);
        String defaultSubtitle = sb.toString();

        final EditText titleInput = new EditText(this);
        titleInput.setText(defaultTitle);
        titleInput.setTextColor(Color.WHITE);
        titleInput.setHint("Group Name");
        titleInput.setHintTextColor(Color.GRAY);

        int padding = (int) (16 * density);
        titleInput.setPadding(padding, padding, padding, padding);

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Save Multi-View Group")
            .setMessage("Enter group name for (" + activeChannels.size() + " channels):\n" + defaultSubtitle)
            .setView(titleInput)
            .setPositiveButton("Save", (dialog, which) -> {
                String groupName = titleInput.getText().toString().trim();
                if (groupName.isEmpty()) groupName = defaultTitle;

                String groupId = "group_" + System.currentTimeMillis();
                MultiViewGroupManager.MultiViewGroup newGroup = new MultiViewGroupManager.MultiViewGroup(
                    groupId, groupName, defaultSubtitle, activeChannels
                );

                MultiViewGroupManager.saveGroup(HanaMultiViewActivity.this, newGroup);
                MultiViewGroupManager.generateAndSaveGroupCollage(HanaMultiViewActivity.this, newGroup, null);
                Toast.makeText(HanaMultiViewActivity.this, "Saved " + groupName + "!", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    public void loadGroupStreams(MultiViewGroupManager.MultiViewGroup group) {
        if (group == null || group.channels == null || group.channels.isEmpty()) {
            Toast.makeText(this, "Group is empty!", Toast.LENGTH_SHORT).show();
            return;
        }

        MultiViewGroupManager.sanitizeGroupChannels(group, null);

        clearAllSlotsInternal(false);
        int count = Math.min(MAX_SLOTS, group.channels.size());
        int targetMode;
        if (count == 1) targetMode = LAYOUT_1;
        else if (count == 2) targetMode = LAYOUT_2;
        else if (count == 3) targetMode = LAYOUT_3;
        else targetMode = (currentLayoutMode == LAYOUT_4_SPOTLIGHT) ? LAYOUT_4_SPOTLIGHT : LAYOUT_4_GRID;

        activeAudioSlotIndex = 0;
        updateGridLayout(targetMode);

        for (int i = 0; i < count; i++) {
            loadChannelIntoSlot(i, group.channels.get(i), i * STAGGER_DELAY_MS);
        }

        Toast.makeText(this, "Loaded " + group.title + " (" + count + " channels)", Toast.LENGTH_SHORT).show();
    }

    private void loadChannelIntoSlot(int index, ChannelModel channel, long startDelayMs) {
        if (index < 0 || index >= MAX_SLOTS || channel == null) return;

        SlotViewHolder holder = slots[index];
        cancelSlotPendingStart(holder);
        cancelSlotRetry(holder);

        holder.channel = channel;
        holder.retryCount = 0;
        holder.usingSoftwareCodec = false;
        holder.videoWidth = 0;
        holder.videoHeight = 0;
        holder.activeDecoderName = "";

        holder.tvTitle.setText(channel.name != null ? channel.name : "Slot #" + (index + 1));
        holder.tvStreamStats.setVisibility(View.GONE);
        holder.emptyStateView.setVisibility(View.GONE);
        holder.errorOverlay.setVisibility(View.GONE);
        holder.controlOverlay.setVisibility(View.VISIBLE);
        holder.progressBar.setVisibility(View.VISIBLE);
        updateTileVisualState(holder);

        if (startDelayMs <= 0L) {
            preparePlayerForSlot(holder, false);
        } else {
            holder.pendingStartRunnable = () -> {
                holder.pendingStartRunnable = null;
                if (!isFinishing() && !isDestroyed() && holder.channel == channel) {
                    preparePlayerForSlot(holder, false);
                }
            };
            mainHandler.postDelayed(holder.pendingStartRunnable, startDelayMs);
        }
    }

    private LoadControl createMultiViewLoadControl(int activeSlots) {
        int targetBytes = (activeSlots >= 3) ? (5 * 1024 * 1024) : (10 * 1024 * 1024);
        return new DefaultLoadControl.Builder()
            .setAllocator(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                2_500, // minBufferMs
                8_000, // maxBufferMs
                500,   // bufferForPlaybackMs (fast first frame)
                1_200  // bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(targetBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build();
    }

    private void applyDynamicTrackConstraints(SlotViewHolder holder) {
        if (holder == null || holder.player == null) return;

        boolean isSpotlightTile = (holder.index == 0)
            && (currentLayoutMode == LAYOUT_4_SPOTLIGHT || currentLayoutMode == LAYOUT_3);

        int maxW, maxH, maxBitrate, maxFps;

        if (currentGridCount == 1) {
            maxW = 1920; maxH = 1080; maxBitrate = Integer.MAX_VALUE; maxFps = 60;
        } else if (currentGridCount == 2) {
            maxW = isTvDevice ? 960 : 1280;
            maxH = isTvDevice ? 540 : 720;
            maxBitrate = 2_000_000;
            maxFps = 30;
        } else if (isSpotlightTile) {
            maxW = isTvDevice ? 854 : 960;
            maxH = isTvDevice ? 480 : 540;
            maxBitrate = 1_400_000;
            maxFps = isTvDevice ? 25 : 30;
        } else {
            maxW = isTvDevice ? 480 : 640;
            maxH = isTvDevice ? 270 : 360;
            maxBitrate = 850_000;
            maxFps = isTvDevice ? 25 : 30;
        }

        boolean enableAudio = (holder.index == activeAudioSlotIndex);
        holder.player.setVolume(enableAudio ? 1.0f : 0.0f);

        holder.player.setTrackSelectionParameters(
            holder.player.getTrackSelectionParameters().buildUpon()
                .setForceHighestSupportedBitrate(false)
                .setMaxVideoSize(maxW, maxH)
                .setMaxVideoBitrate(maxBitrate)
                .setMaxVideoFrameRate(maxFps)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_METADATA, true)
                .build()
        );
    }

    private void setActiveAudioSlot(int activeIndex) {
        if (activeIndex < 0 || activeIndex >= currentGridCount) return;
        this.activeAudioSlotIndex = activeIndex;

        for (int i = 0; i < currentGridCount; i++) {
            SlotViewHolder holder = slots[i];
            if (holder != null) {
                if (holder.player != null) {
                    // Instant volume toggle — no track re-selection or rebuffering
                    holder.player.setVolume(i == activeIndex ? 1.0f : 0.0f);
                }
                updateTileVisualState(holder);
            }
        }
    }

    private void preparePlayerForSlot(SlotViewHolder holder, boolean forceSoftwareCodec) {
        if (!TxVerify.isPremium(this) && timeLeftSeconds <= 0) return;
        if (holder.channel == null || holder.channel.url == null) return;

        try {
            holder.progressBar.setVisibility(View.VISIBLE);
            holder.errorOverlay.setVisibility(View.GONE);

            String rawUrl = holder.channel.url;
            String vUrl = rawUrl;
            String origin = null;
            String referer = null;
            String userAgent = holder.channel.userAgent;
            String cookie = holder.channel.cookie;

            try {
                if (vUrl != null && vUrl.contains("|")) {
                    String[] parts = vUrl.split("\\|");
                    vUrl = parts[0].trim();
                    for (int i = 1; i < parts.length; i++) {
                        String part = parts[i].trim();
                        String lowerPart = part.toLowerCase(Locale.US);
                        if (lowerPart.startsWith("origin=")) origin = part.substring(7);
                        else if (lowerPart.startsWith("referer=")) referer = part.substring(8);
                        else if (lowerPart.startsWith("referrer=")) referer = part.substring(9);
                        else if (lowerPart.startsWith("user-agent=")) userAgent = part.substring(11);
                        else if (lowerPart.startsWith("ua=")) userAgent = part.substring(3);
                        else if (lowerPart.startsWith("cookie=")) cookie = part.substring(7);
                    }
                }
                if (vUrl != null) {
                    vUrl = vUrl.replaceAll("&$", "");
                }
            } catch (Exception e) {
                Log.e(TAG, "URL Pipe Decoding failed", e);
            }

            String rawLicenseUrl = holder.channel.licenseKey;
            String licenseUrl = rawLicenseUrl;
            if (rawLicenseUrl != null && rawLicenseUrl.contains("|")) {
                String[] parts = rawLicenseUrl.split("\\|");
                licenseUrl = parts[0].trim();
                for (int i = 1; i < parts.length; i++) {
                    String part = parts[i].trim();
                    String lowerPart = part.toLowerCase(Locale.US);
                    if (lowerPart.startsWith("origin=")) origin = part.substring(7);
                    else if (lowerPart.startsWith("referer=")) referer = part.substring(8);
                    else if (lowerPart.startsWith("referrer=")) referer = part.substring(9);
                    else if (lowerPart.startsWith("user-agent=")) userAgent = part.substring(11);
                    else if (lowerPart.startsWith("ua=")) userAgent = part.substring(3);
                    else if (lowerPart.startsWith("cookie=")) cookie = part.substring(7);
                }
            }

            if (vUrl != null && (vUrl.contains("localhost") || vUrl.contains("127.0.0.1"))) {
                ensureServerIsRunningThrottled(this);
            }

            String finalUserAgent = (userAgent != null && !userAgent.isEmpty())
                ? userAgent : "Dalvik/2.1.0 (Linux; Android 13)";

            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", finalUserAgent);
            headers.put("Accept", "*/*");
            headers.put("Connection", "keep-alive");
            if (origin != null && !origin.isEmpty()) headers.put("Origin", origin);
            if (referer != null && !referer.isEmpty()) headers.put("Referer", referer);
            if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);

            OkHttpDataSource.Factory slotHttpFactory = createSlotHttpFactory(finalUserAgent, headers);

            MediaItem.Builder mediaItemBuilder = new MediaItem.Builder()
                .setUri(Uri.parse(vUrl))
                .setLiveConfiguration(
                    new MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(2_500L)
                        .setMinOffsetMs(1_500L)
                        .setMaxOffsetMs(6_000L)
                        .setMaxPlaybackSpeed(1.04f)
                        .build()
                );

            DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(slotHttpFactory);

            String licenseType = holder.channel.licenseType != null
                ? holder.channel.licenseType
                : (getIntent() != null ? getIntent().getStringExtra("license_type") : null);

            DefaultDrmSessionManager drmSessionManager =
                buildDrmSessionManager(licenseUrl, licenseType, slotHttpFactory);

            if (drmSessionManager != null) {
                mediaSourceFactory.setDrmSessionManagerProvider(mediaItem -> drmSessionManager);
            }

            int formatType = detectInitialFormat(vUrl, licenseUrl, holder.channel.manifestType);
            MediaSource mediaSource;
            if (formatType == 1) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD);
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            } else if (formatType == 2) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            } else if (formatType == 3) {
                mediaSource = new ProgressiveMediaSource.Factory(slotHttpFactory)
                    .createMediaSource(mediaItemBuilder.build());
            } else {
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            }

            final boolean useSoftware = forceSoftwareCodec || holder.index >= maxHardwareSlots;
            boolean canReusePlayer = (holder.player != null) && (holder.playerBuiltForSoftware == useSoftware);

            if (!canReusePlayer) {
                releasePlayer(holder);

                MediaCodecSelector codecSelector = (mimeType, requiresSecureDecoder, requiresTunnelingDecoder) -> {
                    List<MediaCodecInfo> decoderInfos =
                        MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder);
                    if (decoderInfos.isEmpty()) return decoderInfos;

                    List<MediaCodecInfo> sorted = new ArrayList<>(decoderInfos);
                    Collections.sort(sorted, (a, b) -> {
                        if (useSoftware) {
                            return Boolean.compare(a.hardwareAccelerated, b.hardwareAccelerated);
                        }
                        boolean aBad = a.name.toLowerCase(Locale.US).contains("realtek");
                        boolean bBad = b.name.toLowerCase(Locale.US).contains("realtek");
                        if (aBad != bBad) return Boolean.compare(aBad, bBad);
                        return Boolean.compare(b.hardwareAccelerated, a.hardwareAccelerated);
                    });
                    return sorted;
                };

                DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                    .setMediaCodecSelector(codecSelector)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                    .setEnableDecoderFallback(true);

                DefaultTrackSelector trackSelector = new DefaultTrackSelector(this);

                ExoPlayer player = new ExoPlayer.Builder(this, renderersFactory)
                    .setTrackSelector(trackSelector)
                    .setLoadControl(createMultiViewLoadControl(currentGridCount))
                    .setBandwidthMeter(sharedBandwidthMeter)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .build();

                player.setAudioAttributes(AudioAttributes.DEFAULT, false);

                SlotPlayerBridge bridge = new SlotPlayerBridge(holder);
                player.addListener(bridge);
                player.addAnalyticsListener(bridge);

                holder.player = player;
                holder.bridge = bridge;
                holder.playerBuiltForSoftware = useSoftware;
                holder.playerView.setPlayer(player);
            } else {
                holder.player.stop();
                holder.player.clearMediaItems();
                if (holder.playerView.getPlayer() != holder.player) {
                    holder.playerView.setPlayer(holder.player);
                }
            }

            holder.usingSoftwareCodec = useSoftware;
            applyDynamicTrackConstraints(holder);
            updateTileVisualState(holder);

            holder.player.setMediaSource(mediaSource);
            holder.player.prepare();
            holder.player.setPlayWhenReady(true);

        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize player for slot #" + holder.index, e);
            releasePlayer(holder);
            holder.progressBar.setVisibility(View.GONE);
            showSlotError(holder, "Failed to Start\nSelect to Retry", false);
        }
    }

    private void showSlotError(SlotViewHolder holder, String message, boolean isRetrying) {
        if (holder == null || holder.errorOverlay == null) return;
        holder.tvErrorMessage.setText(message);
        holder.btnRetryError.setVisibility(isRetrying ? View.GONE : View.VISIBLE);
        holder.errorOverlay.setVisibility(View.VISIBLE);
    }

    private void updateStreamStatsBadge(SlotViewHolder holder) {
        if (holder == null || holder.tvStreamStats == null) return;
        if (holder.videoHeight > 0) {
            String mode = holder.usingSoftwareCodec ? "SW" : "HW";
            holder.tvStreamStats.setText(holder.videoHeight + "p • " + mode);
            holder.tvStreamStats.setVisibility(View.VISIBLE);
        }
    }

    private void reloadSlotStream(SlotViewHolder holder) {
        if (holder != null && holder.channel != null) {
            cancelSlotPendingStart(holder);
            cancelSlotRetry(holder);
            holder.retryCount = 0;
            holder.usingSoftwareCodec = false;
            preparePlayerForSlot(holder, false);
        }
    }

    private void clearSlot(int index) {
        if (index >= 0 && index < MAX_SLOTS) {
            SlotViewHolder holder = slots[index];
            cancelSlotPendingStart(holder);
            cancelSlotRetry(holder);
            cancelOverlayAutoHide(holder);
            releasePlayer(holder);

            holder.channel = null;
            holder.retryCount = 0;
            holder.videoWidth = 0;
            holder.videoHeight = 0;
            holder.activeDecoderName = "";
            holder.tvTitle.setText("Slot #" + (index + 1));
            holder.tvStreamStats.setVisibility(View.GONE);
            holder.emptyStateView.setVisibility(View.VISIBLE);
            holder.controlOverlay.setVisibility(View.GONE);
            holder.errorOverlay.setVisibility(View.GONE);
            holder.progressBar.setVisibility(View.GONE);
            updateTileVisualState(holder);

            if (!hasAnyActiveChannel()) {
                cancelHeaderAutoHide();
                if (headerView != null) headerView.setVisibility(View.VISIBLE);
            }
        }
    }

    private void clearAllSlots() {
        clearAllSlotsInternal(true);
    }

    private void clearAllSlotsInternal(boolean resetGrid) {
        for (int i = 0; i < MAX_SLOTS; i++) {
            clearSlot(i);
        }
        if (resetGrid) {
            int orientation = getResources().getConfiguration().orientation;
            updateGridLayout(orientation == Configuration.ORIENTATION_PORTRAIT ? LAYOUT_2 : LAYOUT_4_GRID);
        }
    }

    private boolean hasAnyActiveChannel() {
        for (int i = 0; i < currentGridCount; i++) {
            if (slots[i] != null && slots[i].channel != null) return true;
        }
        return false;
    }

    private void launchFullscreen(SlotViewHolder holder) {
        if (holder == null || holder.channel == null) return;

        pauseAllPlayers();

        Intent intent = new Intent(this, ExoPlayerActivityDRM.class)
            .putExtra("url", holder.channel.url)
            .putExtra("name", holder.channel.name)
            .putExtra("logo_url", holder.channel.logo)
            .putExtra("license_key", holder.channel.licenseKey)
            .putExtra("license_type", holder.channel.licenseType)
            .putExtra("user_agent", holder.channel.userAgent)
            .putExtra("manifest_type", holder.channel.manifestType)
            .putExtra("plugin_port", holder.channel.originPort)
            .putExtra("from_multiview", true);

        startActivity(intent);
    }

    private void pauseAllPlayers() {
        for (int i = 0; i < MAX_SLOTS; i++) {
            if (slots[i] != null) {
                cancelSlotPendingStart(slots[i]);
                cancelSlotRetry(slots[i]);
                if (slots[i].player != null) {
                    slots[i].player.setPlayWhenReady(false);
                }
            }
        }
    }

    private void releasePlayer(SlotViewHolder holder) {
        if (holder.player != null) {
            try {
                if (holder.bridge != null) {
                    holder.player.removeListener(holder.bridge);
                    holder.player.removeAnalyticsListener(holder.bridge);
                    holder.bridge.slot = null;
                }
                holder.player.stop();
                holder.player.release();
            } catch (Exception e) {
                Log.e(TAG, "Error releasing player for slot #" + holder.index, e);
            }
            holder.player = null;
            holder.bridge = null;
            holder.playerView.setPlayer(null);
            holder.isPlaying = false;
            holder.playerBuiltForSoftware = false;
            holder.usingSoftwareCodec = false;
        }
    }

    private void cancelSlotPendingStart(SlotViewHolder holder) {
        if (holder != null && holder.pendingStartRunnable != null) {
            mainHandler.removeCallbacks(holder.pendingStartRunnable);
            holder.pendingStartRunnable = null;
        }
    }

    private void cancelSlotRetry(SlotViewHolder holder) {
        if (holder != null && holder.pendingRetryRunnable != null) {
            mainHandler.removeCallbacks(holder.pendingRetryRunnable);
            holder.pendingRetryRunnable = null;
        }
    }

    private void scheduleOverlayAutoHide(SlotViewHolder holder) {
        cancelOverlayAutoHide(holder);
        holder.hideOverlayRunnable = () -> {
            if (holder.controlOverlay != null && holder.channel != null) {
                holder.controlOverlay.setVisibility(View.GONE);
            }
        };
        mainHandler.postDelayed(holder.hideOverlayRunnable, OVERLAY_AUTO_HIDE_MS);
    }

    private void cancelOverlayAutoHide(SlotViewHolder holder) {
        if (holder != null && holder.hideOverlayRunnable != null) {
            mainHandler.removeCallbacks(holder.hideOverlayRunnable);
            holder.hideOverlayRunnable = null;
        }
    }

    private void revealHeaderTemporarily() {
        if (headerView != null) {
            headerView.setVisibility(View.VISIBLE);
            scheduleHeaderAutoHide();
        }
    }

    private void scheduleHeaderAutoHide() {
        cancelHeaderAutoHide();
        if (hasAnyActiveChannel()) {
            mainHandler.postDelayed(headerAutoHideRunnable, OVERLAY_AUTO_HIDE_MS);
        }
    }

    private void cancelHeaderAutoHide() {
        if (headerAutoHideRunnable != null) {
            mainHandler.removeCallbacks(headerAutoHideRunnable);
        }
    }

    private void flushTimerToPrefs() {
        timerTicksSinceFlush = 0;
        getSharedPreferences("multi_view_prefs", MODE_PRIVATE).edit()
            .putLong("time_left", Math.max(0L, timeLeftSeconds))
            .apply();
    }

    private void ensureServerIsRunningThrottled(Context context) {
        long now = System.currentTimeMillis();
        if (now - lastServerCheckMs < SERVER_CHECK_COOLDOWN_MS) return;
        lastServerCheckMs = now;

        try {
            Intent serviceIntent = new Intent();
            serviceIntent.setClassName("com.termux", "com.termux.app.RunCommandService");
            serviceIntent.setAction("com.termux.RUN_COMMAND");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/home/.skyutilz.sh");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"--run", "boot"});
            serviceIntent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
            serviceIntent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", 1);
            context.startService(serviceIntent);

            TxUtils.checkPluginAndStartService(context, 8180, false, TxVerify.isPremium(context));
        } catch (Exception e) {
            Log.e(TAG, "Could not start background server", e);
        }
    }

    private int detectInitialFormat(String videoUrl, String licenseUrl, String manifestType) {
        if (manifestType != null && !manifestType.trim().isEmpty()) {
            String mt = manifestType.toLowerCase(Locale.US);
            if (mt.contains("mpd") || mt.contains("dash")) return 1;
            if (mt.contains("hls") || mt.contains("m3u8")) return 2;
        }
        if (videoUrl != null) {
            String lower = videoUrl.toLowerCase(Locale.US);
            if (lower.contains(".mpd")) return 1;
            if (lower.contains(".m3u8") || lower.contains("index.php") || lower.contains("stream.php")) return 2;
            if (lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".ts")) return 3;
        }
        if (licenseUrl != null && !licenseUrl.trim().isEmpty()) {
            return 1;
        }
        return 0;
    }

    private void disableSSLCertificateChecking() {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAllCerts, new java.security.SecureRandom());
            HttpsURLConnection.setDefaultSSLSocketFactory(sc.getSocketFactory());
            HttpsURLConnection.setDefaultHostnameVerifier((hostname, session) -> true);
        } catch (Exception e) {
            Log.e(TAG, "Failed to disable SSL checking", e);
        }
    }

    private void enableStickyFullscreen() {
        if (getWindow() != null && getWindow().getDecorView() != null) {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enableStickyFullscreen();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        enableStickyFullscreen();
        updateGridLayout(currentLayoutMode);
    }

    private void updatePremiumUI() {
        boolean isPremium = TxVerify.isPremium(this);

        if (isPremium) {
            if (overlay != null) overlay.setVisibility(View.GONE);
            if (gridLayout != null) gridLayout.setVisibility(View.VISIBLE);
            if (btnLayout != null) btnLayout.setVisibility(View.VISIBLE);
            if (btnGroups != null) btnGroups.setVisibility(View.VISIBLE);
            if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.VISIBLE);
            if (btnClearAll != null) btnClearAll.setVisibility(View.VISIBLE);
            if (tvTimer != null) tvTimer.setVisibility(View.GONE);
            if (btnPremiumHeader != null) btnPremiumHeader.setVisibility(View.GONE);
            mainHandler.removeCallbacks(timerRunnable);
        } else {
            if (tvTimer != null) {
                tvTimer.setVisibility(View.VISIBLE);
                long mins = Math.max(0, timeLeftSeconds / 60);
                long secs = Math.max(0, timeLeftSeconds % 60);
                tvTimer.setText(String.format(Locale.US, "Free: %02d:%02d", mins, secs));
            }
            if (btnPremiumHeader != null) btnPremiumHeader.setVisibility(View.VISIBLE);

            if (timeLeftSeconds <= 0) {
                for (SlotViewHolder slot : slots) {
                    if (slot != null && slot.player != null) {
                        try {
                            slot.player.stop();
                        } catch (Exception ignored) {}
                    }
                }
                if (headerView != null) headerView.setVisibility(View.VISIBLE);
                cancelHeaderAutoHide();
                if (overlay != null) overlay.setVisibility(View.VISIBLE);
                if (gridLayout != null) gridLayout.setVisibility(View.GONE);
                if (btnLayout != null) btnLayout.setVisibility(View.GONE);
                if (btnGroups != null) btnGroups.setVisibility(View.GONE);
                if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.GONE);
                if (btnClearAll != null) btnClearAll.setVisibility(View.GONE);
                mainHandler.removeCallbacks(timerRunnable);
            } else {
                if (overlay != null) overlay.setVisibility(View.GONE);
                if (gridLayout != null) gridLayout.setVisibility(View.VISIBLE);
                if (btnLayout != null) btnLayout.setVisibility(View.VISIBLE);
                if (btnGroups != null) btnGroups.setVisibility(View.VISIBLE);
                if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.VISIBLE);
                if (btnClearAll != null) btnClearAll.setVisibility(View.VISIBLE);

                mainHandler.removeCallbacks(timerRunnable);
                mainHandler.postDelayed(timerRunnable, 1000);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        enableStickyFullscreen();
        updatePremiumUI();

        if (TxVerify.isPremium(this) || timeLeftSeconds > 0) {
            List<Integer> order = new ArrayList<>();
            if (activeAudioSlotIndex >= 0 && activeAudioSlotIndex < currentGridCount) {
                order.add(activeAudioSlotIndex);
            }
            for (int i = 0; i < currentGridCount; i++) {
                if (i != activeAudioSlotIndex) order.add(i);
            }

            long delay = 0L;
            for (int slotIdx : order) {
                SlotViewHolder holder = slots[slotIdx];
                if (holder == null || holder.channel == null) continue;

                final long currentDelay = delay;
                if (holder.player != null) {
                    cancelSlotPendingStart(holder);
                    holder.pendingStartRunnable = () -> {
                        holder.pendingStartRunnable = null;
                        if (holder.player != null) {
                            holder.player.seekToDefaultPosition();
                            holder.player.setPlayWhenReady(true);
                        }
                    };
                    if (currentDelay == 0L) holder.pendingStartRunnable.run();
                    else mainHandler.postDelayed(holder.pendingStartRunnable, currentDelay);
                    delay += RESUME_STAGGER_MS;
                } else {
                    loadChannelIntoSlot(slotIdx, holder.channel, currentDelay);
                    delay += STAGGER_DELAY_MS;
                }
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        flushTimerToPrefs();
        pauseAllPlayers();
        PlaybackNotificationHelper.cancelPlayingNotification(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        for (int i = 0; i < MAX_SLOTS; i++) {
            if (slots[i] != null) {
                releasePlayer(slots[i]);
            }
        }

        final OkHttpClient clientToClose = sharedOkHttpClient;
        sharedOkHttpClient = null;
        if (clientToClose != null) {
            new Thread(() -> {
                try {
                    clientToClose.dispatcher().cancelAll();
                    clientToClose.connectionPool().evictAll();
                    clientToClose.dispatcher().executorService().shutdown();
                } catch (Exception e) {
                    Log.w(TAG, "Error shutting down OkHttpClient", e);
                }
            }, "OkHttpCleanup").start();
        }

        PlaybackNotificationHelper.cancelPlayingNotification(this);
    }


    private boolean isTopRowSlot(int slotIndex) {
        if (slotIndex < 0) return false;
        boolean isPortrait = (getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT);
        switch (currentLayoutMode) {
            case LAYOUT_1:
                return slotIndex == 0;
            case LAYOUT_2:
                return isPortrait ? (slotIndex == 0) : (slotIndex == 0 || slotIndex == 1);
            case LAYOUT_3:
                return isPortrait ? (slotIndex == 0) : (slotIndex == 0 || slotIndex == 1);
            case LAYOUT_4_SPOTLIGHT:
                return isPortrait ? (slotIndex == 0) : (slotIndex == 0 || slotIndex == 1);
            case LAYOUT_4_GRID:
            default:
                return slotIndex == 0 || slotIndex == 1;
        }
    }

    private int findFocusedSlotIndex() {
        View focused = getCurrentFocus();
        if (focused == null) return -1;
        for (int i = 0; i < currentGridCount; i++) {
            if (slots[i] != null && slots[i].container == focused) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();

            if (keyCode == KeyEvent.KEYCODE_DPAD_UP
                && headerView != null
                && headerView.getVisibility() != View.VISIBLE) {
                int focusedSlot = findFocusedSlotIndex();
                if (isTopRowSlot(focusedSlot)) {
                    revealHeaderTemporarily();
                    if (btnLayout != null && btnLayout.getVisibility() == View.VISIBLE) {
                        btnLayout.requestFocus();
                    }
                    return true;
                }
            }

            int digitSlot = -1;
            if (keyCode >= KeyEvent.KEYCODE_1 && keyCode <= KeyEvent.KEYCODE_4) {
                digitSlot = keyCode - KeyEvent.KEYCODE_1;
            } else if (keyCode >= KeyEvent.KEYCODE_NUMPAD_1 && keyCode <= KeyEvent.KEYCODE_NUMPAD_4) {
                digitSlot = keyCode - KeyEvent.KEYCODE_NUMPAD_1;
            }
            if (digitSlot >= 0 && digitSlot < currentGridCount && slots[digitSlot] != null) {
                slots[digitSlot].container.requestFocus();
                if (slots[digitSlot].channel != null) {
                    setActiveAudioSlot(digitSlot);
                } else {
                    openChannelPicker(digitSlot);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (headerView != null && headerView.hasFocus() && currentGridCount > 0 && slots[0] != null) {
                slots[Math.min(activeAudioSlotIndex, currentGridCount - 1)].container.requestFocus();
                return true;
            }
            finish();
            return true;
        } else if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            revealHeaderTemporarily();
            int targetIdx = findFocusedSlotIndex();
            if (targetIdx < 0) targetIdx = activeAudioSlotIndex;
            if (targetIdx >= 0 && targetIdx < currentGridCount) {
                showSlotContextMenu(slots[targetIdx]);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
