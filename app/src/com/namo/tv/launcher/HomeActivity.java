package com.namo.tv.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * NAMO TV home screen with three tabs:
 *   Home   — featured section + exactly two rows of apps (My Apps, All Apps)
 *   Movies — Netflix Top 10, popular / top-rated Netflix and Apple TV+ movies with ratings, free YouTube movies
 *   Series — Netflix Top 10, popular / top-rated Netflix and Apple TV+ series with ratings
 * Behind everything runs the Liquid 3D live background (or a static wallpaper).
 */
public final class HomeActivity extends Activity implements VScroll.FocusListener, HeroView.Host, LiveBackground.Listener {
    private static final int[][] CARD_SIZES = {{128, 72}, {152, 86}, {184, 104}};
    static final String TAB_HOME = "home", TAB_MOVIES = "movies", TAB_SERIES = "series";

    private AppRepo repo;
    private SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<AppEntry> apps = new ArrayList<>();
    private boolean loaded;
    private int loadGen, tabGen;

    private FrameLayout root;
    private LiveBackground live;
    private View liveScrim;
    private VScroll scroll;
    private LinearLayout page, rowsBox;
    private HeroView hero;
    private TextView clock, date;
    private Pill netPill;
    private final Map<String, Pill> tabs = new LinkedHashMap<>();
    private String tab = TAB_HOME;
    private final Map<String, Strip> strips = new HashMap<>();
    private String recentSignature = "";
    private String appliedBackground;
    private int appliedRev = -1;
    private String appliedMedia = "";
    private boolean resumed, homeDirty;
    private Dialog dialog;
    private int cardW, cardH;
    private ConnectivityManager.NetworkCallback netCb;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        repo = new AppRepo(this);
        sp = repo.sp;
        root = new FrameLayout(this);
        buildPage();
        root.addView(scroll, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        setContentView(root);
        applyBackground();
        registerReceivers();
        reloadApps();
        preloadMedia();
        hero.focusOpen();
    }

    // ------------------------------------------------------------------ background

    private boolean liveWanted() { return "live".equals(sp.getString("wallpaper", "live")); }

