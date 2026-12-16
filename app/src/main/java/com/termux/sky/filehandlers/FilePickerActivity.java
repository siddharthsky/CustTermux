package com.termux.sky.filehandlers;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.startapp.sdk.ads.banner.Banner;
import com.termux.R;
import com.termux.sky.TxVerify;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class FilePickerActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_SAF_PICK = 9877;
    public static final String EXTRA_FILTERS = "EXTRA_FILTERS";
    public static final String EXTRA_INITIAL_PATH = "EXTRA_INITIAL_PATH";

    private File currentDir = null;
    private ListView listView;
    private TextView pathText;
    private ImageButton btnRefreshDrives;
    private ImageButton btnSafPicker;
    private ImageButton btnNewFolder;

    private String[] fileFilters = null;
    private List<StorageVolumeHelper.StorageItem> storageRoots = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_file_picker);

        listView = findViewById(R.id.fileListView);
        pathText = findViewById(R.id.currentPath);
        btnRefreshDrives = findViewById(R.id.btnRefreshDrives);
        btnSafPicker = findViewById(R.id.btnSafPicker);
        btnNewFolder = findViewById(R.id.btnNewFolder);

        btnRefreshDrives.setBackgroundResource(R.drawable.golden_focus_selector);
        btnSafPicker.setBackgroundResource(R.drawable.golden_focus_selector);
        btnNewFolder.setBackgroundResource(R.drawable.golden_focus_selector);
        btnRefreshDrives.setFocusable(true);
        btnSafPicker.setFocusable(true);
        btnNewFolder.setFocusable(true);

        btnNewFolder.setVisibility(View.GONE);

        configureListViewForTv();

        fileFilters = getIntent().getStringArrayExtra(EXTRA_FILTERS);
        storageRoots = StorageVolumeHelper.getStorageVolumes(this);

        btnRefreshDrives.setOnClickListener(v -> {
            Toast.makeText(this, "Scanning Storage & USB Drives...", Toast.LENGTH_SHORT).show();
            showRootMenu();
        });

        btnSafPicker.setOnClickListener(v -> openSafPicker());

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (currentDir == null) {
                if (position >= 0 && position < storageRoots.size()) {
                    StorageVolumeHelper.StorageItem selectedStorage = storageRoots.get(position);
                    if (selectedStorage.rootFile != null && selectedStorage.rootFile.exists()) {
                        currentDir = selectedStorage.rootFile;
                        updateFileList();
                    } else {
                        Toast.makeText(this, "Storage location unavailable", Toast.LENGTH_SHORT).show();
                    }
                }
            } else {
                if (!(listView.getAdapter() instanceof FileAdapter)) return;
                FileAdapter adapter = (FileAdapter) listView.getAdapter();
                if (position < 0 || position >= adapter.getCount()) return;
                File selected = adapter.getItem(position);

                if (selected == null) {
                    goBack();
                } else if (selected.isDirectory()) {
                    currentDir = selected;
                    updateFileList();
                } else {
                    Intent resultIntent = new Intent();
                    resultIntent.setData(Uri.fromFile(selected));
                    setResult(Activity.RESULT_OK, resultIntent);
                    finish();
                }
            }
        });

        String initialPath = getIntent().getStringExtra(EXTRA_INITIAL_PATH);
        if (initialPath != null) {
            File initDir = new File(initialPath);
            if (initDir.exists() && initDir.isDirectory() && initDir.canRead()) {
                currentDir = initDir;
                updateFileList();
            } else {
                showRootMenu();
            }
        } else {
            showRootMenu();
        }

        setupAds();
    }

    private void configureListViewForTv() {
        listView.setFocusable(true);
        listView.setFocusableInTouchMode(false);
        listView.setItemsCanFocus(false);
        listView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        listView.setSelector(createGoldenListSelector());
        listView.setDrawSelectorOnTop(true);

        listView.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && listView.getCount() > 0
                && listView.getSelectedItemPosition() == AdapterView.INVALID_POSITION) {
                listView.setSelection(0);
            }
        });

        // Covers gamepad/Bluetooth remotes that send BUTTON_A; DPAD_CENTER & ENTER work natively
        listView.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_BUTTON_A) {
                int pos = listView.getSelectedItemPosition();
                if (pos != AdapterView.INVALID_POSITION && pos < listView.getCount()) {
                    listView.performItemClick(listView.getSelectedView(), pos, listView.getItemIdAtPosition(pos));
                    return true;
                }
            }
            return false;
        });
    }

    private StateListDrawable createGoldenListSelector() {
        int strokePx = dpToPx(3);
        float radiusPx = dpToPx(8);

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#26FFD700"));
        focused.setStroke(strokePx, Color.parseColor("#FFD700"));
        focused.setCornerRadius(radiusPx);

        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(Color.parseColor("#40FFD700"));
        pressed.setStroke(strokePx, Color.parseColor("#FFD700"));
        pressed.setCornerRadius(radiusPx);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.TRANSPARENT);

        StateListDrawable selector = new StateListDrawable();
        selector.addState(new int[]{android.R.attr.state_pressed}, pressed);
        selector.addState(new int[]{android.R.attr.state_focused}, focused);
        selector.addState(new int[]{android.R.attr.state_selected}, focused);
        selector.addState(new int[]{android.R.attr.state_activated}, focused);
        selector.addState(new int[]{}, normal);
        return selector;
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void focusListAtTop() {
        listView.post(() -> {
            if (listView.getCount() > 0) {
                listView.setSelection(0);
            }
            listView.requestFocus();
        });
    }

    private void openSafPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_CODE_SAF_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "SAF picker not supported", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_SAF_PICK && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    );
                    Toast.makeText(this, "USB Storage Access Granted!", Toast.LENGTH_SHORT).show();
                } catch (Exception ignored) {}
                showRootMenu();
            }
        }
    }

    private void showRootMenu() {
        currentDir = null;
        pathText.setText("Select Storage / USB Drive");
        btnRefreshDrives.setVisibility(View.VISIBLE);
        btnSafPicker.setVisibility(View.VISIBLE);

        storageRoots = StorageVolumeHelper.getStorageVolumes(this);
        StorageAdapter adapter = new StorageAdapter(this, storageRoots);
        listView.setAdapter(adapter);
        focusListAtTop();
    }

    private void updateFileList() {
        if (currentDir == null) {
            showRootMenu();
            return;
        }

        pathText.setText(currentDir.getAbsolutePath());
        btnRefreshDrives.setVisibility(View.GONE);
        btnSafPicker.setVisibility(View.GONE);

        File[] allFiles = currentDir.listFiles();
        List<File> filteredList = new ArrayList<>();

        filteredList.add(null); // Go Back

        if (allFiles != null) {
            for (File file : allFiles) {
                if (file.isDirectory()) {
                    filteredList.add(file);
                } else {
                    if (fileFilters == null || fileFilters.length == 0) {
                        filteredList.add(file);
                    } else {
                        boolean matches = false;
                        String fileName = file.getName().toLowerCase();
                        for (String filter : fileFilters) {
                            if (fileName.endsWith(filter.toLowerCase())) {
                                matches = true;
                                break;
                            }
                        }
                        if (matches) {
                            filteredList.add(file);
                        }
                    }
                }
            }

            filteredList.sort((a, b) -> {
                if (a == null || b == null) return 0;
                if (a.isDirectory() && !b.isDirectory()) return -1;
                if (!a.isDirectory() && b.isDirectory()) return 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });
        }

        FileAdapter adapter = new FileAdapter(this, filteredList);
        listView.setAdapter(adapter);
        focusListAtTop();
    }

    private void goBack() {
        if (currentDir == null) {
            super.onBackPressed();
            return;
        }

        String currentPath = currentDir.getAbsolutePath();
        File parent = currentDir.getParentFile();

        boolean isStorageRoot = false;
        for (StorageVolumeHelper.StorageItem item : storageRoots) {
            if (item.rootFile != null && currentPath.equalsIgnoreCase(item.rootFile.getAbsolutePath())) {
                isStorageRoot = true;
                break;
            }
        }

        if (isStorageRoot || parent == null || !parent.canRead()) {
            currentDir = null;
            showRootMenu();
        } else {
            currentDir = parent;
            updateFileList();
        }
    }

    @Override
    public void onBackPressed() {
        if (currentDir == null) {
            super.onBackPressed();
        } else {
            goBack();
        }
    }

    // --- STORAGE ADAPTER ---
    private static class StorageAdapter extends ArrayAdapter<StorageVolumeHelper.StorageItem> {
        private final LayoutInflater inflater;
        private final Context context;

        public StorageAdapter(Context context, List<StorageVolumeHelper.StorageItem> items) {
            super(context, R.layout.item_file_manager, items);
            this.context = context;
            this.inflater = LayoutInflater.from(context);
        }

        @NonNull
        @Override
        public View getView(int position, View convertView, @NonNull ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = inflater.inflate(R.layout.item_file_manager, parent, false);
            }

            // Let ListView own focus, selection, and click/long-click events
            view.setFocusable(false);
            view.setClickable(false);

            TextView iconView = view.findViewById(R.id.item_icon);
            TextView titleView = view.findViewById(R.id.item_title);
            TextView subtitleView = view.findViewById(R.id.item_subtitle);
            TextView badgeView = view.findViewById(R.id.item_badge);

            StorageVolumeHelper.StorageItem item = getItem(position);
            if (item != null) {
                iconView.setText(item.icon);
                titleView.setText(item.title);
                subtitleView.setText(item.getFormattedSpace(context) + " • " + item.path);

                String badge = item.getBadgeText();
                if (badge != null && !badge.isEmpty()) {
                    badgeView.setText(badge);
                    badgeView.setVisibility(View.VISIBLE);
                    if (item.isUsb) {
                        badgeView.setTextColor(Color.parseColor("#00E676"));
                        badgeView.setBackgroundColor(Color.parseColor("#1A00E676"));
                    } else if (item.isSaf) {
                        badgeView.setTextColor(Color.parseColor("#00B0FF"));
                        badgeView.setBackgroundColor(Color.parseColor("#1A00B0FF"));
                    } else {
                        badgeView.setTextColor(Color.parseColor("#FFD600"));
                        badgeView.setBackgroundColor(Color.parseColor("#1AFFD600"));
                    }
                } else {
                    badgeView.setVisibility(View.GONE);
                }
            }

            return view;
        }
    }

    // --- FILE ADAPTER ---
    private static class FileAdapter extends ArrayAdapter<File> {
        private final LayoutInflater inflater;
        private final Context context;
        private final SimpleDateFormat dateFormat = new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault());

        public FileAdapter(Context context, List<File> files) {
            super(context, R.layout.item_file_manager, files);
            this.context = context;
            this.inflater = LayoutInflater.from(context);
        }

        @NonNull
        @SuppressLint("SetTextI18n")
        @Override
        public View getView(int position, View convertView, @NonNull ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = inflater.inflate(R.layout.item_file_manager, parent, false);
            }

            // Let ListView own focus, selection, and click/long-click events
            view.setFocusable(false);
            view.setClickable(false);

            TextView iconView = view.findViewById(R.id.item_icon);
            TextView titleView = view.findViewById(R.id.item_title);
            TextView subtitleView = view.findViewById(R.id.item_subtitle);
            TextView badgeView = view.findViewById(R.id.item_badge);

            File file = getItem(position);

            if (file == null) {
                iconView.setText("⬅️");
                titleView.setText(".. (Go Back)");
                subtitleView.setText("Return to storage selection / parent folder");
                badgeView.setVisibility(View.GONE);
            } else if (file.isDirectory()) {
                iconView.setText("📁");
                titleView.setText(file.getName());
                File[] children = file.listFiles();
                int itemCount = children != null ? children.length : 0;
                subtitleView.setText("Folder • " + itemCount + " items • " + dateFormat.format(new Date(file.lastModified())));
                badgeView.setText("DIR");
                badgeView.setTextColor(Color.parseColor("#80D8FF"));
                badgeView.setBackgroundColor(Color.parseColor("#1A80D8FF"));
                badgeView.setVisibility(View.VISIBLE);
            } else {
                iconView.setText("📄");
                titleView.setText(file.getName());
                String sizeStr = Formatter.formatShortFileSize(context, file.length());
                subtitleView.setText(sizeStr + " • " + dateFormat.format(new Date(file.lastModified())));
                badgeView.setVisibility(View.GONE);
            }

            return view;
        }
    }

    private void setupAds() {
        FrameLayout adContainer = findViewById(R.id.ad_container);

        if (adContainer != null) {
            adContainer.setFocusable(false);
            adContainer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            if (!TxVerify.isPremium(this)) {
                Banner banner = new Banner(this);
                banner.setFocusable(false);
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
}
