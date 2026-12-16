package com.termux.sky.hanaplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.bumptech.glide.Glide;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.termux.sky.plugin_parser.ChannelModel;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

public class MultiViewGroupManager {

    private static final String PREF_NAME = "multiview_groups_pref";
    private static final String KEY_GROUPS = "saved_groups";

    public static class MultiViewGroup {
        public String id;
        public String title;
        public String subtitle;
        public String logoPath;
        public List<ChannelModel> channels = new ArrayList<>();

        public MultiViewGroup() {}

        public MultiViewGroup(String id, String title, String subtitle, List<ChannelModel> channels) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            if (channels != null) {
                this.channels.addAll(channels);
            }
        }
    }

    public static void saveGroup(Context ctx, MultiViewGroup group) {
        if (ctx == null || group == null) return;
        List<MultiViewGroup> list = getSavedGroups(ctx);

        // Remove existing group with same ID if updating
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id != null && list.get(i).id.equals(group.id)) {
                list.remove(i);
                break;
            }
        }

        list.add(0, group); // Insert at top
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sp.edit().putString(KEY_GROUPS, new Gson().toJson(list)).apply();
    }

    public static List<MultiViewGroup> getSavedGroups(Context ctx) {
        if (ctx == null) return new ArrayList<>();
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String json = sp.getString(KEY_GROUPS, null);

        if (json == null || json.isEmpty()) return new ArrayList<>();

        try {
            Gson gson = new Gson();
            List<MultiViewGroup> list = gson.fromJson(json, new TypeToken<List<MultiViewGroup>>() {}.getType());
            if (list != null) {
                for (MultiViewGroup g : list) {
                    sanitizeGroupChannels(g, gson);
                }
            }
            return list != null ? list : new ArrayList<>();
        } catch (Exception e) {
            Log.e("MultiViewGroupManager", "Error loading saved groups", e);
            return new ArrayList<>();
        }
    }

    public static void sanitizeGroupChannels(MultiViewGroup g, Gson gson) {
        if (g == null || g.channels == null) return;
        List<ChannelModel> sanitized = new ArrayList<>();
        if (gson == null) gson = new Gson();

        for (Object obj : g.channels) {
            if (obj instanceof ChannelModel) {
                sanitized.add((ChannelModel) obj);
            } else if (obj != null) {
                try {
                    String itemJson = gson.toJson(obj);
                    ChannelModel cm = gson.fromJson(itemJson, ChannelModel.class);
                    if (cm != null) {
                        sanitized.add(cm);
                    }
                } catch (Exception e) {
                    Log.e("MultiViewGroupManager", "Failed to sanitize channel object", e);
                }
            }
        }
        g.channels = sanitized;
    }

    public static void deleteGroup(Context ctx, String id) {
        if (ctx == null || id == null) return;
        List<MultiViewGroup> list = getSavedGroups(ctx);
        boolean removed = false;

        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) {
                list.remove(i);
                removed = true;
                break;
            }
        }

        if (removed) {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_GROUPS, new Gson().toJson(list)).apply();
        }
    }

    public static void generateAndSaveGroupCollage(Context ctx, MultiViewGroup group, Runnable onComplete) {
        if (ctx == null || group == null || group.channels == null || group.channels.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }

        new Thread(() -> {
            try {
                int canvasSize = 256;
                Bitmap collage = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(collage);
                canvas.drawColor(Color.parseColor("#14141C"));

                int count = Math.min(4, group.channels.size());
                List<Bitmap> logos = new ArrayList<>();

                for (int i = 0; i < count; i++) {
                    ChannelModel cm = group.channels.get(i);
                    Bitmap b = null;
                    if (cm != null && cm.logo != null && !cm.logo.trim().isEmpty()) {
                        try {
                            b = Glide.with(ctx.getApplicationContext())
                                    .asBitmap()
                                    .load(cm.logo.trim())
                                    .submit(128, 128)
                                    .get();
                        } catch (Exception ignored) {}
                    }
                    logos.add(b);
                }

                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                textPaint.setColor(Color.parseColor("#00E5FF"));
                textPaint.setTextSize(36);
                textPaint.setTypeface(Typeface.DEFAULT_BOLD);
                textPaint.setTextAlign(Paint.Align.CENTER);

                int half = canvasSize / 2;

                if (count == 1) {
                    drawQuadrant(canvas, logos.get(0), group.channels.get(0), 0, 0, canvasSize, canvasSize, paint, textPaint);
                } else if (count == 2) {
                    drawQuadrant(canvas, logos.get(0), group.channels.get(0), 0, 0, half, canvasSize, paint, textPaint);
                    drawQuadrant(canvas, logos.get(1), group.channels.get(1), half, 0, half, canvasSize, paint, textPaint);
                } else {
                    drawQuadrant(canvas, logos.get(0), group.channels.get(0), 0, 0, half, half, paint, textPaint);
                    drawQuadrant(canvas, logos.get(1), group.channels.get(1), half, 0, half, half, paint, textPaint);
                    if (count >= 3) drawQuadrant(canvas, logos.get(2), group.channels.get(2), 0, half, half, half, paint, textPaint);
                    if (count >= 4) drawQuadrant(canvas, logos.get(3), group.channels.get(3), half, half, half, half, paint, textPaint);
                }

                // Grid dividing lines
                Paint linePaint = new Paint();
                linePaint.setColor(Color.parseColor("#2A2A3C"));
                linePaint.setStrokeWidth(3);
                if (count > 1) canvas.drawLine(half, 0, half, canvasSize, linePaint);
                if (count > 2) canvas.drawLine(0, half, canvasSize, half, linePaint);

                File dir = new File(ctx.getFilesDir(), "group_logos");
                if (!dir.exists()) dir.mkdirs();

                File logoFile = new File(dir, "group_" + group.id + ".png");
                FileOutputStream fos = new FileOutputStream(logoFile);
                collage.compress(Bitmap.CompressFormat.PNG, 90, fos);
                fos.flush();
                fos.close();

                group.logoPath = logoFile.getAbsolutePath();
                saveGroup(ctx, group);

            } catch (Exception e) {
                Log.e("MultiViewGroupManager", "Error generating group collage: ", e);
            } finally {
                if (onComplete != null) {
                    new Handler(Looper.getMainLooper()).post(onComplete);
                }
            }
        }).start();
    }

    private static void drawQuadrant(Canvas canvas, Bitmap bitmap, ChannelModel cm, int x, int y, int w, int h, Paint paint, Paint textPaint) {
        Rect dest = new Rect(x, y, x + w, y + h);
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, dest, paint);
        } else {
            String initial = cm != null && cm.name != null && !cm.name.trim().isEmpty()
                    ? cm.name.trim().substring(0, 1).toUpperCase() : "?";
            Paint bgPaint = new Paint();
            bgPaint.setColor(Color.parseColor("#1C2436"));
            canvas.drawRect(dest, bgPaint);
            canvas.drawText(initial, x + (w / 2f), y + (h / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f), textPaint);
        }
    }
}
