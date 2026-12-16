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

    private static void doBackup(Context context) {
        if (!(context instanceof Activity)) {
            Toast.makeText(context, "Error: Context is not an activity.", Toast.LENGTH_SHORT).show();
            return;
        }

        String timeStamp = new SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.getDefault()).format(new Date());
        String fileName = "CTxEngine-backup-" + timeStamp + ".bak";

        Uri targetUri = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                targetUri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            } catch (Exception e) {
                Log.w("TxUtils", "MediaStore insert failed, falling back to direct Downloads file", e);
            }
        }

        if (targetUri == null) {
            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!downloadsDir.exists()) downloadsDir.mkdirs();
            File finalBackupFile = new File(downloadsDir, fileName);
            targetUri = Uri.fromFile(finalBackupFile);
        }

        performBackupToUri(context, targetUri);
    }

    public static void performBackupToUri(Context context, Uri targetUri) {
        if (!(context instanceof Activity)) return;

        AlertDialog progressDialog = createProgressDialog(context, "Backing up data...\nThis may take a moment.");
        progressDialog.show();

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            new Thread(() -> {
                File tempZip = new File(context.getCacheDir(), "temp_backup.zip");
                try {
                    File dataDir = context.getFilesDir().getParentFile();
                    File homeDir = new File(dataDir, "files/home");
                    File prefsDir = new File(dataDir, "shared_prefs");

                    List<File> dirsToZip = new ArrayList<>();
                    if (homeDir.exists()) dirsToZip.add(homeDir);
                    if (prefsDir.exists()) dirsToZip.add(prefsDir);

                    zipDirectories(dataDir, dirsToZip.toArray(new File[0]), tempZip);

                    try (InputStream fis = new FileInputStream(tempZip);
                         OutputStream os = context.getContentResolver().openOutputStream(targetUri)) {

                        if (os == null) {
                            throw new IOException("Failed to open output stream for target file.");
                        }

                        // Write Magic Header (1.C)
                        os.write(MAGIC_HEADER);

                        // Write XOR-encoded Payload
                        byte[] buffer = new byte[8192];
                        int bytesRead;
                        while ((bytesRead = fis.read(buffer)) != -1) {
                            for (int i = 0; i < bytesRead; i++) {
                                buffer[i] = (byte) (buffer[i] ^ XOR_KEY);
                            }
                            os.write(buffer, 0, bytesRead);
                        }
                        os.flush();
                    }

                    ((Activity) context).runOnUiThread(() -> {
                        progressDialog.dismiss();
                        Toast.makeText(context, "Backup saved to Downloads folder!", Toast.LENGTH_LONG).show();
                    });

                } catch (Exception e) {
                    Log.e("TxUtils", "Backup failed", e);
                    ((Activity) context).runOnUiThread(() -> {
                        progressDialog.dismiss();
                        Toast.makeText(context, "Backup Failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                } finally {
                    if (tempZip.exists()) {
                        tempZip.delete();
                    }
                }
            }).start();
        }, 100);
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


    private static void zipDirectories(File rootDir, File[] targetDirs, File zipFile) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (File dir : targetDirs) {
                if (dir.exists()) {
                    zipFileOrDirectory(dir, rootDir, zos);
                }
            }
        }
    }

    private static void zipFileOrDirectory(File fileToZip, File rootDir, ZipOutputStream zos) throws IOException {
        String rootPath = rootDir.getAbsolutePath();
        if (!rootPath.endsWith(File.separator)) {
            rootPath += File.separator;
        }

        String absolutePath = fileToZip.getAbsolutePath();
        String relativePath = absolutePath;

        if (absolutePath.startsWith(rootPath)) {
            relativePath = absolutePath.substring(rootPath.length());
        }

        if (fileToZip.isDirectory()) {
            if (!relativePath.isEmpty() && !relativePath.endsWith("/")) {
                relativePath += "/";
            }
            if (!relativePath.isEmpty()) {
                zos.putNextEntry(new ZipEntry(relativePath));
                zos.closeEntry();
            }

            File[] children = fileToZip.listFiles();
            if (children != null) {
                for (File childFile : children) {
                    zipFileOrDirectory(childFile, rootDir, zos);
                }
            }
        } else {
            zos.putNextEntry(new ZipEntry(relativePath));
            try (FileInputStream fis = new FileInputStream(fileToZip)) {
                byte[] buffer = new byte[1024];
                int length;
                while ((length = fis.read(buffer)) >= 0) {
                    zos.write(buffer, 0, length);
                }
            }
            zos.closeEntry();
        }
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
            if (fileUri == null) return;
            if (!(context instanceof Activity)) return;

            String fileName = getFileNameFromUri(context, fileUri);
            if (fileName == null) fileName = "";
            fileName = fileName.toLowerCase(Locale.ROOT);

            if (!fileName.startsWith("ctx") || !fileName.endsWith(".bak")) {
                Toast.makeText(context, "Invalid backup file. Only .bak files are supported.", Toast.LENGTH_LONG).show();
                return;
            }

            AlertDialog progressDialog = createProgressDialog(context, "Restoring data...\nPlease do not close the app.");
            progressDialog.show();

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                new Thread(() -> {
                    File tempZip = new File(context.getCacheDir(), "temp_restore.zip");
                    try {
                        File filesDir = context.getFilesDir();
                        File targetDir = filesDir != null ? filesDir.getParentFile() : null;
                        if (targetDir == null) {
                            throw new IOException("Cannot determine app target directory.");
                        }

                        processBackupInputStreamToTempZip(context, fileUri, tempZip);

                        try (InputStream fis = new FileInputStream(tempZip)) {
                            unzip(fis, targetDir);
                        }

                        ((Activity) context).runOnUiThread(() -> {
                            progressDialog.dismiss();
                            Toast.makeText(context, "Restore complete! Restarting app...", Toast.LENGTH_LONG).show();
                        });

                        Thread.sleep(1500);
                        restartApp(context);

                    } catch (Exception e) {
                        Log.e("TxUtils", "Restore failed", e);
                        ((Activity) context).runOnUiThread(() -> {
                            progressDialog.dismiss();
                            Toast.makeText(context, "Restore failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        });
                    } finally {
                        if (tempZip.exists()) {
                            tempZip.delete();
                        }
                    }
                }).start();
            }, 100);
        }
    }

    private static void processBackupInputStreamToTempZip(Context context, Uri fileUri, File tempZip) throws IOException {
        byte[] header = new byte[MAGIC_HEADER.length];
        boolean hasHeader = false;

        try (InputStream is = context.getContentResolver().openInputStream(fileUri)) {
            if (is == null) {
                throw new IOException("Cannot open input stream for URI: " + fileUri);
            }
            int read = is.read(header);
            if (read == MAGIC_HEADER.length && Arrays.equals(header, MAGIC_HEADER)) {
                hasHeader = true;
            }
        }

        try (InputStream is = context.getContentResolver().openInputStream(fileUri);
             FileOutputStream fos = new FileOutputStream(tempZip)) {

            if (is == null) {
                throw new IOException("Cannot open input stream for URI: " + fileUri);
            }

            if (hasHeader) {
                long skipped = 0;
                while (skipped < MAGIC_HEADER.length) {
                    long s = is.skip(MAGIC_HEADER.length - skipped);
                    if (s <= 0) break;
                    skipped += s;
                }
            }

            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = is.read(buffer)) != -1) {
                for (int i = 0; i < bytesRead; i++) {
                    buffer[i] = (byte) (buffer[i] ^ XOR_KEY);
                }
                fos.write(buffer, 0, bytesRead);
            }
            fos.flush();
        }

        try (FileInputStream fis = new FileInputStream(tempZip)) {
            byte[] zipMagic = new byte[4];
            int read = fis.read(zipMagic);
            if (read < 4 || zipMagic[0] != 0x50 || zipMagic[1] != 0x4B || zipMagic[2] != 0x03 || zipMagic[3] != 0x04) {
                throw new IOException("Invalid backup file: zip header signature mismatch.");
            }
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

    public static void restartApp(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());

        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_NEW_TASK);

            context.startActivity(intent);

            if (context instanceof Activity) {
                ((Activity) context).finish();
            }

            Log.d("SkyLog", "Out Of The App - Restarting");
            System.exit(0);
        }
    }

    private static void unzip(InputStream inputStream, File targetDir) throws IOException {
        String targetCanonical = targetDir.getCanonicalPath();
        try (ZipInputStream zis = new ZipInputStream(inputStream)) {
            ZipEntry zipEntry;
            while ((zipEntry = zis.getNextEntry()) != null) {
                File newFile = new File(targetDir, zipEntry.getName());
                String fileCanonical = newFile.getCanonicalPath();

                if (!fileCanonical.startsWith(targetCanonical + File.separator) && !fileCanonical.equals(targetCanonical)) {
                    throw new SecurityException("Zip entry is outside target directory: " + zipEntry.getName());
                }

                if (zipEntry.isDirectory()) {
                    newFile.mkdirs();
                } else {
                    if (newFile.getParentFile() != null) {
                        newFile.getParentFile().mkdirs();
                    }
                    try (FileOutputStream fos = new FileOutputStream(newFile)) {
                        byte[] buffer = new byte[8192];
                        int length;
                        while ((length = zis.read(buffer)) > 0) {
                            fos.write(buffer, 0, length);
                        }
                    }

                    if ("run.bin".equals(newFile.getName()) || zipEntry.getName().endsWith(".sh")) {
                        newFile.setExecutable(true, false);
                    }
                }
                zis.closeEntry();
            }
        }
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
                            deleteRecursive(child);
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

    private static void deleteRecursive(File fileOrDirectory) {
        try {
            if (fileOrDirectory.isDirectory()) {
                File[] children = fileOrDirectory.listFiles();
                if (children != null) {
                    for (File child : children) {
                        deleteRecursive(child);
                    }
                }
            }
            fileOrDirectory.delete();
        } catch(Exception e) {
            Log.d("TxUtils", String.valueOf(e));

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
