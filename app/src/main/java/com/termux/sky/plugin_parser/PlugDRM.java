package com.termux.sky.plugin_parser;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.startapp.sdk.ads.banner.Banner;
import com.termux.R;
import com.termux.sky.TxVerify;
import com.termux.sky.filehandlers.FileManagerActivity;
import com.termux.sky.hanaplayer.HanaPlayerActivity;
import com.termux.sky.play_master.ExoPlayerActivityDRM;
import com.termux.sky.play_master.GenericWebActivity;
import com.termux.sky.plugins_utils.Plugin;
import com.termux.sky.plugins_utils.PluginStorage;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlugDRM extends AppCompatActivity {

    RecyclerView recyclerView;
    ProgressBar progressBar;
    EditText searchBar;
    ChannelAdapter adapter;
    List<ChannelModel> fullList = new ArrayList<>();

    ImageButton btnWEB, btnReload;
    String port;
    String playlistData;

    ExecutorService executor = Executors.newSingleThreadExecutor();
    Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.channels_activity);
        setupAds();
        recyclerView = findViewById(R.id.recyclerView);
        progressBar = findViewById(R.id.progressBar);
        searchBar = findViewById(R.id.searchChannel);
        btnReload = findViewById(R.id.btnReload);

        LinearLayout btnWEB = findViewById(R.id.btnWEB);
        ImageButton btnMenu = findViewById(R.id.btnMenu);

        btnMenu.setOnClickListener(this::showPopupMenu);

        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        playlistData = getIntent().getStringExtra("playlist_url");
        int portInt = getIntent().getIntExtra("port", 0);
        port = String.valueOf(portInt);

        android.widget.TextView versionBadge = findViewById(R.id.pluginVersionBadge);
        if (versionBadge != null && portInt > 0) {
            List<Plugin> plugins = PluginStorage.load(this);
            String foundVer = null;
            for (Plugin p : plugins) {
                if (p != null && p.port == portInt) {
                    foundVer = p.version;
                    break;
                }
            }
            if (foundVer != null && !foundVer.trim().isEmpty()) {
                String verStr = foundVer.trim();
                if (!verStr.toLowerCase().startsWith("v")) {
                    verStr = "v" + verStr;
                }
                versionBadge.setText(verStr);
                versionBadge.setVisibility(View.VISIBLE);
            } else {
                versionBadge.setVisibility(View.GONE);
            }
        }

        loadData(false, false);

        btnReload.setOnClickListener(v -> {
            Toast.makeText(this, "Refreshing...", Toast.LENGTH_SHORT).show();
            loadData(true, false);
        });

        String pluginWatchUrl = getIntent().getStringExtra("watch_url");
        String pluginLoginUrl = getIntent().getStringExtra("login_url");

        String finalUrl = (pluginWatchUrl != null && !pluginWatchUrl.trim().isEmpty())
            ? pluginWatchUrl
            : pluginLoginUrl;

        if (finalUrl == null || finalUrl.trim().isEmpty()) {
            btnWEB.setVisibility(View.GONE);
        } else {

            btnWEB.setOnClickListener(v -> {
                Toast.makeText(this, "Opening Plugin Webpage...", Toast.LENGTH_SHORT).show();

                Intent intent = new Intent(this, GenericWebActivity.class);
                intent.putExtra("url", finalUrl);
                intent.putExtra("port", "");
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);

                startActivity(intent);
                finish();
            });

        }

        searchBar.addTextChangedListener(new TextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter(s.toString());
            }

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void showPopupMenu(View view) {
        Context wrapper = new ContextThemeWrapper(this, R.style.PopupMenuDarkTheme);
        PopupMenu popup = new PopupMenu(wrapper, view);
        popup.getMenuInflater().inflate(R.menu.channel_menu, popup.getMenu());

        popup.getMenu().findItem(R.id.menu_layout_toggle)
            .setTitle("Clear Favorite");

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_layout_toggle) {
                loadData(true, true);
                Toast.makeText(this, "Clearing...", Toast.LENGTH_SHORT).show();

                Intent intent = new Intent(this, HanaPlayerActivity.class);
                startActivity(intent);

                Log.d("PlugDRM", "Cleared fav.");
                return true;
            } else if (id == R.id.menu_refresh) {
                Toast.makeText(this, "Refreshing...", Toast.LENGTH_SHORT).show();
                loadData(true, false);
                return true;
            } else if (id == R.id.menu_file) {
                Intent intent = new Intent(this, FileManagerActivity.class);
                startActivity(intent);
                return true;
            }
            return false;
        });
        popup.show();
    }


    private void loadData(boolean forceRefresh, boolean clearFavorites) {
        progressBar.setVisibility(View.VISIBLE);

        executor.execute(() -> {
            List<ChannelModel> channels;

            if (!forceRefresh && M3UParser.existsInPrefs(this, port)) {
                channels = M3UParser.getFromPrefs(this, port);
            } else {
                String content = "";

                if (playlistData != null) {
                    if (playlistData.startsWith("http")) {
                        content = downloadUrl(playlistData);
                    } else if (playlistData.startsWith("content://") || playlistData.startsWith("file://")) {
                        content = readFileFromUri(playlistData);
                    } else {
                        content = playlistData;
                    }
                }

                channels = M3UParser.parse(content);

                if (!clearFavorites && M3UParser.existsInPrefs(this, port)) {
                    List<ChannelModel> oldChannels = M3UParser.getFromPrefs(this, port);

                    java.util.Set<String> favoriteUrls = new java.util.HashSet<>();
                    for (ChannelModel oldCh : oldChannels) {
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
                M3UParser.saveToPrefs(this, port, channels);
                M3UParser.saveEpgUrls(this, port, M3UParser.extractEpgUrls(content));
            }

            this.fullList = channels;

            handler.post(() -> {
                progressBar.setVisibility(View.GONE);
                if (channels.isEmpty()) {
                    Toast.makeText(this, "No data found!", Toast.LENGTH_SHORT).show();
                }
                setupAdapter(channels);
            });
        });
    }

    private String readFileFromUri(String uriString) {
        StringBuilder sb = new StringBuilder();
        try {
            Uri uri = Uri.parse(uriString);
            InputStream inputStream = null;

            if ("file".equals(uri.getScheme())) {
                File file = new File(Objects.requireNonNull(uri.getPath()));
                if (file.exists() && file.canRead()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        inputStream = Files.newInputStream(file.toPath());
                    }
                } else {
                    inputStream = getContentResolver().openInputStream(uri);
                }
            } else {
                inputStream = getContentResolver().openInputStream(uri);
            }

            if (inputStream != null) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
                reader.close();
                inputStream.close();
            } else {
                Log.e("PlugDRM", "InputStream is null. Could not open file.");
            }
        } catch (Exception e) {
            Log.e("PlugDRM", "Error reading local file: " + e.getMessage());
        }
        return sb.toString();
    }

    private void filter(String text) {
        List<ChannelModel> filteredList = new ArrayList<>();
        for (ChannelModel item : fullList) {
            if (item.name.toLowerCase().contains(text.toLowerCase())) {
                filteredList.add(item);
            }
        }
        if (adapter != null) adapter.updateList(filteredList);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playVideo(ChannelModel channel) {
        Intent intent = new Intent(this, ExoPlayerActivityDRM.class);
        intent.putExtra("url", channel.url);
        intent.putExtra("name", channel.name);
        intent.putExtra("logo_url", channel.logo);
        intent.putExtra("license_key", channel.licenseKey);
        intent.putExtra("license_type", channel.licenseType);
        intent.putExtra("user_agent", channel.userAgent);
        intent.putExtra("manifest_type", channel.manifestType);
        intent.putExtra("plugin_port", port);
        intent.putExtra("from_plugin_player", true);
        startActivity(intent);
    }

    private String downloadUrl(String urlString) {
        int maxRetries = 3;
        int delayMs = 2000;

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            StringBuilder sb = new StringBuilder();
            java.net.HttpURLConnection conn = null;


            try {
                java.net.URL url = new java.net.URL(urlString);

                if ("https".equalsIgnoreCase(url.getProtocol())) {
                    @SuppressLint("CustomX509TrustManager") javax.net.ssl.TrustManager[] trustAllCerts = new javax.net.ssl.TrustManager[]{
                        new javax.net.ssl.X509TrustManager() {
                            public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                                return new java.security.cert.X509Certificate[0];
                            }

                            @SuppressLint("TrustAllX509TrustManager")
                            public void checkClientTrusted(
                                java.security.cert.X509Certificate[] certs, String authType) {
                            }

                            @SuppressLint("TrustAllX509TrustManager")
                            public void checkServerTrusted(
                                java.security.cert.X509Certificate[] certs, String authType) {
                            }
                        }
                    };

                    javax.net.ssl.SSLContext sslContext =
                        javax.net.ssl.SSLContext.getInstance("TLS");

                    sslContext.init(null, trustAllCerts, new java.security.SecureRandom());

                    javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(
                        sslContext.getSocketFactory());

                    javax.net.ssl.HttpsURLConnection.setDefaultHostnameVerifier(
                        (hostname, session) -> true);
                }

                conn = (java.net.HttpURLConnection) url.openConnection();

                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestMethod("GET");

                int responseCode = conn.getResponseCode();

                if (responseCode >= 200 && responseCode < 400) {
                    java.io.InputStream in = conn.getInputStream();
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
                    String line;

                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append("\n");
                    }

                    reader.close();
                    in.close();
                    return sb.toString();
                } else {
                    Log.w("PlugDRM", "Attempt " + attempt + " returned HTTP " + responseCode);
                }

            } catch (Exception e) {
                Log.e("PlugDRM", "Download attempt " + attempt + " failed: " + e.getMessage());
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }

            if (attempt < maxRetries) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return "";
                }
            }
        }

        return "";
    }

    private void setupAdapter(List<ChannelModel> channels) {
        // Sort so favorites appear at the top
        sortList(channels);

        if (adapter == null) {
            adapter = new ChannelAdapter(channels, this::playVideo, this::toggleFavorite);
            recyclerView.setAdapter(adapter);
        } else {
            adapter.updateList(channels);
        }
    }

    private void toggleFavorite(ChannelModel channel) {
        channel.isFavorite = !channel.isFavorite;

        // Save state to SharedPreferences
        M3UParser.saveToPrefs(this, port, fullList);

        // Re-sort and notify UI
        sortList(fullList);
        adapter.updateList(fullList);

        String msg = channel.isFavorite ? "Added to Favorites" : "Removed from Favorites";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void sortList(List<ChannelModel> list) {
        list.sort((o1, o2) -> {
            if (o1.isFavorite != o2.isFavorite) {
                return o1.isFavorite ? -1 : 1;
            }
            return 0;
        });
    }

    private void setupAds() {
        if (!TxVerify.isPremium(this)) {
            Banner banner = new Banner(this);
            FrameLayout adContainer = findViewById(R.id.ad_container);
            adContainer.addView(banner);
        }
    }
}
