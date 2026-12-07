package com.namo.tv.launcher;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** A movie or series from Netflix / Apple TV+ (catalogue data from TMDB), or a free YouTube movie. */
final class MediaItem {
    static final int MOVIE = 0, SERIES = 1, YOUTUBE = 2;
    int kind;
    /** "netflix", "apple" or "youtube": where the title can be watched. */
    String service = "";
    String id = "", title = "", year = "", description = "", thumb = "", backdrop = "", source = "", genres = "";
    int tmdbId, rank, votes;
    double rating;

    String watchUrl() { return "https://www.youtube.com/watch?v=" + id; }

    String ratingText() { return rating > 0 ? String.format(Locale.US, "★ %.1f", rating) : ""; }

    String subtitle() {
        StringBuilder b = new StringBuilder();
        if (rank > 0) b.append('#').append(rank);
        if (year.length() > 0) b.append(b.length() > 0 ? " · " : "").append(year);
        if (rating > 0) b.append(b.length() > 0 ? " · " : "").append(ratingText());
        if (kind == YOUTUBE && source.length() > 0) b.append(b.length() > 0 ? " · " : "").append(source);
        return b.toString();
    }
}

/** Extra details for the details page. */
final class MediaDetails {
    String overview = "", genres = "", runtime = "", trailerKey = "", wikidata = "", tagline = "";
    String netflixId = "", appleTvId = "";
    double rating;
    int votes;
}

/**
 * Pure-Java parsing (no Android classes, unit-tested off-device) for the catalogue sources:
 *  - TMDB API (themoviedb.org): Netflix / Apple TV+ catalogues per country via JustWatch watch-provider
 *    data, posters, ratings, details, trailers;
 *  - Netflix's official weekly Top 10 file (top10.netflix.com);
 *  - TVmaze (series posters + ratings without a TMDB key);
 *  - Wikidata (Netflix / Apple TV IDs for opening the exact title in their apps);
 *  - YouTube channel feeds of official free-movie channels.
 */
final class MediaParse {
    private MediaParse() {}

    static final int NETFLIX = 8, APPLE_TV_PLUS = 350; // TMDB / JustWatch provider IDs

    // ---------------------------------------------------------------- family filter

    private static final String[] BLOCK = {"sex", "nude", "nudist", "naked", "erotic", "xxx", "porn", "strip club",
            "#shorts", "trailer", "teaser"};

    static boolean allowed(String title, boolean family) {
        if (!family) return true;
        String t = (" " + title + " ").toLowerCase(Locale.ROOT);
        for (String b : BLOCK) if (t.contains(b)) return false;
        return true;
    }

    // ---------------------------------------------------------------- TMDB

    static final String TMDB = "https://api.themoviedb.org/3";
    static final String IMG = "https://image.tmdb.org/t/p/";

    /** A v4 "API Read Access Token" is a long JWT (sent as a Bearer header); a v3 API key is 32 hex chars. */
    static boolean isBearer(String key) { return key != null && key.length() > 40; }

    static String withKey(String url, String key) {
        if (key == null || key.length() == 0 || isBearer(key)) return url;
        return url + (url.indexOf('?') >= 0 ? "&" : "?") + "api_key=" + enc(key);
    }

    static String discoverUrl(boolean tv, int provider, String region, String sort, int minVotes, String lang) {
        return TMDB + "/discover/" + (tv ? "tv" : "movie") + "?with_watch_providers=" + provider + "&watch_region=" + region
                + "&sort_by=" + sort + "&include_adult=false&page=1&language=" + lang
                + (minVotes > 0 ? "&vote_count.gte=" + minVotes : "");
    }

    static String searchUrl(boolean tv, String title, String year, String lang) {
        return TMDB + "/search/" + (tv ? "tv" : "movie") + "?query=" + enc(title) + "&include_adult=false&page=1&language=" + lang
                + (year.length() == 4 && !tv ? "&year=" + year : "");
    }

    static String detailsUrl(boolean tv, int id, String lang) {
        return TMDB + "/" + (tv ? "tv" : "movie") + "/" + id + "?append_to_response=videos,external_ids&language=" + lang
                + "&include_video_language=" + lang.substring(0, 2) + ",en,null";
    }

