package com.termux.sky;

import static android.content.Context.MODE_PRIVATE;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;

import androidx.core.content.ContextCompat;

import com.termux.R;

import java.util.ArrayList;
import java.util.List;

public class TxStartupChecker {

    private static final String LOG_TAG = "TxStartupChecker";
    private final Activity activity;

    private static final String PREF = "settings";
    private static final String KEY_OVERLAY_CANCEL = "overlay_cancel_count";
    private static final String KEY_STORAGE_CANCEL = "storage_cancel_count";
    private static final int MAX_CANCELS = 3;

    private AlertDialog dialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingRunnable;

    public TxStartupChecker(Activity activity) {
        this.activity = activity;
    }

    public void startPermissionFlow() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        SharedPreferences prefs = activity.getSharedPreferences(PREF, MODE_PRIVATE);
        boolean isSetupDone = prefs.getBoolean("setup_done", false);

        if (isSetupDone) {
            if (pendingRunnable != null) {
                handler.removeCallbacks(pendingRunnable);
            }
            pendingRunnable = () -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    checkOverlayPermission();
                }
            };
            handler.postDelayed(pendingRunnable, 1000);
        } else {
            Log.d("SkyLog", "Setup not done, skipping permission flow");
        }
    }

    private void applyCustomTheming(AlertDialog dialog) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            dialog.show();
            Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

            if (posButton != null) {
                posButton.setBackgroundTintList(null);
                posButton.setBackgroundResource(R.drawable.golden_focus_selector);
                posButton.setTextColor(android.graphics.Color.WHITE);
                posButton.setFocusable(true);
                posButton.requestFocus();
            }

            if (negButton != null) {
                negButton.setBackgroundTintList(null);
                negButton.setBackgroundResource(R.drawable.golden_focus_selector);
                negButton.setTextColor(android.graphics.Color.WHITE);
                negButton.setFocusable(true);
            }
        } catch (Exception e) {
            Log.e(LOG_TAG, "Error showing dialog", e);
        }
    }

    private void dismissDialog() {
        if (dialog != null) {
            try {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
            } catch (Exception ignored) {
            }
            dialog = null;
        }
    }

    /* ================= OVERLAY (WIZARD STYLE) ================= */

    private void checkOverlayPermission() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        if (hasOverlayPermission()) {
            checkStoragePermission();
            return;
        }

        SharedPreferences prefs = activity.getSharedPreferences(PREF, MODE_PRIVATE);
        int cancelCount = prefs.getInt(KEY_OVERLAY_CANCEL, 0);

        if (cancelCount >= MAX_CANCELS) {
            checkStoragePermission();
            return;
        }

        showOverlayDialog(cancelCount);
    }

    private void showOverlayDialog(int cancelCount) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (dialog != null && dialog.isShowing()) return;

        dismissDialog();

        dialog = new AlertDialog.Builder(activity, R.style.GoldenFocusDialogTheme)
            .setTitle("Overlay Permission")
            .setMessage("Required to run terminal sessions properly.")
            .setCancelable(false)
            .setPositiveButton("Allow", (d, w) -> {
                dismissDialog();
                requestOverlay();
            })
            .setNegativeButton("Cancel", (d, w) -> {
                dismissDialog();
                SharedPreferences prefs = activity.getSharedPreferences(PREF, MODE_PRIVATE);
                prefs.edit().putInt(KEY_OVERLAY_CANCEL, cancelCount + 1).apply();
                checkStoragePermission();
            })
            .create();

        applyCustomTheming(dialog);
    }

    private void requestOverlay() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Exception e1) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                activity.startActivity(intent);
            } catch (Exception e2) {
                try {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(intent);
                } catch (Exception e3) {
                    try {
                        Intent intent = new Intent(Settings.ACTION_SETTINGS);
                        activity.startActivity(intent);
                    } catch (Exception e4) {
                        Log.e(LOG_TAG, "Failed to open settings for overlay permission", e4);
                    }
                }
            }
        }
    }

    /* ================= STORAGE (WIZARD STYLE) ================= */

    private void checkStoragePermission() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        if (hasStoragePermission()) return;

        SharedPreferences prefs = activity.getSharedPreferences(PREF, MODE_PRIVATE);
        int cancelCount = prefs.getInt(KEY_STORAGE_CANCEL, 0);

        if (cancelCount >= MAX_CANCELS) return;

        showStorageDialog(cancelCount);
    }

    private void showStorageDialog(int cancelCount) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (dialog != null && dialog.isShowing()) return;

        dismissDialog();

        dialog = new AlertDialog.Builder(activity, R.style.GoldenFocusDialogTheme)
            .setTitle("Storage Permission")
            .setMessage("Needed to access Termux files.")
            .setCancelable(false)
            .setPositiveButton("Allow", (d, w) -> {
                dismissDialog();
                requestStorage();
            })
            .setNegativeButton("Cancel", (d, w) -> {
                dismissDialog();
                SharedPreferences prefs = activity.getSharedPreferences(PREF, MODE_PRIVATE);
                prefs.edit().putInt(KEY_STORAGE_CANCEL, cancelCount + 1).apply();
            })
            .create();

        applyCustomTheming(dialog);
    }

    @SuppressLint("ObsoleteSdkInt")
    private void requestStorage() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        if (hasStoragePermission()) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            boolean manageLaunched = false;
            try {
                Intent intent = new Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + activity.getPackageName()));

                if (intent.resolveActivity(activity.getPackageManager()) != null) {
                    activity.startActivity(intent);
                    manageLaunched = true;
                }
            } catch (Exception e) {
                Log.w(LOG_TAG, "Failed to launch ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION with package URI", e);
            }

            if (!manageLaunched) {
                try {
                    Intent allFilesIntent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    if (allFilesIntent.resolveActivity(activity.getPackageManager()) != null) {
                        activity.startActivity(allFilesIntent);
                        manageLaunched = true;
                    }
                } catch (Exception e) {
                    Log.w(LOG_TAG, "Failed to launch ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION", e);
                }
            }

            requestRuntimeStoragePermissions();

            if (!manageLaunched) {
                openAppSettings();
            }
            return;
        }

        requestRuntimeStoragePermissions();
    }

    private void requestRuntimeStoragePermissions() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        List<String> permissionsToRequest = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES);
            permissionsToRequest.add(Manifest.permission.READ_MEDIA_AUDIO);
            permissionsToRequest.add(Manifest.permission.READ_MEDIA_VIDEO);
        }

        permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        permissionsToRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);

        if (!permissionsToRequest.isEmpty()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                activity.requestPermissions(permissionsToRequest.toArray(new String[0]), 101);
            }
        }
    }

    /* ================= HELPERS ================= */

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        } else {
            return isLegacyStoragePermissionGranted();
        }
    }



    private boolean isLegacyStoragePermissionGranted() {
        boolean readGranted = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean writeGranted = ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            boolean hasImages = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean hasAudio = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
            boolean hasVideo = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            return (readGranted || (hasImages && hasAudio && hasVideo)) && writeGranted;
        }

        return readGranted && writeGranted;
    }

    private boolean hasOverlayPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }

        try {
            return Settings.canDrawOverlays(activity);
        } catch (Exception e) {
            Log.e(LOG_TAG, "Error checking overlay permission", e);
            return true;
        }
    }



    private void openAppSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Exception e) {
            Log.e(LOG_TAG, "Failed to open app settings", e);
        }
    }

    private boolean isAndroidTV() {
        return TxUtils.isTVDevice(activity);
    }

    public void onResumeCheck() {
        startPermissionFlow();
    }
}
