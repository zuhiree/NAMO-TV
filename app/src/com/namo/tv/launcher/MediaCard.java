package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Poster / thumbnail tile for a movie, series or YouTube video. Same focus language as the app
 * tiles (white ring + lift); the picture loads in the background and the tile shows a titled
 * placeholder until then.
 */
final class MediaCard extends View implements Images.Target {
    final MediaItem item;
    final String rowId;
    private final int w, h;
    private final float radius;
    private Bitmap bmp;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint();
    private final Paint shade = new Paint();
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint rank = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect(), dst = new Rect();
    private final RectF rect = new RectF();
    private StaticLayout placeholder;
    TextView label, sub;
    Strip strip;
    View cell;

    private static final int[] PLACEHOLDER = {0xFF2B2160, 0xFF0E4A5C, 0xFF5A1E4F, 0xFF5C3311, 0xFF134E3A, 0xFF1E3A8A};

    MediaCard(Context c, MediaItem item, String rowId, int w, int h) {
        super(c);
        this.item = item;
        this.rowId = rowId;
        this.w = w;
        this.h = h;
        radius = Ui.dp(12);
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        Ui.noDefaultHighlight(this);
        setContentDescription(item.title);
        Widgets.roundOutline(this, radius);
        setClipToOutline(true);
        int base = PLACEHOLDER[Math.abs(item.title.hashCode()) % PLACEHOLDER.length];
        bg.setShader(new LinearGradient(0, 0, w, h, Ui.mix(base, 0xFFFFFFFF, 0.12f), Ui.mix(base, 0xFF000000, 0.45f), Shader.TileMode.CLAMP));
        sheen.setShader(new LinearGradient(0, 0, 0, h * 0.55f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        shade.setShader(new LinearGradient(0, h * 0.6f, 0, h, 0x00000000, 0x99000000, Shader.TileMode.CLAMP));
        ring.setStyle(Paint.Style.STROKE);
        text.setColor(Ui.TEXT);
        text.setTypeface(Ui.medium);
        text.setTextSize(Ui.dp(14));
        small.setColor(Ui.TEXT);
        small.setTypeface(Ui.bold);
        small.setTextSize(Ui.dp(10));
        small.setLetterSpacing(0.08f);
        rank.setColor(0xFFFFFFFF);
        rank.setTypeface(Ui.bold);
        placeholder = new StaticLayout(TextUtils.ellipsize(item.title, text, (w - Ui.dp(24)) * 3f, TextUtils.TruncateAt.END),
                text, w - Ui.dp(24), Layout.Alignment.ALIGN_CENTER, 1f, Ui.dp(2), false);
    }

    @Override protected void onMeasure(int ws, int hs) { setMeasuredDimension(w, h); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (bmp == null) Images.load(getContext(), item.thumb, w, this);
    }

    @Override public void onImage(String url, Bitmap b) {
        if (!url.equals(item.thumb)) return;
        bmp = b;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        dst.set(0, 0, w, h);
        if (bmp != null) {
            centerCrop(bmp, w, h, src);
            c.drawBitmap(bmp, src, dst, pic);
        } else {
            c.drawRect(dst, bg);
            Icons.draw(c, item.kind == MediaItem.YOUTUBE ? "play" : item.kind == MediaItem.SERIES ? "tv" : "film",
                    0x66FFFFFF, w / 2f - Ui.dp(14), Ui.dp(18), Ui.dp(28));
            c.save();
            c.translate(Ui.dp(12), Math.max(Ui.dp(56), (h - placeholder.getHeight()) / 2f));
            placeholder.draw(c);
            c.restore();
        }
        boolean on = isFocused() || isHovered();
        if (item.rank > 0) {
            // Top 10 rank: a solid corner tag with the number
            String t = "#" + item.rank;
            rank.setTextSize(Ui.dp(item.rank >= 10 ? 15 : 17));
            float tw = rank.measureText(t) + Ui.dp(16);
            rect.set(0, 0, tw, Ui.dp(30));
            badge.setColor("apple".equals(item.service) ? 0xF01C1C1E : 0xF0B20710);
            c.drawRoundRect(rect.left - radius, rect.top - radius, rect.right, rect.bottom, radius, radius, badge);
            c.drawText(t, Ui.dp(8), Ui.dp(22), rank);
        }
        if (item.kind != MediaItem.YOUTUBE && item.rating > 0) {
            c.drawRect(0, h * 0.6f, w, h, shade);
            String t = item.ratingText();
            float tw = small.measureText(t) + Ui.dp(14);
            rect.set(Ui.dp(8), h - Ui.dp(28), Ui.dp(8) + tw, h - Ui.dp(8));
            badge.setColor(0xCC0B0F1A);
            c.drawRoundRect(rect, Ui.dp(10), Ui.dp(10), badge);
            small.setColor(Ui.WARN);
            c.drawText(t, 0, 1, rect.left + Ui.dp(7), rect.bottom - Ui.dp(6), small);
            float star = small.measureText(t, 0, 1);
            small.setColor(Ui.TEXT);
            c.drawText(t, 1, t.length(), rect.left + Ui.dp(7) + star, rect.bottom - Ui.dp(6), small);
        } else if (item.kind == MediaItem.YOUTUBE) {
            float r = Ui.dp(14), cx = w - Ui.dp(22), cy = h - Ui.dp(22);
            badge.setColor(0xE6E11D48);
            c.drawCircle(cx, cy, r, badge);
            Icons.draw(c, "play", 0xFFFFFFFF, cx - r * 0.55f, cy - r * 0.6f, r * 1.2f);
        }
        if (on) c.drawRect(0, 0, w, h * 0.55f, sheen);
        float sw = on ? Ui.dp(3) : Math.max(1, Ui.dp(1));
        ring.setStrokeWidth(sw);
        ring.setColor(on ? 0xFFFFFFFF : 0x24FFFFFF);
        rect.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        c.drawRoundRect(rect, radius - sw / 2, radius - sw / 2, ring);
    }

    static void centerCrop(Bitmap b, int w, int h, Rect out) {
        float target = (float) w / h, have = (float) b.getWidth() / b.getHeight();
        if (have > target) {
            int cw = Math.round(b.getHeight() * target);
            int x = (b.getWidth() - cw) / 2;
            out.set(x, 0, x + cw, b.getHeight());
        } else {
            int ch = Math.round(b.getWidth() / target);
            int y = (b.getHeight() - ch) / 4; // favour the top: posters keep their titles, frames their faces
            out.set(0, y, b.getWidth(), y + ch);
        }
    }

    private void applyState() {
        boolean f = isFocused(), hv = isHovered();
        float s = f ? 1.10f : hv ? 1.05f : 1f;
        animate().scaleX(s).scaleY(s).translationZ(f ? Ui.dp(14) : hv ? Ui.dp(6) : 0)
                .setDuration(150).setInterpolator(Widgets.EASE).withLayer().start();
        if (label != null) {
            label.setTextColor(f || hv ? Ui.TEXT : Ui.TEXT_DIM);
            label.setTranslationY(f ? Ui.dp(6) : hv ? Ui.dp(3) : 0);
            if (sub != null) sub.setTranslationY(label.getTranslationY());
        }
        invalidate();
    }

    @Override protected void onFocusChanged(boolean gain, int dir, Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        applyState();
        if (gain && strip != null && cell != null) strip.settle(cell);
    }

    @Override public void onHoverChanged(boolean hovered) {
        super.onHoverChanged(hovered);
        applyState();
    }
}

/** Media tile + title + year line. */
final class MediaCell extends LinearLayout {
    final MediaCard card;

    MediaCell(Context c, MediaItem item, String rowId, int w, int h, Strip strip) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        card = new MediaCard(c, item, rowId, w, h);
        card.strip = strip;
        card.cell = this;
        addView(card);
        TextView t = Ui.text(c, item.title, 13, Ui.TEXT_DIM, Ui.medium);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        addView(t, Ui.lp(w, Ui.WRAP, 0, Ui.dp(10), 0, 0));
        TextView s = Ui.text(c, item.subtitle(), 11, Ui.TEXT_MUTED, Ui.regular);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        addView(s, Ui.lp(w, Ui.WRAP, 0, Ui.dp(4), 0, 0));
        card.label = t;
        card.sub = s;
    }
}

/** Glass placeholder tiles shown while a row loads, or a message when it can't. */
final class RowMessage extends GlassCard {
    RowMessage(Context c, String title, String detail, int w, int h) {
        super(c, false);
        setGravity(android.view.Gravity.CENTER);
        addView(Ui.text(c, title, 15, Ui.TEXT, Ui.medium));
        if (detail != null) {
            TextView d = Ui.text(c, detail, 12, Ui.TEXT_DIM, Ui.regular);
            d.setGravity(android.view.Gravity.CENTER);
            addView(d, Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(6), 0, 0));
        }
        setMinimumWidth(w);
        setMinimumHeight(h);
    }
}
