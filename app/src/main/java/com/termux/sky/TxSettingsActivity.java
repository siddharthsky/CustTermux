package com.termux.sky;

import static com.termux.sky.TxUtils.doClearData;
import static com.termux.sky.TxUtils.doPluginClearData;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.termux.BuildConfig;
import com.termux.R;
import com.termux.sky.filehandlers.FileManagerActivity;
import com.termux.sky.filehandlers.FilePickerActivity;
import com.termux.sky.iptv.AppPickerActivity;
import com.termux.sky.plugins_utils.PluginManagerActivity;

import java.util.ArrayList;
import java.util.List;

public class TxSettingsActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private SettingsAdapter adapter;
    private List<SettingItem> displaySettingsList;

    public enum SettingId {
        PLUGIN_MANAGER, HANA_PLAYER, IPTV_MANAGER, FILE_MANAGER, AUTO_START, BACKUP_RESTORE,
        REMOVE_ADS, TELEGRAM, GITHUB, ABOUT, HEADER_DANGER_ZONE,
        CLEAR_PLUGINS, RESET_APP_DATA, HEADER_EXP_ZONE
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tx_settings);

        recyclerView = findViewById(R.id.settingsRecyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        loadSettingsOptions();

        adapter = new SettingsAdapter(this, displaySettingsList, item -> {
            if (item.getType() == SettingItem.ItemType.HEADER) return;

            switch (item.getId()) {
                case PLUGIN_MANAGER: {
                    Intent intent = new Intent(this, PluginManagerActivity.class);
                    this.startActivity(intent);
                    break;
                }
                case HANA_PLAYER: {
                    if (isHanaPlayerInstalled()) {
                        Intent launchIntent = getPackageManager().getLaunchIntentForPackage("com.ctxengine.hanaplayer");
                        if (launchIntent != null) {
                            Toast.makeText(this, "App is already installed, Launching HanaPlayer", Toast.LENGTH_SHORT).show();
                            startActivity(launchIntent);
                        } else {
                            Toast.makeText(this, "App is installed but cannot be launched.", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        showHanaDownloadDialog();
                    }
                    break;
                }
                case IPTV_MANAGER: {
                    Intent intent = new Intent(this, AppPickerActivity.class);
                    this.startActivity(intent);
                    break;
                }
                case FILE_MANAGER: {
                    Intent intent = new Intent(this, FileManagerActivity.class);
                    this.startActivity(intent);
                    break;
                }
                case AUTO_START: {
                    TxUtils.showAutoStartDialog(this);
                    break;
                }
                case BACKUP_RESTORE: {
                    TxUtils.showBackupRestoreDialog(this);
                    break;
                }
                case REMOVE_ADS: {
                    TxUtils.showPremiumDialog(this);
                    break;
                }
                case TELEGRAM: {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("tg://resolve?domain=CustTermux"));
                        startActivity(intent);
                    } catch (Exception e) {
                        Intent intent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://t.me/CustTermux"));
                        startActivity(intent);
                    }
                    break;
                }
                case GITHUB: {
                    Intent intent = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/siddharthsky/CustTermux"));
                    startActivity(intent);
                    break;
                }
                case ABOUT: {
                    showAboutDialog();
                    break;
                }
                case CLEAR_PLUGINS: {
                    doPluginClearData(this);
                    break;
                }

                case RESET_APP_DATA: {
                    doClearData(this);
                    break;
                }
                default:
                    Toast.makeText(this, item.getTitle(), Toast.LENGTH_SHORT).show();
            }
        });

        recyclerView.setAdapter(adapter);
    }

    private boolean isHanaPlayerInstalled() {
        try {
            getPackageManager().getPackageInfo("com.ctxengine.hanaplayer", 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void showHanaDownloadDialog() {
        android.widget.ProgressBar progressBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setPadding(50, 30, 50, 30);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("Hana Player Required")
            .setMessage("Hana Player is not installed. Downloading...")
            .setView(progressBar)
            .setCancelable(false)
            .setNegativeButton("Cancel", (d, which) -> {
            })
            .create();

        dialog.show();
        new Thread(() -> {
            java.io.File apkFile = new java.io.File(getExternalCacheDir(), "hanaplayer.apk");

            if (apkFile.exists()) {
                apkFile.delete();
            }

            try {
                java.net.URL url = new java.net.URL("https://gitlab.com/droidesks-group/ctx-assets/-/raw/main/assets/HanaPlayer.apk");
                java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
                connection.connect();

                int fileLength = connection.getContentLength();
                java.io.InputStream input = new java.io.BufferedInputStream(connection.getInputStream());
                java.io.OutputStream output = new java.io.FileOutputStream(apkFile);

                byte[] data = new byte[1024];
                long total = 0;
                int count;

                while ((count = input.read(data)) != -1) {
                    total += count;
                    int progress = (int) (total * 100 / fileLength);
                    runOnUiThread(() -> progressBar.setProgress(progress));
                    output.write(data, 0, count);
                }

                output.flush();
                output.close();
                input.close();

                runOnUiThread(() -> {
                    dialog.dismiss();
                    installHanaPlayer(apkFile);
                });

            } catch (Exception e) {
                e.printStackTrace();
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(TxSettingsActivity.this, "Download failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        }).start();
    }

    private void installHanaPlayer(java.io.File apkFile) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        Uri apkUri;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            apkUri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".provider", apkFile);
        } else {
            apkUri = Uri.fromFile(apkFile);
        }

        intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Failed to launch installer.", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadSettingsOptions() {
        List<SettingItem> masterList = new ArrayList<>();

        masterList.add(new SettingItem(SettingId.PLUGIN_MANAGER, "Plugin Manager", R.drawable.tx_m_plugin, true));
        masterList.add(new SettingItem(SettingId.IPTV_MANAGER, "IPTV Manager", R.drawable.tx_m_tv, true));
        masterList.add(new SettingItem(SettingId.HANA_PLAYER, "Install Shortcut to HanaPlayer", R.drawable.tx_hana_player_sm, true));
        masterList.add(new SettingItem(SettingId.AUTO_START, "Auto-Start on boot", R.drawable.tx_boot, true));
        masterList.add(new SettingItem(SettingId.BACKUP_RESTORE, "Backup and Restore", R.drawable.tx_backup, true));
        masterList.add(new SettingItem(SettingId.REMOVE_ADS, "Activate Premium", R.drawable.tx_ads, true));
        masterList.add(new SettingItem(SettingId.TELEGRAM, "Telegram: Help and Support", R.drawable.tx_tel, true));
        masterList.add(new SettingItem(SettingId.GITHUB, "Github Repository", R.drawable.tx_globe, true));
        masterList.add(new SettingItem(SettingId.ABOUT, "About CTx Engine", R.drawable.tx_error_outline, true));

        masterList.add(new SettingItem(SettingId.HEADER_EXP_ZONE, "Experimental ZONE", true));

        masterList.add(new SettingItem(SettingId.FILE_MANAGER, "Internal File Manager", R.drawable.tx_file_manager, true));

        masterList.add(new SettingItem(SettingId.HEADER_DANGER_ZONE, "Danger ZONE", true));

        masterList.add(new SettingItem(SettingId.CLEAR_PLUGINS, "Clear all plugins", R.drawable.tx_m_rerun3, true));
        masterList.add(new SettingItem(SettingId.RESET_APP_DATA, "Reset App Data", R.drawable.tx_del, true));

        displaySettingsList = new ArrayList<>();
        for (SettingItem item : masterList) {
            if (item.isVisible()) displaySettingsList.add(item);
        }
    }


    public static class SettingItem {
        public enum ItemType {ITEM, HEADER}

        private SettingId id;
        private String title;
        private int iconResId;
        private boolean isVisible;
        private ItemType type;

        public SettingItem(SettingId id, String title, int iconResId, boolean isVisible) {
            this.id = id;
            this.title = title;
            this.iconResId = iconResId;
            this.isVisible = isVisible;
            this.type = ItemType.ITEM;
        }

        public SettingItem(SettingId id, String title, boolean isVisible) {
            this.id = id;
            this.title = title;
            this.isVisible = isVisible;
            this.type = ItemType.HEADER;
            this.iconResId = 0;
        }

        public SettingId getId() {
            return id;
        }

        public String getTitle() {
            return title;
        }

        public int getIconResId() {
            return iconResId;
        }

        public boolean isVisible() {
            return isVisible;
        }

        public ItemType getType() {
            return type;
        }
    }


    public static class SettingsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int VIEW_TYPE_ITEM = 0;
        private static final int VIEW_TYPE_HEADER = 1;

        private Context context;
        private List<SettingItem> items;
        private OnItemClickListener listener;

        public interface OnItemClickListener {
            void onItemClick(SettingItem item);
        }

        public SettingsAdapter(Context context, List<SettingItem> items, OnItemClickListener listener) {
            this.context = context;
            this.items = items;
            this.listener = listener;
        }

        @Override
        public int getItemViewType(int position) {
            return items.get(position).getType() == SettingItem.ItemType.HEADER ? VIEW_TYPE_HEADER : VIEW_TYPE_ITEM;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == VIEW_TYPE_HEADER) {

                LinearLayout layout = new LinearLayout(context);
                layout.setLayoutParams(new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                layout.setPadding(dpToPx(8), dpToPx(12), dpToPx(8), dpToPx(12));

                TextView title = new TextView(context);
                title.setId(View.generateViewId());
                title.setTextSize(13);
                title.setTypeface(null, Typeface.BOLD);
                title.setAllCaps(true);
                title.setLetterSpacing(0.08f);

                layout.addView(title);
                return new HeaderViewHolder(layout, title);
            } else {

                LinearLayout layout = new LinearLayout(context);
                ViewGroup.MarginLayoutParams params = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.setMargins(0, 0, 0, dpToPx(12));
                layout.setLayoutParams(params);
                layout.setOrientation(LinearLayout.HORIZONTAL);
                layout.setGravity(Gravity.CENTER_VERTICAL);
                layout.setPadding(dpToPx(20), dpToPx(16), dpToPx(20), dpToPx(16));
                layout.setClickable(true);
                layout.setFocusable(true);


                layout.setBackgroundResource(R.drawable.button_card);

                ImageView icon = new ImageView(context);
                icon.setId(View.generateViewId());
                LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dpToPx(24), dpToPx(24));
                iconParams.setMargins(0, 0, dpToPx(16), 0);
                icon.setLayoutParams(iconParams);

                TextView title = new TextView(context);
                title.setId(View.generateViewId());
                title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
                title.setTextSize(16);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

                layout.addView(icon);
                layout.addView(title);

                return new ItemViewHolder(layout, icon, title);
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            SettingItem item = items.get(position);

            if (holder.getItemViewType() == VIEW_TYPE_HEADER) {
                HeaderViewHolder headerHolder = (HeaderViewHolder) holder;
                headerHolder.titleText.setText(item.getTitle());

                int headerColor;
                if (item.getId() == SettingId.HEADER_DANGER_ZONE) {
                    headerColor = Color.parseColor("#FF5252");
                } else if (item.getId() == SettingId.HEADER_EXP_ZONE) {
                    headerColor = Color.parseColor("#FFCA28");
                } else {
                    headerColor = Color.parseColor("#64B5F6");
                }

                headerHolder.titleText.setTextColor(headerColor);

            } else {
                ItemViewHolder itemHolder = (ItemViewHolder) holder;
                itemHolder.titleText.setText(item.getTitle());
                itemHolder.iconImage.setImageResource(item.getIconResId());

                int textColor, iconColor;
                if (item.getId() == SettingId.CLEAR_PLUGINS || item.getId() == SettingId.RESET_APP_DATA) {
                    textColor = Color.parseColor("#FF6B8B");
                    iconColor = Color.parseColor("#FF6B8B");
                } else {
                    textColor = Color.parseColor("#F5F5F5");
                    iconColor = Color.parseColor("#FFB7C5");
                }

                itemHolder.titleText.setTextColor(textColor);
                itemHolder.iconImage.setColorFilter(iconColor);

                itemHolder.itemView.setOnClickListener(v -> listener.onItemClick(item));
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }


        private int dpToPx(int dp) {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
        }

        public static class ItemViewHolder extends RecyclerView.ViewHolder {
            ImageView iconImage;
            TextView titleText;

            public ItemViewHolder(View itemView, ImageView iconImage, TextView titleText) {
                super(itemView);
                this.iconImage = iconImage;
                this.titleText = titleText;
            }
        }

        public static class HeaderViewHolder extends RecyclerView.ViewHolder {
            TextView titleText;

            public HeaderViewHolder(View itemView, TextView titleText) {
                super(itemView);
                this.titleText = titleText;
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private void showAboutDialog() {
        String version = BuildConfig.VERSION_NAME;

        int dp16 = (int) (16 * getResources().getDisplayMetrics().density);
        int dp20 = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp20, dp16, dp20, dp16);

        TextView descText = new TextView(this);
        descText.setText("Customized Termux fork for IPTV, plugins and lightweight tools.");
        descText.setTextColor(Color.LTGRAY);
        descText.setTextSize(14f);
        descText.setPadding(0, 0, 0, dp16);
        container.addView(descText);

        TextView infoBox = new TextView(this);
        infoBox.setText("Version: " + version + "\nDeveloper: Siddharthsky");
        infoBox.setTextIsSelectable(true);
        infoBox.setPadding(dp16, dp16, dp16, dp16);
        infoBox.setTextColor(Color.parseColor("#FFD700"));
        infoBox.setBackgroundResource(R.drawable.deviceid_bg);

        infoBox.setLineSpacing(12f, 1f);

        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        infoBox.setLayoutParams(infoParams);

        container.addView(infoBox);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle("About CustTermux Engine")
            .setIcon(R.drawable.ic_launcher_foreground)
            .setView(container)
            .setPositiveButton("GitHub", (d, which) -> {
                Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/siddharthsky/CustTermux"));
                startActivity(intent);
            })
            .setNegativeButton("Telegram", (d, which) -> {
                Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://t.me/CustTermux"));
                startActivity(intent);
            })
            .setNeutralButton("Close", null)
            .create();

        dialog.setOnShowListener(d -> {
            Button githubBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Button telegramBtn = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
            Button closeBtn = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);

            Button[] buttons = {githubBtn, telegramBtn, closeBtn};
            for (Button b : buttons) {
                if (b != null) {
                    b.setBackgroundTintList(null);
                    b.setBackgroundResource(R.drawable.golden_focus_selector);
                    b.setTextColor(Color.WHITE);
                    b.setFocusable(true);
                }
            }

            if (githubBtn != null) {
                githubBtn.setTextColor(Color.parseColor("#FFD700"));
            }
        });

        dialog.show();
    }

    private void showConfirmDialog(String title,
                                   String message,
                                   Runnable action) {

        new AlertDialog.Builder(this, R.style.GoldenFocusDialogTheme)
            .setTitle(title)
            .setMessage(message)
            .setIcon(R.drawable.tx_warning_amber)
            .setPositiveButton("Confirm", (dialog, which) -> {
                Toast.makeText(this,
                    "Processing...",
                    Toast.LENGTH_SHORT).show();

                action.run();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @androidx.annotation.Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        TxUtils.handleRestoreResult(this, requestCode, resultCode, data);
    }
}
