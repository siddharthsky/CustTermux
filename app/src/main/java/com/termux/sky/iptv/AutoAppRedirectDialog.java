package com.termux.sky.iptv;

import static android.content.Context.MODE_PRIVATE;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.startapp.sdk.ads.banner.Banner;
import com.startapp.sdk.ads.banner.BannerListener;
import com.termux.R;
import com.termux.sky.TxVerify;
import com.termux.sky.hanaplayer.HanaPlayerActivity;

import java.io.File;
import java.util.Locale;
import java.util.Objects;

public class AutoAppRedirectDialog {

    private boolean isRedirecting = false;
    private static final String TAG = "AutoAppRedirect";
    private AlertDialog dialog;
    private CountDownTimer timer;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Banner preloadedBanner;

    @SuppressLint("UseCompatLoadingForDrawables")
    public synchronized void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        if (dialog != null && dialog.isShowing()) {
            return;
        }

        isRedirecting = false;

        SharedPreferences prefs = activity.getSharedPreferences("settings", MODE_PRIVATE);

        boolean autoStart = prefs.getBoolean("auto_start", false);
        int delay = prefs.getInt("delay", 3);
        String pkg = prefs.getString("pkg", null);
        String cls = prefs.getString("activity", null);
        boolean minimize = prefs.getBoolean("minimize", false);

        if (!autoStart || pkg == null || cls == null) return;

        try {
            Drawable icon;
            String appName;

            if ("hana_player".equals(pkg)) {
                icon = ContextCompat.getDrawable(activity, R.drawable.tx_hana_player);
                appName = "Hana Player";
            } else {
                PackageManager pm = activity.getPackageManager();
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                icon = pm.getApplicationIcon(info);
                appName = pm.getApplicationLabel(info).toString();
            }

            View view = LayoutInflater.from(activity).inflate(R.layout.dialog_auto_redirect, null);

            ImageView iconView = view.findViewById(R.id.app_icon);
            TextView titleView = view.findViewById(R.id.app_name);
            TextView timerView = view.findViewById(R.id.countdown);
            Button cancelBtn = view.findViewById(R.id.cancel_btn);

            iconView.setImageDrawable(icon);
            titleView.setText(String.format("Opening %s", appName));

            FrameLayout bannerContainer =
                view.findViewById(R.id.banner_container);

            boolean premium =
                TxVerify.isPremium(activity);

            if (premium) {

                bannerContainer.setVisibility(View.GONE);

            } else {

                bannerContainer.setVisibility(View.VISIBLE);

                if (preloadedBanner != null) {

                    if (preloadedBanner.getParent() != null) {
                        ((ViewGroup) preloadedBanner.getParent())
                            .removeView(preloadedBanner);
                    }

                    bannerContainer.addView(preloadedBanner);

                } else {

                    Banner fallbackBanner =
                        new Banner(activity);

                    bannerContainer.addView(fallbackBanner);
                    fallbackBanner.loadAd();
                }
            }

            AlertDialog.Builder builder = new AlertDialog.Builder(activity);
            builder.setView(view);
            builder.setCancelable(true);

            dialog = builder.create();
            Objects.requireNonNull(dialog.getWindow()).setBackgroundDrawableResource(android.R.color.transparent);

            dialog.setCanceledOnTouchOutside(false);

            if (!activity.isFinishing() && !activity.isDestroyed()) {
                dialog.show();
            }

            dialog.setOnDismissListener(dialogInterface -> {
                if (!isRedirecting) {
                    cancel();
                }
            });

            cancelBtn.setBackground(ContextCompat.getDrawable(activity, R.drawable.tv_plugin_add_btn_sk));
            cancelBtn.setBackgroundTintList(null);

            cancelBtn.setFocusable(true);
            cancelBtn.setFocusableInTouchMode(true);
            cancelBtn.requestFocus();

            cancelBtn.setOnClickListener(v -> cancel());

            long total = delay * 1000L;

            timer = new CountDownTimer(total, 1000) {
                @Override
                public void onTick(long millisUntilFinished) {
                    timerView.setText(String.format(Locale.getDefault(), "%ds", millisUntilFinished / 1000));
                }

                @Override
                public void onFinish() {
                    isRedirecting = true;
                    if (dialog != null && dialog.isShowing()) {
                        dialog.dismiss();
                    }
                    launch(activity, pkg, cls, minimize);
                }
            }.start();

        } catch (Exception e) {
            Log.e(TAG, "Error initializing redirect dialog", e);
        }
    }

    public boolean isFilePresentInHome(Context context, String fileName) {
        File homeDir = new File(context.getFilesDir(), "home");
        File file = new File(homeDir, fileName);
        return file.exists() && file.isFile();
    }

    public void preloadBanner(Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        preloadedBanner = new Banner(activity, new BannerListener() {
            @Override
            public void onReceiveAd(View view) {
                Log.d(TAG, "StartApp Banner preloaded successfully");

                if (preloadedBanner != null) {
                    preloadedBanner.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onFailedToReceiveAd(View view) {
                Log.e(TAG, "StartApp Banner failed to preload");
            }

            @Override
            public void onImpression(View view) {}

            @Override
            public void onClick(View view) {}
        });

        preloadedBanner.setVisibility(View.INVISIBLE);
    }

    public void launch(Context context, String pkg, String cls, Boolean minimize) {
        try {
            SharedPreferences prefs = context.getSharedPreferences("settings", MODE_PRIVATE);
            prefs.edit().putBoolean("temp_minimize", minimize).apply();

            if (minimize && context instanceof Activity) {
                ((Activity) context).moveTaskToBack(true);
            }

            handler.postDelayed(() -> {
                try {
                    Intent intent;
                    if ("hana_player".equals(pkg)) {
                        intent = new Intent(context, HanaPlayerActivity.class);
                    } else {
                        intent = new Intent();
                        intent.setComponent(new ComponentName(pkg, cls));
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    }
                    context.startActivity(intent);
                } catch (Exception e) {
                    Log.e(TAG, "Delayed launch failed", e);
                }
            }, 200);

        } catch (Exception e) {
            Log.e(TAG, "Initial launch setup failed", e);
        }
    }

    public void cancel() {
        if (timer != null) {
            timer.cancel();
        }

        handler.removeCallbacksAndMessages(null);

        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
