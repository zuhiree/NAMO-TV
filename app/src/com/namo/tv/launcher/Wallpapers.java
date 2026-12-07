package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Original procedural NAMO wallpapers (soft light fields, no copied assets) plus the user's own
 * images from Android/data/com.namo.tv.launcher/files/wallpapers. Rendered once at half
 * resolution: the soft gradients scale up cleanly and the bitmap stays ~2 MB.
 */
final class Wallpapers {
    private Wallpapers() {}

    static final String[] IDS = {"aurora", "nebula", "ember", "ocean", "graphite", "prism"};
    static final String[] NAMES = {"Aurora", "Nebula", "Ember", "Ocean Night", "Graphite", "Prism"};
    static final String DEFAULT = "builtin:aurora";

    private static int[] base(String id) {
        switch (id) {
            case "nebula": return new int[]{0xFF0A0614, 0xFF140A22};
            case "ember": return new int[]{0xFF0D0907, 0xFF170D0A};
            case "ocean": return new int[]{0xFF031018, 0xFF071B28};
            case "graphite": return new int[]{0xFF0B0C10, 0xFF15171D};
            case "prism": return new int[]{0xFF07080F, 0xFF0D0F1C};
            default: return new int[]{0xFF070B16, 0xFF0C1324};
        }
    }

    /** Each blob: x, y, radius (fractions of width), color, alpha 0..255. */
    private static float[][] blobs(String id) {
        switch (id) {
            case "nebula": return new float[][]{
                    {0.18f, 0.22f, 0.55f, 0xA21CAF, 140}, {0.78f, 0.18f, 0.45f, 0x5B21B6, 150},
                    {0.62f, 0.92f, 0.6f, 0xDB2777, 80}, {0.05f, 0.95f, 0.4f, 0x1D4ED8, 90}};
            case "ember": return new float[][]{
                    {0.2f, 0.25f, 0.5f, 0xC2410C, 120}, {0.85f, 0.2f, 0.45f, 0x9F1239, 120},
                    {0.6f, 0.95f, 0.6f, 0xB45309, 80}, {0.0f, 0.9f, 0.35f, 0x7C2D12, 90}};
            case "ocean": return new float[][]{
                    {0.15f, 0.2f, 0.55f, 0x0E7490, 130}, {0.82f, 0.25f, 0.5f, 0x1E40AF, 120},
                    {0.55f, 0.95f, 0.6f, 0x0F766E, 90}, {0.98f, 0.85f, 0.3f, 0x155E75, 80}};
            case "graphite": return new float[][]{
                    {0.2f, 0.2f, 0.55f, 0x334155, 140}, {0.85f, 0.3f, 0.45f, 0x475569, 90},
                    {0.55f, 0.95f, 0.55f, 0x1F2937, 120}, {0.98f, 0.05f, 0.3f, 0x64748B, 50}};
            case "prism": return new float[][]{
                    {0.12f, 0.28f, 0.5f, 0x7C3AED, 140}, {0.88f, 0.18f, 0.45f, 0x06B6D4, 120},
                    {0.7f, 0.95f, 0.45f, 0xF59E0B, 60}, {0.3f, 1.0f, 0.4f, 0xE11D48, 60}};
            default: return new float[][]{
                    {0.15f, 0.25f, 0.55f, 0x3A2BB8, 140}, {0.8f, 0.2f, 0.5f, 0x0E7490, 115},
                    {0.6f, 0.92f, 0.6f, 0x6D28D9, 90}, {0.98f, 0.85f, 0.35f, 0x0891B2, 65}};
        }
    }

    static Bitmap renderBuiltin(String id, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        int[] base = base(id);
        p.setShader(new LinearGradient(0, 0, w, h, base[0], base[1], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        for (float[] bl : blobs(id)) {
            int color = ((int) bl[4] << 24) | ((int) bl[3] & 0xFFFFFF);
            float r = bl[2] * w;
            p.setShader(new RadialGradient(bl[0] * w, bl[1] * h, r,
                    new int[]{color, Ui.alpha(color, (int) (bl[4] * 0.35f)), 0x00000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
        }
        // a soft diagonal light streak gives the cinematic sheen
        p.setShader(new LinearGradient(w * 0.35f, 0, w * 0.75f, h,
                new int[]{0x00FFFFFF, 0x0DFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // vignette
        p.setShader(new RadialGradient(w * 0.5f, h * 0.45f, w * 0.75f,
                new int[]{0x00000000, 0x00000000, 0x99000000}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        return b;
    }

    static File dir(Context c) {
        File d = c.getExternalFilesDir("wallpapers");
        if (d != null && !d.exists()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    static List<String> customFiles(Context c) {
        List<String> out = new ArrayList<>();
        File d = dir(c);
        if (d == null) return out;
        String[] names = d.list();
        if (names == null) return out;
        Arrays.sort(names);
        for (String n : names) {
            String l = n.toLowerCase();
            if (l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")) out.add(n);
        }
        return out;
    }

    static Bitmap decodeFile(File f, int maxW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= maxW) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeFile(f.getPath(), o2);
    }

    /** Resolves a preference value ("builtin:aurora" or "file:name.jpg") to a bitmap. */
    static Bitmap load(Context c, String pref, int w, int h) {
        if (pref != null && pref.startsWith("file:")) {
            File d = dir(c);
            if (d != null) {
                try {
                    Bitmap b = decodeFile(new File(d, pref.substring(5)), Math.max(w, 1280));
                    if (b != null) return cropTo(b, w, h);
                } catch (Throwable ignored) {
                    // fall back to a built-in wallpaper (e.g. file deleted or too large)
                }
            }
            pref = DEFAULT;
        }
        String id = pref != null && pref.startsWith("builtin:") ? pref.substring(8) : "aurora";
        return renderBuiltin(id, w, h);
    }

    /** Centre-crops a photo to the screen's aspect ratio so it is never stretched. */
    static Bitmap cropTo(Bitmap src, int w, int h) {
        float target = (float) w / h, have = (float) src.getWidth() / src.getHeight();
        if (Math.abs(target - have) < 0.01f) return src;
        int cw = src.getWidth(), ch = src.getHeight();
        if (have > target) cw = Math.round(ch * target); else ch = Math.round(cw / target);
        Bitmap out = Bitmap.createBitmap(src, (src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch);
        if (out != src) src.recycle();
        return out;
    }

    static Drawable windowBackground(Context c, Bitmap bmp) {
        BitmapDrawable bd = new BitmapDrawable(c.getResources(), bmp);
        bd.setFilterBitmap(true);
        bd.setDither(true);
        return new LayerDrawable(new Drawable[]{bd, new Ui.Scrim()});
    }
}
