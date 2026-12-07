package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared design tokens and small view helpers for the NAMO TV visual identity. */
final class Ui {
    private Ui() {}

    static float density = 2f;
    static Typeface light = Typeface.DEFAULT, regular = Typeface.DEFAULT, medium = Typeface.DEFAULT, bold = Typeface.DEFAULT_BOLD;

    // NAMO TV palette: deep night base, violet + cyan signature, warm accent.
    static final int BG = 0xFF0A0E19;
    static final int PANEL = 0xF2121827;
    static final int TEXT = 0xFFF5F7FC;
    static final int TEXT_DIM = 0xC7DDE3F0;
    static final int TEXT_MUTED = 0x8CDDE3F0;
    static final int INK = 0xFF0B0F1A;
    static final int ACCENT = 0xFF8B6CFF;
    static final int ACCENT2 = 0xFF2DD4EE;
    static final int WARM = 0xFFFF8A5B;
    static final int GOOD = 0xFF34D399;
    static final int WARN = 0xFFFBBF24;
    static final int BAD = 0xFFF87171;
    static final int GLASS = 0x1AFFFFFF;
    static final int GLASS_STRONG = 0x2EFFFFFF;
    static final int GLASS_STROKE = 0x29FFFFFF;

    static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
        light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        regular = Typeface.create("sans-serif", Typeface.NORMAL);
        medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        bold = Typeface.create("sans-serif", Typeface.BOLD);
    }

    static int dp(float v) { return Math.round(v * density); }

    private static java.lang.reflect.Method highlight;
    private static boolean highlightLooked;

    /**
     * Android 8+ paints a grey "default focus highlight" over focused views that have no focused-state
     * drawable. NAMO draws its own (clearer) focus ring, so the default one is switched off per view.
     * Reflection keeps the APK compatible with API 21+.
     */
    static void noDefaultHighlight(View v) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        try {
            if (!highlightLooked) {
                highlightLooked = true;
                highlight = View.class.getMethod("setDefaultFocusHighlightEnabled", boolean.class);
            }
            if (highlight != null) highlight.invoke(v, false);
        } catch (Throwable ignored) {
            // older firmware: nothing to switch off
        }
    }

    /** Text sizes use dp (not sp) so a large system font scale cannot break the 10-foot layout. */
    static TextView text(Context c, CharSequence s, float size, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        return t;
    }

    static GradientDrawable glass(float radiusDp, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    static int mix(int a, int b, float t) {
        float u = 1f - t;
        return Color.argb(
                Math.round(Color.alpha(a) * u + Color.alpha(b) * t),
                Math.round(Color.red(a) * u + Color.red(b) * t),
                Math.round(Color.green(a) * u + Color.green(b) * t),
                Math.round(Color.blue(a) * u + Color.blue(b) * t));
    }

    static View spacer(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    /** Darkens the lower part and the left side of the wallpaper so text stays readable. */
    static final class Scrim extends Drawable {
        private final Paint vertical = new Paint();
        private final Paint horizontal = new Paint();

        @Override protected void onBoundsChange(Rect b) {
            vertical.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[]{0x59000000, 0x14000000, 0x8C000000, 0xD9000000},
                    new float[]{0f, 0.28f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            horizontal.setShader(new LinearGradient(b.left, 0, b.right, 0,
                    new int[]{0x73000000, 0x00000000},
                    new float[]{0f, 0.6f}, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            c.drawRect(b, vertical);
            c.drawRect(b, horizontal);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
