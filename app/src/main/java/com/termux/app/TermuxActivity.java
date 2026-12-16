package com.termux.app;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

import static com.termux.sky.TxUtils.updateAllPlaylistsInBackground;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.startapp.sdk.ads.banner.Banner;
import com.startapp.sdk.adsbase.StartAppAd;
import com.startapp.sdk.adsbase.StartAppSDK;
import com.termux.BuildConfig;
import com.termux.sky.MoreOptions;
import com.termux.R;
import com.termux.app.api.file.FileReceiverActivity;
import com.termux.app.terminal.TermuxActivityRootView;
import com.termux.app.terminal.TermuxTerminalSessionActivityClient;
import com.termux.app.terminal.io.TermuxTerminalExtraKeys;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.activity.ActivityUtils;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.data.IntentUtils;
import com.termux.shared.android.PermissionUtils;
import com.termux.shared.data.DataUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxConstants.TERMUX_APP.TERMUX_ACTIVITY;
import com.termux.app.activities.HelpActivity;
import com.termux.app.activities.SettingsActivity;
import com.termux.shared.termux.crash.TermuxCrashUtils;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.app.terminal.TermuxSessionsListViewController;
import com.termux.app.terminal.io.TerminalToolbarViewPager;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.shared.termux.interact.TextInputDialogUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.termux.settings.properties.TermuxAppSharedProperties;
import com.termux.shared.termux.theme.TermuxThemeUtils;
import com.termux.shared.theme.NightMode;
import com.termux.shared.view.ViewUtils;
import com.termux.sky.TxController;
import com.termux.sky.TxStartupChecker;
import com.termux.sky.TxUtils;
import com.termux.sky.TxVerify;
import com.termux.sky.TxPremiumDialogActivity;
import com.termux.sky.hanaplayer.HanaPlayerActivity;
import com.termux.sky.plugins_utils.PluginManagerActivity;
import com.termux.sky.iptv.AutoAppRedirectDialog;
import com.termux.sky.iptv.LaunchFileObserver;
import com.termux.sky.wizard.SetupWizardActivity;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.util.concurrent.Executors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.viewpager.widget.ViewPager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Locale;

/**
 * A terminal emulator activity.
 * <p/>
 * See
 * <ul>
 * <li>http://www.mongrel-phones.com.au/default/how_to_make_a_local_service_and_bind_to_it_in_android</li>
 * <li>https://code.google.com/p/android/issues/detail?id=6426</li>
 * </ul>
 * about memory leaks.
 */
public final class TermuxActivity extends AppCompatActivity implements ServiceConnection {

    /**
     * The connection to the {@link TermuxService}. Requested in {@link #onCreate(Bundle)} with a call to
     * {@link #bindService(Intent, ServiceConnection, int)}, and obtained and stored in
     * {@link #onServiceConnected(ComponentName, IBinder)}.
     */
    TermuxService mTermuxService;

    /**
     * The {@link TerminalView} shown in  {@link TermuxActivity} that displays the terminal.
     */
    TerminalView mTerminalView;

    /**
     *  The {@link TerminalViewClient} interface implementation to allow for communication between
     *  {@link TerminalView} and {@link TermuxActivity}.
     */
    TermuxTerminalViewClient mTermuxTerminalViewClient;

    /**
     *  The {@link TerminalSessionClient} interface implementation to allow for communication between
     *  {@link TerminalSession} and {@link TermuxActivity}.
     */
    TermuxTerminalSessionActivityClient mTermuxTerminalSessionActivityClient;

    /**
     * Termux app shared preferences manager.
     */
    private TermuxAppSharedPreferences mPreferences;

    /**
     * Termux app SharedProperties loaded from termux.properties
     */
    private TermuxAppSharedProperties mProperties;

    /**
     * The root view of the {@link TermuxActivity}.
     */
    TermuxActivityRootView mTermuxActivityRootView;

    /**
     * The space at the bottom of {@link @mTermuxActivityRootView} of the {@link TermuxActivity}.
     */
    View mTermuxActivityBottomSpaceView;

    /**
     * The terminal extra keys view.
     */
    ExtraKeysView mExtraKeysView;

    /**
     * The client for the {@link #mExtraKeysView}.
     */
    TermuxTerminalExtraKeys mTermuxTerminalExtraKeys;

    /**
     * The termux sessions list controller.
     */
    TermuxSessionsListViewController mTermuxSessionListViewController;

    /**
     * The {@link TermuxActivity} broadcast receiver for various things like terminal style configuration changes.
     */
    private final BroadcastReceiver mTermuxActivityBroadcastReceiver = new TermuxActivityBroadcastReceiver();

    /**
     * The last toast shown, used cancel current toast before showing new in {@link #showToast(String, boolean)}.
     */
    Toast mLastToast;

    /**
     * If between onResume() and onStop(). Note that only one session is in the foreground of the terminal view at the
     * time, so if the session causing a change is not in the foreground it should probably be treated as background.
     */
    private boolean mIsVisible;

    /**
     * If onResume() was called after onCreate().
     */
    private boolean mIsOnResumeAfterOnCreate = false;

    /**
     * If activity was restarted like due to call to {@link #recreate()} after receiving
     * {@link TERMUX_ACTIVITY#ACTION_RELOAD_STYLE}, system dark night mode was changed or activity
     * was killed by android.
     */
    private boolean mIsActivityRecreated = false;

    /**
     * The {@link TermuxActivity} is in an invalid state and must not be run.
     */
    private boolean mIsInvalidState;

    private int mNavBarHeight;

    private float mTerminalToolbarDefaultHeight;


    private static final int CONTEXT_MENU_SELECT_URL_ID = 0;
    private static final int CONTEXT_MENU_SHARE_TRANSCRIPT_ID = 1;
    private static final int CONTEXT_MENU_SHARE_SELECTED_TEXT = 10;
    private static final int CONTEXT_MENU_AUTOFILL_USERNAME = 11;
    private static final int CONTEXT_MENU_AUTOFILL_PASSWORD = 2;
    private static final int CONTEXT_MENU_RESET_TERMINAL_ID = 3;
    private static final int CONTEXT_MENU_KILL_PROCESS_ID = 4;
    private static final int CONTEXT_MENU_STYLING_ID = 5;
    private static final int CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON = 6;
    private static final int CONTEXT_MENU_HELP_ID = 7;
    private static final int CONTEXT_MENU_SETTINGS_ID = 8;
    private static final int CONTEXT_MENU_REPORT_ID = 9;

    private static final String ARG_TERMINAL_TOOLBAR_TEXT_INPUT = "terminal_toolbar_text_input";
    private static final String ARG_ACTIVITY_RECREATED = "activity_recreated";

    private static final String LOG_TAG = "TermuxActivity";

    private Handler handler = new Handler();
    private TxStartupChecker startup;

    private Runnable redirectCheckTask;


    TxController termuxController = new TxController(this);

    private TextView ipAddressText;
    private TextView storageStatus;
    private TextView overlayStatus;
    private TextView premiumStatus;

    private TextView storageDot;

    private TextView overlayDot;

    private TextView proBadgeStatus;

    private TextView restartBanner;

    private Button button5;
    private android.animation.ObjectAnimator pluginBtnAnimator;

    private AutoAppRedirectDialog redirect;
    private boolean redirectShown = false;

    private LaunchFileObserver launchObserver;

    private StartAppAd exitAd;

    private String downloadUrl = null;
    private String latestVersionTag = null;

    private void startio() {
        StartAppSDK.initParams(this, "205859761")
            .setCallback(new Runnable() {
                public void run () {
                }
            })
            .init();

//        Log.d("CZ", String.valueOf(BuildConfig.DEBUG));

        StartAppSDK.setTestAdsEnabled(BuildConfig.DEBUG);

        exitAd = new StartAppAd(this);
        exitAd.loadAd();
    }

