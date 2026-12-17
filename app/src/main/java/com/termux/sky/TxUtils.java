package com.termux.sky;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.widget.AdapterView;
import android.widget.ListAdapter;
import android.widget.ListView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import com.termux.R;
import com.termux.sky.filehandlers.FilePickerActivity;
import com.termux.sky.play_master.DrmActivationService;
import com.termux.sky.plugin_parser.ChannelModel;
import com.termux.sky.plugin_parser.M3UParser;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;
import com.termux.view.TerminalView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.net.InetAddress;
import java.net.NetworkInterface;
import android.provider.OpenableColumns;
import android.database.Cursor;

import com.termux.sky.plugins_utils.PluginUtils;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.lang.ref.WeakReference;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

public class TxUtils {


    private static final String TERMUX_PACKAGE = "com.termux";
    private static final String TERMUX_SERVICE = "com.termux.app.RunCommandService";
    private static final String ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND";

    private static final String HOME_PATH = "/data/data/com.termux/files/home";
    private static final String SCRIPT_PATH = HOME_PATH + "/.skyutils.sh";

    public static final int REQUEST_CODE_RESTORE = 8008;
    public static final int REQUEST_CODE_BACKUP = 8009;
    private static final int XOR_KEY = 42;
    private static final byte[] MAGIC_HEADER = "CTXBAK1\n".getBytes(StandardCharsets.UTF_8);

    private static final String TAG_BACKUP = "TxUtils";
    private static final String BACKUP_META_ENTRY = "__ctx_backup_meta.json";
    private static final int IO_BUFFER_SIZE = 32768;
    private static final int MAX_META_BYTES = 5 * 1024 * 1024; // 5 MB safety cap
    private static final long STAGING_SAFETY_MARGIN = 16L * 1024L * 1024L; // 16 MB
    private static final long MIN_DIRECT_FREE_BYTES = 4L * 1024L * 1024L; // 4 MB

    private static final AtomicBoolean BACKUP_OR_RESTORE_RUNNING = new AtomicBoolean(false);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static class BackupStats {
        int filesAdded;
        int dirsAdded;
        int symlinksSaved;
        int skippedMissing;
        int skippedSpecial;
        int skippedUnreadable;

        int totalSkipped() {
            return skippedMissing + skippedSpecial + skippedUnreadable;
        }
    }

    private static class BackupInspection {
        boolean hasHome;
        boolean hasPrefs;
        boolean hasMetadata;
        boolean hasModeMetadata;
        int fileCount;
        long totalBytes;
        JSONObject symlinks = new JSONObject();
        JSONObject modes = new JSONObject();
    }

    private static class SwapRecord {
        final File liveTarget;
        final File backupLocation;

        SwapRecord(File liveTarget, File backupLocation) {
            this.liveTarget = liveTarget;
            this.backupLocation = backupLocation;
        }
    }

    public static boolean isTVDevice(Context context) {
        if (context == null) return false;
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            if (pm != null) {
                if (pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) {
                    return true;
                }
                if (pm.hasSystemFeature("android.hardware.type.television") ||
                    pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEVISION)) {
                    return true;
                }
                if (pm.hasSystemFeature("amazon.hardware.fire_tv") ||
                    pm.hasSystemFeature("com.amazon.hardware.tv_screen")) {
                    return true;
                }
            }

