package com.namo.tv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Netflix and Apple TV+ catalogues with ratings:
 *  - Netflix's official weekly Top 10 (no key needed; series get posters + ratings from TVmaze),
 *  - full "popular" and "top rated" lists per country from TMDB (needs the user's free TMDB key;
 *    availability data by JustWatch),
 *  - free full movies from official YouTube channels (opened in the YouTube app).
 * Responses are cached on disk (lists 6 h, Top 10 12 h, details 24 h); offline, the last copy is used.
 */
final class MediaRepo {
    private MediaRepo() {}

    interface Callback<T> { void done(T result, String error); }

    static final String NEEDS_KEY = "needs-tmdb-key";

    static final class Row {
        final String id, title, subtitle, source, service, sort;
        final int kind, provider, minVotes;
        Row(String id, String title, String subtitle, int kind, String source, String service, int provider, String sort, int minVotes) {
            this.id = id; this.title = title; this.subtitle = subtitle; this.kind = kind; this.source = source;
            this.service = service; this.provider = provider; this.sort = sort; this.minVotes = minVotes;
        }
        boolean needsKey() { return "tmdb".equals(source); }
    }

    private static final int M = MediaItem.MOVIE, S = MediaItem.SERIES;

    static final Row[] MOVIE_ROWS = {
            new Row("nf_top10_films", "Netflix Top 10 · Films", "this week · English list, then non-English · official Netflix data", M, "top10", "netflix", MediaParse.NETFLIX, null, 0),
            new Row("nf_pop_movies", "Popular on Netflix", "movies", M, "tmdb", "netflix", MediaParse.NETFLIX, "popularity.desc", 0),
            new Row("nf_best_movies", "Top rated on Netflix", "movies · 1,000+ votes", M, "tmdb", "netflix", MediaParse.NETFLIX, "vote_average.desc", 1000),
            new Row("atv_pop_movies", "Apple TV+ Movies", "popular now", M, "tmdb", "apple", MediaParse.APPLE_TV_PLUS, "popularity.desc", 0),
            new Row("atv_best_movies", "Top rated on Apple TV+", "movies · 200+ votes", M, "tmdb", "apple", MediaParse.APPLE_TV_PLUS, "vote_average.desc", 200),
            new Row("youtube", "Free Movies on YouTube", "official channels · FilmRise Movies · Popcornflix", MediaItem.YOUTUBE, "youtube", "youtube", 0, null, 0),
    };

    static final Row[] SERIES_ROWS = {
            new Row("nf_top10_tv", "Netflix Top 10 · Series", "this week · English list, then non-English · official Netflix data", S, "top10", "netflix", MediaParse.NETFLIX, null, 0),
            new Row("nf_pop_tv", "Popular Netflix Series", "series", S, "tmdb", "netflix", MediaParse.NETFLIX, "popularity.desc", 0),
            new Row("nf_best_tv", "Top rated Netflix Series", "series · 500+ votes", S, "tmdb", "netflix", MediaParse.NETFLIX, "vote_average.desc", 500),
            new Row("atv_pop_tv", "Apple TV+ Series", "popular now", S, "tmdb", "apple", MediaParse.APPLE_TV_PLUS, "popularity.desc", 0),
            new Row("atv_best_tv", "Top rated Apple TV+ Series", "series · 100+ votes", S, "tmdb", "apple", MediaParse.APPLE_TV_PLUS, "vote_average.desc", 100),
    };

    /** Official channels whose own uploads are free full-length movies (channel IDs verified Dec 2026). */
    static final String[][] YOUTUBE_CHANNELS = {
            {"UC8IHAQMuiJdY6ALuhG7iU8Q", "FilmRise Movies"},
            {"UCVFYikepF-avelvuIaQ_lHA", "Popcornflix"},
    };

    static final String[][] REGIONS = {{"US", "United States"}, {"GB", "United Kingdom"}, {"CA", "Canada"}, {"AU", "Australia"},
            {"DE", "Germany"}, {"FR", "France"}, {"ES", "Spain"}, {"IT", "Italy"}, {"NL", "Netherlands"},
            {"QA", "Qatar"}, {"AE", "UAE"}, {"SA", "Saudi Arabia"}, {"MA", "Morocco"}};

