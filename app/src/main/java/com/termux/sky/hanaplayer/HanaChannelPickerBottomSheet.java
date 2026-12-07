package com.termux.sky.hanaplayer;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;
import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugin_parser.PlaylistManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class HanaChannelPickerBottomSheet extends Dialog {

    private static final String TAG = "HanaChannelPicker";

    private static String savedLevel1Filter = "ALL";
    private static String savedLevel2Filter = "ALL_GROUPS";

    public interface OnChannelSelectedListener {
        void onChannelSelected(ChannelModel channel);
        default void onGroupSelected(MultiViewGroupManager.MultiViewGroup group) {}
    }

    private final OnChannelSelectedListener listener;
    private final int slotIndex;

    private final List<ChannelModel> masterChannelsPool = new ArrayList<>();
    private final List<ChannelModel> filteredChannels = new ArrayList<>();
    private final Map<String, String> pluginPortTitleMap = new HashMap<>();

    private ChannelPickerAdapter adapter;

    private String level1Filter = savedLevel1Filter; // ALL, FAV, GROUPS, or PORT_<port>
    private String level2Filter = savedLevel2Filter; // ALL_GROUPS or group name
    private String currentQuery = "";

    private LinearLayout level1Container;
    private LinearLayout level2Container;
    private TextView countSummary;
    private EditText searchBox;

    public HanaChannelPickerBottomSheet(@NonNull Context context, int slotIndex, OnChannelSelectedListener listener) {
        super(context, R.style.GoldenFocusDialogTheme);
        this.slotIndex = slotIndex;
        this.listener = listener;

        loadChannelsFromAllSources(context);
    }

    public HanaChannelPickerBottomSheet(@NonNull Context context, int slotIndex, String initialTab, OnChannelSelectedListener listener) {
        super(context, R.style.GoldenFocusDialogTheme);
        this.slotIndex = slotIndex;
        this.listener = listener;
        if (initialTab != null && !initialTab.isEmpty()) {
            this.level1Filter = initialTab;
            this.level2Filter = "ALL_GROUPS";
        }

        loadChannelsFromAllSources(context);
    }

    public HanaChannelPickerBottomSheet(@NonNull Context context, List<ChannelModel> customList, int slotIndex, OnChannelSelectedListener listener) {
        super(context, R.style.GoldenFocusDialogTheme);
        this.slotIndex = slotIndex;
        this.listener = listener;

        if (customList != null && !customList.isEmpty()) {
            this.masterChannelsPool.addAll(customList);
        } else {
            loadChannelsFromAllSources(context);
        }
        this.filteredChannels.addAll(this.masterChannelsPool);
    }

    private void addChannelToPool(ChannelModel cm, String defaultPort, Set<String> uniqueKeys) {
        if (cm == null) return;
        if (cm.originPort == null || cm.originPort.isEmpty()) {
            cm.originPort = defaultPort;
        }
        String name = cm.name != null ? cm.name.trim() : "";
        String url = cm.url != null ? cm.url.trim() : "";
        String port = cm.originPort != null ? cm.originPort.trim() : "";
        String id = cm.id != null ? cm.id.trim() : "";

        String key = port + "_" + name + "_" + id + "_" + url;

        if (!uniqueKeys.contains(key)) {
            masterChannelsPool.add(cm);
            uniqueKeys.add(key);
        }
    }

    private void loadChannelsFromAllSources(Context context) {
        Set<String> uniqueKeys = new HashSet<>();

        // 1. Load from all Installed Plugins via PluginStorage & M3UParser
        try {
            List<Plugin> plugins = PluginStorage.load(context);
            if (plugins != null) {
                for (Plugin p : plugins) {
                    if (p.tool != null && p.tool) continue;
                    String portStr = String.valueOf(p.port);
                    String pluginTitle = p.title != null ? p.title : "Plugin " + portStr;
                    pluginPortTitleMap.put(portStr, pluginTitle);

                    // A. Check M3UParser SharedPreferences & Disk Cache
                    if (M3UParser.existsInPrefs(context, portStr)) {
                        List<ChannelModel> portChannels = M3UParser.getFromPrefs(context, portStr);
                        if (portChannels != null) {
                            for (ChannelModel cm : portChannels) {
                                addChannelToPool(cm, portStr, uniqueKeys);
                            }
                        }
                    }

                    // B. Parse inline or local file playlist from plugin metadata
                    if (p.playlist != null && !p.playlist.trim().isEmpty()) {
                        String content = p.playlist.trim();
                        if (content.startsWith("#EXTM3U") || content.contains("#EXTINF")) {
                            List<ChannelModel> parsed = M3UParser.parse(content);
                            if (parsed != null) {
                                for (ChannelModel cm : parsed) {
                                    addChannelToPool(cm, portStr, uniqueKeys);
                                }
                            }
                        } else if (content.startsWith("/") || content.startsWith("file://")) {
                            try {
                                String filePath = content.replace("file://", "");
                                File pFile = new File(filePath);
                                if (pFile.exists()) {
                                    FileInputStream fis = new FileInputStream(pFile);
                                    BufferedReader br = new BufferedReader(new InputStreamReader(fis));
                                    StringBuilder sb = new StringBuilder();
                                    String line;
                                    while ((line = br.readLine()) != null) {
                                        sb.append(line).append("\n");
                                    }
                                    br.close();
                                    List<ChannelModel> parsed = M3UParser.parse(sb.toString());
                                    if (parsed != null) {
                                        for (ChannelModel cm : parsed) {
                                            addChannelToPool(cm, portStr, uniqueKeys);
                                        }
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error loading plugin channels: ", e);
        }

        // 2. Scan ports from 5000 to 5030 for additional cached plugin channels
        try {
            for (int p = 5000; p <= 5030; p++) {
                String portStr = String.valueOf(p);
                if (M3UParser.existsInPrefs(context, portStr)) {
                    List<ChannelModel> portChannels = M3UParser.getFromPrefs(context, portStr);
                    if (portChannels != null) {
                        for (ChannelModel cm : portChannels) {
                            addChannelToPool(cm, portStr, uniqueKeys);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error scanning plugin ports: ", e);
        }

        // 3. Load from PlaylistManager current active list
        if (PlaylistManager.currentList != null && !PlaylistManager.currentList.isEmpty()) {
            for (ChannelModel cm : PlaylistManager.currentList) {
                addChannelToPool(cm, cm.originPort != null ? cm.originPort : "0", uniqueKeys);
            }
        }

        // 4. Fallback: Load from local channels_cache.json
        try {
            File cacheFile = new File(context.getFilesDir(), "channels_cache.json");
            if (cacheFile.exists()) {
                FileInputStream fis = context.openFileInput("channels_cache.json");
                BufferedReader reader = new BufferedReader(new InputStreamReader(fis));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                reader.close();

                JSONObject rootObject = new JSONObject(sb.toString());
                JSONArray channelsArray = rootObject.has("result") ? rootObject.getJSONArray("result")
                        : (rootObject.has("channels") ? rootObject.getJSONArray("channels") : null);

                if (channelsArray != null) {
                    for (int i = 0; i < channelsArray.length(); i++) {
                        JSONObject obj = channelsArray.getJSONObject(i);
                        ChannelModel cm = new ChannelModel();
                        cm.id = obj.optString("id", obj.optString("channel_id", ""));
                        cm.name = obj.optString("name", obj.optString("channel_name", "Channel " + (i + 1)));
                        cm.logo = obj.optString("logo", obj.optString("channel_logo", ""));
                        cm.group = obj.optString("group", obj.optString("category", "General"));
                        cm.url = obj.optString("url", obj.optString("stream_url", ""));
                        cm.originPort = obj.optString("plugin_port", obj.optString("port", ""));
                        cm.licenseType = obj.optString("license_type", "");
                        cm.licenseKey = obj.optString("license_key", "");
                        cm.manifestType = obj.optString("manifest_type", "");
                        cm.userAgent = obj.optString("user_agent", "");

                        addChannelToPool(cm, cm.originPort, uniqueKeys);
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error loading channels_cache.json: ", e);
        }

        this.filteredChannels.clear();
        this.filteredChannels.addAll(masterChannelsPool);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        float density = getContext().getResources().getDisplayMetrics().density;
        int screenWidth = getContext().getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getContext().getResources().getDisplayMetrics().heightPixels;

        int popupWidth = (int) (screenWidth * 0.82f);
        int popupHeight = (int) (screenHeight * 0.80f);

        if (getWindow() != null) {
            getWindow().setGravity(Gravity.CENTER);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            getWindow().setDimAmount(0.6f);
            getWindow().setLayout(popupWidth, popupHeight);

            GradientDrawable dialogBg = new GradientDrawable();
            dialogBg.setColor(Color.parseColor("#14141C"));
            dialogBg.setCornerRadius(16 * density);
            dialogBg.setStroke((int) (1.5f * density), Color.parseColor("#2A2A3C"));
            getWindow().setBackgroundDrawable(dialogBg);
        }

        LinearLayout root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setPadding((int) (16 * density), (int) (14 * density), (int) (16 * density), (int) (14 * density));

        // Top Row: Title + Search Toggle + Close
        LinearLayout topBar = new LinearLayout(getContext());
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, 0, 0, (int) (8 * density));

        TextView title = new TextView(getContext());
        title.setText("Select Channel for Slot #" + (slotIndex + 1));
        title.setTextColor(Color.WHITE);
        title.setTextSize(15);
        title.setTypeface(null, Typeface.BOLD);
        topBar.addView(title);

        View spacer = new View(getContext());
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1.0f));

        TextView btnSearchToggle = new TextView(getContext());
        btnSearchToggle.setText("Search");
        btnSearchToggle.setTextColor(Color.WHITE);
        btnSearchToggle.setTextSize(12);
        btnSearchToggle.setTypeface(null, Typeface.BOLD);
        btnSearchToggle.setPadding((int) (10 * density), (int) (5 * density), (int) (10 * density), (int) (5 * density));
        btnSearchToggle.setBackgroundResource(R.drawable.golden_focus_selector);
        btnSearchToggle.setFocusable(true);
        btnSearchToggle.setClickable(true);
        topBar.addView(btnSearchToggle);

        TextView closeBtn = new TextView(getContext());
        closeBtn.setText("Close");
        closeBtn.setTextColor(Color.parseColor("#FF5252"));
        closeBtn.setTextSize(12);
        closeBtn.setTypeface(null, Typeface.BOLD);
        closeBtn.setPadding((int) (10 * density), (int) (5 * density), (int) (10 * density), (int) (5 * density));
        closeBtn.setBackgroundResource(R.drawable.golden_focus_selector);
        closeBtn.setFocusable(true);
        closeBtn.setClickable(true);
        closeBtn.setOnClickListener(v -> dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.setMargins((int) (6 * density), 0, 0, 0);
        closeBtn.setLayoutParams(closeLp);
        topBar.addView(closeBtn);

        root.addView(topBar);

        // Search Field (Placed directly below topBar)
        searchBox = new EditText(getContext());
        searchBox.setHint("Search channel...");
        searchBox.setHintTextColor(Color.parseColor("#777788"));
        searchBox.setTextColor(Color.WHITE);
        searchBox.setBackgroundResource(R.drawable.search_bar_bg);
        searchBox.setPadding((int) (12 * density), (int) (8 * density), (int) (12 * density), (int) (8 * density));
        searchBox.setTextSize(12);
        searchBox.setSingleLine(true);
        searchBox.setFocusable(true);
        searchBox.setVisibility(View.GONE);

        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(0, 0, 0, (int) (8 * density));
        searchBox.setLayoutParams(searchLp);
        root.addView(searchBox);

        btnSearchToggle.setOnClickListener(v -> {
            if (searchBox.getVisibility() == View.GONE) {
                searchBox.setVisibility(View.VISIBLE);
                searchBox.requestFocus();
                InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
                }
            } else {
                searchBox.setVisibility(View.GONE);
                currentQuery = "";
                searchBox.setText("");
                InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
                }
                applyFilters();
            }
        });

        // Level 1 Filter Title
        TextView tvLevel1Title = new TextView(getContext());
        tvLevel1Title.setText("SOURCE / PLUGIN:");
        tvLevel1Title.setTextColor(Color.parseColor("#FFD700"));
        tvLevel1Title.setTextSize(11);
        tvLevel1Title.setTypeface(null, Typeface.BOLD);
        tvLevel1Title.setPadding(0, (int) (2 * density), 0, (int) (4 * density));
        root.addView(tvLevel1Title);

        // Level 1 Filter Bar (Plugins / Sources)
        HorizontalScrollView filter1ScrollView = new HorizontalScrollView(getContext());
        filter1ScrollView.setHorizontalScrollBarEnabled(false);

        level1Container = new LinearLayout(getContext());
        level1Container.setOrientation(LinearLayout.HORIZONTAL);
        level1Container.setPadding(0, 0, 0, (int) (6 * density));

        buildLevel1Chips();
        filter1ScrollView.addView(level1Container);
        root.addView(filter1ScrollView);

        // Level 2 Filter Title
        TextView tvLevel2Title = new TextView(getContext());
        tvLevel2Title.setText("CATEGORY / GROUP:");
        tvLevel2Title.setTextColor(Color.parseColor("#00E5FF"));
        tvLevel2Title.setTextSize(11);
        tvLevel2Title.setTypeface(null, Typeface.BOLD);
        tvLevel2Title.setPadding(0, (int) (4 * density), 0, (int) (4 * density));
        root.addView(tvLevel2Title);

        // Level 2 Filter Bar (Categories / Groups)
        HorizontalScrollView filter2ScrollView = new HorizontalScrollView(getContext());
        filter2ScrollView.setHorizontalScrollBarEnabled(false);

        level2Container = new LinearLayout(getContext());
        level2Container.setOrientation(LinearLayout.HORIZONTAL);
        level2Container.setPadding(0, 0, 0, (int) (8 * density));

        buildLevel2Chips();
        filter2ScrollView.addView(level2Container);
        root.addView(filter2ScrollView);

        // Channel Count Summary
        countSummary = new TextView(getContext());
        countSummary.setText("Showing " + filteredChannels.size() + " channels");
        countSummary.setTextColor(Color.parseColor("#888899"));
        countSummary.setTextSize(11);
        countSummary.setPadding(0, (int) (2 * density), 0, (int) (6 * density));
        root.addView(countSummary);

        // RecyclerView Auto-Fit Dynamic Grid
        int cardWidthPx = (int) (110 * density);
        int calculatedSpan = Math.max(2, (popupWidth - (int) (28 * density)) / cardWidthPx);

        RecyclerView recyclerView = new RecyclerView(getContext());
        recyclerView.setLayoutManager(new GridLayoutManager(getContext(), calculatedSpan));
        adapter = new ChannelPickerAdapter();
        recyclerView.setAdapter(adapter);
        recyclerView.setFocusable(true);

        LinearLayout.LayoutParams rvParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        recyclerView.setLayoutParams(rvParams);
        root.addView(recyclerView);

        setContentView(root);

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentQuery = s.toString();
                applyFilters();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        applyFilters();
    }

    private void buildLevel1Chips() {
        level1Container.removeAllViews();

        Set<String> ports = new LinkedHashSet<>(pluginPortTitleMap.keySet());
        for (ChannelModel cm : masterChannelsPool) {
            if (cm.originPort != null && !cm.originPort.isEmpty()) {
                ports.add(cm.originPort);
            }
        }

        level1Container.addView(createPillChip("All Plugins", "ALL", true, "ALL".equals(level1Filter)));
        level1Container.addView(createPillChip("Favorites", "FAV", true, "FAV".equals(level1Filter)));
        level1Container.addView(createPillChip("Groups", "GROUPS", true, "GROUPS".equals(level1Filter)));

        for (String port : ports) {
            String title = pluginPortTitleMap.containsKey(port)
                    ? pluginPortTitleMap.get(port)
                    : "Plugin " + port;
            String portTag = "PORT_" + port;
            level1Container.addView(createPillChip(title, portTag, true, portTag.equals(level1Filter)));
        }
    }

    private void buildLevel2Chips() {
        level2Container.removeAllViews();

        Set<String> groups = new LinkedHashSet<>();

        for (ChannelModel cm : masterChannelsPool) {
            boolean matchesL1 = false;
            if ("ALL".equals(level1Filter)) {
                matchesL1 = true;
            } else if ("FAV".equals(level1Filter)) {
                matchesL1 = cm.isFavorite;
            } else if (level1Filter.startsWith("PORT_")) {
                matchesL1 = level1Filter.substring(5).equals(cm.originPort);
            }

            if (matchesL1 && cm.group != null && !cm.group.trim().isEmpty()) {
                groups.add(cm.group.trim());
            }
        }

        level2Container.addView(createPillChip("All Categories", "ALL_GROUPS", false, "ALL_GROUPS".equals(level2Filter)));

        for (String groupName : groups) {
            String groupTag = "GROUP_" + groupName;
            level2Container.addView(createPillChip(groupName, groupTag, false, groupTag.equals(level2Filter)));
        }
    }

    private View createPillChip(String label, final String tag, final boolean isLevel1, boolean isSelected) {
        float density = getContext().getResources().getDisplayMetrics().density;

        TextView chip = new TextView(getContext());
        chip.setText(label);
        chip.setTextSize(11);
        chip.setTypeface(null, Typeface.BOLD);
        chip.setPadding((int) (12 * density), (int) (6 * density), (int) (12 * density), (int) (6 * density));
        chip.setFocusable(true);
        chip.setClickable(true);

        updatePillBackground(chip, isSelected, isLevel1);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, (int) (6 * density), 0);
        chip.setLayoutParams(lp);

        chip.setOnClickListener(v -> {
            if (isLevel1) {
                level1Filter = tag;
                savedLevel1Filter = tag;
                level2Filter = "ALL_GROUPS";
                savedLevel2Filter = "ALL_GROUPS";
                updateGroupPillStyles(level1Container, v, true);
                buildLevel2Chips();
            } else {
                level2Filter = tag;
                savedLevel2Filter = tag;
                updateGroupPillStyles(level2Container, v, false);
            }
            applyFilters();
        });

        chip.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                GradientDrawable focusShape = new GradientDrawable();
                focusShape.setCornerRadius(20 * density);
                focusShape.setColor(Color.parseColor("#00E5FF"));
                focusShape.setStroke((int) (2 * density), Color.WHITE);
                chip.setBackground(focusShape);
                chip.setTextColor(Color.BLACK);
            } else {
                boolean active = isLevel1 ? tag.equals(level1Filter) : tag.equals(level2Filter);
                updatePillBackground(chip, active, isLevel1);
            }
        });

        chip.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    v.performClick();
                    return true;
                }
            }
            return false;
        });

        return chip;
    }

    private void updatePillBackground(TextView chip, boolean isSelected, boolean isLevel1) {
        float density = getContext().getResources().getDisplayMetrics().density;
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(20 * density);

        if (isSelected) {
            int strokeColor = isLevel1 ? Color.parseColor("#FFD700") : Color.parseColor("#00E5FF");
            shape.setColor(Color.parseColor("#222232"));
            shape.setStroke((int) (2 * density), strokeColor);
            chip.setTextColor(strokeColor);
        } else {
            shape.setColor(Color.parseColor("#1A1A22"));
            shape.setStroke((int) (1 * density), Color.parseColor("#333342"));
            chip.setTextColor(Color.parseColor("#CCCCCC"));
        }
        chip.setBackground(shape);
    }

    private void updateGroupPillStyles(LinearLayout container, View selectedView, boolean isLevel1) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof TextView) {
                boolean active = (child == selectedView);
                updatePillBackground((TextView) child, active, isLevel1);
            }
        }
    }

    private void applyFilters() {
        filteredChannels.clear();
        String lowerQuery = currentQuery.toLowerCase().trim();

        if ("GROUPS".equals(level1Filter)) {
            List<MultiViewGroupManager.MultiViewGroup> savedGroups = MultiViewGroupManager.getSavedGroups(getContext());
            for (MultiViewGroupManager.MultiViewGroup g : savedGroups) {
                if (lowerQuery.isEmpty() || (g.title != null && g.title.toLowerCase().contains(lowerQuery)) || (g.subtitle != null && g.subtitle.toLowerCase().contains(lowerQuery))) {
                    ChannelModel groupModel = new ChannelModel();
                    groupModel.id = g.id;
                    groupModel.name = g.title;
                    groupModel.group = g.subtitle != null && !g.subtitle.isEmpty() ? g.subtitle : g.channels.size() + " Streams";
                    groupModel.type = "MULTIVIEW_GROUP";
                    filteredChannels.add(groupModel);
                }
            }
        } else {
            for (ChannelModel cm : masterChannelsPool) {
                boolean matchesL1 = false;
                if ("ALL".equals(level1Filter)) {
                    matchesL1 = true;
                } else if ("FAV".equals(level1Filter)) {
                    matchesL1 = cm.isFavorite;
                } else if (level1Filter.startsWith("PORT_")) {
                    String targetPort = level1Filter.substring(5);
                    matchesL1 = targetPort.equals(cm.originPort);
                }

                if (!matchesL1) continue;

                boolean matchesL2 = false;
                if ("ALL_GROUPS".equals(level2Filter)) {
                    matchesL2 = true;
                } else if (level2Filter.startsWith("GROUP_")) {
                    String targetGroup = level2Filter.substring(6);
                    matchesL2 = targetGroup.equalsIgnoreCase(cm.group);
                }

                if (!matchesL2) continue;

                if (lowerQuery.isEmpty()) {
                    filteredChannels.add(cm);
                } else {
                    boolean matchesName = cm.name != null && cm.name.toLowerCase().contains(lowerQuery);
                    boolean matchesGroup = cm.group != null && cm.group.toLowerCase().contains(lowerQuery);
                    if (matchesName || matchesGroup) {
                        filteredChannels.add(cm);
                    }
                }
            }
        }

        if (countSummary != null) {
            countSummary.setText("Showing " + filteredChannels.size() + ("GROUPS".equals(level1Filter) ? " groups" : " channels"));
        }

        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private class ChannelPickerAdapter extends RecyclerView.Adapter<ChannelPickerAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            float density = getContext().getResources().getDisplayMetrics().density;
            LinearLayout layout = new LinearLayout(getContext());
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setGravity(Gravity.CENTER);
            layout.setPadding((int) (8 * density), (int) (10 * density), (int) (8 * density), (int) (10 * density));
            layout.setBackgroundResource(R.drawable.golden_focus_selector);
            layout.setFocusable(true);
            layout.setClickable(true);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins((int) (3 * density), (int) (3 * density), (int) (3 * density), (int) (3 * density));
            layout.setLayoutParams(lp);

            ImageView logo = new ImageView(getContext());
            logo.setId(View.generateViewId());
            LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                    (int) (44 * density), (int) (44 * density));
            logoLp.setMargins(0, 0, 0, (int) (6 * density));
            logo.setLayoutParams(logoLp);
            layout.addView(logo);

            TextView nameView = new TextView(getContext());
            nameView.setId(View.generateViewId());
            nameView.setTextColor(Color.WHITE);
            nameView.setTextSize(13);
            nameView.setTypeface(null, Typeface.BOLD);
            nameView.setGravity(Gravity.CENTER);
            nameView.setMaxLines(2);
            layout.addView(nameView);

            return new ViewHolder(layout, logo.getId(), nameView.getId());
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            ChannelModel cm = filteredChannels.get(position);
            holder.nameView.setText(cm.name != null ? cm.name : "Channel " + (position + 1));

            Context context = getContext();
            if (TxUtils.isValidContextForGlide(context)) {
                try {
                    if ("MULTIVIEW_GROUP".equals(cm.type)) {
                        List<MultiViewGroupManager.MultiViewGroup> savedGroups = MultiViewGroupManager.getSavedGroups(context);
                        String logoFile = null;
                        for (MultiViewGroupManager.MultiViewGroup g : savedGroups) {
                            if (cm.id != null && cm.id.equals(g.id)) {
                                logoFile = g.logoPath;
                                break;
                            }
                        }
                        if (logoFile != null && new File(logoFile).exists()) {
                            Glide.with(context)
                                    .load(new File(logoFile))
                                    .placeholder(R.drawable.tx_hana_player_sm)
                                    .error(R.drawable.tx_hana_player_sm)
                                    .into(holder.logoView);
                        } else {
                            holder.logoView.setImageResource(R.drawable.tx_hana_player_sm);
                        }
                    } else if (cm.logo != null && !cm.logo.isEmpty()) {
                        Glide.with(context)
                                .load(cm.logo)
                                .placeholder(R.drawable.tx_hana_player_sm)
                                .error(R.drawable.tx_hana_player_sm)
                                .into(holder.logoView);
                    } else {
                        holder.logoView.setImageResource(R.drawable.tx_hana_player_sm);
                    }
                } catch (Exception e) {
                    holder.logoView.setImageResource(R.drawable.tx_hana_player_sm);
                }
            } else {
                holder.logoView.setImageResource(R.drawable.tx_hana_player_sm);
            }

            holder.itemView.setOnClickListener(v -> {
                if ("MULTIVIEW_GROUP".equals(cm.type)) {
                    List<MultiViewGroupManager.MultiViewGroup> savedGroups = MultiViewGroupManager.getSavedGroups(getContext());
                    for (MultiViewGroupManager.MultiViewGroup g : savedGroups) {
                        if (cm.id != null && cm.id.equals(g.id)) {
                            if (listener != null) {
                                listener.onGroupSelected(g);
                            }
                            dismiss();
                            return;
                        }
                    }
                } else {
                    if (listener != null) {
                        listener.onChannelSelected(cm);
                    }
                    dismiss();
                }
            });

            holder.itemView.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                        v.performClick();
                        return true;
                    }
                }
                return false;
            });
        }

        @Override
        public int getItemCount() {
            return filteredChannels.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            ImageView logoView;
            TextView nameView;

            ViewHolder(@NonNull View itemView, int logoId, int nameId) {
                super(itemView);
                logoView = itemView.findViewById(logoId);
                nameView = itemView.findViewById(nameId);
            }
        }
    }
}
