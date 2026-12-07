package com.namo.tv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Movie / series page: backdrop, rating, genres, runtime or seasons, overview, trailer, and a button
 * that opens the title in the Netflix or Apple TV app (directly on the title when its ID is known).
 * NAMO never plays Netflix or Apple content itself.
 */
public final class DetailsActivity extends Activity {
    static final String NETFLIX_TV = "com.netflix.ninja", NETFLIX_PHONE = "com.netflix.mediaclient";
    static final String APPLE_TV = "com.apple.atve.androidtv.appletv";

    private static final String X_KIND = "kind", X_SERVICE = "service", X_TMDB = "tmdb", X_TITLE = "title", X_YEAR = "year",
            X_THUMB = "thumb", X_BACKDROP = "backdrop", X_RATING = "rating", X_VOTES = "votes", X_DESC = "desc",
            X_GENRES = "genres", X_RANK = "rank", X_SOURCE = "source";

    private final MediaItem item = new MediaItem();
    private MediaDetails details;
    private TextView meta, rating, description, status;
    private Pill trailer;

    static void open(Context c, MediaItem it) {
        if (it.kind == MediaItem.YOUTUBE) { openYouTube(c, it.id); return; }
        c.startActivity(new Intent(c, DetailsActivity.class)
                .putExtra(X_KIND, it.kind).putExtra(X_SERVICE, it.service).putExtra(X_TMDB, it.tmdbId)
                .putExtra(X_TITLE, it.title).putExtra(X_YEAR, it.year).putExtra(X_THUMB, it.thumb)
                .putExtra(X_BACKDROP, it.backdrop).putExtra(X_RATING, it.rating).putExtra(X_VOTES, it.votes)
                .putExtra(X_DESC, it.description).putExtra(X_GENRES, it.genres).putExtra(X_RANK, it.rank)
                .putExtra(X_SOURCE, it.source));
    }

