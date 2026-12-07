package com.termux.sky.hanaplayer;

import android.animation.LayoutTransition;
import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.startapp.sdk.ads.banner.Banner;
import com.termux.R;
import com.termux.sky.TxSettingsActivity;
import com.termux.sky.TxUtils;
import com.termux.sky.TxVerify;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;
import com.termux.sky.tv_home_preview.FavoriteChannelsManager;
import com.termux.sky.tv_home_preview.RecentChannelsManager;
import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.play_master.ExoPlayerActivityDRM;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugin_parser.PlaylistManager;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

public class HanaPlayerActivity extends AppCompatActivity {

    private LinearLayout root;
    private ChipGroup chipGroup;
    private HanaChannelAdapter adapter;
    private List<ChannelModel> displayList = new ArrayList<>();
    private Set<String> selectedPorts = new HashSet<>();
    private boolean isUpdatingChips = false;
    private ImageButton btnMenu;
    private View loadingView;

    private ImageButton btnSearch;
    private ImageButton btnRemap;
    private ImageButton btnMultiView;
    private EditText searchBox;
    private String currentSearchQuery = "";

    private SharedPreferences prefs;

    private boolean isLaunch = true;
    private boolean isFirstLaunch = true;

    private static final String UI_PREFS = "settings";
    private static final String SELECTED_CHIPS_KEY = "selected_chips";
    private static final String SELECTED_GROUPS_KEY = "selected_groups";

    private ChipGroup groupChipGroup;
    private Set<String> selectedGroups = new HashSet<>(Collections.singletonList("All"));
    private List<ChannelModel> currentPortChannels = new ArrayList<>();
    private boolean isUpdatingGroupChips = false;
    private int currentSortMode = 0;
    private boolean isRearrangeMode = false;
    private int selectedMovePosition = -1;
    private TextView rearrangeBanner;
    private RecyclerView recyclerView;

    private AlertDialog serverInitDialog;

    private boolean mLongPressConsumed = false;
    private boolean mIsTrackingRemap = false;

    private static final java.util.concurrent.ExecutorService EXECUTOR = java.util.concurrent.Executors.newFixedThreadPool(4);
    private static volatile List<ChannelModel> staticChannelsCache = null;
    private static volatile boolean isServerReady = false;
    private static volatile boolean isServerStarting = false;
    private static volatile Set<String> staticLastGroups = null;

    public static void invalidateCache() {
        staticChannelsCache = null;
        staticLastGroups = null;
    }

    private List<ChannelModel> allChannelsCache = null;
    private final StringBuilder numInputBuffer = new StringBuilder();
    private final Handler numInputHandler = new Handler(Looper.getMainLooper());
    private Runnable numInputRunnable;
    private TextView numInputOverlay;
    private static final long NUM_TUNE_DELAY_MS = 2500;

    private final Object cacheLock = new Object();
    private volatile boolean isFetchingMissingInBg = false;
    private boolean isEpgGuideMode = false;
    private EpgGuideAdapter epgAdapter;
    private LinearLayout epgHeaderBar;

    private TextView epgNowBadge;

    private long lastBackPressTime = 0;
    private final Handler epgClockHandler = new Handler(Looper.getMainLooper());
    private final Runnable epgClockRunnable = new Runnable() {
        @Override
        public void run() {
            if (isEpgGuideMode && epgAdapter != null) {
                float density = getResources().getDisplayMetrics().density;
                epgAdapter.updateNowLinePosition(density);
                updateEpgNowBadge(density);
            }
            epgClockHandler.postDelayed(this, 60_000L); // Tick every 1 minute
        }
    };

    private void updateEpgNowBadge(float density) {
        if (epgNowBadge == null || epgAdapter == null) return;
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault());
        epgNowBadge.setText(sdf.format(new java.util.Date()));
        if (epgNowBadge.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) epgNowBadge.getLayoutParams();
            lp.leftMargin = Math.max(0, epgAdapter.getNowOffsetPx(density) - (int) (28 * density));
            epgNowBadge.setLayoutParams(lp);
        }
    }

    private void updateRemapButtonVisibility() {
        if (btnRemap == null) return;
        boolean isTv = TxUtils.isTVDevice(this);
        if (isTv) {
            btnRemap.setVisibility(View.VISIBLE);
        } else {
            boolean hasRemote = isBluetoothRemoteConnected();
            btnRemap.setVisibility(hasRemote ? View.VISIBLE : View.GONE);
        }
    }

    private boolean isBluetoothRemoteConnected() {
        try {
            int[] deviceIds = android.view.InputDevice.getDeviceIds();
            for (int id : deviceIds) {
                android.view.InputDevice device = android.view.InputDevice.getDevice(id);
                if (device != null && !device.isVirtual()) {
                    int sources = device.getSources();
                    boolean isDpad = (sources & android.view.InputDevice.SOURCE_DPAD) == android.view.InputDevice.SOURCE_DPAD;
                    boolean isGamepad = (sources & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD;
                    boolean isKeyboard = (sources & android.view.InputDevice.SOURCE_KEYBOARD) == android.view.InputDevice.SOURCE_KEYBOARD;

                    boolean isExternalDevice = true;
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        isExternalDevice = device.isExternal();
                    }

                    if ((isDpad || isGamepad || (isKeyboard && isExternalDevice)) && !device.getName().toLowerCase().contains("virtual")) {
                        return true;
                    }
                }
            }
        } catch (Exception e) {
            Log.e("HanaPlayerActivity", "Error checking bluetooth remote", e);
        }
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateRemapButtonVisibility();
        epgClockHandler.removeCallbacks(epgClockRunnable);
        epgClockHandler.post(epgClockRunnable);

        if (chipGroup == null || chipGroup.getChildCount() == 0) {
            initChips();
        }

        if (allChannelsCache == null || allChannelsCache.isEmpty()) {
            EXECUTOR.execute(() -> {
                boolean alive = isServerRunning();
                if (!alive) {
                    try {
                        new TxUtils().ensureServerIsRunning(getApplicationContext());
                    } catch (Exception ignored) {}
                }
                runOnUiThread(() -> {
                    initChips();
                    loadActiveData();
                });
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        epgClockHandler.removeCallbacks(epgClockRunnable);
    }


    @SuppressLint("SetTextI18n")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        isLaunch = prefs.getBoolean("auto_launch_channel", false);
        currentSortMode = prefs.getInt("sort_mode", 0);
        isEpgGuideMode = prefs.getBoolean("epg_guide_layout", false);

        float density = getResources().getDisplayMetrics().density;

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0E1628"));

        root.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));


        LayoutTransition transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        root.setLayoutTransition(transition);

        try {
            Window window = getWindow();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }

            WindowCompat.setDecorFitsSystemWindows(window, false);

            WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(window, window.getDecorView());

            if (controller != null) {
                controller.hide(WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.navigationBars());
                controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );
            }

            ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {

                return insets;
            });

        } catch (Exception e) {
            Log.d("HANA_PLAYER", "SystemUI flags error");
        }

        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(10, 5, 0, 5);

        TextView titleBar = new TextView(this);
        titleBar.setText("🌸 Hana Player");
        titleBar.setTextSize(22);
        titleBar.setTypeface(null, Typeface.BOLD);
        titleBar.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleBar.setLayoutParams(titleParams);

        header.addView(titleBar);

        if (TxVerify.isPremium(this)) {
            TextView proBadge = new TextView(this);
            proBadge.setText("PRO");
            proBadge.setTextSize(10);
            proBadge.setTypeface(null, Typeface.BOLD);
            proBadge.setTextColor(Color.BLACK);
            proBadge.setPadding(12, 2, 12, 2);
            proBadge.setGravity(Gravity.CENTER);

            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.parseColor("#FFD700"));
            badgeBg.setCornerRadius(10f);
            proBadge.setBackground(badgeBg);

            LinearLayout.LayoutParams proParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            proParams.setMargins(15, 0, 0, 0);
            proBadge.setLayoutParams(proParams);

            header.addView(proBadge);
        }

        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1.0f));


        btnSearch = new ImageButton(this);
        btnSearch.setImageResource(R.drawable.tx_search);
        btnSearch.setBackgroundResource(R.drawable.img_btn_selector);
        btnSearch.setColorFilter(Color.WHITE);
        btnSearch.setPadding(10, 10, 10, 10);

        btnSearch.setMinimumWidth((int) (48 * density));
        btnSearch.setMinimumHeight((int) (48 * density));
        btnSearch.setOnClickListener(v -> toggleSearch());
        header.addView(btnSearch);

        btnRemap = new ImageButton(this);
        btnRemap.setImageResource(R.drawable.tx_remote);
        btnRemap.setBackgroundResource(R.drawable.img_btn_selector);
        btnRemap.setColorFilter(android.graphics.Color.WHITE);
        btnRemap.setPadding(10, 10, 10, 10);

        btnRemap.setMinimumWidth((int) (48 * density));
        btnRemap.setMinimumHeight((int) (48 * density));
        btnRemap.setOnClickListener(v -> showButtonRemappingDialog());
        header.addView(btnRemap);

        btnMultiView = new ImageButton(this);
        btnMultiView.setImageResource(R.drawable.tx_multiview);
        btnMultiView.setBackgroundResource(R.drawable.img_btn_selector);
        btnMultiView.setColorFilter(android.graphics.Color.WHITE);
        btnMultiView.setPadding(10, 10, 10, 10);

        btnMultiView.setMinimumWidth((int) (48 * density));
        btnMultiView.setMinimumHeight((int) (48 * density));
        btnMultiView.setOnClickListener(v -> {
            Intent intent = new Intent(HanaPlayerActivity.this, HanaMultiViewActivity.class);
            startActivity(intent);
        });
        header.addView(btnMultiView);


        btnMenu = new ImageButton(this);
        btnMenu.setImageResource(R.drawable.tx_more);
        btnMenu.setBackgroundResource(R.drawable.img_btn_selector);
        btnMenu.setColorFilter(Color.WHITE);
        btnMenu.setPadding(10, 10, 10, 10);

        btnMenu.setMinimumWidth((int) (48 * density));
        btnMenu.setMinimumHeight((int) (48 * density));
        btnMenu.setOnClickListener(this::showPopupMenu);
        header.addView(btnMenu);

        root.addView(header);

        updateRemapButtonVisibility();


        rearrangeBanner = new TextView(this);
        rearrangeBanner.setText("Rearrange Mode ON: Long-press to drag (Phone) or select to move (TV)");
        rearrangeBanner.setBackgroundColor(Color.parseColor("#FFD700"));
        rearrangeBanner.setTextColor(Color.BLACK);
        rearrangeBanner.setTextSize(15);
        rearrangeBanner.setPadding(20, 15, 20, 15);
        rearrangeBanner.setGravity(Gravity.CENTER);
        rearrangeBanner.setTypeface(null, Typeface.BOLD);
        rearrangeBanner.setVisibility(View.GONE);
        root.addView(rearrangeBanner);


        FrameLayout searchContainer = new FrameLayout(this);
        searchContainer.setVisibility(View.GONE);

        LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        int horizontalMargin = (int) (16 * density);
        int topMargin = (int) (8 * density);
        int bottomMargin = (int) (16 * density);
        containerParams.setMargins(horizontalMargin, topMargin, horizontalMargin, bottomMargin);
        searchContainer.setLayoutParams(containerParams);

        searchBox = new EditText(this);
        searchBox.setHint("Search channels...");
        searchBox.setHintTextColor(Color.LTGRAY);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setSingleLine(true);
        searchBox.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f);

        int paddingSides = (int) (20 * density);
        int paddingTopBottom = (int) (12 * density);
        int paddingRightClear = (int) (50 * density);
        searchBox.setPadding(paddingSides, paddingTopBottom, paddingRightClear, paddingTopBottom);

        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.parseColor("#1E2738"));
        searchBg.setCornerRadius(50f * density);
        searchBox.setBackground(searchBg);

        ImageButton btnClear = new ImageButton(this);
        btnClear.setImageResource(R.drawable.tx_cancel_r);
        btnClear.setColorFilter(Color.GRAY);
        btnClear.setBackgroundResource(R.drawable.img_btn_selector);
        btnClear.setVisibility(View.GONE);

        int btnSize = (int) (40 * density);
        FrameLayout.LayoutParams clearBtnParams = new FrameLayout.LayoutParams(btnSize, btnSize);
        clearBtnParams.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        clearBtnParams.rightMargin = (int) (8 * density);
        btnClear.setLayoutParams(clearBtnParams);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentSearchQuery = s.toString();
                btnClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                applyGroupFilter();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });
        btnClear.setOnClickListener(v -> searchBox.setText(""));
        searchContainer.addView(searchBox);
        searchContainer.addView(btnClear);
        root.addView(searchContainer);


        HorizontalScrollView chipScroll = new HorizontalScrollView(this);

        chipScroll.setClipToPadding(false);
        chipScroll.setPadding((int) (10 * density), 0, (int) (48 * density), 0);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        chipGroup = new ChipGroup(this);
        chipGroup.setSingleSelection(false);
        chipGroup.setSingleLine(true);
        chipGroup.setChipSpacingHorizontal(12);
        chipScroll.addView(chipGroup);
        root.addView(chipScroll);

        HorizontalScrollView groupChipScroll = new HorizontalScrollView(this);

        groupChipScroll.setClipToPadding(false);
        groupChipScroll.setPadding((int) (10 * density), (int) (10 * density), (int) (48 * density), (int) (10 * density));
        groupChipScroll.setHorizontalScrollBarEnabled(false);
        groupChipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        groupChipGroup = new ChipGroup(this);
        groupChipGroup.setSingleSelection(false);
        groupChipGroup.setSingleLine(true);
        groupChipGroup.setChipSpacingHorizontal(12);
        groupChipScroll.addView(groupChipGroup);
        root.addView(groupChipScroll);


        loadingView = createSkeletonGrid(density);
        epgAdapter = new EpgGuideAdapter(displayList, this::onChannelClick, this::onChannelLongClick);
        epgAdapter.setProgramClickListener(this::onProgramClick);
        epgHeaderBar = createEpgTimeHeader(density);
        epgHeaderBar.setVisibility(isEpgGuideMode ? View.VISIBLE : View.GONE);
        root.addView(epgHeaderBar);
        root.addView(loadingView);

        recyclerView = new RecyclerView(this);
        int savedColumns = prefs.getInt("grid_columns", 0);
        int spanCount;

        if (savedColumns > 0) {
            spanCount = savedColumns;
        } else {
            int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
            int itemWidthPx = (int) (120 * getResources().getDisplayMetrics().density);
            spanCount = Math.max(2, screenWidthPx / itemWidthPx);
        }

        GridLayoutManager gridLayoutManager = new GridLayoutManager(this, spanCount);

        recyclerView.setLayoutManager(gridLayoutManager);

        recyclerView.setHasFixedSize(true);
        recyclerView.setItemViewCacheSize(30);
        recyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

        adapter = new HanaChannelAdapter(displayList, this::onChannelClick, this::onChannelLongClick);
        recyclerView.setAdapter(adapter);
        applyLayoutMode();
        LinearLayout.LayoutParams rvParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0, 1.0f);
        recyclerView.setLayoutParams(rvParams);
        root.addView(recyclerView);

        androidx.recyclerview.widget.ItemTouchHelper touchHelper = new androidx.recyclerview.widget.ItemTouchHelper(
            new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                androidx.recyclerview.widget.ItemTouchHelper.UP | androidx.recyclerview.widget.ItemTouchHelper.DOWN |
                    androidx.recyclerview.widget.ItemTouchHelper.LEFT | androidx.recyclerview.widget.ItemTouchHelper.RIGHT, 0) {

                @Override
                public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                    int from = viewHolder.getBindingAdapterPosition();
                    int to = target.getBindingAdapterPosition();

                    if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION || from == to) {
                        return false;
                    }

                    if (from < to) {
                        for (int i = from; i < to; i++) {
                            Collections.swap(displayList, i, i + 1);
                        }
                    } else {
                        for (int i = from; i > to; i--) {
                            Collections.swap(displayList, i, i - 1);
                        }
                    }

                    adapter.notifyItemMoved(from, to);
                    return true;
                }

                @Override
                public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                }

                @Override
                public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                    super.onSelectedChanged(viewHolder, actionState);
                    if (actionState == androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        viewHolder.itemView.animate().scaleX(1.06f).scaleY(1.06f).alpha(0.8f).setDuration(150).start();
                    }
                }

                @Override
                public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    viewHolder.itemView.animate().scaleX(1.0f).scaleY(1.0f).alpha(1.0f).setDuration(150).start();
                    if (selectedPorts.contains("Favorites") && currentSortMode == 0) {
                        saveCustomFavoritesOrder();
                    }
                }

                @Override
                public boolean isLongPressDragEnabled() {
                    return isRearrangeMode && selectedPorts.contains("Favorites") && currentSortMode == 0 && currentSearchQuery.isEmpty();
                }
            });
        touchHelper.attachToRecyclerView(recyclerView);

        FrameLayout adContainer = new FrameLayout(this);
        adContainer.setId(R.id.ad_container);
        adContainer.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        root.addView(adContainer);

        setContentView(root);

