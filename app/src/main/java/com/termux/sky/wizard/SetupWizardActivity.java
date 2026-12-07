package com.termux.sky.wizard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ViewFlipper;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.termux.R;
import com.termux.sky.TxUtils;

public class SetupWizardActivity extends AppCompatActivity {

    private static final String LOG_TAG = "SetupWizardActivity";

    private ViewFlipper flipper;
    private Button btnNext, btnBack, btnGrantStorage, btnGrantOverlay, btnGrantBattery;
    private TextView statusStorage, statusOverlay, statusBattery;
    private LinearLayout dots;

    private int step = 0;
    private final int totalSteps = 6;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.setup_wizard_activity);

        flipper = findViewById(R.id.flipper);
        btnNext = findViewById(R.id.btnNext);
        btnBack = findViewById(R.id.btnBack);
        dots = findViewById(R.id.dots);

        btnGrantStorage = findViewById(R.id.btnGrantStorage);
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay);
        statusStorage = findViewById(R.id.txtStorageStatus);
        statusOverlay = findViewById(R.id.txtOverlayStatus);
        btnGrantBattery = findViewById(R.id.btnGrantBattery);
        statusBattery = findViewById(R.id.txtBatteryStatus);

        setupDots();
        updateUI();

        btnGrantStorage.setOnClickListener(v -> requestStorage());
        btnGrantOverlay.setOnClickListener(v -> requestOverlay());
        btnGrantBattery.setOnClickListener(v -> requestBatteryOptimization());

        btnNext.setOnClickListener(v -> handleNext());
        btnBack.setOnClickListener(v -> backStep());
    }

    private void handleNext() {
        nextStep();
    }

    /* ================= STORAGE ================= */

    @SuppressLint("ObsoleteSdkInt")
    private void requestStorage() {
        if (hasStoragePermission()) {
            TxUtils.showCustomToast(this, "Storage permission already granted");
            updatePermissionStatus();
            return;
        }

        if (isTVDevice()) {
            requestRuntimeStoragePermissions();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !isLegacyStoragePossible()) {
            try {
                Intent intent = new Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())
                );
                startActivity(intent);
                return;
            } catch (Exception e) {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    startActivity(intent);
                    return;
                } catch (Exception ex) {
                    openAppSettings();
                    return;
                }
            }
        }

        requestRuntimeStoragePermissions();
    }

    private void requestRuntimeStoragePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && getTargetSdkVersion() >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(
                new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.READ_MEDIA_VIDEO
                },
                101
            );
        } else {
            requestPermissions(
                new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                },
                101
            );
        }
    }

    /* ================= OVERLAY ================= */

    private void requestOverlay() {
        if (hasOverlayPermission()) {
            TxUtils.showCustomToast(this, "Overlay permission already granted");
            updatePermissionStatus();
            return;
        }

        if (isTVDevice()) {
            TxUtils.showCustomToast(this, "Overlay permission is system managed on TV / Fire TV");
            updatePermissionStatus();
            return;
        }

        try {
            Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
            TxUtils.showCustomToast(this, "Please allow 'Display over other apps'");
            return;
        } catch (Exception e1) {
            Log.w(LOG_TAG, "Package URI overlay intent failed", e1);
        }

        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
            startActivity(intent);
            TxUtils.showCustomToast(this, "Please find CTx Engine and allow 'Display over other apps'");
            return;
        } catch (Exception e2) {
            Log.w(LOG_TAG, "General overlay intent failed", e2);
        }

        try {
            Intent intent = new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
            TxUtils.showCustomToast(this, "Please enable 'Display over other apps' in Permissions/Advanced settings");
        } catch (Exception e3) {
            openAppSettings();
        }
    }

    /* ================= BATTERY ================= */

    private boolean isBatteryOptimized() {
        try {
            if (isTVDevice()) {
                return false;
            }

            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm == null || !pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception ignored) {
            return false;
        }
    }

    private void requestBatteryOptimization() {
        if (!isBatteryOptimized()) {
            TxUtils.showCustomToast(this, "Optimization already disabled");
            updatePermissionStatus();
            return;
        }

        try {
            @SuppressLint("BatteryLife")
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            return;
        } catch (Exception e1) {
            Log.w(LOG_TAG, "Battery request intent failed", e1);
        }

        try {
            Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            startActivity(intent);
            TxUtils.showCustomToast(this, "Please find CTx Engine and set to 'Don't Optimize' or 'Unrestricted'");
            return;
        } catch (Exception e2) {
            Log.w(LOG_TAG, "Battery settings intent failed", e2);
        }

        openAppSettings();
    }

    private void openAppSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            Log.e(LOG_TAG, "Failed to open app settings", e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionStatus();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101) {
            updatePermissionStatus();
            if (hasStoragePermission()) {
                TxUtils.showCustomToast(this, "Storage permission granted");
                btnNext.requestFocus();
            }
        }
    }

    /* ================= NAVIGATION & UI ================= */

    private void nextStep() {
        if (step < totalSteps - 1) {
            step++;

            flipper.setInAnimation(this, R.anim.slide_in_right);
            flipper.setOutAnimation(this, R.anim.slide_out_left);

            flipper.showNext();
            updateUI();
        } else {
            finishSetup();
        }
    }

    private void backStep() {
        if (step > 0) {
            step--;

            flipper.setInAnimation(this, R.anim.slide_in_left);
            flipper.setOutAnimation(this, R.anim.slide_out_right);

            flipper.showPrevious();
            updateUI();
        }
    }

    private void updateUI() {
        btnBack.setVisibility(step == 0 ? View.GONE : View.VISIBLE);
        btnNext.setText(step == totalSteps - 1 ? "Finish" : "Next");
        updateDots();
        updatePermissionStatus();

        if (isTVDevice()) {
            if (step == 1 && btnGrantStorage != null && btnGrantStorage.getVisibility() == View.VISIBLE) {
                btnGrantStorage.requestFocus();
            } else if (step == 2 && btnGrantOverlay != null && btnGrantOverlay.getVisibility() == View.VISIBLE) {
                btnGrantOverlay.requestFocus();
            } else if (step == 3 && btnGrantBattery != null && btnGrantBattery.getVisibility() == View.VISIBLE) {
                btnGrantBattery.requestFocus();
            } else {
                btnNext.requestFocus();
            }
        }
    }

    private void setupDots() {
        dots.removeAllViews();

        for (int i = 0; i < totalSteps; i++) {
            TextView dot = new TextView(this);
            dot.setText("•");
            dot.setTextSize(22);
            dot.setPadding(6, 0, 6, 0);
            dot.setTextColor(i == 0 ? 0xFFFFFFFF : 0x55FFFFFF);
            dots.addView(dot);
        }
    }

    private void updateDots() {
        for (int i = 0; i < dots.getChildCount(); i++) {
            TextView dot = (TextView) dots.getChildAt(i);
            dot.setTextColor(i == step ? 0xFFFFFFFF : 0x55FFFFFF);
        }
    }

    private void finishSetup() {
        getSharedPreferences("settings", MODE_PRIVATE)
            .edit()
            .putBoolean("setup_done", true)
            .apply();

        finish();
    }

    /* ================= PERMISSION HELPERS ================= */

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                return true;
            }
            if (isTVDevice() || isLegacyStoragePossible()) {
                return isLegacyStoragePermissionGranted();
            }
            return false;
        } else {
            return isLegacyStoragePermissionGranted();
        }
    }

    private boolean isLegacyStoragePossible() {
        return getTargetSdkVersion() < Build.VERSION_CODES.R;
    }

    private boolean isLegacyStoragePermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && getTargetSdkVersion() >= Build.VERSION_CODES.TIRAMISU) {
            boolean hasImages = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean hasAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
            boolean hasVideo = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            return hasImages || hasAudio || hasVideo || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }

        boolean readGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean writeGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return readGranted && writeGranted;
    }

    private boolean hasOverlayPermission() {
        if (isTVDevice()) {
            return true;
        }
        try {
            return Settings.canDrawOverlays(this);
        } catch (Exception e) {
            return true;
        }
    }

    private int getTargetSdkVersion() {
        if (getApplicationInfo() != null) {
            return getApplicationInfo().targetSdkVersion;
        }
        return Build.VERSION_CODES.KITKAT;
    }

    private void setStatus(TextView tv, String text, int colorHex, int iconResId) {
        if (tv == null) return;

        tv.setSingleLine(true);
        tv.setText(text);
        tv.setTextColor(colorHex);

        Drawable icon = ContextCompat.getDrawable(this, iconResId);
        if (icon != null) {
            icon = DrawableCompat.wrap(icon.mutate());
            DrawableCompat.setTint(icon, colorHex);
            tv.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null);
            tv.setCompoundDrawablePadding(16);
        }
    }

    private void updatePermissionStatus() {
        boolean isTV = isTVDevice();

        // STORAGE
        if (statusStorage != null && btnGrantStorage != null) {
            boolean granted = hasStoragePermission();
            if (granted) {
                setStatus(statusStorage, "Granted", 0xFF4ADE80, R.drawable.tx_check_circle);
                btnGrantStorage.setVisibility(View.GONE);
            } else {
                setStatus(statusStorage, "Not Granted", 0xFFF87171, R.drawable.tx_error_outline);
                btnGrantStorage.setVisibility(View.VISIBLE);
            }
        }

        // OVERLAY
        if (statusOverlay != null && btnGrantOverlay != null) {
            boolean granted = hasOverlayPermission();
            if (isTV) {
                setStatus(statusOverlay, "Managed by System (TV / Fire TV)", 0xFF4ADE80, R.drawable.tx_check_circle);
                btnGrantOverlay.setVisibility(View.GONE);
            } else if (granted) {
                setStatus(statusOverlay, "Granted", 0xFF4ADE80, R.drawable.tx_check_circle);
                btnGrantOverlay.setVisibility(View.GONE);
            } else {
                setStatus(statusOverlay, "Not Granted", 0xFFF87171, R.drawable.tx_error_outline);
                btnGrantOverlay.setVisibility(View.VISIBLE);
            }
        }

        // BATTERY
        if (statusBattery != null && btnGrantBattery != null) {
            boolean isIgnoring = !isBatteryOptimized();
            String typeLabel = isTV ? "Energy" : "Battery";

            if (isIgnoring || isTV) {
                setStatus(statusBattery, typeLabel + " Unrestricted (Default)", 0xFF4ADE80, R.drawable.tx_check_circle);
                btnGrantBattery.setVisibility(View.GONE);
            } else {
                setStatus(statusBattery, typeLabel + " Optimized", 0xFFF87171, R.drawable.tx_error_outline);
                btnGrantBattery.setVisibility(View.VISIBLE);
            }
        }
    }

    private boolean isTVDevice() {
        return TxUtils.isTVDevice(this);
    }
}