    static final long TTL = 6L * 3600 * 1000;
    static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, List<MediaItem>> rows = new HashMap<>();
    /** Rows that fell back to the US catalogue because the chosen country had no data. */
    static final Map<String, String> regionUsed = new HashMap<>();

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(AppRepo.PREFS, Context.MODE_PRIVATE); }

    static boolean family(Context c) { return prefs(c).getBoolean("family_filter", true); }

    /** Country for the Netflix / Apple TV+ lists: the user's choice, else the box's own country, else the US. */
    static String region(Context c) {
        String r = prefs(c).getString("tmdb_region", null);
        if (r != null) return r;
        String cc = java.util.Locale.getDefault().getCountry();
        for (String[] x : REGIONS) if (x[0].equalsIgnoreCase(cc)) return x[0];
        return "US";
    }

    static String language(Context c) { return prefs(c).getString("tmdb_lang", "en-US"); }

    /** The user's TMDB key: saved in settings, or pushed by "bash namo.sh tmdb KEY" as files/tmdb_key.txt. */
    static String key(Context c) {
        String k = prefs(c).getString("tmdb_key", "");
        if (k.length() > 0) return k;
        File f = new File(c.getExternalFilesDir(null), "tmdb_key.txt");
        if (f.exists()) {
            String fromFile = SysInfo.readLine(f.getPath());
            if (fromFile != null && fromFile.trim().length() >= 20) {
                prefs(c).edit().putString("tmdb_key", fromFile.trim()).apply();
                //noinspection ResultOfMethodCallIgnored
                f.delete(); // shared storage is readable by other apps: keep the key only in NAMO's private settings
                return fromFile.trim();
            }
        }
        return "";
    }

    static boolean hasKey(Context c) { return key(c).length() > 0; }

    /** Changes whenever something that alters the lists changes (key, country, language, family filter). */
    static String signature(Context c) {
        return (hasKey(c) ? "k" + key(c).hashCode() : "nokey") + "|" + region(c) + "|" + language(c) + "|" + family(c);
    }

    static void setKey(Context c, String k) {
        prefs(c).edit().putString("tmdb_key", k == null ? "" : k.trim()).apply();
        File f = new File(c.getExternalFilesDir(null), "tmdb_key.txt");
        if ((k == null || k.trim().length() == 0) && f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
        clearCaches(c);
    }

    static List<MediaItem> cachedRow(String id) {
        synchronized (rows) { return rows.get(id); }
    }

    static void loadRow(final Context ctx, final Row row, final Callback<List<MediaItem>> cb) {
        List<MediaItem> have = cachedRow(row.id);
        if (have != null) { cb.done(have, null); return; }
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override public void run() {
                List<MediaItem> list = new ArrayList<>();
                String err = null;
                try {
                    boolean fam = family(app);
                    String key = key(app);
                    if ("youtube".equals(row.source)) {
                        List<List<MediaItem>> feeds = new ArrayList<>();
                        for (String[] ch : YOUTUBE_CHANNELS) {
                            try {
                                feeds.add(MediaParse.parseYouTubeFeed(get(app, MediaParse.youtubeFeedUrl(ch[0]), TTL, null), ch[1], fam));
                            } catch (IOException e) {
                                err = e.getMessage();
                            }
                        }
                        list = MediaParse.mergeYouTube(feeds, 30);
                    } else if ("top10".equals(row.source)) {
                        boolean tv = row.kind == MediaItem.SERIES;
                        list = MediaParse.parseNetflixTop10(get(app, MediaParse.NETFLIX_TOP10, 12L * 3600 * 1000, null), tv);
                        for (MediaItem it : list) enrich(app, it, key);
                    } else if (key.length() == 0) {
                        err = NEEDS_KEY;
                    } else {
                        boolean tv = row.kind == MediaItem.SERIES;
                        String reg = region(app);
                        String json = tmdb(app, MediaParse.discoverUrl(tv, row.provider, reg, row.sort, row.minVotes, language(app)), key, TTL);
                        list = MediaParse.parseTmdbList(json, tv, row.service, row.title, fam, 30);
                        if (list.isEmpty() && !"US".equals(reg)) { // no data for this country: show the US catalogue
                            json = tmdb(app, MediaParse.discoverUrl(tv, row.provider, "US", row.sort, row.minVotes, language(app)), key, TTL);
                            list = MediaParse.parseTmdbList(json, tv, row.service, row.title, fam, 30);
                            if (!list.isEmpty()) synchronized (regionUsed) { regionUsed.put(row.id, "US"); }
                        }
                    }
                } catch (Throwable t) {
                    err = message(t);
                }
                final List<MediaItem> result = list;
                if (!result.isEmpty()) { err = null; synchronized (rows) { rows.put(row.id, result); } }
                final String error = result.isEmpty() ? (err == null ? "nothing found" : err) : null;
                MAIN.post(new Runnable() { @Override public void run() { cb.done(result, error); } });
            }
        });
    }

    /** Poster, rating and year for a Top-10 title: TMDB search with a key, TVmaze for series without one. */
    private static void enrich(Context app, MediaItem it, String key) {
        boolean tv = it.kind == MediaItem.SERIES;
        try {
            if (key.length() > 0) {
                MediaParse.enrichFromTmdbSearch(it, tmdb(app, MediaParse.searchUrl(tv, it.title, "", language(app)), key, 24L * 3600 * 1000));
            } else if (tv) {
                MediaParse.enrichFromTvmaze(it, get(app, MediaParse.tvmazeUrl(it.title), 24L * 3600 * 1000, null));
            }
        } catch (Throwable ignored) {
            // the tile keeps its title placeholder
        }
    }

    /** Details + trailer from TMDB, then the Netflix / Apple TV IDs from Wikidata (both cached a day). */
    static void loadDetails(final Context ctx, final MediaItem it, final Callback<MediaDetails> cb) {
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override public void run() {
                MediaDetails d = null;
                String err = null;
                try {
                    String key = key(app);
                    if (it.tmdbId > 0 && key.length() > 0) {
                        boolean tv = it.kind == MediaItem.SERIES;
                        d = MediaParse.parseTmdbDetails(tmdb(app, MediaParse.detailsUrl(tv, it.tmdbId, language(app)), key, 24L * 3600 * 1000), tv);
                        if (d.wikidata.length() > 0) {
                            try {
                                MediaParse.parseWikidata(get(app, "https://www.wikidata.org/wiki/Special:EntityData/" + d.wikidata + ".json",
                                        7L * 24 * 3600 * 1000, null), d.wikidata, d);
                            } catch (Throwable ignored) { }
                        }
                    } else {
                        err = key.length() == 0 ? NEEDS_KEY : "no details";
                    }
                } catch (Throwable t) {
                    err = message(t);
                }
                final MediaDetails out = d;
                final String e = err;
                MAIN.post(new Runnable() { @Override public void run() { cb.done(out, e); } });
            }
        });
    }

    private static String message(Throwable t) {
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m;
    }

    private static String tmdb(Context c, String url, String key, long ttl) throws IOException {
        return get(c, MediaParse.withKey(url, key), ttl, MediaParse.isBearer(key) ? key : null);
    }

    /** Checks a key against TMDB's configuration endpoint (nothing cached). result null = the key works. */
    static void testKey(final String key, final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    String url = MediaParse.withKey("https://api.themoviedb.org/3/configuration", key);
                    String body = new String(download(url, 12000, MediaParse.isBearer(key) ? key : null), "UTF-8");
                    if (!body.contains("images")) err = "unexpected answer from TMDB";
                } catch (Throwable t) {
                    err = message(t);
                }
                final String e = err;
                MAIN.post(new Runnable() { @Override public void run() { cb.done(e, e); } });
            }
        });
    }

    /** Forgets the lists in memory (after a country / language change); disk caches are keyed by URL. */
    static void clearRows() {
        synchronized (rows) { rows.clear(); }
        synchronized (regionUsed) { regionUsed.clear(); }
    }

    static void clearCaches(Context c) {
        synchronized (rows) { rows.clear(); }
        synchronized (regionUsed) { regionUsed.clear(); }
        deleteDir(new File(c.getCacheDir(), "http"));
        deleteDir(new File(c.getCacheDir(), "img"));
        Images.clearMemory();
    }

    private static void deleteDir(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    // ---------------------------------------------------------------- HTTP

    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    /** GET with a disk cache; returns the stale copy if the network fails. bearer = TMDB v4 token or null. */
    static String get(Context c, String url, long ttl, String bearer) throws IOException {
        File dir = new File(c.getCacheDir(), "http");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, sha1(url + (bearer == null ? "" : "#b")));
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < ttl) return new String(readAll(new FileInputStream(f)), "UTF-8");
        try {
            byte[] body = download(url, 15000, bearer);
            FileOutputStream out = new FileOutputStream(f);
            try { out.write(body); } finally { out.close(); }
            return new String(body, "UTF-8");
        } catch (IOException e) {
            if (f.exists()) return new String(readAll(new FileInputStream(f)), "UTF-8");
            throw e;
        }
    }

    static byte[] download(String url, int timeout, String bearer) throws IOException {
        HttpURLConnection con = null;
        try {
            URL u = new URL(url);
            for (int hop = 0; hop < 5; hop++) { // also follows https→https redirects across hosts
                con = (HttpURLConnection) u.openConnection();
                con.setConnectTimeout(timeout);
                con.setReadTimeout(timeout);
                con.setInstanceFollowRedirects(false);
                con.setRequestProperty("User-Agent", "NAMO-TV/1.2 (Android TV launcher)");
                con.setRequestProperty("Accept", "application/json, text/tab-separated-values, application/xml, */*");
                if (bearer != null) con.setRequestProperty("Authorization", "Bearer " + bearer);
                int code = con.getResponseCode();
                if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                    u = new URL(u, con.getHeaderField("Location"));
                    con.disconnect();
                    continue;
                }
                if (code == 401) throw new IOException("TMDB key rejected (401) — check it in Settings › Movies & Series");
                if (code != 200) throw new IOException("HTTP " + code);
                return readAll(con.getInputStream());
            }
            throw new IOException("too many redirects");
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            in.close();
        }
    }
}