    /** YouTube videos (free movies, trailers) open in the YouTube app, or SmartTube / a browser. */
    static void openYouTube(Context c, String videoId) {
        Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + videoId)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(new Intent(v).setPackage("com.google.android.youtube.tv"));
            return;
        } catch (Exception ignored) { }
        try {
            c.startActivity(v);
        } catch (Exception e) {
            Toast.makeText(c, "Install YouTube (or SmartTube) to watch this", Toast.LENGTH_LONG).show();
        }
    }

    static String serviceName(String service) {
        return "apple".equals(service) ? "Apple TV+" : "youtube".equals(service) ? "YouTube" : "Netflix";
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Intent in = getIntent();
        item.kind = in.getIntExtra(X_KIND, MediaItem.MOVIE);
        item.service = str(in.getStringExtra(X_SERVICE));
        item.tmdbId = in.getIntExtra(X_TMDB, 0);
        item.title = str(in.getStringExtra(X_TITLE));
        item.year = str(in.getStringExtra(X_YEAR));
        item.thumb = str(in.getStringExtra(X_THUMB));
        item.backdrop = str(in.getStringExtra(X_BACKDROP));
        item.rating = in.getDoubleExtra(X_RATING, 0);
        item.votes = in.getIntExtra(X_VOTES, 0);
        item.description = str(in.getStringExtra(X_DESC));
        item.genres = str(in.getStringExtra(X_GENRES));
        item.rank = in.getIntExtra(X_RANK, 0);
        item.source = str(in.getStringExtra(X_SOURCE));
        if (item.title.length() == 0) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        final Backdrop backdrop = new Backdrop(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        String big = item.backdrop.replace("/w780/", "/w1280/");
        if (big.length() > 0) Images.load(this, big, 1280, new Images.Target() {
            @Override public void onImage(String url, Bitmap bm) { backdrop.set(bm); }
        });

        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setPadding(Ui.dp(56), Ui.dp(44), Ui.dp(56), Ui.dp(30));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        String kick = serviceName(item.service).toUpperCase(Locale.US) + " · " + (item.kind == MediaItem.SERIES ? "SERIES" : "MOVIE")
                + (item.rank > 0 ? " · TOP 10 #" + item.rank : "");
        TextView kicker = Ui.text(this, kick, 12, Ui.ACCENT2, Ui.bold);
        kicker.setLetterSpacing(0.18f);
        left.addView(kicker);
        TextView t = Ui.text(this, item.title, 40, Ui.TEXT, Ui.bold);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(12), 0, 0));
        meta = Ui.text(this, metaLine(), 15, Ui.TEXT_DIM, Ui.medium);
        left.addView(meta, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(10), 0, 0));

        rating = Ui.text(this, "", 15, Ui.TEXT, Ui.medium);
        left.addView(rating, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(16), 0, 0));
        showRating(item.rating, item.votes);

        description = Ui.text(this, item.description, 15, Ui.TEXT_DIM, Ui.regular);
        description.setMaxLines(6);
        description.setEllipsize(TextUtils.TruncateAt.END);
        description.setLineSpacing(Ui.dp(4), 1f);
        left.addView(description, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(14), 0, 0));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        Pill openApp = new Pill(this, "play", "Open in " + serviceName(item.service), true);
        trailer = new Pill(this, "film", "Trailer", false);
        trailer.setVisibility(View.GONE);
        Pill back = new Pill(this, "back", "Back", false);
        buttons.addView(openApp);
        buttons.addView(trailer, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        buttons.addView(back, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        left.addView(buttons, Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(22), 0, 0));
        status = Ui.text(this, "", 13, Ui.TEXT_MUTED, Ui.regular);
        left.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(12), 0, 0));
        TextView credit = Ui.text(this, item.rank > 0 ? item.source + " · ratings: " + (MediaRepo.hasKey(this) ? "TMDB" : "TVmaze")
                : "Ratings & details: TMDB · where to watch: JustWatch", 11, Ui.TEXT_MUTED, Ui.regular);
        left.addView(credit, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, 0));
        row.addView(left, Ui.lp(0, Ui.MATCH));
        ((LinearLayout.LayoutParams) left.getLayoutParams()).weight = 1.2f;

        FrameLayout right = new FrameLayout(this);
        MediaItem poster = new MediaItem();
        poster.kind = item.kind;
        poster.title = item.title;
        poster.thumb = item.thumb;
        MediaCard pc = new MediaCard(this, poster, "details", Ui.dp(230), Ui.dp(345));
        pc.setFocusable(false);
        pc.setElevation(Ui.dp(16));
        right.addView(pc, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        row.addView(right, Ui.lp(0, Ui.MATCH, Ui.dp(36), 0, 0, 0));
        ((LinearLayout.LayoutParams) right.getLayoutParams()).weight = 0.8f;
        root.addView(row, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        setContentView(root);

        openApp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openService(); }
        });
        trailer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (details != null && details.trailerKey.length() > 0) openYouTube(DetailsActivity.this, details.trailerKey); }
        });
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        openApp.requestFocus();

        if (item.tmdbId > 0 && MediaRepo.hasKey(this)) {
            status.setText("Loading details…");
            MediaRepo.loadDetails(this, item, new MediaRepo.Callback<MediaDetails>() {
                @Override public void done(MediaDetails d, String error) {
                    if (isDestroyed()) return;
                    status.setText(d == null ? "Details unavailable right now (" + error + ")" : "");
                    if (d == null) return;
                    details = d;
                    if (d.genres.length() > 0) item.genres = d.genres;
                    meta.setText(metaLine() + (d.runtime.length() > 0 ? "  ·  " + d.runtime : ""));
                    if (d.rating > 0) showRating(d.rating, d.votes);
                    String text = d.overview.length() > 0 ? d.overview : item.description;
                    if (d.tagline.length() > 0) text = "“" + d.tagline + "”\n" + text;
                    description.setText(text);
                    if (d.trailerKey.length() > 0) trailer.setVisibility(View.VISIBLE);
                }
            });
        } else if (!MediaRepo.hasKey(this) && item.description.length() == 0) {
            description.setText("Add your free TMDB key (Settings › Movies & Series) to see the poster, rating, story and trailer here.");
        }
    }

    private static String str(String s) { return s == null ? "" : s; }

    private String metaLine() {
        StringBuilder b = new StringBuilder();
        if (item.year.length() > 0) b.append(item.year);
        if (item.genres.length() > 0) b.append(b.length() > 0 ? "  ·  " : "").append(item.genres);
        return b.toString();
    }

    private void showRating(double r, int votes) {
        if (r <= 0) { rating.setVisibility(View.GONE); return; }
        rating.setVisibility(View.VISIBLE);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        String star = String.format(Locale.US, "★ %.1f", r);
        sb.append(star);
        sb.setSpan(new android.text.style.ForegroundColorSpan(Ui.WARN), 0, 1, 0);
        sb.setSpan(new android.text.style.AbsoluteSizeSpan(Ui.dp(26)), 0, star.length(), 0);
        sb.append(String.format(Locale.US, "  / 10%s", votes > 0 ? String.format(Locale.US, "   ·   %,d votes", votes) : ""));
        rating.setText(sb);
    }

    private void openService() { openInService(this, item, details); }

    static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    /** Opens the exact title when its Netflix / Apple TV ID is known, otherwise the app itself. */
    static void openInService(Context c, MediaItem item, MediaDetails details) {
        boolean apple = "apple".equals(item.service);
        String pkg = apple ? APPLE_TV : installed(c, NETFLIX_TV) ? NETFLIX_TV : NETFLIX_PHONE;
        String name = serviceName(item.service);
        if (!installed(c, pkg)) {
            Toast.makeText(c, (apple ? "Apple TV" : "Netflix") + " isn't installed on this box — install it from Google Play.", Toast.LENGTH_LONG).show();
            return;
        }
        String deep = null;
        if (details != null) {
            if (!apple && details.netflixId.length() > 0) deep = "https://www.netflix.com/title/" + details.netflixId;
            if (apple && details.appleTvId.length() > 0 && item.kind == MediaItem.MOVIE) deep = "https://tv.apple.com/movie/" + details.appleTvId;
        }
        if (deep != null) {
            try {
                Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse(deep)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (!apple) v.putExtra("source", "30"); // Netflix's TV app expects this extra for deep links
                c.startActivity(v);
                return;
            } catch (Exception ignored) {
                // fall through to opening the app
            }
        }
        PackageManager pm = c.getPackageManager();
        Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) { Toast.makeText(c, "Couldn't open " + name, Toast.LENGTH_SHORT).show(); return; }
        c.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Toast.makeText(c, "In " + name + ", search for “" + item.title + "”", Toast.LENGTH_LONG).show();
    }

    /** Full-screen backdrop, darkened toward the text side and the bottom. */
    static final class Backdrop extends View {
        private Bitmap bmp;
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint left = new Paint(), bottom = new Paint();
        private final Rect src = new Rect(), dst = new Rect();

        Backdrop(Context c) { super(c); pic.setAlpha(170); }

        void set(Bitmap b) { bmp = b; invalidate(); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            left.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xF20A0E19, 0xB30A0E19, 0x260A0E19}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            bottom.setShader(new LinearGradient(0, h * 0.5f, 0, h, 0x000A0E19, 0xE60A0E19, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (bmp != null) {
                MediaCard.centerCrop(bmp, w, h, src);
                dst.set(0, 0, w, h);
                c.drawBitmap(bmp, src, dst, pic);
            }
            c.drawRect(0, 0, w, h, left);
            c.drawRect(0, 0, w, h, bottom);
        }
    }
}