    static List<MediaItem> parseTmdbList(String json, boolean tv, String service, String source, boolean family, int max) {
        List<MediaItem> out = new ArrayList<>();
        for (Object o : Json.arr(Json.obj(Json.parse(json)).get("results"))) {
            MediaItem it = fromTmdb(Json.obj(o), tv, service, source, family);
            if (it != null) out.add(it);
            if (out.size() >= max) break;
        }
        return out;
    }

    static MediaItem fromTmdb(Map<String, Object> m, boolean tv, String service, String source, boolean family) {
        if (Boolean.TRUE.equals(m.get("adult"))) return null;
        String title = Json.str(m.get(tv ? "name" : "title"));
        String poster = Json.str(m.get("poster_path"));
        if (title.length() == 0 || poster.length() == 0 || !allowed(title, family)) return null;
        MediaItem it = new MediaItem();
        it.kind = tv ? MediaItem.SERIES : MediaItem.MOVIE;
        it.service = service;
        it.source = source;
        it.tmdbId = (int) Json.num(m.get("id"));
        it.id = (tv ? "tv:" : "movie:") + it.tmdbId;
        it.title = title;
        String date = Json.str(m.get(tv ? "first_air_date" : "release_date"));
        it.year = date.length() >= 4 ? date.substring(0, 4) : "";
        it.rating = Math.round(Json.num(m.get("vote_average")) * 10) / 10.0;
        it.votes = (int) Json.num(m.get("vote_count"));
        it.description = Json.str(m.get("overview"));
        it.thumb = IMG + "w342" + poster;
        String bd = Json.str(m.get("backdrop_path"));
        it.backdrop = bd.length() > 0 ? IMG + "w780" + bd : it.thumb;
        StringBuilder g = new StringBuilder();
        for (Object gid : Json.arr(m.get("genre_ids"))) {
            String name = GENRES.get((int) Json.num(gid));
            if (name != null) { if (g.length() > 0) g.append(", "); g.append(name); }
        }
        it.genres = g.toString();
        return it;
    }

    static MediaDetails parseTmdbDetails(String json, boolean tv) {
        Map<String, Object> m = Json.obj(Json.parse(json));
        MediaDetails d = new MediaDetails();
        d.overview = Json.str(m.get("overview"));
        d.tagline = Json.str(m.get("tagline"));
        d.rating = Math.round(Json.num(m.get("vote_average")) * 10) / 10.0;
        d.votes = (int) Json.num(m.get("vote_count"));
        StringBuilder g = new StringBuilder();
        for (Object o : Json.arr(m.get("genres"))) {
            String n = Json.str(Json.obj(o).get("name"));
            if (n.length() > 0) { if (g.length() > 0) g.append(", "); g.append(n); }
        }
        d.genres = g.toString();
        if (tv) {
            int seasons = (int) Json.num(m.get("number_of_seasons"));
            int eps = (int) Json.num(m.get("number_of_episodes"));
            if (seasons > 0) d.runtime = seasons + (seasons == 1 ? " season" : " seasons") + (eps > 0 ? " · " + eps + " episodes" : "");
        } else {
            int min = (int) Json.num(m.get("runtime"));
            if (min > 0) d.runtime = min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : min + " min";
        }
        d.wikidata = Json.str(Json.obj(m.get("external_ids")).get("wikidata_id"));
        // best trailer: official YouTube "Trailer" first, then any YouTube trailer/teaser
        int best = -1;
        for (Object o : Json.arr(Json.obj(m.get("videos")).get("results"))) {
            Map<String, Object> v = Json.obj(o);
            if (!"YouTube".equalsIgnoreCase(Json.str(v.get("site")))) continue;
            String type = Json.str(v.get("type"));
            int score = ("Trailer".equals(type) ? 2 : "Teaser".equals(type) ? 1 : 0) + (Boolean.TRUE.equals(v.get("official")) ? 2 : 0);
            if (!"Trailer".equals(type) && !"Teaser".equals(type)) continue;
            if (score > best) { best = score; d.trailerKey = Json.str(v.get("key")); }
        }
        return d;
    }

    /** Netflix (P1874) and Apple TV movie (P9586) IDs from a Wikidata entity document. */
    static void parseWikidata(String json, String qid, MediaDetails d) {
        Map<String, Object> claims = Json.obj(Json.obj(Json.obj(Json.obj(Json.parse(json)).get("entities")).get(qid)).get("claims"));
        d.netflixId = claimValue(claims, "P1874");
        d.appleTvId = claimValue(claims, "P9586");
    }