    private void setupAds() {
        Banner banner = new Banner(this);
        FrameLayout adContainer = findViewById(R.id.ad_container);
        if (!TxVerify.isPremium(this)) {
            adContainer.addView(banner);
            adContainer.setVisibility(VISIBLE);
        } else {
            adContainer.setVisibility(GONE);
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Logger.logDebug(LOG_TAG, "onCreate");
        mIsOnResumeAfterOnCreate = true;

        if (savedInstanceState != null)
            mIsActivityRecreated = savedInstanceState.getBoolean(ARG_ACTIVITY_RECREATED, false);

        // Delete ReportInfo serialized object files from cache older than 14 days asynchronously
        Executors.newSingleThreadExecutor().execute(() -> {
            ReportActivity.deleteReportInfoFilesOlderThanXDays(TermuxActivity.this, 14, false);
            clearUpdateCache();
        });

        // Load Termux app SharedProperties from disk
        mProperties = TermuxAppSharedProperties.getProperties();
        reloadProperties();

        setActivityTheme();

        super.onCreate(savedInstanceState);

        if (!TxVerify.isPremium(this)) {
            startio();
        }

        setContentView(R.layout.activity_termux);

        setupAds();

        // Run file I/O operations in background thread
        Executors.newSingleThreadExecutor().execute(() -> {
            File homeDir = new File(getFilesDir(), "home");
            File launchFile = new File(homeDir, ".launch");
            
            if (launchFile.exists()) {
                if (launchFile.delete()) {
                    Log.d("FILE", ".launch deleted successfully");
                } else {
                    Log.d("FILE", "Failed to delete .launch");
                }
            }
        });

        SharedPreferences settings = this.getSharedPreferences("settings", MODE_PRIVATE);

        boolean plugin_restart = settings.getBoolean("plugin_restart", true);

        if (plugin_restart) {
            settings.edit().putBoolean("plugin_restart", false).apply();
        }


/////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////


//        redirectShown = (savedInstanceState != null && savedInstanceState.getBoolean("redirectShown", false));
//
//        File homeDir = new File(getFilesDir(), "home");
//        File launchFile = new File(homeDir, ".launch");
//
//        if (launchFile.exists()) {
//            showRedirectDialog();
//        }

        startup = new TxStartupChecker(this);
        startup.startPermissionFlow();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Log.d("SkyLog", "All files access = " + Environment.isExternalStorageManager());
        }


        Button button1 = findViewById(R.id.button1);
        Button button2 = findViewById(R.id.button2);
        Button button3 = findViewById(R.id.button3);
        Button button4 = findViewById(R.id.button4);
        button5 = findViewById(R.id.button5);
        Button buttonHana = findViewById(R.id.buttonHana);
//        Button button6 = findViewById(R.id.button6);

        ipAddressText = findViewById(R.id.ip_address);
//        storageStatus = findViewById(R.id.storage_permission_status);
//        overlayStatus = findViewById(R.id.overlay_permission_status);
//        premiumStatus = findViewById(R.id.premium_status);
         storageDot = findViewById(R.id.storage_permission_dot);
         overlayDot = findViewById(R.id.overlay_permission_dot);
         proBadgeStatus = findViewById(R.id.pro_badge_status);

        restartBanner = findViewById(R.id.restartBanner);

        handler.post(refreshRunnable);

        View.OnFocusChangeListener tooltipFocusListener = new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    //for (int i = 0; i < 3; i++) {
                    v.performLongClick();
                    //}
                }
            }
        };

        button1.setOnFocusChangeListener(tooltipFocusListener);
        button2.setOnFocusChangeListener(tooltipFocusListener);
        button3.setOnFocusChangeListener(tooltipFocusListener);
        button5.setOnFocusChangeListener(tooltipFocusListener);
        buttonHana.setOnFocusChangeListener(tooltipFocusListener);
//        button6.setOnFocusChangeListener(tooltipFocusListener);


        button1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveTaskToBack(true);
            }
        });

        button2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //termuxController.killProcess("/data/data/com.termux/files/home/.jiotv_go/bin/jiotv_go");
                termuxController.rerunCustTermux();
            }
        });

        MoreOptions.setButtonClickListener(TermuxActivity.this, button3);

        button5.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(TermuxActivity.this, PluginManagerActivity.class);
                startActivity(intent);
            }
        });


        buttonHana.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(TermuxActivity.this, HanaPlayerActivity.class);
                startActivity(intent);
            }
        });

        button4.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                termuxController.exitApp();
            }
        });


//        button6.setOnClickListener(new View.OnClickListener() {
//            @Override
//            public void onClick(View v) {
//
//                SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
//                boolean isIptvSet = prefs.getBoolean("isIptvSet", false);
//
//                Intent intent;
//                if (isIptvSet) {
//                    intent = new Intent(TermuxActivity.this, AppPickerActivity.class);
//                } else {
////                    intent = new Intent(TermuxActivity.this, WebViewPlayerActivity.class);
////                    intent.putExtra("url", "http://localhost:8181");
//                    intent = new Intent(TermuxActivity.this, AppPickerActivity.class);
//                }
//                startActivity(intent);
//
//
//            }
//        });

//        if (!BuildConfig.DEBUG) {
//            checkForUpdate();
//        }

        if (true) {
            checkForUpdate();
        }

        Executors.newSingleThreadExecutor().execute(() -> {
            boolean isPremium = TxVerify.isPremium(TermuxActivity.this);
            TxUtils.checkPluginAndStartService(TermuxActivity.this, 8180, true, isPremium);
        });


        hanaPlayerViz();

        updateAllPlaylistsInBackground(this);

//        new java.io.File(getFilesDir(), "epg_cache.json").delete(); getSharedPreferences("epg_prefs", MODE_PRIVATE).edit().clear().apply();
/////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

        // Load termux shared preferences
        // This will also fail if TermuxConstants.TERMUX_PACKAGE_NAME does not equal applicationId
        mPreferences = TermuxAppSharedPreferences.build(this, true);
        if (mPreferences == null) {
            // An AlertDialog should have shown to kill the app, so we don't continue running activity code
            mIsInvalidState = true;
            return;
        }

        setMargins();

        mTermuxActivityRootView = findViewById(R.id.activity_termux_root_view);
        mTermuxActivityRootView.setActivity(this);
