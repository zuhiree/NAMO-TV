package com.namo.tv.launcher;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Process;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** One launchable app on the box. */
final class AppEntry {
    String pkg, label, autoCat;
    ComponentName comp;
    boolean leanback, system;
    Drawable icon, banner;
    int tint = 0xFF1F2A3D;
}

/**
 * Dynamic app discovery, automatic categories, favourites (pinning), user categories,
 * hidden apps and "recently used" (Android usage stats when granted, else NAMO's own launch log).
 */
final class AppRepo {
    static final String PREFS = "namo";
    static final String[] BUILTIN = {"movies", "music", "games", "internet", "apps", "system"};

    final Context ctx;
    final SharedPreferences sp;
    private final PackageManager pm;

    AppRepo(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        pm = ctx.getPackageManager();
    }

    static String title(String id) {
        switch (id) {
            case "fav": return "Favorites";
            case "recent": return "Recently Used";
            case "movies": return "Movies & TV";
            case "music": return "Music";
            case "games": return "Games";
            case "internet": return "Internet & Browsers";
            case "apps": return "Apps & Tools";
            case "system": return "Settings & System";
            case "device": return "Device";
            default: return id.startsWith("c:") ? id.substring(2) : id;
        }
    }

    static String icon(String id) {
        switch (id) {
            case "fav": return "star_fill";
            case "recent": return "clock";
            case "movies": return "film";
            case "music": return "music";
            case "games": return "game";
            case "internet": return "network";
            case "apps": return "apps";
            case "system": return "settings";
            default: return "folder";
        }
    }

    // ---------------------------------------------------------------- discovery

