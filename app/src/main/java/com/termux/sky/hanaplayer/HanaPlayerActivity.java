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
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

    private LinearLayout searchWrapper;
    private LinearLayout searchInputPill;
    private ImageButton btnSearchClear;
    private ImageButton btnVoiceSearch;
    private TextView btnSearchScope;
    private TextView searchCountBadge;
    private HorizontalScrollView recentSearchScroll;
    private ChipGroup recentSearchChipGroup;
    private TextView emptySearchStateView;

    private boolean searchAllScope = false;
    private final Handler searchDebounceHandler = new Handler(Looper.getMainLooper());
    private Runnable searchDebounceRunnable;
    private final AtomicInteger filterGeneration = new AtomicInteger(0);

    private static final long SEARCH_DEBOUNCE_MS = 150L;
    private static final String RECENT_SEARCHES_KEY = "recent_searches_v1";
    private static final int MAX_RECENT_SEARCHES = 6;

    private final ActivityResultLauncher<Intent> voiceSearchLauncher =
        registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    ArrayList<String> matches = result.getData()
                        .getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (matches != null && !matches.isEmpty() && searchBox != null) {
                        String spoken = matches.get(0).trim();
                        searchBox.setText(spoken);
                        searchBox.setSelection(spoken.length());
                        saveRecentSearch(spoken);
                        triggerFilter(false);
                    }
                }
            }
        );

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
    private int originalMovePosition = -1;
    private int dragStartPosition = -1;
    private int dragCurrentPosition = -1;
    private boolean isTouchDragging = false;
    private int lastConsumedRearrangeKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    // Multi-step Undo stack (stores ordered URL snapshots)
    private final Deque<List<String>> rearrangeUndoStack = new ArrayDeque<>();

    // Upgraded Rearrange Action Bar views
    private LinearLayout rearrangeBar;
    private TextView rearrangeBanner;
    private TextView btnRearrangeUndo;
    private TextView btnRearrangeJump;
    private TextView btnRearrangeDone;
    private androidx.recyclerview.widget.ItemTouchHelper itemTouchHelper;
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
    private TextView proBadge;

    private FrameLayout epgHeaderLeftContainer;
    private TextView epgHeaderLeftLabel;
    private ProgressBar epgHeaderLeftSpinner;
    private EpgManager.EpgStateListener epgStateListener;
    private EpgGuideAdapter.SyncedHorizontalScrollView epgHeaderScroll;
    private FrameLayout epgRulerFrame;
    private View epgHeaderNowTick;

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

        int nowPx = epgAdapter.getNowOffsetPx(density);

        if (epgHeaderNowTick != null && epgHeaderNowTick.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams tickLp = (FrameLayout.LayoutParams) epgHeaderNowTick.getLayoutParams();
            tickLp.leftMargin = nowPx;
            epgHeaderNowTick.setLayoutParams(tickLp);
        }

        if (epgNowBadge.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) epgNowBadge.getLayoutParams();
            int halfW = (epgNowBadge.getWidth() > 0) ? (epgNowBadge.getWidth() / 2) : (int) (28 * density);
            lp.leftMargin = Math.max(0, nowPx - halfW);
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

    private void checkAndApplyEpgPremiumStatus() {
        if (prefs == null) return;
        boolean userPrefEpg = prefs.getBoolean("epg_guide_layout", false);
        boolean isPremium = TxVerify.isPremium(this);
        boolean shouldBeEpg = userPrefEpg && isPremium;

        if (shouldBeEpg != isEpgGuideMode) {
            isEpgGuideMode = shouldBeEpg;
            if (recyclerView != null) {
                applyLayoutMode();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAndApplyEpgPremiumStatus();
        updateRemapButtonVisibility();
        updatePremiumUI();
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
    protected void onRestart() {
        super.onRestart();
        checkAndApplyEpgPremiumStatus();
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
        isEpgGuideMode = prefs.getBoolean("epg_guide_layout", false) && TxVerify.isPremium(this);

        epgStateListener = this::updateEpgHeaderLoadingState;
        EpgManager.addStateListener(epgStateListener);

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

        proBadge = new TextView(this);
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
        proBadge.setVisibility(TxVerify.isPremium(this) ? View.VISIBLE : View.GONE);

        header.addView(proBadge);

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


        rearrangeBar = createRearrangeActionBar(density);
        root.addView(rearrangeBar);


        root.addView(createSearchSection(density));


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

        emptySearchStateView = new TextView(this);
        emptySearchStateView.setVisibility(View.GONE);
        emptySearchStateView.setTextColor(Color.parseColor("#FFD700"));
        emptySearchStateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        emptySearchStateView.setGravity(Gravity.CENTER);
        emptySearchStateView.setPadding((int) (16 * density), (int) (12 * density), (int) (16 * density), (int) (12 * density));
        emptySearchStateView.setFocusable(true);
        emptySearchStateView.setClickable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            emptySearchStateView.setForeground(getTvFocusBorder(this));
        }
        GradientDrawable emptyBg = new GradientDrawable();
        emptyBg.setColor(Color.parseColor("#1A2336"));
        emptyBg.setCornerRadius(12f * density);
        emptySearchStateView.setBackground(emptyBg);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        emptyLp.setMargins((int) (14 * density), (int) (6 * density), (int) (14 * density), (int) (6 * density));
        emptySearchStateView.setLayoutParams(emptyLp);
        emptySearchStateView.setOnClickListener(v -> {
            if (!searchAllScope) {
                searchAllScope = true;
                updateSearchScopeUi();
                triggerFilter(false);
            } else {
                if (searchBox != null) searchBox.setText("");
            }
        });
        root.addView(emptySearchStateView);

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

        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && searchBox != null && searchBox.hasFocus()) {
                    hideKeyboard(searchBox);
                }
            }
        });

        itemTouchHelper = new androidx.recyclerview.widget.ItemTouchHelper(
            new androidx.recyclerview.widget.ItemTouchHelper.Callback() {

                @Override
                public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder viewHolder) {
                    if (!isRearrangeMode || !selectedPorts.contains("Favorites") || currentSortMode != 0) {
                        return 0;
                    }
                    int dragFlags = (rv.getLayoutManager() instanceof GridLayoutManager)
                        ? (androidx.recyclerview.widget.ItemTouchHelper.UP
                            | androidx.recyclerview.widget.ItemTouchHelper.DOWN
                            | androidx.recyclerview.widget.ItemTouchHelper.LEFT
                            | androidx.recyclerview.widget.ItemTouchHelper.RIGHT)
                        : (androidx.recyclerview.widget.ItemTouchHelper.UP
                            | androidx.recyclerview.widget.ItemTouchHelper.DOWN);
                    return makeMovementFlags(dragFlags, 0);
                }

                @Override
                public boolean isLongPressDragEnabled() {
                    return isRearrangeMode
                        && selectedPorts.contains("Favorites")
                        && currentSortMode == 0
                        && currentSearchQuery.isEmpty()
                        && selectedMovePosition == -1;
                }

                @Override
                public boolean isItemViewSwipeEnabled() {
                    return false;
                }

                @Override
                public boolean onMove(@NonNull RecyclerView rv,
                                      @NonNull RecyclerView.ViewHolder viewHolder,
                                      @NonNull RecyclerView.ViewHolder target) {
                    int from = viewHolder.getBindingAdapterPosition();
                    int to = target.getBindingAdapterPosition();
                    if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION || from == to) {
                        return false;
                    }

                    moveChannelInList(from, to);
                    dragCurrentPosition = to;
                    rv.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    updateRearrangeBanner();
                    return true;
                }

                @Override
                public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}

                @Override
                public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                    super.onSelectedChanged(viewHolder, actionState);
                    if (actionState == androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        int pos = viewHolder.getBindingAdapterPosition();
                        if (pos == RecyclerView.NO_POSITION) return;

                        isTouchDragging = true;
                        dragStartPosition = pos;
                        dragCurrentPosition = pos;
                        pushUndoSnapshot();

                        viewHolder.itemView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        viewHolder.itemView.animate()
                            .scaleX(1.06f)
                            .scaleY(1.06f)
                            .alpha(0.9f)
                            .translationZ(12f * density)
                            .setDuration(120)
                            .start();
                        updateRearrangeBanner();
                    }
                }

                @Override
                public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder viewHolder) {
                    super.clearView(rv, viewHolder);
                    viewHolder.itemView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .translationZ(0f)
                        .setDuration(120)
                        .start();

                    if (isTouchDragging) {
                        isTouchDragging = false;
                        if (dragStartPosition != -1 && dragCurrentPosition != -1 && dragStartPosition != dragCurrentPosition) {
                            saveCustomFavoritesOrder(
                                Math.min(dragStartPosition, dragCurrentPosition),
                                Math.max(dragStartPosition, dragCurrentPosition)
                            );
                        } else if (!rearrangeUndoStack.isEmpty()) {
                            rearrangeUndoStack.pop();
                        }
                        dragStartPosition = -1;
                        dragCurrentPosition = -1;
                        updateRearrangeBanner();
                    }
                }
            });
        itemTouchHelper.attachToRecyclerView(recyclerView);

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


    private boolean isTvOrRemoteMode() {
        return TxUtils.isTVDevice(this) || isTv(this) || isBluetoothRemoteConnected();
    }

    private LinearLayout createRearrangeActionBar(float density) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding((int) (14 * density), (int) (8 * density), (int) (12 * density), (int) (8 * density));

        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor("#1A2236"));
        barBg.setStroke((int) (1.5f * density), Color.parseColor("#FFD700"));
        bar.setBackground(barBg);
        bar.setVisibility(View.GONE);

        rearrangeBanner = new TextView(this);
        rearrangeBanner.setTextColor(Color.parseColor("#FFD700"));
        rearrangeBanner.setTextSize(13.5f);
        rearrangeBanner.setTypeface(null, Typeface.BOLD);
        rearrangeBanner.setMaxLines(2);
        rearrangeBanner.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.rightMargin = (int) (8 * density);
        bar.addView(rearrangeBanner, textLp);

        btnRearrangeJump = createRearrangePillButton("# Jump", "#26324A", Color.WHITE, density);
        btnRearrangeJump.setVisibility(View.GONE);
        btnRearrangeJump.setOnClickListener(v -> showMoveToPositionDialog());
        bar.addView(btnRearrangeJump);

        btnRearrangeUndo = createRearrangePillButton("Undo", "#26324A", Color.WHITE, density);
        btnRearrangeUndo.setVisibility(View.GONE);
        btnRearrangeUndo.setOnClickListener(v -> undoLastRearrange());
        bar.addView(btnRearrangeUndo);

        btnRearrangeDone = createRearrangePillButton("Done", "#FFD700", Color.BLACK, density);
        btnRearrangeDone.setOnClickListener(v -> setRearrangeMode(false));
        bar.addView(btnRearrangeDone);

        updateRearrangeBanner();
        return bar;
    }

    private TextView createRearrangePillButton(String label, String bgHex, int textColor, float density) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(12.5f);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setPadding((int) (12 * density), (int) (6 * density), (int) (12 * density), (int) (6 * density));

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor(bgHex));
        normal.setCornerRadius(16f * density);

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor(bgHex));
        focused.setCornerRadius(16f * density);
        focused.setStroke((int) (2 * density), Color.WHITE);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        btn.setBackground(states);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = (int) (6 * density);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void updateRearrangeBanner() {
        if (rearrangeBanner == null) return;
        boolean isTvInput = isTvOrRemoteMode();

        if (isTouchDragging && dragCurrentPosition >= 0 && dragCurrentPosition < displayList.size()) {
            ChannelModel ch = displayList.get(dragCurrentPosition);
            rearrangeBanner.setText("Moving: " + ch.name + "  →  #" + (dragCurrentPosition + 1));
        } else if (selectedMovePosition >= 0 && selectedMovePosition < displayList.size()) {
            ChannelModel ch = displayList.get(selectedMovePosition);
            if (isTvInput) {
                rearrangeBanner.setText("Moving: " + ch.name + " (#" + (selectedMovePosition + 1)
                    + ")  •  D-Pad: Move  •  CH±: Fast Jump  •  OK: Drop  •  Back: Cancel");
            } else {
                rearrangeBanner.setText("Selected: " + ch.name + " (#" + (selectedMovePosition + 1)
                    + ")  •  Tap destination slot or use # Jump");
            }
        } else {
            if (isTvInput) {
                rearrangeBanner.setText("Reorder Mode  •  Press OK on a channel to pick up  •  Back to finish");
            } else {
                rearrangeBanner.setText("Reorder Mode  •  Hold & drag channels, or tap to swap positions");
            }
        }

        if (btnRearrangeUndo != null) {
            btnRearrangeUndo.setVisibility(rearrangeUndoStack.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (btnRearrangeJump != null) {
            boolean showJump = selectedMovePosition >= 0 && selectedMovePosition < displayList.size();
            btnRearrangeJump.setVisibility(showJump ? View.VISIBLE : View.GONE);
        }
    }

    private void setRearrangeMode(boolean enable) {
        if (enable && (!selectedPorts.contains("Favorites") || currentSortMode != 0)) {
            Toast.makeText(this, "Switch to Favorites (Default sort) to reorder", Toast.LENGTH_SHORT).show();
            return;
        }

        if (enable == isRearrangeMode) return;
        isRearrangeMode = enable;

        if (enable) {
            rearrangeUndoStack.clear();
            selectedMovePosition = -1;
            originalMovePosition = -1;

            // Auto-clear search & reset group filter to "All" so full fav order stays intact
            boolean needsReload = false;
            if (isSearchOpen()) {
                closeSearch(false);
                needsReload = true;
            }
            if (!selectedGroups.contains("All")) {
                selectedGroups.clear();
                selectedGroups.add("All");
                if (groupChipGroup != null) {
                    for (int i = 0; i < groupChipGroup.getChildCount(); i++) {
                        View c = groupChipGroup.getChildAt(i);
                        if (c instanceof Chip) {
                            ((Chip) c).setChecked("All".equals(c.getTag()));
                        }
                    }
                }
                needsReload = true;
            }
            if (needsReload) {
                applyGroupFilter();
            }

            if (rearrangeBar != null) rearrangeBar.setVisibility(View.VISIBLE);
            updateRearrangeBanner();

            // On TV, move focus directly into the list for immediate rearranging
            if (isTvOrRemoteMode() && recyclerView != null && !displayList.isEmpty()) {
                recyclerView.post(() -> {
                    RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(0);
                    if (vh != null) vh.itemView.requestFocus();
                });
            }
        } else {
            if (selectedMovePosition != -1) {
                commitSelectedMove(false);
            }
            selectedMovePosition = -1;
            originalMovePosition = -1;
            isTouchDragging = false;
            if (adapter != null) adapter.setMovingPosition(-1);
            if (rearrangeBar != null) rearrangeBar.setVisibility(View.GONE);
            Toast.makeText(this, "Favorites order saved", Toast.LENGTH_SHORT).show();
        }
    }

    private void pushUndoSnapshot() {
        List<String> snap = new ArrayList<>(displayList.size());
        for (ChannelModel cm : displayList) {
            if (cm.url != null) snap.add(cm.url);
        }
        if (rearrangeUndoStack.size() >= 15) {
            rearrangeUndoStack.removeLast();
        }
        rearrangeUndoStack.push(snap);
    }

    private void undoLastRearrange() {
        if (rearrangeUndoStack.isEmpty()) return;
        if (selectedMovePosition != -1) {
            cancelSelectedMove();
        }
        List<String> prevUrls = rearrangeUndoStack.pop();
        Map<String, Integer> orderMap = new HashMap<>(prevUrls.size());
        for (int i = 0; i < prevUrls.size(); i++) {
            orderMap.put(prevUrls.get(i), i);
        }
        Collections.sort(displayList, (a, b) -> {
            Integer iaObj = orderMap.get(a.url);
            int ia = iaObj != null ? iaObj : Integer.MAX_VALUE;
            Integer ibObj = orderMap.get(b.url);
            int ib = ibObj != null ? ibObj : Integer.MAX_VALUE;
            return Integer.compare(ia, ib);
        });
        RecyclerView.Adapter<?> activeAdapter = getActiveChannelAdapter();
        if (activeAdapter != null) activeAdapter.notifyDataSetChanged();
        saveCustomFavoritesOrder(-1, -1);
        updateRearrangeBanner();
        Toast.makeText(this, "Reverted last move", Toast.LENGTH_SHORT).show();
    }

    private RecyclerView.Adapter<?> getActiveChannelAdapter() {
        return (isEpgGuideMode && epgAdapter != null) ? epgAdapter : adapter;
    }

    private void moveChannelInList(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= displayList.size() || to >= displayList.size()) return;
        ChannelModel moved = displayList.remove(from);
        displayList.add(to, moved);
        RecyclerView.Adapter<?> activeAdapter = getActiveChannelAdapter();
        if (activeAdapter != null) {
            activeAdapter.notifyItemMoved(from, to);
        }
    }

    private void commitSelectedMove(boolean showToast) {
        int droppedPos = selectedMovePosition;
        int origPos = originalMovePosition;
        selectedMovePosition = -1;
        originalMovePosition = -1;

        if (adapter != null) adapter.setMovingPosition(-1);

        if (origPos != -1 && droppedPos != origPos) {
            saveCustomFavoritesOrder(Math.min(origPos, droppedPos), Math.max(origPos, droppedPos));
            if (recyclerView != null) {
                recyclerView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            }
            if (showToast) {
                Toast.makeText(this, "Moved to #" + (droppedPos + 1), Toast.LENGTH_SHORT).show();
            }
        } else if (!rearrangeUndoStack.isEmpty()) {
            // Nothing changed, drop the unused snapshot
            rearrangeUndoStack.pop();
        }

        updateRearrangeBanner();
        if (recyclerView != null && droppedPos >= 0) {
            recyclerView.post(() -> {
                RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(droppedPos);
                if (vh != null) vh.itemView.requestFocus();
            });
        }
    }

    private void cancelSelectedMove() {
        int currentPos = selectedMovePosition;
        int revertPos = originalMovePosition;
        selectedMovePosition = -1;
        originalMovePosition = -1;

        if (currentPos != -1 && revertPos != -1 && currentPos != revertPos) {
            moveChannelInList(currentPos, revertPos);
        }
        if (!rearrangeUndoStack.isEmpty()) {
            rearrangeUndoStack.pop();
        }
        if (adapter != null) adapter.setMovingPosition(-1);
        updateRearrangeBanner();
        Toast.makeText(this, "Move cancelled", Toast.LENGTH_SHORT).show();

        int focusTarget = (revertPos >= 0) ? revertPos : currentPos;
        if (recyclerView != null && focusTarget >= 0) {
            recyclerView.scrollToPosition(focusTarget);
            recyclerView.post(() -> {
                RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(focusTarget);
                if (vh != null) vh.itemView.requestFocus();
            });
        }
    }

    private void showMoveToPositionDialog() {
        if (selectedMovePosition < 0 || selectedMovePosition >= displayList.size()) return;
        ChannelModel ch = displayList.get(selectedMovePosition);
        int total = displayList.size();

        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 to " + total);
        input.setText(String.valueOf(selectedMovePosition + 1));
        input.setSelection(input.getText().length());
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Move \"" + ch.name + "\" to position")
            .setMessage("Enter a slot number between 1 and " + total)
            .setView(input)
            .setPositiveButton("Move", (d, w) -> {
                try {
                    int targetPos = Math.max(0, Math.min(total - 1, Integer.parseInt(input.getText().toString().trim()) - 1));
                    if (targetPos != selectedMovePosition) {
                        int from = selectedMovePosition;
                        moveChannelInList(from, targetPos);
                        selectedMovePosition = targetPos;
                        if (adapter != null) adapter.updateMovingPositionOnly(targetPos);
                    }
                    commitSelectedMove(true);
                    if (recyclerView != null) recyclerView.scrollToPosition(targetPos);
                } catch (NumberFormatException ignored) {}
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Swallow the matching ACTION_UP so OK/BACK doesn't double-trigger onClick or onBackPressed
        if (lastConsumedRearrangeKeyCode != KeyEvent.KEYCODE_UNKNOWN
            && event.getKeyCode() == lastConsumedRearrangeKeyCode) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                lastConsumedRearrangeKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            }
            return true;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_SEARCH) {
            if (!isSearchOpen()) toggleSearch();
            else if (searchBox != null) searchBox.requestFocus();
            return true;
        }

        if (isRearrangeMode && selectedMovePosition != -1 && event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            int spanCount = 1;
            if (recyclerView != null && recyclerView.getLayoutManager() instanceof GridLayoutManager) {
                spanCount = ((GridLayoutManager) recyclerView.getLayoutManager()).getSpanCount();
            }
            int fastJumpStep = isEpgGuideMode ? 8 : Math.max(spanCount * 2, 4);
            int newPos = selectedMovePosition;
            boolean isMoveKey = false;

            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && !isEpgGuideMode) {
                newPos = Math.max(0, selectedMovePosition - 1);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && !isEpgGuideMode) {
                newPos = Math.min(displayList.size() - 1, selectedMovePosition + 1);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                newPos = Math.max(0, selectedMovePosition - spanCount);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                newPos = Math.min(displayList.size() - 1, selectedMovePosition + spanCount);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                || keyCode == KeyEvent.KEYCODE_PAGE_UP
                || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
                newPos = Math.max(0, selectedMovePosition - fastJumpStep);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
                || keyCode == KeyEvent.KEYCODE_PAGE_DOWN
                || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                newPos = Math.min(displayList.size() - 1, selectedMovePosition + fastJumpStep);
                isMoveKey = true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                lastConsumedRearrangeKeyCode = keyCode;
                commitSelectedMove(true);
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_BACK) {
                lastConsumedRearrangeKeyCode = keyCode;
                cancelSelectedMove();
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
                lastConsumedRearrangeKeyCode = keyCode;
                showMoveToPositionDialog();
                return true;
            }

            if (isMoveKey) {
                if (newPos != selectedMovePosition) {
                    int from = selectedMovePosition;
                    moveChannelInList(from, newPos);
                    selectedMovePosition = newPos;
                    if (!isEpgGuideMode && adapter != null) {
                        adapter.updateMovingPositionOnly(newPos);
                    }
                    updateRearrangeBanner();

                    if (recyclerView != null) {
                        recyclerView.scrollToPosition(newPos);
                        final int targetFocusPos = newPos;
                        recyclerView.post(() -> {
                            RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(targetFocusPos);
                            if (vh != null) vh.itemView.requestFocus();
                        });
                    }
                }
                // Always consume movement keys while holding a channel (prevents focus escape at edges!)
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
            && epgAdapter != null
            && !epgAdapter.isPastScrollUnlocked()
            && epgAdapter.isAtPastLockBoundary()
            && isDescendantOf(getCurrentFocus(), recyclerView)) {
            epgAdapter.unlockPastScroll();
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

    private void saveCustomFavoritesOrder(int changedStart, int changedEnd) {
        List<String> visibleUrls = new ArrayList<>(displayList.size());
        Set<String> visibleSet = new HashSet<>(displayList.size());
        for (ChannelModel cm : displayList) {
            if (cm.url != null && visibleSet.add(cm.url)) {
                visibleUrls.add(cm.url);
            }
        }

        // Preserve any existing favorite URLs not currently in displayList
        String existingStr = prefs.getString("fav_order", "");
        if (!existingStr.isEmpty()) {
            for (String url : existingStr.split(",")) {
                if (!url.isEmpty() && visibleSet.add(url)) {
                    visibleUrls.add(url);
                }
            }
        }

        prefs.edit().putString("fav_order", android.text.TextUtils.join(",", visibleUrls)).apply();

        if (selectedPorts.contains("Favorites")) {
            currentPortChannels = new ArrayList<>(displayList);
            PlaylistManager.currentList = currentPortChannels;

            if (prefs.getBoolean("fav_show_numbers", false)) {
                RecyclerView.Adapter<?> activeAdapter = getActiveChannelAdapter();
                if (activeAdapter != null) {
                    if (changedStart >= 0 && changedEnd >= changedStart && changedEnd < displayList.size()) {
                        activeAdapter.notifyItemRangeChanged(changedStart, changedEnd - changedStart + 1);
                    } else {
                        activeAdapter.notifyItemRangeChanged(0, displayList.size());
                    }
                }
            }

            if (isTv(this)) {
                final List<ChannelModel> snapshot = new ArrayList<>(currentPortChannels);
                EXECUTOR.execute(() -> FavoriteChannelsManager.syncFavoritesToHome(this, snapshot));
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

            if (isEpgGuideMode) {
                prefs.edit().putBoolean("epg_guide_layout", false).apply();
                isEpgGuideMode = false;
                applyLayoutMode();
            } else if (recyclerView != null && recyclerView.getLayoutManager() instanceof GridLayoutManager) {
                GridLayoutManager glm = (GridLayoutManager) recyclerView.getLayoutManager();
                int spanCount = newColumns;

                if (newColumns == 0) {
                    int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
                    int itemWidthPx = (int) (120 * getResources().getDisplayMetrics().density);
                    spanCount = Math.max(2, screenWidthPx / itemWidthPx);
                }

                glm.setSpanCount(spanCount);
                if (adapter != null) adapter.notifyItemRangeChanged(0, adapter.getItemCount());
            } else {
                applyLayoutMode();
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

    private Plugin getCurrentActivePlugin() {
        List<Plugin> plugins = PluginStorage.load(this);
        if (plugins == null || plugins.isEmpty()) return null;

        if (selectedPorts != null && !selectedPorts.isEmpty()) {
            for (Plugin p : plugins) {
                if (p == null || (p.tool != null && p.tool)) continue;
                if (selectedPorts.contains(String.valueOf(p.port))) {
                    return p;
                }
            }
        }

        for (Plugin p : plugins) {
            if (p != null && (p.tool == null || !p.tool)) {
                return p;
            }
        }
        return null;
    }

    private void showEpgSettingsDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_hana_epg_settings, null);

        View btnCurrentPluginEpg = dialogView.findViewById(R.id.btn_current_plugin_epg);
        TextView tvCurrentPluginTitle = dialogView.findViewById(R.id.tv_current_plugin_title);
        View btnManagePluginEpg = dialogView.findViewById(R.id.btn_manage_plugin_epg);

        View btnInterval = dialogView.findViewById(R.id.btn_hana_epg_interval);
        TextView tvIntervalLabel = dialogView.findViewById(R.id.tv_hana_epg_interval_label);

        Button btnRefresh = dialogView.findViewById(R.id.btn_refresh_epg_data);
        Button btnClear = dialogView.findViewById(R.id.btn_clear_epg_data);

        Button btnCancel = dialogView.findViewById(R.id.btn_cancel_hana_epg);
        Button btnSave = dialogView.findViewById(R.id.btn_save_hana_epg);

        // 1. Current Active Plugin EPG Setup
        Plugin currentPlugin = getCurrentActivePlugin();
        if (currentPlugin != null && btnCurrentPluginEpg != null) {
            btnCurrentPluginEpg.setVisibility(View.VISIBLE);
            String pluginName = (currentPlugin.title != null ? currentPlugin.title : "Plugin") + " (Port " + currentPlugin.port + ")";
            if (tvCurrentPluginTitle != null) {
                tvCurrentPluginTitle.setText("Current Plugin: " + pluginName);
            }
        } else if (btnCurrentPluginEpg != null) {
            btnCurrentPluginEpg.setVisibility(View.GONE);
        }

        // 2. EPG Update Interval
        final int[] selectedIntervalHours = new int[]{EpgManager.getRefreshIntervalHours(this)};
        final int[] intervalOptionsHours = EpgManager.REFRESH_INTERVAL_OPTIONS_HOURS;
        final String[] intervalOptionsText = new String[]{"2 Hours", "4 Hours", "6 Hours", "12 Hours", "18 Hours", "24 Hours"};

        Runnable updateIntervalText = () -> {
            if (tvIntervalLabel != null) {
                tvIntervalLabel.setText("EPG Refresh Interval: " + selectedIntervalHours[0] + " Hours");
            }
        };
        updateIntervalText.run();

        if (btnInterval != null) {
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
                AlertDialog choiceDialog = choiceBuilder.create();
                choiceDialog.setOnShowListener(dChoice -> {
                    Button negButton = choiceDialog.getButton(DialogInterface.BUTTON_NEGATIVE);
                    if (negButton != null) {
                        negButton.setBackgroundTintList(null);
                        negButton.setBackgroundResource(R.drawable.golden_focus_selector);
                        negButton.setTextColor(Color.WHITE);
                        negButton.setFocusable(true);
                    }
                });
                choiceDialog.show();
            });
        }

        AlertDialog mainDialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                .setView(dialogView)
                .create();

        if (btnCurrentPluginEpg != null && currentPlugin != null) {
            btnCurrentPluginEpg.setOnClickListener(v -> {
                mainDialog.dismiss();
                com.termux.sky.plugins_utils.PluginEpgDialog.show(this, currentPlugin, () -> {
                    if (isEpgGuideMode && epgAdapter != null) {
                        epgAdapter.notifyDataSetChanged();
                    }
                });
            });
        }

        if (btnManagePluginEpg != null) {
            btnManagePluginEpg.setOnClickListener(v -> {
                mainDialog.dismiss();
                showSelectPluginEpgDialog();
            });
        }

        // 4. Refresh EPG Data
        if (btnRefresh != null) {
            btnRefresh.setOnClickListener(v -> {
                Toast.makeText(this, "Refreshing EPG data in background...", Toast.LENGTH_SHORT).show();
                EpgManager.syncEpgIfNeeded(this, true, () -> runOnUiThread(() -> {
                    if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
                    Toast.makeText(this, "EPG Refresh Complete", Toast.LENGTH_SHORT).show();
                }));
                mainDialog.dismiss();
            });
        }

        // 5. Clear EPG Data
        if (btnClear != null) {
            btnClear.setOnClickListener(v -> {
                EpgManager.clearCache(this);
                if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
                Toast.makeText(this, "EPG Cache Cleared", Toast.LENGTH_SHORT).show();
                mainDialog.dismiss();
            });
        }

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> mainDialog.dismiss());
        }

        if (btnSave != null) {
            btnSave.setOnClickListener(v -> {
                EpgManager.setRefreshIntervalHours(this, selectedIntervalHours[0]);
                mainDialog.dismiss();
            });
        }

        mainDialog.show();

        // Initial Focus
        if (btnCurrentPluginEpg != null && btnCurrentPluginEpg.getVisibility() == View.VISIBLE) {
            btnCurrentPluginEpg.requestFocus();
        } else if (btnManagePluginEpg != null) {
            btnManagePluginEpg.requestFocus();
        }
    }

    private void showPopupMenu(View view) {
        Context wrapper = new ContextThemeWrapper(this, R.style.PopupMenuDarkTheme);
        PopupMenu popup = new PopupMenu(wrapper, view);
        popup.getMenuInflater().inflate(R.menu.hana_menu, popup.getMenu());

        TxUtils.setupActivatePremiumMenuItem(this, popup.getMenu());
        TxUtils.forceShowPopupMenuIcons(popup);

        boolean isFavoritesActive = selectedPorts.contains("Favorites");

        // 1. Playback Controls State
        MenuItem autoPlayItem = popup.getMenu().findItem(R.id.menu_auto_play);
        if (autoPlayItem != null) {
            autoPlayItem.setChecked(prefs.getBoolean("auto_launch_channel", false));
        }

        MenuItem toggleLayoutItem = popup.getMenu().findItem(R.id.menu_toggle_layout);
        if (toggleLayoutItem != null) {
            if (isEpgGuideMode) {
                toggleLayoutItem.setTitle("Switch to Grid Layout");
                toggleLayoutItem.setIcon(R.drawable.tx_grid);
            } else {
                toggleLayoutItem.setTitle("Switch to EPG Layout");
                toggleLayoutItem.setIcon(R.drawable.tx_epg);
            }
        }

        MenuItem gridSettingsItem = popup.getMenu().findItem(R.id.menu_grid_settings);
        if (gridSettingsItem != null) {
            gridSettingsItem.setVisible(!isEpgGuideMode);
        }

        MenuItem pipItem = popup.getMenu().findItem(R.id.menu_pip_toggle);
        if (pipItem != null) {
            if (!isPipSupported()) {
                pipItem.setVisible(false);
            } else {
                pipItem.setVisible(true);
                pipItem.setChecked(prefs.getBoolean("enable_pip", true));
            }
        }

        // 2. Sort Submenu Checked State
        MenuItem sortDefaultItem = popup.getMenu().findItem(R.id.menu_sort_default);
        if (sortDefaultItem != null) sortDefaultItem.setChecked(currentSortMode == 0);

        MenuItem sortNameItem = popup.getMenu().findItem(R.id.menu_sort_name);
        if (sortNameItem != null) sortNameItem.setChecked(currentSortMode == 1);

        MenuItem sortNumberItem = popup.getMenu().findItem(R.id.menu_sort_number);
        if (sortNumberItem != null) sortNumberItem.setChecked(currentSortMode == 2);

        // 3. Favorites Section (Contextual Visibility)
        MenuItem rearrangeFavItem = popup.getMenu().findItem(R.id.menu_rearrange_fav);
        if (rearrangeFavItem != null) {
            rearrangeFavItem.setVisible(isFavoritesActive && currentSortMode == 0);
            rearrangeFavItem.setChecked(isRearrangeMode);
        }

        MenuItem favNumbersItem = popup.getMenu().findItem(R.id.menu_fav_numbers);
        if (favNumbersItem != null) {
            favNumbersItem.setVisible(isFavoritesActive);
        }

        MenuItem exportFavItem = popup.getMenu().findItem(R.id.menu_export_fav);
        if (exportFavItem != null) {
            exportFavItem.setVisible(isFavoritesActive);
        }

        MenuItem clearFavItem = popup.getMenu().findItem(R.id.menu_clear_fav);
        if (clearFavItem != null) {
            clearFavItem.setVisible(isFavoritesActive);
        }

        // 4. Click Listener
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();

            if (id == R.id.menu_activate_premium) {
                TxUtils.showPremiumDialog(HanaPlayerActivity.this);
                return true;
            }

            if (id == R.id.menu_auto_play) {
                boolean newState = !item.isChecked();
                item.setChecked(newState);
                prefs.edit().putBoolean("auto_launch_channel", newState).apply();
                Toast.makeText(this, "Auto-Play: " + (newState ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                return true;

            } else if (id == R.id.menu_toggle_layout) {
                if (isEpgGuideMode) {
                    prefs.edit().putBoolean("epg_guide_layout", false).apply();
                    isEpgGuideMode = false;
                    applyLayoutMode();
                    Toast.makeText(this, "Grid Layout ON", Toast.LENGTH_SHORT).show();
                } else {
                    if (TxVerify.isPremium(this)) {
                        prefs.edit().putBoolean("epg_guide_layout", true).apply();
                        isEpgGuideMode = true;
                        applyLayoutMode();
                        EpgManager.syncEpgIfNeeded(this, false, () -> runOnUiThread(() -> {
                            if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
                        }));
                        Toast.makeText(this, "EPG Guide Layout ON", Toast.LENGTH_SHORT).show();
                    } else {
                        TxUtils.showPremiumDialog(HanaPlayerActivity.this);
                    }
                }
                return true;

            } else if (id == R.id.menu_pip_toggle) {
                boolean newState = !item.isChecked();
                item.setChecked(newState);
                prefs.edit().putBoolean("enable_pip", newState).apply();
                Toast.makeText(this, "Picture-in-Picture: " + (newState ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                return true;

            } else if (id == R.id.menu_grid_settings) {
                showGridDialog();
                return true;

            } else if (id == R.id.menu_epg_settings) {
                showEpgSettingsDialog();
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

            } else if (id == R.id.menu_refetch_all) {
                refetchAllPluginsWithFavorites();
                return true;

            } else if (id == R.id.menu_rearrange_fav) {
                setRearrangeMode(!isRearrangeMode);
                return true;

            } else if (id == R.id.menu_fav_numbers) {
                showFavNumbersDialog();
                return true;

            } else if (id == R.id.menu_export_fav) {
                exportFavoritesToM3U();
                return true;

            } else if (id == R.id.menu_clear_fav) {
                clearAllFavorites();
                return true;

            } else if (id == R.id.menu_remote_remap) {
                showButtonRemappingDialog();
                return true;

            } else if (id == R.id.menu_settings) {
                Intent intent = new Intent(HanaPlayerActivity.this, TxSettingsActivity.class);
                startActivity(intent);
                return true;
            }

            return false;
        });

        popup.show();
        TxUtils.applyPopupMenuDividers(this, popup);
    }

    private void applyLayoutMode() {
        float density = getResources().getDisplayMetrics().density;
        if (isEpgGuideMode) {
            recyclerView.setItemViewCacheSize(4);
            recyclerView.getRecycledViewPool().setMaxRecycledViews(0, 16);
            recyclerView.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this) {
                @Override
                protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] extraLayoutSpace) {
                    int oneRow = (int) (EpgGuideAdapter.ROW_HEIGHT_DP * density);
                    extraLayoutSpace[0] = oneRow;
                    extraLayoutSpace[1] = oneRow;
                }

                @Override
                public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                    if (direction == View.FOCUS_DOWN) {
                        View row = findContainingItemView(focused);
                        if (row != null) {
                            int pos = getPosition(row);
                            if (pos >= getItemCount() - 1) {
                                return focused;
                            }
                        }
                    }
                    return super.onInterceptFocusSearch(focused, direction);
                }
            });
            recyclerView.setAdapter(epgAdapter);
            if (epgHeaderBar != null) epgHeaderBar.setVisibility(View.VISIBLE);
            updateEpgHeaderLoadingState(EpgManager.isSyncing());
            epgAdapter.refreshTimelineBounds();
            refreshEpgHeader(density);
            epgAdapter.updateList(displayList);
            recyclerView.post(() -> {
                epgAdapter.resetToNow(density);
                updateEpgNowBadge(density);
            });
        } else {
            if (epgHeaderBar != null) epgHeaderBar.setVisibility(View.GONE);
            if (recyclerView != null) {
                recyclerView.setItemViewCacheSize(30);

                int savedColumns = prefs != null ? prefs.getInt("grid_columns", 0) : 0;
                int spanCount;
                if (savedColumns > 0) {
                    spanCount = savedColumns;
                } else {
                    int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
                    int itemWidthPx = (int) (120 * density);
                    spanCount = Math.max(2, screenWidthPx / itemWidthPx);
                }

                GridLayoutManager gridLayoutManager = new GridLayoutManager(this, spanCount);
                recyclerView.setLayoutManager(gridLayoutManager);
                if (adapter != null) {
                    adapter.updateList(displayList);
                    recyclerView.setAdapter(adapter);
                    adapter.notifyDataSetChanged();
                }
            }
        }
    }

    private void updateEpgHeaderLoadingState(boolean isSyncing) {
        runOnUiThread(() -> {
            if (epgHeaderLeftSpinner != null && epgHeaderLeftLabel != null) {
                if (isSyncing) {
                    epgHeaderLeftSpinner.setVisibility(View.VISIBLE);
                    epgHeaderLeftLabel.setVisibility(View.GONE);
                } else {
                    epgHeaderLeftSpinner.setVisibility(View.GONE);
                    epgHeaderLeftLabel.setVisibility(View.VISIBLE);
                }
            }
        });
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

        epgHeaderLeftContainer = new FrameLayout(this);
        epgHeaderLeftContainer.setLayoutParams(new LinearLayout.LayoutParams(
            (int) (epgAdapter.getActiveLeftColumnDp() * density),
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        epgHeaderLeftLabel = new TextView(this);
        epgHeaderLeftLabel.setText("Guide");
        epgHeaderLeftLabel.setTextColor(Color.parseColor("#9BA6BC"));
        epgHeaderLeftLabel.setTextSize(13);
        epgHeaderLeftLabel.setTypeface(null, Typeface.BOLD);
        epgHeaderLeftLabel.setGravity(Gravity.CENTER);
        epgHeaderLeftLabel.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        epgHeaderLeftContainer.addView(epgHeaderLeftLabel);

        epgHeaderLeftSpinner = new ProgressBar(this);
        epgHeaderLeftSpinner.setIndeterminate(true);
        if (epgHeaderLeftSpinner.getIndeterminateDrawable() != null) {
            epgHeaderLeftSpinner.getIndeterminateDrawable().setTint(Color.parseColor("#FFD700"));
        }
        int spinnerSize = (int) (18 * density);
        FrameLayout.LayoutParams spinnerLp = new FrameLayout.LayoutParams(spinnerSize, spinnerSize);
        spinnerLp.gravity = Gravity.CENTER;
        epgHeaderLeftSpinner.setLayoutParams(spinnerLp);

        boolean syncing = EpgManager.isSyncing();
        epgHeaderLeftSpinner.setVisibility(syncing ? View.VISIBLE : View.GONE);
        epgHeaderLeftLabel.setVisibility(syncing ? View.GONE : View.VISIBLE);

        epgHeaderLeftContainer.addView(epgHeaderLeftSpinner);

        bar.addView(epgHeaderLeftContainer);

        epgHeaderScroll = new EpgGuideAdapter.SyncedHorizontalScrollView(this);
        epgHeaderScroll.setFocusable(false);
        epgHeaderScroll.setFocusableInTouchMode(false);
        epgHeaderScroll.setHorizontalScrollBarEnabled(false);
        epgHeaderScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        epgHeaderScroll.setLayoutParams(new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
        ));

        epgRulerFrame = new FrameLayout(this);
        epgHeaderScroll.addView(epgRulerFrame);
        epgAdapter.attachHeaderScroller(epgHeaderScroll);
        bar.addView(epgHeaderScroll);

        refreshEpgHeader(density);
        return bar;
    }

    private void syncEpgHeaderLeftColumnWidth(float density) {
        if ((epgHeaderLeftContainer == null && epgHeaderLeftLabel == null) || epgAdapter == null) return;
        View target = epgHeaderLeftContainer != null ? epgHeaderLeftContainer : epgHeaderLeftLabel;
        ViewGroup.LayoutParams glp = target.getLayoutParams();
        int newWidth = (int) (epgAdapter.getActiveLeftColumnDp() * density);
        if (glp.width != newWidth) {
            glp.width = newWidth;
            target.setLayoutParams(glp);
        }
    }

    private void refreshEpgHeader(float density) {
        if (epgRulerFrame == null || epgAdapter == null) return;
        syncEpgHeaderLeftColumnWidth(density);

        long startMs = epgAdapter.getTimelineStartMs();
        long endMs = epgAdapter.getTimelineEndMs();
        int totalWidthPx = epgAdapter.getTimelineWidthPx(density);

        epgRulerFrame.removeAllViews();
        epgRulerFrame.setLayoutParams(new FrameLayout.LayoutParams(
            totalWidthPx, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault());
        long slotMs = 30L * 60 * 1000;
        for (long t = startMs; t < endMs; t += slotMs) {
            int leftPx = epgAdapter.timeToPx(t, density);
            TextView tick = new TextView(this);
            tick.setText(sdf.format(new java.util.Date(t)));
            tick.setTextColor(Color.parseColor("#9BA6BC"));
            tick.setTextSize(12);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.leftMargin = leftPx + (int) (4 * density);
            lp.gravity = Gravity.CENTER_VERTICAL;
            epgRulerFrame.addView(tick, lp);
        }

        epgHeaderNowTick = new View(this);
        epgHeaderNowTick.setBackgroundColor(Color.parseColor("#FFD700"));
        FrameLayout.LayoutParams tickLp = new FrameLayout.LayoutParams(
            (int) (2 * density),
            (int) (6 * density)
        );
        tickLp.leftMargin = epgAdapter.getNowOffsetPx(density);
        tickLp.gravity = Gravity.BOTTOM;
        epgRulerFrame.addView(epgHeaderNowTick, tickLp);

        epgNowBadge = new TextView(this);
        epgNowBadge.setText(sdf.format(new java.util.Date()));
        epgNowBadge.setTextColor(Color.BLACK);
        epgNowBadge.setTextSize(12);
        epgNowBadge.setTypeface(null, Typeface.BOLD);
        epgNowBadge.setPadding((int) (8 * density), (int) (2 * density), (int) (8 * density), (int) (2 * density));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#FFB74D"));
        badgeBg.setCornerRadius(6f * density);
        epgNowBadge.setBackground(badgeBg);

        FrameLayout.LayoutParams nowLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        nowLp.leftMargin = Math.max(0, epgAdapter.getNowOffsetPx(density) - (int) (28 * density));
        nowLp.gravity = Gravity.CENTER_VERTICAL;
        epgRulerFrame.addView(epgNowBadge, nowLp);

        epgNowBadge.post(() -> updateEpgNowBadge(density));
        if (epgHeaderScroll != null) {
            epgHeaderScroll.syncScrollTo(epgAdapter.getCurrentScrollX());
        }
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
            if (epgAdapter != null) {
                epgAdapter.setFavNumberConfig(selectedPorts.contains("Favorites"), show, startVal);
                syncEpgHeaderLeftColumnWidth(density);
            }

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
                    ChannelDatabaseHelper.getInstance(this).clearAllFavorites();
                    M3UParser.clearMemoryCache();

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
        if (mode != 0 && isRearrangeMode) {
            setRearrangeMode(false);
        }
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
                setRearrangeMode(false);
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
        synchronized (cacheLock) {
            if (allChannelsCache == null && staticChannelsCache != null && !staticChannelsCache.isEmpty()) {
                allChannelsCache = new ArrayList<>(staticChannelsCache);
            }
        }

        if (allChannelsCache != null && !allChannelsCache.isEmpty()) {
            List<ChannelModel> snapshot;
            Set<String> portsWithData = new HashSet<>();
            synchronized (cacheLock) {
                snapshot = new ArrayList<>(allChannelsCache);
                for (ChannelModel cm : snapshot) {
                    if (cm.originPort != null) portsWithData.add(cm.originPort);
                }
            }
            renderTabData(snapshot, portsWithData);

            List<Plugin> plugins = PluginStorage.load(this);
            if (plugins != null) {
                List<Plugin> missingPlugins = new ArrayList<>();
                for (Plugin p : plugins) {
                    if (p == null || (p.tool != null && p.tool)) continue;
                    String portStr = String.valueOf(p.port);
                    if (!portsWithData.contains(portStr) && !M3UParser.existsInPrefs(this, portStr)) {
                        missingPlugins.add(p);
                    }
                }
                if (!missingPlugins.isEmpty() && !isFetchingMissingInBg) {
                    fetchMissingPluginsInBackground(missingPlugins, portsWithData);
                }
            }
            return;
        }

        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
        if (recyclerView != null) recyclerView.setVisibility(View.GONE);

        EXECUTOR.execute(() -> {
            Set<String> portsWithData = new HashSet<>();
            List<Plugin> missingPlugins = new ArrayList<>();
            List<ChannelModel> snapshot;

            synchronized (cacheLock) {
                if (allChannelsCache == null || allChannelsCache.isEmpty()) {
                    allChannelsCache = new ArrayList<>();
                    List<Plugin> plugins = PluginStorage.load(this);

                    for (Plugin p : plugins) {
                        if (p == null || (p.tool != null && p.tool)) continue;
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

            if (!missingPlugins.isEmpty() && !isFetchingMissingInBg) {
                fetchMissingPluginsInBackground(missingPlugins, portsWithData);
            }
        });
    }

    private void fetchMissingPluginsInBackground(List<Plugin> missingPlugins, Set<String> portsWithData) {
        isFetchingMissingInBg = true;
        EXECUTOR.execute(() -> {
            try {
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
                            } else {
                                allChannelsCache = new ArrayList<>(channels);
                            }
                            staticChannelsCache = new ArrayList<>(allChannelsCache);
                        }
                        portsWithData.add(portStr);
                    }
                }
            } finally {
                isFetchingMissingInBg = false;
                List<ChannelModel> updatedSnapshot;
                synchronized (cacheLock) {
                    updatedSnapshot = new ArrayList<>(allChannelsCache != null ? allChannelsCache : Collections.emptyList());
                }
                renderTabData(updatedSnapshot, portsWithData);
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
        final boolean isMasterEmpty = masterList.isEmpty();

        new Handler(Looper.getMainLooper()).post(() -> {
            boolean isDataLoading = isFetchingMissingInBg || (allChannelsCache == null);
            if (isMasterEmpty && isDataLoading) {
                if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
                if (recyclerView != null) recyclerView.setVisibility(View.GONE);
            } else {
                if (loadingView != null) loadingView.setVisibility(View.GONE);
                if (recyclerView != null) recyclerView.setVisibility(View.VISIBLE);
            }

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
                String tag = (String) chip.getTag();

                if (tag != null && !"All".equals(tag) && !"Favorites".equals(tag) && !"Recents".equals(tag)) {
                    boolean isSelected = selectedPorts.contains(tag);
                    boolean hasData = portsWithData != null && portsWithData.contains(tag);
                    if (!hasData && !isSelected && portsWithData != null && !portsWithData.isEmpty()) {
                        chip.setVisibility(View.GONE);
                    } else {
                        chip.setVisibility(View.VISIBLE);
                    }
                } else {
                    chip.setVisibility(View.VISIBLE);
                }

                if (chip.getVisibility() == View.VISIBLE && tag != null && selectedPorts.contains(tag)) {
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

    private View createSearchSection(float density) {
        searchWrapper = new LinearLayout(this);
        searchWrapper.setOrientation(LinearLayout.VERTICAL);
        searchWrapper.setVisibility(View.GONE);
        LinearLayout.LayoutParams wrapperLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        wrapperLp.setMargins((int) (14 * density), (int) (6 * density), (int) (14 * density), (int) (8 * density));
        searchWrapper.setLayoutParams(wrapperLp);

        // 1. Pill container (holds icon, input, count badge, scope pill, clear, voice)
        searchInputPill = new LinearLayout(this);
        searchInputPill.setOrientation(LinearLayout.HORIZONTAL);
        searchInputPill.setGravity(Gravity.CENTER_VERTICAL);
        searchInputPill.setPadding((int) (12 * density), (int) (4 * density), (int) (8 * density), (int) (4 * density));
        updateSearchPillBorder(false, density);

        ImageView leadingIcon = new ImageView(this);
        leadingIcon.setImageResource(R.drawable.tx_search);
        leadingIcon.setColorFilter(Color.parseColor("#9BA6BC"));
        int iconPx = (int) (20 * density);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        iconLp.rightMargin = (int) (8 * density);
        searchInputPill.addView(leadingIcon, iconLp);

        searchBox = new EditText(this);
        searchBox.setId(View.generateViewId());
        searchBox.setHint("Search channels, groups, or #...");
        searchBox.setHintTextColor(Color.parseColor("#8B96AC"));
        searchBox.setTextColor(Color.WHITE);
        searchBox.setSingleLine(true);
        searchBox.setBackground(null);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        searchBox.setPadding((int) (4 * density), (int) (10 * density), (int) (6 * density), (int) (10 * density));
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        searchInputPill.addView(searchBox, editLp);

        // Live result counter
        searchCountBadge = new TextView(this);
        searchCountBadge.setTextColor(Color.parseColor("#FFD700"));
        searchCountBadge.setTextSize(12f);
        searchCountBadge.setTypeface(null, Typeface.BOLD);
        searchCountBadge.setPadding((int) (6 * density), 0, (int) (6 * density), 0);
        searchCountBadge.setVisibility(View.GONE);
        searchInputPill.addView(searchCountBadge);

        // Scope toggle pill (Current Tab vs All Channels)
        btnSearchScope = createRearrangePillButton("Tab", "#26324A", Color.WHITE, density);
        btnSearchScope.setOnClickListener(v -> {
            searchAllScope = !searchAllScope;
            updateSearchScopeUi();
            triggerFilter(false);
        });
        searchInputPill.addView(btnSearchScope);

        // Clear button
        btnSearchClear = new ImageButton(this);
        btnSearchClear.setImageResource(R.drawable.tx_cancel_r);
        btnSearchClear.setColorFilter(Color.parseColor("#CCCCCC"));
        btnSearchClear.setBackgroundResource(R.drawable.img_btn_selector);
        btnSearchClear.setVisibility(View.GONE);
        int btnPx = (int) (38 * density);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(btnPx, btnPx);
        btnLp.leftMargin = (int) (4 * density);
        btnSearchClear.setLayoutParams(btnLp);
        btnSearchClear.setOnClickListener(v -> {
            searchBox.setText("");
            searchBox.requestFocus();
        });
        searchInputPill.addView(btnSearchClear);

        // Voice search button (only visible if speech recognizer exists on device)
        btnVoiceSearch = new ImageButton(this);
        btnVoiceSearch.setImageResource(R.drawable.tx_mic);
        btnVoiceSearch.setColorFilter(Color.WHITE);
        btnVoiceSearch.setBackgroundResource(R.drawable.img_btn_selector);
        btnVoiceSearch.setLayoutParams(btnLp);
        btnVoiceSearch.setVisibility(isVoiceSearchAvailable() ? View.VISIBLE : View.GONE);
        btnVoiceSearch.setOnClickListener(v -> launchVoiceSearch());
        searchInputPill.addView(btnVoiceSearch);

        searchWrapper.addView(searchInputPill);

        // 2. Recent search chips row (shown when query is empty)
        recentSearchScroll = new HorizontalScrollView(this);
        recentSearchScroll.setHorizontalScrollBarEnabled(false);
        recentSearchScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        recentSearchScroll.setPadding(0, (int) (6 * density), 0, 0);
        recentSearchScroll.setVisibility(View.GONE);

        recentSearchChipGroup = new ChipGroup(this);
        recentSearchChipGroup.setSingleLine(true);
        recentSearchChipGroup.setChipSpacingHorizontal((int) (8 * density));
        recentSearchScroll.addView(recentSearchChipGroup);
        searchWrapper.addView(recentSearchScroll);

        // Listeners for dual-device behavior
        searchBox.setOnFocusChangeListener((v, hasFocus) -> {
            updateSearchPillBorder(hasFocus, density);
            if (!hasFocus) {
                hideKeyboard(searchBox);
            }
        });

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentSearchQuery = s.toString();
                boolean hasText = !currentSearchQuery.trim().isEmpty();
                btnSearchClear.setVisibility(hasText ? View.VISIBLE : View.GONE);
                updateRecentSearchRowVisibility();
                triggerFilter(hasText); // instant on clear, debounced while typing
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH
                || actionId == EditorInfo.IME_ACTION_DONE
                || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN);
            if (isSearchAction) {
                saveRecentSearch(currentSearchQuery);
                hideKeyboard(searchBox);
                focusFirstSearchResult();
                return true;
            }
            return false;
        });

        searchBox.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                hideKeyboard(searchBox);
                if (recentSearchScroll.getVisibility() == View.VISIBLE && recentSearchChipGroup.getChildCount() > 0) {
                    recentSearchChipGroup.getChildAt(0).requestFocus();
                    return true;
                }
                return focusFirstSearchResult();
            }
            return false;
        });

        return searchWrapper;
    }

    private void updateSearchPillBorder(boolean focused, float density) {
        if (searchInputPill == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E2738"));
        bg.setCornerRadius(24f * density);
        bg.setStroke(
            (int) ((focused ? 2f : 1f) * density),
            Color.parseColor(focused ? "#FFD700" : "#2D3A54")
        );
        searchInputPill.setBackground(bg);
    }

    private void updateSearchScopeUi() {
        if (btnSearchScope == null) return;
        btnSearchScope.setText(searchAllScope ? "All" : "Tab");
        btnSearchScope.setTextColor(searchAllScope ? Color.BLACK : Color.WHITE);
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor(searchAllScope ? "#FFD700" : "#26324A"));
        normal.setCornerRadius(16f * density);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor(searchAllScope ? "#FFD700" : "#26324A"));
        focused.setCornerRadius(16f * density);
        focused.setStroke((int) (2 * density), Color.WHITE);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        btnSearchScope.setBackground(states);
    }

    private void applyGroupFilter() {
        triggerFilter(false);
    }

    private void triggerFilter(boolean debounce) {
        if (searchDebounceRunnable != null) {
            searchDebounceHandler.removeCallbacks(searchDebounceRunnable);
        }
        searchDebounceRunnable = this::runFilterAsync;
        if (debounce) {
            searchDebounceHandler.postDelayed(searchDebounceRunnable, SEARCH_DEBOUNCE_MS);
        } else {
            searchDebounceRunnable.run();
        }
    }

    private void runFilterAsync() {
        final int gen = filterGeneration.incrementAndGet();
        final String rawQuery = currentSearchQuery != null ? currentSearchQuery.trim().toLowerCase(Locale.ROOT) : "";
        final String[] tokens = rawQuery.isEmpty() ? new String[0] : rawQuery.split("\\s+");

        final boolean useGlobalScope = searchAllScope && !rawQuery.isEmpty() && allChannelsCache != null;
        final List<ChannelModel> sourceSnapshot;
        synchronized (cacheLock) {
            List<ChannelModel> src = useGlobalScope ? allChannelsCache : currentPortChannels;
            sourceSnapshot = (src != null) ? new ArrayList<>(src) : Collections.emptyList();
        }
        final Set<String> groupsSnapshot = new HashSet<>(selectedGroups);
        final Set<String> langsSnapshot = new HashSet<>(prefs.getStringSet("5006_langs", Collections.emptySet()));
        final boolean isFavTab = selectedPorts.contains("Favorites") && !useGlobalScope;

        EXECUTOR.execute(() -> {
            List<ChannelModel> filtered = new ArrayList<>();
            Map<ChannelModel, Integer> scores = (tokens.length > 0) ? new HashMap<>() : null;

            for (ChannelModel cm : sourceSnapshot) {
                if (filterGeneration.get() != gen) return; // Stale query, abort immediately

                if (!useGlobalScope) {
                    boolean matchesGroup = groupsSnapshot.contains("All")
                        || (cm.group != null && groupsSnapshot.contains(cm.group.trim()));
                    if (!matchesGroup) continue;

                    if ("5006".equals(cm.originPort) && !langsSnapshot.isEmpty()) {
                        if (cm.language == null || !langsSnapshot.contains(cm.language.trim())) continue;
                    }
                }

                if (tokens.length > 0) {
                    int score = computeSearchScore(cm, rawQuery, tokens);
                    if (score <= 0) continue;
                    scores.put(cm, score);
                }
                filtered.add(cm);
            }

            if (filterGeneration.get() != gen) return;

            // Sort by relevance when searching; otherwise use user's selected sort mode
            if (tokens.length > 0) {
                final Map<ChannelModel, Integer> scoreMap = scores;
                Collections.sort(filtered, (a, b) -> {
                    Integer saObj = scoreMap.get(a);
                    Integer sbObj = scoreMap.get(b);
                    int sa = saObj != null ? saObj : 0;
                    int sb = sbObj != null ? sbObj : 0;
                    if (sa != sb) return Integer.compare(sb, sa);
                    String na = a.name != null ? a.name : "";
                    String nb = b.name != null ? b.name : "";
                    return na.compareToIgnoreCase(nb);
                });
            } else {
                applySort(filtered);
            }

            runOnUiThread(() -> {
                if (filterGeneration.get() != gen || isFinishing() || isDestroyed()) return;

                displayList.clear();
                displayList.addAll(filtered);

                boolean showFavNums = prefs.getBoolean("fav_show_numbers", false);
                String favStart = prefs.getString("fav_start_number", "001");

                adapter.setFavNumberConfig(isFavTab, showFavNums, favStart, false);
                adapter.updateList(displayList);

                if (epgAdapter != null) {
                    epgAdapter.setFavNumberConfig(isFavTab, showFavNums, favStart, false);
                    syncEpgHeaderLeftColumnWidth(getResources().getDisplayMetrics().density);
                    epgAdapter.updateList(displayList);
                    if (isEpgGuideMode && recyclerView != null && rawQuery.isEmpty()) {
                        epgAdapter.resetToNow(getResources().getDisplayMetrics().density);
                    }
                }

                if (recyclerView != null && !displayList.isEmpty() && !rawQuery.isEmpty()) {
                    recyclerView.scrollToPosition(0);
                }

                updateSearchFeedbackUi(rawQuery, displayList.size(), useGlobalScope);
            });
        });
    }

    private int computeSearchScore(ChannelModel cm, String fullQuery, String[] tokens) {
        String name = cm.name != null ? cm.name.toLowerCase(Locale.ROOT) : "";
        String group = cm.group != null ? cm.group.toLowerCase(Locale.ROOT) : "";
        String id = cm.id != null ? cm.id.toLowerCase(Locale.ROOT) : "";

        int score = 0;
        if (name.equals(fullQuery)) score += 100;
        else if (name.startsWith(fullQuery)) score += 60;

        for (String token : tokens) {
            int idx = name.indexOf(token);
            if (idx == 0) {
                score += 35;
            } else if (idx > 0) {
                char prev = name.charAt(idx - 1);
                score += (prev == ' ' || prev == '-' || prev == '_' || prev == '|') ? 30 : 15;
            } else if (group.contains(token) || id.contains(token)) {
                score += 5;
            } else {
                return 0; // All tokens must match somewhere
            }
        }
        return score;
    }

    private boolean isSearchOpen() {
        return searchWrapper != null && searchWrapper.getVisibility() == View.VISIBLE;
    }

    private void toggleSearch() {
        if (isRearrangeMode) setRearrangeMode(false);
        if (isSearchOpen()) {
            closeSearch(true);
        } else {
            if (searchWrapper != null) {
                searchWrapper.setVisibility(View.VISIBLE);
                refreshRecentSearchChips();
                updateRecentSearchRowVisibility();
                searchBox.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        }
    }

    private void closeSearch(boolean returnFocusToButton) {
        if (!isSearchOpen()) return;
        hideKeyboard(searchBox);
        searchAllScope = false;
        updateSearchScopeUi();
        if (searchBox != null && searchBox.length() > 0) {
            searchBox.setText("");
        } else {
            triggerFilter(false);
        }
        if (searchWrapper != null) searchWrapper.setVisibility(View.GONE);
        if (emptySearchStateView != null) emptySearchStateView.setVisibility(View.GONE);
        if (returnFocusToButton && btnSearch != null) {
            btnSearch.requestFocus();
        }
    }

    private void hideKeyboard(View view) {
        if (view == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private boolean focusFirstSearchResult() {
        if (recyclerView == null || displayList.isEmpty()) return false;
        recyclerView.scrollToPosition(0);
        recyclerView.post(() -> {
            RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
        });
        return true;
    }

    private void updateSearchFeedbackUi(String query, int resultCount, boolean isGlobal) {
        boolean searching = !query.isEmpty();
        if (searchCountBadge != null) {
            searchCountBadge.setVisibility(searching ? View.VISIBLE : View.GONE);
            if (searching) searchCountBadge.setText(String.valueOf(resultCount));
        }
        if (emptySearchStateView != null) {
            if (searching && resultCount == 0) {
                emptySearchStateView.setVisibility(View.VISIBLE);
                emptySearchStateView.setText(isGlobal
                    ? "No channels match \"" + query + "\"  •  Tap/OK to clear"
                    : "No match in current tab  •  Tap/OK to search ALL channels");
            } else {
                emptySearchStateView.setVisibility(View.GONE);
            }
        }
    }

    private boolean isVoiceSearchAvailable() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        return intent.resolveActivity(getPackageManager()) != null;
    }

    private void launchVoiceSearch() {
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak channel name...");
            voiceSearchLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Voice search unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveRecentSearch(String raw) {
        if (raw == null) return;
        String q = raw.trim();
        if (q.length() < 2) return;

        List<String> recents = loadRecentSearches();
        recents.removeIf(item -> item.equalsIgnoreCase(q));
        recents.add(0, q);
        if (recents.size() > MAX_RECENT_SEARCHES) {
            recents = new ArrayList<>(recents.subList(0, MAX_RECENT_SEARCHES));
        }
        prefs.edit().putString(RECENT_SEARCHES_KEY, TextUtils.join("\u001F", recents)).apply();
        refreshRecentSearchChips();
    }

    private List<String> loadRecentSearches() {
        String saved = prefs.getString(RECENT_SEARCHES_KEY, "");
        List<String> list = new ArrayList<>();
        if (!saved.isEmpty()) {
            for (String s : saved.split("\u001F")) {
                if (!s.trim().isEmpty()) list.add(s.trim());
            }
        }
        return list;
    }

    private void refreshRecentSearchChips() {
        if (recentSearchChipGroup == null) return;
        recentSearchChipGroup.removeAllViews();
        float density = getResources().getDisplayMetrics().density;

        for (String term : loadRecentSearches()) {
            Chip chip = new Chip(this);
            chip.setText("↺ " + term);
            chip.setTextColor(Color.WHITE);
            chip.setTextSize(12f);
            chip.setChipMinHeight(28f * density);
            chip.setEnsureMinTouchTargetSize(false);
            chip.setChipBackgroundColor(ColorStateList.valueOf(Color.parseColor("#1A2336")));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                chip.setForeground(getTvFocusBorder(this));
            }
            chip.setOnClickListener(v -> {
                searchBox.setText(term);
                searchBox.setSelection(term.length());
                hideKeyboard(searchBox);
                triggerFilter(false);
                focusFirstSearchResult();
            });
            recentSearchChipGroup.addView(chip);
        }
    }

    private void updateRecentSearchRowVisibility() {
        if (recentSearchScroll == null || recentSearchChipGroup == null) return;
        boolean show = currentSearchQuery.trim().isEmpty() && recentSearchChipGroup.getChildCount() > 0;
        recentSearchScroll.setVisibility(show ? View.VISIBLE : View.GONE);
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
                pushUndoSnapshot();
                selectedMovePosition = clickedPos;
                originalMovePosition = clickedPos;
                if (!isEpgGuideMode && adapter != null) {
                    adapter.setMovingPosition(selectedMovePosition);
                }
                updateRearrangeBanner();
            } else if (clickedPos == selectedMovePosition) {
                commitSelectedMove(true);
            } else {
                // Tap-to-move: jump the selected channel directly to the tapped slot
                int from = selectedMovePosition;
                moveChannelInList(from, clickedPos);
                selectedMovePosition = clickedPos;
                if (!isEpgGuideMode && adapter != null) {
                    adapter.updateMovingPositionOnly(clickedPos);
                }
                commitSelectedMove(true);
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

        if (currentSearchQuery != null && !currentSearchQuery.trim().isEmpty()) {
            saveRecentSearch(currentSearchQuery);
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
            // On touch devices, ItemTouchHelper owns long-press drag; only handle D-pad long-press here
            if (!isTouchDragging && isTvOrRemoteMode()) {
                int clickedPos = displayList.indexOf(channel);
                if (clickedPos != -1 && selectedMovePosition == -1) {
                    pushUndoSnapshot();
                    selectedMovePosition = clickedPos;
                    originalMovePosition = clickedPos;
                    if (!isEpgGuideMode && adapter != null) {
                        adapter.setMovingPosition(selectedMovePosition);
                    }
                    updateRearrangeBanner();
                }
            }
            return;
        }

        channel.isFavorite = !channel.isFavorite;

        if (channel.originPort != null) {
            ChannelDatabaseHelper.getInstance(this).updateFavoriteStatus(channel.url, channel.originPort, channel.isFavorite);
            M3UParser.clearMemoryCache();
        }

        RecyclerView.Adapter<?> activeAdapter = (isEpgGuideMode && epgAdapter != null) ? epgAdapter : adapter;
        int position = displayList.indexOf(channel);
        if (position != -1) {
            if (selectedPorts.contains("Favorites") && !channel.isFavorite) {
                displayList.remove(position);
                activeAdapter.notifyItemRemoved(position);
                if (prefs.getBoolean("fav_show_numbers", false) && position < displayList.size()) {
                    activeAdapter.notifyItemRangeChanged(position, displayList.size() - position);
                }
            } else {
                activeAdapter.notifyItemChanged(position);
            }
        }

        if (isTv(this)) {
            FavoriteChannelsManager.syncFavoritesToHome(this, currentPortChannels);
        }

        String msg = channel.isFavorite ? "Added to Favorites" : "Removed from Favorites";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }


    private void updatePremiumUI() {
        boolean isPremium = TxVerify.isPremium(this);
        if (proBadge != null) {
            proBadge.setVisibility(isPremium ? View.VISIBLE : View.GONE);
        }
        setupAds();
    }

    private void setupAds() {
        FrameLayout adContainer = findViewById(R.id.ad_container);

        if (adContainer != null) {
            if (!TxVerify.isPremium(this)) {
                if (adContainer.getChildCount() == 0) {
                    Banner banner = new Banner(this);
                    FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    );
                    bannerParams.gravity = Gravity.CENTER;
                    banner.setLayoutParams(bannerParams);
                    adContainer.addView(banner);
                }
                adContainer.setVisibility(View.VISIBLE);
            } else {
                adContainer.removeAllViews();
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
        searchDebounceHandler.removeCallbacksAndMessages(null);
        dismissServerStartingDialog();
        epgClockHandler.removeCallbacks(epgClockRunnable);
        if (epgStateListener != null) {
            EpgManager.removeStateListener(epgStateListener);
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (isRearrangeMode) {
            if (selectedMovePosition != -1) {
                cancelSelectedMove();
            } else {
                setRearrangeMode(false);
            }
            return;
        }
        if (isSearchOpen()) {
            closeSearch(true);
            return;
        }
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
        boolean isTv = (uiModeManager != null && uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION)
                || getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK);
        if (isTv) {
            return false;
        }
        return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
}