//        mTermuxActivityBottomSpaceView = findViewById(R.id.activity_termux_bottom_space_view);
        mTermuxActivityRootView.setOnApplyWindowInsetsListener(new TermuxActivityRootView.WindowInsetsListener());

        View content = findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            mNavBarHeight = insets.getSystemWindowInsetBottom();
            return insets;
        });

        if (mProperties.isUsingFullScreen()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        setTermuxTerminalViewAndClients();

        setTerminalToolbarView(savedInstanceState);

        setSettingsButtonView();

        setNewSessionButtonView();

        setToggleKeyboardView();

        registerForContextMenu(mTerminalView);

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        try {
            // Start the {@link TermuxService} and make it run regardless of who is bound to it
            Intent serviceIntent = new Intent(this, TermuxService.class);
            startService(serviceIntent);

            // Attempt to bind to the service, this will call the {@link #onServiceConnected(ComponentName, IBinder)}
            // callback if it succeeds.
            if (!bindService(serviceIntent, this, 0))
                throw new RuntimeException("bindService() failed");
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG,"TermuxActivity failed to start TermuxService", e);
            Logger.showToast(this,
                getString(e.getMessage() != null && e.getMessage().contains("app is in background") ?
                    R.string.error_termux_service_start_failed_bg : R.string.error_termux_service_start_failed_general),
                true);
            mIsInvalidState = true;
            return;
        }

        // Send the {@link TermuxConstants#BROADCAST_TERMUX_OPENED} broadcast to notify apps that Termux
        // app has been opened.
        TermuxUtils.sendTermuxOpenedBroadcast(this);
    }

    private void clearUpdateCache() {
        File file = new File(getExternalFilesDir(null), "update.apk");
        if (file.exists()) {
            file.delete();
        }
    }

    private boolean doesPluginPrefExist() {

        File prefFile = new java.io.File(
            getFilesDir().getParent() + "/shared_prefs/plugins_pref.xml"
        );

        return prefFile.exists();
    }

    private void hanaPlayerViz() {

        runOnUiThread(() -> {
            Button buttonHana = findViewById(R.id.buttonHana);

            if (doesPluginPrefExist()) {
                buttonHana.setVisibility(VISIBLE);
            } else {
                buttonHana.setVisibility(GONE);
            }
        });
    }

    private void checkForUpdate() {

        if (BuildConfig.DEBUG) {
            Log.d("GFX", "Debug build detected. Skipping update checks to save API limits.");
            return;
        }

        String localVersion = "0.0";

        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pInfo != null && pInfo.versionName != null && !pInfo.versionName.trim().isEmpty()) {
                localVersion = pInfo.versionName.trim();
            } else {
                Log.w("TxActivity", "versionName is null or empty in PackageInfo. Defaulting to 0.0");
            }
        } catch (PackageManager.NameNotFoundException e) {
            Log.e("TxActivity", "Package name not found", e);
        } catch (Exception e) {
            Log.e("TxActivity", "Unexpected error getting local version", e);
        }

        Log.d("GFX", "Local Version: " + localVersion);

        final String finalLocalVersion = localVersion;
        final boolean isPremium = TxVerify.isPremium(this);

        new Thread(() -> {
            boolean showUpdate = false;

            if (isPremium) {
                Log.d("GFX", "Checking GitLab for Premium update...");
                showUpdate = checkGitLabUpdate(finalLocalVersion);
            }

            if (!showUpdate) {
                if (isPremium) {
                    Log.d("GFX", "GitLab update not available for Premium user, checking GitHub...");
                } else {
                    Log.d("GFX", "Checking GitHub for standard update...");
                }
                showUpdate = checkGitHubUpdate(finalLocalVersion);
            }

            final boolean finalShowUpdate = showUpdate;
            runOnUiThread(() -> {
                Button updateBtn = findViewById(R.id.button_update);
                if (updateBtn != null) {
                    if (finalShowUpdate) {
                        updateBtn.setVisibility(View.VISIBLE);
                        updateBtn.setOnClickListener(v -> downloadAndInstallApk());
                    } else {
                        updateBtn.setVisibility(View.GONE);
                    }
                }
            });
        }).start();
    }

 
    private boolean checkGitLabUpdate(String localVersion) {
        try {
            URL url = new URL("https://gitlab.com/api/v4/projects/85983176/releases");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestProperty("Accept", "application/json");

            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:102.0) Gecko/102.0 Firefox/102.0");

            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);

            int responseCode = connection.getResponseCode();
            Log.d("GFX", "GitLab API Response Code: " + responseCode);

            if (responseCode == HttpURLConnection.HTTP_OK) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();

                JSONArray releasesArray = new JSONArray(response.toString());
                if (releasesArray.length() == 0) {
                    Log.d("GFX", "GitLab returned an empty releases array.");
                    return false;
                }

                JSONObject latestRelease = releasesArray.getJSONObject(0);
                latestVersionTag = latestRelease.optString("tag_name", "").trim();
                String remoteVersion = latestVersionTag.replaceFirst("^[vV]", "");

                Log.d("GFX", "GitLab -> Local=" + localVersion + " Remote=" + remoteVersion + " Tag=" + latestVersionTag);

                if (isNewerVersion(remoteVersion, localVersion)) {
                    JSONObject assetsObj = latestRelease.optJSONObject("assets");
                    if (assetsObj != null) {
                        JSONArray links = assetsObj.optJSONArray("links");
                        if (links != null) {
                            downloadUrl = getApkUrlFromGitLabLinks(links);
                            Log.d("GFX", "GitLab Download URL found: " + downloadUrl);
                            return downloadUrl != null && !downloadUrl.isEmpty();
                        } else {
                            Log.e("GFX", "GitLab 'links' array is null!");
                        }
                    } else {
                        Log.e("GFX", "GitLab 'assets' object is null!");
                    }
                } else {
                    Log.d("GFX", "GitLab remote version is not newer than local version.");
                }
            } else {
                Log.e("GFX", "GitLab API failed with HTTP " + responseCode + ". Message: " + connection.getResponseMessage());
            }
        } catch (Exception e) {
            Log.e("TxActivity", "GitLab update check failed", e);
        }
        return false;
    }

    private boolean checkGitHubUpdate(String localVersion) {
        try {
            URL url = new URL("https://api.github.com/repos/siddharthsky/CustTermux/releases/latest");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json");

            connection.setRequestProperty("User-Agent", "CustTermux-App");

            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);

            int responseCode = connection.getResponseCode();
            Log.d("GFX", "GitHub API Response Code: " + responseCode);

            if (responseCode == HttpURLConnection.HTTP_OK) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();

                JSONObject jsonObject = new JSONObject(response.toString());
                latestVersionTag = jsonObject.optString("tag_name", "").trim();
                String remoteVersion = latestVersionTag.replaceFirst("^[vV]", "");

                Log.d("GFX", "GitHub -> Local=" + localVersion + " Remote=" + remoteVersion + " Tag=" + latestVersionTag);

                if (isNewerVersion(remoteVersion, localVersion)) {
                    JSONArray assets = jsonObject.optJSONArray("assets");
                    if (assets != null) {
                        downloadUrl = getApkUrlFromGitHubAssets(assets);
                        Log.d("GFX", "GitHub Download URL found: " + downloadUrl);
                        return downloadUrl != null && !downloadUrl.isEmpty();
                    }
                }
            } else {
                Log.e("GFX", "GitHub API failed with HTTP " + responseCode + ". Message: " + connection.getResponseMessage());
            }
        } catch (Exception e) {
            Log.e("TxActivity", "GitHub update check failed", e);
        }
        return false;
    }
    private String getApkUrlFromGitLabLinks(JSONArray links) throws Exception {
        String targetAbiSuffix = getTargetAbiSuffix();
        String fallbackSuffix = "universal.apk";
        String universalUrl = null;

        for (int i = 0; i < links.length(); i++) {
            JSONObject asset = links.getJSONObject(i);
            String fileName = asset.getString("name").toLowerCase(Locale.US);
            String directUrl = asset.getString("url");

            if (fileName.endsWith(targetAbiSuffix.toLowerCase(Locale.US))) {
                return directUrl;
            } else if (fileName.endsWith(fallbackSuffix)) {
                universalUrl = directUrl;
            }
        }

        return universalUrl;
    }

    private String getApkUrlFromGitHubAssets(JSONArray assets) throws Exception {
        String targetAbiSuffix = getTargetAbiSuffix();
        String fallbackSuffix = "universal.apk";
        String universalUrl = null;

        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String fileName = asset.getString("name").toLowerCase(Locale.US);
            String browserUrl = asset.getString("browser_download_url");

            if (fileName.endsWith(targetAbiSuffix.toLowerCase(Locale.US))) {
                return browserUrl;
            } else if (fileName.endsWith(fallbackSuffix)) {
                universalUrl = browserUrl;
            }
        }

        return universalUrl;
    }
    private boolean isNewerVersion(String remote, String local) {
        if (remote == null || local == null) {
            return false;
        }

        String cleanRemote = remote.trim().replaceAll("[^0-9.]", "");
        String cleanLocal = local.trim().replaceAll("[^0-9.]", "");

        String[] remoteParts = cleanRemote.split("\\.");
        String[] localParts = cleanLocal.split("\\.");

        int length = Math.max(remoteParts.length, localParts.length);

        for (int i = 0; i < length; i++) {
            int remoteValue = 0;
            int localValue = 0;

            // Safely parse remote part
            if (i < remoteParts.length && !remoteParts[i].isEmpty()) {
                try {
                    remoteValue = Integer.parseInt(remoteParts[i]);
                } catch (NumberFormatException e) {
                    Log.w("TxActivity", "Failed to parse remote version part: " + remoteParts[i]);
                }
            }

            // Safely parse local part
            if (i < localParts.length && !localParts[i].isEmpty()) {
                try {
                    localValue = Integer.parseInt(localParts[i]);
                } catch (NumberFormatException e) {
                    Log.w("TxActivity", "Failed to parse local version part: " + localParts[i]);
                }
            }

            // Compare
            if (remoteValue > localValue) {
                return true;
            }
            if (remoteValue < localValue) {
                return false;
            }
        }

        return false;
    }

    private String getApkUrlFromAssets(JSONArray assets) throws Exception {
        String targetAbiSuffix = getTargetAbiSuffix();
        String fallbackSuffix = "universal.apk";
        String universalUrl = null;

        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String fileName = asset.getString("name").toLowerCase(Locale.US);
            String browserUrl = asset.getString("browser_download_url");

            if (fileName.endsWith(targetAbiSuffix.toLowerCase(Locale.US))) {
                return browserUrl;
            } else if (fileName.endsWith(fallbackSuffix)) {
                universalUrl = browserUrl;
            }
        }

        return universalUrl;
    }

    private String getTargetAbiSuffix() {
        String[] abis = android.os.Build.SUPPORTED_ABIS;

        for (String abi : abis) {
            if (abi.equals("arm64-v8a")) return "arm64-v8a.apk";
            if (abi.equals("armeabi-v7a") || abi.equals("armeabi")) return "armeabi-v7a.apk";
            if (abi.equals("x86_64")) return "x86_64.apk";
            if (abi.equals("x86")) return "x86.apk";
        }
        return "universal.apk";
    }

    @SuppressLint("SetTextI18n")
    private void downloadAndInstallApk() {
        clearOldApkCaches();

        File file = new File(getExternalFilesDir(null),
            "update_" + latestVersionTag + ".apk");

        // Already downloaded
        if (file.exists() && file.length() > 0) {
            installApk(file);
            return;
        }

        LinearLayout progressContainer = findViewById(R.id.update_progress_container);
        ProgressBar progressBar = findViewById(R.id.update_progress_bar);
        TextView statusText = findViewById(R.id.update_status_text);

        progressContainer.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        statusText.setText("Starting download...");

        new Thread(() -> {

            HttpURLConnection connection = null;

            try {

                URL url = new URL(downloadUrl);

                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(true);
                connection.connect();

                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP Error: " + connection.getResponseCode());
                }

                int fileLength = connection.getContentLength();

                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(file)) {

                    byte[] buffer = new byte[8192];
                    int count;
                    long total = 0;

                    while ((count = input.read(buffer)) != -1) {

                        output.write(buffer, 0, count);
                        total += count;

                        if (fileLength > 0) {
                            int progress = (int) ((total * 100L) / fileLength);

                            long downloadedMB = total / (1024 * 1024);
                            long totalMB = fileLength / (1024 * 1024);

                            runOnUiThread(() -> {
                                progressBar.setProgress(progress);
                                statusText.setText(
                                    "Downloading... " +
                                        downloadedMB + " MB / " +
                                        totalMB + " MB (" +
                                        progress + "%)");
                            });
                        }
                    }

                    output.flush();
                }

                runOnUiThread(() -> {
                    statusText.setText("Download complete");
                    installApk(file);
                });

            } catch (Exception e) {

                Log.e("TxActivity", "Download failed", e);

                if (file.exists()) {
                    file.delete();
                }

                runOnUiThread(() -> {
                    progressContainer.setVisibility(View.GONE);
                    statusText.setText("Download failed");
                    Toast.makeText(
                        TermuxActivity.this,
                        "Failed to download update.",
                        Toast.LENGTH_SHORT
                    ).show();
                });

            } finally {

                if (connection != null) {
                    connection.disconnect();
                }

            }

        }).start();
    }
    private void clearOldApkCaches() {

        File dir = getExternalFilesDir(null);

        if (dir == null || !dir.exists()) {
            return;
        }

        File[] files = dir.listFiles();

        if (files == null) {
            return;
        }

        String currentFile = "update_" + latestVersionTag + ".apk";

        for (File file : files) {

            if (!file.isFile()) {
                continue;
            }

            String name = file.getName();

            if (name.startsWith("update_")
                && name.endsWith(".apk")
                && !name.equals(currentFile)) {

                boolean deleted = file.delete();

                Log.d("TxActivity",
                    "Deleted cached APK: " + name + " -> " + deleted);
            }
        }
    }

    private void installApk(File file) {

        if (!file.exists()) {

            Toast.makeText(
                this,
                "Downloaded APK not found.",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            if (!getPackageManager().canRequestPackageInstalls()) {

                Intent intent = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())
                );

                startActivity(intent);

                Toast.makeText(
                    this,
                    "Please allow installation from this app.",
                    Toast.LENGTH_LONG
                ).show();

                return;
            }
        }

        Uri apkUri = FileProvider.getUriForFile(
            this,
            getPackageName() + ".provider",
            file
        );

        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(
            apkUri,
            "application/vnd.android.package-archive"
        );

        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            startActivity(intent);
        } catch (Exception e) {

            Log.e("TxActivity", "Unable to launch installer", e);

            Toast.makeText(
                this,
                "Unable to start package installer.",
                Toast.LENGTH_SHORT
            ).show();
        }
    }

    /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////
