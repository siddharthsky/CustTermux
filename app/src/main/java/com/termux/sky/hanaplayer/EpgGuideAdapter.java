package com.termux.sky.hanaplayer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.termux.R;
import com.termux.sky.TxUtils;
import com.termux.sky.plugin_parser.ChannelModel;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class EpgGuideAdapter extends RecyclerView.Adapter<EpgGuideAdapter.VH> {

    public static final float DP_PER_MINUTE = 3.5f;
    public static final int LEFT_COLUMN_DP = 128;
    public static final int LEFT_COLUMN_NO_NUM_DP = 76;
    public static final int ROW_HEIGHT_DP = 76;
    public static final int PAST_MARGIN_DP = 120;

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
    private int focusedTimelineX = -1;
    private boolean isSyncingScroll = false;

    private boolean isPastScrollUnlocked = true;
    private int minLockedScrollX = 0;
    private Boolean cachedIsTv = null;

    private long nonCatchupStartMs;


    private final Set<EpgRowView> attachedRows = new HashSet<>();
    private final Map<String, List<ProgramBlock>> blockCache = new HashMap<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());

    private SyncedHorizontalScrollView headerScroller;
    private RecyclerView attachedRecyclerView;
    private RowDrawResources drawResources;

    // Shared horizontal fling state for touch devices
    private OverScroller sharedFlingScroller;
    private View flingHostView;
    private final Runnable flingRunnable = new Runnable() {
        @Override
        public void run() {
            if (sharedFlingScroller == null || sharedFlingScroller.isFinished()) {
                return;
            }
            if (sharedFlingScroller.computeScrollOffset()) {
                int nextX = sharedFlingScroller.getCurrX();
                syncAllTo(nextX, null, false);
                if (!sharedFlingScroller.isFinished() && flingHostView != null) {
                    flingHostView.postOnAnimation(this);
                }
            }
        }
    };

    // Single continuous vertical "Now" line drawn over all rows
    private final RecyclerView.ItemDecoration nowLineDecoration = new RecyclerView.ItemDecoration() {
        private final Paint paint = new Paint();

        {
            paint.setColor(Color.parseColor("#FFD700"));
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            if (list == null || list.isEmpty()) return;
            float density = parent.getResources().getDisplayMetrics().density;
            int leftColPx = (int) (getActiveLeftColumnDp() * density);
            int nowPx = getNowOffsetPx(density);
            float lineX = leftColPx + nowPx - currentScrollX;
            float lineWidth = 2f * density;

            if (lineX + lineWidth < leftColPx || lineX > parent.getWidth()) {
                return;
            }

            c.save();
            c.clipRect(leftColPx, 0, parent.getWidth(), parent.getHeight());
            c.drawRect(lineX, 0, lineX + lineWidth, parent.getHeight(), paint);
            c.restore();
        }
    };

    public EpgGuideAdapter(List<ChannelModel> list,
                           HanaChannelAdapter.OnChannelClickListener click,
                           HanaChannelAdapter.OnChannelLongClickListener longClick) {
        this.list = list;
        this.clickListener = click;
        this.longClickListener = longClick;
        refreshTimelineBounds();

        // Automatically drop cached EPG blocks whenever notifyDataSetChanged() is called
        registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                blockCache.clear();
            }
        });
    }

    public int getActiveLeftColumnDp() {
        return (isFavoritesTab && showFavNumbers) ? LEFT_COLUMN_DP : LEFT_COLUMN_NO_NUM_DP;
    }

    public void refreshTimelineBounds() {
        long now = System.currentTimeMillis();
        long snappedNow = (now / (3600L * 1000)) * (3600L * 1000);
        this.timelineStartMs = snappedNow - (7L * 24 * 60 * 60 * 1000); // 7 days past (catchup)
        this.nonCatchupStartMs = snappedNow - (6L * 60 * 60 * 1000);    // 6 hours past (non-catchup)
        this.timelineEndMs = snappedNow + (12L * 60 * 60 * 1000);
        blockCache.clear();
    }


    public long getTimelineStartMs() {
        return timelineStartMs;
    }

    public long getTimelineEndMs() {
        return timelineEndMs;
    }

    public int getCurrentScrollX() {
        return currentScrollX;
    }

    public int timeToPx(long timeMs, float density) {
        double diffMin = (timeMs - timelineStartMs) / 60000.0;
        return (int) Math.round(Math.max(0.0, diffMin * DP_PER_MINUTE * density));
    }

    public int getTimelineWidthPx(float density) {
        return timeToPx(timelineEndMs, density);
    }

    public int getNowOffsetPx(float density) {
        return timeToPx(System.currentTimeMillis(), density);
    }

    public void attachHeaderScroller(SyncedHorizontalScrollView scroller) {
        this.headerScroller = scroller;
        scroller.setScrollListener((view, scrollX) -> {
            if (isSyncingScroll) return;
            stopHorizontalFling();
            int minX = isPastScrollUnlocked ? 0 : minLockedScrollX;
            int clampedX = Math.max(scrollX, minX);
            if (clampedX != scrollX) {
                view.syncScrollTo(clampedX);
            }
            syncAllTo(clampedX, view, false);
        });
        scroller.setTouchStartListener(view -> {
            stopHorizontalFling();
            view.setSuppressComputeScroll(false);
        });
        scroller.setLockProvider(() -> isPastScrollUnlocked ? 0 : minLockedScrollX);
        scroller.syncScrollTo(currentScrollX);
    }

    public void scrollToNow(float density) {
        int nowPx = getNowOffsetPx(density);
        minLockedScrollX = Math.max(0, nowPx - (int) (PAST_MARGIN_DP * density));
        focusedTimelineX = nowPx;
        syncAllTo(minLockedScrollX, null, true);
    }

    private boolean isTvDevice(Context context) {
        if (cachedIsTv != null) return cachedIsTv;
        if (context == null) return false;
        android.app.UiModeManager uiModeManager =
            (android.app.UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        cachedIsTv = uiModeManager != null
            && uiModeManager.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        return cachedIsTv;
    }

    public void resetToNow(float density) {
        Context ctx = (headerScroller != null) ? headerScroller.getContext() : null;
        if (ctx == null && attachedRecyclerView != null) {
            ctx = attachedRecyclerView.getContext();
        }
        this.isPastScrollUnlocked = !isTvDevice(ctx);
        updateNowLinePosition(density);
        scrollToNow(density);
    }

    public boolean isPastScrollUnlocked() {
        return isPastScrollUnlocked;
    }

    public boolean isAtPastLockBoundary() {
        return currentScrollX <= minLockedScrollX + 8;
    }

    public void unlockPastScroll() {
        isPastScrollUnlocked = true;
    }

    public boolean focusFirstRowLiveCard(RecyclerView rv, float density) {
        scrollToNow(density);
        RecyclerView.ViewHolder vh = rv.findViewHolderForAdapterPosition(0);
        if (!(vh instanceof VH) && rv.getLayoutManager() instanceof LinearLayoutManager) {
            int firstVisible = ((LinearLayoutManager) rv.getLayoutManager()).findFirstVisibleItemPosition();
            if (firstVisible != RecyclerView.NO_POSITION) {
                vh = rv.findViewHolderForAdapterPosition(firstVisible);
            }
        }
        if (!(vh instanceof VH)) return false;

        VH holder = (VH) vh;
        int nowPx = getNowOffsetPx(density);
        focusedTimelineX = nowPx;
        return holder.timelineView.focusBlockAtX(nowPx);
    }

    public void updateNowLinePosition(float density) {
        int nowPx = getNowOffsetPx(density);
        minLockedScrollX = Math.max(0, nowPx - (int) (PAST_MARGIN_DP * density));
        for (EpgRowView row : attachedRows) {
            row.invalidate();
        }
        if (attachedRecyclerView != null) {
            attachedRecyclerView.invalidate();
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    public void updateList(List<ChannelModel> newList) {
        this.list = newList;
        blockCache.clear();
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
        this.favStartNumberStr = (startNumberStr == null || startNumberStr.trim().isEmpty())
            ? "001" : startNumberStr.trim();
        if (notify) {
            notifyDataSetChanged();
        }
    }

    private void stopHorizontalFling() {
        if (sharedFlingScroller != null && !sharedFlingScroller.isFinished()) {
            sharedFlingScroller.abortAnimation();
        }
        if (flingHostView != null) {
            flingHostView.removeCallbacks(flingRunnable);
        }
    }

    private void startHorizontalFling(EpgRowView source, int velocityX) {
        Context ctx = source.getContext();
        if (sharedFlingScroller == null) {
            sharedFlingScroller = new OverScroller(ctx);
        }
        stopHorizontalFling();

        int minX = isPastScrollUnlocked ? 0 : minLockedScrollX;
        int maxX = getMaxScrollX(source);
        flingHostView = source;
        sharedFlingScroller.fling(currentScrollX, 0, -velocityX, 0, minX, maxX, 0, 0);
        source.postOnAnimation(flingRunnable);
    }

    private int getMaxScrollX(EpgRowView view) {
        float density = view.getResources().getDisplayMetrics().density;
        int viewportW = view.getWidth();
        if (viewportW <= 0) {
            viewportW = view.getResources().getDisplayMetrics().widthPixels
                - (int) (getActiveLeftColumnDp() * density);
        }
        return Math.max(0, getTimelineWidthPx(density) - Math.max(1, viewportW));
    }

    private void syncAllTo(int targetX, SyncedHorizontalScrollView excludeHeader, boolean stopFling) {
        if (stopFling) {
            stopHorizontalFling();
        }
        int minX = isPastScrollUnlocked ? 0 : minLockedScrollX;
        int clampedX = Math.max(targetX, minX);
        if (!attachedRows.isEmpty()) {
            EpgRowView sample = attachedRows.iterator().next();
            int maxX = getMaxScrollX(sample);
            if (clampedX > maxX) clampedX = maxX;
        }
        currentScrollX = clampedX;

        boolean prevSync = isSyncingScroll;
        isSyncingScroll = true;
        try {
            if (headerScroller != null && headerScroller != excludeHeader) {
                headerScroller.syncScrollTo(clampedX);
            }
            for (EpgRowView row : attachedRows) {
                row.invalidate();
            }
            if (attachedRecyclerView != null) {
                attachedRecyclerView.invalidate();
            }
        } finally {
            isSyncingScroll = prevSync;
        }
    }

    private int getFocusAnchorX(EpgRowView rowView) {
        float density = rowView.getResources().getDisplayMetrics().density;
        int viewLeft = currentScrollX;
        int viewWidth = rowView.getWidth() > 0
            ? rowView.getWidth()
            : rowView.getResources().getDisplayMetrics().widthPixels;
        int viewRight = viewLeft + viewWidth;
        int pad = (int) (8 * density);

        if (focusedTimelineX >= viewLeft && focusedTimelineX <= viewRight) {
            return focusedTimelineX;
        }
        return Math.min(viewRight - pad, viewLeft + (int) (PAST_MARGIN_DP * density));
    }

    private void onBlockActivated(ChannelModel channel, ProgramBlock block) {
        if (channel == null) return;
        if (programClickListener != null) {
            long now = System.currentTimeMillis();
            boolean isLive = block != null && (now >= block.startMs && now < block.endMs);
            programClickListener.onProgramClick(channel, block != null ? block.program : null, isLive);
        } else {
            clickListener.onClick(channel);
        }
    }

    private void onChannelLongPressed(ChannelModel channel) {
        if (channel != null && longClickListener != null) {
            longClickListener.onLongClick(channel);
        }
    }

    private RowDrawResources getDrawResources(Context ctx) {
        if (drawResources == null) {
            drawResources = new RowDrawResources(ctx);
        }
        return drawResources;
    }

    private String channelCacheKey(ChannelModel ch) {
        return (ch.originPort != null ? ch.originPort : "") + "|"
            + (ch.id != null ? ch.id : "") + "|"
            + (ch.url != null ? ch.url : "");
    }

    private List<ProgramBlock> getOrBuildBlocks(Context ctx, ChannelModel channel, float density) {
        String key = channelCacheKey(channel);
        List<ProgramBlock> cached = blockCache.get(key);
        if (cached != null) {
            return cached;
        }

        long rowStartMs = channel.hasCatchup() ? timelineStartMs : nonCatchupStartMs;

        List<ProgramBlock> blocks = new ArrayList<>();
        List<EpgManager.EpgProgramItem> rawPrograms = EpgManager.getProgramsForChannel(
            ctx, channel, rowStartMs, timelineEndMs
        );
        List<EpgManager.EpgProgramItem> programs = new ArrayList<>();
        if (rawPrograms != null && !rawPrograms.isEmpty()) {
            programs.addAll(rawPrograms);
            Collections.sort(programs, (a, b) -> Long.compare(a.startMs, b.startMs));
        }

        int cardGap = (int) (3 * density);
        int minCardWidth = (int) (20 * density);

        if (programs.isEmpty()) {
            appendNoProgramBlocks(blocks, rowStartMs, timelineEndMs, density, cardGap, minCardWidth);
        } else {
            long lastEndMs = rowStartMs;

            for (EpgManager.EpgProgramItem prog : programs) {
                long clampedStart = Math.max(prog.startMs, rowStartMs);
                long clampedEnd = Math.min(prog.endMs, timelineEndMs);
                if (clampedEnd <= clampedStart) continue;

                if (clampedStart < lastEndMs) {
                    clampedStart = lastEndMs;
                }
                if (clampedEnd <= clampedStart) continue;

                if (clampedStart - lastEndMs >= 2L * 60_000L) {
                    appendNoProgramBlocks(blocks, lastEndMs, clampedStart, density, cardGap, minCardWidth);
                } else if (clampedStart > lastEndMs) {
                    clampedStart = lastEndMs;
                }

                int leftPx = timeToPx(clampedStart, density);
                int rightPx = timeToPx(clampedEnd, density);
                int widthPx = Math.max(minCardWidth, (rightPx - leftPx) - cardGap);

                String title = (prog.title != null && !prog.title.isEmpty()) ? prog.title : "No program found";
                String timeLabel = timeFormat.format(new Date(prog.startMs));
                blocks.add(new ProgramBlock(prog, title, timeLabel, prog.startMs, prog.endMs, leftPx, widthPx));

                lastEndMs = clampedEnd;
            }

            if (timelineEndMs - lastEndMs >= 2L * 60_000L) {
                appendNoProgramBlocks(blocks, lastEndMs, timelineEndMs, density, cardGap, minCardWidth);
            }
        }

        blockCache.put(key, blocks);
        return blocks;
    }

    private void appendNoProgramBlocks(List<ProgramBlock> out, long fromMs, long toMs,
                                       float density, int cardGap, int minCardWidth) {
        long blockMs = 2L * 60 * 60 * 1000;
        long t = fromMs;
        while (t < toMs) {
            long offsetFromStart = Math.max(0L, t - timelineStartMs);
            long nextAligned = timelineStartMs + ((offsetFromStart / blockMs) + 1) * blockMs;
            long blockEnd = Math.min(nextAligned, toMs);
            if (toMs - blockEnd > 0 && toMs - blockEnd < 5L * 60 * 1000) {
                blockEnd = toMs;
            }

            int leftPx = timeToPx(t, density);
            int rightPx = timeToPx(blockEnd, density);
            int widthPx = Math.max(minCardWidth, (rightPx - leftPx) - cardGap);

            String timeLabel = timeFormat.format(new Date(t));
            out.add(new ProgramBlock(null, "No program found", timeLabel, t, blockEnd, leftPx, widthPx));
            t = blockEnd;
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

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        attachedRecyclerView = recyclerView;
        recyclerView.removeItemDecoration(nowLineDecoration);
        recyclerView.addItemDecoration(nowLineDecoration);
        if (recyclerView.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) recyclerView.getItemAnimator()).setSupportsChangeAnimations(false);
        }
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        stopHorizontalFling();
        recyclerView.removeItemDecoration(nowLineDecoration);
        if (attachedRecyclerView == recyclerView) {
            attachedRecyclerView = null;
        }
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
        leftCol.setFocusable(false);
        leftCol.setFocusableInTouchMode(false);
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

        EpgRowView timelineView = new EpgRowView(ctx, this, getDrawResources(ctx));
        timelineView.setLayoutParams(new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.MATCH_PARENT,
            1f
        ));
        row.addView(timelineView);

        return new VH(row, leftCol, logoBox, chNum, logo, favStar, timelineView);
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

        holder.leftCol.setOnClickListener(v -> clickListener.onClick(channel));
        holder.leftCol.setOnLongClickListener(v -> {
            onChannelLongPressed(channel);
            return true;
        });

        if (TxUtils.isValidContextForGlide(ctx)) {
            try {
                Glide.with(ctx)
                    .load(channel.logo)
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .override(120, 120)
                    .placeholder(R.drawable.tx_broken_image)
                    .dontAnimate()
                    .into(holder.logo);
            } catch (Exception ignored) {}
        }

        List<ProgramBlock> blocks = getOrBuildBlocks(ctx, channel, density);
        holder.timelineView.bind(channel, blocks);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull VH holder) {
        super.onViewAttachedToWindow(holder);
        attachedRows.add(holder.timelineView);
        holder.timelineView.invalidate();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull VH holder) {
        super.onViewDetachedFromWindow(holder);
        attachedRows.remove(holder.timelineView);
    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        super.onViewRecycled(holder);
        attachedRows.remove(holder.timelineView);
        holder.timelineView.unbind();
        Context context = holder.itemView.getContext();
        if (TxUtils.isValidContextForGlide(context)) {
            try {
                Glide.with(context).clear(holder.logo);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public int getItemCount() {
        return list != null ? list.size() : 0;
    }

    // -------------------------------------------------------------------------
    // Pre-computed Program Block & Shared Drawing Resources
    // -------------------------------------------------------------------------

    static final class ProgramBlock {
        final EpgManager.EpgProgramItem program;
        final String title;
        final String timeLabel;
        final long startMs;
        final long endMs;
        final int leftPx;
        final int widthPx;
        final int rightPx;

        ProgramBlock(EpgManager.EpgProgramItem program, String title, String timeLabel,
                     long startMs, long endMs, int leftPx, int widthPx) {
            this.program = program;
            this.title = title;
            this.timeLabel = timeLabel;
            this.startMs = startMs;
            this.endMs = endMs;
            this.leftPx = leftPx;
            this.widthPx = widthPx;
            this.rightPx = leftPx + widthPx;
        }
    }

    static final class RowDrawResources {
        final float density;
        final float cornerRadius;
        final float cardHeight;
        final float padH;
        final float minVisibleWidth;
        final float strokeWidth;
        final float underlineHeight;
        final float underlineInsetH;
        final float underlineInsetBottom;
        final float lineGap;
        final int iconSize;
        final int iconMarginRight;
        final int edgePad;

        final Paint normalBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint liveBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint focusedBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint focusedStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint underlineNormalPaint = new Paint();
        final Paint underlineFocusedPaint = new Paint();

        final TextPaint titleNormalPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint titleFocusedPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint timeNormalPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint timeFocusedPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

        final Paint.FontMetrics titleFm;
        final Paint.FontMetrics timeFm;
        final float titleHeight;
        final float timeHeight;

        final Drawable catchupIconNormal;
        final Drawable catchupIconFocused;
        final RectF scratchRect = new RectF();

        RowDrawResources(Context ctx) {
            density = ctx.getResources().getDisplayMetrics().density;
            cornerRadius = 8f * density;
            cardHeight = (ROW_HEIGHT_DP - 10) * density;
            padH = 10f * density;
            minVisibleWidth = 48f * density;
            strokeWidth = 3f * density;
            underlineHeight = 1.5f * density;
            underlineInsetH = 10f * density;
            underlineInsetBottom = 3f * density;
            lineGap = 2f * density;
            iconSize = (int) (14 * density);
            iconMarginRight = (int) (4 * density);
            edgePad = (int) (24 * density);

            normalBgPaint.setStyle(Paint.Style.FILL);
            normalBgPaint.setColor(Color.parseColor("#182032"));

            liveBgPaint.setStyle(Paint.Style.FILL);
            liveBgPaint.setColor(Color.parseColor("#243047"));

            focusedBgPaint.setStyle(Paint.Style.FILL);
            focusedBgPaint.setColor(Color.parseColor("#2E3B55"));

            focusedStrokePaint.setStyle(Paint.Style.STROKE);
            focusedStrokePaint.setStrokeWidth(strokeWidth);
            focusedStrokePaint.setColor(Color.parseColor("#FFD700"));

            underlineNormalPaint.setStyle(Paint.Style.FILL);
            underlineNormalPaint.setColor(Color.parseColor("#80FFFFFF"));

            underlineFocusedPaint.setStyle(Paint.Style.FILL);
            underlineFocusedPaint.setColor(Color.parseColor("#FFD700"));

            float titlePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 14f, ctx.getResources().getDisplayMetrics());
            float timePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 12f, ctx.getResources().getDisplayMetrics());

            titleNormalPaint.setColor(Color.WHITE);
            titleNormalPaint.setTextSize(titlePx);
            titleNormalPaint.setTypeface(Typeface.DEFAULT_BOLD);

            titleFocusedPaint.setColor(Color.parseColor("#FFD700"));
            titleFocusedPaint.setTextSize(titlePx);
            titleFocusedPaint.setTypeface(Typeface.DEFAULT_BOLD);

            timeNormalPaint.setColor(Color.parseColor("#9BA6BC"));
            timeNormalPaint.setTextSize(timePx);

            timeFocusedPaint.setColor(Color.WHITE);
            timeFocusedPaint.setTextSize(timePx);

            titleFm = titleNormalPaint.getFontMetrics();
            timeFm = timeNormalPaint.getFontMetrics();
            titleHeight = titleFm.descent - titleFm.ascent;
            timeHeight = timeFm.descent - timeFm.ascent;

            Drawable dNormal = ContextCompat.getDrawable(ctx, R.drawable.ic_catchup_epg);
            if (dNormal != null) {
                dNormal = dNormal.mutate();
                dNormal.setColorFilter(Color.parseColor("#9BA6BC"), PorterDuff.Mode.SRC_IN);
            }
            catchupIconNormal = dNormal;

            Drawable dFocused = ContextCompat.getDrawable(ctx, R.drawable.ic_catchup_epg);
            if (dFocused != null) {
                dFocused = dFocused.mutate();
                dFocused.setColorFilter(Color.parseColor("#FFD700"), PorterDuff.Mode.SRC_IN);
            }
            catchupIconFocused = dFocused;
        }
    }

    // -------------------------------------------------------------------------
    // Single Canvas-Drawn Timeline Row View
    // -------------------------------------------------------------------------

    static final class EpgRowView extends View {

        private final EpgGuideAdapter adapter;
        private final RowDrawResources res;
        private final int touchSlop;
        private final int minFlingVelocity;
        private final int maxFlingVelocity;
        private final int longPressTimeout;

        private ChannelModel channel;
        private boolean channelHasCatchup = false;
        private List<ProgramBlock> blocks = Collections.emptyList();
        private int focusedBlockIndex = -1;

        // Touch tracking
        private VelocityTracker velocityTracker;
        private float downX;
        private float downY;
        private float lastTouchX;
        private boolean isDraggingHorizontal = false;
        private boolean longPressTriggered = false;
        private boolean touchInside = false;

        private final Runnable touchLongPressRunnable;

        EpgRowView(Context context, EpgGuideAdapter adapter, RowDrawResources res) {
            super(context);
            this.adapter = adapter;
            this.res = res;
            this.touchLongPressRunnable = () -> {
                if (touchInside && !isDraggingHorizontal && channel != null) {
                    longPressTriggered = true;
                    adapter.onChannelLongPressed(channel);
                }
            };


            ViewConfiguration vc = ViewConfiguration.get(context);
            this.touchSlop = vc.getScaledTouchSlop();
            this.minFlingVelocity = vc.getScaledMinimumFlingVelocity();
            this.maxFlingVelocity = vc.getScaledMaximumFlingVelocity();
            this.longPressTimeout = ViewConfiguration.getLongPressTimeout();

            setFocusable(true);
            setFocusableInTouchMode(false);
            setClickable(true);
            setLongClickable(true);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                setDefaultFocusHighlightEnabled(false);
            }

            // Handles TV D-pad short-press (DPAD_CENTER / ENTER)
            setOnClickListener(v -> {
                if (channel == null || blocks.isEmpty()) return;
                int idx = (focusedBlockIndex >= 0 && focusedBlockIndex < blocks.size())
                    ? focusedBlockIndex
                    : findBlockAtX(blocks, adapter.getFocusAnchorX(this));
                ProgramBlock target = (idx >= 0 && idx < blocks.size()) ? blocks.get(idx) : null;
                adapter.onBlockActivated(channel, target);
            });

            // Handles TV D-pad long-press (DPAD_CENTER / ENTER hold)
            setOnLongClickListener(v -> {
                adapter.onChannelLongPressed(channel);
                return true;
            });
        }

        void bind(ChannelModel channel, List<ProgramBlock> blocks) {
            this.channel = channel;
            this.channelHasCatchup = channel != null && channel.hasCatchup();
            this.blocks = (blocks != null) ? blocks : Collections.emptyList();
            if (hasFocus()) {
                focusedBlockIndex = findBlockAtX(this.blocks, adapter.getFocusAnchorX(this));
            } else {
                focusedBlockIndex = -1;
            }
            invalidate();
        }

        void unbind() {
            removeCallbacks(touchLongPressRunnable);
            recycleVelocityTracker();
            isDraggingHorizontal = false;
            touchInside = false;
            channel = null;
            blocks = Collections.emptyList();
            focusedBlockIndex = -1;
        }

        boolean focusBlockAtX(int timelineX) {
            if (!blocks.isEmpty()) {
                focusedBlockIndex = findBlockAtX(blocks, timelineX);
            }
            boolean ok = requestFocus();
            invalidate();
            return ok;
        }

        @Override
        protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
            if (gainFocus && !blocks.isEmpty()) {
                int anchorX = adapter.getFocusAnchorX(this);
                int idx = findBlockAtX(blocks, anchorX);
                focusedBlockIndex = idx;
                if (idx >= 0) {
                    ProgramBlock b = blocks.get(idx);
                    // Preserve column anchor on UP/DOWN if this block covers it; otherwise update
                    if (adapter.focusedTimelineX < b.leftPx || adapter.focusedTimelineX > b.rightPx) {
                        int visLeft = Math.max(b.leftPx, adapter.currentScrollX);
                        adapter.focusedTimelineX = Math.min(
                            b.rightPx,
                            visLeft + Math.min(b.widthPx / 2, (int) (48 * res.density))
                        );
                    }
                }
            }
            invalidate();
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (blocks.isEmpty()) return true;

                int currentIdx = (focusedBlockIndex >= 0 && focusedBlockIndex < blocks.size())
                    ? focusedBlockIndex
                    : findBlockAtX(blocks, adapter.getFocusAnchorX(this));

                int step = (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : -1;
                int nextIdx = currentIdx + step;
                if (nextIdx < 0 || nextIdx >= blocks.size()) {
                    // Trap focus at timeline edges instead of jumping to another row/header
                    return true;
                }

                ProgramBlock target = blocks.get(nextIdx);
                int minX = adapter.isPastScrollUnlocked ? 0 : adapter.minLockedScrollX;
                if (step < 0 && minX > 0 && target.rightPx <= minX) {
                    return true;
                }

                focusedBlockIndex = nextIdx;

                int viewWidth = getWidth();
                int curScrollX = adapter.currentScrollX;
                int desiredScrollX = curScrollX;

                if (viewWidth > 0) {
                    int edgePad = res.edgePad;
                    if (step > 0) {
                        if (target.leftPx < curScrollX) {
                            desiredScrollX = Math.max(minX, target.leftPx - edgePad);
                        } else if (target.rightPx > curScrollX + viewWidth) {
                            if (target.widthPx <= viewWidth - 2 * edgePad) {
                                desiredScrollX = target.rightPx - viewWidth + edgePad;
                            } else {
                                desiredScrollX = Math.max(minX, target.leftPx - edgePad);
                            }
                        }
                    } else {
                        if (target.leftPx < curScrollX) {
                            desiredScrollX = Math.max(minX, target.leftPx - edgePad);
                        } else if (target.rightPx > curScrollX + viewWidth) {
                            desiredScrollX = target.rightPx - viewWidth + edgePad;
                        }
                    }
                    int maxScrollX = adapter.getMaxScrollX(this);
                    desiredScrollX = Math.max(minX, Math.min(desiredScrollX, maxScrollX));
                }

                int effViewWidth = viewWidth > 0 ? viewWidth : getResources().getDisplayMetrics().widthPixels;
                int visLeft = Math.max(target.leftPx, desiredScrollX);
                int visRight = Math.min(target.rightPx, desiredScrollX + effViewWidth);
                if (visRight > visLeft) {
                    adapter.focusedTimelineX = visLeft + Math.min((visRight - visLeft) / 2, (int) (48 * res.density));
                } else {
                    adapter.focusedTimelineX = target.leftPx + Math.max(1, target.widthPx / 2);
                }

                if (desiredScrollX != curScrollX) {
                    adapter.syncAllTo(desiredScrollX, null, true);
                } else {
                    invalidate();
                }

                playSoundEffect(step > 0
                    ? SoundEffectConstants.NAVIGATION_RIGHT
                    : SoundEffectConstants.NAVIGATION_LEFT);
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            }
            velocityTracker.addMovement(ev);

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    adapter.stopHorizontalFling();
                    downX = ev.getX();
                    downY = ev.getY();
                    lastTouchX = downX;
                    isDraggingHorizontal = false;
                    longPressTriggered = false;
                    touchInside = true;
                    removeCallbacks(touchLongPressRunnable);
                    postDelayed(touchLongPressRunnable, longPressTimeout);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float x = ev.getX();
                    float y = ev.getY();
                    if (!isDraggingHorizontal) {
                        float absDx = Math.abs(x - downX);
                        float absDy = Math.abs(y - downY);
                        if (absDx > touchSlop && absDx > absDy) {
                            isDraggingHorizontal = true;
                            removeCallbacks(touchLongPressRunnable);
                            if (getParent() != null) {
                                getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            lastTouchX = x;
                        } else if (absDy > touchSlop) {
                            touchInside = false;
                            removeCallbacks(touchLongPressRunnable);
                            return false;
                        }
                    }

                    if (isDraggingHorizontal) {
                        int deltaX = Math.round(lastTouchX - x);
                        lastTouchX = x;
                        if (deltaX != 0) {
                            adapter.syncAllTo(adapter.currentScrollX + deltaX, null, false);
                        }
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    removeCallbacks(touchLongPressRunnable);
                    if (isDraggingHorizontal) {
                        velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
                        int vx = (int) velocityTracker.getXVelocity();
                        if (Math.abs(vx) > minFlingVelocity) {
                            adapter.startHorizontalFling(this, vx);
                        }
                    } else if (touchInside && !longPressTriggered && channel != null && !blocks.isEmpty()) {
                        int timelineX = Math.round(ev.getX()) + adapter.currentScrollX;
                        int idx = findBlockAtX(blocks, timelineX);
                        if (idx >= 0 && idx < blocks.size()) {
                            ProgramBlock clicked = blocks.get(idx);
                            if (timelineX >= clicked.leftPx && timelineX <= clicked.rightPx) {
                                playSoundEffect(SoundEffectConstants.CLICK);
                                adapter.onBlockActivated(channel, clicked);
                            }
                        }
                    }
                    isDraggingHorizontal = false;
                    touchInside = false;
                    recycleVelocityTracker();
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(touchLongPressRunnable);
                    isDraggingHorizontal = false;
                    touchInside = false;
                    recycleVelocityTracker();
                    return true;
            }
            return false;
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (blocks == null || blocks.isEmpty()) return;

            int viewWidth = getWidth();
            int viewHeight = getHeight();
            if (viewWidth <= 0 || viewHeight <= 0) return;

            int scrollX = adapter.currentScrollX;
            int visibleRight = scrollX + viewWidth;
            long now = System.currentTimeMillis();

            float cardTop = (viewHeight - res.cardHeight) * 0.5f;
            float cardBottom = cardTop + res.cardHeight;

            int firstIdx = findFirstVisibleIndex(blocks, scrollX);
            int focusedVisibleIdx = -1;
            boolean rowHasFocus = hasFocus();

            // Pass 1: Draw all unfocused visible blocks
            for (int i = firstIdx; i < blocks.size(); i++) {
                ProgramBlock b = blocks.get(i);
                if (b.leftPx >= visibleRight) break;
                if (b.rightPx <= scrollX) continue;

                if (rowHasFocus && i == focusedBlockIndex) {
                    focusedVisibleIdx = i;
                    continue;
                }
                drawBlock(canvas, b, scrollX, cardTop, cardBottom, now, false);
            }

            // Pass 2: Draw the focused block on top so its golden border never gets clipped by neighbors
            if (focusedVisibleIdx >= 0) {
                drawBlock(canvas, blocks.get(focusedVisibleIdx), scrollX, cardTop, cardBottom, now, true);
            }
        }

        private void drawBlock(Canvas canvas, ProgramBlock b, int scrollX,
                               float cardTop, float cardBottom, long now, boolean isFocused) {
            float screenLeft = b.leftPx - scrollX;
            float screenRight = b.rightPx - scrollX;

            boolean isLive = (now >= b.startMs && now < b.endMs);
            boolean showCatchup = channelHasCatchup && b.program != null && (b.endMs <= now || isLive);

            RectF rect = res.scratchRect;
            rect.set(screenLeft, cardTop, screenRight, cardBottom);

            Paint bgPaint = isFocused ? res.focusedBgPaint : (isLive ? res.liveBgPaint : res.normalBgPaint);
            canvas.drawRoundRect(rect, res.cornerRadius, res.cornerRadius, bgPaint);

            // Sticky text shift when the left side of a long card scrolls offscreen
            float shift = 0f;
            if (screenLeft < 0f && screenRight > 0f) {
                float maxShift = Math.max(0f, b.widthPx - res.minVisibleWidth);
                shift = Math.min(-screenLeft, maxShift);
            }

            float contentLeft = screenLeft + shift + res.padH;
            float contentRight = screenRight - res.padH;
            float availWidth = contentRight - contentLeft;

            if (availWidth > 4f) {
                canvas.save();
                canvas.clipRect(
                    Math.max(screenLeft + 2f, 0f),
                    cardTop,
                    Math.min(screenRight - 2f, getWidth()),
                    cardBottom
                );

                float totalTextHeight = res.titleHeight + res.lineGap + res.timeHeight;
                float textTop = cardTop + (res.cardHeight - totalTextHeight) * 0.5f;
                float titleBaseline = textTop - res.titleFm.ascent;
                float timeBaseline = textTop + res.titleHeight + res.lineGap - res.timeFm.ascent;

                float titleLeft = contentLeft;
                float titleAvail = availWidth;

                if (showCatchup) {
                    Drawable icon = isFocused ? res.catchupIconFocused : res.catchupIconNormal;
                    if (icon != null && titleAvail > res.iconSize + res.iconMarginRight) {
                        int iconLeft = Math.round(titleLeft);
                        int iconTop = Math.round(textTop + (res.titleHeight - res.iconSize) * 0.5f);
                        icon.setBounds(iconLeft, iconTop, iconLeft + res.iconSize, iconTop + res.iconSize);
                        icon.draw(canvas);
                        titleLeft += res.iconSize + res.iconMarginRight;
                        titleAvail -= (res.iconSize + res.iconMarginRight);
                    }
                }

                TextPaint titlePaint = isFocused ? res.titleFocusedPaint : res.titleNormalPaint;
                if (titleAvail > 2f && b.title != null && !b.title.isEmpty()) {
                    CharSequence titleText = (titlePaint.measureText(b.title) <= titleAvail)
                        ? b.title
                        : TextUtils.ellipsize(b.title, titlePaint, titleAvail, TextUtils.TruncateAt.END);
                    canvas.drawText(titleText, 0, titleText.length(), titleLeft, titleBaseline, titlePaint);
                }

                TextPaint timePaint = isFocused ? res.timeFocusedPaint : res.timeNormalPaint;
                if (b.timeLabel != null && !b.timeLabel.isEmpty()) {
                    CharSequence timeText = (timePaint.measureText(b.timeLabel) <= availWidth)
                        ? b.timeLabel
                        : TextUtils.ellipsize(b.timeLabel, timePaint, availWidth, TextUtils.TruncateAt.END);
                    canvas.drawText(timeText, 0, timeText.length(), contentLeft, timeBaseline, timePaint);
                }

                canvas.restore();
            }

            if (showCatchup) {
                float uLeft = screenLeft + res.underlineInsetH;
                float uRight = screenRight - res.underlineInsetH;
                if (uRight > uLeft) {
                    float uBottom = cardBottom - res.underlineInsetBottom;
                    float uTop = uBottom - res.underlineHeight;
                    canvas.drawRect(uLeft, uTop, uRight, uBottom,
                        isFocused ? res.underlineFocusedPaint : res.underlineNormalPaint);
                }
            }

            if (isFocused) {
                float halfStroke = res.strokeWidth * 0.5f;
                rect.set(
                    screenLeft + halfStroke,
                    cardTop + halfStroke,
                    screenRight - halfStroke,
                    cardBottom - halfStroke
                );
                canvas.drawRoundRect(rect, res.cornerRadius, res.cornerRadius, res.focusedStrokePaint);
            }
        }

        private static int findFirstVisibleIndex(List<ProgramBlock> blocks, int scrollX) {
            int lo = 0;
            int hi = blocks.size() - 1;
            int ans = blocks.size();
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (blocks.get(mid).rightPx > scrollX) {
                    ans = mid;
                    hi = mid - 1;
                } else {
                    lo = mid + 1;
                }
            }
            return ans;
        }

        private static int findBlockAtX(List<ProgramBlock> blocks, int targetX) {
            if (blocks == null || blocks.isEmpty()) return -1;
            int lo = 0;
            int hi = blocks.size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                ProgramBlock b = blocks.get(mid);
                if (targetX < b.leftPx) {
                    hi = mid - 1;
                } else if (targetX > b.rightPx) {
                    lo = mid + 1;
                } else {
                    return mid;
                }
            }
            if (lo >= blocks.size()) return blocks.size() - 1;
            if (hi < 0) return 0;
            int distHi = targetX - blocks.get(hi).rightPx;
            int distLo = blocks.get(lo).leftPx - targetX;
            return (distHi <= distLo) ? hi : lo;
        }
    }

    // -------------------------------------------------------------------------
    // ViewHolder & Header Scroller (Kept for HanaPlayerActivity compatibility)
    // -------------------------------------------------------------------------

    static class VH extends RecyclerView.ViewHolder {
        final LinearLayout leftCol;
        final FrameLayout logoBox;
        final TextView chNum;
        final ImageView logo;
        final ImageView favStar;
        final EpgRowView timelineView;

        VH(View v, LinearLayout leftCol, FrameLayout logoBox, TextView chNum, ImageView logo,
           ImageView favStar, EpgRowView timelineView) {
            super(v);
            this.leftCol = leftCol;
            this.logoBox = logoBox;
            this.chNum = chNum;
            this.logo = logo;
            this.favStar = favStar;
            this.timelineView = timelineView;
        }
    }

    public static class SyncedHorizontalScrollView extends HorizontalScrollView {
        public interface OnScrollListener {
            void onScroll(SyncedHorizontalScrollView view, int scrollX);
        }

        public interface MinScrollProvider {
            int getMinScrollX();
        }

        interface TouchStartListener {
            void onTouchStart(SyncedHorizontalScrollView view);
        }

        private OnScrollListener listener;
        private MinScrollProvider lockProvider;
        private TouchStartListener touchStartListener;

        private boolean suppressComputeScroll = false;
        private boolean isInternalSync = false;
        private int pendingScrollX = -1;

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

        void setTouchStartListener(TouchStartListener touchStartListener) {
            this.touchStartListener = touchStartListener;
        }

        void setSuppressComputeScroll(boolean suppress) {
            this.suppressComputeScroll = suppress;
        }

        public void syncScrollTo(int x) {
            suppressComputeScroll = true;
            int minX = (lockProvider != null) ? lockProvider.getMinScrollX() : 0;
            int target = Math.max(x, minX);
            pendingScrollX = target;
            isInternalSync = true;
            try {
                if (getScrollX() != target) {
                    super.scrollTo(target, 0);
                }
            } finally {
                isInternalSync = false;
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && touchStartListener != null) {
                touchStartListener.onTouchStart(this);
            }
            return super.onInterceptTouchEvent(ev);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && touchStartListener != null) {
                touchStartListener.onTouchStart(this);
            }
            return super.onTouchEvent(ev);
        }

        @Override
        public void fling(int velocityX) {
            if (touchStartListener != null) {
                touchStartListener.onTouchStart(this);
            }
            super.fling(velocityX);
        }

        @Override
        public void computeScroll() {
            if (suppressComputeScroll) {
                return;
            }
            super.computeScroll();
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (pendingScrollX >= 0) {
                int minX = (lockProvider != null) ? lockProvider.getMinScrollX() : 0;
                int target = Math.max(pendingScrollX, minX);
                pendingScrollX = -1;
                isInternalSync = true;
                try {
                    if (getScrollX() != target) {
                        super.scrollTo(target, 0);
                    }
                } finally {
                    isInternalSync = false;
                }
            }
        }

        @Override
        public void scrollTo(int x, int y) {
            int minX = (lockProvider != null) ? lockProvider.getMinScrollX() : 0;
            int clamped = Math.max(x, minX);
            pendingScrollX = clamped;
            super.scrollTo(clamped, y);
        }

        @Override
        protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            if (isInternalSync) return;
            pendingScrollX = l;
            if (listener != null) {
                listener.onScroll(this, l);
            }
        }
    }
}
