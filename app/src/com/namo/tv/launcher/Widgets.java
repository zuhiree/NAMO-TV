package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Widgets {
    private Widgets() {}

    static final DecelerateInterpolator EASE = new DecelerateInterpolator(1.6f);

    /** Animates the focus "lift" used everywhere: scale + elevation, run on a hardware layer. */
    static void lift(View v, boolean on, float scale, float z) {
        v.animate().scaleX(on ? scale : 1f).scaleY(on ? scale : 1f)
                .translationZ(on ? z : 0f).setDuration(150).setInterpolator(EASE).withLayer().start();
    }

    static void roundOutline(View v, final float radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
    }
}

/** Glass pill button. Focus or air-mouse hover turns it solid white with dark content: the clearest TV focus cue. */
final class Pill extends LinearLayout {
    private final GradientDrawable bg = new GradientDrawable();
    private IconView icon;
    private TextView label;
    private final boolean primary;
    private boolean selectedItem;
    private float scaleOnFocus = 1.06f;

    Pill(Context c, String iconName, CharSequence text, boolean primary) {
        super(c);
        this.primary = primary;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setClickable(true);
        Ui.noDefaultHighlight(this);
        bg.setCornerRadius(Ui.dp(100));
        setBackground(bg);
        int ph = text == null ? Ui.dp(11) : Ui.dp(18);
        setPadding(ph, Ui.dp(10), ph, Ui.dp(10));
        if (iconName != null) {
            icon = new IconView(c, iconName, Ui.TEXT, Ui.dp(20));
            addView(icon);
        }
        if (text != null) {
            label = Ui.text(c, text, 15, Ui.TEXT, Ui.medium);
            label.setSingleLine(true);
            LayoutParams p = new LayoutParams(Ui.WRAP, Ui.WRAP);
            if (icon != null) p.leftMargin = Ui.dp(10);
            addView(label, p);
        }
        refresh();
    }

    Pill radius(float dpRadius) { bg.setCornerRadius(Ui.dp(dpRadius)); return this; }

    Pill focusScale(float s) { scaleOnFocus = s; return this; }

    void setText(CharSequence t) { if (label != null) label.setText(t); }

    void setIcon(String n) { if (icon != null) icon.setIcon(n); }

    void setSelectedItem(boolean s) { selectedItem = s; refresh(); }

    TextView label() { return label; }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        refresh();
    }

    private void refresh() {
        boolean on = isFocused() || isHovered();
        int fill = on ? 0xFFFFFFFF : selectedItem ? 0x38FFFFFF : primary ? 0x598B6CFF : Ui.GLASS;
        int stroke = on ? 0xFFFFFFFF : selectedItem ? 0x66FFFFFF : primary ? 0x998B6CFF : Ui.GLASS_STROKE;
        bg.setColor(fill);
        bg.setStroke(Math.max(1, Ui.dp(1)), stroke);
        int fg = on ? Ui.INK : Ui.TEXT;
        if (label != null) label.setTextColor(fg);
        if (icon != null) icon.setColor(fg);
    }

    @Override protected void onFocusChanged(boolean gain, int dir, Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        Widgets.lift(this, gain, scaleOnFocus, Ui.dp(6));
    }
}

/** Frosted glass panel; optionally focusable with a white focus ring. */
class GlassCard extends LinearLayout {
    private final GradientDrawable bg;
    private final boolean interactive;

    GlassCard(Context c, boolean interactive) {
        super(c);
        this.interactive = interactive;
        setOrientation(VERTICAL);
        bg = Ui.glass(18, Ui.GLASS, Ui.GLASS_STROKE);
        setBackground(bg);
        int p = Ui.dp(18);
        setPadding(p, p, p, p);
        if (interactive) {
            setFocusable(true);
            setClickable(true);
            Ui.noDefaultHighlight(this);
        }
    }

    void setFill(int fill) { bg.setColor(fill); }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (!interactive) return;
        boolean on = isFocused() || isHovered();
        bg.setStroke(on ? Ui.dp(2.5f) : Math.max(1, Ui.dp(1)), on ? 0xFFFFFFFF : Ui.GLASS_STROKE);
        bg.setColor(on ? 0x33FFFFFF : Ui.GLASS);
    }

    @Override protected void onFocusChanged(boolean gain, int dir, Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        if (interactive) Widgets.lift(this, gain, 1.05f, Ui.dp(10));
    }
}

/** Thin rounded progress bar. */
final class LevelBar extends View {
    private float fraction;
    private int color = Ui.ACCENT2;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    LevelBar(Context c) {
        super(c);
        track.setColor(0x26FFFFFF);
    }