///
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            updateIpAddress();
            updatePermissionStatus();

            boolean alreadyDone = getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean("setup_done_permanently", false);

            if (!alreadyDone) {
                boolean justFinished = checkSetupDone();

                if (justFinished) {
                    Log.d(LOG_TAG, "Setup just finished! Stopping setup check.");
                }
            }

            handler.postDelayed(this, 2000);
        }
    };

    private void updateIpAddress() {
        new Thread(() -> {
            String ipAddress;
            try {
                ipAddress = getIPAddress();
            } catch (Exception e) {
                ipAddress = null;
            }
            final String finalIp = ipAddress;
            runOnUiThread(() -> {
                if (ipAddressText != null) {
                    if (finalIp == null) {
                        ipAddressText.setText("No Network");
                    } else {
                        ipAddressText.setText(finalIp);
                    }
                }
            });
        }).start();
    }

    private String getIPAddress() {
        try {
            // 1. Try WifiManager for active Wi-Fi connection IP address
            WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifiManager != null && wifiManager.isWifiEnabled()) {
                WifiInfo wifiInfo = wifiManager.getConnectionInfo();
                if (wifiInfo != null) {
                    int ipInt = wifiInfo.getIpAddress();
                    if (ipInt != 0) {
                        return String.format(java.util.Locale.US, "%d.%d.%d.%d",
                            (ipInt & 0xff),
                            (ipInt >> 8 & 0xff),
                            (ipInt >> 16 & 0xff),
                            (ipInt >> 24 & 0xff));
                    }
                }
            }

            // 2. Try ConnectivityManager active network LinkProperties (Android 6.0+)
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network activeNetwork = cm.getActiveNetwork();
                if (activeNetwork != null) {
                    LinkProperties lp = cm.getLinkProperties(activeNetwork);
                    if (lp != null) {
                        for (LinkAddress linkAddress : lp.getLinkAddresses()) {
                            InetAddress inetAddress = linkAddress.getAddress();
                            if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
                                String host = inetAddress.getHostAddress();
                                if (host != null && !host.isEmpty()) {
                                    return host;
                                }
                            }
                        }
                    }
                }
            }

            // 3. NetworkInterface iteration with Wi-Fi / Ethernet priority
            java.util.Enumeration<NetworkInterface> interfacesEnum = NetworkInterface.getNetworkInterfaces();
            if (interfacesEnum != null) {
                java.util.List<NetworkInterface> interfaces = java.util.Collections.list(interfacesEnum);

                // Pass 1: Prioritize Wi-Fi and Ethernet interfaces (wlan*, eth*)
                for (NetworkInterface netInterface : interfaces) {
                    if (!netInterface.isUp() || netInterface.isLoopback()) continue;
                    String name = netInterface.getName().toLowerCase(java.util.Locale.US);
                    if (name.startsWith("wlan") || name.startsWith("eth") || name.contains("wlan") || name.contains("eth")) {
                        for (InetAddress address : java.util.Collections.list(netInterface.getInetAddresses())) {
                            if (!address.isLoopbackAddress() && address instanceof Inet4Address) {
                                String host = address.getHostAddress();
                                if (host != null && !host.isEmpty()) {
                                    return host;
                                }
                            }
                        }
                    }
                }

                // Pass 2: Fallback to non-cellular, non-VPN, non-virtual interfaces
                for (NetworkInterface netInterface : interfaces) {
                    if (!netInterface.isUp() || netInterface.isLoopback()) continue;
                    String name = netInterface.getName().toLowerCase(java.util.Locale.US);
                    if (name.startsWith("rmnet") || name.startsWith("tun") || name.startsWith("dummy")
                        || name.startsWith("p2p") || name.startsWith("v4-wlan") || name.startsWith("docker")) {
                        continue;
                    }
                    for (InetAddress address : java.util.Collections.list(netInterface.getInetAddresses())) {
                        if (!address.isLoopbackAddress() && address instanceof Inet4Address) {
                            String host = address.getHostAddress();
                            if (host != null && !host.isEmpty()) {
                                return host;
                            }
                        }
                    }
                }

                // Pass 3: Final fallback to any valid IPv4 address
                for (NetworkInterface netInterface : interfaces) {
                    if (!netInterface.isUp() || netInterface.isLoopback()) continue;
                    for (InetAddress address : java.util.Collections.list(netInterface.getInetAddresses())) {
                        if (!address.isLoopbackAddress() && address instanceof Inet4Address) {
                            String host = address.getHostAddress();
                            if (host != null && !host.isEmpty()) {
                                return host;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void updatePermissionStatus() {

        boolean storageGranted = PermissionUtils.checkStoragePermission(
            this, PermissionUtils.isLegacyExternalStoragePossible(this)
        );

        if (storageGranted) {
//            storageStatus.setText("Granted");
//            storageStatus.setTextColor(0xFF00C853);
            storageDot.setTextColor(android.graphics.Color.TRANSPARENT);
        } else {
//            storageStatus.setText("Not Granted");
//            storageStatus.setTextColor(0xFFFF5252);
            storageDot.setTextColor(android.graphics.Color.parseColor("#FF5252"));
        }

        boolean overlayGranted;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            overlayGranted = true;
        } else {
            try {
                overlayGranted = Settings.canDrawOverlays(this);
            } catch (Exception e) {
                overlayGranted = true;
            }
        }

        if (overlayGranted) {
//            overlayStatus.setText("Granted");
//            overlayStatus.setTextColor(0xFF00C853);
            overlayDot.setTextColor(android.graphics.Color.TRANSPARENT);
        } else {
//            overlayStatus.setText("Not Granted");
//            overlayStatus.setTextColor(0xFFFF5252);
            overlayDot.setTextColor(android.graphics.Color.parseColor("#FF5252"));
        }

        boolean isPremium = TxVerify.isPremium(this);

        if (proBadgeStatus != null) {
            proBadgeStatus.setVisibility(isPremium ? VISIBLE : GONE);
        }
    }


    /////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////


    @Override
    public void onStart() {
        super.onStart();
        Logger.logDebug(LOG_TAG, "onStart");

        if (mIsInvalidState) return;

        mIsVisible = true;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStart();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStart();

        if (mPreferences.isTerminalMarginAdjustmentEnabled())
            addTermuxActivityRootViewGlobalLayoutListener();

        registerTermuxActivityBroadcastReceiver();

        SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
        boolean isSetupDone = prefs.getBoolean("setup_done", false);

        if (!isSetupDone) {
            Intent intent = new Intent(TermuxActivity.this, SetupWizardActivity.class);
            startActivity(intent);
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        updateIpAddress();
        startup.onResumeCheck();
        hanaPlayerViz();
        checkSetupDone();
        checkRestartRequired();

        setupAds();

        File homeDir = new File(getFilesDir(), "home");
        File launchFile = new File(homeDir, ".launch");

        redirectShown = false;

        if (redirectCheckTask != null) {
            handler.removeCallbacks(redirectCheckTask);
        }

        final int[] attempt = {0};

        redirectCheckTask = new Runnable() {
            @Override
            public void run() {
                attempt[0]++;

                if (isFinishing() || isDestroyed() || !mIsVisible) {
                    return;
                }

                if (launchFile.exists()) {
                    showRedirectDialog();
                    return;
                }

                if (attempt[0] < 10) {
                    Log.d("FILE", "TRY: " + attempt[0]);
                    handler.postDelayed(this, 750);
                }
            }
        };

        SharedPreferences settings = this.getSharedPreferences("settings", MODE_PRIVATE);
        boolean autoStart = settings.getBoolean("auto_start", false);

        if (autoStart) {
            handler.postDelayed(redirectCheckTask, 300);
        }



        Logger.logVerbose(LOG_TAG, "onResume");

        if (mIsInvalidState) return;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onResume();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onResume();

        // Check if a crash happened on last run of the app or if a plugin crashed and show a
        // notification with the crash details if it did
        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(this, LOG_TAG);

        checkPluginUpdatesAndAnimate();

        mIsOnResumeAfterOnCreate = false;
    }

    private void checkPluginUpdatesAndAnimate() {
        if (button5 == null) return;
        com.termux.sky.plugins_utils.PluginUpdateChecker.checkUpdatesAsync(this, (hasUpdates, ports) -> {
            if (isFinishing() || isDestroyed()) return;
            if (hasUpdates) {
                if (pluginBtnAnimator == null) {
                    pluginBtnAnimator = android.animation.ObjectAnimator.ofFloat(button5, "alpha", 1.0f, 0.3f);
                    pluginBtnAnimator.setDuration(600);
                    pluginBtnAnimator.setRepeatCount(android.animation.ObjectAnimator.INFINITE);
                    pluginBtnAnimator.setRepeatMode(android.animation.ObjectAnimator.REVERSE);
                    pluginBtnAnimator.start();
                } else if (!pluginBtnAnimator.isStarted()) {
                    pluginBtnAnimator.start();
                }
            } else {
                if (pluginBtnAnimator != null) {
                    pluginBtnAnimator.cancel();
                    pluginBtnAnimator = null;
                    button5.setAlpha(1.0f);
                }
            }
        });
    }

    private boolean checkSetupDone() {
        File homeDir = new File(getFilesDir(), "home");
        File ctxFile = new File(homeDir, ".CTxEngine");

        if (ctxFile.exists()) {
            restartBanner.setVisibility(GONE);
            Log.d("TxActivity", "Setup confirmed: Marker file found.");

            getSharedPreferences("settings", MODE_PRIVATE)
                .edit()
                .putBoolean("setup_done_permanently", true)
                .apply();

            return true;
        } else {
            restartBanner.setBackground(ContextCompat.getDrawable(this, R.drawable.tv_notice_bg));
            restartBanner.setText("Initial setup in progress: Downloading dependencies and configuring environment...");
            restartBanner.setVisibility(VISIBLE);
            return false;
        }
    }


    private void checkRestartRequired() {
        SharedPreferences settings = getSharedPreferences("settings", MODE_PRIVATE);
        boolean needsRestart = settings.getBoolean("plugin_restart", false);

        if (needsRestart) {
            restartBanner.setBackground(ContextCompat.getDrawable(this, R.drawable.tv_warning_bg));
            restartBanner.setText("Action Required: Please restart app after plugin installation.");
            restartBanner.setVisibility(VISIBLE);
        } else {
            restartBanner.setVisibility(GONE);
        }
    }

    private void showRedirectDialog() {
        showRedirectOnce();
    }

    private void dismissRedirectDialog() {
        try {
            if (redirect != null && redirect.isShowing()) {
                redirect.cancel();
            }
        } catch (Exception ignored) {}

        redirect = null;
    }

    @Override
    protected void onPause() {
        super.onPause();

        redirectShown = false;

        if (launchObserver != null) {
            launchObserver.stopWatching();
            launchObserver = null;
        }

        if (redirectCheckTask != null) {
            handler.removeCallbacks(redirectCheckTask);
        }

        if (pluginBtnAnimator != null) {
            pluginBtnAnimator.cancel();
            pluginBtnAnimator = null;
            if (button5 != null) {
                button5.setAlpha(1.0f);
            }
        }

        dismissRedirectDialog();
    }

    public synchronized void showRedirectOnce() {
        if (redirectShown) return;

        redirectShown = true;

        if (redirectCheckTask != null) {
            handler.removeCallbacks(redirectCheckTask);
            redirectCheckTask = null;
        }

        runOnUiThread(() -> {
            if (redirect == null) {
                redirect = new AutoAppRedirectDialog();
            }

            AutoAppRedirectDialog currentRedirect = redirect;

            if (currentRedirect.isShowing()) return;

            if (!TxVerify.isPremium(this)) {
                currentRedirect.preloadBanner(TermuxActivity.this);
            }

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && redirect == currentRedirect) {
                    redirect.show(TermuxActivity.this);
                }
            }, 200);
        });
    }

        @Override
    protected void onStop() {
        super.onStop();

        dismissRedirectDialog();

        Logger.logDebug(LOG_TAG, "onStop");

        if (mIsInvalidState) return;

        mIsVisible = false;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStop();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStop();

        removeTermuxActivityRootViewGlobalLayoutListener();

        unregisterTermuxActivityBroadcastReceiver();
        getDrawer().closeDrawers();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        Logger.logDebug(LOG_TAG, "onDestroy");

        if (launchObserver != null) {
            launchObserver.stopWatching();
            launchObserver = null;
        }

        handler.removeCallbacks(refreshRunnable);

        if (mIsInvalidState) return;

        if (mTermuxService != null) {
            // Do not leave service and session clients with references to activity.
            mTermuxService.unsetTermuxTerminalSessionClient();
            mTermuxService = null;
        }

        try {
            unbindService(this);
        } catch (Exception e) {
            // ignore.
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle savedInstanceState) {
        super.onSaveInstanceState(savedInstanceState);

        Logger.logVerbose(LOG_TAG, "onSaveInstanceState");

        saveTerminalToolbarTextInput(savedInstanceState);
        savedInstanceState.putBoolean(ARG_ACTIVITY_RECREATED, true);

        savedInstanceState.putBoolean("redirectShown", redirectShown);
    }





    /**
     * Part of the {@link ServiceConnection} interface. The service is bound with
     * {@link #bindService(Intent, ServiceConnection, int)} in {@link #onCreate(Bundle)} which will cause a call to this
     * callback method.
     */
    @Override
    public void onServiceConnected(ComponentName componentName, IBinder service) {
        Logger.logDebug(LOG_TAG, "onServiceConnected");

        mTermuxService = ((TermuxService.LocalBinder) service).service;

        setTermuxSessionsListView();

        final Intent intent = getIntent();
        setIntent(null);

        if (mTermuxService.isTermuxSessionsEmpty()) {
            if (mIsVisible) {
                TermuxInstaller.setupBootstrapIfNeeded(TermuxActivity.this, () -> {
                    if (mTermuxService == null) return; // Activity might have been destroyed.
                    try {
                        boolean launchFailsafe = false;
                        if (intent != null && intent.getExtras() != null) {
                            launchFailsafe = intent.getExtras().getBoolean(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                        }
                        mTermuxTerminalSessionActivityClient.addNewSession(launchFailsafe, null);
                    } catch (WindowManager.BadTokenException e) {
                        // Activity finished - ignore.
                    }
                });
            } else {
                // The service connected while not in foreground - just bail out.
                finishActivityIfNotFinishing();
            }
        } else {
            // If termux was started from launcher "New session" shortcut and activity is recreated,
            // then the original intent will be re-delivered, resulting in a new session being re-added
            // each time.
            if (!mIsActivityRecreated && intent != null && Intent.ACTION_RUN.equals(intent.getAction())) {
                // Android 7.1 app shortcut from res/xml/shortcuts.xml.
                boolean isFailSafe = intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                mTermuxTerminalSessionActivityClient.addNewSession(isFailSafe, null);
            } else {
                mTermuxTerminalSessionActivityClient.setCurrentSession(mTermuxTerminalSessionActivityClient.getCurrentStoredSessionOrLast());
            }
        }

        // Update the {@link TerminalSession} and {@link TerminalEmulator} clients.
        mTermuxService.setTermuxTerminalSessionClient(mTermuxTerminalSessionActivityClient);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        Logger.logDebug(LOG_TAG, "onServiceDisconnected");

        // Respect being stopped from the {@link TermuxService} notification action.
        finishActivityIfNotFinishing();
    }






    private void reloadProperties() {
        mProperties.loadTermuxPropertiesFromDisk();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadProperties();
    }



    private void setActivityTheme() {
        // Update NightMode.APP_NIGHT_MODE
        TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());

        // Set activity night mode. If NightMode.SYSTEM is set, then android will automatically
        // trigger recreation of activity when uiMode/dark mode configuration is changed so that
        // day or night theme takes affect.
        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);
    }

    private void setMargins() {
        RelativeLayout relativeLayout = findViewById(R.id.activity_termux_root_relative_layout);
        int marginHorizontal = mProperties.getTerminalMarginHorizontal();
        int marginVertical = mProperties.getTerminalMarginVertical();
        ViewUtils.setLayoutMarginsInDp(relativeLayout, marginHorizontal, marginVertical, marginHorizontal, marginVertical);
    }



    public void addTermuxActivityRootViewGlobalLayoutListener() {
        getTermuxActivityRootView().getViewTreeObserver().addOnGlobalLayoutListener(getTermuxActivityRootView());
    }

    public void removeTermuxActivityRootViewGlobalLayoutListener() {
        if (getTermuxActivityRootView() != null)
            getTermuxActivityRootView().getViewTreeObserver().removeOnGlobalLayoutListener(getTermuxActivityRootView());
    }



    private void setTermuxTerminalViewAndClients() {
        // Set termux terminal view and session clients
        mTermuxTerminalSessionActivityClient = new TermuxTerminalSessionActivityClient(this);
        mTermuxTerminalViewClient = new TermuxTerminalViewClient(this, mTermuxTerminalSessionActivityClient);

        // Set termux terminal view
        mTerminalView = findViewById(R.id.terminal_view);
        mTerminalView.setTerminalViewClient(mTermuxTerminalViewClient);

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onCreate();

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onCreate();
    }

    private void setTermuxSessionsListView() {
        ListView termuxSessionsListView = findViewById(R.id.terminal_sessions_list);
        mTermuxSessionListViewController = new TermuxSessionsListViewController(this, mTermuxService.getTermuxSessions());
        termuxSessionsListView.setAdapter(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemClickListener(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemLongClickListener(mTermuxSessionListViewController);
    }



    private void setTerminalToolbarView(Bundle savedInstanceState) {
        mTermuxTerminalExtraKeys = new TermuxTerminalExtraKeys(this, mTerminalView,
            mTermuxTerminalViewClient, mTermuxTerminalSessionActivityClient);

        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (mPreferences.shouldShowTerminalToolbar()) terminalToolbarViewPager.setVisibility(VISIBLE);

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        mTerminalToolbarDefaultHeight = layoutParams.height;

        setTerminalToolbarHeight();

        String savedTextInput = null;
        if (savedInstanceState != null)
            savedTextInput = savedInstanceState.getString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT);

        terminalToolbarViewPager.setAdapter(new TerminalToolbarViewPager.PageAdapter(this, savedTextInput));
        terminalToolbarViewPager.addOnPageChangeListener(new TerminalToolbarViewPager.OnPageChangeListener(this, terminalToolbarViewPager));
    }

    private void setTerminalToolbarHeight() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        layoutParams.height = Math.round(mTerminalToolbarDefaultHeight *
            (mTermuxTerminalExtraKeys.getExtraKeysInfo() == null ? 0 : mTermuxTerminalExtraKeys.getExtraKeysInfo().getMatrix().length) *
            mProperties.getTerminalToolbarHeightScaleFactor());
        terminalToolbarViewPager.setLayoutParams(layoutParams);
    }

    public void toggleTerminalToolbar() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        final boolean showNow = mPreferences.toogleShowTerminalToolbar();
        Logger.showToast(this, (showNow ? getString(R.string.msg_enabling_terminal_toolbar) : getString(R.string.msg_disabling_terminal_toolbar)), true);
        terminalToolbarViewPager.setVisibility(showNow ? VISIBLE : GONE);
        if (showNow && isTerminalToolbarTextInputViewSelected()) {
            // Focus the text input view if just revealed.
            findViewById(R.id.terminal_toolbar_text_input).requestFocus();
        }
    }

    private void saveTerminalToolbarTextInput(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;

        final EditText textInputView = findViewById(R.id.terminal_toolbar_text_input);
        if (textInputView != null) {
            String textInput = textInputView.getText().toString();
            if (!textInput.isEmpty()) savedInstanceState.putString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT, textInput);
        }
    }



    private void setSettingsButtonView() {
        ImageButton settingsButton = findViewById(R.id.settings_button);
        settingsButton.setOnClickListener(v -> {
            ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
        });
    }

    private void setNewSessionButtonView() {
        View newSessionButton = findViewById(R.id.new_session_button);
        newSessionButton.setOnClickListener(v -> mTermuxTerminalSessionActivityClient.addNewSession(false, null));
        newSessionButton.setOnLongClickListener(v -> {
            TextInputDialogUtils.textInput(TermuxActivity.this, R.string.title_create_named_session, null,
                R.string.action_create_named_session_confirm, text -> mTermuxTerminalSessionActivityClient.addNewSession(false, text),
                R.string.action_new_session_failsafe, text -> mTermuxTerminalSessionActivityClient.addNewSession(true, text),
                -1, null, null);
            return true;
        });
    }

    private void setToggleKeyboardView() {
        findViewById(R.id.toggle_keyboard_button).setOnClickListener(v -> {
            mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
            getDrawer().closeDrawers();
        });

        findViewById(R.id.toggle_keyboard_button).setOnLongClickListener(v -> {
            toggleTerminalToolbar();
            return true;
        });
    }





    @SuppressLint({"RtlHardcoded", "MissingSuperCall"})
    @Override
    public void onBackPressed() {
        if (!TxVerify.isPremium(this)) {
            StartAppAd.onBackPressed(this);
        }

        if (getDrawer().isDrawerOpen(Gravity.LEFT)) {
            getDrawer().closeDrawers();
        } else {
            finishActivityIfNotFinishing();
        }
    }

        public void finishActivityIfNotFinishing() {
        // prevent duplicate calls to finish() if called from multiple places
        if (!TermuxActivity.this.isFinishing()) {
            finish();
        }
    }

    /** Show a toast and dismiss the last one if still visible. */
    public void showToast(String text, boolean longDuration) {
        if (text == null || text.isEmpty()) return;
        if (mLastToast != null) mLastToast.cancel();
        mLastToast = Toast.makeText(TermuxActivity.this, text, longDuration ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        mLastToast.setGravity(Gravity.TOP, 0, 0);
        mLastToast.show();
    }



    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        TerminalSession currentSession = getCurrentSession();
        if (currentSession == null) return;

        boolean autoFillEnabled = mTerminalView.isAutoFillEnabled();

        menu.add(Menu.NONE, CONTEXT_MENU_SELECT_URL_ID, Menu.NONE, R.string.action_select_url);
        menu.add(Menu.NONE, CONTEXT_MENU_SHARE_TRANSCRIPT_ID, Menu.NONE, R.string.action_share_transcript);
        if (!DataUtils.isNullOrEmpty(mTerminalView.getStoredSelectedText()))
            menu.add(Menu.NONE, CONTEXT_MENU_SHARE_SELECTED_TEXT, Menu.NONE, R.string.action_share_selected_text);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_USERNAME, Menu.NONE, R.string.action_autofill_username);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_PASSWORD, Menu.NONE, R.string.action_autofill_password);
        menu.add(Menu.NONE, CONTEXT_MENU_RESET_TERMINAL_ID, Menu.NONE, R.string.action_reset_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_KILL_PROCESS_ID, Menu.NONE, getResources().getString(R.string.action_kill_process, getCurrentSession().getPid())).setEnabled(currentSession.isRunning());
        menu.add(Menu.NONE, CONTEXT_MENU_STYLING_ID, Menu.NONE, R.string.action_style_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON, Menu.NONE, R.string.action_toggle_keep_screen_on).setCheckable(true).setChecked(mPreferences.shouldKeepScreenOn());
        menu.add(Menu.NONE, CONTEXT_MENU_HELP_ID, Menu.NONE, R.string.action_open_help);
        menu.add(Menu.NONE, CONTEXT_MENU_SETTINGS_ID, Menu.NONE, R.string.action_open_settings);
        menu.add(Menu.NONE, CONTEXT_MENU_REPORT_ID, Menu.NONE, R.string.action_report_issue);
    }

    /** Hook system menu to show context menu instead. */
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        mTerminalView.showContextMenu();
        return false;
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        TerminalSession session = getCurrentSession();

        switch (item.getItemId()) {
            case CONTEXT_MENU_SELECT_URL_ID:
                mTermuxTerminalViewClient.showUrlSelection();
                return true;
            case CONTEXT_MENU_SHARE_TRANSCRIPT_ID:
                mTermuxTerminalViewClient.shareSessionTranscript();
                return true;
            case CONTEXT_MENU_SHARE_SELECTED_TEXT:
                mTermuxTerminalViewClient.shareSelectedText();
                return true;
            case CONTEXT_MENU_AUTOFILL_USERNAME:
                mTerminalView.requestAutoFillUsername();
                return true;
            case CONTEXT_MENU_AUTOFILL_PASSWORD:
                mTerminalView.requestAutoFillPassword();
                return true;
            case CONTEXT_MENU_RESET_TERMINAL_ID:
                onResetTerminalSession(session);
                return true;
            case CONTEXT_MENU_KILL_PROCESS_ID:
                showKillSessionDialog(session);
                return true;
            case CONTEXT_MENU_STYLING_ID:
                showStylingDialog();
                return true;
            case CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON:
                toggleKeepScreenOn();
                return true;
            case CONTEXT_MENU_HELP_ID:
                ActivityUtils.startActivity(this, new Intent(this, HelpActivity.class));
                return true;
            case CONTEXT_MENU_SETTINGS_ID:
                ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
                return true;
            case CONTEXT_MENU_REPORT_ID:
                mTermuxTerminalViewClient.reportIssueFromTranscript();
                return true;
            default:
                return super.onContextItemSelected(item);
        }
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        // onContextMenuClosed() is triggered twice if back button is pressed to dismiss instead of tap for some reason
        mTerminalView.onContextMenuClosed(menu);
    }

    private void showKillSessionDialog(TerminalSession session) {
        if (session == null) return;

        final AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setIcon(android.R.drawable.ic_dialog_alert);
        b.setMessage(R.string.title_confirm_kill_process);
        b.setPositiveButton(android.R.string.yes, (dialog, id) -> {
            dialog.dismiss();
            session.finishIfRunning();
        });
        b.setNegativeButton(android.R.string.no, null);
        b.show();
    }

    private void onResetTerminalSession(TerminalSession session) {
        if (session != null) {
            session.reset();
            showToast(getResources().getString(R.string.msg_terminal_reset), true);

            if (mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.onResetTerminalSession();
        }
    }

    private void showStylingDialog() {
        Intent stylingIntent = new Intent();
        stylingIntent.setClassName(TermuxConstants.TERMUX_STYLING_PACKAGE_NAME, TermuxConstants.TERMUX_STYLING_APP.TERMUX_STYLING_ACTIVITY_NAME);
        try {
            startActivity(stylingIntent);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            // The startActivity() call is not documented to throw IllegalArgumentException.
            // However, crash reporting shows that it sometimes does, so catch it here.
            new AlertDialog.Builder(this).setMessage(getString(R.string.error_styling_not_installed))
                .setPositiveButton(R.string.action_styling_install,
                    (dialog, which) -> ActivityUtils.startActivity(this, new Intent(Intent.ACTION_VIEW, Uri.parse(TermuxConstants.TERMUX_STYLING_FDROID_PACKAGE_URL))))
                .setNegativeButton(android.R.string.cancel, null).show();
        }
    }
    private void toggleKeepScreenOn() {
        if (mTerminalView.getKeepScreenOn()) {
            mTerminalView.setKeepScreenOn(false);
            mPreferences.setKeepScreenOn(false);
        } else {
            mTerminalView.setKeepScreenOn(true);
            mPreferences.setKeepScreenOn(true);
        }
    }



    /**
     * For processes to access primary external storage (/sdcard, /storage/emulated/0, ~/storage/shared),
     * termux needs to be granted legacy WRITE_EXTERNAL_STORAGE or MANAGE_EXTERNAL_STORAGE permissions
     * if targeting targetSdkVersion 30 (android 11) and running on sdk 30 (android 11) and higher.
     */
    public void requestStoragePermission(boolean isPermissionCallback) {
        new Thread() {
            @Override
            public void run() {
                // Do not ask for permission again
                int requestCode = isPermissionCallback ? -1 : PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION;

                // If permission is granted, then also setup storage symlinks.
                if(PermissionUtils.checkAndRequestLegacyOrManageExternalStoragePermission(
                    TermuxActivity.this, requestCode, !isPermissionCallback)) {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_granted_on_request));

                    TermuxInstaller.setupStorageSymlinks(TermuxActivity.this);
                } else {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_not_granted_on_request));
                }
            }
        }.start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Logger.logVerbose(LOG_TAG, "onActivityResult: requestCode: " + requestCode + ", resultCode: "  + resultCode + ", data: "  + IntentUtils.getIntentString(data));
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        }

        TxUtils.handleRestoreResult(this, requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Logger.logVerbose(LOG_TAG, "onRequestPermissionsResult: requestCode: " + requestCode + ", permissions: "  + Arrays.toString(permissions) + ", grantResults: "  + Arrays.toString(grantResults));
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        }
    }



    public int getNavBarHeight() {
        return mNavBarHeight;
    }

    public TermuxActivityRootView getTermuxActivityRootView() {
        return mTermuxActivityRootView;
    }

    public View getTermuxActivityBottomSpaceView() {
        return mTermuxActivityBottomSpaceView;
    }

    public ExtraKeysView getExtraKeysView() {
        return mExtraKeysView;
    }

    public TermuxTerminalExtraKeys getTermuxTerminalExtraKeys() {
        return mTermuxTerminalExtraKeys;
    }

    public void setExtraKeysView(ExtraKeysView extraKeysView) {
        mExtraKeysView = extraKeysView;
    }

    public DrawerLayout getDrawer() {
        return (DrawerLayout) findViewById(R.id.drawer_layout);
    }


    public ViewPager getTerminalToolbarViewPager() {
        return (ViewPager) findViewById(R.id.terminal_toolbar_view_pager);
    }

    public float getTerminalToolbarDefaultHeight() {
        return mTerminalToolbarDefaultHeight;
    }

    public boolean isTerminalViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 0;
    }

    public boolean isTerminalToolbarTextInputViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 1;
    }


    public void termuxSessionListNotifyUpdated() {
        mTermuxSessionListViewController.notifyDataSetChanged();
    }

    public boolean isVisible() {
        return mIsVisible;
    }

    public boolean isOnResumeAfterOnCreate() {
        return mIsOnResumeAfterOnCreate;
    }

    public boolean isActivityRecreated() {
        return mIsActivityRecreated;
    }



    public TermuxService getTermuxService() {
        return mTermuxService;
    }

    public TerminalView getTerminalView() {
        return mTerminalView;
    }

    public TermuxTerminalViewClient getTermuxTerminalViewClient() {
        return mTermuxTerminalViewClient;
    }

    public TermuxTerminalSessionActivityClient getTermuxTerminalSessionClient() {
        return mTermuxTerminalSessionActivityClient;
    }

    @Nullable
    public TerminalSession getCurrentSession() {
        if (mTerminalView != null)
            return mTerminalView.getCurrentSession();
        else
            return null;
    }

    public TermuxAppSharedPreferences getPreferences() {
        return mPreferences;
    }

    public TermuxAppSharedProperties getProperties() {
        return mProperties;
    }




    public static void updateTermuxActivityStyling(Context context, boolean recreateActivity) {
        // Make sure that terminal styling is always applied.
        Intent stylingIntent = new Intent(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        stylingIntent.putExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, recreateActivity);
        context.sendBroadcast(stylingIntent);
    }

    private void registerTermuxActivityBroadcastReceiver() {
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_PLUGINS_READY);

        registerReceiver(mTermuxActivityBroadcastReceiver, intentFilter);
    }

    private void unregisterTermuxActivityBroadcastReceiver() {
        unregisterReceiver(mTermuxActivityBroadcastReceiver);
    }

    private void fixTermuxActivityBroadcastReceiverIntent(Intent intent) {
        if (intent == null) return;

        String extraReloadStyle = intent.getStringExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
        if ("storage".equals(extraReloadStyle)) {
            intent.removeExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
            intent.setAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);
        }
    }

    class TermuxActivityBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;

            if (mIsVisible) {
                fixTermuxActivityBroadcastReceiverIntent(intent);

                switch (intent.getAction()) {
                    case TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH:
                        Logger.logDebug(LOG_TAG, "Received intent to notify app crash");
                        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(context, LOG_TAG);
                        return;
                    case TERMUX_ACTIVITY.ACTION_RELOAD_STYLE:
                        Logger.logDebug(LOG_TAG, "Received intent to reload styling");
                        reloadActivityStyling(intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, true));
                        return;
                    case TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS:
                        Logger.logDebug(LOG_TAG, "Received intent to request storage permissions");
                        requestStoragePermission(true);
                        return;
                    case TERMUX_ACTIVITY.ACTION_PLUGINS_READY:
                        Logger.logDebug(LOG_TAG, "Received intent: PLUGINS_READY, triggering IPTV redirect");
                        showRedirectOnce();
                        return;
                    default:
                }
            }
        }
    }

    private void reloadActivityStyling(boolean recreateActivity) {
        if (mProperties != null) {
            reloadProperties();

            if (mExtraKeysView != null) {
                mExtraKeysView.setButtonTextAllCaps(mProperties.shouldExtraKeysTextBeAllCaps());
                mExtraKeysView.reload(mTermuxTerminalExtraKeys.getExtraKeysInfo(), mTerminalToolbarDefaultHeight);
            }

            // Update NightMode.APP_NIGHT_MODE
            TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());
        }

        setMargins();
        setTerminalToolbarHeight();

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onReloadActivityStyling();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadActivityStyling();

        // To change the activity and drawer theme, activity needs to be recreated.
        // It will destroy the activity, including all stored variables and views, and onCreate()
        // will be called again. Extra keys input text, terminal sessions and transcripts will be preserved.
        if (recreateActivity) {
            Logger.logDebug(LOG_TAG, "Recreating activity");
            TermuxActivity.this.recreate();
        }
    }



    public static void startTermuxActivity(@NonNull final Context context) {
        ActivityUtils.startActivity(context, newInstance(context));
    }

    public static Intent newInstance(@NonNull final Context context) {
        Intent intent = new Intent(context, TermuxActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

}
