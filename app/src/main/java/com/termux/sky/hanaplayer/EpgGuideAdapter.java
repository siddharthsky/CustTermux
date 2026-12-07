package com.termux.sky.hanaplayer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.plugin_parser.ChannelModel;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class EpgGuideAdapter extends RecyclerView.Adapter<EpgGuideAdapter.VH> {

    public static final float DP_PER_MINUTE = 3.5f;
    public static final int LEFT_COLUMN_DP = 128;
    public static final int ROW_HEIGHT_DP = 76;
    private static final long ONE_DAY_MS = 24L * 60 * 60 * 1000;

    private List<ChannelModel> list;
    private final HanaChannelAdapter.OnChannelClickListener clickListener;
    private final HanaChannelAdapter.OnChannelLongClickListener longClickListener;
    private OnProgramClickListener programClickListener;

    public interface OnProgramClickListener {
        void onProgramClick(ChannelModel channel, EpgManager.EpgProgramItem program, boolean isLive);
    }

    public void setProgramClickListener(OnProgramClickListener listener) {
        this.programClickListener = listener;
    }

    private boolean isFavoritesTab = false;
    private boolean showFavNumbers = false;
    private String favStartNumberStr = "001";

    private long timelineStartMs;
    private long timelineEndMs;
    private int currentScrollX = 0;
    private boolean isSyncingScroll = false;

    private final Set<SyncedHorizontalScrollView> attachedScrollers = new HashSet<>();
    private SyncedHorizontalScrollView headerScroller;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());

    public static final int PAST_MARGIN_DP = 120; 
    private boolean isPastScrollUnlocked = true;
    private int minLockedScrollX = 0;

    public static final int LEFT_COLUMN_NO_NUM_DP = 76; 

    public int getActiveLeftColumnDp() {
        return (isFavoritesTab && showFavNumbers) ? LEFT_COLUMN_DP : LEFT_COLUMN_NO_NUM_DP;
    }

    public EpgGuideAdapter(List<ChannelModel> list,
                           HanaChannelAdapter.OnChannelClickListener click,
                           HanaChannelAdapter.OnChannelLongClickListener longClick) {
        this.list = list;
        this.clickListener = click;
        this.longClickListener = longClick;
        refreshTimelineBounds();
    }

    public void refreshTimelineBounds() {
        long now = System.currentTimeMillis();
        long snappedNow = (now / (3600L * 1000)) * (3600L * 1000);
        this.timelineStartMs = snappedNow - (12L * 60 * 60 * 1000);  
        this.timelineEndMs = snappedNow + (12L * 60 * 60 * 1000);   
    }

    public long getTimelineStartMs() {
        return timelineStartMs;
    }

    public long getTimelineEndMs() {
        return timelineEndMs;
    }

    public int getNowOffsetPx(float density) {
        long diffMin = (System.currentTimeMillis() - timelineStartMs) / 60000L;
        return (int) Math.max(0, diffMin * DP_PER_MINUTE * density);
    }

    public void attachHeaderScroller(SyncedHorizontalScrollView scroller) {
        this.headerScroller = scroller;
        scroller.setScrollListener(this::onAnyScrollerMoved);
        scroller.setLockProvider(() -> isPastScrollUnlocked ? 0 : minLockedScrollX);
    }

    public void scrollToNow(float density) {
        int nowPx = getNowOffsetPx(density);
        minLockedScrollX = Math.max(0, nowPx - (int) (PAST_MARGIN_DP * density));
        currentScrollX = minLockedScrollX;
        if (headerScroller != null) headerScroller.scrollTo(minLockedScrollX, 0);
        for (SyncedHorizontalScrollView s : attachedScrollers) {
            s.scrollTo(minLockedScrollX, 0);
            updateStickyTextPadding(s);
        }
    }

    private boolean isTvDevice(Context context) {
        if (context == null) return false;
        android.app.UiModeManager uiModeManager = (android.app.UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        return uiModeManager != null && uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
    }

    public void resetToNow(float density) {
        Context ctx = (headerScroller != null) ? headerScroller.getContext() : null;
        if (ctx == null && !attachedScrollers.isEmpty()) {
            ctx = attachedScrollers.iterator().next().getContext();
        }
        this.isPastScrollUnlocked = !isTvDevice(ctx);
        updateNowLinePosition(density);
        scrollToNow(density);
    }

    public boolean isPastScrollUnlocked() {
        return isPastScrollUnlocked;
    }

    public void unlockPastScroll() {
        isPastScrollUnlocked = true;
    }

    public boolean focusFirstRowLiveCard(RecyclerView rv, float density) {
        scrollToNow(density);
        RecyclerView.ViewHolder vh = rv.findViewHolderForAdapterPosition(0);
        if (!(vh instanceof VH)) return false;

        VH holder = (VH) vh;
        int nowPx = getNowOffsetPx(density);
        View bestCard = findCardAtX(holder.timelineFrame, nowPx);
        if (bestCard != null) {
            return bestCard.requestFocus();
        }
        return false;
    }

    private void onAnyScrollerMoved(SyncedHorizontalScrollView source, int scrollX) {
        if (isSyncingScroll) return;
        isSyncingScroll = true;

        int clampedX = (!isPastScrollUnlocked && scrollX < minLockedScrollX) ? minLockedScrollX : scrollX;
        if (clampedX != scrollX) {
            source.scrollTo(clampedX, 0);
        }

        currentScrollX = clampedX;
        if (headerScroller != null && headerScroller != source) {
            headerScroller.scrollTo(clampedX, 0);
        }
        for (SyncedHorizontalScrollView s : attachedScrollers) {
            if (s != source) {
                s.scrollTo(clampedX, 0);
            }
            updateStickyTextPadding(s);
        }
        isSyncingScroll = false;
    }

    private void updateStickyTextPadding(SyncedHorizontalScrollView scroller) {
        if (scroller.getChildCount() == 0 || !(scroller.getChildAt(0) instanceof FrameLayout)) return;
        if (scroller.isInLayout()) {
            scroller.post(() -> updateStickyTextPadding(scroller));
            return;
        }

        int actualScrollX = scroller.getScrollX();
        FrameLayout timelineFrame = (FrameLayout) scroller.getChildAt(0);
        float density = scroller.getContext().getResources().getDisplayMetrics().density;
        int basePadH = (int) (10 * density);
        int padV = (int) (6 * density);
        int minVisibleWidth = (int) (48 * density);

        for (int i = 0; i < timelineFrame.getChildCount(); i++) {
            View child = timelineFrame.getChildAt(i);
            if (!(child instanceof LinearLayout)) continue; 
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
            int overflowLeft = Math.max(0, actualScrollX - lp.leftMargin);
            int maxShift = Math.max(0, lp.width - minVisibleWidth);
            int targetPadLeft = basePadH + Math.min(overflowLeft, maxShift);

            if (child.getPaddingLeft() != targetPadLeft) {
                child.setPadding(targetPadLeft, padV, basePadH, padV);
            }
        }
    }

    private static View findCardAtX(ViewGroup container, int targetX) {
        View fallback = null;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (!child.isFocusable()) continue;
            if (fallback == null) fallback = child;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
            int left = lp.leftMargin;
            int right = left + lp.width;
            if (targetX >= left && targetX <= right) {
                return child;
            }
        }
        return fallback;
    }



    @SuppressLint("NotifyDataSetChanged")
    public void updateList(List<ChannelModel> newList) {
        this.list = newList;
        notifyDataSetChanged();
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setFavNumberConfig(boolean isFavoritesTab, boolean showNumbers, String startNumberStr) {
        setFavNumberConfig(isFavoritesTab, showNumbers, startNumberStr, true);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setFavNumberConfig(boolean isFavoritesTab, boolean showNumbers, String startNumberStr, boolean notify) {
        this.isFavoritesTab = isFavoritesTab;
        this.showFavNumbers = showNumbers;
        this.favStartNumberStr = (startNumberStr == null || startNumberStr.trim().isEmpty()) ? "001" : startNumberStr.trim();
        if (notify) {
            notifyDataSetChanged();
        }
    }

    private String formatChannelNumber(ChannelModel channel, int position) {
        if (isFavoritesTab && showFavNumbers) {
            try {
                int padLen = favStartNumberStr.length();
                int startNum = Integer.parseInt(favStartNumberStr);
                return String.format(Locale.US, "%0" + padLen + "d", startNum + position);
            } catch (NumberFormatException e) {
                return String.format(Locale.US, "%03d", 1 + position);
            }
        }
        if (channel.id != null && channel.id.trim().matches("\\d+")) {
            return channel.id.trim();
        }
        return String.valueOf(position + 1);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context ctx = parent.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (int) (ROW_HEIGHT_DP * density)
        ));
        row.setBackgroundColor(Color.parseColor("#0E1628"));

        
        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.setOrientation(LinearLayout.HORIZONTAL);
        leftCol.setGravity(Gravity.CENTER);
        leftCol.setPadding((int) (10 * density), (int) (6 * density), (int) (8 * density), (int) (6 * density));
        leftCol.setLayoutParams(new LinearLayout.LayoutParams(
            (int) (getActiveLeftColumnDp() * density),
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        TextView chNum = new TextView(ctx);
        chNum.setTextColor(Color.WHITE);
        chNum.setTextSize(15);
        chNum.setTypeface(null, Typeface.BOLD);
        chNum.setGravity(Gravity.CENTER);
        chNum.setLayoutParams(new LinearLayout.LayoutParams(
            (int) (44 * density),
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        leftCol.addView(chNum);

        FrameLayout logoBox = new FrameLayout(ctx);
        LinearLayout.LayoutParams logoBoxLp = new LinearLayout.LayoutParams(
            (int) (58 * density),
            (int) (46 * density)
        );
        logoBoxLp.leftMargin = (int) (6 * density);
        logoBox.setLayoutParams(logoBoxLp);
        GradientDrawable logoBg = new GradientDrawable();
        logoBg.setColor(Color.parseColor("#1C2436"));
        logoBg.setCornerRadius(8f * density);
        logoBox.setBackground(logoBg);

        ImageView logo = new ImageView(ctx);
        logo.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        int logoPad = (int) (4 * density);
        logo.setPadding(logoPad, logoPad, logoPad, logoPad);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoBox.addView(logo);

        ImageView favStar = new ImageView(ctx);
        FrameLayout.LayoutParams starLp = new FrameLayout.LayoutParams(
            (int) (14 * density),
            (int) (14 * density)
        );
        starLp.gravity = Gravity.TOP | Gravity.END;
        starLp.topMargin = (int) (2 * density);
        starLp.rightMargin = (int) (2 * density);
        favStar.setLayoutParams(starLp);
        favStar.setImageResource(R.drawable.tx_star);
        favStar.setColorFilter(Color.parseColor("#FFD700"));
        favStar.setVisibility(View.GONE);
        logoBox.addView(favStar);

        leftCol.addView(logoBox);
        row.addView(leftCol);

        
        SyncedHorizontalScrollView scroller = new SyncedHorizontalScrollView(ctx);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setFocusable(false);
        scroller.setFocusableInTouchMode(false);
        scroller.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        scroller.setLayoutParams(new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.MATCH_PARENT,
            1f
        ));
        scroller.setScrollListener(this::onAnyScrollerMoved);
        scroller.setLockProvider(() -> isPastScrollUnlocked ? 0 : minLockedScrollX);

        FrameLayout timelineFrame = new FrameLayout(ctx);
        int totalWidthPx = (int) (((timelineEndMs - timelineStartMs) / 60000L) * DP_PER_MINUTE * density);
        timelineFrame.setLayoutParams(new FrameLayout.LayoutParams(
            totalWidthPx,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        scroller.addView(timelineFrame);
        row.addView(scroller);

        return new VH(row, leftCol, logoBox, chNum, logo, favStar, scroller, timelineFrame);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Context ctx = holder.itemView.getContext();
        if (!isTvDevice(ctx)) {
            isPastScrollUnlocked = true;
        }
        float density = ctx.getResources().getDisplayMetrics().density;
        ChannelModel channel = list.get(position);

        boolean showNum = isFavoritesTab && showFavNumbers;
        int targetLeftWidth = (int) (getActiveLeftColumnDp() * density);
        ViewGroup.LayoutParams leftLp = holder.leftCol.getLayoutParams();
        if (leftLp.width != targetLeftWidth) {
            leftLp.width = targetLeftWidth;
            holder.leftCol.setLayoutParams(leftLp);
        }

        LinearLayout.LayoutParams logoLp = (LinearLayout.LayoutParams) holder.logoBox.getLayoutParams();
        int targetLogoMargin = showNum ? (int) (6 * density) : 0;
        if (logoLp.leftMargin != targetLogoMargin) {
            logoLp.leftMargin = targetLogoMargin;
            holder.logoBox.setLayoutParams(logoLp);
        }

        if (showNum) {
            holder.chNum.setText(formatChannelNumber(channel, position));
            holder.chNum.setVisibility(View.VISIBLE);
        } else {
            holder.chNum.setVisibility(View.GONE);
        }

        holder.favStar.setVisibility(channel.isFavorite ? View.VISIBLE : View.GONE);

        if (TxUtils.isValidContextForGlide(ctx)) {
            try {
                Glide.with(ctx)
                    .load(channel.logo)
                    .format(com.bumptech.glide.load.DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                    .override(120, 120)
                    .placeholder(R.drawable.tx_broken_image)
                    .dontAnimate()
                    .into(holder.logo);
            } catch (Exception ignored) {}
        }

        holder.timelineFrame.removeAllViews();
        List<EpgManager.EpgProgramItem> programs = EpgManager.getProgramsForChannel(ctx, channel);

        boolean channelHasCatchup = channel.hasCatchup();
        long now = System.currentTimeMillis();
        int cardHeight = (int) ((ROW_HEIGHT_DP - 10) * density);
        int cardGap = (int) (3 * density);

        if (programs.isEmpty()) {
            addNoProgramBlocks(ctx, density, holder.timelineFrame, channel, timelineStartMs, timelineEndMs, now, cardHeight, cardGap);
        } else {
            long lastEndMs = timelineStartMs;

            for (EpgManager.EpgProgramItem prog : programs) {
                long clampedStart = Math.max(prog.startMs, timelineStartMs);
                long clampedEnd = Math.min(prog.endMs, timelineEndMs);
                if (clampedEnd <= clampedStart) continue;

                int leftPx = (int) (((clampedStart - timelineStartMs) / 60000L) * DP_PER_MINUTE * density);
                int widthPx = (int) (((clampedEnd - clampedStart) / 60000L) * DP_PER_MINUTE * density) - cardGap;
                if (widthPx < (int) (24 * density)) widthPx = (int) (24 * density);

                boolean isLive = (now >= prog.startMs && now < prog.endMs);
                boolean isPast = prog.endMs <= now;
                boolean showCatchupIcon = channelHasCatchup && (isPast || isLive);
                String timeLabel = timeFormat.format(new Date(prog.startMs));

                View card = buildProgramCard(ctx, density, channel, prog, prog.title, timeLabel, isLive, showCatchupIcon, widthPx, cardHeight);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(widthPx, cardHeight);
                lp.leftMargin = leftPx;
                lp.gravity = Gravity.CENTER_VERTICAL;
                holder.timelineFrame.addView(card, lp);

                if (clampedEnd > lastEndMs) {
                    lastEndMs = clampedEnd;
                }
            }

            if (lastEndMs < timelineEndMs) {
                addNoProgramBlocks(ctx, density, holder.timelineFrame, channel, lastEndMs, timelineEndMs, now, cardHeight, cardGap);
            }
        }

        View nowLine = new View(ctx);
        nowLine.setBackgroundColor(Color.parseColor("#FFD700"));
        nowLine.setFocusable(false);
        nowLine.setElevation(12f * density);
        nowLine.setTag("now_line");
        FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(
            (int) (2 * density),
            ViewGroup.LayoutParams.MATCH_PARENT
        );
        lineLp.leftMargin = getNowOffsetPx(density);
        holder.timelineFrame.addView(nowLine, lineLp);

        attachedScrollers.add(holder.scroller);
        holder.scroller.post(() -> {
            int targetX = (headerScroller != null) ? headerScroller.getScrollX() : currentScrollX;
            holder.scroller.scrollTo(targetX, 0);
            updateStickyTextPadding(holder.scroller);
        });
    }

    private void addNoProgramBlocks(Context ctx, float density, FrameLayout timelineFrame,
                                    ChannelModel channel, long fromMs, long toMs,
                                    long now, int cardHeight, int cardGap) {
        long blockMs = 2L * 60 * 60 * 1000;
        for (long t = fromMs; t < toMs; t += blockMs) {
            long blockEnd = Math.min(t + blockMs, toMs);
            int leftPx = (int) (((float) (t - timelineStartMs) / 60000L) * DP_PER_MINUTE * density);
            int widthPx = (int) (((float) (blockEnd - t) / 60000L) * DP_PER_MINUTE * density) - cardGap;
            if (widthPx < (int) (24 * density)) widthPx = (int) (24 * density);

            boolean isLive = (now >= t && now < blockEnd);
            View card = buildProgramCard(ctx, density, channel, null, "No program found", channel.name, isLive, false, widthPx, cardHeight);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(widthPx, cardHeight);
            lp.leftMargin = leftPx;
            lp.gravity = Gravity.CENTER_VERTICAL;
            timelineFrame.addView(card, lp);
        }
    }

    private View buildProgramCard(Context ctx, float density, ChannelModel channel,
                                  EpgManager.EpgProgramItem program,
                                  String title, String subtitle, boolean isLive,
                                  boolean showCatchupIcon, int widthPx, int heightPx) {
        FrameLayout card = new FrameLayout(ctx);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setClickable(true);
        card.setLongClickable(true);

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            card.setDefaultFocusHighlightEnabled(false);
        }

        int defaultBgColor = isLive ? Color.parseColor("#243047") : Color.parseColor("#182032");
        GradientDrawable normalBg = new GradientDrawable();
        normalBg.setColor(defaultBgColor);
        normalBg.setCornerRadius(8f * density);
        card.setBackground(normalBg);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        int padH = (int) (10 * density);
        int padV = (int) (6 * density);
        content.setPadding(padH, padV, padH, padV);
        card.addView(content, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        ImageView catchupIcon = null;
        if (showCatchupIcon) {
            catchupIcon = new ImageView(ctx);
            int iconSize = (int) (14 * density);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            iconLp.rightMargin = (int) (4 * density);
            catchupIcon.setLayoutParams(iconLp);
            catchupIcon.setImageResource(R.drawable.ic_catchup_epg);
            catchupIcon.setColorFilter(Color.parseColor("#9BA6BC"));
            titleRow.addView(catchupIcon);
        }

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tvTitle.setLayoutParams(titleLp);
        titleRow.addView(tvTitle);

        content.addView(titleRow);

        TextView tvTime = new TextView(ctx);
        tvTime.setText(subtitle != null ? subtitle : "");
        tvTime.setTextColor(Color.parseColor("#9BA6BC"));
        tvTime.setTextSize(12);
        tvTime.setMaxLines(1);
        tvTime.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(tvTime);

        View underline = null;
        if (showCatchupIcon) {
            underline = new View(ctx);
            underline.setBackgroundColor(Color.parseColor("#80FFFFFF"));
            FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (1.5f * density)
            );
            lineLp.gravity = Gravity.BOTTOM;
            lineLp.leftMargin = (int) (10 * density);
            lineLp.rightMargin = (int) (10 * density);
            lineLp.bottomMargin = (int) (3 * density);
            card.addView(underline, lineLp);
        }

        final ImageView finalCatchupIcon = catchupIcon;
        final View finalUnderline = underline;

        card.setOnClickListener(v -> {
            if (programClickListener != null) {
                programClickListener.onProgramClick(channel, program, isLive);
            } else {
                clickListener.onClick(channel);
            }
        });
        card.setOnLongClickListener(v -> {
            longClickListener.onLongClick(channel);
            return true;
        });

        card.setOnFocusChangeListener((v, hasFocus) -> {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(8f * density);
            if (hasFocus) {
                bg.setColor(Color.parseColor("#2E3B55"));
                bg.setStroke((int) (3 * density), Color.parseColor("#FFD700"));
                tvTitle.setTextColor(Color.parseColor("#FFD700"));
                tvTime.setTextColor(Color.WHITE);
                if (finalCatchupIcon != null) {
                    finalCatchupIcon.setColorFilter(Color.parseColor("#FFD700"));
                }
                if (finalUnderline != null) {
                    finalUnderline.setBackgroundColor(Color.parseColor("#FFD700"));
                }
                v.setElevation(8f * density);
                v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(150).start();
            } else {
                bg.setColor(defaultBgColor);
                tvTitle.setTextColor(Color.WHITE);
                tvTime.setTextColor(Color.parseColor("#9BA6BC"));
                if (finalCatchupIcon != null) {
                    finalCatchupIcon.setColorFilter(Color.parseColor("#9BA6BC"));
                }
                if (finalUnderline != null) {
                    finalUnderline.setBackgroundColor(Color.parseColor("#80FFFFFF"));
                }
                v.setElevation(0f);
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start();
            }
            v.setBackground(bg);
        });

        return card;
    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        super.onViewRecycled(holder);
        attachedScrollers.remove(holder.scroller);
        Context context = holder.itemView.getContext();
        if (TxUtils.isValidContextForGlide(context)) {
            try {
                Glide.with(context).clear(holder.logo);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    public void updateNowLinePosition(float density) {
        int nowPx = getNowOffsetPx(density);
        minLockedScrollX = Math.max(0, nowPx - (int) (PAST_MARGIN_DP * density));

        for (SyncedHorizontalScrollView scroller : attachedScrollers) {
            if (scroller.getChildCount() > 0 && scroller.getChildAt(0) instanceof FrameLayout) {
                FrameLayout timelineFrame = (FrameLayout) scroller.getChildAt(0);
                View nowLine = timelineFrame.findViewWithTag("now_line");
                if (nowLine != null && nowLine.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) nowLine.getLayoutParams();
                    lp.leftMargin = nowPx;
                    nowLine.setLayoutParams(lp);
                }
            }
        }
    }

    static class VH extends RecyclerView.ViewHolder {
        LinearLayout leftCol;
        FrameLayout logoBox;
        TextView chNum;
        ImageView logo;
        ImageView favStar;
        SyncedHorizontalScrollView scroller;
        FrameLayout timelineFrame;

        VH(View v, LinearLayout leftCol, FrameLayout logoBox, TextView chNum, ImageView logo,
           ImageView favStar, SyncedHorizontalScrollView scroller, FrameLayout timelineFrame) {
            super(v);
            this.leftCol = leftCol;
            this.logoBox = logoBox;
            this.chNum = chNum;
            this.logo = logo;
            this.favStar = favStar;
            this.scroller = scroller;
            this.timelineFrame = timelineFrame;
        }
    }

    public static class SyncedHorizontalScrollView extends HorizontalScrollView {
        public interface OnScrollListener {
            void onScroll(SyncedHorizontalScrollView view, int scrollX);
        }

        public interface MinScrollProvider {
            int getMinScrollX();
        }

        private OnScrollListener listener;
        private MinScrollProvider lockProvider;

        public SyncedHorizontalScrollView(Context context) {
            super(context);
            setFocusable(false);
            setFocusableInTouchMode(false);
        }

        public void setScrollListener(OnScrollListener listener) {
            this.listener = listener;
        }

        public void setLockProvider(MinScrollProvider lockProvider) {
            this.lockProvider = lockProvider;
        }

        @Override
        public void scrollTo(int x, int y) {
            int minX = (lockProvider != null) ? lockProvider.getMinScrollX() : 0;
            super.scrollTo(Math.max(x, minX), y);
        }

        @Override
        protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            if (listener != null) {
                listener.onScroll(this, l);
            }
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
            int viewLeft = getScrollX();
            int viewRight = viewLeft + getWidth();

            
            if (child.getLeft() < viewLeft && child.getRight() > viewLeft && child.getRight() <= viewRight) {
                return false;
            }
            return super.requestChildRectangleOnScreen(child, rectangle, immediate);
        }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
            if (getChildCount() > 0 && getChildAt(0) instanceof ViewGroup) {
                ViewGroup container = (ViewGroup) getChildAt(0);
                int minX = (lockProvider != null) ? lockProvider.getMinScrollX() : 0;

                if (!hasFocus() && (direction == View.FOCUS_DOWN || direction == View.FOCUS_UP)) {
                    float density = getContext().getResources().getDisplayMetrics().density;
                    int anchorX = getScrollX() + (int) (PAST_MARGIN_DP * density);
                    View targetCard = findCardAtX(container, anchorX);
                    if (targetCard != null) {
                        views.add(targetCard);
                        return;
                    }
                }

                if (direction == View.FOCUS_LEFT && minX > 0) {
                    for (int i = 0; i < container.getChildCount(); i++) {
                        View child = container.getChildAt(i);
                        if (child.isFocusable() && child.getRight() > minX) {
                            views.add(child);
                        }
                    }
                    return;
                }
            }
            super.addFocusables(views, direction, focusableMode);
        }
    }
}