//        hideSystemUI();
//        initChips();
//        loadActiveData();
//        setupAds();
//
//        new Thread(() -> {
//            ChannelDataManager.syncChannelsIfNeeded(getApplicationContext(), "5006");
//        }).start();

        hideSystemUI();
        verifyServerAndInitApp();

    }

    public void showButtonRemappingDialog() {
        String[] buttons = {
            "Up", "Down", "Right", "Left", "OK (Long)", //"OK / Enter",Enter
            "Up (Long)", "Down (Long)", "Right (Long)", "Left (Long)"
        };
        String[] prefKeys = {
            "pref_map_up", "pref_map_down", "pref_map_right", "pref_map_left", "pref_map_ok_long" ,//"pref_map_ok",
            "pref_map_up_long", "pref_map_down_long", "pref_map_right_long", "pref_map_left_long"
        };
        String[] defaultActions = {
            "Channel Up", "Channel Down", "Forward 10 Sec", "Backward 10 Sec", "Settings",  //"Do Nothing",
            "Do Nothing", "Do Nothing", "Do Nothing", "Do Nothing",
        };

        String[] availableActions = {
            "Channel Up", "Channel Down",
            "Volume Up", "Volume Down",
            "Forward 10 Sec", "Backward 10 Sec",
            "Settings", "Do Nothing"
        };

        float density = getResources().getDisplayMetrics().density;
        final Dialog dialog = new Dialog(this, R.style.GoldenFocusDialogTheme);
        
        android.widget.LinearLayout mainLayout = new android.widget.LinearLayout(this);
        mainLayout.setOrientation(android.widget.LinearLayout.VERTICAL);
        mainLayout.setPadding((int)(24 * density), (int)(24 * density), (int)(24 * density), (int)(24 * density));
        mainLayout.setMinimumWidth((int)(350 * density));

        GradientDrawable dialogBg = new GradientDrawable();
        dialogBg.setColor(android.graphics.Color.parseColor("#E6121212"));
        dialogBg.setCornerRadius(30f);
        dialogBg.setStroke(3, android.graphics.Color.parseColor("#444444"));
        mainLayout.setBackground(dialogBg);
        
        TextView titleView = new TextView(this);
        titleView.setText("Remap Remote Buttons");
        titleView.setTextColor(android.graphics.Color.WHITE);
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        android.widget.LinearLayout.LayoutParams titleParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
        titleParams.bottomMargin = (int)(16 * density);
        mainLayout.addView(titleView, titleParams);

        android.widget.ScrollView scrollView = new android.widget.ScrollView(this);
        scrollView.setVerticalScrollBarEnabled(false);
        android.widget.LinearLayout.LayoutParams scrollParams = new android.widget.LinearLayout.LayoutParams(-1, 0, 1f);

        android.widget.LinearLayout rowsContainer = new android.widget.LinearLayout(this);
        rowsContainer.setOrientation(android.widget.LinearLayout.VERTICAL);
        scrollView.addView(rowsContainer, new android.widget.FrameLayout.LayoutParams(-1, -2));
        mainLayout.addView(scrollView, scrollParams);
        
        android.widget.LinearLayout shortContainer = new android.widget.LinearLayout(this);
        shortContainer.setOrientation(android.widget.LinearLayout.VERTICAL);

        android.widget.LinearLayout longContainer = new android.widget.LinearLayout(this);
        longContainer.setOrientation(android.widget.LinearLayout.VERTICAL);
        longContainer.setVisibility(View.GONE); //Hidden
        
        for (int i = 0; i < buttons.length; i++) {
            final int index = i;

            android.widget.LinearLayout rowLayout = new android.widget.LinearLayout(this);
            rowLayout.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            rowLayout.setGravity(android.view.Gravity.CENTER_VERTICAL);
            rowLayout.setPadding((int)(16 * density), (int)(16 * density), (int)(16 * density), (int)(16 * density));
            rowLayout.setMinimumHeight((int)(64 * density));

            android.widget.LinearLayout.LayoutParams rowParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = (int)(8 * density);
            rowLayout.setLayoutParams(rowParams);
            rowLayout.setFocusable(true);
            rowLayout.setClickable(true);
            
            StateListDrawable states = new StateListDrawable();
            GradientDrawable focusedState = new GradientDrawable();
            focusedState.setColor(android.graphics.Color.parseColor("#33FFFFFF"));
            focusedState.setCornerRadius(12f * density);
            focusedState.setStroke((int)(2 * density), android.graphics.Color.parseColor("#FFD700"));

            GradientDrawable pressedState = new GradientDrawable();
            pressedState.setColor(android.graphics.Color.parseColor("#22FFFFFF"));
            pressedState.setCornerRadius(12f * density);

            GradientDrawable defaultState = new GradientDrawable();
            defaultState.setColor(android.graphics.Color.TRANSPARENT);
            defaultState.setCornerRadius(12f * density);

            states.addState(new int[]{android.R.attr.state_focused}, focusedState);
            states.addState(new int[]{android.R.attr.state_pressed}, pressedState);
            states.addState(new int[]{}, defaultState);
            rowLayout.setBackground(states);
            
            ImageView iconView = new android.widget.ImageView(this);
            iconView.setImageResource(R.drawable.tx_remote);
            iconView.setColorFilter(android.graphics.Color.parseColor("#AAAAAA"));
            LinearLayout.LayoutParams iconParams = new android.widget.LinearLayout.LayoutParams((int)(24 * density), (int)(24 * density));
            iconParams.rightMargin = (int)(16 * density);
            rowLayout.addView(iconView, iconParams);
            
            TextView nameView = new TextView(this);
            nameView.setText(buttons[i]);
            nameView.setTextColor(android.graphics.Color.WHITE);
            nameView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);
            android.widget.LinearLayout.LayoutParams nameParams = new android.widget.LinearLayout.LayoutParams(0, -2, 1f);
            rowLayout.addView(nameView, nameParams);
            
            TextView actionView = new TextView(this);
            String currentAction = prefs.getString(prefKeys[i], defaultActions[i]);
            actionView.setText(currentAction);
            actionView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
            actionView.setPadding((int)(12 * density), (int)(6 * density), (int)(12 * density), (int)(6 * density));

            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(8f * density);
            
            int actionColor = getActionColor(currentAction);
            actionView.setTextColor(actionColor);
            badgeBg.setColor((actionColor & 0x00FFFFFF) | 0x22000000); 
            actionView.setBackground(badgeBg);

            rowLayout.addView(actionView);
            
            rowLayout.setOnClickListener(v -> {
                new android.app.AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                    .setTitle("Select Action for " + buttons[index])
                    .setItems(availableActions, (subDialog, actionWhich) -> {
                        String selectedAction = availableActions[actionWhich];
                        prefs.edit().putString(prefKeys[index], selectedAction).apply();
                        Toast.makeText(this, buttons[index] + " mapped to " + selectedAction, Toast.LENGTH_SHORT).show();
                        
                        actionView.setText(selectedAction);
                        int newColor = getActionColor(selectedAction);
                        actionView.setTextColor(newColor);
                        badgeBg.setColor((newColor & 0x00FFFFFF) | 0x22000000);
                    })
                    .show();
            });
            
            if (i < 5) {
                shortContainer.addView(rowLayout);
            } else {
                longContainer.addView(rowLayout);
            }
        }
        
        rowsContainer.addView(shortContainer);
        
        TextView toggleLongPressBtn = new TextView(this);
        toggleLongPressBtn.setText("▼ Advanced: Long Press Actions");
        toggleLongPressBtn.setTextColor(android.graphics.Color.parseColor("#CCCCCC"));
        toggleLongPressBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        toggleLongPressBtn.setPadding((int)(16 * density), (int)(16 * density), (int)(16 * density), (int)(16 * density));
        toggleLongPressBtn.setGravity(android.view.Gravity.CENTER);
        toggleLongPressBtn.setFocusable(true);
        toggleLongPressBtn.setClickable(true);
        
        StateListDrawable toggleStates = new StateListDrawable();
        GradientDrawable toggleFocused = new GradientDrawable();
        toggleFocused.setColor(android.graphics.Color.parseColor("#33FFFFFF"));
        toggleFocused.setCornerRadius(8f * density);
        GradientDrawable toggleDefault = new GradientDrawable();
        toggleDefault.setColor(android.graphics.Color.TRANSPARENT);
        toggleStates.addState(new int[]{android.R.attr.state_focused}, toggleFocused);
        toggleStates.addState(new int[]{}, toggleDefault);
        toggleLongPressBtn.setBackground(toggleStates);

        android.widget.LinearLayout.LayoutParams toggleParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
        toggleParams.bottomMargin = (int)(8 * density);

        toggleLongPressBtn.setOnClickListener(v -> {
            boolean isHidden = longContainer.getVisibility() == View.GONE;
            longContainer.setVisibility(isHidden ? View.VISIBLE : View.GONE);
            toggleLongPressBtn.setText(isHidden ? "▲ Hide Long Press Actions" : "▼ Advanced: Long Press Actions");

            if (isHidden) {
                scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
            }
        });

        rowsContainer.addView(toggleLongPressBtn, toggleParams);
        rowsContainer.addView(longContainer);

        android.widget.Button closeButton = new android.widget.Button(this);
        closeButton.setText("Close");
        closeButton.setTextColor(android.graphics.Color.WHITE);
        closeButton.setBackgroundColor(android.graphics.Color.parseColor("#333333"));
        android.widget.LinearLayout.LayoutParams btnParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
        btnParams.topMargin = (int)(16 * density);
        closeButton.setLayoutParams(btnParams);

        StateListDrawable btnStates = new StateListDrawable();
        ColorDrawable btnFocused = new ColorDrawable(android.graphics.Color.parseColor("#555555"));
        ColorDrawable btnDefault = new ColorDrawable(android.graphics.Color.parseColor("#333333"));
        btnStates.addState(new int[]{android.R.attr.state_focused}, btnFocused);
        btnStates.addState(new int[]{}, btnDefault);
        closeButton.setBackground(btnStates);

        closeButton.setOnClickListener(v -> dialog.dismiss());
        mainLayout.addView(closeButton);

        dialog.setContentView(mainLayout);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        }
        dialog.show();
    }

    private int getActionColor(String action) {
        if (action == null) return android.graphics.Color.parseColor("#FFD700");
        if (action.contains("Channel")) return android.graphics.Color.parseColor("#4CAF50");
        if (action.contains("Volume")) return android.graphics.Color.parseColor("#2196F3");
        if (action.contains("Skip")) return android.graphics.Color.parseColor("#FF9800");
        if (action.contains("Settings")) return android.graphics.Color.parseColor("#E91E63");
        if (action.contains("Do Nothing")) return android.graphics.Color.parseColor("#9E9E9E");
        return android.graphics.Color.parseColor("#FFD700");
    }

    private View createSkeletonGrid(float density) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        container.setLayoutParams(params);
        container.setVisibility(View.GONE);


        int savedColumns = prefs.getInt("grid_columns", 0);
        int spanCount;

        if (savedColumns > 0) {
            spanCount = savedColumns;
        } else {
            int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
            int itemWidthPx = (int) (120 * density);
            spanCount = Math.max(2, screenWidthPx / itemWidthPx);
        }

        int cardHeight = (int) (110 * density);
        int margin = (int) (8 * density);

        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));


            for (int c = 0; c < spanCount; c++) {
                CardView card = new CardView(this);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, cardHeight, 1.0f);
                cp.setMargins(margin, margin, margin, margin);
                card.setLayoutParams(cp);
                card.setCardBackgroundColor(Color.parseColor("#1C2436"));
                card.setRadius(12f * density);
                card.setCardElevation(4f * density);

                ObjectAnimator anim = ObjectAnimator.ofFloat(card, "alpha", 0.4f, 1f, 0.4f);
                anim.setDuration(1200);
                anim.setRepeatCount(ObjectAnimator.INFINITE);
                anim.start();

                row.addView(card);
            }
            container.addView(row);
        }
        return container;
    }


    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isRearrangeMode && selectedMovePosition != -1 && event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            int newPos = selectedMovePosition;

            int spanCount = 1;
            if (recyclerView != null && recyclerView.getLayoutManager() instanceof GridLayoutManager) {
                spanCount = ((GridLayoutManager) recyclerView.getLayoutManager()).getSpanCount();
            }

            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                newPos--;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                newPos++;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                newPos -= spanCount;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                newPos += spanCount;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                int droppedPos = selectedMovePosition;
                selectedMovePosition = -1;
                adapter.setMovingPosition(-1);
                saveCustomFavoritesOrder();
                Toast.makeText(this, "New arrangement saved", Toast.LENGTH_SHORT).show();
                if (recyclerView != null) {
                    recyclerView.post(() -> {
                        RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(droppedPos);
                        if (vh != null) vh.itemView.requestFocus();
                    });
                }
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_BACK) {
                int canceledPos = selectedMovePosition;
                selectedMovePosition = -1;
                adapter.setMovingPosition(-1);
                Toast.makeText(this, "Move cancelled", Toast.LENGTH_SHORT).show();
                if (recyclerView != null) {
                    recyclerView.post(() -> {
                        RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(canceledPos);
                        if (vh != null) vh.itemView.requestFocus();
                    });
                }
                return true;
            }

            if (newPos >= 0 && newPos < displayList.size() && newPos != selectedMovePosition) {
                int from = selectedMovePosition;
                int to = newPos;

                if (from < to) {
                    for (int i = from; i < to; i++) {
                        Collections.swap(displayList, i, i + 1);
                    }
                } else {
                    for (int i = from; i > to; i--) {
                        Collections.swap(displayList, i, i - 1);
                    }
                }

                selectedMovePosition = to;
                adapter.updateMovingPositionOnly(to);
                adapter.notifyItemMoved(from, to);

                if (recyclerView != null) {
                    recyclerView.scrollToPosition(to);
                    recyclerView.post(() -> {
                        RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(to);
                        if (vh != null) {
                            vh.itemView.requestFocus();
                        }
                    });
                }
                return true;
            }
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN
            && selectedPorts.contains("Favorites")
            && !isRearrangeMode
            && (searchBox == null || !searchBox.hasFocus())) {
            int digit = getDigitFromKeyCode(event.getKeyCode());
            if (digit != -1) {
                handleRemoteDigitInput(digit);
                return true;
            }
            if (numInputBuffer.length() > 0 && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                numInputHandler.removeCallbacks(numInputRunnable);
                tuneToBufferedFavorite();
                return true;
            }
        }
        if (isEpgGuideMode
            && event.getAction() == KeyEvent.ACTION_DOWN
            && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN
            && epgAdapter != null
            && recyclerView != null) {
            View focused = getCurrentFocus();
            if (isDescendantOf(focused, groupChipGroup)) {
                float density = getResources().getDisplayMetrics().density;
                if (epgAdapter.focusFirstRowLiveCard(recyclerView, density)) {
                    return true;
                }
            }
        }

        if (isEpgGuideMode
            && event.getAction() == KeyEvent.ACTION_DOWN
            && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT
            && event.getRepeatCount() == 4
            && epgAdapter != null
            && !epgAdapter.isPastScrollUnlocked()
            && isDescendantOf(getCurrentFocus(), recyclerView)) {
            epgAdapter.unlockPastScroll();
            Toast.makeText(this, "Past EPG unlocked", Toast.LENGTH_SHORT).show();
            return true;
        }

        return super.dispatchKeyEvent(event);
    }

    private int getDigitFromKeyCode(int keyCode) {
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return keyCode - KeyEvent.KEYCODE_0;
        }
        if (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_9) {
            return keyCode - KeyEvent.KEYCODE_NUMPAD_0;
        }
        return -1;
    }

    private void handleRemoteDigitInput(int digit) {
        if (numInputBuffer.length() >= 4) return;
        numInputBuffer.append(digit);

        showNumberInputOverlay();

        if (numInputRunnable != null) numInputHandler.removeCallbacks(numInputRunnable);
        numInputRunnable = this::tuneToBufferedFavorite;
        numInputHandler.postDelayed(numInputRunnable, NUM_TUNE_DELAY_MS);
    }

    private void showNumberInputOverlay() {
        if (numInputOverlay == null) {
            float density = getResources().getDisplayMetrics().density;
            numInputOverlay = new TextView(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#E60E1628"));
            bg.setCornerRadius(12f * density);
            bg.setStroke((int) (1.5f * density), Color.parseColor("#FFD700"));
            numInputOverlay.setBackground(bg);
            numInputOverlay.setTextColor(Color.parseColor("#FFD700"));
            numInputOverlay.setTextSize(18);
            numInputOverlay.setTypeface(null, Typeface.BOLD);
            numInputOverlay.setGravity(Gravity.CENTER);
            numInputOverlay.setPadding((int) (14 * density), (int) (8 * density), (int) (14 * density), (int) (8 * density));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.topMargin = (int) (20 * density);
            lp.rightMargin = (int) (20 * density);

            ViewGroup content = findViewById(android.R.id.content);
            if (content != null) content.addView(numInputOverlay, lp);
        }

        int idx = resolveFavoriteIndex(numInputBuffer.toString());
        String preview = (idx >= 0 && idx < displayList.size())
            ? "\n" + displayList.get(idx).name
            : "\n---";
        numInputOverlay.setText(numInputBuffer.toString() + preview);
        numInputOverlay.setVisibility(View.VISIBLE);
    }

    private int resolveFavoriteIndex(String typed) {
        try {
            int enteredNum = Integer.parseInt(typed);
            int startNum = Integer.parseInt(prefs.getString("fav_start_number", "001").trim());
            int index = enteredNum - startNum;
            return (index >= 0 && index < displayList.size()) ? index : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void tuneToBufferedFavorite() {
        String typed = numInputBuffer.toString();
        numInputBuffer.setLength(0);
        if (numInputOverlay != null) numInputOverlay.setVisibility(View.GONE);

        int index = resolveFavoriteIndex(typed);
        if (index != -1) {
            onChannelClick(displayList.get(index));
        } else {
            Toast.makeText(this, "Channel " + typed + " not found in Favorites", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveCustomFavoritesOrder() {
        List<String> orderedUrls = new ArrayList<>();
        for (ChannelModel cm : displayList) {
            if (cm.url != null && !orderedUrls.contains(cm.url)) {
                orderedUrls.add(cm.url);
            }
        }
        prefs.edit().putString("fav_order", android.text.TextUtils.join(",", orderedUrls)).apply();
        if (selectedPorts.contains("Favorites")) {
            currentPortChannels = new ArrayList<>(displayList);
            if (prefs.getBoolean("fav_show_numbers", false)) {
                adapter.notifyItemRangeChanged(0, displayList.size());
            }
        }
    }

    private void showGridDialog() {
        String[] options = {"Auto", "2 Columns", "3 Columns", "4 Columns", "5 Columns", "6 Columns", "7 Columns"};

        int savedColumns = prefs.getInt("grid_columns", 0);
        int selectedIndex = 0;

        if (savedColumns >= 2 && savedColumns <= 7) {
            selectedIndex = savedColumns - 1;
        }


        androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(
            this,
            R.style.GoldenFocusDialogTheme
        );

        builder.setTitle("Set Grid Columns");


        builder.setSingleChoiceItems(options, selectedIndex, (dialog, which) -> {
            int newColumns = (which == 0) ? 0 : (which + 1);
            prefs.edit().putInt("grid_columns", newColumns).apply();

            if (recyclerView != null && recyclerView.getLayoutManager() instanceof GridLayoutManager) {
                GridLayoutManager glm = (GridLayoutManager) recyclerView.getLayoutManager();
                int spanCount = newColumns;

                if (newColumns == 0) {
                    int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
                    int itemWidthPx = (int) (120 * getResources().getDisplayMetrics().density);
                    spanCount = Math.max(2, screenWidthPx / itemWidthPx);
                }

                glm.setSpanCount(spanCount);
                adapter.notifyItemRangeChanged(0, adapter.getItemCount());
            }

            dialog.dismiss();
            Toast.makeText(this, "Grid layout updated", Toast.LENGTH_SHORT).show();
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());

        androidx.appcompat.app.AlertDialog dialog = builder.create();
        dialog.show();

        android.widget.Button negButton = dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);
        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(android.graphics.Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private void showSelectPluginEpgDialog() {
        List<Plugin> plugins = PluginStorage.load(this);
        if (plugins == null || plugins.isEmpty()) {
            Toast.makeText(this, "No active plugins found", Toast.LENGTH_SHORT).show();
            return;
        }

        List<Plugin> activePlugins = new ArrayList<>();
        List<String> pluginTitles = new ArrayList<>();
        for (Plugin p : plugins) {
            if (p == null) continue;
            if (p.tool == null || !p.tool) {
                activePlugins.add(p);
                pluginTitles.add((p.title != null ? p.title : "Plugin") + " (Port " + p.port + ")");
            }
        }

        if (activePlugins.isEmpty()) {
            Toast.makeText(this, "No active plugins found", Toast.LENGTH_SHORT).show();
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Select Plugin for EPG Setup");
        builder.setItems(pluginTitles.toArray(new String[0]), (dialog, which) -> {
            Plugin selected = activePlugins.get(which);
            com.termux.sky.plugins_utils.PluginEpgDialog.show(this, selected, () -> {
                if (isEpgGuideMode && epgAdapter != null) {
                    epgAdapter.notifyDataSetChanged();
                }
            });
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void showEpgSettingsDialog() {
        float density = getResources().getDisplayMetrics().density;

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("EPG Settings");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * density);
        layout.setPadding(padding, padding, padding, padding);

        // 1. CheckBox for EPG Guide Layout
        android.widget.CheckBox checkEpgGuide = new android.widget.CheckBox(this);
        checkEpgGuide.setText("Enable EPG Guide Layout");
        checkEpgGuide.setTextColor(Color.WHITE);
        checkEpgGuide.setTextSize(16);
        checkEpgGuide.setChecked(isEpgGuideMode);
        checkEpgGuide.setFocusable(true);
        layout.addView(checkEpgGuide);

        TextView descText = new TextView(this);
        descText.setText("Show full timeline TV program guide when viewing channel lists.");
        descText.setTextColor(Color.LTGRAY);
        descText.setTextSize(12);
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descParams.topMargin = (int) (4 * density);
        descParams.bottomMargin = (int) (20 * density);
        layout.addView(descText, descParams);

        // 2. Manage Plugin EPG URLs Button
        Button btnManageEpg = new Button(this);
        btnManageEpg.setText("Manage Plugin EPG URLs");
        btnManageEpg.setTextColor(Color.WHITE);
        btnManageEpg.setTextSize(14);
        btnManageEpg.setBackgroundResource(R.drawable.golden_focus_selector);
        btnManageEpg.setFocusable(true);
        int btnPad = (int) (12 * density);
        btnManageEpg.setPadding(btnPad, btnPad, btnPad, btnPad);

        LinearLayout.LayoutParams btnManageParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnManageParams.bottomMargin = (int) (12 * density);
        layout.addView(btnManageEpg, btnManageParams);

        // 3. EPG Update Interval Button
        final int[] selectedIntervalHours = new int[]{EpgManager.getRefreshIntervalHours(this)};
        final int[] intervalOptionsHours = EpgManager.REFRESH_INTERVAL_OPTIONS_HOURS;
        final String[] intervalOptionsText = new String[]{"2 Hours", "4 Hours", "6 Hours", "12 Hours", "18 Hours", "24 Hours"};

        Button btnInterval = new Button(this);
        btnInterval.setTextColor(Color.WHITE);
        btnInterval.setTextSize(14);
        btnInterval.setBackgroundResource(R.drawable.golden_focus_selector);
        btnInterval.setFocusable(true);
        btnInterval.setPadding(btnPad, btnPad, btnPad, btnPad);

        Runnable updateIntervalText = () -> {
            btnInterval.setText("EPG Refresh Interval: " + selectedIntervalHours[0] + " Hours");
        };
        updateIntervalText.run();

        btnInterval.setOnClickListener(v -> {
            int currentIdx = 1;
            for (int i = 0; i < intervalOptionsHours.length; i++) {
                if (intervalOptionsHours[i] == selectedIntervalHours[0]) {
                    currentIdx = i;
                    break;
                }
            }

            AlertDialog.Builder choiceBuilder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
            choiceBuilder.setTitle("Select EPG Update Interval");
            choiceBuilder.setSingleChoiceItems(intervalOptionsText, currentIdx, (dChoice, which) -> {
                selectedIntervalHours[0] = intervalOptionsHours[which];
                updateIntervalText.run();
                dChoice.dismiss();
            });
            choiceBuilder.setNegativeButton("Cancel", null);
            choiceBuilder.show();
        });

        LinearLayout.LayoutParams btnIntervalParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnIntervalParams.bottomMargin = (int) (12 * density);
        layout.addView(btnInterval, btnIntervalParams);

        // 4. Refresh EPG Data Button
        Button btnRefresh = new Button(this);
        btnRefresh.setText("Refresh EPG Data");
        btnRefresh.setTextColor(Color.WHITE);
        btnRefresh.setTextSize(14);
        btnRefresh.setBackgroundResource(R.drawable.golden_focus_selector);
        btnRefresh.setFocusable(true);
        btnRefresh.setPadding(btnPad, btnPad, btnPad, btnPad);

        LinearLayout.LayoutParams btnRefreshParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRefreshParams.bottomMargin = (int) (12 * density);
        layout.addView(btnRefresh, btnRefreshParams);

        // 5. Clear EPG Data Button
        Button btnClear = new Button(this);
        btnClear.setText("Clear EPG Data");
        btnClear.setTextColor(Color.WHITE);
        btnClear.setTextSize(14);
        btnClear.setBackgroundResource(R.drawable.golden_focus_selector);
        btnClear.setFocusable(true);
        btnClear.setPadding(btnPad, btnPad, btnPad, btnPad);

        LinearLayout.LayoutParams btnClearParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        layout.addView(btnClear, btnClearParams);

        builder.setView(layout);

        builder.setPositiveButton("Save", (dialog, which) -> {
            EpgManager.setRefreshIntervalHours(this, selectedIntervalHours[0]);
            boolean newMode = checkEpgGuide.isChecked();
            if (newMode != isEpgGuideMode) {
                isEpgGuideMode = newMode;
                prefs.edit().putBoolean("epg_guide_layout", isEpgGuideMode).apply();
                applyLayoutMode();
                if (isEpgGuideMode) {
                    EpgManager.syncEpgIfNeeded(this, false, () -> runOnUiThread(() -> {
                        if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
                    }));
                }
                Toast.makeText(this, isEpgGuideMode ? "EPG Guide Layout ON" : "Grid Layout ON", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());

        AlertDialog dialog = builder.create();

        btnManageEpg.setOnClickListener(v -> {
            dialog.dismiss();
            showSelectPluginEpgDialog();
        });

        btnRefresh.setOnClickListener(v -> {
            Toast.makeText(this, "Refreshing EPG data in background...", Toast.LENGTH_SHORT).show();
            EpgManager.syncEpgIfNeeded(this, true, () -> runOnUiThread(() -> {
                if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
                Toast.makeText(this, "EPG Refresh Complete", Toast.LENGTH_SHORT).show();
            }));
            dialog.dismiss();
        });

        btnClear.setOnClickListener(v -> {
            EpgManager.clearCache(this);
            if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
            Toast.makeText(this, "EPG Cache Cleared", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });

        dialog.show();

        Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(Color.WHITE);
            posButton.setFocusable(true);
        }

        Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private void showPopupMenu(View view) {
        Context wrapper = new ContextThemeWrapper(this, R.style.PopupMenuDarkTheme);
        PopupMenu popup = new PopupMenu(wrapper, view);
        popup.getMenuInflater().inflate(R.menu.hana_menu, popup.getMenu());

        final int GRID_SETTINGS_ID = 1002;
        MenuItem gridItem = popup.getMenu().add(0, GRID_SETTINGS_ID, 0, "Grid Settings");

        final int EPG_GUIDE_ID = 1007;
        popup.getMenu().add(0, EPG_GUIDE_ID, 0, "EPG Settings");

        final int REFETCH_ALL_ID = 1003;
        popup.getMenu().add(0, REFETCH_ALL_ID, 0, "Refetch All Playlists");

        final int CLEAR_FAV_ID = 1004;
        MenuItem clearFavItem = popup.getMenu().add(0, CLEAR_FAV_ID, 0, "Clear All Favorites");
        clearFavItem.setVisible(selectedPorts.contains("Favorites"));

        MenuItem autoPlayItem = popup.getMenu().findItem(R.id.menu_auto_play);
        boolean isAutoPlayEnabled = prefs.getBoolean("auto_launch_channel", false);
        if (autoPlayItem != null) autoPlayItem.setChecked(isAutoPlayEnabled);

        MenuItem pipItem = popup.getMenu().findItem(R.id.menu_pip_toggle);
        if (pipItem != null) {
            if (!isPipSupported()) {
                pipItem.setVisible(false);
            } else {
                pipItem.setVisible(true);
                pipItem.setChecked(prefs.getBoolean("enable_pip", true));
            }
        }

        MenuItem exportFavItem = popup.getMenu().findItem(R.id.menu_export_fav);
        if (exportFavItem != null) {
            exportFavItem.setVisible(selectedPorts.contains("Favorites"));
        }

        final int REARRANGE_ID = 1001;
        MenuItem rearrangeItem = popup.getMenu().add(0, REARRANGE_ID, 0, "Edit: Rearrange Favorites");
        rearrangeItem.setCheckable(true);
        rearrangeItem.setChecked(isRearrangeMode);
        rearrangeItem.setVisible(selectedPorts.contains("Favorites") && currentSortMode == 0);

        final int FAV_NUMBERS_ID = 1006;
        MenuItem favNumbersItem = popup.getMenu().add(0, FAV_NUMBERS_ID, 0, "Show Channel Numbers");
        favNumbersItem.setVisible(selectedPorts.contains("Favorites"));

        final int SETTINGS_INTENT_ID = 1005;
        popup.getMenu().add(0, SETTINGS_INTENT_ID, 0, "Settings");

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();

            if (id == FAV_NUMBERS_ID) {
                showFavNumbersDialog();
                return true;
            }

            if (id == SETTINGS_INTENT_ID) {
                Intent intent = new Intent(HanaPlayerActivity.this, TxSettingsActivity.class);
                startActivity(intent);
                return true;
            }

            if (id == CLEAR_FAV_ID) {
                clearAllFavorites();
                return true;
            }

            if (id == REFETCH_ALL_ID) {
                refetchAllPluginsWithFavorites();
                return true;
            }

            if (id == GRID_SETTINGS_ID) {
                showGridDialog();
                return true;
            }

            if (id == EPG_GUIDE_ID) {
                showEpgSettingsDialog();
                return true;
            }

            if (id == REARRANGE_ID) {
                isRearrangeMode = !isRearrangeMode;
                rearrangeBanner.setVisibility(isRearrangeMode ? View.VISIBLE : View.GONE);

                if (!isRearrangeMode) {
                    selectedMovePosition = -1;
                    adapter.setMovingPosition(-1);
                }

                String msg = isRearrangeMode ? "Rearrange Mode ON" : "Rearrange Mode OFF";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                return true;
            }

            if (id == R.id.menu_auto_play) {
                boolean newState = !item.isChecked();
                item.setChecked(newState);
                prefs.edit().putBoolean("auto_launch_channel", newState).apply();
                Toast.makeText(this, "Auto-Play: " + (newState ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                return true;

            } else if (id == R.id.menu_pip_toggle) {
                boolean newState = !item.isChecked();
                item.setChecked(newState);
                prefs.edit().putBoolean("enable_pip", newState).apply();
                Toast.makeText(this, "Picture-in-Picture: " + (newState ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                return true;

            } else if (id == R.id.menu_export_fav) {
                exportFavoritesToM3U();
                return true;

            } else if (id == R.id.menu_sort_default) {
                setSortMode(0);
                return true;
            } else if (id == R.id.menu_sort_name) {
                setSortMode(1);
                return true;
            } else if (id == R.id.menu_sort_number) {
                setSortMode(2);
                return true;
            } else if (id == R.id.menu_demo) {
                Toast.makeText(this, "Demo Menu...", Toast.LENGTH_SHORT).show();
                return true;
            }

            return false;
        });

        popup.show();
    }

    private void applyLayoutMode() {
        float density = getResources().getDisplayMetrics().density;
        if (isEpgGuideMode) {
            recyclerView.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this) {
                @Override
                protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] extraLayoutSpace) {
                    int extraPx = (int) (300 * density);
                    extraLayoutSpace[0] = extraPx;
                    extraLayoutSpace[1] = extraPx;
                }

                @Override
                public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                    if (direction == View.FOCUS_DOWN) {
                        View row = findContainingItemView(focused);
                        if (row != null) {
                            int pos = getPosition(row);
                            if (pos >= getItemCount() - 1 || findViewByPosition(pos + 1) == null) {
                                return focused;
                            }
                        }
                    }
                    return super.onInterceptFocusSearch(focused, direction);
                }
            });
            recyclerView.setAdapter(epgAdapter);
            if (epgHeaderBar != null) epgHeaderBar.setVisibility(View.VISIBLE);
            epgAdapter.refreshTimelineBounds();
            epgAdapter.updateList(displayList);
            recyclerView.post(() -> epgAdapter.scrollToNow(density));
        } else {
            int savedColumns = prefs.getInt("grid_columns", 0);
            int spanCount;
            if (savedColumns > 0) {
                spanCount = savedColumns;
            } else {
                int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
                int itemWidthPx = (int) (120 * density);
                spanCount = Math.max(2, screenWidthPx / itemWidthPx);
            }
            recyclerView.setLayoutManager(new GridLayoutManager(this, spanCount) {
                @Override
                protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] extraLayoutSpace) {
                    int extraPx = (int) (350 * density);
                    extraLayoutSpace[0] = extraPx;
                    extraLayoutSpace[1] = extraPx;
                }

                @Override
                public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                    if (direction == View.FOCUS_DOWN) {
                        View item = findContainingItemView(focused);
                        if (item != null) {
                            int pos = getPosition(item);
                            int count = getItemCount();
                            int span = getSpanCount();
                            int currentRow = pos / span;
                            int lastRow = (count - 1) / span;
                            int targetPos = Math.min(pos + span, count - 1);


                            if (currentRow >= lastRow || findViewByPosition(targetPos) == null) {
                                return focused;
                            }
                        }
                    }
                    return super.onInterceptFocusSearch(focused, direction);
                }
            });
            recyclerView.setAdapter(adapter);
            if (epgHeaderBar != null) epgHeaderBar.setVisibility(View.GONE);
            adapter.updateList(displayList);
        }
    }

    private LinearLayout createEpgTimeHeader(float density) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setFocusable(false);
        bar.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        bar.setBackgroundColor(Color.parseColor("#0B1120"));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (int) (34 * density)
        ));

        TextView leftLabel = new TextView(this);
        leftLabel.setText("Guide");
        leftLabel.setTextColor(Color.parseColor("#9BA6BC"));
        leftLabel.setTextSize(13);
        leftLabel.setTypeface(null, Typeface.BOLD);
        leftLabel.setGravity(Gravity.CENTER);
        leftLabel.setLayoutParams(new LinearLayout.LayoutParams(
            (int) (EpgGuideAdapter.LEFT_COLUMN_DP * density),
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        bar.addView(leftLabel);

        EpgGuideAdapter.SyncedHorizontalScrollView headerScroll =
            new EpgGuideAdapter.SyncedHorizontalScrollView(this);
        headerScroll.setFocusable(false);
        headerScroll.setFocusableInTouchMode(false);
        headerScroll.setHorizontalScrollBarEnabled(false);
        headerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        headerScroll.setLayoutParams(new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
        ));

        long startMs = epgAdapter.getTimelineStartMs();
        long endMs = epgAdapter.getTimelineEndMs();
        int totalWidthPx = (int) (((endMs - startMs) / 60000L) * EpgGuideAdapter.DP_PER_MINUTE * density);

        FrameLayout rulerFrame = new FrameLayout(this);
        rulerFrame.setLayoutParams(new FrameLayout.LayoutParams(
            totalWidthPx, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault());
        long slotMs = 30L * 60 * 1000;
        for (long t = startMs; t < endMs; t += slotMs) {
            int leftPx = (int) (((t - startMs) / 60000L) * EpgGuideAdapter.DP_PER_MINUTE * density);
            TextView tick = new TextView(this);
            tick.setText(sdf.format(new java.util.Date(t)));
            tick.setTextColor(Color.parseColor("#9BA6BC"));
            tick.setTextSize(12);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.leftMargin = leftPx + (int) (4 * density);
            lp.gravity = Gravity.CENTER_VERTICAL;
            rulerFrame.addView(tick, lp);
        }


        epgNowBadge = new TextView(this);
        TextView nowBadge = epgNowBadge;
        nowBadge.setText(sdf.format(new java.util.Date()));
        nowBadge.setTextColor(Color.BLACK);
        nowBadge.setTextSize(12);
        nowBadge.setTypeface(null, Typeface.BOLD);
        nowBadge.setPadding((int) (8 * density), (int) (2 * density), (int) (8 * density), (int) (2 * density));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#FFB74D"));
        badgeBg.setCornerRadius(6f * density);
        nowBadge.setBackground(badgeBg);

        FrameLayout.LayoutParams nowLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        nowLp.leftMargin = Math.max(0, epgAdapter.getNowOffsetPx(density) - (int) (28 * density));
        nowLp.gravity = Gravity.CENTER_VERTICAL;
        rulerFrame.addView(nowBadge, nowLp);

        headerScroll.addView(rulerFrame);
        epgAdapter.attachHeaderScroller(headerScroll);
        bar.addView(headerScroll);
        return bar;
    }

    private void showFavNumbersDialog() {
        float density = getResources().getDisplayMetrics().density;
        boolean currentShow = prefs.getBoolean("fav_show_numbers", false);
        String currentStart = prefs.getString("fav_start_number", "001");
        int totalFavs = displayList.size();

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Favorite Channel Numbers");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * density);
        layout.setPadding(padding, padding, padding, padding);

        android.widget.CheckBox checkShow = new android.widget.CheckBox(this);
        checkShow.setText("Show Channel Numbers");
        checkShow.setTextColor(Color.WHITE);
        checkShow.setChecked(currentShow);
        layout.addView(checkShow);

        TextView labelStart = new TextView(this);
        labelStart.setText("Start numbering from (e.g., 01, 001, 0001, 99):");
        labelStart.setTextColor(Color.LTGRAY);
        labelStart.setTextSize(13);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = (int) (16 * density);
        layout.addView(labelStart, labelParams);

        EditText inputStart = new EditText(this);
        inputStart.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        inputStart.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        inputStart.setText(currentStart);
        inputStart.setTextColor(Color.WHITE);
        inputStart.setHint("001");
        inputStart.setHintTextColor(Color.GRAY);
        inputStart.setSingleLine(true);
        inputStart.setEnabled(currentShow);
        inputStart.setAlpha(currentShow ? 1.0f : 0.5f);

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#1E2738"));
        inputBg.setCornerRadius(8f * density);
        inputBg.setStroke((int) (1 * density), Color.parseColor("#444444"));
        inputStart.setBackground(inputBg);
        int inPad = (int) (12 * density);
        inputStart.setPadding(inPad, inPad, inPad, inPad);

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = (int) (8 * density);
        layout.addView(inputStart, inputParams);

        TextView rangePreview = new TextView(this);
        rangePreview.setTextColor(Color.parseColor("#FFD700"));
        rangePreview.setTextSize(13);
        rangePreview.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams rangeParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rangeParams.topMargin = (int) (10 * density);
        layout.addView(rangePreview, rangeParams);

        Runnable updateRangePreview = () -> {
            String raw = inputStart.getText().toString().trim();
            if (raw.isEmpty()) raw = "001";
            if (totalFavs == 0) {
                rangePreview.setText("No favorite channels found");
                return;
            }
            try {
                int padLen = raw.length();
                int startVal = Integer.parseInt(raw);
                int endVal = startVal + totalFavs - 1;
                String startFmt = String.format(java.util.Locale.US, "%0" + padLen + "d", startVal);
                String endFmt = String.format(java.util.Locale.US, "%0" + padLen + "d", endVal);
                rangePreview.setText("Range: " + startFmt + " to " + endFmt + " (" + totalFavs + " channels)");
            } catch (NumberFormatException e) {
                rangePreview.setText("Invalid number");
            }
        };

        updateRangePreview.run();

        checkShow.setOnCheckedChangeListener((buttonView, isChecked) -> {
            inputStart.setEnabled(isChecked);
            inputStart.setAlpha(isChecked ? 1.0f : 0.5f);
        });

        inputStart.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateRangePreview.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        builder.setView(layout);

        builder.setPositiveButton("Save", (dialog, which) -> {
            boolean show = checkShow.isChecked();
            String startVal = inputStart.getText().toString().trim();
            if (startVal.isEmpty()) startVal = "001";

            prefs.edit()
                .putBoolean("fav_show_numbers", show)
                .putString("fav_start_number", startVal)
                .apply();

            adapter.setFavNumberConfig(selectedPorts.contains("Favorites"), show, startVal);
            Toast.makeText(this, show ? "Channel numbers enabled" : "Channel numbers disabled", Toast.LENGTH_SHORT).show();
        });

        builder.setNegativeButton("Cancel", null);

        AlertDialog dialog = builder.create();
        dialog.show();

        Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(Color.WHITE);
            posButton.setFocusable(true);
        }
        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private void clearAllFavorites() {
        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Clear Favorites")
            .setMessage("Are you sure you want to remove all channels from your favorites?")
            .setPositiveButton("Yes, Clear All", (d, which) -> {

                Toast.makeText(this, "Clearing favorites...", Toast.LENGTH_SHORT).show();

                new Thread(() -> {
                    List<Plugin> plugins = PluginStorage.load(this);

                    for (Plugin p : plugins) {
                        if (p.tool != null && p.tool) continue;

                        String portStr = String.valueOf(p.port);

                        if (M3UParser.existsInPrefs(this, portStr)) {
                            List<ChannelModel> channels = M3UParser.getFromPrefs(this, portStr);
                            boolean updated = false;

                            for (ChannelModel ch : channels) {
                                if (ch.isFavorite) {
                                    ch.isFavorite = false;
                                    updated = true;
                                }
                            }

                            if (updated) {
                                M3UParser.saveToPrefs(this, portStr, channels);
                            }
                        }
                    }

                    prefs.edit().remove("fav_order").apply();
                    allChannelsCache = null;
                    staticChannelsCache = null;

                    runOnUiThread(() -> {
                        loadActiveData();
                        Toast.makeText(this, "All favorites cleared.", Toast.LENGTH_SHORT).show();
                    });
                }).start();

            })
            .setNegativeButton("Cancel", null)
            .create();

        dialog.show();

        android.widget.Button posButton = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        android.widget.Button negButton = dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);

        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(android.graphics.Color.parseColor("#FF5252"));
            posButton.setFocusable(true);
        }

        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(android.graphics.Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private void refetchAllPluginsWithFavorites() {
        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Refetch All Playlists")
            .setMessage("Are you sure you want to re-download all playlists? This might take a moment.")
            .setPositiveButton("Yes, Refetch", (d, which) -> {

                Toast.makeText(this, "Refetching all playlists...", Toast.LENGTH_SHORT).show();

                loadingView.setVisibility(View.VISIBLE);
                recyclerView.setVisibility(View.GONE);

                allChannelsCache = null;
                staticChannelsCache = null;

                new Thread(() -> {
                    List<Plugin> plugins = PluginStorage.load(this);

                    for (Plugin p : plugins) {
                        if (p == null) continue;
                        if (p.tool != null && p.tool) continue;

                        String portStr = String.valueOf(p.port);
                        String content = p.playlist;

                        if (content != null && content.startsWith("http")) {
                            content = downloadUrl(content);
                        }

                        if (content != null && !content.trim().isEmpty()) {
                            List<ChannelModel> newChannels = M3UParser.parse(content);

                            if (M3UParser.existsInPrefs(this, portStr)) {
                                List<ChannelModel> existingChannels = M3UParser.getFromPrefs(this, portStr);

                                java.util.Set<String> favoriteUrls = new java.util.HashSet<>();
                                for (ChannelModel oldCh : existingChannels) {
                                    if (oldCh.isFavorite && oldCh.url != null) {
                                        favoriteUrls.add(oldCh.url);
                                    }
                                }

                                for (ChannelModel newCh : newChannels) {
                                    if (newCh.url != null && favoriteUrls.contains(newCh.url)) {
                                        newCh.isFavorite = true;
                                    }
                                }
                            }

                            M3UParser.saveToPrefs(this, portStr, newChannels);
                            M3UParser.saveEpgUrls(this, portStr, M3UParser.extractEpgUrls(content));
                        }
                    }

                    runOnUiThread(() -> {
                        loadActiveData();
                        Toast.makeText(this, "All playlists updated successfully!", Toast.LENGTH_SHORT).show();
                    });
                }).start();

            })
            .setNegativeButton("Cancel", null)
            .create();

        dialog.show();

        android.widget.Button posButton = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        android.widget.Button negButton = dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);

        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(android.graphics.Color.WHITE);
            posButton.setFocusable(true);
        }

        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(android.graphics.Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private void exportFavoritesToM3U() {
        List<Plugin> plugins = PluginStorage.load(this);
        List<ChannelModel> allFavs = new ArrayList<>();

        for (Plugin p : plugins) {
            if (p.tool != null && p.tool) continue;
            String portStr = String.valueOf(p.port);

            if (M3UParser.existsInPrefs(this, portStr)) {
                List<ChannelModel> channels = M3UParser.getFromPrefs(this, portStr);
                for (ChannelModel cm : channels) {
                    if (cm.isFavorite) {
                        allFavs.add(cm);
                    }
                }
            }
        }

        if (allFavs.isEmpty()) {
            Toast.makeText(this, "No favorites to export!", Toast.LENGTH_SHORT).show();
            return;
        }

        applySort(allFavs);

        StringBuilder m3u = getStringBuilder(allFavs);

        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault());
        String currentDateAndTime = sdf.format(new java.util.Date());
        String fileName = "CTx_Favourites_" + currentDateAndTime + ".m3u";

        try {
            java.io.OutputStream fos;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.content.ContentResolver resolver = getContentResolver();
                android.content.ContentValues contentValues = new android.content.ContentValues();
                contentValues.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                contentValues.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "audio/x-mpegurl");
                contentValues.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);

                android.net.Uri fileUri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues);
                if (fileUri == null) throw new java.io.IOException("Failed to create new MediaStore record.");
                fos = resolver.openOutputStream(fileUri);
            } else {
                java.io.File downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
                if (!downloadsDir.exists()) downloadsDir.mkdirs();
                java.io.File file = new java.io.File(downloadsDir, fileName);
                fos = new java.io.FileOutputStream(file);
            }

            if (fos != null) {
                fos.write(m3u.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                fos.close();
                Toast.makeText(this, "Saved: Downloads/" + fileName, Toast.LENGTH_LONG).show();
            }

        } catch (Exception e) {
            Log.e("HANA_PLAYER", "Failed to save direct M3U", e);
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @NonNull
    private static StringBuilder getStringBuilder(List<ChannelModel> allFavs) {
        StringBuilder m3u = new StringBuilder();
        m3u.append("#EXTM3U\n");

        for (ChannelModel cm : allFavs) {
            m3u.append("#EXTINF:-1");
            if (cm.id != null && !cm.id.trim().isEmpty()) m3u.append(" tvg-id=\"").append(cm.id).append("\"");
            if (cm.logo != null && !cm.logo.trim().isEmpty()) m3u.append(" tvg-logo=\"").append(cm.logo).append("\"");
            if (cm.group != null && !cm.group.trim().isEmpty()) m3u.append(" group-title=\"").append(cm.group).append("\"");
            m3u.append(",").append(cm.name != null ? cm.name : "Unknown Channel").append("\n");

            if (cm.licenseType != null && !cm.licenseType.trim().isEmpty()) {
                m3u.append("#KODIPROP:inputstream.adaptive.license_type=").append(cm.licenseType).append("\n");
            }
            if (cm.licenseKey != null && !cm.licenseKey.trim().isEmpty()) {
                m3u.append("#KODIPROP:inputstream.adaptive.license_key=").append(cm.licenseKey).append("\n");
            }
            if (cm.userAgent != null && !cm.userAgent.trim().isEmpty()) {
                m3u.append("#EXTVLCOPT:http-user-agent=").append(cm.userAgent).append("\n");
            }

            m3u.append(cm.url).append("\n");
            m3u.append("\n");
        }
        return m3u;
    }

    private void setSortMode(int mode) {
        currentSortMode = mode;
        prefs.edit().putInt("sort_mode", mode).apply();

        applyGroupFilter();

        String[] modeNames = {"Default", "Name", "Number"};
        Toast.makeText(this, "Sorted by: " + modeNames[mode], Toast.LENGTH_SHORT).show();
    }

    private void applySort(List<ChannelModel> list) {
        if (currentSortMode == 0 && selectedPorts.contains("Favorites")) {

            String orderStr = prefs.getString("fav_order", "");
            if (!orderStr.isEmpty()) {
                List<String> order = Arrays.asList(orderStr.split(","));
                Collections.sort(list, (c1, c2) -> {
                    int idx1 = order.indexOf(c1.url);
                    int idx2 = order.indexOf(c2.url);
                    if (idx1 == -1) idx1 = Integer.MAX_VALUE;
                    if (idx2 == -1) idx2 = Integer.MAX_VALUE;
                    return Integer.compare(idx1, idx2);
                });
            }
        } else if (currentSortMode == 1) {

            Collections.sort(list, (c1, c2) -> {
                String n1 = c1.name != null ? c1.name : "";
                String n2 = c2.name != null ? c2.name : "";
                return n1.compareToIgnoreCase(n2);
            });
        } else if (currentSortMode == 2) {

            Collections.sort(list, (c1, c2) -> {
                int num1 = extractChannelNumber(c1);
                int num2 = extractChannelNumber(c2);
                return Integer.compare(num1, num2);
            });
        }
    }

    private int extractChannelNumber(ChannelModel cm) {
        if (cm.id != null) {
            String idString = cm.id.trim();
            StringBuilder numStr = new StringBuilder();

            for (char c : idString.toCharArray()) {
                if (Character.isDigit(c)) {
                    numStr.append(c);
                } else if (numStr.length() > 0) {
                    break;
                }
            }

            if (numStr.length() > 0) {
                try {
                    return Integer.parseInt(numStr.toString());
                } catch (NumberFormatException ignored) {}
            }
        }

        return Integer.MAX_VALUE;
    }

    private void hideSystemUI() {
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), root);
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    private void initChips() {
        if (chipGroup == null) return;
        chipGroup.removeAllViews();

        SharedPreferences uiPrefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE);
        selectedPorts = new HashSet<>(Objects.requireNonNull(uiPrefs.getStringSet(SELECTED_CHIPS_KEY, new HashSet<>(Collections.singletonList("All")))));
        selectedPorts.remove("Recents");
        if (selectedPorts.isEmpty()) {
            selectedPorts.add("All");
        }
        selectedGroups = new HashSet<>(Objects.requireNonNull(uiPrefs.getStringSet(SELECTED_GROUPS_KEY, new HashSet<>(Collections.singletonList("All")))));

        List<Plugin> plugins = PluginStorage.load(this);

        addChip("All", "All");
        addChip("Favorites", "Favorites");

        String activePort = "";
        for (String s : selectedPorts) {
            if (!s.equals("All") && !s.equals("Favorites") && !s.equals("Recents")) {
                activePort = s;
                break;
            }
        }

        Plugin activePlugin = null;
        List<Plugin> others = new ArrayList<>();
        for (Plugin p : plugins) {
            if (p == null) continue;
            boolean isTool = (p.tool != null && p.tool);
            if (isTool) {
                continue;
            }

            if (String.valueOf(p.port).equals(activePort)) {
                activePlugin = p;
            } else {
                others.add(p);
            }
        }

        if (activePlugin != null) {
            addChip(activePlugin.title, String.valueOf(activePlugin.port));
        }
        for (Plugin p : others) {
            addChip(p.title, String.valueOf(p.port));
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addChip(String label, String portValue) {
        Chip chip = new Chip(this);
        chip.setText(label);
        chip.setTag(portValue);
        chip.setCheckable(true);
        chip.setFocusable(true);
        chip.setClickable(true);

        float density = getResources().getDisplayMetrics().density;

        float chipHeightPx = 30f * density;
        float paddingPx = 12f * density;

        chip.setEnsureMinTouchTargetSize(false);
        chip.setChipMinHeight(chipHeightPx);
        chip.setChipStartPadding(paddingPx);
        chip.setChipEndPadding(paddingPx);

        chip.setCheckedIconVisible(false);

        chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);

        chip.setTextStartPadding(4f * density);
        chip.setTextEndPadding(4f * density);

        chip.setChipBackgroundColor(getChipBackgroundStates());
        chip.setTextColor(Color.WHITE);
        chip.setChipStrokeWidth(0);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            chip.setForeground(getTvFocusBorder(this));
        }

        if ("5006".equals(portValue)) {
            chip.setCloseIconVisible(true);
            chip.setCloseIconResource(R.drawable.tx_settings);
            chip.setCloseIconTint(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));

            chip.setOnTouchListener((v, event) -> {
                if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                    float touchX = event.getX();
                    float gearTouchArea = 50 * density;

                    if (touchX >= (v.getWidth() - gearTouchArea)) {
                        show5006SettingsDialog();
                        return true;
                    }
                }
                return false;
            });

            chip.setOnLongClickListener(v -> {
                show5006SettingsDialog();
                return true;
            });
        }

        
        if (selectedPorts.contains(portValue)) {
            chip.setChecked(true);
        }

        chip.setOnClickListener(v -> {
            if (isUpdatingChips) return;
            isUpdatingChips = true;

            if (!portValue.equals("Favorites") && isRearrangeMode) {
                isRearrangeMode = false;
                if (rearrangeBanner != null) rearrangeBanner.setVisibility(View.GONE);
                selectedMovePosition = -1;
                if (adapter != null) adapter.setMovingPosition(-1);
            }

            for (int i = 0; i < chipGroup.getChildCount(); i++) {
                Chip child = (Chip) chipGroup.getChildAt(i);
                child.setChecked(false);
            }

            chip.setChecked(true);

            selectedPorts.clear();
            selectedPorts.add(portValue);

            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putStringSet(SELECTED_CHIPS_KEY, new HashSet<>(selectedPorts)).apply();

            if (isEpgGuideMode && epgAdapter != null) {
                epgAdapter.resetToNow(density);
            }
            if (recyclerView != null) {
                recyclerView.scrollToPosition(0);
            }

            loadActiveData();

            isUpdatingChips = false;
        });

        chipGroup.addView(chip);
    }

    private void show5006SettingsDialog() {
        List<ChannelModel> p5006Channels = M3UParser.getFromPrefs(this, "5006");
        Set<String> dynamicLangSet = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

        for (ChannelModel ch : p5006Channels) {
            if (ch.language != null && !ch.language.trim().isEmpty()) {
                dynamicLangSet.add(ch.language.trim());
            }
        }

        if (dynamicLangSet.isEmpty()) {
            dynamicLangSet.addAll(Arrays.asList(
                "Hindi", "Marathi", "Punjabi", "Urdu", "Bengali",
                "English", "Malayalam", "Tamil", "Gujarati", "Odia",
                "Telugu", "Bhojpuri", "Kannada", "Assamese", "Nepali",
                "French", "Other"
            ));
        }

        final String[] languages = dynamicLangSet.toArray(new String[0]);

        final Set<String> tempSelectedLangs = new HashSet<>(
            prefs.getStringSet("5006_langs", Collections.emptySet())
        );

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Plugin 5006 Settings");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);

        android.widget.Button langButton = new android.widget.Button(this);
        int initialCount = tempSelectedLangs.size();
        langButton.setText(initialCount == 0 ? "Languages: ALL" : "Languages (" + initialCount + " selected)");
        langButton.setTextColor(android.graphics.Color.WHITE);
        langButton.setBackgroundResource(R.drawable.img_btn_selector);

        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        btnParams.topMargin = (int) (16 * getResources().getDisplayMetrics().density);
        layout.addView(langButton, btnParams);

        langButton.setOnClickListener(v -> {
            boolean[] checkedItems = new boolean[languages.length];
            for (int i = 0; i < languages.length; i++) {
                checkedItems[i] = tempSelectedLangs.contains(languages[i]);
            }

            AlertDialog.Builder langBuilder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
            langBuilder.setTitle("Filter by Language");

            langBuilder.setMultiChoiceItems(languages, checkedItems, (d, which, isChecked) -> {
                checkedItems[which] = isChecked;
                if (isChecked) {
                    tempSelectedLangs.add(languages[which]);
                } else {
                    tempSelectedLangs.remove(languages[which]);
                }
            });

            langBuilder.setPositiveButton("OK", (dialog, which) -> {
                int count = tempSelectedLangs.size();
                langButton.setText(count == 0 ? "Languages: ALL" : "Languages (" + count + " selected)");
            });

            langBuilder.setNeutralButton("ALL (Clear)", (dialog, which) -> {
                tempSelectedLangs.clear();
                Arrays.fill(checkedItems, false);
                langButton.setText("Languages: ALL");
                Toast.makeText(this, "All languages will be shown", Toast.LENGTH_SHORT).show();
            });

            AlertDialog langDialog = langBuilder.create();
            langDialog.show();

            Button posButton = langDialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Button neuButton = langDialog.getButton(DialogInterface.BUTTON_NEUTRAL);

            if (posButton != null) {
                posButton.setBackgroundTintList(null);
                posButton.setBackgroundResource(R.drawable.golden_focus_selector);
                posButton.setTextColor(Color.WHITE);
                posButton.setFocusable(true);
            }

            if (neuButton != null) {
                neuButton.setBackgroundTintList(null);
                neuButton.setBackgroundResource(R.drawable.golden_focus_selector);
                neuButton.setTextColor(Color.WHITE);
                neuButton.setFocusable(true);
            }
        });

        builder.setView(layout);

        builder.setPositiveButton("Save", (dialog, which) -> {
            prefs.edit()
                .putStringSet("5006_langs", new HashSet<>(tempSelectedLangs))
                .apply();

            Toast.makeText(this, "Settings Saved & Filter Applied", Toast.LENGTH_SHORT).show();

            applyGroupFilter();
        });
        builder.setNegativeButton("Close", null);

        AlertDialog dialog = builder.create();
        dialog.show();

        Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(Color.WHITE);
            posButton.setFocusable(true);
        }

        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(Color.WHITE);
            negButton.setFocusable(true);
        }

    }

    private StateListDrawable getTvFocusBorder(Context context) {
        float density = context.getResources().getDisplayMetrics().density;

        int strokeWidthPx = (int) (3 * density);
        int cornerRadiusPx = (int) (50 * density);

        int insetHPx = (int) (2 * density);
        int insetVPx = (int) (2 * density);

        GradientDrawable focusedDrawable = new GradientDrawable();
        focusedDrawable.setShape(GradientDrawable.RECTANGLE);
        focusedDrawable.setCornerRadius(cornerRadiusPx);
        focusedDrawable.setStroke(strokeWidthPx, Color.parseColor("#FFD700"));
        focusedDrawable.setColor(Color.TRANSPARENT);

        InsetDrawable insetFocused = new InsetDrawable(focusedDrawable, insetHPx, insetVPx, insetHPx, insetVPx);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, insetFocused);
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));

        return states;
    }

    private ColorStateList getChipBackgroundStates() {
        int[][] states = new int[][]{
            new int[]{android.R.attr.state_checked},
            new int[]{}
        };

        int[] colors = new int[]{
            Color.parseColor("#304FFE"),
            Color.parseColor("#1E2738")
        };

        return new ColorStateList(states, colors);
    }

    private void loadActiveDataOLD() {
        new Thread(() -> {

            Set<String> portsWithData = new HashSet<>();

            if (allChannelsCache == null) {
                allChannelsCache = new ArrayList<>();
                List<Plugin> plugins = PluginStorage.load(this);

                for (Plugin p : plugins) {
                    if (p == null) continue;
                    if (p.tool != null && p.tool) continue;
                    String portStr = String.valueOf(p.port);
                    List<ChannelModel> channels = null;

                    if (M3UParser.existsInPrefs(this, portStr)) {
                        channels = M3UParser.getFromPrefs(this, portStr);
                    }

                    if (channels == null || channels.isEmpty()) {
                        runOnUiThread(() -> {
                            loadingView.setVisibility(View.VISIBLE);
                            recyclerView.setVisibility(View.GONE);
                        });

                        String content = p.playlist;
                        if (content != null && content.startsWith("http")) {
                            content = downloadUrl(content);
                        }
                        channels = M3UParser.parse(content != null ? content : "");
                        if (channels != null && !channels.isEmpty()) {
                            M3UParser.saveToPrefs(this, portStr, channels);
                            M3UParser.saveEpgUrls(this, portStr, M3UParser.extractEpgUrls(content));
                        }
                    }

                    if (channels != null && !channels.isEmpty()) {
                        for (ChannelModel cm : channels) {
                            cm.originPort = portStr;
                        }
                        allChannelsCache.addAll(channels);
                        portsWithData.add(portStr);
                    }
                }
            } else {
                for (ChannelModel cm : allChannelsCache) {
                    portsWithData.add(cm.originPort);
                }
            }

            runOnUiThread(() -> {
                boolean selectedChipHidden = false;

                for (int i = 0; i < chipGroup.getChildCount(); i++) {
                    View child = chipGroup.getChildAt(i);
                    if (child instanceof com.google.android.material.chip.Chip) {
                        com.google.android.material.chip.Chip chip = (com.google.android.material.chip.Chip) child;
                        String tag = (String) chip.getTag();

                        if (tag != null && !tag.equals("All") && !tag.equals("Favorites")) {
                            if (!portsWithData.contains(tag)) {
                                chip.setVisibility(View.GONE);

                                if (selectedPorts.contains(tag)) {
                                    selectedChipHidden = true;
                                }
                            } else {
                                chip.setVisibility(View.VISIBLE);
                            }
                        }
                    }
                }

                if (selectedChipHidden) {
                    selectedPorts.clear();
                    selectedPorts.add("All");
                    getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                        .putStringSet(SELECTED_CHIPS_KEY, new HashSet<>(selectedPorts)).apply();

                    for (int i = 0; i < chipGroup.getChildCount(); i++) {
                        View child = chipGroup.getChildAt(i);
                        if (child instanceof com.google.android.material.chip.Chip) {
                            com.google.android.material.chip.Chip c = (com.google.android.material.chip.Chip) child;
                            c.setChecked("All".equals(c.getTag()));
                        }
                    }
                }
            });

            List<ChannelModel> masterList = new ArrayList<>();
            if (selectedPorts.contains("Recents")) {
                masterList = RecentChannelsManager.getRecentChannels(this);
            } else if (selectedPorts.contains("All") || selectedPorts.contains("Favorites")) {
                masterList.addAll(allChannelsCache);
            } else {
                for (ChannelModel cm : allChannelsCache) {
                    if (selectedPorts.contains(cm.originPort)) {
                        masterList.add(cm);
                    }
                }
            }

            if (selectedPorts.contains("Favorites")) {
                List<ChannelModel> favoritesOnly = new ArrayList<>();
                for (ChannelModel cm : masterList) {
                    if (cm.isFavorite) favoritesOnly.add(cm);
                }
                masterList = favoritesOnly;
            }

            currentPortChannels = masterList;
            if (allChannelsCache != null && !allChannelsCache.isEmpty()) {
                PlaylistManager.currentList = allChannelsCache;
            } else if (currentPortChannels != null && !currentPortChannels.isEmpty()) {
                PlaylistManager.currentList = currentPortChannels;
            }

            Set<String> groups = new TreeSet<>();
            for (ChannelModel cm : currentPortChannels) {
                if (cm.group != null && !cm.group.trim().isEmpty()) {
                    groups.add(cm.group.trim());
                }
            }

            if (!selectedGroups.contains("All")) {
                selectedGroups.retainAll(groups);
                if (selectedGroups.isEmpty()) {
                    selectedGroups.add("All");
                }
            }

            final List<String> availableGroups = new ArrayList<>(groups);

            new Handler(Looper.getMainLooper()).post(() -> {
                loadingView.setVisibility(View.GONE);
                recyclerView.setVisibility(View.VISIBLE);

                getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                    .putStringSet(SELECTED_GROUPS_KEY, selectedGroups).apply();

                updateGroupChipsUI(availableGroups);
                applyGroupFilter();

                if (isLaunch && isFirstLaunch && !displayList.isEmpty()) {
                    isFirstLaunch = false;
                    onChannelClick(displayList.get(0));
                }
            });
        }).start();
    }

    private void loadActiveData() {
        final boolean isFavTab = selectedPorts.contains("Favorites");

        synchronized (cacheLock) {
            if (allChannelsCache == null && staticChannelsCache != null && !staticChannelsCache.isEmpty()) {
                allChannelsCache = new ArrayList<>(staticChannelsCache);
            }
        }

        if (allChannelsCache != null && !allChannelsCache.isEmpty()) {
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            if (recyclerView != null) recyclerView.setVisibility(View.VISIBLE);
            List<ChannelModel> snapshot;
            Set<String> portsWithData = new HashSet<>();
            synchronized (cacheLock) {
                snapshot = new ArrayList<>(allChannelsCache);
                for (ChannelModel cm : snapshot) {
                    if (cm.originPort != null) portsWithData.add(cm.originPort);
                }
            }
            renderTabData(snapshot, portsWithData);
            return;
        }

        if (isFavTab) {
            if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
            if (recyclerView != null) recyclerView.setVisibility(View.GONE);
        }

        EXECUTOR.execute(() -> {
            Set<String> portsWithData = new HashSet<>();
            List<Plugin> missingPlugins = new ArrayList<>();
            List<ChannelModel> snapshot;

            synchronized (cacheLock) {
                if (allChannelsCache == null || allChannelsCache.isEmpty()) {
                    allChannelsCache = new ArrayList<>();
                    List<Plugin> plugins = PluginStorage.load(this);

                    for (Plugin p : plugins) {
                        if (p == null) continue;
                        if (p.tool != null && p.tool) continue;
                        String portStr = String.valueOf(p.port);

                        boolean loadedFromPrefs = false;
                        if (M3UParser.existsInPrefs(this, portStr)) {
                            List<ChannelModel> channels = M3UParser.getFromPrefs(this, portStr);
                            if (channels != null && !channels.isEmpty()) {
                                for (ChannelModel cm : channels) {
                                    cm.originPort = portStr;
                                }
                                allChannelsCache.addAll(channels);
                                portsWithData.add(portStr);
                                loadedFromPrefs = true;
                            }
                        }
                        if (!loadedFromPrefs) {
                            missingPlugins.add(p);
                        }
                    }

                    if (!isFavTab && !missingPlugins.isEmpty()) {
                        runOnUiThread(() -> {
                            if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                            if (recyclerView != null) recyclerView.setVisibility(View.GONE);
                        });

                        for (Plugin p : missingPlugins) {
                            String portStr = String.valueOf(p.port);
                            String content = p.playlist;
                            if (content != null && content.startsWith("http")) {
                                content = downloadUrl(content);
                            }
                            List<ChannelModel> channels = M3UParser.parse(content != null ? content : "");
                            if (channels != null && !channels.isEmpty()) {
                                M3UParser.saveToPrefs(this, portStr, channels);
                                M3UParser.saveEpgUrls(this, portStr, M3UParser.extractEpgUrls(content));

                                for (ChannelModel cm : channels) {
                                    cm.originPort = portStr;
                                }
                                allChannelsCache.addAll(channels);
                                portsWithData.add(portStr);
                            }
                        }
                        missingPlugins.clear();
                    }
                } else {
                    for (ChannelModel cm : allChannelsCache) {
                        if (cm.originPort != null) portsWithData.add(cm.originPort);
                    }
                }

                if (allChannelsCache != null && !allChannelsCache.isEmpty()) {
                    staticChannelsCache = new ArrayList<>(allChannelsCache);
                } else {
                    allChannelsCache = null;
                }
                snapshot = new ArrayList<>(allChannelsCache != null ? allChannelsCache : Collections.emptyList());
            }

            renderTabData(snapshot, portsWithData);

            if (isFavTab && !missingPlugins.isEmpty() && !isFetchingMissingInBg) {
                fetchMissingPluginsInBackground(missingPlugins, portsWithData);
            }
        });
    }

    private void fetchMissingPluginsInBackground(List<Plugin> missingPlugins, Set<String> portsWithData) {
        isFetchingMissingInBg = true;
        EXECUTOR.execute(() -> {
            try {
                boolean addedAny = false;
                for (Plugin p : missingPlugins) {
                    if (p == null) continue;
                    String portStr = String.valueOf(p.port);
                    String content = p.playlist;
                    if (content != null && content.startsWith("http")) {
                        content = downloadUrl(content);
                    }
                    List<ChannelModel> channels = M3UParser.parse(content != null ? content : "");
                    M3UParser.saveToPrefs(this, portStr, channels);
                    M3UParser.saveEpgUrls(this, portStr, M3UParser.extractEpgUrls(content));

                    if (channels != null && !channels.isEmpty()) {
                        for (ChannelModel cm : channels) {
                            cm.originPort = portStr;
                        }
                        synchronized (cacheLock) {
                            if (allChannelsCache != null) {
                                allChannelsCache.addAll(channels);
                                staticChannelsCache = new ArrayList<>(allChannelsCache);
                            }
                        }
                        portsWithData.add(portStr);
                        addedAny = true;
                    }
                }

                if (addedAny) {
                    runOnUiThread(() -> updatePluginChipsVisibility(portsWithData));
                }
            } finally {
                isFetchingMissingInBg = false;
            }
        });
    }

    private void renderTabData(List<ChannelModel> snapshot, Set<String> portsWithData) {
        runOnUiThread(() -> updatePluginChipsVisibility(portsWithData));

        List<ChannelModel> masterList = new ArrayList<>();
        if (selectedPorts.contains("Recents")) {
            masterList = RecentChannelsManager.getRecentChannels(this);
        } else if (selectedPorts.contains("All") || selectedPorts.contains("Favorites")) {
            masterList.addAll(snapshot);
        } else {
            for (ChannelModel cm : snapshot) {
                if (selectedPorts.contains(cm.originPort)) {
                    masterList.add(cm);
                }
            }
        }

        if (selectedPorts.contains("Favorites")) {
            List<ChannelModel> favoritesOnly = new ArrayList<>();
            for (ChannelModel cm : masterList) {
                if (cm.isFavorite) favoritesOnly.add(cm);
            }
            masterList = favoritesOnly;
        }

        currentPortChannels = masterList;
        if (allChannelsCache != null && !allChannelsCache.isEmpty()) {
            PlaylistManager.currentList = allChannelsCache;
        } else if (currentPortChannels != null && !currentPortChannels.isEmpty()) {
            PlaylistManager.currentList = currentPortChannels;
        }

        Set<String> groups = new TreeSet<>();
        for (ChannelModel cm : currentPortChannels) {
            if (cm.group != null && !cm.group.trim().isEmpty()) {
                groups.add(cm.group.trim());
            }
        }

        if (!selectedGroups.contains("All")) {
            selectedGroups.retainAll(groups);
            if (selectedGroups.isEmpty()) {
                selectedGroups.add("All");
            }
        }

        final List<String> availableGroups = new ArrayList<>(groups);

        new Handler(Looper.getMainLooper()).post(() -> {
            loadingView.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);

            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putStringSet(SELECTED_GROUPS_KEY, selectedGroups).apply();

            updateGroupChipsUI(availableGroups);
            applyGroupFilter();

            if (isLaunch && isFirstLaunch && !displayList.isEmpty()) {
                isFirstLaunch = false;
                onChannelClick(displayList.get(0));
            }
        });
    }

    private void updatePluginChipsVisibility(Set<String> portsWithData) {
        if (chipGroup == null) return;
        boolean hasSelectedChip = false;

        for (int i = 0; i < chipGroup.getChildCount(); i++) {
            View child = chipGroup.getChildAt(i);
            if (child instanceof Chip) {
                Chip chip = (Chip) child;
                chip.setVisibility(View.VISIBLE);
                String tag = (String) chip.getTag();
                if (tag != null && selectedPorts.contains(tag)) {
                    chip.setChecked(true);
                    hasSelectedChip = true;
                } else if (chip.isChecked()) {
                    chip.setChecked(false);
                }
            }
        }

        if (!hasSelectedChip && chipGroup.getChildCount() > 0) {
            View firstChild = chipGroup.getChildAt(0);
            if (firstChild instanceof Chip) {
                Chip firstChip = (Chip) firstChild;
                firstChip.setChecked(true);
                selectedPorts.clear();
                selectedPorts.add("All");
                getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                    .putStringSet(SELECTED_CHIPS_KEY, new HashSet<>(selectedPorts)).apply();
            }
        }
    }

    private void applyGroupFilter() {
        List<ChannelModel> filteredList = new ArrayList<>();
        String query = currentSearchQuery.toLowerCase().trim();

        Set<String> selectedLangs = prefs.getStringSet("5006_langs", Collections.emptySet());

        for (ChannelModel cm : currentPortChannels) {
            boolean matchesGroup = selectedGroups.contains("All") ||
                (cm.group != null && selectedGroups.contains(cm.group.trim()));

            boolean matchesSearch = query.isEmpty() ||
                (cm.name != null && cm.name.toLowerCase().contains(query));

            boolean matchesLang = true;
            if ("5006".equals(cm.originPort) && selectedLangs != null && !selectedLangs.isEmpty()) {
                if (cm.language != null && !cm.language.trim().isEmpty()) {
                    matchesLang = selectedLangs.contains(cm.language.trim());
                } else {
                    matchesLang = false;
                }
            }

            if (matchesGroup && matchesSearch && matchesLang) {
                filteredList.add(cm);
            }
        }

        applySort(filteredList);

        displayList.clear();
        displayList.addAll(filteredList);
        adapter.setFavNumberConfig(
            selectedPorts.contains("Favorites"),
            prefs.getBoolean("fav_show_numbers", false),
            prefs.getString("fav_start_number", "001"),
            false
        );
        adapter.updateList(displayList);

        if (epgAdapter != null) {
            epgAdapter.setFavNumberConfig(
                selectedPorts.contains("Favorites"),
                prefs.getBoolean("fav_show_numbers", false),
                prefs.getString("fav_start_number", "001"),
                false
            );


            if (epgHeaderBar != null && epgHeaderBar.getChildCount() > 0) {
                float density = getResources().getDisplayMetrics().density;
                View guideLabel = epgHeaderBar.getChildAt(0);
                ViewGroup.LayoutParams glp = guideLabel.getLayoutParams();
                int newWidth = (int) (epgAdapter.getActiveLeftColumnDp() * density);
                if (glp.width != newWidth) {
                    glp.width = newWidth;
                    guideLabel.setLayoutParams(glp);
                }
            }

            epgAdapter.updateList(displayList);

            if (isEpgGuideMode && recyclerView != null) {
                float density = getResources().getDisplayMetrics().density;
                epgAdapter.resetToNow(density);
                recyclerView.post(() -> epgAdapter.resetToNow(density));
            }
        }
    }

    private void toggleSearch() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View container = (View) searchBox.getParent();

        if (container.getVisibility() == View.VISIBLE) {
            container.setVisibility(View.GONE);
            searchBox.setText("");
            if (imm != null) {
                imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
            }
        } else {
            container.setVisibility(View.VISIBLE);
            searchBox.requestFocus();
            if (imm != null) {
                imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }

    private void updateGroupChipsUI(List<String> groups) {
        Set<String> newGroupSet = new HashSet<>(groups);
        if (staticLastGroups != null && staticLastGroups.equals(newGroupSet) && groupChipGroup.getChildCount() > 0) {
            return;
        }
        staticLastGroups = newGroupSet;

        groupChipGroup.removeAllViews();

        addGroupChip("All");

        List<String> selectedOnes = new ArrayList<>();
        List<String> others = new ArrayList<>();

        for (String groupName : groups) {
            if (selectedGroups.contains(groupName)) {
                selectedOnes.add(groupName);
            } else {
                others.add(groupName);
            }
        }

        for (String g : selectedOnes) {
            addGroupChip(g);
        }

        for (String g : others) {
            addGroupChip(g);
        }
    }

    private void addGroupChip(String groupName) {
        Chip chip = new Chip(this);
        chip.setText(groupName);
        chip.setTag(groupName);
        chip.setCheckable(true);
        chip.setFocusable(true);
        chip.setClickable(true);

        float density = getResources().getDisplayMetrics().density;

        float chipHeightPx = 30f * density;
        float paddingPx = 12f * density;

        chip.setEnsureMinTouchTargetSize(false);
        chip.setChipMinHeight(chipHeightPx);
        chip.setChipStartPadding(paddingPx);
        chip.setChipEndPadding(paddingPx);

        chip.setCheckedIconVisible(false);

        chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);

        chip.setTextStartPadding(4f * density);
        chip.setTextEndPadding(4f * density);

        chip.setChipBackgroundColor(getChipBackgroundStates());
        chip.setTextColor(Color.WHITE);
        chip.setChipStrokeWidth(0);;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            chip.setForeground(getTvFocusBorder(this));
        }

        if (selectedGroups.contains(groupName)) {
            chip.setChecked(true);
        }

        chip.setOnClickListener(v -> {
            if (isUpdatingGroupChips) return;
            isUpdatingGroupChips = true;

            boolean isChecked = chip.isChecked();

            if (groupName.equals("All")) {
                if (isChecked) {
                    selectedGroups.clear();
                    selectedGroups.add("All");

                    for (int i = 0; i < groupChipGroup.getChildCount(); i++) {
                        Chip c = (Chip) groupChipGroup.getChildAt(i);
                        if (!c.getTag().toString().equals("All")) {
                            c.setChecked(false);
                        }
                    }
                } else {
                    if (selectedGroups.contains("All")) {
                        chip.setChecked(true);
                    }
                }
            } else {
                if (isChecked) {
                    selectedGroups.add(groupName);
                    selectedGroups.remove("All");

                    for (int i = 0; i < groupChipGroup.getChildCount(); i++) {
                        Chip c = (Chip) groupChipGroup.getChildAt(i);
                        if (c.getTag().toString().equals("All")) {
                            c.setChecked(false);
                            break;
                        }
                    }
                } else {
                    selectedGroups.remove(groupName);

                    if (selectedGroups.isEmpty()) {
                        selectedGroups.add("All");
                        for (int i = 0; i < groupChipGroup.getChildCount(); i++) {
                            Chip c = (Chip) groupChipGroup.getChildAt(i);
                            if (c.getTag().toString().equals("All")) {
                                c.setChecked(true);
                                break;
                            }
                        }
                    }
                }
            }

            isUpdatingGroupChips = false;

            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putStringSet(SELECTED_GROUPS_KEY, new HashSet<>(selectedGroups)).apply();

            applyGroupFilter();
        });

        groupChipGroup.addView(chip);
    }

    private String downloadUrl(String urlString) {
        int maxRetries = 3;
        int delayMs = 2000;

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            StringBuilder sb = new StringBuilder();
            java.net.HttpURLConnection conn = null;

            try {
                java.net.URL url = new java.net.URL(urlString);
                conn = (java.net.HttpURLConnection) url.openConnection();

                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestMethod("GET");

                int responseCode = conn.getResponseCode();

                if (responseCode >= 200 && responseCode < 400) {
                    java.io.InputStream in = conn.getInputStream();
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
                    String line;

                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append("\n");
                    }

                    reader.close();
                    in.close();
                    return sb.toString();
                } else {
                    Log.w("PlugDRM", "Attempt " + attempt + " returned HTTP " + responseCode);
                }

            } catch (Exception e) {
                Log.e("PlugDRM", "Download attempt " + attempt + " failed: " + e.getMessage());
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }

            if (attempt < maxRetries) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return "";
                }
            }
        }

        return "";
    }

    private void onProgramClick(ChannelModel channel, EpgManager.EpgProgramItem program, boolean isLive) {
        if (channel == null) return;

        boolean channelSupportsCatchup = channel.hasCatchup();
        if (!channelSupportsCatchup || program == null) {
            onChannelClick(channel);
            return;
        }

        playCatchupProgram(channel, program, isLive);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playCatchupProgram(ChannelModel channel, EpgManager.EpgProgramItem program, boolean isLive) {
        if (channel == null) return;
        if (program == null) {
            onChannelClick(channel);
            return;
        }

        long startUtcSec = program.startMs / 1000L;
        long endUtcSec = program.endMs / 1000L;
        long durationSec = Math.max(0L, (program.endMs - program.startMs) / 1000L);

        String catchupUrl = null;
        if (channel.catchupSource != null && !channel.catchupSource.trim().isEmpty()) {
            String template = channel.catchupSource.trim();
            catchupUrl = template
                .replace("${utc}", String.valueOf(startUtcSec))
                .replace("{utc}", String.valueOf(startUtcSec))
                .replace("${start}", String.valueOf(startUtcSec))
                .replace("{start}", String.valueOf(startUtcSec))
                .replace("${utcend}", String.valueOf(endUtcSec))
                .replace("{utcend}", String.valueOf(endUtcSec))
                .replace("${end-utc}", String.valueOf(endUtcSec))
                .replace("{end-utc}", String.valueOf(endUtcSec))
                .replace("${end}", String.valueOf(endUtcSec))
                .replace("{end}", String.valueOf(endUtcSec))
                .replace("${duration}", String.valueOf(durationSec))
                .replace("{duration}", String.valueOf(durationSec))
                .replace("${offset}", String.valueOf(durationSec))
                .replace("{offset}", String.valueOf(durationSec));
        }

        String activePort = channel.originPort != null && !channel.originPort.trim().isEmpty() ? channel.originPort.trim() : "0";
        String finalStreamUrl = isLive ? channel.url : (catchupUrl != null && !catchupUrl.isEmpty() ? catchupUrl : channel.url);

        Intent intent = new Intent(this, ExoPlayerActivityDRM.class)
            .putExtra("url", finalStreamUrl)
            .putExtra("name", (isLive ? "" : "[Catchup] ") + (program.title != null ? program.title : channel.name))
            .putExtra("logo_url", channel.logo)
            .putExtra("is_catchup", true)
            .putExtra("is_current_program", isLive)
            .putExtra("catchup_start_url", catchupUrl)
            .putExtra("plugin_port", activePort);

        if (channel.licenseKey != null && !channel.licenseKey.trim().isEmpty()) {
            intent.putExtra("license_key", channel.licenseKey.trim());
        }

        if (channel.licenseType != null && !channel.licenseType.trim().isEmpty()) {
            intent.putExtra("license_type", channel.licenseType.trim());
        }
        if (channel.manifestType != null && !channel.manifestType.trim().isEmpty()) {
            intent.putExtra("manifest_type", channel.manifestType.trim());
        }
        if (channel.userAgent != null && !channel.userAgent.trim().isEmpty()) {
            intent.putExtra("user_agent", channel.userAgent.trim());
        }
        if (channel.cookie != null && !channel.cookie.trim().isEmpty()) {
            intent.putExtra("cookie", channel.cookie.trim());
        }

        Log.d("XXR", "================ CATCHUP PROGRAM REQUEST ================");
        Log.d("XXR", "Channel Name: " + channel.name);
        Log.d("XXR", "Channel ID: " + channel.id);
        Log.d("XXR", "Program Title: " + (program.title != null ? program.title : "N/A"));
        Log.d("XXR", "Is Live: " + isLive);
        Log.d("XXR", "Start UTC (sec): " + startUtcSec);
        Log.d("XXR", "End UTC (sec): " + endUtcSec);
        Log.d("XXR", "Duration (sec): " + durationSec);
        Log.d("XXR", "Catchup Source Template: " + channel.catchupSource);
        Log.d("XXR", "Catchup URL: " + catchupUrl);
        Log.d("XXR", "Final Stream URL: " + (isLive ? channel.url : catchupUrl));
        Log.d("XXR", "License Key: " + intent.getStringExtra("license_key"));
        Log.d("XXR", "License Type: " + channel.licenseType);
        Log.d("XXR", "Manifest Type: " + channel.manifestType);
        Log.d("XXR", "User Agent: " + channel.userAgent);
        Log.d("XXR", "Cookie: " + channel.cookie);
        Log.d("XXR", "Plugin Port: " + activePort);
        Log.d("XXR", "=========================================================");

        startActivity(intent);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void onChannelClick(ChannelModel channel) {
        if (isRearrangeMode && selectedPorts.contains("Favorites") && currentSortMode == 0) {
            int clickedPos = displayList.indexOf(channel);
            if (clickedPos == -1) return;

            if (selectedMovePosition == -1) {
                selectedMovePosition = clickedPos;
                adapter.setMovingPosition(selectedMovePosition);
                Toast.makeText(this, "Moving " + channel.name + "... Use D-pad to move, press OK to drop.", Toast.LENGTH_SHORT).show();
            } else {
                int droppedPos = selectedMovePosition;
                selectedMovePosition = -1;
                adapter.setMovingPosition(-1);
                saveCustomFavoritesOrder();
                Toast.makeText(this, "Position saved", Toast.LENGTH_SHORT).show();
                if (recyclerView != null) {
                    recyclerView.post(() -> {
                        RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(droppedPos);
                        if (vh != null) vh.itemView.requestFocus();
                    });
                }
            }
            return;
        }

        if (!isServerReady && isServerStarting) {
            long startTime = System.currentTimeMillis();
            while (!isServerReady && (System.currentTimeMillis() - startTime < 1500)) {
                if (isServerRunning()) {
                    isServerReady = true;
                    break;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ignored) {}
            }
        }

        PlaylistManager.currentList = displayList;
        PlaylistManager.currentIndex = displayList.indexOf(channel);

        if (isTv(this)) {
            RecentChannelsManager.addChannelToHome(this, channel);
        }

        String activePort = channel.originPort;
        if (activePort == null || activePort.trim().isEmpty()) {
            activePort = channel.url.contains("5007") ? "5007" : "0";
        }

        boolean channelSupportsCatchup = channel.hasCatchup();

        Intent intent = new Intent(this, ExoPlayerActivityDRM.class)
            .putExtra("url", channel.url)
            .putExtra("name", channel.name)
            .putExtra("logo_url", channel.logo)
            .putExtra("license_key", channel.licenseKey)
            .putExtra("license_type", channel.licenseType)
            .putExtra("user_agent", channel.userAgent)
            .putExtra("manifest_type", channel.manifestType)
            .putExtra("plugin_port", activePort)
            .putExtra("is_favorites", selectedPorts.contains("Favorites"))
            .putExtra("is_catchup", channelSupportsCatchup)
            .putExtra("is_current_program", channelSupportsCatchup);

        startActivity(intent);

    }

    public static boolean isTv(Context context) {
        android.app.UiModeManager uiModeManager = (android.app.UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        return uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private void onChannelLongClick(ChannelModel channel) {
        if (isRearrangeMode && selectedPorts.contains("Favorites") && currentSortMode == 0) {
            int clickedPos = displayList.indexOf(channel);
            if (clickedPos != -1 && selectedMovePosition == -1) {
                selectedMovePosition = clickedPos;
                adapter.setMovingPosition(selectedMovePosition);
                Toast.makeText(this, "Use D-pad to move " + channel.name + ". Press OK to drop.", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        channel.isFavorite = !channel.isFavorite;

        if (channel.originPort != null) {
            List<ChannelModel> portList = M3UParser.getFromPrefs(this, channel.originPort);
            boolean updatedPrefs = false;

            for (ChannelModel portCh : portList) {
                if (portCh.url != null && portCh.url.equals(channel.url) &&
                    portCh.name != null && portCh.name.equals(channel.name)) {

                    portCh.isFavorite = channel.isFavorite;
                    updatedPrefs = true;
                    break;
                }
            }

            if (updatedPrefs) {
                M3UParser.saveToPrefs(this, channel.originPort, portList);
            }
        }

        int position = displayList.indexOf(channel);
        if (position != -1) {
            if (selectedPorts.contains("Favorites") && !channel.isFavorite) {
                displayList.remove(position);
                adapter.notifyItemRemoved(position);
                if (prefs.getBoolean("fav_show_numbers", false)) {
                    adapter.notifyItemRangeChanged(position, displayList.size() - position);
                }
            } else {
                adapter.notifyItemChanged(position);
            }
        }

        if (isTv(this)) {
            FavoriteChannelsManager.syncFavoritesToHome(this, currentPortChannels);
        }

        String msg = channel.isFavorite ? "Added to Favorites" : "Removed from Favorites";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();

    }

    private void setupAds() {
        FrameLayout adContainer = findViewById(R.id.ad_container);

        if (adContainer != null) {
            if (!TxVerify.isPremium(this)) {
                Banner banner = new Banner(this);
                FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                );
                bannerParams.gravity = Gravity.CENTER;
                banner.setLayoutParams(bannerParams);
                adContainer.addView(banner);
                adContainer.setVisibility(View.VISIBLE);
            } else {
                adContainer.setVisibility(View.GONE);
            }
        }
    }


    private boolean isServerRunning() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 5789), 100);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showServerStartingDialog() {
        if (isFinishing() || isDestroyed()) return;
        if (serverInitDialog != null && serverInitDialog.isShowing()) return;

        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setPadding(padding, padding, padding, padding);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#1A1A1B"));

        ProgressBar progressBar = new ProgressBar(this);
        progressBar.setIndeterminate(true);
        progressBar.getIndeterminateDrawable().setTint(Color.parseColor("#FFD700"));

        int pbSize = (int) (40 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(pbSize, pbSize);
        progressBar.setLayoutParams(pbParams);
        layout.addView(progressBar);

        TextView textView = new TextView(this);
        textView.setText("⏳ Starting server, please wait...");
        textView.setTextColor(Color.WHITE);
        textView.setTextSize(16);
        textView.setTypeface(null, Typeface.BOLD);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        textParams.setMargins(padding, 0, 0, 0);
        textView.setLayoutParams(textParams);
        layout.addView(textView);

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setCancelable(false);
        builder.setView(layout);

        serverInitDialog = builder.create();
        serverInitDialog.show();
    }

    private void dismissServerStartingDialog() {
        if (serverInitDialog != null && serverInitDialog.isShowing()) {
            serverInitDialog.dismiss();
            serverInitDialog = null;
        }
    }

    private boolean isInitialized = false;

    private static final long ONE_HOUR_MS = 60 * 60 * 1000L;
    private static final String KEY_LAST_PLAYLIST_UPDATE = "last_playlist_update_time";

    private void triggerSilentPlaylistUpdateIfNeeded() {
        SharedPreferences p = getSharedPreferences(UI_PREFS, MODE_PRIVATE);
        long lastUpdate = p.getLong(KEY_LAST_PLAYLIST_UPDATE, 0);
        long now = System.currentTimeMillis();

        if (now - lastUpdate < ONE_HOUR_MS) {
            Log.d("HANA_PLAYER", "Playlist update skipped: last update was " + ((now - lastUpdate) / 60000) + " mins ago.");
            return;
        }

        p.edit().putLong(KEY_LAST_PLAYLIST_UPDATE, now).apply();
        EXECUTOR.execute(this::performSilentPlaylistUpdate);
    }

    private void performSilentPlaylistUpdate() {
        try {
            List<Plugin> plugins = PluginStorage.load(this);
            if (plugins == null || plugins.isEmpty()) return;

            Set<String> portsWithData = new HashSet<>();
            List<ChannelModel> freshChannels = new ArrayList<>();
            boolean updatedAny = false;

            for (Plugin p : plugins) {
                if (p == null) continue;
                if (p.tool != null && p.tool) continue;
                String portStr = String.valueOf(p.port);
                String content = p.playlist;

                if (content != null && content.startsWith("http")) {
                    String downloaded = downloadUrl(content);
                    if (downloaded != null && !downloaded.isEmpty()) {
                        content = downloaded;
                    }
                }

                if (content != null && !content.isEmpty()) {
                    List<ChannelModel> parsed = M3UParser.parse(content);
                    if (parsed != null && !parsed.isEmpty()) {
                        for (ChannelModel cm : parsed) {
                            cm.originPort = portStr;
                        }
                        M3UParser.saveToPrefs(this, portStr, parsed);
                        M3UParser.saveEpgUrls(this, portStr, M3UParser.extractEpgUrls(content));
                        freshChannels.addAll(parsed);
                        portsWithData.add(portStr);
                        updatedAny = true;
                    }
                }
            }

            if (updatedAny && !freshChannels.isEmpty()) {
                synchronized (cacheLock) {
                    allChannelsCache = new ArrayList<>(freshChannels);
                    staticChannelsCache = new ArrayList<>(freshChannels);
                }
                List<ChannelModel> snapshot = new ArrayList<>(freshChannels);
                renderTabData(snapshot, portsWithData);
                Log.d("HANA_PLAYER", "Silent playlist update completed successfully with " + freshChannels.size() + " channels.");
            }
        } catch (Exception e) {
            Log.e("HANA_PLAYER", "Error during silent playlist update", e);
        }
    }

    private void verifyServerAndInitApp() {
        EXECUTOR.execute(() -> {
            try {
                M3UParser.checkAndMigrateCacheIfNeeded(getApplicationContext());
            } catch (Exception e) {
                Log.e("HANA_PLAYER", "Cache migration error", e);
            }
        });

        EXECUTOR.execute(() -> {
            boolean alive = isServerRunning();

            if (alive) {
                isServerReady = true;
                runOnUiThread(() -> {
                    initChips();
                    loadActiveData();
                    triggerSilentPlaylistUpdateIfNeeded();
                    proceedWithInitialization();
                });
                return;
            }

            isServerStarting = true;
            try {
                new TxUtils().ensureServerIsRunning(getApplicationContext());
            } catch (Exception e) {
                Log.e("HANA_PLAYER", "Failed to start background server", e);
            }

            int maxRetries = 20;
            boolean serverReady = false;

            for (int i = 0; i < maxRetries; i++) {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                    break;
                }

                if (isServerRunning()) {
                    serverReady = true;
                    break;
                }
            }

            isServerReady = serverReady;
            isServerStarting = false;

            final boolean finalReady = serverReady;
            runOnUiThread(() -> {
                dismissServerStartingDialog();
                if (!finalReady) {
                    Toast.makeText(this, "⚠️ Offline mode active (Server unavailable)", Toast.LENGTH_SHORT).show();
                }
                initChips();
                loadActiveData();
                triggerSilentPlaylistUpdateIfNeeded();
                proceedWithInitialization();
            });
        });
    }

    @SuppressLint("NotifyDataSetChanged")
    private synchronized void proceedWithInitialization() {
        if (isInitialized) return;
        isInitialized = true;

        setupAds();

        EpgManager.syncEpgIfNeeded(getApplicationContext(), false, () -> runOnUiThread(() -> {
            if (isEpgGuideMode && epgAdapter != null) {
                epgAdapter.notifyDataSetChanged();
            }
        }));
    }
    private boolean isDescendantOf(View view, ViewGroup parent) {
        if (view == null || parent == null) return false;
        android.view.ViewParent p = view.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }


    @Override
    protected void onDestroy() {
        dismissServerStartingDialog();
        epgClockHandler.removeCallbacks(epgClockRunnable);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBackPressTime < 2000) {
            super.onBackPressed();
            return;
        }

        lastBackPressTime = now;
        Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show();
        focusSelectedPluginChip();
    }

    private void focusSelectedPluginChip() {
        if (chipGroup == null) return;
        View fallback = null;
        for (int i = 0; i < chipGroup.getChildCount(); i++) {
            View child = chipGroup.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (fallback == null) fallback = child;
            if (child instanceof Chip && ((Chip) child).isChecked()) {
                child.requestFocus();
                return;
            }
        }
        if (fallback != null) {
            fallback.requestFocus();
        }
    }

    private boolean isPipSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        android.app.UiModeManager uiModeManager = (android.app.UiModeManager) getSystemService(Context.UI_MODE_SERVICE);
        boolean isTv = uiModeManager != null && uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        return !isTv && getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
}
