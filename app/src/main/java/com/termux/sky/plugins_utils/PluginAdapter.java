package com.termux.sky.plugins_utils;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.RecyclerView;

import com.termux.R;
import com.termux.sky.TxVerify;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PluginAdapter extends RecyclerView.Adapter<PluginAdapter.VH> {

    public static final String PAYLOAD_UPDATE_INDICATOR = "payload_update_indicator";

    private static final int MENU_LOGIN = 1;
    private static final int MENU_UPDATE = 2;
    private static final int MENU_SUPPORT = 3;
    private static final int MENU_DELETE = 4;
    private static final int MENU_MANAGE_EPG = 5;
    private static final int MENU_AUTO_ACTIVATE = 6;

    private static final ExecutorService statusCheckExecutor = Executors.newFixedThreadPool(3);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface OnDeleteClick {
        void onDelete(Plugin plugin, int position);
    }

    public interface OnLoginClick {
        void onLogin(Plugin plugin, int position);
    }

    public interface OnUpdateClick {
        void onUpdate(Plugin plugin, int position);
    }

    public interface OnWatchClick {
        void onWatch(Plugin plugin, int position);
    }

    public interface OnSupportClick {
        void onSupport(Plugin plugin, int position);
    }

    private final List<Plugin> list;
    private final Context ctx;
    private final OnDeleteClick deleteListener;
    private final OnLoginClick loginListener;
    private final OnUpdateClick updateListener;
    private final OnWatchClick watchListener;
    private final OnSupportClick supportListener;

    public PluginAdapter(Context ctx, List<Plugin> list, OnLoginClick login_listener, OnUpdateClick update_listener, OnWatchClick watch_listener, OnSupportClick support_listener, OnDeleteClick listener) {
        this.ctx = ctx;
        this.list = list;
        this.loginListener = login_listener;
        this.updateListener = update_listener;
        this.watchListener = watch_listener;
        this.supportListener = support_listener;
        this.deleteListener = listener;
    }

    public void refreshUpdateIndicators() {
        if (!list.isEmpty()) {
            notifyItemRangeChanged(0, list.size(), PAYLOAD_UPDATE_INDICATOR);
        }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup p, int v) {
        return new VH(LayoutInflater.from(ctx)
            .inflate(R.layout.plugin_manager_items, p, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int pos, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_UPDATE_INDICATOR)) {
            bindUpdateIndicator(h, list.get(pos));
            return;
        }
        super.onBindViewHolder(h, pos, payloads);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int pos) {
        Plugin current = list.get(pos);

        h.name.setText(current.title);

        if (Boolean.TRUE.equals(current.experimental)) {
            h.experimentalBadge.setVisibility(View.VISIBLE);
        } else {
            h.experimentalBadge.setVisibility(View.GONE);
        }

        bindUpdateIndicator(h, current);

        if (Boolean.TRUE.equals(current.playlist_h)) {
            h.playlist.setText("playlist.m3u8");
        } else {
            h.playlist.setText(getDisplayName(current.playlist));
        }

        final boolean isTool = (current.tool != null) ? current.tool : false;

        h.status.setText("Checking...");

        final int currentPosition = pos;

        statusCheckExecutor.execute(() -> {
            if (!isTool && (current == null || current.playlist == null)) {
                mainHandler.post(() -> {
                    if (h.getAdapterPosition() == currentPosition) {
                        h.status.setText("Stopped");
                    }
                });
                return;
            }

            String checkUrl = (current.server_check_url != null && !current.server_check_url.trim().isEmpty())
                ? current.server_check_url
                : current.playlist;

            boolean isRunning = isTool || PluginUtils.isRunning(checkUrl, isTool);

            mainHandler.post(() -> {
                if (h.getAdapterPosition() == currentPosition) {
                    h.status.setText(isRunning ? "Running" : "Stopped");
                }
            });
        });

        h.playlist.setOnClickListener(v -> {
            if (current.playlist != null &&
                (current.playlist.startsWith("content://") || current.playlist.startsWith("file://"))) {
                Toast.makeText(ctx, "Local file path cannot be copied", Toast.LENGTH_SHORT).show();
                return;
            }

            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                if (Boolean.TRUE.equals(current.playlist_h)) {
                    cm.setPrimaryClip(ClipData.newPlainText("url", "playlist.m3u"));
                } else {
                    cm.setPrimaryClip(ClipData.newPlainText("url", current.playlist));
                }
                Toast.makeText(ctx, "Playlist URL Copied", Toast.LENGTH_SHORT).show();
            }
        });

        if (current.login_url == null || current.login_url.trim().isEmpty()) {
            h.login.setVisibility(View.GONE);
            h.login.setOnClickListener(null);
        } else {
            h.login.setVisibility(View.VISIBLE);
            h.login.setOnClickListener(v -> {
                if (loginListener != null) {
                    loginListener.onLogin(current, h.getAdapterPosition());
                }
            });
        }

        if (isTool) {
            h.watchBtnText.setText("OPEN");
        } else {
            h.watchBtnText.setText("WATCH");
        }
        h.watch.setVisibility(View.VISIBLE);
        h.watch.setOnClickListener(v -> {
            if (watchListener != null) {
                watchListener.onWatch(current, h.getAdapterPosition());
            }
        });

        h.settingsBtn.setOnClickListener(v -> {
            Context wrapper = new ContextThemeWrapper(ctx, R.style.CustomPopupMenuTheme);
            PopupMenu popup = new PopupMenu(wrapper, h.settingsBtn);

            try {
                Field field = popup.getClass().getDeclaredField("mPopup");
                field.setAccessible(true);
                Object menuPopupHelper = field.get(popup);
                if (menuPopupHelper != null) {
                    Class<?> cls = Class.forName(menuPopupHelper.getClass().getName());
                    Method setForceIcons = cls.getMethod("setForceShowIcon", boolean.class);
                    setForceIcons.invoke(menuPopupHelper, true);
                }
            } catch (Exception e) {
                // Ignore popup menu icon reflection exceptions
            }

            if (current.login_url != null && !current.login_url.trim().isEmpty()) {
                popup.getMenu().add(Menu.NONE, MENU_LOGIN, 0, "Login")
                    .setIcon(R.drawable.tx_passkey);
            }

            if (Boolean.TRUE.equals(current.updatable)) {
                popup.getMenu().add(Menu.NONE, MENU_UPDATE, 1, "Update")
                    .setIcon(R.drawable.tx_reload);
            }

            boolean hasSupport = (current.support_url != null && !current.support_url.trim().isEmpty())
                || (current.repo != null && !current.repo.trim().isEmpty());

            if (hasSupport) {
                popup.getMenu().add(Menu.NONE, MENU_SUPPORT, 2, "Support")
                    .setIcon(R.drawable.tx_support);
            }

            if (!isTool) {
                popup.getMenu().add(Menu.NONE, MENU_MANAGE_EPG, 3, "Manage EPG URLs")
                    .setIcon(R.drawable.tx_settings);
            }

            if (current.port == 8180 && TxVerify.isPremium(ctx)) {
                SharedPreferences sp = ctx.getSharedPreferences("plugins_pref", Context.MODE_PRIVATE);
                boolean autoActivate = sp.getBoolean("auto_activate_8180", true);
                MenuItem autoActivateItem = popup.getMenu().add(Menu.NONE, MENU_AUTO_ACTIVATE, 4, "Auto Activate Playlist on Start");
                autoActivateItem.setCheckable(true);
                autoActivateItem.setChecked(autoActivate);
                autoActivateItem.setIcon(R.drawable.tx_boot);
            }

            popup.getMenu().add(Menu.NONE, MENU_DELETE, 5, "Delete Plugin")
                .setIcon(R.drawable.tx_del);

            popup.setOnMenuItemClickListener(item -> {
                int position = h.getAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return false;

                switch (item.getItemId()) {
                    case MENU_LOGIN:
                        if (loginListener != null) loginListener.onLogin(current, position);
                        return true;
                    case MENU_UPDATE:
                        if (updateListener != null) updateListener.onUpdate(current, position);
                        return true;
                    case MENU_SUPPORT:
                        if (supportListener != null) supportListener.onSupport(current, position);
                        return true;
                    case MENU_MANAGE_EPG:
                        PluginEpgDialog.show(ctx, current, null);
                        return true;
                    case MENU_AUTO_ACTIVATE:
                        SharedPreferences sp = ctx.getSharedPreferences("plugins_pref", Context.MODE_PRIVATE);
                        boolean currentState = sp.getBoolean("auto_activate_8180", true);
                        boolean newState = !currentState;
                        sp.edit().putBoolean("auto_activate_8180", newState).apply();
                        item.setChecked(newState);
                        Toast.makeText(ctx, "Auto Activate Playlist on Start: " + (newState ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                        return true;
                    case MENU_DELETE:
                        if (deleteListener != null) deleteListener.onDelete(current, position);
                        return true;
                    default:
                        return false;
                }
            });

            popup.show();
        });
    }

    private void bindUpdateIndicator(@NonNull VH h, Plugin current) {
        boolean hasUpdate = PluginUpdateChecker.isUpdateAvailable(current);

        if (h.updateDot != null) {
            h.updateDot.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        }

        if (hasUpdate) {
            h.updateAvailableBtn.setVisibility(View.VISIBLE);
            h.updateAvailableBtn.setOnClickListener(v -> {
                int adapterPos = h.getAdapterPosition();
                if (adapterPos != RecyclerView.NO_POSITION && updateListener != null) {
                    updateListener.onUpdate(current, adapterPos);
                }
            });
        } else {
            h.updateAvailableBtn.setVisibility(View.GONE);
            h.updateAvailableBtn.setOnClickListener(null);
        }
    }

    private String getDisplayName(String url) {
        if (url == null) return "";

        if (url.startsWith("content://") || url.startsWith("file://")) {
            try {
                android.net.Uri uri = android.net.Uri.parse(url);
                String lastSegment = uri.getLastPathSegment();

                if (lastSegment != null && lastSegment.contains(":")) {
                    return lastSegment.substring(lastSegment.lastIndexOf(":") + 1);
                }
                return lastSegment != null ? lastSegment : "Local File";
            } catch (Exception e) {
                return "Local File";
            }
        }

        return url;
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    static class VH extends RecyclerView.ViewHolder {

        TextView name, experimentalBadge, status, playlist, watchBtnText;
        View updateDot;
        ImageButton settingsBtn, updateAvailableBtn;
        LinearLayout watch, login;

        VH(View v) {
            super(v);
            name = v.findViewById(R.id.pluginName);
            updateDot = v.findViewById(R.id.updateDot);
            experimentalBadge = v.findViewById(R.id.experimentalBadge);
            status = v.findViewById(R.id.pluginStatus);
            playlist = v.findViewById(R.id.pluginPlaylist);
            updateAvailableBtn = v.findViewById(R.id.updateAvailableBtn);
            watch = v.findViewById(R.id.watchBtn);
            watchBtnText = v.findViewById(R.id.watchBtnText);

            login = v.findViewById(R.id.loginBtn);
            settingsBtn = v.findViewById(R.id.settingsBtn);
        }
    }
}