    private static String claimValue(Map<String, Object> claims, String prop) {
        for (Object c : Json.arr(claims.get(prop))) {
            String v = Json.str(Json.obj(Json.obj(Json.obj(c).get("mainsnak")).get("datavalue")).get("value"));
            if (v.length() > 0) return v;
        }
        return "";
    }

    static final Map<Integer, String> GENRES = new HashMap<>();
    static {
        int[] ids = {28, 12, 16, 35, 80, 99, 18, 10751, 14, 36, 27, 10402, 9648, 10749, 878, 10770, 53, 10752, 37,
                10759, 10762, 10763, 10764, 10765, 10766, 10767, 10768};
        String[] names = {"Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy",
                "History", "Horror", "Music", "Mystery", "Romance", "Sci-Fi", "TV Movie", "Thriller", "War", "Western",
                "Action & Adventure", "Kids", "News", "Reality", "Sci-Fi & Fantasy", "Soap", "Talk", "War & Politics"};
        for (int i = 0; i < ids.length; i++) GENRES.put(ids[i], names[i]);
    }

    // ---------------------------------------------------------------- Netflix official Top 10

    static final String NETFLIX_TOP10 = "https://www.netflix.com/tudum/top10/data/all-weeks-global.tsv";

    /**
     * Latest week of Netflix's global Top 10 file. Films: English 1–10 then non-English 1–10;
     * series: the same for TV (the show name is used, not the season name).
     */
    static List<MediaItem> parseNetflixTop10(String tsv, boolean tv) {
        String[] lines = tsv.split("\r?\n");
        if (lines.length < 2) return new ArrayList<>();
        String[] head = lines[0].split("\t");
        int cWeek = idx(head, "week"), cCat = idx(head, "category"), cRank = idx(head, "weekly_rank"), cTitle = idx(head, "show_title");
        if (cWeek < 0 || cCat < 0 || cRank < 0 || cTitle < 0) return new ArrayList<>();
        String latest = "";
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t");
            if (f.length > cWeek && f[cWeek].compareTo(latest) > 0) latest = f[cWeek];
        }
        String prefix = tv ? "TV" : "Films";
        List<MediaItem> en = new ArrayList<>(), other = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t");
            if (f.length <= Math.max(Math.max(cWeek, cCat), Math.max(cRank, cTitle))) continue;
            if (!f[cWeek].equals(latest) || !f[cCat].startsWith(prefix)) continue;
            String title = f[cTitle].trim();
            if (title.length() == 0 || seen.contains(title.toLowerCase(Locale.ROOT))) continue;
            seen.add(title.toLowerCase(Locale.ROOT));
            MediaItem it = new MediaItem();
            it.kind = tv ? MediaItem.SERIES : MediaItem.MOVIE;
            it.service = "netflix";
            it.source = "Netflix Top 10 · week of " + latest;
            it.title = title;
            it.id = "top10:" + title;
            try { it.rank = Integer.parseInt(f[cRank].trim()); } catch (NumberFormatException e) { it.rank = 0; }
            (f[cCat].contains("Non-English") ? other : en).add(it);
        }
        Comparator<MediaItem> byRank = new Comparator<MediaItem>() {
            @Override public int compare(MediaItem a, MediaItem b) { return Integer.compare(a.rank, b.rank); }
        };
        Collections.sort(en, byRank);
        Collections.sort(other, byRank);
        en.addAll(other);
        return en;
    }

    private static int idx(String[] head, String name) {
        for (int i = 0; i < head.length; i++) if (head[i].trim().equals(name)) return i;
        return -1;
    }

    /** Copies poster, rating, year and TMDB id from a search hit onto a Top-10 entry. */
    static void enrichFromTmdbSearch(MediaItem it, String json) {
        List<Object> results = Json.arr(Json.obj(Json.parse(json)).get("results"));
        boolean tv = it.kind == MediaItem.SERIES;
        for (Object o : results) {
            MediaItem hit = fromTmdb(Json.obj(o), tv, it.service, it.source, false);
            if (hit == null) continue;
            it.tmdbId = hit.tmdbId;
            it.id = hit.id;
            it.year = hit.year;
            it.rating = hit.rating;
            it.votes = hit.votes;
            it.description = hit.description;
            it.thumb = hit.thumb;
            it.backdrop = hit.backdrop;
            it.genres = hit.genres;
            return;
        }
    }

    // ---------------------------------------------------------------- TVmaze (no key needed)

    static String tvmazeUrl(String title) { return "https://api.tvmaze.com/singlesearch/shows?q=" + enc(title); }

    static void enrichFromTvmaze(MediaItem it, String json) {
        Map<String, Object> m = Json.obj(Json.parse(json));
        Map<String, Object> img = Json.obj(m.get("image"));
        String poster = Json.str(img.get("medium"));
        if (poster.length() > 0) {
            it.thumb = poster;
            String big = Json.str(img.get("original"));
            it.backdrop = big.length() > 0 ? big : poster;
        }
        double r = Json.num(Json.obj(m.get("rating")).get("average"));
        if (r > 0) it.rating = Math.round(r * 10) / 10.0;
        String prem = Json.str(m.get("premiered"));
        if (prem.length() >= 4) it.year = prem.substring(0, 4);
        if (it.description.length() == 0) it.description = stripHtml(Json.str(m.get("summary")));
        StringBuilder g = new StringBuilder();
        for (Object o : Json.arr(m.get("genres"))) { if (g.length() > 0) g.append(", "); g.append(Json.str(o)); }
        if (it.genres.length() == 0) it.genres = g.toString();
    }

    // ---------------------------------------------------------------- YouTube feeds

    static String youtubeFeedUrl(String channelId) { return "https://www.youtube.com/feeds/videos.xml?channel_id=" + channelId; }

    static List<MediaItem> parseYouTubeFeed(String xml, String channelName, boolean family) {
        List<MediaItem> out = new ArrayList<>();
        String[] entries = xml.split("<entry>");
        for (int i = 1; i < entries.length; i++) {
            String e = entries[i];
            String id = between(e, "<yt:videoId>", "</yt:videoId>");
            String title = unescape(between(e, "<title>", "</title>"));
            if (id.length() == 0 || title.length() == 0) continue;
            if (!allowed(title, family)) continue;
            MediaItem it = new MediaItem();
            it.kind = MediaItem.YOUTUBE;
            it.service = "youtube";
            it.id = id;
            it.title = title;
            it.year = between(e, "<published>", "</published>");
            it.description = unescape(between(e, "<media:description>", "</media:description>"));
            if (it.description.length() > 400) it.description = it.description.substring(0, 400) + "…";
            it.thumb = "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
            it.backdrop = "https://i.ytimg.com/vi/" + id + "/maxresdefault.jpg";
            it.source = channelName;
            out.add(it);
        }
        return out;
    }

    private static final Pattern FULL_MOVIE = Pattern.compile("(?i)full\\s+(?:[a-z-]+\\s+)?(movie|film)|free\\s+movie");

    /** Keeps full-length movies (titles say so), newest first; falls back to every upload if too few are labelled. */
    static List<MediaItem> mergeYouTube(List<List<MediaItem>> feeds, int max) {
        List<MediaItem> all = new ArrayList<>(), full = new ArrayList<>();
        for (List<MediaItem> f : feeds) all.addAll(f);
        Collections.sort(all, new Comparator<MediaItem>() {
            @Override public int compare(MediaItem a, MediaItem b) { return b.year.compareTo(a.year); }
        });
        for (MediaItem it : all) if (FULL_MOVIE.matcher(it.title).find()) full.add(it);
        List<MediaItem> use = full.size() >= 6 ? full : all;
        for (MediaItem it : use) it.year = it.year.length() >= 4 ? it.year.substring(0, 4) : it.year;
        return use.size() > max ? new ArrayList<>(use.subList(0, max)) : use;
    }

    // ---------------------------------------------------------------- helpers

    static String between(String s, String a, String b) {
        int i = s.indexOf(a);
        if (i < 0) return "";
        int j = s.indexOf(b, i + a.length());
        return j < 0 ? "" : s.substring(i + a.length(), j).trim();
    }

    static String unescape(String s) {
        return s.replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&amp;", "&");
    }

    static String stripHtml(String s) {
        return s.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return s; }
    }
}