    private void applyBackground() {
        String pref = sp.getString("wallpaper", "live");
        if (pref.equals(appliedBackground)) return;
        appliedBackground = pref;
        if (liveWanted()) {
            if (live == null) {
                live = new LiveBackground(this, this);
                liveScrim = new View(this);
                liveScrim.setBackground(new Ui.Scrim());
                root.addView(live, 0, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
                root.addView(liveScrim, 1, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            }
            getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
            if (resumed) live.setVisible(true);
        } else {
            removeLive();
            Point size = new Point();
            getWindowManager().getDefaultDisplay().getRealSize(size);
            Bitmap bmp = Wallpapers.load(this, pref, Math.max(640, size.x / 2), Math.max(360, size.y / 2));
            getWindow().setBackgroundDrawable(Wallpapers.windowBackground(this, bmp));
        }
    }

    private void removeLive() {
        if (live == null) return;
        live.setVisible(false);
        root.removeView(live);
        root.removeView(liveScrim);
        live = null;
        liveScrim = null;
    }

    @Override public void onLiveBackgroundFailed() {
        // the GPU refused the shader: fall back to the matching static wallpaper and remember it
        sp.edit().putString("wallpaper", Wallpapers.DEFAULT).apply();
        applyBackground();
    }

    /** Freeze the live background while the air mouse moves, so the cursor always gets the GPU first. */
    @Override public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (live != null && ev.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) live.pointerMoved();
        return super.dispatchGenericMotionEvent(ev);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (live != null && ev.isFromSource(InputDevice.SOURCE_MOUSE)) live.pointerMoved();
        return super.dispatchTouchEvent(ev);
    }

    // ------------------------------------------------------------------ layout

    private void buildPage() {
        scroll = new VScroll(this);
        scroll.listener = this;
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setClipToPadding(false);
        page.setPadding(0, Ui.dp(26), 0, Ui.dp(56));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false);
        top.setPadding(Ui.dp(48), 0, Ui.dp(48), 0);
        top.addView(new LogoView(this));
        String[][] tabDefs = {{TAB_HOME, "home", "Home"}, {TAB_MOVIES, "film", "Movies"}, {TAB_SERIES, "tv", "Series"}};
        for (int i = 0; i < tabDefs.length; i++) {
            final String id = tabDefs[i][0];
            Pill p = new Pill(this, tabDefs[i][1], tabDefs[i][2], false);
            p.setId(View.generateViewId());
            p.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) selectTab(id); }
            });
            p.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { hero.focusOpen(); }
            });
            top.addView(p, Ui.lp(Ui.WRAP, Ui.WRAP, i == 0 ? Ui.dp(28) : Ui.dp(10), 0, 0, 0));
            tabs.put(id, p);
        }
        top.addView(Ui.spacer(this));
        Pill search = new Pill(this, "search", null, false);
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(""); }
        });
        netPill = new Pill(this, "wifi", "Network", false);
        netPill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Launch.system(HomeActivity.this, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS);
            }
        });
        Pill settings = new Pill(this, "settings", null, false);
        settings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSettingsCenter(null); }
        });
        top.addView(search);
        top.addView(netPill, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(10), 0, 0, 0));
        top.addView(settings, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(10), 0, 0, 0));
        LinearLayout time = new LinearLayout(this);
        time.setOrientation(LinearLayout.VERTICAL);
        time.setGravity(Gravity.END);
        clock = Ui.text(this, "", 30, Ui.TEXT, Ui.light);
        date = Ui.text(this, "", 12, Ui.TEXT_DIM, Ui.medium);
        date.setLetterSpacing(0.08f);
        time.addView(clock);
        time.addView(date, Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(4), 0, 0));
        top.addView(time, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(24), 0, 0, 0));
        page.addView(top, Ui.lp(Ui.MATCH, Ui.WRAP));

        hero = new HeroView(this, this);
        page.addView(hero, Ui.lp(Ui.MATCH, Ui.dp(236), Ui.dp(48), Ui.dp(22), Ui.dp(48), 0));

        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        rowsBox.setClipChildren(false);
        rowsBox.setClipToPadding(false);
        page.addView(rowsBox, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(18), 0, 0));
        rowsBox.addView(Ui.text(this, "Loading your apps…", 15, Ui.TEXT_DIM, Ui.medium), Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(48), Ui.dp(10), 0, 0));

        scroll.addView(page, new ViewGroup.LayoutParams(Ui.MATCH, Ui.WRAP));
        markTabs();
    }

    private void markTabs() {
        for (Map.Entry<String, Pill> e : tabs.entrySet()) e.getValue().setSelectedItem(e.getKey().equals(tab));
        Pill cur = tabs.get(tab);
        if (cur != null) hero.setUpTarget(cur.getId());
    }

    private void selectTab(String id) {
        if (id.equals(tab)) return;
        tab = id;
        markTabs();
        scroll.smoothScrollTo(0, 0);
        buildContent();
    }

    private void readCardSize() {
        int idx = Math.max(0, Math.min(2, sp.getInt("card_size", 1)));
        cardW = Ui.dp(CARD_SIZES[idx][0]);
        cardH = Ui.dp(CARD_SIZES[idx][1]);
    }

    /** Rebuilds the hero and rows of the current tab. */
    private void buildContent() {
        tabGen++;
        View f = getCurrentFocus();
        String keepRow = null, keepPkg = null;
        if (f instanceof AppCard) { keepRow = ((AppCard) f).rowId; keepPkg = ((AppCard) f).app.pkg; }
        readCardSize();
        rowsBox.removeAllViews();
        strips.clear();
        hero.rotateEnabled = sp.getBoolean("hero_rotate", true);
        if (TAB_MOVIES.equals(tab)) buildMediaTab(MediaRepo.MOVIE_ROWS);
        else if (TAB_SERIES.equals(tab)) buildMediaTab(MediaRepo.SERIES_ROWS);
        else buildHomeTab();
        appliedRev = repo.rev();
        appliedMedia = MediaRepo.signature(this);
        if (keepPkg != null && !restoreFocus(keepRow, keepPkg)) hero.focusOpen();
        if (getCurrentFocus() == null) hero.focusOpen();
    }

    // ------------------------------------------------------------------ Home tab: two app rows

    private void buildHomeTab() {
        homeDirty = false;
        Set<String> hidden = repo.hidden();
        final Map<String, AppEntry> byPkg = new HashMap<>();
        List<AppEntry> visible = new ArrayList<>();
        for (AppEntry a : apps) if (!hidden.contains(a.pkg)) { visible.add(a); byPkg.put(a.pkg, a); }

        List<AppEntry> mine = new ArrayList<>();
        for (String p : repo.favorites()) if (byPkg.containsKey(p)) mine.add(byPkg.get(p));
        List<AppEntry> rec = repo.recents(visible, 12);
        recentSignature = signature(rec);
        if (mine.size() < 4) for (AppEntry a : rec) { if (mine.size() >= 8) break; if (!mine.contains(a)) mine.add(a); }

        // All Apps: everything else, grouped the way categories are ordered (yours first), then A–Z
        final List<String> order = new ArrayList<>(repo.customCategories());
        order.addAll(Arrays.asList(AppRepo.BUILTIN));
        final Map<String, String> cat = new HashMap<>();
        List<AppEntry> rest = new ArrayList<>();
        for (AppEntry a : visible) if (!mine.contains(a)) { rest.add(a); cat.put(a.pkg, repo.category(a)); }
        Collections.sort(rest, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry x, AppEntry y) {
                int c = Integer.compare(rank(order, cat.get(x.pkg)), rank(order, cat.get(y.pkg)));
                return c != 0 ? c : x.label.compareToIgnoreCase(y.label);
            }
        });
        addAppRow("my", "My Apps", "star_fill", mine);
        addAppRow("all", "All Apps", "apps", rest);
        hero.setItems(homeHeroItems(mine));
    }

    private static int rank(List<String> order, String c) {
        int i = order.indexOf(c);
        return i < 0 ? order.size() : i;
    }

    private List<HeroView.Item> homeHeroItems(List<AppEntry> mine) {
        List<HeroView.Item> out = new ArrayList<>();
        List<MediaItem> featured = new ArrayList<>();
        addFirst(featured, MediaRepo.cachedRow("nf_top10_films"), 2);
        addFirst(featured, MediaRepo.cachedRow("nf_top10_tv"), 1);
        addFirst(featured, MediaRepo.cachedRow("youtube"), 1);
        int a = 0, m = 0;
        while (out.size() < 6 && (a < Math.min(3, mine.size()) || m < featured.size())) {
            if (m < featured.size()) { out.add(mediaItem(featured.get(m++))); }
            if (a < Math.min(3, mine.size())) {
                AppEntry e = mine.get(a++);
                out.add(new HeroView.Item(e, ("Featured · " + AppRepo.title(repo.category(e))).toUpperCase(Locale.getDefault()),
                        "One of your apps — ready when you are."));
            }
        }
        return out;
    }

    private static void addFirst(List<MediaItem> to, List<MediaItem> from, int n) {
        if (from != null) for (int i = 0; i < from.size() && i < n; i++) to.add(from.get(i));
    }

    private HeroView.Item mediaItem(MediaItem m) {
        if (m.kind == MediaItem.YOUTUBE) {
            return new HeroView.Item(m, "FREE MOVIE · YOUTUBE · " + m.source.toUpperCase(Locale.US),
                    m.description.length() > 0 ? firstLine(m.description) : "Free to watch on YouTube.");
        }
        StringBuilder k = new StringBuilder(DetailsActivity.serviceName(m.service).toUpperCase(Locale.US));
        k.append(m.kind == MediaItem.SERIES ? " · SERIES" : " · MOVIE");
        if (m.rank > 0) k.append(" · TOP 10 #").append(m.rank);
        StringBuilder r = new StringBuilder();
        if (m.rating > 0) r.append(m.ratingText()).append("/10");
        if (m.year.length() > 0) r.append(r.length() > 0 ? "  ·  " : "").append(m.year);
        if (m.genres.length() > 0) r.append(r.length() > 0 ? "  ·  " : "").append(m.genres);
        if (m.description.length() > 0) r.append(r.length() > 0 ? "\n" : "").append(firstLine(m.description));
        else if (m.rank > 0) r.append(r.length() > 0 ? "\n" : "").append("Trending on Netflix this week.");
        return new HeroView.Item(m, k.toString(), r.toString());
    }

    private static String firstLine(String s) {
        int n = s.indexOf('\n');
        String l = n > 0 ? s.substring(0, n) : s;
        return l.length() > 140 ? l.substring(0, 140) + "…" : l;
    }

    private static String signature(List<AppEntry> l) {
        StringBuilder b = new StringBuilder();
        for (AppEntry a : l) b.append(a.pkg).append(',');
        return b.toString();
    }

    private boolean restoreFocus(String rowId, String pkg) {
        Strip s = strips.get(rowId);
        if (s == null) return false;
        for (int i = 0; i < s.inner.getChildCount(); i++) {
            View v = s.inner.getChildAt(i);
            if (v instanceof CardCell && ((CardCell) v).card.app.pkg.equals(pkg)) return ((CardCell) v).card.requestFocus();
        }
        return false;
    }

    private LinearLayout rowShell(String icon, String title, String subtitle, int iconColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setTag("row");
        row.setClipChildren(false);
        row.setClipToPadding(false);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(48), 0, Ui.dp(48), 0);
        head.addView(new IconView(this, icon, iconColor, Ui.dp(18)));
        head.addView(Ui.text(this, title, 17, Ui.TEXT, Ui.medium), Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(10), 0, 0, 0));
        if (subtitle != null) {
            TextView sub = Ui.text(this, subtitle, 13, Ui.TEXT_MUTED, Ui.medium);
            sub.setTag("subtitle");
            head.addView(sub, Ui.lp(Ui.WRAP, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        }
        row.addView(head);
        rowsBox.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, 0));
        return row;
    }

    private Strip strip(LinearLayout row, int keyline) {
        Strip s = new Strip(this);
        s.keyline = keyline;
        s.setPadding(Ui.dp(48), Ui.dp(14), Ui.dp(48), Ui.dp(20));
        row.addView(s, Ui.lp(Ui.MATCH, Ui.WRAP));
        return s;
    }

    private void addAppRow(final String id, String title, String icon, List<AppEntry> list) {
        if (list == null || list.isEmpty()) return;
        LinearLayout row = rowShell(icon, title, String.valueOf(list.size()), "my".equals(id) ? Ui.WARN : Ui.TEXT_DIM);
        int gap = Ui.dp(20);
        Strip s = strip(row, cardW + gap);
        for (int i = 0; i < list.size(); i++) {
            final AppEntry a = list.get(i);
            CardCell cell = new CardCell(this, a, id, cardW, cardH, s);
            final AppCard card = cell.card;
            card.setId(View.generateViewId());
            if (i == 0) card.setNextFocusLeftId(card.getId());
            if (i == list.size() - 1) card.setNextFocusRightId(card.getId());
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { Launch.open(HomeActivity.this, repo, a, v); }
            });
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { showAppOptions(a); return true; }
            });
            s.inner.addView(cell, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, i == list.size() - 1 ? 0 : gap, 0));
        }
        strips.put(id, s);
    }

    // ------------------------------------------------------------------ Movies / Series tabs

    private void buildMediaTab(MediaRepo.Row[] rows) {
        List<HeroView.Item> heroItems = new ArrayList<>();
        boolean keyless = !MediaRepo.hasKey(this), keyCard = false;
        for (MediaRepo.Row r : rows) {
            if (keyless && r.needsKey()) {
                // Full Netflix / Apple TV+ lists need the user's free TMDB key: one setup card instead of empty rows
                if (!keyCard) addKeySetupRow(TAB_SERIES.equals(tab));
                keyCard = true;
                continue;
            }
            List<MediaItem> have = MediaRepo.cachedRow(r.id);
            if (have != null) for (int i = 0; i < have.size() && i < 2; i++) heroItems.add(mediaItem(have.get(i)));
            addMediaRow(r);
        }
        hero.setItems(heroItems);
    }

    private static String rowIcon(MediaRepo.Row r) {
        return r.kind == MediaItem.YOUTUBE ? "play" : r.source.equals("top10") ? "star_fill" : r.kind == MediaItem.SERIES ? "tv" : "film";
    }

    private String rowSubtitle(MediaRepo.Row r) {
        if (!r.needsKey()) return r.subtitle;
        String used = MediaRepo.regionUsed.get(r.id);
        String code = used != null ? used : MediaRepo.region(this);
        String name = code;
        for (String[] reg : MediaRepo.REGIONS) if (reg[0].equals(code)) name = reg[1];
        return r.subtitle + " · " + name + (used != null && !used.equals(MediaRepo.region(this)) ? " catalogue (none listed for your country)" : "");
    }

    /** Explains, on the TV, how to unlock the full Netflix / Apple TV+ lists with a free TMDB key. */
    private void addKeySetupRow(boolean series) {
        LinearLayout row = rowShell("star", series ? "More Netflix & Apple TV+ series" : "More Netflix & Apple TV+ movies",
                "popular · top rated · ratings for your country", Ui.WARN);
        Strip s = strip(row, Ui.dp(620));
        strips.put("tmdb_setup", s);
        RowMessage msg = new RowMessage(this, "Add a free TMDB key to unlock these lists",
                "themoviedb.org → free account → Settings › API → copy the key.\nThen enter it in Settings › Movies & Series, or on your computer:  bash namo.sh tmdb YOUR_KEY",
                Ui.dp(600), Ui.dp(150));
        s.inner.addView(msg, Ui.lp(Ui.WRAP, Ui.dp(150), 0, 0, Ui.dp(20), 0));
        Pill go = new Pill(this, "settings", "Enter key", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSettingsCenter("media"); }
        });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(go);
        s.inner.addView(wrap, Ui.lp(Ui.WRAP, Ui.dp(150)));
    }

    private void addMediaRow(final MediaRepo.Row r) {
        LinearLayout row = rowShell(rowIcon(r), r.title, rowSubtitle(r), r.source.equals("top10") ? Ui.BAD : Ui.ACCENT2);
        final TextView subtitle = (TextView) row.findViewWithTag("subtitle");
        final boolean wide = r.kind == MediaItem.YOUTUBE;
        final int w = wide ? Ui.dp(208) : Ui.dp(120), h = wide ? Ui.dp(117) : Ui.dp(180);
        final Strip s = strip(row, w + Ui.dp(20));
        strips.put(r.id, s);
        List<MediaItem> have = MediaRepo.cachedRow(r.id);
        if (have != null) { fillMedia(s, r, have, w, h); return; }
        for (int i = 0; i < 5; i++) s.inner.addView(new RowMessage(this, i == 0 ? "Loading…" : "", null, w, h), Ui.lp(w, h, 0, 0, Ui.dp(20), 0));
        final int gen = tabGen;
        MediaRepo.loadRow(this, r, new MediaRepo.Callback<List<MediaItem>>() {
            @Override public void done(List<MediaItem> list, String error) {
                if (isDestroyed() || gen != tabGen) return;
                if (list.isEmpty()) { showRowError(s, r, error, w, h); return; }
                if (subtitle != null) subtitle.setText(rowSubtitle(r));
                boolean focusInside = s.findFocus() != null;
                fillMedia(s, r, list, w, h);
                if (focusInside && s.inner.getChildCount() > 0) ((MediaCell) s.inner.getChildAt(0)).card.requestFocus();
                if (hero.isEmpty() || !hero.hasFocus()) refreshMediaHero();
            }
        });
    }

    private void refreshMediaHero() {
        if (TAB_HOME.equals(tab)) return;
        MediaRepo.Row[] rows = TAB_MOVIES.equals(tab) ? MediaRepo.MOVIE_ROWS : MediaRepo.SERIES_ROWS;
        List<HeroView.Item> items = new ArrayList<>();
        for (MediaRepo.Row r : rows) {
            List<MediaItem> have = MediaRepo.cachedRow(r.id);
            if (have != null) for (int i = 0; i < have.size() && i < 2; i++) items.add(mediaItem(have.get(i)));
        }
        if (!items.isEmpty()) hero.setItems(items);
    }

    private void fillMedia(Strip s, MediaRepo.Row r, List<MediaItem> list, int w, int h) {
        s.inner.removeAllViews();
        for (int i = 0; i < list.size(); i++) {
            final MediaItem m = list.get(i);
            MediaCell cell = new MediaCell(this, m, r.id, w, h, s);
            MediaCard card = cell.card;
            card.setId(View.generateViewId());
            if (i == 0) card.setNextFocusLeftId(card.getId());
            if (i == list.size() - 1) card.setNextFocusRightId(card.getId());
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { DetailsActivity.open(HomeActivity.this, m); }
            });
            s.inner.addView(cell, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, i == list.size() - 1 ? 0 : Ui.dp(20), 0));
        }
    }

    private void showRowError(final Strip s, final MediaRepo.Row r, String error, final int w, final int h) {
        s.inner.removeAllViews();
        boolean key = MediaRepo.NEEDS_KEY.equals(error) || (error != null && error.contains("401"));
        RowMessage msg = new RowMessage(this, key ? "TMDB key needed for " + r.title : "Couldn't load " + r.title,
                key ? "Settings › Movies & Series" : error == null ? "Nothing listed right now" : "Check the internet connection · " + error,
                Math.max(w * 2, Ui.dp(300)), h);
        s.inner.addView(msg, Ui.lp(Ui.WRAP, h, 0, 0, Ui.dp(20), 0));
        Pill retry = new Pill(this, key ? "settings" : "restore", key ? "Check key" : "Try again", true);
        final boolean toSettings = key;
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (toSettings) { openSettingsCenter("media"); return; }
                if (!r.id.equals(rowIdOf(s))) return;
                buildContent();
            }
        });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(retry);
        s.inner.addView(wrap, Ui.lp(Ui.WRAP, h));
    }

    private String rowIdOf(Strip s) {
        for (Map.Entry<String, Strip> e : strips.entrySet()) if (e.getValue() == s) return e.getKey();
        return "";
    }

    /** Warms the movie and series caches in the background so the tabs open instantly. */
    private void preloadMedia() {
        List<MediaRepo.Row> all = new ArrayList<>(Arrays.asList(MediaRepo.MOVIE_ROWS));
        all.addAll(Arrays.asList(MediaRepo.SERIES_ROWS));
        boolean keyless = !MediaRepo.hasKey(this);
        for (final MediaRepo.Row r : all) {
            if (keyless && r.needsKey()) continue;
            MediaRepo.loadRow(this, r, new MediaRepo.Callback<List<MediaItem>>() {
                @Override public void done(List<MediaItem> list, String error) {
                    if (isDestroyed() || list.isEmpty()) return;
                    if (TAB_HOME.equals(tab) && loaded && !hero.hasFocus()
                            && ("nf_top10_films".equals(r.id) || "nf_top10_tv".equals(r.id) || "youtube".equals(r.id))) {
                        hero.setItems(homeHeroItems(currentMyApps()));
                    }
                }
            });
        }
    }

    private List<AppEntry> currentMyApps() {
        List<AppEntry> mine = new ArrayList<>();
        Strip s = strips.get("my");
        if (s != null) for (int i = 0; i < s.inner.getChildCount(); i++) {
            View v = s.inner.getChildAt(i);
            if (v instanceof CardCell) mine.add(((CardCell) v).card.app);
        }
        return mine;
    }

    // ------------------------------------------------------------------ data

    private void reloadApps() {
        final int gen = ++loadGen;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<AppEntry> list = repo.load();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (gen != loadGen || isDestroyed()) return;
                        apps = list;
                        loaded = true;
                        repo.seedFavoritesIfNeeded(list);
                        if (TAB_HOME.equals(tab)) buildContent(); else homeDirty = true;
                    }
                });
            }
        }, "namo-apps").start();
    }

    private void updateClock() {
        boolean h24 = sp.getBoolean("clock24", DateFormat.is24HourFormat(this));
        Date now = new Date();
        clock.setText(new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", Locale.getDefault()).format(now));
        date.setText(new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now).toUpperCase(Locale.getDefault()));
    }

    private void updateNet() {
        SysInfo.Net n = SysInfo.net(this);
        netPill.setText(n.shortLabel());
        netPill.setIcon(!n.connected ? "offline" : "Ethernet".equals(n.type) ? "ethernet" : "wifi");
    }

    // ------------------------------------------------------------------ actions

    private void openSettingsCenter(String section) {
        Intent i = new Intent(this, SettingsActivity.class);
        if (section != null) i.putExtra(SettingsActivity.EXTRA_SECTION, section);
        startActivity(i);
    }

    private void openSearch(String initial) {
        if (!loaded) return;
        dismissDialog();
        readCardSize();
        dialog = Dialogs.search(this, repo, apps, initial, cardW, cardH, rebuild);
    }

    private final Runnable rebuild = new Runnable() {
        @Override public void run() {
            if (!loaded) return;
            if (TAB_HOME.equals(tab)) buildContent(); else homeDirty = true;
        }
    };

    private void dismissDialog() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
    }

    private void showAppOptions(AppEntry a) {
        dismissDialog();
        dialog = Dialogs.appOptions(this, repo, a, rebuild);
    }

    @Override public void open(HeroView.Item it, View from) {
        if (it.app != null) { Launch.open(this, repo, it.app, from); return; }
        DetailsActivity.open(this, it.media); // YouTube items go straight to the YouTube app
    }

    @Override public void second(HeroView.Item it) {
        if (it.app != null) {
            repo.toggleFav(it.app.pkg);
            if (TAB_HOME.equals(tab)) {
                buildContent();
                hero.keep(it);
            }
        } else if (it.media != null && it.media.kind != MediaItem.YOUTUBE) {
            DetailsActivity.openInService(this, it.media, null);
        }
    }

    @Override public void options(HeroView.Item it) { if (it.app != null) showAppOptions(it.app); }

    @Override public boolean isFav(AppEntry a) { return repo.isFav(a.pkg); }

    @Override public void onFocusMoved(View focused) {
        View row = HeroView.rowOf(focused, page);
        int target = 0;
        if (row != null) {
            int top = rowsBox.getTop() + row.getTop();
            int bottom = rowsBox.getTop() + row.getBottom();
            target = bottom + Ui.dp(16) <= scroll.getHeight() ? 0 : top - Ui.dp(64);
        }
        int max = Math.max(0, page.getHeight() - scroll.getHeight());
        target = Math.max(0, Math.min(target, max));
        if (target != scroll.getScrollY()) scroll.smoothScrollTo(0, target);
    }

    // ------------------------------------------------------------------ lifecycle & keys

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyBackground();
        if (live != null) live.setVisible(true);
        updateClock();
        updateNet();
        if (loaded && TAB_HOME.equals(tab)) {
            if (homeDirty || repo.rev() != appliedRev || sp.getInt("card_size", 1) != sizeIndex()) buildContent();
            else if (!signature(repo.recents(visibleApps(), 12)).equals(recentSignature)) buildContent();
        } else if (loaded && repo.rev() != appliedRev) {
            homeDirty = true;
        }
        if (loaded && !TAB_HOME.equals(tab) && !MediaRepo.signature(this).equals(appliedMedia)) {
            buildContent(); // key, country, language or family filter changed in Settings
            preloadMedia();
        }
        hero.start();
    }

    private int sizeIndex() {
        for (int i = 0; i < CARD_SIZES.length; i++) if (Ui.dp(CARD_SIZES[i][0]) == cardW) return i;
        return 1;
    }

    private List<AppEntry> visibleApps() {
        Set<String> hidden = repo.hidden();
        List<AppEntry> v = new ArrayList<>();
        for (AppEntry a : apps) if (!hidden.contains(a.pkg)) v.add(a);
        return v;
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        if (live != null) live.setVisible(false);
        hero.stop();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        boolean home = intent != null && intent.hasCategory(Intent.CATEGORY_HOME);
        if (home) dismissDialog();
        if (home && resumed) {
            if (!TAB_HOME.equals(tab)) { selectTab(TAB_HOME); tabs.get(TAB_HOME).requestFocus(); }
            goTop();
        }
    }

    private void goTop() {
        scroll.smoothScrollTo(0, 0);
        hero.focusOpen();
    }

    @Override public void onBackPressed() {
        // A launcher never closes itself: Back returns to the top, then to the Home tab.
        if (scroll.getScrollY() > 0 || (hero.findFocus() == null && !tabHasFocus())) { goTop(); return; }
        if (!TAB_HOME.equals(tab)) { selectTab(TAB_HOME); tabs.get(TAB_HOME).requestFocus(); return; }
        goTop();
    }

    private boolean tabHasFocus() {
        for (Pill p : tabs.values()) if (p.isFocused()) return true;
        return false;
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            View f = getCurrentFocus();
            if (f instanceof AppCard) { showAppOptions(((AppCard) f).app); return true; }
            if (f != null && hero.findFocus() != null && hero.current() != null && hero.current().app != null) {
                showAppOptions(hero.current().app);
                return true;
            }
            openSettingsCenter(null);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SEARCH) { openSearch(""); return true; }
        if (keyCode == KeyEvent.KEYCODE_SETTINGS) { openSettingsCenter(null); return true; }
        int ch = e.getUnicodeChar();
        if (ch > 0 && Character.isLetterOrDigit(ch) && !e.isCtrlPressed() && !e.isAltPressed()) {
            openSearch(String.valueOf((char) ch));
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    // ------------------------------------------------------------------ system events

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { reloadApps(); }
    };

    private void registerReceivers() {
        IntentFilter t = new IntentFilter();
        t.addAction(Intent.ACTION_TIME_TICK);
        t.addAction(Intent.ACTION_TIME_CHANGED);
        t.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, t);
        IntentFilter p = new IntentFilter();
        p.addAction(Intent.ACTION_PACKAGE_ADDED);
        p.addAction(Intent.ACTION_PACKAGE_REMOVED);
        p.addAction(Intent.ACTION_PACKAGE_CHANGED);
        p.addAction(Intent.ACTION_PACKAGE_REPLACED);
        p.addDataScheme("package");
        registerReceiver(packageReceiver, p);
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            netCb = new ConnectivityManager.NetworkCallback() {
                private void post() { ui.post(new Runnable() { @Override public void run() { updateNet(); } }); }
                @Override public void onAvailable(Network n) { post(); }
                @Override public void onLost(Network n) { post(); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { post(); }
                @Override public void onLinkPropertiesChanged(Network n, LinkProperties l) { post(); }
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder().build(), netCb);
        } catch (Throwable ignored) {
            netCb = null;
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        hero.stop();
        dismissDialog();
        try { unregisterReceiver(timeReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) { }
        if (netCb != null) {
            try { ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); }
            catch (Exception ignored) { }
        }
    }
}