/** Poster / backdrop loader: memory LRU (1/8 of the heap) + 80 MB disk cache, decoded down to the size shown. */
final class Images {
    private Images() {}

    interface Target { void onImage(String url, Bitmap b); }

    private static LruCache<String, Bitmap> mem;
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean trimmed;

    private static synchronized LruCache<String, Bitmap> mem() {
        if (mem == null) {
            mem = new LruCache<String, Bitmap>((int) Math.min(48L << 20, Runtime.getRuntime().maxMemory() / 8)) {
                @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
            };
        }
        return mem;
    }

    static void clearMemory() { mem().evictAll(); }

    static Bitmap cached(String url, int w) { return mem().get(url + "@" + w); }

    static void load(final Context ctx, final String url, final int targetW, final Target t) {
        if (url == null || url.length() == 0) return;
        final String key = url + "@" + targetW;
        Bitmap hit = mem().get(key);
        if (hit != null) { t.onImage(url, hit); return; }
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override public void run() {
                Bitmap b = null;
                try {
                    b = fetch(app, url, targetW);
                    if (b == null && url.contains("/maxresdefault.jpg")) b = fetch(app, url.replace("/maxresdefault.jpg", "/hqdefault.jpg"), targetW);
                } catch (Throwable ignored) {
                    // network or decode problem: the card keeps its placeholder
                }
                if (b == null) return;
                mem().put(key, b);
                final Bitmap fb = b;
                MAIN.post(new Runnable() { @Override public void run() { t.onImage(url, fb); } });
            }
        });
    }

    private static Bitmap fetch(Context c, String url, int targetW) throws IOException {
        File dir = new File(c.getCacheDir(), "img");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        if (!trimmed) { trimmed = true; trim(dir, 80L << 20); }
        File f = new File(dir, MediaRepo.sha1(url));
        if (!f.exists()) {
            byte[] body;
            try { body = MediaRepo.download(url, 15000, null); } catch (IOException e) { return null; }
            FileOutputStream out = new FileOutputStream(f);
            try { out.write(body); } finally { out.close(); }
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) { //noinspection ResultOfMethodCallIgnored
            f.delete(); return null; }
        int sample = 1;
        while (o.outWidth / (sample * 2) >= targetW) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeFile(f.getPath(), o2);
    }

    /** Keeps the image cache under its limit, removing the oldest files first. */
    private static void trim(File dir, long limit) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        long total = 0;
        for (File f : fs) total += f.length();
        if (total <= limit) return;
        Arrays.sort(fs, new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
        });
        for (File f : fs) {
            if (total <= limit * 3 / 4) break;
            total -= f.length();
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
