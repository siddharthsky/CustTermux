package com.termux.sky.plugins_utils;
import com.termux.sky.filehandlers.FilePickerActivity;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.Patterns;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.*;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.*;

import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.play_master.PointerWebViewActivity;
import com.termux.sky.plugin_parser.PlugDRM;
import com.termux.sky.filehandlers.FilePickerActivity;
import com.termux.sky.play_master.GenericWebActivity;
import android.view.Gravity;
import android.widget.ImageView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PluginManagerActivity extends AppCompatActivity {

    RecyclerView listView;
    Button btnAdd;

    List<Plugin> list;
    PluginAdapter adapter;

    private ImageButton btnMenu;

    private AlertDialog progressDialog;
    private ProgressBar progressBar;
    private TextView progressText;
    private TextView restartBanner;
    private LinearLayout emptyStateContainer;
    private TextView repoLinkText;

    ActivityResultLauncher<String> filePicker =
        registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            uri -> {
                if (uri != null) {
                    String fileName = getFileName(uri);
                    if (fileName != null && fileName.toLowerCase().endsWith(".json")) {
                        handleFile(uri);
                    } else {
                        handlePlaylistFile(uri);
                    }
                }
            }
        );

    ActivityResultLauncher<Intent> customFilePickerLauncher =
        registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        String path = uri.getPath();
                        if (path != null && path.toLowerCase().endsWith(".json")) {
                            handleFile(uri);
                        } else {
                            handlePlaylistFile(uri);
                        }
                    }
                }
            }
        );


    private PluginSetupManager setupManager;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.plugin_manager_activity);

        setupManager = new PluginSetupManager(this, new PluginSetupManager.InstallCallback() {
            @Override
            public void onShowProgress(String title) {
                showProgress(title);
            }

            @Override
            public void onUpdateProgress(int progress) {
                updateProgress(progress);
            }

            @Override
            public void onHideProgress() {
                hideProgress();
            }

            @Override
            public void onError(String message, Exception e) {
                handleError(message, e);
            }

            @Override
            public void onRestartRequired() {
                runOnUiThread(() -> checkRestartRequired());
            }
        });

        listView = findViewById(R.id.pluginList);
        btnAdd = findViewById(R.id.btnAdd);
        restartBanner = findViewById(R.id.restartBanner);

        emptyStateContainer = findViewById(R.id.emptyStateContainer);
        repoLinkText = findViewById(R.id.repoLinkText);

        PluginUpdateChecker.preloadCache(this);
        list = PluginStorage.load(this);

        adapter = new PluginAdapter(this, list, this::loginPlugin, this::updatePlugin, this::watchPlugin, this::supportPlugin, this::deletePlugin );

        listView.setLayoutManager(new LinearLayoutManager(this));
        listView.setAdapter(adapter);

        updateEmptyStateVisibility();

        btnAdd.setOnClickListener(v -> showPortInputDialog());

        btnAdd.setOnLongClickListener(v -> {
            showPortInputDialogLegacy();
            return true;
        });

        btnMenu = findViewById(R.id.btnMenu);
        btnMenu.setOnClickListener(this::showPopupMenu);

        repoLinkText.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(this, GenericWebActivity.class);
                intent.putExtra("url", "https://siddharthsky.github.io/ctx-plugins/");
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);

                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "Unable to open url", Toast.LENGTH_SHORT).show();
            }
        });

    }

    @Override
    protected void onResume() {
        super.onResume();
        checkRestartRequired();
        refreshPluginList();
        PluginUpdateChecker.checkUpdatesAsync(this, (hasUpdates, ports) -> {
            if (isFinishing() || isDestroyed() || adapter == null) return;
            adapter.refreshUpdateIndicators();
        });
    }

    private void refreshPluginList() {
        List<Plugin> freshList = PluginStorage.load(this);
        if (list != null && adapter != null) {
            list.clear();
            list.addAll(freshList);
            adapter.notifyDataSetChanged();
            updateEmptyStateVisibility();
        }
    }

    private void updateEmptyStateVisibility() {
        if (list == null || list.isEmpty()) {
            listView.setVisibility(View.GONE);
            if (emptyStateContainer != null) {
                emptyStateContainer.setVisibility(View.VISIBLE);
            }
        } else {
            listView.setVisibility(View.VISIBLE);
            if (emptyStateContainer != null) {
                emptyStateContainer.setVisibility(View.GONE);
            }
        }
    }

    private void checkRestartRequired() {
        SharedPreferences settings = getSharedPreferences("settings", MODE_PRIVATE);
        boolean needsRestart = settings.getBoolean("plugin_restart", false);

        if (needsRestart) {
            restartBanner.setBackground(ContextCompat.getDrawable(this, R.drawable.tv_warning_bg));
            restartBanner.setText("Action Required: Please restart the server for changes to take effect.");
            restartBanner.setVisibility(View.VISIBLE);
        } else {
            restartBanner.setVisibility(View.GONE);
        }
    }

    private void showPopupMenu(View view) {
        Context wrapper = new ContextThemeWrapper(this, R.style.PopupMenuDarkTheme);
        PopupMenu popup = new PopupMenu(wrapper, view);
        popup.getMenuInflater().inflate(R.menu.plugin_menu, popup.getMenu());

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_add_url) {
                showUrlInputDialog();
                Toast.makeText(this, "Add M3U URL...", Toast.LENGTH_SHORT).show();
                Log.d("PlugDRM","Cleared fav.");
                return true;
            } else if (id == R.id.menu_add_json) {

                new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                    .setTitle("Security Warning")
                    .setIcon(R.drawable.tx_warning_amber)
                    .setMessage(
                        "JSON plugins can execute scripts and run commands on your device.\n\n" +
                            "Installing unknown plugins may be dangerous and can damage your data, " +
                            "device environment, or compromise security.\n\n" +
                            "Only install plugins from trusted or official sources.\n\n" +
                            "The developer is not responsible for any damage caused by third-party plugins."
                    )
                    .setPositiveButton("I Understand", (dialog, which) -> {
                        Intent intent = new Intent(this, FilePickerActivity.class);

                        intent.putExtra(FilePickerActivity.EXTRA_FILTERS, new String[]{".json"});
                        customFilePickerLauncher.launch(intent);


                    })
                    .setNegativeButton("Cancel", null)
                    .show();

                return true;
            } else if  (id == R.id.menu_repo_url) {
                Intent intent = new Intent(this, GenericWebActivity.class);
                intent.putExtra("url", "https://siddharthsky.github.io/ctx-plugins/");
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);

                startActivity(intent);
            }
            return false;
        });
        popup.show();
    }

    private void handleFile(Uri uri) {
        if (uri == null) return;

        try {
            InputStream is;
            if ("file".equals(uri.getScheme())) {
                is = new FileInputStream(new File(uri.getPath()));
            } else {
                is = getContentResolver().openInputStream(uri);
            }

            if (is == null) {
                Toast.makeText(this, "Could not open file", Toast.LENGTH_SHORT).show();
                return;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(is));
            StringBuilder sb = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            // JSON parse
            Plugin p = PluginUtils.parse(sb.toString());

            if (p != null) {
                for (Plugin existing : list) {
                    if (existing.port == p.port) {
                        Toast.makeText(this, "Plugin on port " + p.port + " already exists", Toast.LENGTH_SHORT).show();
                        return;
                    }
                }

                setupManager.initPlugin(
                    p.port,
                    p.repo,
                    p.repo_branch,
                    p.start,
                    p.bin_download,
                    p.post_install_script,
                    p.pkg
                );

                list.add(p);
                PluginStorage.save(this, list);
                adapter.notifyDataSetChanged();

                Toast.makeText(this, "Plugin added and initializing...", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Invalid JSON format", Toast.LENGTH_SHORT).show();
            }

        } catch (Exception e) {
            Log.e("PluginManager", "Error reading file:", e);
            Toast.makeText(this, "Error reading file", Toast.LENGTH_SHORT).show();
        }
    }


    private void showPortInputDialogLegacy() {

        int dp16 = (int) (16 * getResources().getDisplayMetrics().density);
        int dp20 = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp20, dp16, dp20, dp16);

        TextView warning = new TextView(this);
        warning.setText("This feature is for advanced users. If you don't know what this is, please cancel.");
        warning.setTextColor(Color.LTGRAY);
        warning.setTextSize(14f);
        warning.setPadding(0, 0, 0, dp16);
        container.addView(warning);

        final TextView tapPrompt = new TextView(this);
        tapPrompt.setText("Double tap to enter code...");
        tapPrompt.setTextColor(Color.parseColor("#FFD700"));
        tapPrompt.setTextSize(16f);
        tapPrompt.setGravity(android.view.Gravity.CENTER);
        tapPrompt.setPadding(0, dp16, 0, dp16);
        container.addView(tapPrompt);

        final EditText input = new EditText(this);
        input.setHint("Experimental Plugin code");
        input.setTextSize(16f);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setVisibility(View.GONE);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);

        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.setBackgroundResource(R.drawable.edittext_bg);

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        inputParams.bottomMargin = dp16;
        input.setLayoutParams(inputParams);

        container.addView(input);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Experimental Plugins")
            .setView(container)
            .setIcon(R.drawable.tx_warning_amber)
            .setPositiveButton("Load", null)
            .setNegativeButton("Cancel", null)
            .create();

        tapPrompt.setOnClickListener(new View.OnClickListener() {
            private long lastClickTime = 0;
            @Override
            public void onClick(View v) {
                long clickTime = System.currentTimeMillis();
                if (clickTime - lastClickTime < 300) {
                    tapPrompt.setVisibility(View.GONE);
                    input.setVisibility(View.VISIBLE);
                    input.requestFocus();

                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
                lastClickTime = clickTime;
            }
        });

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                Button posButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (posButton != null) posButton.performClick();
                return true;
            }
            return false;
        });

        dialog.setOnShowListener(d -> {
            Button loadButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Button cancelButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

            Button[] buttons = {loadButton, cancelButton};
            for (Button b : buttons) {
                if (b != null) {
                    b.setBackgroundTintList(null);
                    b.setBackgroundResource(R.drawable.golden_focus_selector);
                    b.setTextColor(Color.WHITE);
                    b.setFocusable(true);
                }
            }

            if (loadButton != null) {
                loadButton.setTextColor(Color.parseColor("#FFD700"));

                loadButton.setOnClickListener(v -> {

                    if (input.getVisibility() != View.VISIBLE) {
                        Toast.makeText(this, "Please unlock the input first", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    String port = input.getText().toString().trim();

                    if (port.isEmpty()) {
                        input.setError("Enter plugin code");
                        Toast.makeText(this, "Please enter a valid plugin code", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    fetchPluginFromServer(port, true);
                    dialog.dismiss();
                });
            }
        });

        dialog.show();
    }

    private void showPortInputDialog() {

        int dp16 = (int) (16 * getResources().getDisplayMetrics().density);
        int dp20 = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp20, dp16, dp20, dp16);

        TextView info = new TextView(this);
        info.setText("Enter the 4-digit code to load a new plugin.");
        info.setTextColor(Color.LTGRAY);
        info.setTextSize(14f);
        info.setPadding(0, 0, 0, dp16);
        container.addView(info);

        final EditText input = new EditText(this);
        input.setHint("Enter plugin code");
        input.setTextSize(16f);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setMaxLines(1);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);

        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.setBackgroundResource(R.drawable.edittext_bg);

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        inputParams.bottomMargin = dp16;
        input.setLayoutParams(inputParams);

        container.addView(input);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Add Plugin")
            .setView(container)
            .setPositiveButton("Load", null)
            .setNegativeButton("Cancel", null)
            .create();

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                Button posButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (posButton != null) posButton.performClick();
                return true;
            }
            return false;
        });

        dialog.setOnShowListener(d -> {
            Button loadButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Button cancelButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);

            Button[] buttons = {loadButton, cancelButton};
            for (Button b : buttons) {
                if (b != null) {
                    b.setBackgroundTintList(null);
                    b.setBackgroundResource(R.drawable.golden_focus_selector);
                    b.setTextColor(Color.WHITE);
                    b.setFocusable(true);
                }
            }

            if (loadButton != null) {
                loadButton.setTextColor(Color.parseColor("#FFD700"));

                loadButton.setOnClickListener(v -> {
                    String port = input.getText().toString().trim();

                    if (port.isEmpty()) {
                        input.setError("Enter plugin code");
                        Toast.makeText(this, "Enter plugin code", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    fetchPluginFromServer(port, false);
                    dialog.dismiss();
                });
            }

            input.requestFocus();
        });

        dialog.show();
    }


    private void fetchPluginFromServer(String port, Boolean debug) {

        new Thread(() -> {
            try {

                String urlStr =
                    (debug
                        ? "https://raw.githubusercontent.com/siddharthsky/Extrix/refs/heads/main/Misc/" // true
                        : "https://raw.githubusercontent.com/siddharthsky/ctx-plugins/refs/heads/main/plugins/" ) // false
                        + port.trim() + ".json";


                URL url = new URL(urlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(3000);

                int code = conn.getResponseCode();

                if (code != 200) {
                    runOnUiThread(() ->
                        Toast.makeText(this, "Plugin not found", Toast.LENGTH_SHORT).show());
                    return;
                }

                BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream())
                );
                StringBuilder sb = new StringBuilder();
                String line;

                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }

                br.close();

                Plugin p = PluginUtils.parse(sb.toString());

                runOnUiThread(() -> {
                    if (p != null) {
                        if (debug != null) {
                            p.experimental = debug;
                        }

                        for (Plugin existing : list) {
                            if (existing.port == Integer.parseInt(port)) {
                                Toast.makeText(this, "Plugin already added", Toast.LENGTH_SHORT).show();
                                return;
                            }
                        }

                        setupManager.initPlugin(p.port, p.repo, p.repo_branch, p.start, p.bin_download, p.post_install_script, p.pkg);

                        list.add(p);

                        updateEmptyStateVisibility();

                        PluginStorage.save(this, list);
                        adapter.notifyDataSetChanged();

                        Toast.makeText(this, "Plugin loaded", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Invalid JSON", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                Log.e("PluginManager", "Error loading plugin for port " + port, e);

                runOnUiThread(() ->
                    Toast.makeText(this, "Error loading plugin", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void deletePlugin(Plugin plugin, int position) {
        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Delete Plugin")
            .setMessage("Are you sure you want to remove the plugin: " + plugin.title + "?")
            .setPositiveButton("Delete", (d, w) -> {

                if (plugin.uninstall_script != null && !plugin.uninstall_script.trim().isEmpty()) {
                    setupManager.executeUninstallScriptFromCache(plugin.uninstall_script.trim(), plugin.port);
                }

                if (plugin.pkg != null && plugin.pkg.length > 0) {
                    setupManager.writeUninstallPackagesTempFile(plugin.port, plugin.pkg);
                }

                list.remove(position);
                PluginUpdateChecker.clearPluginState(this, plugin.port);
                PluginStorage.save(this, list);
                adapter.notifyItemRemoved(position);

                String prefName = "port_" + plugin.port;
                getSharedPreferences(prefName, MODE_PRIVATE).edit().clear().commit();

                boolean apiDeleted = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    apiDeleted = deleteSharedPreferences(prefName);
                }

                if (!apiDeleted) {
                    File dataDir = new File(getApplicationInfo().dataDir, "shared_prefs");
                    File prefFile = new File(dataDir, prefName + ".xml");
                    File backupFile = new File(dataDir, prefName + ".bak");

                    if (prefFile.exists()) prefFile.delete();
                    if (backupFile.exists()) backupFile.delete();
                }

                File baseDir = new File(getFilesDir(), "home/plugins");
                File pluginDir = new File(baseDir, String.valueOf(plugin.port));
                if (pluginDir.exists()) {
                    deleteRecursive(pluginDir);
                }

                File zip = new File(getCacheDir(), plugin.port + ".zip");
                if (zip.exists()) {
                    zip.delete();
                }

                setupManager.restart_request();
                Toast.makeText(this, "Plugin " + plugin.port + " deleted", Toast.LENGTH_SHORT).show();

                updateEmptyStateVisibility();

            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void loginPlugin(Plugin plugin, int position) {
        if (plugin == null || plugin.login_url == null) return;

        String originalUrl = plugin.login_url;
        String targetUrl = originalUrl;
        String localIp = TxUtils.getLocalIpAddress(this);

        if (localIp != null && !localIp.isEmpty()) {
            targetUrl = targetUrl.replace("localhost", localIp).replace("127.0.0.1", localIp);
        }

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_plugin_login, null);

        TextView tvSubtitle = dialogView.findViewById(R.id.tv_login_dialog_subtitle);
        TextView tvUrl = dialogView.findViewById(R.id.tv_login_url);
        Button btnCopyUrl = dialogView.findViewById(R.id.btn_copy_login_url);

        View containerQrSection = dialogView.findViewById(R.id.container_qr_section);
        ImageView imgQr = dialogView.findViewById(R.id.img_login_qr);

        Button btnCancel = dialogView.findViewById(R.id.btn_cancel_login);
        Button btnOpenWeb = dialogView.findViewById(R.id.btn_open_login_web);

        boolean isTv = TxUtils.isTVDevice(this);

        if (tvSubtitle != null) {
            String pluginTitle = (plugin.title != null && !plugin.title.isEmpty()) ? plugin.title : "Plugin";
            if (isTv) {
                tvSubtitle.setText("Login to " + pluginTitle + " via web page or mobile QR code");
            } else {
                tvSubtitle.setText("Login to " + pluginTitle + " via web page");
            }
        }

        if (tvUrl != null) {
            tvUrl.setText(originalUrl);
        }

        if (btnCopyUrl != null) {
            btnCopyUrl.setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Login URL", originalUrl));
                    Toast.makeText(this, "Login URL copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (containerQrSection != null) {
            containerQrSection.setVisibility(isTv ? View.VISIBLE : View.GONE);
        }

        if (isTv && imgQr != null) {
            float density = getResources().getDisplayMetrics().density;
            int qrSizePx = (int) (180 * density);
            android.graphics.Bitmap qrBitmap = TxUtils.generateQrCode(targetUrl, qrSizePx);
            if (qrBitmap != null) {
                imgQr.setImageBitmap(qrBitmap);
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                .setView(dialogView)
                .create();

        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> dialog.dismiss());
        }

        if (btnOpenWeb != null) {
            btnOpenWeb.setOnClickListener(v -> {
                dialog.dismiss();
                Intent intent = new Intent(this, WebViewLoginActivity.class);
                intent.putExtra("url", originalUrl);
                startActivity(intent);
            });
            btnOpenWeb.requestFocus();
        }

        dialog.show();
    }

    private void updatePlugin(Plugin plugin, int position) {
        showProgress("Checking for plugin updates...");

        new Thread(() -> {
            Plugin fetchedLatest = PluginUpdateChecker.fetchRemotePlugin(plugin.port, plugin.experimental);
            Integer remoteCode = (fetchedLatest != null)
                ? PluginUpdateChecker.parseVersionCode(fetchedLatest.version)
                : null;

            if (fetchedLatest != null) {
                PluginUpdateChecker.updateCachedRemoteVersion(
                    PluginManagerActivity.this,
                    plugin.port,
                    plugin.experimental,
                    remoteCode
                );
            }

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                hideProgress();

                Integer localCode = PluginUpdateChecker.parseVersionCode(plugin.version);
                String currentVer = (localCode != null) ? String.valueOf(localCode) : "N/A";
                String latestVer = (remoteCode != null) ? String.valueOf(remoteCode) : "N/A";

                StringBuilder msg = new StringBuilder();
                msg.append(plugin.title).append(" (Port: ").append(plugin.port).append(")\n\n");
                msg.append("Installed Version: ").append(currentVer).append("\n");
                msg.append("Latest Version: ").append(latestVer);

                if (localCode != null && remoteCode != null && localCode >= remoteCode) {
                    msg.append("\n\nYou already have the latest version installed.");
                }

                if (fetchedLatest != null && fetchedLatest.changelog != null && !fetchedLatest.changelog.trim().isEmpty()) {
                    String formattedChangelog = fetchedLatest.changelog.trim()
                            .replace("\\n", "\n")
                            .replace("/n", "\n");
                    msg.append("\n\n📋 What's New:\n").append(formattedChangelog);
                }

                msg.append("\n\n⚠️ Warning: Updating will replace plugin files. User data (such as login sessions and favorites) might be reset or lost during the update process.");

                ScrollView scrollView = new ScrollView(PluginManagerActivity.this);
                scrollView.setFocusable(true);
                scrollView.setFocusableInTouchMode(true);

                TextView textView = new TextView(PluginManagerActivity.this);
                int padPx = (int) (20 * getResources().getDisplayMetrics().density);
                textView.setPadding(padPx, padPx, padPx, padPx);
                textView.setText(msg.toString());
                textView.setTextColor(0xFFFFFFFF);
                textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                textView.setLineSpacing(0, 1.2f);
                textView.setFocusable(true);

                scrollView.addView(textView);

                new AlertDialog.Builder(PluginManagerActivity.this, R.style.GoldenFocusDialogTheme)
                    .setTitle("Update Plugin?")
                    .setView(scrollView)
                    .setPositiveButton("Update", (d, w) ->
                        performPluginUpdateExecution(plugin, fetchedLatest)
                    )
                    .setNegativeButton("Cancel", null)
                    .show();
            });
        }).start();
    }

    private void performPluginUpdateExecution(Plugin plugin, Plugin fetchedLatest) {
        if (plugin == null) return;

        // Resolve target install parameters without mutating the stored plugin yet
        String targetRepo = (fetchedLatest != null && fetchedLatest.repo != null) ? fetchedLatest.repo : plugin.repo;
        String targetRepoBranch = (fetchedLatest != null && fetchedLatest.repo_branch != null) ? fetchedLatest.repo_branch : plugin.repo_branch;
        String targetStart = (fetchedLatest != null && fetchedLatest.start != null) ? fetchedLatest.start : plugin.start;
        String targetBinDownload = (fetchedLatest != null && fetchedLatest.bin_download != null) ? fetchedLatest.bin_download : plugin.bin_download;
        String targetPostInstall = (fetchedLatest != null && fetchedLatest.post_install_script != null) ? fetchedLatest.post_install_script : plugin.post_install_script;
        String[] targetPkg = (fetchedLatest != null && fetchedLatest.pkg != null) ? fetchedLatest.pkg : plugin.pkg;

        final Context appCtx = getApplicationContext();

        setupManager.initPlugin(
            plugin.port,
            targetRepo,
            targetRepoBranch,
            targetStart,
            targetBinDownload,
            targetPostInstall,
            targetPkg,
            () -> {
                // Commit metadata and clear indicator only after download & extraction succeed
                if (fetchedLatest != null) {
                    mergePluginFields(plugin, fetchedLatest);
                    PluginStorage.save(appCtx, list);
                }

                PluginUpdateChecker.markUpdated(appCtx, plugin.port, plugin.version);

                if (!isFinishing() && !isDestroyed() && adapter != null) {
                    int idx = findPluginPositionByPort(plugin.port);
                    if (idx != -1) {
                        adapter.notifyItemChanged(idx);
                    } else {
                        adapter.refreshUpdateIndicators();
                    }
                    Toast.makeText(PluginManagerActivity.this, plugin.title + " updated", Toast.LENGTH_SHORT).show();
                }
            }
        );
    }

    private void mergePluginFields(Plugin target, Plugin source) {
        if (target == null || source == null) return;
        if (source.title != null) target.title = source.title;
        if (source.version != null) target.version = source.version;
        if (source.changelog != null) target.changelog = source.changelog;
        if (source.repo != null) target.repo = source.repo;
        if (source.repo_branch != null) target.repo_branch = source.repo_branch;
        if (source.bin_download != null) target.bin_download = source.bin_download;
        if (source.playlist != null) target.playlist = source.playlist;
        if (source.playlist_h != null) target.playlist_h = source.playlist_h;
        if (source.server_check_url != null) target.server_check_url = source.server_check_url;
        if (source.login_url != null) target.login_url = source.login_url;
        if (source.watch_url != null) target.watch_url = source.watch_url;
        if (source.support_url != null) target.support_url = source.support_url;
        if (source.pkg != null) target.pkg = source.pkg;
        if (source.post_install_script != null) target.post_install_script = source.post_install_script;
        if (source.uninstall_script != null) target.uninstall_script = source.uninstall_script;
        if (source.updatable != null) target.updatable = source.updatable;
        if (source.start != null) target.start = source.start;
        if (source.tool != null) target.tool = source.tool;
        if (source.app_start_url != null) target.app_start_url = source.app_start_url;
        if (target.experimental == null && source.experimental != null) {
            target.experimental = source.experimental;
        }
    }

    private int findPluginPositionByPort(int port) {
        if (list == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            Plugin p = list.get(i);
            if (p != null && p.port == port) {
                return i;
            }
        }
        return -1;
    }




    private void watchPlugin(Plugin plugin, int position) {

        boolean isTool = (plugin.tool != null) ? plugin.tool : false;

        if (!isTool) {
            Log.d("GIO", plugin.port + " "+plugin.playlist);

            if (TextUtils.isEmpty(plugin.playlist) && !TextUtils.isEmpty(plugin.watch_url)) {
                Log.d("GIO", "No playlist found. Starting GenericWebActivity with watch_url: " + plugin.watch_url);
                Intent intent = new Intent(this, PointerWebViewActivity.class);
                intent.putExtra("url", plugin.watch_url);
                intent.putExtra("port", plugin.port);
                startActivity(intent);
                return;
            }

            Intent intent = new Intent(this, PlugDRM.class);
            intent.putExtra("playlist_url", plugin.playlist);
            intent.putExtra("port", plugin.port);

            intent.putExtra("login_url", plugin.login_url);
            intent.putExtra("watch_url", plugin.watch_url);

            startActivity(intent);
        } else {

            Log.d("GIO", plugin.port + " "+plugin.playlist);

            Intent intent = new Intent(this, GenericWebActivity.class);
            intent.putExtra("url", plugin.playlist);
            intent.putExtra("port", plugin.port);
            startActivity(intent);

        }




    }

    private void supportPlugin(Plugin plugin, int position) {
        String openUrl = (plugin.support_url != null && !plugin.support_url.trim().isEmpty())
            ? plugin.support_url.trim()
            : (plugin.repo != null ? plugin.repo.trim() : "");

        if (openUrl.isEmpty()) {
            Toast.makeText(this, "Support URL not available", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean isGithub = openUrl.toLowerCase().contains("github");
        String title = isGithub ? "Open GitHub Page?" : "Open Support Page?";
        String msg = isGithub
            ? "Get support for " + plugin.title + " on GitHub."
            : "Open support page for " + plugin.title + "?";

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Open", (d, w) -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(openUrl)));
                } catch (Exception e) {
                    Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }


    private void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;

        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }

        if (!file.delete()) {
            Log.w("PluginDelete", "Failed to delete: " + file.getAbsolutePath());
        }
    }

    private void showProgress(String title) {

        runOnUiThread(() -> {

            progressBar = new ProgressBar(
                this,
                null,
                android.R.attr.progressBarStyleHorizontal
            );
            progressBar.setMax(100);
            progressBar.setProgress(0);

            progressText = new TextView(this);
            progressText.setText("0%");

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(50, 30, 50, 30);
            layout.addView(progressBar);
            layout.addView(progressText);

            progressDialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
                .setTitle(title)
                .setView(layout)
                .setCancelable(false)
                .show();
        });
    }

    @SuppressLint("SetTextI18n")
    private void updateProgress(int progress) {
        runOnUiThread(() -> {
            if (progressBar != null) {
                progressBar.setProgress(progress);
                progressText.setText(progress + "%");
            }
        });
    }

    private void hideProgress() {
        runOnUiThread(() -> {
            try {
                if (progressDialog != null && progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
            } catch (Exception ignored) {}
        });
    }

    private void handleError(String message, Exception e) {
        Log.e("PluginManager", message, e);

        runOnUiThread(() -> {
            hideProgress();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void showUrlInputDialog2() {
        EditText input = new EditText(this);
        input.setHint("https://example.com/playlist.m3u");
        input.setPadding(50, 20, 50, 20);

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Add M3U URL")
            .setMessage("Enter the playlist URL or select a file:")
            .setView(input)
            .setPositiveButton("Add URL", (dialog, which) -> {
                String urlString = input.getText().toString().trim();
                if (urlString.isEmpty()) {
                    Toast.makeText(this, "URL cannot be empty", Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean isValid = Patterns.WEB_URL.matcher(urlString).matches() ||
                    urlString.toLowerCase().contains("://localhost") ||
                    urlString.toLowerCase().contains("://127.0.0.1");

                if (!isValid) {
                    Toast.makeText(this, "Please enter a valid URL", Toast.LENGTH_SHORT).show();
                    return;
                }
                verifyUrlHasData(urlString);
            })
            .setNeutralButton("Choose File", (dialog, which) -> {
                Intent intent = new Intent(this, FilePickerActivity.class);
                intent.putExtra(FilePickerActivity.EXTRA_FILTERS, new String[]{".m3u", ".m3u8", ".txt"});
                customFilePickerLauncher.launch(intent);

            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showUrlInputDialog() {
        int dp8 = (int) (8 * getResources().getDisplayMetrics().density);
        int dp16 = (int) (16 * getResources().getDisplayMetrics().density);
        int dp20 = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp20, dp16, dp20, dp16);

        TextView info = new TextView(this);
        info.setText("Enter the playlist URL, paste from clipboard, or choose a local file.");
        info.setTextColor(Color.LTGRAY);
        info.setTextSize(14f);
        info.setPadding(0, 0, 0, dp16);
        container.addView(info);

        LinearLayout inputContainer = new LinearLayout(this);
        inputContainer.setOrientation(LinearLayout.HORIZONTAL);
        inputContainer.setGravity(android.view.Gravity.CENTER_VERTICAL);

        final EditText input = new EditText(this);
        input.setHint("https://example.com/playlist.m3u");
        input.setTextSize(16f);
        input.setMaxLines(1);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setBackgroundResource(R.drawable.edittext_bg);
        input.setPadding(dp16, dp16, dp16, dp16);

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f
        );
        inputParams.rightMargin = dp8;
        input.setLayoutParams(inputParams);
        inputContainer.addView(input);

        Button btnPaste = new Button(this);
        btnPaste.setText("Paste");
        btnPaste.setTextColor(Color.parseColor("#FFD700"));
        btnPaste.setBackgroundResource(R.drawable.golden_focus_selector);
        btnPaste.setFocusable(true);

        btnPaste.setOnClickListener(v -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                android.content.ClipData.Item item = clipboard.getPrimaryClip().getItemAt(0);
                if (item.getText() != null) {
                    input.setText(item.getText().toString());
                    input.setSelection(input.getText().length());
                }
            } else {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            }
        });

        inputContainer.addView(btnPaste);
        container.addView(inputContainer);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Add M3U URL")
            .setView(container)
            .setPositiveButton("Add", null) // Handled in OnShowListener to prevent auto-dismiss on error
            .setNeutralButton("M3U File", (d, which) -> {
                Intent intent = new Intent(this, FilePickerActivity.class);
                intent.putExtra(FilePickerActivity.EXTRA_FILTERS, new String[]{".m3u", ".m3u8", ".txt"});
                customFilePickerLauncher.launch(intent);
            })
            .setNegativeButton("Cancel", null)
            .create();

        dialog.setOnShowListener(d -> {
            Button posButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button neuButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button negButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);

            Button[] buttons = {posButton, neuButton, negButton};
            for (Button b : buttons) {
                if (b != null) {
                    b.setBackgroundTintList(null);
                    b.setBackgroundResource(R.drawable.golden_focus_selector);
                    b.setTextColor(Color.WHITE);
                    b.setFocusable(true);
                }
            }

            if (posButton != null) {
                posButton.setTextColor(Color.parseColor("#FFD700"));
                posButton.setOnClickListener(v -> {
                    String urlString = input.getText().toString().trim();
                    if (urlString.isEmpty()) {
                        input.setError("URL cannot be empty");
                        Toast.makeText(this, "URL cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean isValid = Patterns.WEB_URL.matcher(urlString).matches() ||
                        urlString.toLowerCase().contains("://localhost") ||
                        urlString.toLowerCase().contains("://127.0.0.1");

                    if (!isValid) {
                        input.setError("Invalid URL format");
                        Toast.makeText(this, "Please enter a valid URL", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    verifyUrlHasData(urlString);
                    dialog.dismiss();
                });
            }

            input.requestFocus();
        });

        dialog.show();
    }

    private void verifyUrlHasData(String urlString) {
        String lowerUrl = urlString.toLowerCase();
        if (lowerUrl.contains("localhost") || lowerUrl.contains("127.0.0.1")) {
            processUrlAsPlugin(urlString);
            return;
        }

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            boolean hasData = false;
            try {
                URL url = new URL(urlString);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);

                int responseCode = connection.getResponseCode();

                if (responseCode >= 200 && responseCode < 400) {
                    hasData = true;
                }

                connection.disconnect();

            } catch (Exception e) {
                e.printStackTrace();
                hasData = false;
            }

            final boolean finalHasData = hasData;
            handler.post(() -> {
                if (finalHasData) {
                    processUrlAsPlugin(urlString);
                } else {
                    Toast.makeText(this, "URL is unreachable or contains no data", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void handlePlaylistFile(Uri uri) {

        if ("content".equals(uri.getScheme())) {
            final int takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
            try {
                getContentResolver().takePersistableUriPermission(uri, takeFlags);
            } catch (SecurityException e) {
                Log.e("PluginManager", "Failed to persist URI permission", e);
            }
        }

        String fileName = getFileName(uri);

        if (fileName == null || !isValidExtension(fileName)) {
            Toast.makeText(this, "Invalid file type. Use a valid playlist.", Toast.LENGTH_LONG).show();
            return;
        }

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            boolean hasData = false;
            String errorMsg = null;

            try {
                InputStream is = null;

                if ("file".equals(uri.getScheme())) {
                    File file = new File(uri.getPath());
                    if (file.exists() && file.canRead()) {
                        is = new FileInputStream(file);
                    } else {
                        try {
                            is = getContentResolver().openInputStream(uri);
                        } catch (Exception ex) {
                            errorMsg = "Permission Denied: Android blocked read access.";
                        }
                    }
                } else {
                    is = getContentResolver().openInputStream(uri);
                }

                if (is != null) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (!line.trim().isEmpty()) {
                                hasData = true;
                                break; // Data found, exit loop!
                            }
                        }
                    }
                    is.close();
                } else if (errorMsg == null) {
                    errorMsg = "Failed to open file stream.";
                }

            } catch (Exception e) {
                Log.e("PluginManager", "File read error", e);
                errorMsg = e.getMessage();
            }

            final boolean finalHasData = hasData;
            final String finalErrorMsg = errorMsg;

            handler.post(() -> {
                if (finalHasData) {
                    Log.d("FOR", uri.toString());
                    processUrlAsPlugin(uri.toString());
                } else {
                    if (finalErrorMsg != null) {
                        Toast.makeText(this, "Error: " + finalErrorMsg, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "File is empty or contains no data", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
    }

    private boolean isValidExtension(String name) {
        String low = name.toLowerCase();
        return low.endsWith(".m3u") || low.endsWith(".m3u8") ||
            low.endsWith(".php") || low.endsWith(".txt");
    }

    private String getFileName(Uri uri) {
        String result = null;

        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (index != -1) result = cursor.getString(index);
                }
            }
        }
        if (result == null && uri.getPath() != null) {
            result = uri.getPath();
            int cut = result.lastIndexOf('/');
            if (cut != -1) result = result.substring(cut + 1);
        }
        return result;
    }

    @SuppressLint("NotifyDataSetChanged")
    private void processUrlAsPlugin(String url) {
        int uniquePort = findAvailablePort(6001, 6099);

        if (uniquePort == -1) {
            Toast.makeText(this, "No available ports left", Toast.LENGTH_SHORT).show();
            return;
        }

        String nextTitle = generateNextPlaylistTitle();

        String json = "{\n" +
            "  \"title\": \"" + nextTitle + "\",\n" +
            "  \"port\": " + uniquePort + ",\n" +
            "  \"playlist\": \"" + url + "\"\n" +
            "}";

        Plugin p = PluginUtils.parse(json);

        if (p != null) {
            list.add(p);
            PluginStorage.save(this, list);
            adapter.notifyDataSetChanged();
            Toast.makeText(this, nextTitle + " added", Toast.LENGTH_SHORT).show();
        }
    }

    private int findAvailablePort(int min, int max) {
        Set<Integer> usedPorts = new HashSet<>();
        for (Plugin p : list) {
            usedPorts.add(p.port);
        }

        List<Integer> available = new ArrayList<>();
        for (int i = min; i <= max; i++) {
            if (!usedPorts.contains(i)) {
                available.add(i);
            }
        }

        if (available.isEmpty()) return -1;

        return available.get(new Random().nextInt(available.size()));
    }

    private String generateNextPlaylistTitle() {
        int maxNumber = 0;

        for (Plugin p : list) {
            if (p.title != null && p.title.startsWith("Playlist ")) {
                try {
                    String numPart = p.title.substring(9).trim();
                    int currentNum = Integer.parseInt(numPart);
                    if (currentNum > maxNumber) {
                        maxNumber = currentNum;
                    }
                } catch (Exception ignored) {
                    // If title isn't formatted with a number, just skip it
                }
            }
        }

        int nextNumber = maxNumber + 1;
        return String.format(Locale.US, "Playlist %03d", nextNumber);
    }


}