            android.app.UiModeManager uiModeManager = (android.app.UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            if (uiModeManager != null && uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) {
                return true;
            }

            if ("Amazon".equalsIgnoreCase(android.os.Build.MANUFACTURER)) {
                String model = android.os.Build.MODEL != null ? android.os.Build.MODEL.toLowerCase() : "";
                if (model.startsWith("aft") || model.contains("fire") || model.contains("tv")) {
                    return true;
                }
            }
        } catch (Exception e) {
            Log.e("TxUtils", "Error checking TV device status", e);
        }
        return false;
    }

    public static String getLocalIpAddress(Context context) {
        if (context != null) {
            try {
                android.net.wifi.WifiManager wifiManager = (android.net.wifi.WifiManager)
                        context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wifiManager != null && wifiManager.isWifiEnabled()) {
                    android.net.wifi.WifiInfo wifiInfo = wifiManager.getConnectionInfo();
                    if (wifiInfo != null) {
                        int ipInt = wifiInfo.getIpAddress();
                        if (ipInt != 0) {
                            return String.format(Locale.US, "%d.%d.%d.%d",
                                    (ipInt & 0xff),
                                    (ipInt >> 8 & 0xff),
                                    (ipInt >> 16 & 0xff),
                                    (ipInt >> 24 & 0xff));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                if (!intf.isUp() || intf.isLoopback()) continue;
                String name = intf.getName().toLowerCase(Locale.US);
                if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en") || name.startsWith("ap")) {
                    List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                    for (InetAddress addr : addrs) {
                        if (!addr.isLoopbackAddress()) {
                            String sAddr = addr.getHostAddress();
                            if (sAddr != null && sAddr.indexOf(':') < 0) {
                                return sAddr;
                            }
                        }
                    }
                }
            }

            for (NetworkInterface intf : interfaces) {
                if (!intf.isUp() || intf.isLoopback()) continue;
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (!addr.isLoopbackAddress()) {
                        String sAddr = addr.getHostAddress();
                        if (sAddr != null && sAddr.indexOf(':') < 0) {
                            return sAddr;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        return null;
    }

    public static android.graphics.Bitmap generateQrCode(String text, int sizePx) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            com.google.zxing.qrcode.QRCodeWriter writer = new com.google.zxing.qrcode.QRCodeWriter();
            com.google.zxing.common.BitMatrix bitMatrix = writer.encode(
                    text,
                    com.google.zxing.BarcodeFormat.QR_CODE,
                    sizePx,
                    sizePx
            );
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888);
            for (int x = 0; x < sizePx; x++) {
                for (int y = 0; y < sizePx; y++) {
                    bitmap.setPixel(x, y, bitMatrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return bitmap;
        } catch (Exception e) {
            Log.e("TxUtils", "Error generating QR code", e);
            return null;
        }
    }

    public static void showCustomToast(Context context, String message) {
        LayoutInflater inflater = LayoutInflater.from(context);
        @SuppressLint("InflateParams")
        View layout = inflater.inflate(R.layout.custom_toast, null);

        TextView text = layout.findViewById(R.id.toast_text);
        text.setText(message);

        Toast toast = new Toast(context);
        toast.setDuration(Toast.LENGTH_SHORT);
        toast.setView(layout);
        toast.show();
    }

    public static void sky_update(Context context) {
        Intent intent = new Intent();
        intent.setClassName("com.termux", "com.termux.app.RunCommandService");
        intent.setAction(ACTION_RUN_COMMAND);

        intent.putExtra("com.termux.RUN_COMMAND_PATH", SCRIPT_PATH);
        intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"update"});
        intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME_PATH);
        intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
        intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");

        context.startService(intent);

        Log.d("SkyLog","skyUpdate Demo");
    }

    public static void terminal_switch_dialog(Context context) {
        AlertDialog.Builder builder =
            new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);

        builder.setTitle("Confirmation");
        builder.setMessage("Do you want to proceed?\n[Note: To exit press back button, reopen]");

        builder.setPositiveButton("OK", (dialog, id) -> sky_terminal(context));
        builder.setNegativeButton("Cancel", (dialog, id) -> dialog.dismiss());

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

    private static void sky_terminal(Context context) {
        if (!(context instanceof Activity)) return;

        Activity activity = (Activity) context;
        TerminalView terminalView = activity.findViewById(R.id.terminal_view);

        if (terminalView != null) {
            terminalView.setFocusableInTouchMode(true);
            terminalView.setFocusable(true);
            terminalView.requestFocus();
        }
    }

    public static void run_script(Context context) {
        Intent intent = new Intent();
        intent.setClassName("com.termux", "com.termux.app.RunCommandService");
        intent.setAction(ACTION_RUN_COMMAND);

        intent.putExtra("com.termux.RUN_COMMAND_PATH", SCRIPT_PATH);
        intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"update"});
        intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME_PATH);
        intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
        intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");

        context.startService(intent);

        Log.d("SkyLog","skyUpdate Demo");
    }

    static void showAutoStartDialog(Context context) {
        String[] choices = {
            "Run on boot (in background)",
            "Run on boot (open app)",
            "Disable auto start"
        };

        String mode = SkySharedPref.getAutoStartMode(context);
        int defaultIndex;

        switch (mode) {
            case "background":
                defaultIndex = 0;
                break;
            case "foreground":
                defaultIndex = 1;
                break;
            case "disabled":
            default:
                defaultIndex = 2;
                break;
        }

        final int[] selected = {defaultIndex};

        AlertDialog.Builder builder = new AlertDialog.Builder(
            context,
            R.style.GoldenFocusDialogTheme
        );

        builder.setTitle("Auto start on boot?");

        builder.setSingleChoiceItems(choices, selected[0], (dialog, which) -> {
            selected[0] = which;
        });

        builder.setPositiveButton("Save", (dialog, which) -> {
            if (selected[0] == 0) {
                SkySharedPref.setAutoStart(context, true);
                SkySharedPref.setAutoStartMode(context, "background");
                Toast.makeText(context, "Enabled on boot (Background)", Toast.LENGTH_LONG).show();

            } else if (selected[0] == 1) {
                SkySharedPref.setAutoStart(context, true);
                SkySharedPref.setAutoStartMode(context, "foreground");
                Toast.makeText(context, "Enabled on boot (Foreground)", Toast.LENGTH_LONG).show();

            } else {
                SkySharedPref.setAutoStart(context, false);
                SkySharedPref.setAutoStartMode(context, "disabled");
                Toast.makeText(context, "Disabled auto start", Toast.LENGTH_LONG).show();
            }
        });

        builder.setNegativeButton("Cancel", (d, w) -> d.dismiss());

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

    public static void showBackupRestoreDialog(Context context) {
        String[] choices = {
            "Backup Data",
            "Restore Data",
            "Clear Data"
        };

        final int[] selected = {0};

        AlertDialog.Builder builder = new AlertDialog.Builder(
            context,
            R.style.GoldenFocusDialogTheme
        );

        builder.setTitle("Manage App Data");

        builder.setSingleChoiceItems(choices, selected[0], (dialog, which) -> {
            selected[0] = which;
        });

        builder.setPositiveButton("Confirm", (dialog, which) -> {
            if (selected[0] == 0) {
                doBackup(context);
            } else if (selected[0] == 1) {
                doRestore(context);
            } else if (selected[0] == 2) {
                doClearData(context);
            }
        });

        builder.setNegativeButton("Cancel", (d, w) -> d.dismiss());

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

    private static AlertDialog createProgressDialog(Context context, String message) {
        int padding = 50;
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setPadding(padding, padding, padding, padding);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#1A1A1B"));

        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        layout.setLayoutParams(layoutParams);

        ProgressBar progressBar = new ProgressBar(context);
        progressBar.setIndeterminate(true);

        progressBar.getIndeterminateDrawable().setTint(
            Color.parseColor("#FFD700")
        );

        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
            80,
            80
        );
        progressBar.setLayoutParams(pbParams);

        layout.addView(progressBar);

        TextView textView = new TextView(context);
        textView.setText(message);
        textView.setTextColor(Color.WHITE);
        textView.setTextSize(16);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        textParams.setMargins(padding, 0, 0, 0);
        textView.setLayoutParams(textParams);

        layout.addView(textView);

        AlertDialog.Builder builder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
        builder.setCancelable(false);
        builder.setView(layout);

        return builder.create();
    }

    private static void safeDismissDialog(WeakReference<Activity> activityRef, AlertDialog dialog) {
        if (dialog == null) return;
        try {
            Activity activity = activityRef != null ? activityRef.get() : null;
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed() && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Exception ignored) {
        }
    }

    private static File getAppDataDir(Context context) {
        File filesDir = context.getFilesDir();
        if (filesDir != null && filesDir.getParentFile() != null) {
            return filesDir.getParentFile();
        }
        if (context.getApplicationInfo() != null && context.getApplicationInfo().dataDir != null) {
            return new File(context.getApplicationInfo().dataDir);
        }
        return null;
    }

    private static boolean isSymlink(File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                StructStat stat = Os.lstat(file.getAbsolutePath());
                return OsConstants.S_ISLNK(stat.st_mode);
            } catch (ErrnoException e) {
                return false;
            }
        }
        try {
            if (file.getParent() == null) return false;
            File canonicalParent = file.getParentFile().getCanonicalFile();
            File fileInCanonicalParent = new File(canonicalParent, file.getName());
            return !fileInCanonicalParent.getCanonicalFile().equals(fileInCanonicalParent.getAbsoluteFile());
        } catch (IOException e) {
            return false;
        }
    }

    private static int readFully(InputStream in, byte[] buf, int offset, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int n = in.read(buf, offset + total, len - total);
            if (n == -1) break;
            total += n;
        }
        return total;
    }

    private static boolean isAllowedRestorePath(String rawName, boolean isDirectory) {
        if (rawName == null || rawName.isEmpty() || rawName.indexOf('\0') >= 0) {
            return false;
        }
        String name = rawName.replace('\\', '/');
        if (name.startsWith("/")) return false;
        for (String segment : name.split("/")) {
            if ("..".equals(segment)) return false;
        }
        if (isDirectory && ("files".equals(name) || "files/".equals(name))) {
            return true;
        }
        return name.equals("files/home")
                || name.startsWith("files/home/")
                || name.equals("shared_prefs")
                || name.startsWith("shared_prefs/");
    }

    private static void doBackup(Context context) {
        if (!(context instanceof Activity)) {
            Toast.makeText(context, "Error: Context is not an activity.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!BACKUP_OR_RESTORE_RUNNING.compareAndSet(false, true)) {
            Toast.makeText(context, "A backup or restore is already in progress.", Toast.LENGTH_SHORT).show();
            return;
        }

        String timeStamp = new SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.US).format(new Date());
        String fileName = "CTxEngine-backup-" + timeStamp + ".bak";
        startBackupAsync((Activity) context, null, fileName);
    }

    public static void performBackupToUri(Context context, Uri targetUri) {
        if (!(context instanceof Activity) || targetUri == null) return;
        if (!BACKUP_OR_RESTORE_RUNNING.compareAndSet(false, true)) {
            Toast.makeText(context, "A backup or restore is already in progress.", Toast.LENGTH_SHORT).show();
            return;
        }
        String displayName = getFileNameFromUri(context, targetUri);
        startBackupAsync((Activity) context, targetUri, displayName);
    }

    private static void startBackupAsync(Activity activity, @Nullable Uri preselectedUri, @Nullable String fileName) {
        final Context appContext = activity.getApplicationContext();
        final WeakReference<Activity> activityRef = new WeakReference<>(activity);
        final AlertDialog progressDialog = createProgressDialog(activity, "Backing up data...\nThis may take a moment.");
        progressDialog.show();

        new Thread(() -> {
            File tempZip = null;
            Uri createdMediaStoreUri = null;
            File createdLegacyFile = null;
            try {
                File dataDir = getAppDataDir(appContext);
                if (dataDir == null) {
                    throw new IOException("Cannot determine app data directory.");
                }

                tempZip = File.createTempFile("ctx_backup_", ".zip", appContext.getCacheDir());
                BackupStats stats = buildBackupTempZip(dataDir, tempZip);

                if (stats.filesAdded == 0 && stats.symlinksSaved == 0) {
                    throw new IOException("No app files found to back up.");
                }

                Uri destUri = preselectedUri;
                boolean usedMediaStore = false;

                // Create the destination file ONLY after zipping succeeds so failures leave no 0-byte .bak files.
                if (destUri == null) {
                    String outName = (fileName != null && !fileName.isEmpty())
                            ? fileName
                            : "CTxEngine-backup-" + new SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.US).format(new Date()) + ".bak";

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.MediaColumns.DISPLAY_NAME, outName);
                        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

                        createdMediaStoreUri = appContext.getContentResolver()
                                .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                        if (createdMediaStoreUri == null) {
                            throw new IOException("Failed to create backup entry in Downloads.");
                        }
                        destUri = createdMediaStoreUri;
                        usedMediaStore = true;
                    } else {
                        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                        if (downloadsDir == null || (!downloadsDir.exists() && !downloadsDir.mkdirs())) {
                            throw new IOException("Cannot access Downloads directory.");
                        }
                        createdLegacyFile = new File(downloadsDir, outName);
                        destUri = Uri.fromFile(createdLegacyFile);
                    }
                }

                writeEncodedBackupToUri(appContext, tempZip, destUri);

                if (usedMediaStore && createdMediaStoreUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    appContext.getContentResolver().update(createdMediaStoreUri, done, null, null);
                    createdMediaStoreUri = null; // Mark committed; do not delete in catch
                }
                createdLegacyFile = null;

                StringBuilder msg = new StringBuilder("Backup saved");
                if (preselectedUri == null && fileName != null && !fileName.isEmpty()) {
                    msg.append(" to Downloads: ").append(fileName);
                } else if (preselectedUri == null) {
                    msg.append(" to Downloads folder!");
                } else {
                    msg.append(" successfully!");
                }
                if (stats.totalSkipped() > 0) {
                    msg.append(" (").append(stats.totalSkipped()).append(" missing/special items skipped)");
                }
                final String finalMsg = msg.toString();

                Log.i(TAG_BACKUP, "Backup finished: files=" + stats.filesAdded
                        + ", symlinks=" + stats.symlinksSaved
                        + ", skippedMissing=" + stats.skippedMissing
                        + ", skippedSpecial=" + stats.skippedSpecial
                        + ", skippedUnreadable=" + stats.skippedUnreadable);

                MAIN_HANDLER.post(() -> {
                    safeDismissDialog(activityRef, progressDialog);
                    Toast.makeText(appContext, finalMsg, Toast.LENGTH_LONG).show();
                });

            } catch (Exception e) {
                // Clean up any partial output file
                if (createdMediaStoreUri != null) {
                    try {
                        appContext.getContentResolver().delete(createdMediaStoreUri, null, null);
                    } catch (Exception ignored) {}
                }
                if (createdLegacyFile != null && createdLegacyFile.exists()) {
                    createdLegacyFile.delete();
                }

                Log.e(TAG_BACKUP, "Backup failed", e);
                final String errMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                MAIN_HANDLER.post(() -> {
                    safeDismissDialog(activityRef, progressDialog);
                    Toast.makeText(appContext, "Backup Failed: " + errMsg, Toast.LENGTH_LONG).show();
                });
            } finally {
                if (tempZip != null && tempZip.exists()) {
                    tempZip.delete();
                }
                BACKUP_OR_RESTORE_RUNNING.set(false);
            }
        }, "ctx-backup").start();
    }

    private static BackupStats buildBackupTempZip(File dataDir, File tempZip) throws IOException {
        BackupStats stats = new BackupStats();
        JSONObject symlinksMeta = new JSONObject();
        JSONObject modesMeta = new JSONObject();
        byte[] buffer = new byte[IO_BUFFER_SIZE];

        File homeDir = new File(dataDir, "files/home");
        File prefsDir = new File(dataDir, "shared_prefs");

        try (FileOutputStream fos = new FileOutputStream(tempZip);
             BufferedOutputStream bos = new BufferedOutputStream(fos, IO_BUFFER_SIZE);
             ZipOutputStream zos = new ZipOutputStream(bos)) {

            // Pass explicit relative paths to avoid /data/user/0 vs /data/data prefix mismatches
            if (homeDir.exists()) {
                zipDirRecursive(homeDir, "files/home", zos, symlinksMeta, modesMeta, stats, buffer);
            }
            if (prefsDir.exists()) {
                zipDirRecursive(prefsDir, "shared_prefs", zos, symlinksMeta, modesMeta, stats, buffer);
            }

            // Store symlink & permission metadata for faithful restore
            try {
                JSONObject meta = new JSONObject();
                meta.put("version", 1);
                meta.put("createdAt", System.currentTimeMillis());
                meta.put("symlinks", symlinksMeta);
                meta.put("modes", modesMeta);

                byte[] metaBytes = meta.toString().getBytes(StandardCharsets.UTF_8);
                zos.putNextEntry(new ZipEntry(BACKUP_META_ENTRY));
                zos.write(metaBytes);
                zos.closeEntry();
            } catch (JSONException e) {
                Log.w(TAG_BACKUP, "Could not serialize backup metadata", e);
            }
        }

        if (tempZip.length() < 22) {
            throw new IOException("Generated backup archive is empty or invalid.");
        }
        return stats;
    }

    private static void zipDirRecursive(
            File file,
            String relativePath,
            ZipOutputStream zos,
            JSONObject symlinksMeta,
            JSONObject modesMeta,
            BackupStats stats,
            byte[] buffer
    ) throws IOException {
        // Skip Android's transient atomic-write SharedPreferences backup files
        if (relativePath.startsWith("shared_prefs/") && file.getName().endsWith(".xml.bak")) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            StructStat stat;
            try {
                stat = Os.lstat(file.getAbsolutePath());
            } catch (ErrnoException e) {
                if (e.errno == OsConstants.ENOENT) {
                    Log.w(TAG_BACKUP, "Skipping missing file: " + file.getAbsolutePath());
                    stats.skippedMissing++;
                } else {
                    Log.w(TAG_BACKUP, "Skipping inaccessible file (" + e.errno + "): " + file.getAbsolutePath());
                    stats.skippedUnreadable++;
                }
                return;
            }

            int mode = stat.st_mode;

            if (OsConstants.S_ISLNK(mode)) {
                if (!file.exists()) {
                    Log.w(TAG_BACKUP, "Skipping broken symlink: " + file.getAbsolutePath());
                    stats.skippedMissing++;
                    return;
                }
                try {
                    String linkTarget = Os.readlink(file.getAbsolutePath());
                    symlinksMeta.put(relativePath, linkTarget);
                    stats.symlinksSaved++;
                } catch (ErrnoException | JSONException e) {
                    Log.w(TAG_BACKUP, "Skipping unreadable symlink: " + file.getAbsolutePath(), e);
                    stats.skippedUnreadable++;
                }
                return;
            }

            if (OsConstants.S_ISFIFO(mode) || OsConstants.S_ISSOCK(mode)
                    || OsConstants.S_ISCHR(mode) || OsConstants.S_ISBLK(mode)) {
                Log.w(TAG_BACKUP, "Skipping special file: " + file.getAbsolutePath());
                stats.skippedSpecial++;
                return;
            }

            if (OsConstants.S_ISDIR(mode)) {
                String dirEntry = relativePath.endsWith("/") ? relativePath : relativePath + "/";
                zos.putNextEntry(new ZipEntry(dirEntry));
                zos.closeEntry();
                stats.dirsAdded++;

                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) {
                        zipDirRecursive(child, dirEntry + child.getName(), zos, symlinksMeta, modesMeta, stats, buffer);
                    }
                }
                return;
            }

            if (!OsConstants.S_ISREG(mode)) {
                stats.skippedSpecial++;
                return;
            }

            writeRegularFileEntry(file, relativePath, mode, zos, modesMeta, stats, buffer);
        } else {
            if (isSymlink(file)) {
                Log.w(TAG_BACKUP, "Skipping symlink on pre-Lollipop: " + file.getAbsolutePath());
                stats.skippedSpecial++;
                return;
            }
            if (!file.exists()) {
                stats.skippedMissing++;
                return;
            }
            if (file.isDirectory()) {
                String dirEntry = relativePath.endsWith("/") ? relativePath : relativePath + "/";
                zos.putNextEntry(new ZipEntry(dirEntry));
                zos.closeEntry();
                stats.dirsAdded++;

                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) {
                        zipDirRecursive(child, dirEntry + child.getName(), zos, symlinksMeta, modesMeta, stats, buffer);
                    }
                }
            } else {
                int fallbackMode = file.canExecute() ? 0755 : 0644;
                writeRegularFileEntry(file, relativePath, fallbackMode, zos, modesMeta, stats, buffer);
            }
        }
    }

    private static void writeRegularFileEntry(
            File file,
            String relativePath,
            int mode,
            ZipOutputStream zos,
            JSONObject modesMeta,
            BackupStats stats,
            byte[] buffer
    ) throws IOException {
        if (!file.canRead()) {
            Log.w(TAG_BACKUP, "Skipping unreadable file: " + file.getAbsolutePath());
            stats.skippedUnreadable++;
            return;
        }

        // Open BEFORE calling putNextEntry() so a vanished file never leaves a corrupt entry
        FileInputStream fis;
        try {
            fis = new FileInputStream(file);
        } catch (FileNotFoundException e) {
            Log.w(TAG_BACKUP, "File vanished before reading: " + file.getAbsolutePath());
            stats.skippedMissing++;
            return;
        } catch (SecurityException e) {
            Log.w(TAG_BACKUP, "Permission denied reading: " + file.getAbsolutePath());
            stats.skippedUnreadable++;
            return;
        }

        try (BufferedInputStream bis = new BufferedInputStream(fis, buffer.length)) {
            zos.putNextEntry(new ZipEntry(relativePath));
            int len;
            while ((len = bis.read(buffer)) != -1) {
                zos.write(buffer, 0, len);
            }
            zos.closeEntry();
            stats.filesAdded++;

            int permBits = mode & 0777;
            if ((permBits & 0111) != 0) {
                try {
                    modesMeta.put(relativePath, permBits);
                } catch (JSONException ignored) {}
            }
        }
    }

    private static void writeEncodedBackupToUri(Context context, File tempZip, Uri targetUri) throws IOException {
        OutputStream rawOut = context.getContentResolver().openOutputStream(targetUri, "w");
        if (rawOut == null) {
            rawOut = context.getContentResolver().openOutputStream(targetUri);
        }
        if (rawOut == null) {
            throw new IOException("Failed to open output stream for target file.");
        }

        try (InputStream fis = new BufferedInputStream(new FileInputStream(tempZip), IO_BUFFER_SIZE);
             OutputStream os = new BufferedOutputStream(rawOut, IO_BUFFER_SIZE)) {

            os.write(MAGIC_HEADER);

            byte[] buffer = new byte[IO_BUFFER_SIZE];
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                for (int i = 0; i < bytesRead; i++) {
                    buffer[i] = (byte) (buffer[i] ^ XOR_KEY);
                }
                os.write(buffer, 0, bytesRead);
            }
            os.flush();
        }
    }

    private static void doRestore(Context context) {
        if (!(context instanceof Activity)) {
            Toast.makeText(context, "Error: Context is not an activity.", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(context, FilePickerActivity.class);
        intent.putExtra(FilePickerActivity.EXTRA_FILTERS, new String[]{".bak"});

        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File primaryStorage = Environment.getExternalStorageDirectory();

        if (downloadsDir != null && downloadsDir.exists() && downloadsDir.isDirectory() && downloadsDir.canRead()) {
            intent.putExtra(FilePickerActivity.EXTRA_INITIAL_PATH, downloadsDir.getAbsolutePath());
        } else if (primaryStorage != null && primaryStorage.exists() && primaryStorage.isDirectory() && primaryStorage.canRead()) {
            intent.putExtra(FilePickerActivity.EXTRA_INITIAL_PATH, primaryStorage.getAbsolutePath());
        }

        ((Activity) context).startActivityForResult(intent, REQUEST_CODE_RESTORE);
    }

    public static void handleRestoreResult(Context context, int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return;
        }

        if (requestCode == REQUEST_CODE_BACKUP) {
            Uri fileUri = data.getData();
            if (fileUri != null) {
                performBackupToUri(context, fileUri);
            }
            return;
        }

        if (requestCode == REQUEST_CODE_RESTORE) {
            Uri fileUri = data.getData();
            if (fileUri == null || !(context instanceof Activity)) return;

            // Only reject clearly wrong extensions when the provider supplies a name
            String fileName = getFileNameFromUri(context, fileUri);
            if (fileName != null && !fileName.trim().isEmpty()
                    && !fileName.toLowerCase(Locale.ROOT).endsWith(".bak")) {
                Toast.makeText(context, "Invalid backup file. Only .bak files are supported.", Toast.LENGTH_LONG).show();
                return;
            }

            if (!BACKUP_OR_RESTORE_RUNNING.compareAndSet(false, true)) {
                Toast.makeText(context, "A backup or restore is already in progress.", Toast.LENGTH_SHORT).show();
                return;
            }

            final Activity activity = (Activity) context;
            final Context appContext = activity.getApplicationContext();
            final WeakReference<Activity> activityRef = new WeakReference<>(activity);
            final AlertDialog progressDialog = createProgressDialog(activity, "Restoring data...\nPlease do not close the app.");
            progressDialog.show();

            new Thread(() -> {
                File tempZip = null;
                File stageDir = null;
                File rollbackDir = null;
                try {
                    File targetDir = getAppDataDir(appContext);
                    if (targetDir == null) {
                        throw new IOException("Cannot determine app target directory.");
                    }
                    String targetCanonical = targetDir.getCanonicalPath();
                    File cacheDir = appContext.getCacheDir();

                    tempZip = File.createTempFile("ctx_restore_", ".zip", cacheDir);
                    decodeBackupUriToTempZip(appContext, fileUri, tempZip);

                    // Full CRC + Zip-Slip + structure validation BEFORE touching live files
                    BackupInspection info = validateBackupZip(tempZip, targetCanonical);
                    if (info.fileCount == 0 && info.symlinks.length() == 0) {
                        throw new IOException("Backup file contains no restorable app data.");
                    }

                    long usable = targetDir.getUsableSpace();
                    boolean useStaging = usable > info.totalBytes + STAGING_SAFETY_MARGIN;

                    if (useStaging) {
                        stageDir = new File(cacheDir, "ctx_stage_" + System.currentTimeMillis());
                        rollbackDir = new File(cacheDir, "ctx_rollback_" + System.currentTimeMillis());
                        if (!stageDir.mkdirs() || !rollbackDir.mkdirs()) {
                            throw new IOException("Failed to create restore staging directory.");
                        }

                        extractBackupToDir(tempZip, stageDir, info);
                        swapStagedDirectories(stageDir, rollbackDir, targetDir, info);
                    } else {
                        if (usable < MIN_DIRECT_FREE_BYTES) {
                            throw new IOException("Insufficient storage space to restore backup.");
                        }
                        extractBackupToDir(tempZip, targetDir, info);
                    }

                    applyBackupMetadata(targetDir, targetCanonical, info);

                    MAIN_HANDLER.post(() -> {
                        safeDismissDialog(activityRef, progressDialog);
                        Toast.makeText(appContext, "Restore complete! Restarting app...", Toast.LENGTH_LONG).show();
                    });

                    // Restart on the main thread so Activity lifecycle & SharedPreferences stay clean
                    MAIN_HANDLER.postDelayed(() -> {
                        Activity alive = activityRef.get();
                        restartApp(alive != null && !alive.isFinishing() ? alive : appContext);
                    }, 1200);

                } catch (Exception e) {
                    Log.e(TAG_BACKUP, "Restore failed", e);
                    final String errMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    MAIN_HANDLER.post(() -> {
                        safeDismissDialog(activityRef, progressDialog);
                        Toast.makeText(appContext, "Restore failed: " + errMsg, Toast.LENGTH_LONG).show();
                    });
                } finally {
                    if (tempZip != null && tempZip.exists()) tempZip.delete();
                    if (stageDir != null && stageDir.exists()) deleteRecursiveSafe(stageDir);
                    if (rollbackDir != null && rollbackDir.exists()) deleteRecursiveSafe(rollbackDir);
                    BACKUP_OR_RESTORE_RUNNING.set(false);
                }
            }, "ctx-restore").start();
        }
    }

    private static void decodeBackupUriToTempZip(Context context, Uri fileUri, File tempZip) throws IOException {
        InputStream rawIn = context.getContentResolver().openInputStream(fileUri);
        if (rawIn == null) {
            throw new IOException("Cannot open backup file.");
        }

        // Single-pass stream decode (works with ephemeral SAF/content URIs and partial reads)
        try (BufferedInputStream bis = new BufferedInputStream(rawIn, IO_BUFFER_SIZE);
             OutputStream fos = new BufferedOutputStream(new FileOutputStream(tempZip), IO_BUFFER_SIZE)) {

            byte[] header = new byte[MAGIC_HEADER.length];
            int headerRead = readFully(bis, header, 0, header.length);
            if (headerRead <= 0) {
                throw new IOException("Backup file is empty.");
            }

            boolean hasHeader = headerRead == MAGIC_HEADER.length && Arrays.equals(header, MAGIC_HEADER);
            if (!hasHeader) {
                // Legacy headerless XOR backup: decode and write the already-read bytes first
                for (int i = 0; i < headerRead; i++) {
                    header[i] = (byte) (header[i] ^ XOR_KEY);
                }
                fos.write(header, 0, headerRead);
            }

            byte[] buffer = new byte[IO_BUFFER_SIZE];
            int bytesRead;
            while ((bytesRead = bis.read(buffer)) != -1) {
                for (int i = 0; i < bytesRead; i++) {
                    buffer[i] = (byte) (buffer[i] ^ XOR_KEY);
                }
                fos.write(buffer, 0, bytesRead);
            }
            fos.flush();
        }

        try (FileInputStream fis = new FileInputStream(tempZip)) {
            byte[] zipMagic = new byte[4];
            int read = readFully(fis, zipMagic, 0, 4);
            if (read < 4 || zipMagic[0] != 0x50 || zipMagic[1] != 0x4B || zipMagic[2] != 0x03 || zipMagic[3] != 0x04) {
                throw new IOException("Invalid or corrupted backup file.");
            }
        }
    }

    private static BackupInspection validateBackupZip(File tempZip, String targetCanonical) throws IOException {
        BackupInspection info = new BackupInspection();
        byte[] sink = new byte[IO_BUFFER_SIZE];

        try (ZipFile zipFile = new ZipFile(tempZip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().replace('\\', '/');

                if (BACKUP_META_ENTRY.equals(name)) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    try (InputStream is = new BufferedInputStream(zipFile.getInputStream(entry), IO_BUFFER_SIZE)) {
                        int n;
                        int total = 0;
                        while ((n = is.read(sink)) != -1) {
                            total += n;
                            if (total > MAX_META_BYTES) {
                                throw new IOException("Backup metadata exceeds size limit.");
                            }
                            baos.write(sink, 0, n);
                        }
                    }
                    try {
                        JSONObject meta = new JSONObject(baos.toString(StandardCharsets.UTF_8.name()));
                        info.hasMetadata = true;
                        if (meta.has("symlinks")) {
                            info.symlinks = meta.getJSONObject("symlinks");
                        }
                        if (meta.has("modes")) {
                            info.modes = meta.getJSONObject("modes");
                            info.hasModeMetadata = true;
                        }
                    } catch (JSONException e) {
                        Log.w(TAG_BACKUP, "Ignoring malformed backup metadata", e);
                    }
                    continue;
                }

                if (!isAllowedRestorePath(name, entry.isDirectory())) {
                    Log.w(TAG_BACKUP, "Skipping unexpected zip entry: " + name);
                    continue;
                }

                // Canonical check blocks Zip-Slip traversal
                File checkFile = new File(targetCanonical, name);
                String checkCanonical = checkFile.getCanonicalPath();
                if (!checkCanonical.startsWith(targetCanonical + File.separator) && !checkCanonical.equals(targetCanonical)) {
                    throw new SecurityException("Zip entry escapes app directory: " + name);
                }

                if (name.equals("files/home") || name.startsWith("files/home/")) {
                    info.hasHome = true;
                } else if (name.equals("shared_prefs") || name.startsWith("shared_prefs/")) {
                    info.hasPrefs = true;
                }

                if (!entry.isDirectory()) {
                    info.fileCount++;
                    // Stream-read every entry to catch truncated archives / CRC errors before overwriting live data
                    try (InputStream is = new BufferedInputStream(zipFile.getInputStream(entry), IO_BUFFER_SIZE)) {
                        int n;
                        while ((n = is.read(sink)) != -1) {
                            info.totalBytes += n;
                        }
                    }
                }
            }
        }
        return info;
    }

    private static void extractBackupToDir(File tempZip, File destRoot, BackupInspection info) throws IOException {
        String destRootCanonical = destRoot.getCanonicalPath();
        byte[] buffer = new byte[IO_BUFFER_SIZE];

        try (ZipFile zipFile = new ZipFile(tempZip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().replace('\\', '/');

                if (BACKUP_META_ENTRY.equals(name) || !isAllowedRestorePath(name, entry.isDirectory())) {
                    continue;
                }

                File outFile = new File(destRoot, name);
                String outCanonical = outFile.getCanonicalPath();
                if (!outCanonical.startsWith(destRootCanonical + File.separator) && !outCanonical.equals(destRootCanonical)) {
                    throw new SecurityException("Zip entry escapes destination directory: " + name);
                }

                if (entry.isDirectory()) {
                    if (isSymlink(outFile)) outFile.delete();
                    if (!outFile.exists() && !outFile.mkdirs()) {
                        throw new IOException("Failed to create directory: " + name);
                    }
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("Failed to create parent directory for: " + name);
                    }
                    // Remove existing symlink so we never write through a stale/broken link
                    if (isSymlink(outFile)) {
                        outFile.delete();
                    }

                    try (InputStream is = new BufferedInputStream(zipFile.getInputStream(entry), IO_BUFFER_SIZE);
                         OutputStream fos = new BufferedOutputStream(new FileOutputStream(outFile), IO_BUFFER_SIZE)) {
                        int n;
                        while ((n = is.read(buffer)) != -1) {
                            fos.write(buffer, 0, n);
                        }
                    }

                    // Legacy backups (no metadata): preserve original run.bin / .sh execute bit behavior
                    if (!info.hasModeMetadata && ("run.bin".equals(outFile.getName()) || name.endsWith(".sh"))) {
                        outFile.setExecutable(true, false);
                    }
                }
            }
        }
    }

    private static void swapStagedDirectories(File stageDir, File rollbackDir, File targetDir, BackupInspection info) throws IOException {
        List<SwapRecord> swapped = new ArrayList<>();
        List<File> dirsToSwap = new ArrayList<>();
        if (info.hasHome) dirsToSwap.add(new File("files/home"));
        if (info.hasPrefs) dirsToSwap.add(new File("shared_prefs"));

        try {
            for (int i = 0; i < dirsToSwap.size(); i++) {
                String rel = dirsToSwap.get(i).getPath();
                File staged = new File(stageDir, rel);
                File live = new File(targetDir, rel);
                File backupSlot = new File(rollbackDir, "slot_" + i);

                if (!staged.exists()) {
                    staged.mkdirs();
                }
                File liveParent = live.getParentFile();
                if (liveParent != null && !liveParent.exists() && !liveParent.mkdirs()) {
                    throw new IOException("Failed to create directory: " + liveParent.getAbsolutePath());
                }

                if (live.exists()) {
                    if (!live.renameTo(backupSlot)) {
                        throw new IOException("Failed to stage existing directory: " + rel);
                    }
                }
                if (!staged.renameTo(live)) {
                    if (backupSlot.exists()) {
                        backupSlot.renameTo(live);
                    }
                    throw new IOException("Failed to activate restored directory: " + rel);
                }
                swapped.add(new SwapRecord(live, backupSlot));
            }
        } catch (Exception e) {
            // Roll back swapped directories in reverse order
            for (int i = swapped.size() - 1; i >= 0; i--) {
                SwapRecord rec = swapped.get(i);
                if (rec.liveTarget.exists()) {
                    deleteRecursiveSafe(rec.liveTarget);
                }
                if (rec.backupLocation.exists()) {
                    rec.backupLocation.renameTo(rec.liveTarget);
                }
            }
            throw e;
        }
    }

    private static void applyBackupMetadata(File targetDir, String targetCanonical, BackupInspection info) {
        // 1. Restore POSIX execute/permission bits on regular files (always keeping owner rw)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && info.hasModeMetadata) {
            Iterator<String> keys = info.modes.keys();
            while (keys.hasNext()) {
                String rel = keys.next();
                if (!isAllowedRestorePath(rel, false)) continue;
                File f = new File(targetDir, rel);
                try {
                    if (!f.exists() || isSymlink(f)) continue;
                    String canonical = f.getCanonicalPath();
                    if (!canonical.startsWith(targetCanonical + File.separator)) continue;
                    int mode = (info.modes.optInt(rel, 0644) & 0777) | 0600;
                    Os.chmod(f.getAbsolutePath(), mode);
                } catch (Exception e) {
                    Log.w(TAG_BACKUP, "Could not restore permissions for " + rel, e);
                }
            }
        }

        // 2. Recreate symlinks AFTER all regular files have been extracted (prevents symlink Zip-Slip)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && info.symlinks.length() > 0) {
            Iterator<String> keys = info.symlinks.keys();
            while (keys.hasNext()) {
                String rel = keys.next();
                if (!isAllowedRestorePath(rel, false)) continue;
                String linkTarget = info.symlinks.optString(rel, null);
                if (linkTarget == null || linkTarget.isEmpty()) continue;

                try {
                    File linkFile = new File(targetDir, rel);
                    File parent = linkFile.getParentFile();
                    if (parent == null) continue;
                    if (!parent.exists()) parent.mkdirs();

                    String parentCanonical = parent.getCanonicalPath();
                    if (!parentCanonical.startsWith(targetCanonical + File.separator) && !parentCanonical.equals(targetCanonical)) {
                        continue;
                    }

                    if (isSymlink(linkFile)) {
                        linkFile.delete();
                    } else if (linkFile.exists()) {
                        deleteRecursiveSafe(linkFile);
                    }
                    Os.symlink(linkTarget, linkFile.getAbsolutePath());
                } catch (Exception e) {
                    Log.w(TAG_BACKUP, "Could not restore symlink: " + rel, e);
                }
            }
        }
    }

    private static void deleteRecursiveSafe(File fileOrDirectory) {
        if (fileOrDirectory == null) return;
        try {
            if (!isSymlink(fileOrDirectory) && fileOrDirectory.isDirectory()) {
                File[] children = fileOrDirectory.listFiles();
                if (children != null) {
                    for (File child : children) {
                        deleteRecursiveSafe(child);
                    }
                }
            }
            fileOrDirectory.delete();
        } catch (Exception e) {
            Log.w(TAG_BACKUP, "Failed to delete " + fileOrDirectory.getAbsolutePath(), e);
        }
    }

    public static void restartApp(Context context) {
        if (context == null) return;
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);

            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                    activity.finishAffinity();
                } else {
                    activity.finish();
                }
            }

            Log.d("SkyLog", "Out Of The App - Restarting");
            System.exit(0);
        }
    }

    public static void doClearData(Context context) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);
        builder.setTitle("Warning: Clear All Data");
        builder.setMessage("This will permanently delete ALL app data, settings, and files. The app will close immediately.\n\nAre you sure you want to continue?");

        builder.setPositiveButton("Clear Data", (dialog, id) -> {
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT) {
                    ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                    if (am != null) {
                        am.clearApplicationUserData();
                    }
                } else {
                    Runtime.getRuntime().exec("pm clear " + context.getPackageName());
                }
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(context, "Failed to clear data.", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", (dialog, id) -> dialog.dismiss());

        AlertDialog dialog = builder.create();
        dialog.show();

        Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(Color.parseColor("#FF5252"));
            posButton.setFocusable(true);
        }

        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    private static String getFileNameFromUri(Context context, Uri uri) {
        if (uri == null) return null;
        String scheme = uri.getScheme();
        if ("content".equalsIgnoreCase(scheme)) {
            try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (nameIndex >= 0) {
                        return cursor.getString(nameIndex);
                    }
                }
            } catch (Exception e) {
                Log.w("TxUtils", "Failed to query display name from ContentResolver", e);
            }
        }
        String path = uri.getPath();
        if (path != null) {
            int cut = path.lastIndexOf('/');
            if (cut != -1) {
                return path.substring(cut + 1);
            }
            return path;
        }
        return null;
    }

    public static void doPluginClearData(Context context) {
        AlertDialog.Builder builder =
            new AlertDialog.Builder(context, R.style.GoldenFocusDialogTheme);

        builder.setTitle("Clear Plugins");
        builder.setMessage(
            "This will remove plugin configuration, port settings, and all plugin files.\n\n" +
                "Continue?"
        );

        builder.setPositiveButton("Clear", (dialog, id) -> {
            try {
                int deletedPrefs = 0;

                File prefsDir = new File(
                    context.getApplicationInfo().dataDir,
                    "shared_prefs"
                );

                if (prefsDir.exists() && prefsDir.isDirectory()) {
                    File[] files = prefsDir.listFiles();
                    if (files != null) {
                        for (File file : files) {
                            String name = file.getName();

                            if ("plugins_pref.xml".equals(name)) {
                                if (file.delete()) deletedPrefs++;
                            }

                            if (name.startsWith("port_") && name.endsWith(".xml")) {
                                if (file.delete()) deletedPrefs++;
                            }
                        }
                    }
                }

                File pluginsDir = new File(context.getFilesDir(), "home/plugins");
                boolean filesCleared = false;

                if (pluginsDir.exists() && pluginsDir.isDirectory()) {
                    File[] pluginFiles = pluginsDir.listFiles();
                    if (pluginFiles != null) {
                        for (File child : pluginFiles) {
                            deleteRecursiveSafe(child);
                        }
                        filesCleared = true;
                    }
                }

                Toast.makeText(
                    context,
                    "Removed " + deletedPrefs + " config files & cleared plugin directory.",
                    Toast.LENGTH_LONG
                ).show();

            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(
                    context,
                    "Failed to clear plugins.",
                    Toast.LENGTH_SHORT
                ).show();
            }
        });

        builder.setNegativeButton(
            "Cancel",
            (dialog, id) -> dialog.dismiss()
        );

        AlertDialog dialog = builder.create();
        dialog.show();

        Button posButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        Button negButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

        if (posButton != null) {
            posButton.setBackgroundTintList(null);
            posButton.setBackgroundResource(R.drawable.golden_focus_selector);
            posButton.setTextColor(Color.parseColor("#FFB300"));
            posButton.setFocusable(true);
        }

        if (negButton != null) {
            negButton.setBackgroundTintList(null);
            negButton.setBackgroundResource(R.drawable.golden_focus_selector);
            negButton.setTextColor(Color.WHITE);
            negButton.setFocusable(true);
        }
    }

    public static boolean isLocalhost(String host) {
        if (host == null) return false;
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("localhost") || lower.equals("127.0.0.1") || lower.equals("::1") || lower.equals("0.0.0.0");
    }

    public static void bypassSslForLocalhost(HttpsURLConnection httpsConn) throws Exception {
        TrustManager[] trustAllCerts = new TrustManager[]{
            new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {}

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {}

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }
        };

        SSLContext sc = SSLContext.getInstance("TLS");
        sc.init(null, trustAllCerts, new java.security.SecureRandom());

        httpsConn.setSSLSocketFactory(sc.getSocketFactory());
        httpsConn.setHostnameVerifier((hostname, session) -> true);
    }

    public static void checkPluginAndStartService(Context context, int targetPort, boolean showToast, boolean isPremium) {

        if (targetPort != 8180) {
            return;
        }

        if (!isPremium) {
            Log.d("DRM_LAUNCHER", "User is not premium. Skipping DRM activation.");
            return;
        }

        SharedPreferences sharedPreferences = context.getSharedPreferences("plugins_pref", Context.MODE_PRIVATE);

        boolean autoActivate = sharedPreferences.getBoolean("auto_activate_8180", true);
        if (!autoActivate) {
            Log.d("DRM_LAUNCHER", "Auto activation of playlist for port 8180 is turned off.");
            return;
        }

        String pluginsJson = sharedPreferences.getString("plugins", "[]");

        boolean isPluginInstalled = false;

        try {
            JSONArray pluginsArray = new JSONArray(pluginsJson);
            for (int i = 0; i < pluginsArray.length(); i++) {
                JSONObject plugin = pluginsArray.getJSONObject(i);

                if (plugin.optInt("port", -1) == targetPort) {
                    isPluginInstalled = true;
                    break;
                }
            }
        } catch (JSONException e) {
            Log.e("DRM_LAUNCHER", "Error parsing plugins configuration payload", e);
        }

        if (isPluginInstalled) {
            Log.d("DRM_LAUNCHER", "Plugin found on port " + targetPort + ". Starting DRM activation service...");
            Intent serviceIntent = new Intent(context, DrmActivationService.class);
            serviceIntent.putExtra("port", targetPort);
            serviceIntent.putExtra("toast", showToast);
            context.startService(serviceIntent);
        } else {
            Log.d("DRM_LAUNCHER", "Target port " + targetPort + " not found or not active. Skipping activation.");
        }
    }

    public static void updateAllPlaylistsInBackground(Context context) {
        Executors.newSingleThreadExecutor().execute(() -> {

            List<Plugin> plugins = PluginStorage.load(context); 

            if (plugins == null || plugins.isEmpty()) {
                Log.d("PLAYLIST_UPDATER", "No plugins found to update.");
                return;
            }

            Log.d("PLAYLIST_UPDATER", "Starting background update for " + plugins.size() + " plugins.");

            for (Plugin plugin : plugins) { 
                String targetPlaylistUrl = plugin.playlist; 
                int targetPort = plugin.port;


                if (targetPlaylistUrl == null || targetPlaylistUrl.isEmpty() ||
                    targetPlaylistUrl.startsWith("content://") || targetPlaylistUrl.startsWith("file://")) {
                    Log.d("PLAYLIST_UPDATER", "Skipping port " + targetPort + " (No valid network playlist URL)");
                    continue;
                }

                boolean isLocal = false;
                try {
                    URL u = new URL(targetPlaylistUrl);
                    isLocal = isLocalhost(u.getHost());
                } catch (Exception ignored) {}

                String checkUrl = (plugin.server_check_url != null && !plugin.server_check_url.isEmpty())
                        ? plugin.server_check_url : targetPlaylistUrl;

                if (isLocal) {
                    boolean isPremium = TxVerify.isPremium(context);
                    checkPluginAndStartService(context, targetPort, false, isPremium);

                    if (!PluginUtils.isRunning(checkUrl, plugin.tool)) {
                        Log.w("PLAYLIST_UPDATER", "Local server for port " + targetPort + " is not running. Skipping background update.");
                        continue;
                    }
                }

                HttpURLConnection connection = null;
                try {
                    URL url = new URL(targetPlaylistUrl);
                    connection = (HttpURLConnection) url.openConnection();

                    // Bypass SSL verification for localhost / 127.0.0.1
                    if (connection instanceof HttpsURLConnection && isLocalhost(url.getHost())) {
                        bypassSslForLocalhost((HttpsURLConnection) connection);
                    }
                    
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(10000);
                    connection.setRequestMethod("GET");

                    int responseCode = -1;
                    try {
                        responseCode = connection.getResponseCode();
                    } catch (ConnectException | SocketTimeoutException e) {
                        if (isLocal) {
                            String fallbackUrl = null;
                            if (targetPlaylistUrl.contains("localhost")) {
                                fallbackUrl = targetPlaylistUrl.replace("localhost", "127.0.0.1");
                            } else if (targetPlaylistUrl.contains("127.0.0.1")) {
                                fallbackUrl = targetPlaylistUrl.replace("127.0.0.1", "localhost");
                            }
                            if (fallbackUrl != null) {
                                connection.disconnect();
                                URL fUrl = new URL(fallbackUrl);
                                connection = (HttpURLConnection) fUrl.openConnection();
                                if (connection instanceof HttpsURLConnection && isLocalhost(fUrl.getHost())) {
                                    bypassSslForLocalhost((HttpsURLConnection) connection);
                                }
                                connection.setConnectTimeout(10000);
                                connection.setReadTimeout(10000);
                                connection.setRequestMethod("GET");
                                responseCode = connection.getResponseCode();
                            } else {
                                throw e;
                            }
                        } else {
                            throw e;
                        }
                    }

                    if (responseCode == HttpURLConnection.HTTP_OK) {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
                        StringBuilder result = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            result.append(line).append("\n");
                        }
                        reader.close();
                        String content = result.toString();

                        List<ChannelModel> channels = M3UParser.parse(content); 

                        if (!channels.isEmpty()) {
                            String portStr = String.valueOf(targetPort);

                            if (M3UParser.existsInPrefs(context, portStr)) { 
                                List<ChannelModel> existingChannels = M3UParser.getFromPrefs(context, portStr); 
                                Set<String> favoriteUrls = new HashSet<>();

                                for (ChannelModel oldCh : existingChannels) {
                                    if (oldCh.isFavorite && oldCh.url != null) { 
                                        favoriteUrls.add(oldCh.url);
                                    }
                                }

                                for (ChannelModel newCh : channels) {
                                    if (newCh.url != null && favoriteUrls.contains(newCh.url)) {
                                        newCh.isFavorite = true;
                                    }
                                }
                            }

                            M3UParser.saveToPrefs(context, portStr, channels); 
                            M3UParser.saveEpgUrls(context, portStr, M3UParser.extractEpgUrls(content));
                            Log.d("PLAYLIST_UPDATER", "Playlist for port " + targetPort + " successfully updated.");
                        } else {
                            Log.w("PLAYLIST_UPDATER", "Parsed playlist is empty for port " + targetPort);
                        }
                    } else {
                        Log.e("PLAYLIST_UPDATER", "Failed to fetch playlist for port " + targetPort + ". HTTP Code: " + responseCode);
                    }
                } catch (ConnectException | SocketTimeoutException | UnknownHostException e) {
                    Log.w("PLAYLIST_UPDATER", "Could not connect to playlist for port " + targetPort + " (" + targetPlaylistUrl + "): " + e.getMessage());
                } catch (Exception e) {
                    Log.e("PLAYLIST_UPDATER", "Error updating playlist for port " + targetPort, e);
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }

            Log.d("PLAYLIST_UPDATER", "All plugin playlists update cycle finished.");
        });
    }

    public void ensureServerIsRunning(Context context) {
        try {
            Intent serviceIntent = new Intent();
            serviceIntent.setClassName("com.termux", "com.termux.app.RunCommandService");
            serviceIntent.setAction("com.termux.RUN_COMMAND");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/home/.skyutilz.sh");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"--run", "boot"});
            serviceIntent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
            serviceIntent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
            serviceIntent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", 1);
            context.startService(serviceIntent);

            TxUtils.checkPluginAndStartService(context,8180,false, TxVerify.isPremium(context));
        } catch (Exception e) {
            Log.e("DRM_PLAYER", "Could not start background server", e);
        }
    }

    public static boolean isValidContextForGlide(Context context) {
        if (context == null) {
            return false;
        }
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                Activity activity = (Activity) current;
                return !activity.isDestroyed() && !activity.isFinishing();
            }
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == null || base == current) {
                break;
            }
            current = base;
        }
        return true;
    }

    public static void showPremiumDialog(Context context) {
        if (context == null) return;
        Intent intent = new Intent(context, TxPremiumDialogActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    public static void setupActivatePremiumMenuItem(Context context, Menu menu) {
        if (context == null || menu == null) return;
        MenuItem item = menu.findItem(R.id.menu_activate_premium);
        boolean isPremium = TxVerify.isPremium(context);

        if (isPremium) {
            if (item != null) {
                item.setVisible(false);
            }
        } else {
            if (item == null) {
                item = menu.add(Menu.NONE, R.id.menu_activate_premium, -100, "💎  Activate Premium");
            } else {
                item.setVisible(true);
            }

            SpannableStringBuilder title = new SpannableStringBuilder("💎  Activate Premium");
            int goldColor = Color.parseColor("#FFD700");
            title.setSpan(new ForegroundColorSpan(goldColor), 0, title.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            item.setTitle(title);

            try {
                Drawable icon = ContextCompat.getDrawable(context, R.drawable.tx_star);
                if (icon != null) {
                    icon = DrawableCompat.wrap(icon.mutate());
                    DrawableCompat.setTint(icon, goldColor);
                    item.setIcon(icon);
                }
            } catch (Exception ignored) {}
        }
    }

    public static void forceShowPopupMenuIcons(Object popup) {
        if (popup == null) return;
        try {
            Method method = popup.getClass().getMethod("setForceShowIcon", boolean.class);
            method.invoke(popup, true);
            return;
        } catch (Throwable ignored) {}

        try {
            Field field = popup.getClass().getDeclaredField("mPopup");
            field.setAccessible(true);
            Object menuPopupHelper = field.get(popup);
            if (menuPopupHelper != null) {
                Class<?> cls = Class.forName(menuPopupHelper.getClass().getName());
                Method setForceIcons = cls.getMethod("setForceShowIcon", boolean.class);
                setForceIcons.invoke(menuPopupHelper, true);
            }
        } catch (Throwable ignored) {}
    }

    public static void applyPopupMenuDividers(Context context, Object popup) {
        if (popup == null || context == null) return;
        try {
            Field field = popup.getClass().getDeclaredField("mPopup");
            field.setAccessible(true);
            Object menuPopupHelper = field.get(popup);
            if (menuPopupHelper != null) {
                Method getListViewMethod = menuPopupHelper.getClass().getMethod("getListView");
                ListView listView = (ListView) getListViewMethod.invoke(menuPopupHelper);
                if (listView != null) {
                    float density = context.getResources().getDisplayMetrics().density;
                    int whiteColor = Color.parseColor("#60FFFFFF"); // Visible white divider
                    float lineHeight = 1.5f * density;
                    int dividerSpace = (int) (6 * density);

                    listView.setDivider(new GroupDividerDrawable(listView, whiteColor, lineHeight));
                    listView.setDividerHeight(dividerSpace);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static class GroupDividerDrawable extends Drawable {
        private final ListView listView;
        private final Paint paint;
        private final float lineHeightPx;

        public GroupDividerDrawable(ListView listView, int color, float lineHeightPx) {
            this.listView = listView;
            this.paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.paint.setColor(color);
            this.paint.setStyle(Paint.Style.FILL);
            this.lineHeightPx = lineHeightPx;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (listView == null || listView.getAdapter() == null) return;

            ListAdapter adapter = listView.getAdapter();
            int childCount = listView.getChildCount();

            for (int i = 0; i < childCount - 1; i++) {
                View currentChild = listView.getChildAt(i);
                View nextChild = listView.getChildAt(i + 1);

                if (currentChild == null || nextChild == null) continue;

                int currentPos = listView.getPositionForView(currentChild);
                int nextPos = listView.getPositionForView(nextChild);

                if (currentPos != AdapterView.INVALID_POSITION && nextPos != AdapterView.INVALID_POSITION) {
                    Object currentItemObj = adapter.getItem(currentPos);
                    Object nextItemObj = adapter.getItem(nextPos);

                    if (currentItemObj instanceof MenuItem && nextItemObj instanceof MenuItem) {
                        MenuItem currentItem = (MenuItem) currentItemObj;
                        MenuItem nextItem = (MenuItem) nextItemObj;

                        // Only draw a white divider line when switching between different setting groups!
                        if (currentItem.getGroupId() != nextItem.getGroupId()) {
                            int top = currentChild.getBottom();
                            int bottom = nextChild.getTop();
                            int centerY = (top + bottom) / 2;

                            float density = listView.getResources().getDisplayMetrics().density;
                            int left = currentChild.getLeft() + (int) (12 * density);
                            int right = currentChild.getRight() - (int) (12 * density);

                            canvas.drawRect(left, centerY - (lineHeightPx / 2f), right, centerY + (lineHeightPx / 2f), paint);
                        }
                    }
                }
            }
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
