package com.termux.sky.filehandlers;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.format.Formatter;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class StorageVolumeHelper {

    private static final String TAG = "StorageVolumeHelper";

    public static class StorageItem {
        public String title;
        public String path;
        public File rootFile;
        public Uri safUri;
        public String icon;
        public boolean isUsb;
        public boolean isSaf;
        public long totalBytes = -1;
        public long freeBytes = -1;

        public StorageItem(String title, String path, File rootFile, String icon, boolean isUsb) {
            this.title = title;
            this.path = path;
            this.rootFile = rootFile;
            this.safUri = null;
            this.icon = icon;
            this.isUsb = isUsb;
            this.isSaf = false;
            calculateSpace();
        }

        public StorageItem(String title, String path, Uri safUri, String icon) {
            this.title = title;
            this.path = path;
            this.rootFile = null;
            this.safUri = safUri;
            this.icon = icon;
            this.isUsb = true;
            this.isSaf = true;
        }

        public void calculateSpace() {
            if (rootFile != null && rootFile.exists()) {
                try {
                    totalBytes = rootFile.getTotalSpace();
                    freeBytes = rootFile.getUsableSpace();
                } catch (Exception e) {
                    Log.w(TAG, "Failed to get space info for " + path, e);
                }
            }
        }

        public String getFormattedSpace(Context context) {
            if (totalBytes > 0 && freeBytes >= 0) {
                return "Free: " + Formatter.formatShortFileSize(context, freeBytes) +
                        " / " + Formatter.formatShortFileSize(context, totalBytes);
            }
            if (isSaf) {
                return "SAF Granted Volume";
            }
            return "Storage Volume";
        }

        public String getBadgeText() {
            if (isSaf) return "SAF USB";
            if (isUsb) {
                if (title.toLowerCase().contains("ssd")) return "SSD";
                return "USB DISK";
            }
            if (title.contains("Home")) return "HOME";
            return "INTERNAL";
        }
    }

    public static List<StorageItem> getStorageVolumes(Context context) {
        List<StorageItem> items = new ArrayList<>();
        Set<String> addedPaths = new HashSet<>();

        // 1. Primary Internal Storage (/storage/emulated/0)
        File primaryStorage = Environment.getExternalStorageDirectory();
        if (primaryStorage != null && primaryStorage.exists()) {
            String path = primaryStorage.getAbsolutePath();
            addedPaths.add(path);
            items.add(new StorageItem("Internal Shared Storage", path, primaryStorage, "💾", false));
        }

        // 2. Termux Home Directory (~/storage)
        File termuxHome = new File(context.getFilesDir().getParentFile(), "home");
        if (!termuxHome.exists()) {
            termuxHome = new File("/data/data/" + context.getPackageName() + "/files/home");
        }
        if (termuxHome.exists() && termuxHome.canRead()) {
            String homePath = termuxHome.getAbsolutePath();
            addedPaths.add(homePath);
            items.add(new StorageItem("Termux Home (~)", homePath, termuxHome, "📁", false));
        } else if (context.getFilesDir() != null && context.getFilesDir().exists()) {
            String filesPath = context.getFilesDir().getAbsolutePath();
            addedPaths.add(filesPath);
            items.add(new StorageItem("App Private Files", filesPath, context.getFilesDir(), "📁", false));
        }

        // 3. Android StorageManager API (API 24+)
        try {
            StorageManager sm = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                List<StorageVolume> volumes = sm.getStorageVolumes();
                for (StorageVolume volume : volumes) {
                    File volDir = getVolumeDirectory(volume);
                    if (volDir != null && volDir.exists() && volDir.canRead()) {
                        String volPath = volDir.getAbsolutePath();
                        if (!addedPaths.contains(volPath)) {
                            addedPaths.add(volPath);
                            boolean isRemovable = volume.isRemovable();
                            String label = volume.getDescription(context);
                            if (label == null || label.isEmpty() || label.equalsIgnoreCase("Internal shared storage")) {
                                label = isRemovable ? "Removable USB Storage (" + volDir.getName() + ")" : "Internal Storage";
                            }
                            String icon = isRemovable ? getUsbOrSsdIcon(label) : "💾";
                            items.add(new StorageItem(label, volPath, volDir, icon, isRemovable));
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking StorageManager volumes: ", e);
        }

        // 4. getExternalFilesDirs(null) check for external SD cards & USB drives
        try {
            File[] externalDirs = context.getExternalFilesDirs(null);
            if (externalDirs != null) {
                for (File f : externalDirs) {
                    if (f != null) {
                        String absolutePath = f.getAbsolutePath();
                        if (absolutePath.contains("/Android/")) {
                            String rootPath = absolutePath.split("/Android/")[0];
                            File rootDir = new File(rootPath);
                            if (rootDir.exists() && rootDir.canRead() && !addedPaths.contains(rootPath)) {
                                addedPaths.add(rootPath);
                                boolean isUsb = primaryStorage == null || !rootPath.startsWith(primaryStorage.getAbsolutePath());
                                String title = isUsb ? "USB / External Storage (" + rootDir.getName() + ")" : "External Storage";
                                items.add(new StorageItem(title, rootPath, rootDir, isUsb ? getUsbOrSsdIcon(title) : "💾", isUsb));
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking getExternalFilesDirs: ", e);
        }

        // 5. System File System Scans (/storage, /mnt/media_rw, /mnt/usbhost, /mnt/usb)
        String[] storageLocations = {"/storage", "/mnt/media_rw", "/mnt/usb", "/mnt/usbhost", "/storage/usbdrive"};
        for (String locPath : storageLocations) {
            File locDir = new File(locPath);
            if (locDir.exists() && locDir.isDirectory()) {
                File[] subFiles = locDir.listFiles();
                if (subFiles != null) {
                    for (File sub : subFiles) {
                        if (sub.isDirectory() && sub.canRead()) {
                            String name = sub.getName();
                            if (name.equalsIgnoreCase("emulated") || name.equalsIgnoreCase("self")
                                    || name.equalsIgnoreCase("knox") || name.equalsIgnoreCase("container")
                                    || name.equalsIgnoreCase("sdcard0")) {
                                continue;
                            }
                            String subPath = sub.getAbsolutePath();
                            if (!addedPaths.contains(subPath)) {
                                addedPaths.add(subPath);
                                String title = "USB Drive / SSD (" + name + ")";
                                items.add(new StorageItem(title, subPath, sub, getUsbOrSsdIcon(title), true));
                            }
                        }
                    }
                }
            }
        }

        // 6. Persisted Storage Access Framework (SAF) URI Permissions
        try {
            List<UriPermission> uriPermissions = context.getContentResolver().getPersistedUriPermissions();
            for (UriPermission perm : uriPermissions) {
                if (perm.isReadPermission()) {
                    Uri uri = perm.getUri();
                    String pathSegment = uri.getLastPathSegment();
                    String title = "SAF USB Volume (" + (pathSegment != null ? pathSegment : uri.getHost()) + ")";
                    items.add(new StorageItem(title, uri.toString(), uri, "📂"));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking persisted SAF URIs: ", e);
        }

        return items;
    }

    private static File getVolumeDirectory(StorageVolume volume) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return volume.getDirectory();
            } catch (Exception ignored) {}
        }
        try {
            Method getPathFileMethod = volume.getClass().getMethod("getPathFile");
            return (File) getPathFileMethod.invoke(volume);
        } catch (Exception e) {
            try {
                Method getPathMethod = volume.getClass().getMethod("getPath");
                String path = (String) getPathMethod.invoke(volume);
                if (path != null) return new File(path);
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static String getUsbOrSsdIcon(String name) {
        if (name != null && name.toLowerCase().contains("ssd")) {
            return "💽";
        }
        return "🔌";
    }
}
