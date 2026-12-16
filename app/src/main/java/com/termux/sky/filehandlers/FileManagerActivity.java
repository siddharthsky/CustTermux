package com.termux.sky.filehandlers;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.Formatter;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.startapp.sdk.ads.banner.Banner;
import com.termux.R;
import com.termux.sky.TxVerify;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class FileManagerActivity extends AppCompatActivity {

    private static final String TAG = "FileManagerActivity";
    private static final int REQUEST_CODE_SAF_PICK = 9876;

    private File currentDir = null;
    private ListView listView;
    private TextView pathText;
    private LinearLayout actionToolbar;
    private ImageButton btnRefreshDrives;
    private ImageButton btnSafPicker;
    private ImageButton btnNewFolder;

    private File clipboardFile = null;
    private boolean isMoveOperation = false;

    private List<StorageVolumeHelper.StorageItem> storageRoots = new ArrayList<>();
    private BroadcastReceiver usbReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_file_picker);

        listView = findViewById(R.id.fileListView);
        pathText = findViewById(R.id.currentPath);
        actionToolbar = findViewById(R.id.actionToolbar);

        btnRefreshDrives = findViewById(R.id.btnRefreshDrives);
        btnSafPicker = findViewById(R.id.btnSafPicker);
        btnNewFolder = findViewById(R.id.btnNewFolder);

        btnRefreshDrives.setBackgroundResource(R.drawable.golden_focus_selector);
        btnSafPicker.setBackgroundResource(R.drawable.golden_focus_selector);
        btnNewFolder.setBackgroundResource(R.drawable.golden_focus_selector);
        btnRefreshDrives.setFocusable(true);
        btnSafPicker.setFocusable(true);
        btnNewFolder.setFocusable(true);

        configureListViewForTv();

        btnRefreshDrives.setOnClickListener(v -> {
            Toast.makeText(this, "Scanning USB & Storage Drives...", Toast.LENGTH_SHORT).show();
            showRootMenu();
        });

        btnSafPicker.setOnClickListener(v -> openSafPicker());
        btnNewFolder.setOnClickListener(v -> showNewFolderDialog());

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (currentDir == null) {
                if (position >= 0 && position < storageRoots.size()) {
                    StorageVolumeHelper.StorageItem selectedStorage = storageRoots.get(position);
                    if (selectedStorage.rootFile != null && selectedStorage.rootFile.exists()) {
                        currentDir = selectedStorage.rootFile;
                        updateFileList();
                    } else if (selectedStorage.isSaf && selectedStorage.safUri != null) {
                        Toast.makeText(this, "SAF Volume: " + selectedStorage.title, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Storage location unavailable: " + selectedStorage.path, Toast.LENGTH_SHORT).show();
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
                    openFile(selected);
                }
            }
        });

        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (currentDir == null) {
                if (position >= 0 && position < storageRoots.size()) {
                    StorageVolumeHelper.StorageItem selectedStorage = storageRoots.get(position);
                    showStorageOptions(selectedStorage);
                }
            } else {
                if (!(listView.getAdapter() instanceof FileAdapter)) return false;
                FileAdapter adapter = (FileAdapter) listView.getAdapter();
                if (position < 0 || position >= adapter.getCount()) return false;
                File selected = adapter.getItem(position);
                if (selected != null) {
                    showFileOptions(selected);
                }
            }
            return true;
        });

        showRootMenu();
        registerUsbReceiver();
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (usbReceiver != null) {
            try {
                unregisterReceiver(usbReceiver);
            } catch (Exception ignored) {}
        }
    }

    private void registerUsbReceiver() {
        IntentFilter mediaFilter = new IntentFilter();
        mediaFilter.addAction(Intent.ACTION_MEDIA_MOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_REMOVED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_EJECT);
        mediaFilter.addDataScheme("file");

        IntentFilter usbFilter = new IntentFilter();
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);

        usbReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                Log.d(TAG, "Storage broadcast received: " + action);
                if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action) || Intent.ACTION_MEDIA_MOUNTED.equals(action)) {
                    Toast.makeText(FileManagerActivity.this, "🔌 USB Storage Connected", Toast.LENGTH_SHORT).show();
                } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)
                    || Intent.ACTION_MEDIA_UNMOUNTED.equals(action)
                    || Intent.ACTION_MEDIA_REMOVED.equals(action)) {
                    Toast.makeText(FileManagerActivity.this, "🔌 USB Storage Disconnected", Toast.LENGTH_SHORT).show();
                }
                if (currentDir == null) {
                    showRootMenu();
                }
            }
        };

        try {
            registerReceiver(usbReceiver, mediaFilter);
            registerReceiver(usbReceiver, usbFilter);
        } catch (Exception e) {
            Log.e(TAG, "Error registering USB receiver", e);
        }
    }

    private void openSafPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_CODE_SAF_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "Storage Access Framework picker not available", Toast.LENGTH_SHORT).show();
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
                } catch (Exception e) {
                    Log.e(TAG, "Error saving SAF permission: ", e);
                }
                showRootMenu();
            }
        }
    }

    private void showRootMenu() {
        currentDir = null;
        pathText.setText("Select Storage / USB Drive");
        btnNewFolder.setVisibility(View.GONE);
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
        btnNewFolder.setVisibility(View.VISIBLE);
        btnRefreshDrives.setVisibility(View.GONE);
        btnSafPicker.setVisibility(View.GONE);

        File[] allFiles = currentDir.listFiles();
        List<File> filteredList = new ArrayList<>();

        filteredList.add(null); // The "Go Back" item

        if (allFiles != null) {
            String appBasePath = getApplicationInfo().dataDir;

            for (File file : allFiles) {
                if (currentDir.getAbsolutePath().equals(appBasePath)) {
                    if (file.getName().equals("files")) {
                        filteredList.add(file);
                    }
                } else {
                    filteredList.add(file);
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
        updateToolbar();
        focusListAtTop();
    }

    private void showStorageOptions(StorageVolumeHelper.StorageItem storageItem) {
        String[] options;
        if (storageItem.isSaf) {
            options = new String[]{"Open Volume", "Revoke SAF Access"};
        } else if (storageItem.isUsb) {
            options = new String[]{"Open Volume", "Refresh Storage", "Storage Settings"};
        } else {
            options = new String[]{"Open Volume", "Refresh Storage"};
        }

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle(storageItem.title)
            .setItems(options, (dialog, which) -> {
                if (which == 0) {
                    if (storageItem.rootFile != null && storageItem.rootFile.exists()) {
                        currentDir = storageItem.rootFile;
                        updateFileList();
                    }
                } else if (which == 1) {
                    if (storageItem.isSaf && storageItem.safUri != null) {
                        try {
                            getContentResolver().releasePersistableUriPermission(
                                storageItem.safUri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            );
                            Toast.makeText(this, "SAF Access Revoked", Toast.LENGTH_SHORT).show();
                        } catch (Exception ignored) {}
                        showRootMenu();
                    } else {
                        showRootMenu();
                    }
                } else if (which == 2) {
                    try {
                        startActivity(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
                    } catch (Exception e) {
                        Toast.makeText(this, "Storage settings not available", Toast.LENGTH_SHORT).show();
                    }
                }
            }).show();
    }

    private void showFileOptions(File file) {
        String[] options = {"Copy", "Move", "Delete", "Rename"};
        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle(file.getName())
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0: // Copy
                        clipboardFile = file;
                        isMoveOperation = false;
                        updateToolbar();
                        break;
                    case 1: // Move
                        clipboardFile = file;
                        isMoveOperation = true;
                        updateToolbar();
                        break;
                    case 2: // Delete
                        confirmDelete(file);
                        break;
                    case 3: // Rename
                        showRenameDialog(file);
                        break;
                }
            }).show();
    }

    private void showNewFolderDialog() {
        if (currentDir == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Create New Folder");

        final android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("Folder Name");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setBackgroundResource(R.drawable.golden_focus_selector);
        input.setPadding(32, 24, 32, 24);
        builder.setView(input);

        builder.setPositiveButton("Create", (dialog, which) -> {
            String folderName = input.getText().toString().trim();
            if (!folderName.isEmpty()) {
                File newDir = new File(currentDir, folderName);
                if (newDir.mkdirs() || newDir.exists()) {
                    Toast.makeText(this, "Folder created", Toast.LENGTH_SHORT).show();
                    updateFileList();
                } else {
                    Toast.makeText(this, "Failed to create folder", Toast.LENGTH_SHORT).show();
                }
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void updateToolbar() {
        if (clipboardFile != null) {
            actionToolbar.setVisibility(View.VISIBLE);
            View btnPaste = findViewById(R.id.btnPaste);
            View btnCancel = findViewById(R.id.btnCancel);
            btnPaste.setBackgroundResource(R.drawable.golden_focus_selector);
            btnCancel.setBackgroundResource(R.drawable.golden_focus_selector);
            btnPaste.setFocusable(true);
            btnCancel.setFocusable(true);
            btnPaste.setOnClickListener(v -> performPaste());
            btnCancel.setOnClickListener(v -> {
                clipboardFile = null;
                updateToolbar();
            });
        } else {
            actionToolbar.setVisibility(View.GONE);
        }
    }

    private void performPaste() {
        if (clipboardFile == null || currentDir == null) return;

        File dest = new File(currentDir, clipboardFile.getName());
        try {
            if (isMoveOperation) {
                if (clipboardFile.renameTo(dest)) {
                    Toast.makeText(this, "Moved successfully", Toast.LENGTH_SHORT).show();
                } else {
                    copyFile(clipboardFile, dest);
                    if (clipboardFile.delete()) {
                        Toast.makeText(this, "Moved successfully", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Copied, but failed to remove original", Toast.LENGTH_SHORT).show();
                    }
                }
            } else {
                copyFile(clipboardFile, dest);
                Toast.makeText(this, "Copied successfully", Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }

        clipboardFile = null;
        updateFileList();
    }

    private void copyFile(File source, File dest) throws IOException {
        if (source.isDirectory()) {
            if (!dest.exists()) dest.mkdirs();
            File[] files = source.listFiles();
            if (files != null) {
                for (File f : files) {
                    copyFile(f, new File(dest, f.getName()));
                }
            }
        } else {
            try (FileChannel in = new FileInputStream(source).getChannel();
                 FileChannel out = new FileOutputStream(dest).getChannel()) {
                out.transferFrom(in, 0, in.size());
            }
        }
    }

    private void confirmDelete(File file) {
        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setMessage("Delete " + file.getName() + "?")
            .setPositiveButton("Delete", (d, w) -> {
                if (deleteRecursive(file)) {
                    updateFileList();
                } else {
                    Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private boolean deleteRecursive(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] children = fileOrDirectory.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        return fileOrDirectory.delete();
    }

    private void showRenameDialog(File file) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Rename: " + file.getName());

        final android.widget.EditText input = new android.widget.EditText(this);
        input.setText(file.getName());
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setBackgroundResource(R.drawable.golden_focus_selector);
        input.setPadding(32, 24, 32, 24);
        builder.setView(input);

        builder.setPositiveButton("Rename", (dialog, which) -> {
            String newName = input.getText().toString().trim();
            if (!newName.isEmpty()) {
                File newFile = new File(file.getParent(), newName);
                if (file.renameTo(newFile)) {
                    Toast.makeText(this, "Renamed successfully", Toast.LENGTH_SHORT).show();
                    updateFileList();
                } else {
                    Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                }
            }
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        builder.show();
    }

    private void openFile(File file) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri = FileProvider.getUriForFile(
                this,
                "com.termux.fileprovider",
                file
            );
            String mimeType = getMimeType(file);
            intent.setDataAndType(uri, mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            startActivity(intent);
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, "FileProvider not configured correctly.", Toast.LENGTH_LONG).show();
            Log.e(TAG, "FileProvider Error: ", e);
        } catch (Exception e) {
            Toast.makeText(this, "No app found to open this file type.", Toast.LENGTH_SHORT).show();
            Log.e(TAG, "Open File Error: ", e);
        }
    }

    private String getMimeType(File file) {
        String mimeType = "*/*";
        String extension = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(file).toString());
        if (extension != null && !extension.isEmpty()) {
            String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase());
            if (type != null) {
                mimeType = type;
            }
        }
        return mimeType;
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
        goBack();
    }

    // --- STORAGE ADAPTER (For Root Menu) ---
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

    // --- FILE ADAPTER (For Directory Files) ---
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
                subtitleView.setText("Return to parent folder / root storage");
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
                iconView.setText(getFileIcon(file));
                titleView.setText(file.getName());
                String sizeStr = Formatter.formatShortFileSize(context, file.length());
                subtitleView.setText(sizeStr + " • " + dateFormat.format(new Date(file.lastModified())));
                badgeView.setVisibility(View.GONE);
            }

            return view;
        }

        private String getFileIcon(File file) {
            String name = file.getName().toLowerCase();
            if (name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".avi") || name.endsWith(".ts") || name.endsWith(".m3u8")) return "🎬";
            if (name.endsWith(".mp3") || name.endsWith(".flac") || name.endsWith(".wav") || name.endsWith(".aac") || name.endsWith(".m4a")) return "🎵";
            if (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".gif") || name.endsWith(".webp")) return "🖼️";
            if (name.endsWith(".zip") || name.endsWith(".tar") || name.endsWith(".gz") || name.endsWith(".7z") || name.endsWith(".apk")) return "📦";
            if (name.endsWith(".txt") || name.endsWith(".json") || name.endsWith(".xml") || name.endsWith(".sh") || name.endsWith(".py") || name.endsWith(".m3u")) return "📜";
            return "📄";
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
