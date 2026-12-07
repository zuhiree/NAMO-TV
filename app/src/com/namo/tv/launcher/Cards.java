package com.namo.tv.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * App tile. TV banners fill the 16:9 tile; phone-style icons sit on a gradient made from the icon's
 * own colour. Focus (remote) = scale 1.10 + white ring + shadow; air-mouse hover = gentle 1.05 lift
 * without moving focus or scrolling, so the pointer never "drags" the page around.
 */
final class AppCard extends View {
    final AppEntry app;
    final String rowId;
    private final int w, h;
    private final float radius;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint();
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    TextView label;
    Strip strip;
    View cell;

    AppCard(Context c, AppEntry a, String rowId, int w, int h) {
        super(c);
        app = a;
        this.rowId = rowId;
        this.w = w;
        this.h = h;
        radius = Ui.dp(12);
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        Ui.noDefaultHighlight(this);
        setContentDescription(a.label);
        Widgets.roundOutline(this, radius);
        setClipToOutline(true);
        ring.setStyle(Paint.Style.STROKE);
        bg.setShader(new LinearGradient(0, 0, w, h, Ui.mix(a.tint, 0xFFFFFFFF, 0.16f), Ui.mix(a.tint, 0xFF000000, 0.38f), Shader.TileMode.CLAMP));
        sheen.setShader(new LinearGradient(0, 0, 0, h * 0.6f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
    }

    @Override protected void onMeasure(int ws, int hs) { setMeasuredDimension(w, h); }

    @Override protected void onDraw(Canvas c) {
        if (app.banner != null) {
            app.banner.setBounds(0, 0, w, h);
            app.banner.draw(c);
        } else {
            c.drawRect(0, 0, w, h, bg);
            if (app.icon != null) {
                int s = Math.round(h * 0.56f);
                int l = (w - s) / 2, t = (h - s) / 2;
                app.icon.setBounds(l, t, l + s, t + s);
                app.icon.draw(c);
            }
        }
        boolean on = isFocused() || isHovered();
        if (on) c.drawRect(0, 0, w, h * 0.6f, sheen);
        float sw = on ? Ui.dp(3) : Math.max(1, Ui.dp(1));
        ring.setStrokeWidth(sw);
        ring.setColor(on ? 0xFFFFFFFF : 0x24FFFFFF);
        rect.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        c.drawRoundRect(rect, radius - sw / 2, radius - sw / 2, ring);
    }

    private void applyState() {
        boolean f = isFocused(), hv = isHovered();
        float s = f ? 1.10f : hv ? 1.05f : 1f;
        animate().scaleX(s).scaleY(s).translationZ(f ? Ui.dp(14) : hv ? Ui.dp(6) : 0)
                .setDuration(150).setInterpolator(Widgets.EASE).withLayer().start();
        if (label != null) {
            label.setTextColor(f || hv ? Ui.TEXT : Ui.TEXT_MUTED);
            label.setTranslationY(f ? Ui.dp(5) : hv ? Ui.dp(2) : 0);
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

/** Card + caption. */
final class CardCell extends LinearLayout {
    final AppCard card;

    CardCell(Context c, AppEntry a, String rowId, int w, int h, Strip strip) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        card = new AppCard(c, a, rowId, w, h);
        card.strip = strip;
        card.cell = this;
        addView(card);
        TextView label = Ui.text(c, a.label, 13, Ui.TEXT_MUTED, Ui.medium);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams p = new LayoutParams(w, Ui.WRAP);
        p.topMargin = Ui.dp(10);
        addView(label, p);
        card.label = label;
    }
}

/**
 * Cinematic featured section. Rotates through featured movies, series and favourite apps every 9 s
 * with a cross-fade; rotation pauses while the remote focus is inside it so "Play" never changes
 * under you. Movies and series show their artwork full-bleed behind the text plus a sharp poster.
 */
final class HeroView extends LinearLayout {
    interface Host {
        void open(Item it, View from);
        void second(Item it);
        void options(Item it);
        boolean isFav(AppEntry a);
    }

    static final class Item {
        final AppEntry app;
        final MediaItem media;
        final String kicker, reason;
        Bitmap art;
        int artTint;
        Item(AppEntry a, String kicker, String reason) { app = a; media = null; this.kicker = kicker; this.reason = reason; }
        Item(MediaItem m, String kicker, String reason) { app = null; media = m; this.kicker = kicker; this.reason = reason; }
        String key() { return app != null ? "app:" + app.pkg : "media:" + media.id; }
        String title() { return app != null ? app.label : media.title; }
    }

    private final Host host;
    private final List<Item> items = new ArrayList<>();
    private int index;
    private int tint = 0xFF2B2160;
    private ValueAnimator tintAnim;
    private boolean running;
    boolean rotateEnabled = true;

    private final LinearLayout textCol;
    private final TextView kicker, title, subtitle;
    final Pill open, fav, more;
    private final ArtView art;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdrop = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect(), dst = new Rect();
    private Bitmap backdropBmp;

    private final Runnable rotate = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (rotateEnabled && !hasFocus() && items.size() > 1) show((index + 1) % items.size(), true);
            postDelayed(this, 9000);
        }
    };

    HeroView(Context c, Host host) {
        super(c);
        this.host = host;
        setOrientation(HORIZONTAL);
        setWillNotDraw(false);
        setClipChildren(false);
        Widgets.roundOutline(this, Ui.dp(26));
        setClipToOutline(true);
        base.setColor(0x14FFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1, Ui.dp(1)));
        edge.setColor(0x24FFFFFF);
        backdrop.setAlpha(120);

        textCol = new LinearLayout(c);
        textCol.setOrientation(VERTICAL);
        textCol.setGravity(Gravity.CENTER_VERTICAL);
        textCol.setClipChildren(false);
        textCol.setPadding(Ui.dp(40), Ui.dp(18), Ui.dp(12), Ui.dp(26));
        kicker = Ui.text(c, "FEATURED", 12, Ui.ACCENT2, Ui.bold);
        kicker.setLetterSpacing(0.2f);
        textCol.addView(kicker);
        title = Ui.text(c, "NAMO TV", 38, Ui.TEXT, Ui.bold);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(10), 0, 0));
        subtitle = Ui.text(c, "Your apps, movies and series, beautifully arranged.", 15, Ui.TEXT_DIM, Ui.regular);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(subtitle, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(10), 0, 0));

        LinearLayout buttons = new LinearLayout(c);
        buttons.setClipChildren(false);
        open = new Pill(c, "play", "Open", true);
        fav = new Pill(c, "star", "Favorite", false);
        more = new Pill(c, "dots", null, false);
        open.setId(View.generateViewId());
        fav.setId(View.generateViewId());
        more.setId(View.generateViewId());
        buttons.addView(open);
        buttons.addView(fav, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        buttons.addView(more, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        textCol.addView(buttons, Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(20), 0, 0));
        addView(textCol, new LayoutParams(0, Ui.MATCH, 1f));

        FrameLayout artBox = new FrameLayout(c);
        artBox.setClipChildren(false);
        art = new ArtView(c);
        artBox.addView(art, new FrameLayout.LayoutParams(Ui.dp(276), Ui.dp(156), Gravity.CENTER));
        addView(artBox, new LayoutParams(Ui.dp(340), Ui.MATCH));

        open.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { Item it = current(); if (it != null) HeroView.this.host.open(it, art); }
        });
        fav.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                Item it = current();
                if (it == null) return;
                HeroView.this.host.second(it);
                if (it.app != null) bindButtons(it);
            }
        });
        more.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { Item it = current(); if (it != null) HeroView.this.host.options(it); }
        });
    }

    Item current() { return items.isEmpty() ? null : items.get(Math.min(index, items.size() - 1)); }

    boolean isEmpty() { return items.isEmpty(); }

    void setItems(List<Item> list) {
        items.clear();
        items.addAll(list);
        index = 0;
        show(0, false);
    }

    /** Re-selects the given item (inserting it if it is no longer in the list) without animation. */
    void keep(Item it) {
        int found = -1;
        for (int k = 0; k < items.size(); k++) if (items.get(k).key().equals(it.key())) { found = k; break; }
        if (found < 0) { items.add(0, it); found = 0; }
        show(found, false);
    }

    void focusOpen() { open.requestFocus(); }

    /** Up from any hero button goes to the given view (the selected tab). */
    void setUpTarget(int id) {
        open.setNextFocusUpId(id);
        fav.setNextFocusUpId(id);
        more.setNextFocusUpId(id);
    }

    void start() {
        if (running) return;
        running = true;
        postDelayed(rotate, 9000);
    }

    void stop() {
        running = false;
        removeCallbacks(rotate);
    }

    private void bindButtons(Item it) {
        more.setVisibility(it.app != null ? VISIBLE : GONE);
        if (it.app != null) {
            boolean f = host.isFav(it.app);
            open.setIcon("play");
            open.setText("Open");
            fav.setVisibility(VISIBLE);
            fav.setIcon(f ? "star_fill" : "star");
            fav.setText(f ? "Favorited" : "Favorite");
            return;
        }
        MediaItem m = it.media;
        if (m.kind == MediaItem.YOUTUBE) {
            open.setIcon("play");
            open.setText("Watch on YouTube");
            fav.setVisibility(GONE);
            return;
        }
        // Netflix / Apple TV+ title: details (rating, story, trailer) first, then straight to the app
        open.setIcon("info");
        open.setText("Details");
        fav.setVisibility(VISIBLE);
        fav.setIcon("play");
        fav.setText("Open in " + DetailsActivity.serviceName(m.service));
    }

    private void show(final int i, boolean animate) {
        if (items.isEmpty()) {
            title.setText("NAMO TV");
            subtitle.setText("Loading…");
            open.setVisibility(GONE);
            fav.setVisibility(GONE);
            more.setVisibility(GONE);
            return;
        }
        open.setVisibility(VISIBLE);
        if (!animate) {
            index = i;
            bind(items.get(i));
            invalidate();
            return;
        }
        textCol.animate().alpha(0f).setDuration(150).start();
        art.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
            @Override public void run() {
                index = i;
                bind(items.get(i));
                textCol.animate().alpha(1f).setDuration(220).start();
                art.animate().alpha(1f).setDuration(220).start();
            }
        }).start();
    }

    private void bind(final Item it) {
        kicker.setText(it.kicker);
        title.setText(it.title());
        subtitle.setText(it.reason);
        bindButtons(it);
        if (it.app != null) {
            backdropBmp = null;
            art.setApp(it.app);
            fadeTint(Ui.mix(it.app.tint, 0xFF2B2160, it.app.tint == 0xFF1F2A3D ? 0.7f : 0.15f));
        } else {
            boolean wide = it.media.kind == MediaItem.YOUTUBE;
            ViewGroup.LayoutParams lp = art.getLayoutParams();
            lp.width = wide ? Ui.dp(276) : Ui.dp(118);
            lp.height = wide ? Ui.dp(156) : Ui.dp(176);
            art.setLayoutParams(lp);
            art.setBitmap(it.art);
            backdropBmp = it.art;
            if (it.art != null) fadeTint(it.artTint);
            else {
                fadeTint(0xFF2B2160);
                Images.load(getContext(), wide ? it.media.backdrop : it.media.thumb, wide ? 640 : 360, new Images.Target() {
                    @Override public void onImage(String url, Bitmap b) {
                        it.art = b;
                        it.artTint = Ui.mix(AppRepo.tintOf(new android.graphics.drawable.BitmapDrawable(getResources(), b)), 0xFF2B2160, 0.2f);
                        if (current() == it) {
                            art.setBitmap(b);
                            backdropBmp = b;
                            fadeTint(it.artTint);
                        }
                    }
                });
            }
        }
    }

    private void fadeTint(int target) {
        if (tintAnim != null) tintAnim.cancel();
        tintAnim = ValueAnimator.ofObject(new ArgbEvaluator(), tint, target);
        tintAnim.setDuration(420);
        tintAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { tint = (Integer) a.getAnimatedValue(); invalidate(); }
        });
        tintAnim.start();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        c.drawRect(r, base);
        if (backdropBmp != null) {
            MediaCard.centerCrop(backdropBmp, (int) w, (int) h, src);
            dst.set(0, 0, (int) w, (int) h);
            c.drawBitmap(backdropBmp, src, dst, backdrop);
        }
        tintPaint.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{Ui.alpha(Ui.mix(tint, 0xFF000000, 0.35f), 0xF0), Ui.alpha(tint, 0x80), Ui.alpha(tint, 0x10)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(r, tintPaint);
        float gx = w - Ui.dp(170), gy = h / 2f;
        glow.setShader(new RadialGradient(gx, gy, h * 0.95f,
                new int[]{Ui.alpha(Ui.mix(tint, 0xFFFFFFFF, 0.35f), backdropBmp != null ? 0x40 : 0x8C), 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(r, glow);
        float sw = edge.getStrokeWidth();
        r.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        c.drawRoundRect(r, Ui.dp(26), Ui.dp(26), edge);
        if (items.size() > 1) {
            float x = Ui.dp(40), y = h - Ui.dp(16), dr = Ui.dp(3);
            for (int k = 0; k < items.size(); k++) {
                boolean sel = k == index;
                dot.setColor(sel ? 0xFFFFFFFF : 0x59FFFFFF);
                float wdt = sel ? Ui.dp(18) : dr * 2;
                r.set(x, y - dr, x + wdt, y + dr);
                c.drawRoundRect(r, dr, dr, dot);
                x += wdt + Ui.dp(7);
            }
        }
    }

    /** Large artwork: an app's TV banner or icon, or a movie poster / YouTube frame. */
    static final class ArtView extends View {
        private AppEntry app;
        private Bitmap bmp;
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect(), dst = new Rect();

        ArtView(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Math.max(1, Ui.dp(1.5f)));
            ring.setColor(0x40FFFFFF);
            disc.setColor(0x26FFFFFF);
            setElevation(Ui.dp(10));
        }

        void setApp(AppEntry a) {
            app = a;
            bmp = null;
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp != null && (lp.width != Ui.dp(276) || lp.height != Ui.dp(156))) {
                lp.width = Ui.dp(276);
                lp.height = Ui.dp(156);
                setLayoutParams(lp);
            }
            rounded(a != null && a.banner != null);
            invalidate();
        }

        void setBitmap(Bitmap b) {
            app = null;
            bmp = b;
            rounded(true);
            invalidate();
        }

        private void rounded(boolean on) {
            setClipToOutline(on);
            if (on) Widgets.roundOutline(this, Ui.dp(16)); else setOutlineProvider(null);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (bmp != null) {
                MediaCard.centerCrop(bmp, w, h, src);
                dst.set(0, 0, w, h);
                c.drawBitmap(bmp, src, dst, pic);
                return;
            }
            if (app == null) {
                c.drawRect(0, 0, w, h, disc);
                return;
            }
            if (app.banner != null) {
                app.banner.setBounds(0, 0, w, h);
                app.banner.draw(c);
                return;
            }
            float cx = w / 2f, cy = h / 2f, rad = h * 0.5f;
            c.drawCircle(cx, cy, rad, disc);
            c.drawCircle(cx, cy, rad, ring);
            if (app.icon != null) {
                int s = Math.round(h * 0.62f);
                int l = Math.round(cx - s / 2f), t = Math.round(cy - s / 2f);
                app.icon.setBounds(l, t, l + s, t + s);
                app.icon.draw(c);
            }
        }
    }

    /** Walks up from a view to the nearest view tagged as a home row. */
    static View rowOf(View v, View stopAt) {
        View cur = v;
        while (cur != null && cur != stopAt) {
            if ("row".equals(cur.getTag())) return cur;
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return null;
    }
}