    void set(float f, int color) {
        fraction = Math.max(0f, Math.min(1f, f));
        this.color = color;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(6));
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth();
        r.set(0, 0, w, h);
        c.drawRoundRect(r, h / 2, h / 2, track);
        if (fraction <= 0) return;
        r.set(0, 0, Math.max(h, w * fraction), h);
        fill.setShader(new LinearGradient(0, 0, w, 0, Ui.mix(color, 0xFFFFFFFF, 0.25f), color, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, h / 2, h / 2, fill);
    }
}

/**
 * Horizontal row. The stock "jump to make visible" behaviour is replaced by a smooth keyline:
 * the focused card settles in the second slot so the previous card stays visible (TV convention).
 */
final class Strip extends HorizontalScrollView {
    final LinearLayout inner;
    int keyline;

    Strip(Context c) {
        super(c);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipToPadding(false);
        setClipChildren(false);
        setSmoothScrollingEnabled(true);
        Ui.noDefaultHighlight(this);
        inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setClipChildren(false);
        inner.setClipToPadding(false);
        addView(inner, new LayoutParams(Ui.WRAP, Ui.WRAP));
    }

    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }

    void settle(View cell) {
        int target = cell.getLeft() - keyline;
        int max = Math.max(0, inner.getWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
        target = Math.max(0, Math.min(target, max));
        if (target != getScrollX()) smoothScrollTo(target, 0);
    }
}

/**
 * Vertical page scroller. Focus changes are reported so the page can settle rows on a keyline,
 * and an air-mouse cursor resting near the top/bottom edge scrolls the page (no wheel needed).
 */
final class VScroll extends ScrollView {
    interface FocusListener { void onFocusMoved(View focused); }

    FocusListener listener;
    private int edge;
    private boolean edgeRunning;
    private final Runnable edgeTick = new Runnable() {
        @Override public void run() {
            if (edge == 0 || !canScrollVertically(edge)) { edgeRunning = false; return; }
            scrollBy(0, edge * Ui.dp(7));
            postOnAnimation(this);
        }
    };

    VScroll(Context c) {
        super(c);
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipChildren(false);
        setSmoothScrollingEnabled(true);
        setFillViewport(true);
        Ui.noDefaultHighlight(this);
    }

    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }

    @Override public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        if (listener != null) listener.onFocusMoved(focused);
    }

    @Override public boolean dispatchHoverEvent(MotionEvent ev) {
        int a = ev.getActionMasked();
        int zone = Ui.dp(34);
        if (a == MotionEvent.ACTION_HOVER_EXIT) edge = 0;
        else edge = ev.getY() < zone ? -1 : ev.getY() > getHeight() - zone ? 1 : 0;
        if (edge != 0 && !edgeRunning) {
            edgeRunning = true;
            postOnAnimation(edgeTick);
        }
        return super.dispatchHoverEvent(ev);
    }
}

/** The NAMO TV wordmark: gradient monogram + NAMO + TV. */
final class LogoView extends View {
    private final Paint mono = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint word = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tv = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path n = new Path();
    private final RectF r = new RectF();
    private final int box;

    LogoView(Context c) {
        super(c);
        box = Ui.dp(34);
        word.setColor(Ui.TEXT);
        word.setTextSize(Ui.dp(22));
        word.setTypeface(Ui.bold);
        word.setLetterSpacing(0.14f);
        tv.setTextSize(Ui.dp(22));
        tv.setTypeface(Ui.medium);
        tv.setLetterSpacing(0.14f);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(Ui.dp(3));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = box + Ui.dp(12) + (int) word.measureText("NAMO") + Ui.dp(8) + (int) tv.measureText("TV") + Ui.dp(4);
        setMeasuredDimension(width, box);
    }

    @Override protected void onDraw(Canvas c) {
        mono.setShader(new LinearGradient(0, 0, box, box, Ui.ACCENT, Ui.ACCENT2, Shader.TileMode.CLAMP));
        r.set(0, 0, box, box);
        float rad = box * 0.3f;
        c.drawRoundRect(r, rad, rad, mono);
        n.reset();
        n.moveTo(box * 0.3f, box * 0.72f);
        n.lineTo(box * 0.3f, box * 0.28f);
        n.lineTo(box * 0.7f, box * 0.72f);
        n.lineTo(box * 0.7f, box * 0.28f);
        c.drawPath(n, stroke);
        float baseline = box * 0.5f - (word.descent() + word.ascent()) / 2f;
        float x = box + Ui.dp(12);
        c.drawText("NAMO", x, baseline, word);
        x += word.measureText("NAMO") + Ui.dp(8);
        tv.setShader(new LinearGradient(x, 0, x + tv.measureText("TV"), 0, Ui.ACCENT2, Ui.ACCENT, Shader.TileMode.CLAMP));
        c.drawText("TV", x, baseline, tv);
    }
}