    /** Blocking: call from a worker thread. */
    List<AppEntry> load() {
        Map<String, AppEntry> byPkg = new LinkedHashMap<>();
        collect(byPkg, Intent.CATEGORY_LEANBACK_LAUNCHER, true);
        collect(byPkg, Intent.CATEGORY_LAUNCHER, false);
        List<AppEntry> out = new ArrayList<>(byPkg.values());
        Collections.sort(out, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) { return a.label.compareToIgnoreCase(b.label); }
        });
        return out;
    }

    /**
     * Custom icons: an image named after the package in Android/data/com.namo.tv.launcher/files/icons
     * (pushed with "bash namo.sh icon <package> <image>") replaces the app's artwork. Wide images
     * (≥ 1.4:1) are used as full-bleed TV banners, square ones as icons.
     */
    private void applyCustomIcon(AppEntry a, java.io.File dir) {
        if (dir == null) return;
        String[] exts = {".png", ".jpg", ".jpeg", ".webp"};
        for (String ext : exts) {
            java.io.File f = new java.io.File(dir, a.pkg + ext);
            if (!f.isFile()) continue;
            try {
                android.graphics.Bitmap b = Wallpapers.decodeFile(f, 640);
                if (b == null) return;
                Drawable d = new android.graphics.drawable.BitmapDrawable(ctx.getResources(), b);
                if (b.getWidth() >= b.getHeight() * 1.4f) {
                    a.banner = d;
                } else {
                    a.icon = d;
                    a.banner = null;
                    a.tint = tintOf(d);
                }
            } catch (Throwable ignored) {
                // unreadable image: keep the app's own artwork
            }
            return;
        }
    }

    private void collect(Map<String, AppEntry> byPkg, String category, boolean leanback) {
        java.io.File iconDir = null;
        try { iconDir = ctx.getExternalFilesDir("icons"); } catch (Throwable ignored) { }
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
        List<ResolveInfo> list;
        try {
            list = pm.queryIntentActivities(i, 0);
        } catch (Exception e) {
            return;
        }
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || byPkg.containsKey(pkg)) continue;
            AppEntry a = new AppEntry();
            a.pkg = pkg;
            a.comp = new ComponentName(pkg, ri.activityInfo.name);
            a.leanback = leanback;
            CharSequence l = ri.loadLabel(pm);
            a.label = l == null ? pkg : l.toString().trim();
            ApplicationInfo ai = ri.activityInfo.applicationInfo;
            a.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            try { a.icon = ri.activityInfo.loadIcon(pm); } catch (Exception ignored) { }
            try { a.banner = ri.activityInfo.loadBanner(pm); } catch (Exception ignored) { }
            a.tint = tintOf(a.icon);
            applyCustomIcon(a, iconDir);
            a.autoCat = autoCategory(ai, pkg, a.label);
            byPkg.put(pkg, a);
        }
    }

    /** Picks the dominant saturated colour of the icon and turns it into a deep card colour. */
    static int tintOf(Drawable d) {
        if (d == null) return 0xFF1F2A3D;
        try {
            Bitmap b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
            copy.setBounds(0, 0, 16, 16);
            copy.draw(c);
            float[] hsv = new float[3];
            float[] weight = new float[12];
            float[][] sum = new float[12][3];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int px = b.getPixel(x, y);
                    if (Color.alpha(px) < 160) continue;
                    Color.colorToHSV(px, hsv);
                    if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue;
                    int bucket = Math.min(11, (int) (hsv[0] / 30f));
                    float w = hsv[1] * hsv[2];
                    weight[bucket] += w;
                    sum[bucket][0] += Color.red(px) * w;
                    sum[bucket][1] += Color.green(px) * w;
                    sum[bucket][2] += Color.blue(px) * w;
                }
            }
            b.recycle();
            int best = -1;
            for (int k = 0; k < 12; k++) if (weight[k] > 0 && (best < 0 || weight[k] > weight[best])) best = k;
            if (best < 0 || weight[best] < 1.5f) return 0xFF1F2A3D;
            int rgb = Color.rgb((int) (sum[best][0] / weight[best]), (int) (sum[best][1] / weight[best]), (int) (sum[best][2] / weight[best]));
            Color.colorToHSV(rgb, hsv);
            hsv[1] = Math.max(0.35f, Math.min(0.85f, hsv[1] * 0.95f));
            hsv[2] = 0.42f;
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return 0xFF1F2A3D;
        }
    }

    private static final String[] GAMES = {"game", "retroarch", "ppsspp", "emulator", "dolphin", "tegrazone", "geforce",
            "steam", "xcloud", "gamehub", "minecraft", "asphalt", "pubg", "roblox", "lemuroid", "duckstation",
            "aethersx2", "mame", "winlator", "moonlight", "chiaki", "playstation.remoteplay"};
    private static final String[] MUSIC = {"spotify", "deezer", "anghami", "soundcloud", "tidal", "music", "radio",
            "podcast", "audio", "shazam", "pandora", "tunein", "iheart"};
    private static final String[] VIDEO = {"kodi", "xbmc", "netflix", "youtube", "vlc", "mxtech", "videoplayer", "video",
            "stremio", "nuvio", "plex", "emby", "jellyfin", "smarttube", "tivimate", "iptv", "perfectplayer",
            "primevideo", "amazon.avod", "disney", "hbo", "hulu", "shahid", "osn", "mbc", "starzplay", "bein",
            "twitch", "dailymotion", "movie", "cinema", "exoplayer", "justplayer", "tvplayer", "xtream", "peacock",
            "paramount", "crunchyroll", "pluto", "tubi", "syncler", "weyd", "flix", "player", "livetv", "watch"};
    private static final String[] INTERNET = {"browser", "chrome", "firefox", "opera", "puffin", "tvbro", "bromite",
            "brave", "duckduckgo", "downloader", "aftvnews", "speedtest", "vpn", "surfshark", "nordvpn",
            "expressvpn", "proton", "telegram", "whatsapp", "messenger", "mail"};
    private static final String[] SYSTEM = {"settings", "filemanager", "file.manager", "files", "explorer", "cleaner",
            "vending", "appstore", "aptoide", "update", "droidlogic", "amlogic", "mbox", "ota", "miracast",
            "airplay", "bluetooth", "wifi", "setup", "packageinstaller", "documentsui", "inputmethod", "keyboard"};

    private static boolean any(String hay, String[] keys) {
        for (String k : keys) if (hay.contains(k)) return true;
        return false;
    }

    static String autoCategory(ApplicationInfo ai, String pkg, String label) {
        int declared = -1;
        try {
            declared = ApplicationInfo.class.getField("category").getInt(ai); // API 26+
        } catch (Throwable ignored) { }
        if (declared == 0 || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return "games";
        if (declared == 1) return "music";
        if (declared == 2) return "movies";
        String hay = (pkg + " " + label).toLowerCase(Locale.ROOT);
        if (any(hay, GAMES)) return "games";
        if (any(hay, MUSIC)) return "music";
        if (any(hay, VIDEO)) return "movies";
        if (any(hay, INTERNET)) return "internet";
        if (any(hay, SYSTEM)) return "system";
        boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        return system ? "system" : "apps";
    }

    // ---------------------------------------------------------------- categories

    String category(AppEntry a) {
        String o = sp.getString("cat:" + a.pkg, null);
        if (o != null && (Arrays.asList(BUILTIN).contains(o) || customCategories().contains(o))) return o;
        return a.autoCat;
    }

    void setCategory(String pkg, String id) {
        SharedPreferences.Editor e = sp.edit();
        if (id == null) e.remove("cat:" + pkg); else e.putString("cat:" + pkg, id);
        e.apply();
        bump();
    }

    /** Custom category ids look like "c:Kids". */
    List<String> customCategories() {
        List<String> out = new ArrayList<>();
        String raw = sp.getString("custom_cats", "");
        for (String s : raw.split("\n")) if (s.trim().length() > 0) out.add("c:" + s.trim());
        return out;
    }

    boolean addCustomCategory(String name) {
        name = name == null ? "" : name.replace("\n", " ").trim();
        if (name.length() == 0 || name.length() > 28) return false;
        List<String> cur = customCategories();
        if (cur.contains("c:" + name)) return false;
        StringBuilder b = new StringBuilder(sp.getString("custom_cats", ""));
        if (b.length() > 0) b.append('\n');
        b.append(name);
        sp.edit().putString("custom_cats", b.toString()).apply();
        bump();
        return true;
    }

    void removeCustomCategory(String id) {
        StringBuilder b = new StringBuilder();
        for (String c : customCategories()) {
            if (c.equals(id)) continue;
            if (b.length() > 0) b.append('\n');
            b.append(c.substring(2));
        }
        SharedPreferences.Editor e = sp.edit().putString("custom_cats", b.toString());
        for (String k : sp.getAll().keySet()) if (k.startsWith("cat:") && id.equals(sp.getString(k, null))) e.remove(k);
        e.apply();
        bump();
    }

    // ---------------------------------------------------------------- favourites / hidden

    List<String> favorites() {
        List<String> out = new ArrayList<>();
        for (String s : sp.getString("fav", "").split(",")) if (s.length() > 0) out.add(s);
        return out;
    }

    private void saveFavs(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) { if (b.length() > 0) b.append(','); b.append(s); }
        sp.edit().putString("fav", b.toString()).apply();
        bump();
    }

    boolean isFav(String pkg) { return favorites().contains(pkg); }

    void toggleFav(String pkg) {
        List<String> l = favorites();
        if (l.contains(pkg)) l.remove(pkg); else l.add(pkg);
        saveFavs(l);
    }

    void moveFavFront(String pkg) {
        List<String> l = favorites();
        l.remove(pkg);
        l.add(0, pkg);
        saveFavs(l);
    }

    Set<String> hidden() { return new HashSet<>(sp.getStringSet("hidden", Collections.<String>emptySet())); }

    void setHidden(String pkg, boolean h) {
        Set<String> s = hidden();
        if (h) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet("hidden", s).apply();
        bump();
    }

    /** First run: pin up to six well-known entertainment apps that are installed. */
    void seedFavoritesIfNeeded(List<AppEntry> apps) {
        if (sp.getBoolean("seeded", false) || apps.isEmpty()) return;
        String[] preferred = {"org.xbmc.kodi", "com.google.android.youtube.tv", "com.netflix.ninja", "com.stremio.one",
                "com.teamsmart.videomanager.tv", "org.videolan.vlc", "com.spotify.tv.android", "com.android.vending"};
        List<String> favs = new ArrayList<>();
        Map<String, AppEntry> by = new HashMap<>();
        for (AppEntry a : apps) by.put(a.pkg, a);
        for (String p : preferred) if (by.containsKey(p) && favs.size() < 6) favs.add(p);
        for (AppEntry a : apps) if (favs.size() < 4 && "movies".equals(a.autoCat) && !favs.contains(a.pkg)) favs.add(a.pkg);
        sp.edit().putBoolean("seeded", true).apply();
        if (!favs.isEmpty()) saveFavs(favs);
    }

    // ---------------------------------------------------------------- recents

    void recordLaunch(String pkg) {
        sp.edit().putLong("launch:" + pkg, System.currentTimeMillis()).apply();
    }

    boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName())
                    == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    List<AppEntry> recents(List<AppEntry> apps, int max) {
        final Map<String, Long> last = new HashMap<>();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (e.getKey().startsWith("launch:") && e.getValue() instanceof Long) last.put(e.getKey().substring(7), (Long) e.getValue());
        }
        if (hasUsageAccess()) {
            try {
                UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
                long now = System.currentTimeMillis();
                List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 14L * 24 * 3600 * 1000, now);
                if (stats != null) for (UsageStats u : stats) {
                    if (u.getLastTimeUsed() <= 0 || u.getTotalTimeInForeground() < 3000) continue;
                    Long cur = last.get(u.getPackageName());
                    if (cur == null || u.getLastTimeUsed() > cur) last.put(u.getPackageName(), u.getLastTimeUsed());
                }
            } catch (Throwable ignored) { }
        }
        Set<String> homes = homePackages();
        List<AppEntry> out = new ArrayList<>();
        for (AppEntry a : apps) if (last.containsKey(a.pkg) && !homes.contains(a.pkg)) out.add(a);
        Collections.sort(out, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) { return Long.compare(last.get(b.pkg), last.get(a.pkg)); }
        });
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    Set<String> homePackages() {
        Set<String> s = new HashSet<>();
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) s.add(ri.activityInfo.packageName);
        } catch (Exception ignored) { }
        return s;
    }

    // ---------------------------------------------------------------- change tracking

    /** Every user change bumps this counter so the home screen knows to rebuild on resume. */
    void bump() { sp.edit().putInt("layout_rev", sp.getInt("layout_rev", 0) + 1).apply(); }

    int rev() { return sp.getInt("layout_rev", 0); }
}
