package com.termux.sky.hanaplayer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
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

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.cert.X509Certificate;

import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback;
import androidx.media3.exoplayer.drm.UnsupportedDrmException;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.BehindLiveWindowException;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.AspectRatioFrameLayout;

import java.util.Collections;
import androidx.media3.ui.PlayerView;

import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.TxVerify;
import com.termux.sky.play_master.ExoPlayerActivityDRM;
import com.termux.sky.play_master.PlaybackNotificationHelper;
import com.termux.sky.plugin_parser.ChannelModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class HanaMultiViewActivity extends AppCompatActivity {

    private static final String TAG = "HanaMultiViewActivity";
    private static final int MAX_SLOTS = 4; // Strictly capped at 4 streams max

    private GridLayout gridLayout;
    private int currentGridCount = 1; // Start with 1 single cell default!
    private int activeAudioSlotIndex = 0;

    private SlotViewHolder[] slots = new SlotViewHolder[MAX_SLOTS];
    private float density;
    
    private long timeLeftSeconds;
    private android.os.Handler timerHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable timerRunnable;
    private TextView tvTimer;
    private Button btnPremiumHeader;
    private LinearLayout overlay;
    private Button btnGroups;
    private ImageButton btnSaveGroup;
    private ImageButton btnClearAll;

    private static class SlotViewHolder {
        int index;
        FrameLayout container;
        AspectRatioFrameLayout aspectLayout;
        PlayerView playerView;
        ExoPlayer player;
        ChannelModel channel;

        LinearLayout emptyStateView;
        LinearLayout controlOverlay;

        TextView tvTitle;
        TextView tvLiveBadge;
        ImageView imgAudioStatus;

        ProgressBar progressBar;
        ImageButton btnAudio;
        ImageButton btnFullscreen;
        ImageButton btnRefresh;
        ImageButton btnRemove;

        boolean isPlaying = false;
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
        int orientation = getResources().getConfiguration().orientation;
        if (orientation == Configuration.ORIENTATION_PORTRAIT) {
            currentGridCount = 2; // Default to 2 Grid on Portrait
        } else {
            currentGridCount = 4; // Default to 4 Grid on Landscape
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#08080E"));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        android.content.SharedPreferences prefs = getSharedPreferences("multi_view_prefs", MODE_PRIVATE);
        timeLeftSeconds = prefs.getLong("time_left", 3600); // 1 hour default

        View header = createHeaderBar();
        root.addView(header);

        FrameLayout gridContainer = new FrameLayout(this);
        LinearLayout.LayoutParams gridContainerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        gridContainerParams.setMargins((int) (4 * density), (int) (4 * density), (int) (4 * density), (int) (4 * density));
        gridContainer.setLayoutParams(gridContainerParams);

        gridLayout = new GridLayout(this);
        FrameLayout.LayoutParams gridParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        gridLayout.setLayoutParams(gridParams);
        gridContainer.addView(gridLayout);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(Color.parseColor("#E6000000"));
        overlay.setClickable(true);
        overlay.setFocusable(true);

        TextView tvPremium = new TextView(this);
        tvPremium.setText("Multi-View Free Time Expired!");
        tvPremium.setTextColor(Color.WHITE);
        tvPremium.setTextSize(18);
        tvPremium.setTypeface(null, Typeface.BOLD);
        tvPremium.setGravity(Gravity.CENTER);
        overlay.addView(tvPremium);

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
        overlay.addView(btnPremium);

        gridContainer.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
                    getSharedPreferences("multi_view_prefs", MODE_PRIVATE).edit()
                            .putLong("time_left", timeLeftSeconds).apply();

                    if (tvTimer != null) {
                        long mins = Math.max(0, timeLeftSeconds / 60);
                        long secs = Math.max(0, timeLeftSeconds % 60);
                        tvTimer.setText(String.format("Free: %02d:%02d", mins, secs));
                    }

                    if (timeLeftSeconds <= 0) {
                        updatePremiumUI();
                        return;
                    }
                }
                timerHandler.postDelayed(this, 1000);
            }
        };

        root.addView(gridContainer);

        setContentView(root);

        initSlots();
        updateGridDimensions(currentGridCount);
        updatePremiumUI();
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
        header.setPadding((int) (12 * density), (int) (8 * density), (int) (12 * density), (int) (8 * density));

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
        titleLp.setMargins(0, 0, (int) (16 * density), 0);
        appTitle.setLayoutParams(titleLp);
        header.addView(appTitle);

        tvTimer = new TextView(this);
        tvTimer.setTextColor(Color.parseColor("#FFD700"));
        tvTimer.setTextSize(14);
        tvTimer.setTypeface(null, Typeface.BOLD);
        tvTimer.setPadding((int)(8 * density), 0, (int)(8 * density), 0);
        long mins = Math.max(0, timeLeftSeconds / 60);
        long secs = Math.max(0, timeLeftSeconds % 60);
        tvTimer.setText(String.format("Free: %02d:%02d", mins, secs));
        header.addView(tvTimer);

        btnPremiumHeader = createHeaderTextButton("Activate Premium", v -> {
            Intent intent = new Intent(HanaMultiViewActivity.this, com.termux.sky.TxPremiumDialogActivity.class);
            startActivity(intent);
        });
        btnPremiumHeader.setTextColor(Color.parseColor("#FFD700"));
        header.addView(btnPremiumHeader);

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

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, (int) (36 * density));
        lp.setMargins((int) (4 * density), 0, (int) (4 * density), 0);
        btn.setLayoutParams(lp);
        btn.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
        btn.setOnClickListener(listener);
        return btn;
    }

    private ImageButton createHeaderIconButton(int iconResId, String title, View.OnClickListener listener) {
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(iconResId);
        btn.setBackgroundResource(R.drawable.img_btn_selector);
        btn.setColorFilter(Color.WHITE);
        btn.setPadding((int) (8 * density), (int) (8 * density), (int) (8 * density), (int) (8 * density));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (40 * density), (int) (40 * density));
        lp.setMargins((int) (4 * density), 0, 0, 0);
        btn.setLayoutParams(lp);

        btn.setContentDescription(title);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setOnClickListener(listener);
        return btn;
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
        updateTileBorder(container, false);
        
        container.setFocusable(true);
        container.setClickable(true);
        
        container.setPadding((int) (2 * density), (int) (2 * density), (int) (2 * density), (int) (2 * density));

        AspectRatioFrameLayout aspectLayout = new AspectRatioFrameLayout(this);
        aspectLayout.setAspectRatio(16f / 9f);
        aspectLayout.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);

        PlayerView playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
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
                (int) (36 * density), (int) (36 * density));
        pbLp.gravity = Gravity.CENTER;
        container.addView(progressBar, pbLp);
        holder.progressBar = progressBar;

        // Empty state view (+ Add Channel)
        LinearLayout emptyState = new LinearLayout(this);
        emptyState.setOrientation(LinearLayout.VERTICAL);
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setBackgroundColor(Color.parseColor("#12121A"));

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

        // Header / Control overlay inside cell
        LinearLayout controlOverlay = new LinearLayout(this);
        controlOverlay.setOrientation(LinearLayout.VERTICAL);
        controlOverlay.setBackgroundColor(Color.parseColor("#90000000"));
        controlOverlay.setPadding((int) (6 * density), (int) (4 * density), (int) (6 * density), (int) (4 * density));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvLive = new TextView(this);
        tvLive.setText("LIVE");
        tvLive.setTextColor(Color.parseColor("#FF1744"));
        tvLive.setTextSize(10);
        tvLive.setTypeface(null, Typeface.BOLD);
        tvLive.setPadding(0, 0, (int) (6 * density), 0);
        topRow.addView(tvLive);
        holder.tvLiveBadge = tvLive;

        ImageView imgAudio = new ImageView(this);
        imgAudio.setImageResource(R.drawable.tx_audio);
        imgAudio.setColorFilter(Color.parseColor("#00E5FF"));
        imgAudio.setVisibility(View.GONE);
        LinearLayout.LayoutParams audioLp = new LinearLayout.LayoutParams(
                (int) (16 * density), (int) (16 * density));
        audioLp.setMargins(0, 0, (int) (6 * density), 0);
        topRow.addView(imgAudio, audioLp);
        holder.imgAudioStatus = imgAudio;

        TextView tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(11);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setText("Slot #" + (index + 1));
        topRow.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        holder.tvTitle = tvTitle;

        // Action Buttons
        ImageButton btnFullscreen = createCellActionButton(R.drawable.tx_resize);
        btnFullscreen.setOnClickListener(v -> launchFullscreen(holder));
        topRow.addView(btnFullscreen);
        holder.btnFullscreen = btnFullscreen;

        ImageButton btnAudio = createCellActionButton(R.drawable.tx_audio);
        btnAudio.setOnClickListener(v -> setActiveAudioSlot(index));
        topRow.addView(btnAudio);
        holder.btnAudio = btnAudio;

        ImageButton btnRefresh = createCellActionButton(R.drawable.tx_reload);
        btnRefresh.setOnClickListener(v -> reloadSlotStream(holder));
        topRow.addView(btnRefresh);
        holder.btnRefresh = btnRefresh;

        ImageButton btnRemove = createCellActionButton(R.drawable.tx_cancel_r);
        btnRemove.setOnClickListener(v -> clearSlot(index));
        topRow.addView(btnRemove);
        holder.btnRemove = btnRemove;

        controlOverlay.addView(topRow);
        controlOverlay.setVisibility(View.GONE);

        container.addView(controlOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.controlOverlay = controlOverlay;

        holder.container = container;

        // Focus, Click & Long-Click Listeners for TV D-Pad & Touch
        container.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                setActiveAudioSlot(index);
                if (holder.channel != null) {
                    holder.controlOverlay.setVisibility(View.VISIBLE);
                }
            } else {
                if (holder.channel != null) {
                    holder.controlOverlay.setVisibility(View.GONE);
                }
            }
        });

        container.setOnClickListener(v -> {
            setActiveAudioSlot(index);
            if (holder.channel == null) {
                openChannelPicker(index);
            } else {
                if (holder.controlOverlay.getVisibility() == View.VISIBLE) {
                    holder.controlOverlay.setVisibility(View.GONE);
                } else {
                    holder.controlOverlay.setVisibility(View.VISIBLE);
                }
            }
        });

        container.setOnLongClickListener(v -> {
            showSlotContextMenu(holder);
            return true;
        });

        emptyState.setOnClickListener(v -> openChannelPicker(index));

        return holder;
    }

    private void showSlotContextMenu(SlotViewHolder holder) {
        if (holder == null) return;

        CharSequence[] options;
        if (holder.channel != null) {
            options = new CharSequence[]{
                    "Set Active Audio",
                    "Maximize Fullscreen",
                    "Refresh Stream",
                    "Change / Swap Channel",
                    "Close Stream Slot"
            };
        } else {
            options = new CharSequence[]{
                    "Add Channel"
            };
        }

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                .setTitle(holder.channel != null ? holder.channel.name : "Slot #" + (holder.index + 1))
                .setItems(options, (dialog, which) -> {
                    if (holder.channel != null) {
                        switch (which) {
                            case 0:
                                setActiveAudioSlot(holder.index);
                                break;
                            case 1:
                                launchFullscreen(holder);
                                break;
                            case 2:
                                reloadSlotStream(holder);
                                break;
                            case 3:
                                openChannelPicker(holder.index);
                                break;
                            case 4:
                                clearSlot(holder.index);
                                break;
                        }
                    } else {
                        openChannelPicker(holder.index);
                    }
                })
                .show();
    }

    private void updateTileBorder(FrameLayout container, boolean isActiveAudio) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(10 * density);
        shape.setColor(Color.parseColor("#0C0C14"));

        if (isActiveAudio) {
            shape.setStroke((int) (2.5f * density), Color.parseColor("#00E5FF"));
        } else {
            shape.setStroke((int) (1 * density), Color.parseColor("#222232"));
        }
        container.setBackground(shape);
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
        btn.setFocusable(true);
        return btn;
    }

    private void updateGridDimensions(int count) {
        if (count < 1) count = 1;
        if (count > MAX_SLOTS) count = MAX_SLOTS;

        this.currentGridCount = count;
        gridLayout.removeAllViews();

        int orientation = getResources().getConfiguration().orientation;
        boolean isPortrait = (orientation == Configuration.ORIENTATION_PORTRAIT);

        int cols = 1;
        int rows = 1;

        if (count == 1) {
            cols = 1;
            rows = 1;
        } else if (count == 2) {
            if (isPortrait) {
                cols = 1;
                rows = 2;
            } else {
                cols = 2;
                rows = 1;
            }
        } else if (count == 3) {
            cols = 2;
            rows = 2;
        } else if (count == 4) {
            cols = 2;
            rows = 2;
        }

        gridLayout.setColumnCount(cols);
        gridLayout.setRowCount(rows);

        for (int i = 0; i < MAX_SLOTS; i++) {
            if (i < count) {
                SlotViewHolder holder = slots[i];
                if (holder.container.getParent() != null) {
                    ((ViewGroup) holder.container.getParent()).removeView(holder.container);
                }

                GridLayout.LayoutParams params = new GridLayout.LayoutParams();
                params.width = 0;
                params.height = 0;

                if (count == 1) {
                    params.columnSpec = GridLayout.spec(0, 1, 1f);
                    params.rowSpec = GridLayout.spec(0, 1, 1f);
                } else if (count == 3 && i == 0) {
                    if (isPortrait) {
                        params.columnSpec = GridLayout.spec(0, 2, 1f);
                        params.rowSpec = GridLayout.spec(0, 1, 1f);
                    } else {
                        params.columnSpec = GridLayout.spec(0, 1, 1f);
                        params.rowSpec = GridLayout.spec(0, 2, 1f);
                    }
                } else {
                    int c = i % cols;
                    int r = i / cols;
                    if (count == 3 && isPortrait && i > 0) {
                        r = 1;
                        c = i - 1;
                    }
                    params.columnSpec = GridLayout.spec(c, 1f);
                    params.rowSpec = GridLayout.spec(r, 1f);
                }

                params.setMargins((int) (3 * density), (int) (3 * density), (int) (3 * density), (int) (3 * density));
                params.setGravity(Gravity.FILL);

                holder.container.setLayoutParams(params);
                holder.container.setVisibility(View.VISIBLE);
                gridLayout.addView(holder.container);
            } else {
                slots[i].container.setVisibility(View.GONE);
                releasePlayer(slots[i]);
            }
        }
    }

    private void openChannelPicker(int slotIndex) {
        HanaChannelPickerBottomSheet picker = new HanaChannelPickerBottomSheet(this, slotIndex, new HanaChannelPickerBottomSheet.OnChannelSelectedListener() {
            @Override
            public void onChannelSelected(ChannelModel channel) {
                loadChannelIntoSlot(slotIndex, channel);
            }

            @Override
            public void onGroupSelected(MultiViewGroupManager.MultiViewGroup group) {
                loadGroupStreams(group);
            }
        });
        picker.show();
    }

    private void openGroupsPicker() {
        HanaChannelPickerBottomSheet picker = new HanaChannelPickerBottomSheet(this, 0, "GROUPS", new HanaChannelPickerBottomSheet.OnChannelSelectedListener() {
            @Override
            public void onChannelSelected(ChannelModel channel) {
                loadChannelIntoSlot(0, channel);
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

        clearAllSlots();
        int count = Math.min(MAX_SLOTS, group.channels.size());
        this.currentGridCount = count;
        updateGridDimensions(count);

        for (int i = 0; i < count; i++) {
            loadChannelIntoSlot(i, group.channels.get(i));
        }

        Toast.makeText(this, "Loaded " + group.title + " (" + count + " channels)", Toast.LENGTH_SHORT).show();
    }

    private void loadChannelIntoSlot(int index, ChannelModel channel) {
        if (index < 0 || index >= MAX_SLOTS || channel == null) return;

        SlotViewHolder holder = slots[index];
        holder.channel = channel;
        holder.tvTitle.setText(channel.name != null ? channel.name : "Slot #" + (index + 1));
        holder.emptyStateView.setVisibility(View.GONE);
        holder.controlOverlay.setVisibility(View.VISIBLE);

        preparePlayerForSlot(holder);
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

    private void ensureServerIsRunning(Context context) {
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
            String mt = manifestType.toLowerCase();
            if (mt.contains("mpd") || mt.contains("dash")) return 1;
            if (mt.contains("hls") || mt.contains("m3u8")) return 2;
        }

        if (licenseUrl != null && !licenseUrl.trim().isEmpty()) {
            return 1;
        }

        if (videoUrl != null) {
            String lower = videoUrl.toLowerCase();
            if (lower.contains(".mpd")) return 1;
            if (lower.contains(".m3u8") || lower.contains("index.php") || lower.contains("stream.php")) {
                return 2;
            }
            if (lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".ts")) {
                return 3;
            }
        }

        return 0;
    }

    private void preparePlayerForSlot(SlotViewHolder holder, boolean forceSoftwareCodec) {
        if (!TxVerify.isPremium(this) && timeLeftSeconds <= 0) return;
        if (holder.channel == null || holder.channel.url == null) return;

        releasePlayer(holder);

        try {
            holder.progressBar.setVisibility(View.VISIBLE);

            String rawUrl = holder.channel.url;
            String v_url = rawUrl;
            String origin = null;
            String referer = null;
            String userAgent = holder.channel.userAgent;
            String cookie = holder.channel.cookie;

            try {
                if (v_url != null && v_url.contains("|")) {
                    String[] parts = v_url.split("\\|");
                    v_url = parts[0].trim();
                    for (int i = 1; i < parts.length; i++) {
                        String part = parts[i].trim();
                        String lowerPart = part.toLowerCase();
                        if (lowerPart.startsWith("origin=")) origin = part.substring(7);
                        else if (lowerPart.startsWith("referer=")) referer = part.substring(8);
                        else if (lowerPart.startsWith("referrer=")) referer = part.substring(9);
                        else if (lowerPart.startsWith("user-agent=")) userAgent = part.substring(11);
                        else if (lowerPart.startsWith("ua=")) userAgent = part.substring(3);
                        else if (lowerPart.startsWith("cookie=")) cookie = part.substring(7);
                    }
                }
                if (v_url != null) {
                    v_url = v_url.replaceAll("&$", "");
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
                    String lowerPart = part.toLowerCase();
                    if (lowerPart.startsWith("origin=")) origin = part.substring(7);
                    else if (lowerPart.startsWith("referer=")) referer = part.substring(8);
                    else if (lowerPart.startsWith("referrer=")) referer = part.substring(9);
                    else if (lowerPart.startsWith("user-agent=")) userAgent = part.substring(11);
                    else if (lowerPart.startsWith("ua=")) userAgent = part.substring(3);
                    else if (lowerPart.startsWith("cookie=")) cookie = part.substring(7);
                }
            }

            if (v_url != null && (v_url.contains("localhost") || v_url.contains("127.0.0.1"))) {
                ensureServerIsRunning(this);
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

            DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                    .setUserAgent(finalUserAgent)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(headers);

            MediaItem.Builder mediaItemBuilder = new MediaItem.Builder().setUri(Uri.parse(v_url));

            DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(dataSourceFactory);

            if (licenseUrl != null && !licenseUrl.trim().isEmpty()) {
                licenseUrl = licenseUrl.trim();
                String licenseType = getIntent() != null ? getIntent().getStringExtra("license_type") : null;
                boolean isWidevine = licenseUrl.toLowerCase().contains("widevine")
                        || licenseUrl.toLowerCase().contains("wv")
                        || licenseUrl.toLowerCase().contains("/key/")
                        || licenseUrl.toLowerCase().contains("/license/")
                        || licenseUrl.toLowerCase().contains("_key")
                        || licenseUrl.toLowerCase().contains("allowip")
                        || (licenseType != null && licenseType.toLowerCase().contains("widevine"));

                if (licenseUrl.toLowerCase().contains("clearkey")) {
                    isWidevine = false;
                }

                if (isWidevine) {
                    DefaultHttpDataSource.Factory drmDataSourceFactory = new DefaultHttpDataSource.Factory()
                            .setUserAgent(finalUserAgent)
                            .setAllowCrossProtocolRedirects(true)
                            .setDefaultRequestProperties(headers);

                    HttpMediaDrmCallback drmCallback = new HttpMediaDrmCallback(
                            licenseUrl,
                            drmDataSourceFactory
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
                                    .setLicenseUri(licenseUrl)
                                    .setLicenseRequestHeaders(headers)
                                    .build()
                    );
                } else {
                    mediaItemBuilder.setDrmConfiguration(
                            new MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                                    .setLicenseUri(licenseUrl)
                                    .setLicenseRequestHeaders(headers)
                                    .setMultiSession(true)
                                    .build()
                    );
                }
            }

            int formatType = detectInitialFormat(v_url, licenseUrl, holder.channel.manifestType);
            MediaSource mediaSource;

            if (formatType == 1) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD);
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            } else if (formatType == 2) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            } else if (formatType == 3) {
                mediaSource = new ProgressiveMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(mediaItemBuilder.build());
            } else {
                mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build());
            }

            MediaCodecSelector codecSelector = (mimeType, requiresSecureDecoder, requiresTunnelingDecoder) -> {
                List<MediaCodecInfo> decoderInfos =
                        MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder);

                if (decoderInfos.isEmpty()) return decoderInfos;

                List<MediaCodecInfo> sorted = new ArrayList<>(decoderInfos);
                boolean preferSoftware = forceSoftwareCodec || holder.index >= 1;

                Collections.sort(sorted, (a, b) -> {
                    boolean aIsUnstable = a.name.toLowerCase().contains("mtk") || a.name.toLowerCase().contains("realtek");
                    boolean bIsUnstable = b.name.toLowerCase().contains("mtk") || b.name.toLowerCase().contains("realtek");

                    if (preferSoftware || aIsUnstable || bIsUnstable) {
                        return Boolean.compare(a.hardwareAccelerated, b.hardwareAccelerated);
                    }
                    return 0;
                });

                return sorted;
            };

            DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                    .setMediaCodecSelector(codecSelector)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                    .setEnableDecoderFallback(true);

            boolean isTv = TxUtils.isTVDevice(this);
            int maxW = isTv ? 480 : 640;
            int maxH = isTv ? 270 : 360;

            DefaultTrackSelector trackSelector = new DefaultTrackSelector(this);
            trackSelector.setParameters(trackSelector.getParameters().buildUpon()
                    .setForceHighestSupportedBitrate(false)
                    .setMaxVideoSize(maxW, maxH)
                    .setMaxVideoFrameRate(isTv ? 25 : 30)
                    .build());

            ExoPlayer player = new ExoPlayer.Builder(this, renderersFactory)
                    .setTrackSelector(trackSelector)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .build();

            holder.player = player;
            holder.playerView.setPlayer(player);

            player.setMediaSource(mediaSource);
            player.prepare();

            // Active Audio Routing & Audio Track Optimization
            if (holder.index == activeAudioSlotIndex) {
                player.setVolume(1.0f);
                player.setTrackSelectionParameters(
                        player.getTrackSelectionParameters().buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .build()
                );
                holder.imgAudioStatus.setVisibility(View.VISIBLE);
                updateTileBorder(holder.container, true);
            } else {
                player.setVolume(0.0f);
                player.setTrackSelectionParameters(
                        player.getTrackSelectionParameters().buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                                .build()
                );
                holder.imgAudioStatus.setVisibility(View.GONE);
                updateTileBorder(holder.container, false);
            }

            player.setPlayWhenReady(true);

            player.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (playbackState == Player.STATE_BUFFERING) {
                        holder.progressBar.setVisibility(View.VISIBLE);
                    } else if (playbackState == Player.STATE_READY) {
                        holder.progressBar.setVisibility(View.GONE);
                        holder.isPlaying = true;
                        PlaybackNotificationHelper.showPlayingNotification(HanaMultiViewActivity.this, "Hana MultiView");
                    } else if (playbackState == Player.STATE_ENDED) {
                        holder.progressBar.setVisibility(View.GONE);
                    }
                }

                @Override
                public void onPlayerError(PlaybackException error) {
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
                    String causeMsg = cause != null && cause.getMessage() != null ? cause.getMessage() : "";

                    boolean isCodecMemoryError = errorMsg.contains("NO_MEMORY") || causeMsg.contains("NO_MEMORY")
                            || errorMsg.contains("DecoderInitException") || causeMsg.contains("CodecException")
                            || (cause instanceof MediaCodecRenderer.DecoderInitializationException);

                    if (!forceSoftwareCodec && isCodecMemoryError) {
                        Log.w(TAG, "Hardware decoder memory full on Slot #" + (holder.index + 1) + ". Retrying with software decoder fallback...");
                        preparePlayerForSlot(holder, true);
                    } else {
                        Toast.makeText(HanaMultiViewActivity.this,
                                "Error playing slot #" + (holder.index + 1), Toast.LENGTH_SHORT).show();
                    }
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize player for slot #" + holder.index, e);
            holder.progressBar.setVisibility(View.GONE);
        }
    }

    private void preparePlayerForSlot(SlotViewHolder holder) {
        preparePlayerForSlot(holder, false);
    }

    private void setActiveAudioSlot(int activeIndex) {
        this.activeAudioSlotIndex = activeIndex;

        for (int i = 0; i < currentGridCount; i++) {
            SlotViewHolder holder = slots[i];
            if (holder != null && holder.container != null) {
                if (i == activeIndex) {
                    if (holder.player != null) {
                        holder.player.setVolume(1.0f);
                        holder.player.setTrackSelectionParameters(
                                holder.player.getTrackSelectionParameters().buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                        .build()
                        );
                    }
                    holder.imgAudioStatus.setVisibility(View.VISIBLE);
                    updateTileBorder(holder.container, true);
                } else {
                    if (holder.player != null) {
                        holder.player.setVolume(0.0f);
                        holder.player.setTrackSelectionParameters(
                                holder.player.getTrackSelectionParameters().buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                                        .build()
                        );
                    }
                    holder.imgAudioStatus.setVisibility(View.GONE);
                    updateTileBorder(holder.container, false);
                }
            }
        }
    }

    private void reloadSlotStream(SlotViewHolder holder) {
        if (holder != null && holder.channel != null) {
            preparePlayerForSlot(holder);
        }
    }

    private void clearSlot(int index) {
        if (index >= 0 && index < MAX_SLOTS) {
            SlotViewHolder holder = slots[index];
            releasePlayer(holder);
            holder.channel = null;
            holder.tvTitle.setText("Slot #" + (index + 1));
            holder.emptyStateView.setVisibility(View.VISIBLE);
            holder.controlOverlay.setVisibility(View.GONE);
            holder.imgAudioStatus.setVisibility(View.GONE);
            updateTileBorder(holder.container, false);
        }
    }

    private void clearAllSlots() {
        for (int i = 0; i < MAX_SLOTS; i++) {
            clearSlot(i);
        }
        int orientation = getResources().getConfiguration().orientation;
        if (orientation == Configuration.ORIENTATION_PORTRAIT) {
            updateGridDimensions(2);
        } else {
            updateGridDimensions(4);
        }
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
        for (int i = 0; i < currentGridCount; i++) {
            if (slots[i] != null && slots[i].player != null) {
                slots[i].player.setPlayWhenReady(false);
            }
        }
    }

    private void releasePlayer(SlotViewHolder holder) {
        if (holder.player != null) {
            try {
                holder.player.stop();
                holder.player.release();
            } catch (Exception e) {
                Log.e(TAG, "Error releasing player for slot #" + holder.index, e);
            }
            holder.player = null;
            holder.playerView.setPlayer(null);
            holder.isPlaying = false;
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
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        enableStickyFullscreen();
        if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            updateGridDimensions(2);
        } else {
            updateGridDimensions(4);
        }
    }

    private void updatePremiumUI() {
        boolean isPremium = TxVerify.isPremium(this);

        if (isPremium) {
            if (overlay != null) overlay.setVisibility(View.GONE);
            if (gridLayout != null) gridLayout.setVisibility(View.VISIBLE);
            if (btnGroups != null) btnGroups.setVisibility(View.VISIBLE);
            if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.VISIBLE);
            if (btnClearAll != null) btnClearAll.setVisibility(View.VISIBLE);
            if (tvTimer != null) tvTimer.setVisibility(View.GONE);
            if (btnPremiumHeader != null) btnPremiumHeader.setVisibility(View.GONE);
            if (timerHandler != null && timerRunnable != null) {
                timerHandler.removeCallbacks(timerRunnable);
            }
        } else {
            if (tvTimer != null) {
                tvTimer.setVisibility(View.VISIBLE);
                long mins = Math.max(0, timeLeftSeconds / 60);
                long secs = Math.max(0, timeLeftSeconds % 60);
                tvTimer.setText(String.format("Free: %02d:%02d", mins, secs));
            }
            if (btnPremiumHeader != null) {
                btnPremiumHeader.setVisibility(View.VISIBLE);
            }

            if (timeLeftSeconds <= 0) {
                for (SlotViewHolder slot : slots) {
                    if (slot != null && slot.player != null) {
                        try {
                            slot.player.stop();
                        } catch (Exception ignored) {}
                    }
                }
                if (overlay != null) overlay.setVisibility(View.VISIBLE);
                if (gridLayout != null) gridLayout.setVisibility(View.GONE);
                if (btnGroups != null) btnGroups.setVisibility(View.GONE);
                if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.GONE);
                if (btnClearAll != null) btnClearAll.setVisibility(View.GONE);
                if (timerHandler != null && timerRunnable != null) {
                    timerHandler.removeCallbacks(timerRunnable);
                }
            } else {
                if (overlay != null) overlay.setVisibility(View.GONE);
                if (gridLayout != null) gridLayout.setVisibility(View.VISIBLE);
                if (btnGroups != null) btnGroups.setVisibility(View.VISIBLE);
                if (btnSaveGroup != null) btnSaveGroup.setVisibility(View.VISIBLE);
                if (btnClearAll != null) btnClearAll.setVisibility(View.VISIBLE);

                if (timerHandler != null && timerRunnable != null) {
                    timerHandler.removeCallbacks(timerRunnable);
                    timerHandler.postDelayed(timerRunnable, 1000);
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        enableStickyFullscreen();
        updatePremiumUI();
        if (TxVerify.isPremium(this) || timeLeftSeconds > 0) {
            for (int i = 0; i < currentGridCount; i++) {
                if (slots[i] != null && slots[i].player != null) {
                    slots[i].player.setPlayWhenReady(true);
                } else if (slots[i] != null && slots[i].channel != null) {
                    preparePlayerForSlot(slots[i]);
                }
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pauseAllPlayers();
        PlaybackNotificationHelper.cancelPlayingNotification(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        
        if (timerHandler != null && timerRunnable != null) {
            timerHandler.removeCallbacks(timerRunnable);
        }
        
        for (int i = 0; i < MAX_SLOTS; i++) {
            releasePlayer(slots[i]);
        }
        PlaybackNotificationHelper.cancelPlayingNotification(this);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        } else if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (activeAudioSlotIndex >= 0 && activeAudioSlotIndex < currentGridCount) {
                showSlotContextMenu(slots[activeAudioSlotIndex]);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
