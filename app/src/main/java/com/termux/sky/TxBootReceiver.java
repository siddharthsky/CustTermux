package com.termux.sky;

import static android.content.Context.MODE_PRIVATE;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.File;

public class TxBootReceiver extends BroadcastReceiver {

    private final ConnectivityManager.NetworkCallback[] callbackRef =
        new ConnectivityManager.NetworkCallback[1];

    @Override
    public void onReceive(Context context, Intent intent) {

        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) &&
            !"android.intent.action.QUICKBOOT_POWERON".equals(action)) return;

        String mode = SkySharedPref.getAutoStartMode(context);

        SharedPreferences prefs = context.getSharedPreferences("settings", MODE_PRIVATE);

        boolean autoStart = prefs.getBoolean("auto_start", false);
        boolean boot_start_app = prefs.getBoolean("boot_start_app", false);

        String pkg = prefs.getString("pkg", null);
        String cls = prefs.getString("activity", null);

        Log.d("BootReceiver", "AutoStart mode: " + mode);

        switch (mode) {

            case "background":
                startTermuxService(context, true, autoStart, boot_start_app, pkg, cls);
                break;

            case "foreground":
                startTermuxActivity(context);
                break;

            default:
                Log.d("BootReceiver", "AutoStart disabled");
                break;
        }
    }

    private void startTermuxService(Context context, boolean background, boolean autoStart,
                                    boolean boot_start_app, String pkg, String cls) {

        try {
            Toast.makeText(context, "[CTx] Running in background.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Log.w("BootReceiver", "Could not show background toast: " + e.getMessage());
        }

        String packageName = context.getPackageName();

        Intent serviceIntent = new Intent();
        serviceIntent.setClassName(packageName, "com.termux.app.RunCommandService");
        serviceIntent.setAction("com.termux.RUN_COMMAND");

        File homeDir = new File(context.getFilesDir(), "home");
        File scriptFile = new File(homeDir, ".skyutilz.sh");

        serviceIntent.putExtra("com.termux.RUN_COMMAND_PATH", scriptFile.getAbsolutePath());

        serviceIntent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",
            new String[]{"--run", "boot"});

        serviceIntent.putExtra("com.termux.RUN_COMMAND_WORKDIR", homeDir.getAbsolutePath());

        serviceIntent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", background);
        serviceIntent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "1");

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.e("BootReceiver", "Failed startForegroundService from boot receiver, attempting startService fallback", e);
            try {
                context.startService(serviceIntent);
            } catch (Exception ex) {
                Log.e("BootReceiver", "Failed startService fallback", ex);
            }
        }

        // REMOVE previous Handler based approach:
        // Handler handler = new Handler(Looper.getMainLooper());
        //
        // if (background && autoStart) {
        //     handler.postDelayed(() -> {
        //         try {
        //             TxUtils.checkPluginAndStartService(context, 8180, false, TxVerify.isPremium(context));
        //         } catch (Exception e) {
        //             Log.e("BootReceiver", "Error checking plugin and starting service", e);
        //         }
        //     }, 5000);
        // }

        if (background && autoStart) {
            androidx.work.Constraints constraints = new androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build();

            androidx.work.OneTimeWorkRequest activationWork =
                new androidx.work.OneTimeWorkRequest.Builder(PremiumActivationWorker.class)
                    .setConstraints(constraints)
                    .build();

            androidx.work.WorkManager.getInstance(context).enqueue(activationWork);
        }

        Handler handler = new Handler(Looper.getMainLooper()); // Keep for the app launch retry below

        if (!autoStart || !boot_start_app) {
            Log.d("BOOT", "SKIP APP LAUNCH");
            return;
        }

        File launchFile = new File(homeDir, ".launch");

        final int[] attempt = {0};

        Runnable checkTask = new Runnable() {
            @Override
            public void run() {
                attempt[0]++;

                if (launchFile.exists()) {

                    boolean deleted = launchFile.delete();
                    Log.d("BOOT", ".launch file deleted: " + deleted);

                    if (pkg != null && cls != null) {
                        try {
                            Intent launchIntent = new Intent();
                            launchIntent.setComponent(new ComponentName(pkg, cls));
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(launchIntent);

                            Log.d("BOOT", "App launched");
                        } catch (Exception e) {
                            Log.e("BOOT", "Launch failed: " + e.getMessage());
                        }
                    } else {
                        Log.e("BOOT", "Package or Activity is null");
                    }

                    return;
                }

                if (attempt[0] < 15) {
                    handler.postDelayed(this, 750);
                } else {
                    Log.e("BOOT", ".launch file not found after retries");
                }
            }
        };

        handler.postDelayed(checkTask, 1000);
    }

    private void startTermuxActivity2(Context context) {
        try {
            Intent activityIntent = new Intent();
            activityIntent.setClassName(context.getPackageName(), "com.termux.app.TermuxActivity");
            activityIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(activityIntent);
        } catch (Exception e) {
            Log.e("BootReceiver", "Failed to start TermuxActivity: " + e.getMessage());
        }
    }

    private void startTermuxActivity(Context context) {
        try {
            Intent activityIntent = new Intent();
            activityIntent.setClassName(context.getPackageName(), "com.termux.sky.hanaplayer.HanaPlayerActivity");
            activityIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(activityIntent);
        } catch (Exception e) {
            Log.e("BootReceiver", "Failed to start HanaPlayerActivity: " + e.getMessage());
        }
    }

}
