package com.termux.sky.plugin_parser;

import android.annotation.SuppressLint;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextClock;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.hanaplayer.EpgManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ChannelBannerManager {

    private final Context context;
    private final LinearLayout bannerBar;
    private final ImageView logoView;
    private final TextView numberPill;
    private final TextView nameView;
    private final Handler hideHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable;
    private final float density;
    private final LinearLayout epgContainer;
    private final TextView epgTitleView;
    private final ProgressBar epgProgressBar;
    private final SimpleDateFormat epgTimeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());

    private static final long AUTO_HIDE_MS = 3500;

    public ChannelBannerManager(FrameLayout root) {
        this.context = root.getContext();
        this.density = context.getResources().getDisplayMetrics().density;

        UiModeManager uiModeManager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        boolean isTv = uiModeManager != null
            && uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;


        int padH = dp(isTv ? 20 : 12);
        int padTop = dp(isTv ? 14 : 8);
        int padBottom = dp(isTv ? 12 : 8);
        int logoSize = dp(isTv ? 64 : 46);


        bannerBar = new LinearLayout(context);
        bannerBar.setOrientation(LinearLayout.HORIZONTAL);
        bannerBar.setGravity(Gravity.CENTER_VERTICAL);
        bannerBar.setPadding(padH, padTop, padH, padBottom);
        bannerBar.setVisibility(View.GONE);

        GradientDrawable gradientBg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{
                Color.parseColor("#F50A0E17"),
                Color.parseColor("#CC0A0E17"),
                Color.TRANSPARENT
            }
        );
        bannerBar.setBackground(gradientBg);


        FrameLayout logoBox = new FrameLayout(context);
        GradientDrawable logoBg = new GradientDrawable();
        logoBg.setShape(GradientDrawable.RECTANGLE);
        logoBg.setCornerRadius(dp(12));
        logoBg.setColor(Color.parseColor("#1E2738"));
        logoBg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        logoBox.setBackground(logoBg);
        logoBox.setPadding(dp(6), dp(6), dp(6), dp(6));

        logoView = new ImageView(context);
        logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoBox.addView(logoView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(logoSize, logoSize);
        logoParams.rightMargin = dp(isTv ? 14 : 10);
        bannerBar.addView(logoBox, logoParams);


        LinearLayout centerCol = new LinearLayout(context);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams centerParams = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        centerParams.rightMargin = dp(12);


        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        numberPill = new TextView(context);
        numberPill.setTextColor(Color.parseColor("#FFD700"));
        numberPill.setTextSize(isTv ? 20 : 15);
        numberPill.setTypeface(null, Typeface.BOLD);
        numberPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(8));
        pillBg.setColor(Color.parseColor("#26FFD700"));
        pillBg.setStroke(dp(1), Color.parseColor("#66FFD700"));
        numberPill.setBackground(pillBg);
        numberPill.setVisibility(View.GONE);

        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillParams.rightMargin = dp(12);
        titleRow.addView(numberPill, pillParams);

        nameView = new TextView(context);
        nameView.setTextColor(Color.WHITE);
        nameView.setTextSize(isTv ? 26 : 19);
        nameView.setTypeface(null, Typeface.BOLD);
        nameView.setMaxLines(1);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        nameView.setShadowLayer(4f, 0f, 2f, Color.BLACK);
        titleRow.addView(nameView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        centerCol.addView(titleRow);


        epgContainer = new LinearLayout(context);
        epgContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams epgContParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        epgContParams.topMargin = dp(2);
        epgContainer.setVisibility(View.GONE);

        epgTitleView = new TextView(context);
        epgTitleView.setTextColor(Color.parseColor("#D9FFFFFF"));
        epgTitleView.setTextSize(isTv ? 15 : 12);
        epgTitleView.setMaxLines(1);
        epgTitleView.setEllipsize(TextUtils.TruncateAt.END);
        epgContainer.addView(epgTitleView);

        epgProgressBar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        epgProgressBar.setMax(100);
        epgProgressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#FFD700")));
        epgProgressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#40FFFFFF")));
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(dp(isTv ? 260 : 180), dp(4));
        pbParams.topMargin = dp(3);
        epgContainer.addView(epgProgressBar, pbParams);

        centerCol.addView(epgContainer, epgContParams);
        bannerBar.addView(centerCol, centerParams);


        LinearLayout timeCol = new LinearLayout(context);
        timeCol.setOrientation(LinearLayout.VERTICAL);
        timeCol.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        TextClock clockView = new TextClock(context);
        clockView.setFormat12Hour("hh:mm a");
        clockView.setFormat24Hour("HH:mm");
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(isTv ? 22 : 16);
        clockView.setTypeface(null, Typeface.BOLD);
        timeCol.addView(clockView);

        TextClock dateView = new TextClock(context);
        dateView.setFormat12Hour("EEE, dd MMM");
        dateView.setFormat24Hour("EEE, dd MMM");
        dateView.setTextColor(Color.parseColor("#B3FFFFFF"));
        dateView.setTextSize(isTv ? 13 : 11);
        timeCol.addView(dateView);

        bannerBar.addView(timeCol);


        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.gravity = Gravity.TOP;
        root.addView(bannerBar, barParams);

        hideRunnable = this::hide;
    }

    public void show(String channelName, String logoUrl) {
        show(channelName, logoUrl, null);
    }

    public void show(String channelName, String logoUrl, String channelNumber) {
        hideHandler.removeCallbacks(hideRunnable);
        bannerBar.animate().cancel();

        nameView.setText(channelName != null ? channelName : "Unknown Channel");

        if (channelNumber != null && !channelNumber.trim().isEmpty()) {
            numberPill.setText(channelNumber.trim());
            numberPill.setVisibility(View.VISIBLE);
        } else {
            numberPill.setVisibility(View.GONE);
        }

        updateEpgInfo(channelName);

        if (logoUrl != null && !logoUrl.trim().isEmpty() && TxUtils.isValidContextForGlide(context)) {
            try {
                Glide.with(context)
                    .load(logoUrl)
                    .placeholder(R.drawable.tx_broken_image)
                    .error(R.drawable.tx_broken_image)
                    .into(logoView);
            } catch (Exception e) {
                logoView.setImageResource(R.drawable.tx_broken_image);
            }
        } else {
            logoView.setImageResource(R.drawable.tx_broken_image);
        }

        if (bannerBar.getVisibility() != View.VISIBLE) {
            bannerBar.setVisibility(View.VISIBLE);
            bannerBar.setAlpha(0f);
            bannerBar.setTranslationY(-dp(16));
            bannerBar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220)
                .start();
        } else {
            bannerBar.setAlpha(1f);
            bannerBar.setTranslationY(0f);
        }

        hideHandler.postDelayed(hideRunnable, AUTO_HIDE_MS);
    }

    @SuppressLint("SetTextI18n")
    private void updateEpgInfo(String channelName) {
        ChannelModel currentChannel = null;
        if (PlaylistManager.currentList != null
            && PlaylistManager.currentIndex >= 0
            && PlaylistManager.currentIndex < PlaylistManager.currentList.size()) {
            ChannelModel current = PlaylistManager.currentList.get(PlaylistManager.currentIndex);
            if (current != null && (channelName == null || channelName.equals(current.name))) {
                currentChannel = current;
            }
        }

        EpgManager.EpgProgramItem live = (currentChannel != null)
            ? EpgManager.getCurrentProgram(context, currentChannel)
            : EpgManager.getCurrentProgram(context, null, channelName);
        if (live != null) {
            String startStr = epgTimeFormat.format(new Date(live.startMs));
            String endStr = epgTimeFormat.format(new Date(live.endMs));
            epgTitleView.setText(live.title + "  •  " + startStr + " - " + endStr);

            long total = live.endMs - live.startMs;
            long elapsed = System.currentTimeMillis() - live.startMs;
            int pct = (total > 0) ? (int) Math.max(0, Math.min(100, (elapsed * 100L) / total)) : 0;
            epgProgressBar.setProgress(pct);
            epgContainer.setVisibility(View.VISIBLE);
        } else {
            epgContainer.setVisibility(View.GONE);
        }
    }

    public void hide() {
        hideHandler.removeCallbacks(hideRunnable);
        if (bannerBar.getVisibility() == View.VISIBLE) {
            bannerBar.animate()
                .alpha(0f)
                .translationY(-dp(12))
                .setDuration(200)
                .withEndAction(() -> bannerBar.setVisibility(View.GONE))
                .start();
        }
    }

    private int dp(int value) {
        return (int) (value * density);
    }
}
