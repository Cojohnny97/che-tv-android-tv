package tv.family.che;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The site's shows with their seasons and episodes, all in the site's order. What the site has answered is
 * kept on the TV, so that the lists are there at once; after half an hour the site is asked again. Only what
 * is called "known" may be used on the main thread.
 */
final class Shows {
    /** As the site calls them in its addresses: shows, series and films. */
    static final String[] KINDS = { "show", "serials", "kino" };
    private static final long LOAD_AGAIN_MS = 30 * 60_000;
    private static final int MAX_KNOWN = 40;
    /** More than there are, so that all of them come at once. */
    private static final int LIMIT = 500, MAX_BYTES = 5_000_000;

    static final class Show {
        String title, page, image;
        /** One of {@link #KINDS}. */
        String kind;
    }

    static final class Episode {
        /** The video's number in the site's player, for example 843/3040037. */
        String id;
        /** "64 выпуск", and with the season as it is called in the list of watched videos. */
        String name, title;
        String address, image;
        /** As the site writes it, for example 43:42; may be empty. */
        String length;
    }

    /** Something from the site and when it came from there. */
    static final class Kept<T> {
        final T value;
        private final long at;

        private Kept(T value, long at) {
            this.value = value;
            this.at = at;
        }

        boolean isFresh() { return Shows.isFresh(at); }
    }

    static final class Season {
        final String name;
        /** The site's number for it; empty if the page has all of its episodes. */
        private final String id;
        /** The show's number, which comes before the one of the episode. */
        private final String partner;
        /** When the show's page came from the site. A list that is older may not have the newest episodes. */
        private long since;
        volatile List<Episode> episodes = new ArrayList<>();
        /** The page only has the first ones. */
        volatile boolean complete;

        private Season(String name, String id, String partner) {
            this.name = name;
            this.id = id;
            this.partner = partner;
            complete = id.isEmpty();
        }

        void load() throws IOException {
            if (complete) return;
            episodes = read(site + "/api/videos/" + id, since, text -> {
                List<Episode> all = all(text);
                if (all.size() < episodes.size()) throw new IOException("episodes are missing");
                return all;
            }).value;
            complete = true;
        }

        private List<Episode> all(String text) throws IOException {
            JSONArray data = json(text).optJSONArray("data");
            List<Episode> all = new ArrayList<>();
            for (int i = 0; data != null && i < data.length(); i++) {
                JSONObject json = data.optJSONObject(i);
                if (json == null || json.optLong("vm_id") == 0) continue;
                all.add(episode(json.optString("vm_id"), json.optString("title"), json.optString("url"),
                        json.optString("poster"), json.isNull("formatted_duration") ? "" : json.optString("formatted_duration")));
            }
            if (all.isEmpty()) throw new IOException("no episodes");
            return all;
        }

        private Episode episode(String number, String name, String address, String image, String length) {
            Episode episode = new Episode();
            episode.id = partner + "/" + number;
            episode.name = name.trim();
            episode.title = NUMBERED.matcher(this.name).find() ? episode.name + " ∙ " + this.name : episode.name;
            episode.address = address;
            episode.image = image;
            episode.length = length;
            return episode;
        }

        boolean has(String id) {
            for (Episode episode : episodes) if (episode.id.equals(id)) return true;
            return false;
        }
    }

    private static final Pattern NUMBERED = Pattern.compile("\\d");
    private static final Pattern PLAYER = Pattern.compile("/player/(\\d+)/(\\d+)");
    /** The tabs with the seasons: <a data-tab="9_sezon" class="… season-link …">9 сезон</a> */
    private static final Pattern TAB = Pattern.compile("<a\\b([^>]*\\bseason-link\\b[^>]*)>([^<]*)</a>");
    private static final Pattern TAB_OF = Pattern.compile("data-tab=\"([^\"]*)\"");
    /** What belongs to a tab begins here: <div class="tab-control__content …" id="9_sezon"> */
    private static final Pattern CONTENT = Pattern.compile("<div\\b[^>]*\\btab-control__content\\b[^>]*\\bid=\"([^\"]*)\"");
    private static final Pattern MORE = Pattern.compile("data-season=\"([^\"]+)\"[^>]*\\bjs-button-show-more\\b");
    /** One show has a page of its own, with buttons for the seasons and no numbers at the episodes. */
    private static final Pattern BUTTON = Pattern.compile("<button\\b[^>]*\\bdata-season-id=\"([^\"]+)\"[^>]*>(.*?)</button>", Pattern.DOTALL);
    private static final Pattern CARD = Pattern.compile("<a\\b[^>]*\\bepisode-link\\b[^>]*>");
    private static final Pattern NUMBER = Pattern.compile("data-vm-id=\"(\\d+)\"");
    private static final Pattern HREF = Pattern.compile("\\bhref=\"([^\"]+)\"");
    private static final Pattern TITLE = Pattern.compile("\\btitle=\"([^\"]*)\"");
    private static final Pattern IMAGE = Pattern.compile("url\\(['\"]?([^)'\"]+)");
    private static final Pattern LENGTH = Pattern.compile("duration-video\">\\s*([\\d:]+)");

    private static String site = BuildConfig.START_URL.replaceAll("(//[^/]+).*", "$1");
    /** For the site's answers. Until one is given, nothing is kept. */
    private static File folder;
    private static volatile Kept<List<Show>> known;
    private static final Map<String, Kept<List<Season>>> KNOWN = Collections.synchronizedMap(
            new LinkedHashMap<String, Kept<List<Season>>>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Kept<List<Season>>> eldest) { return size() > MAX_KNOWN; }
            });

    private Shows() { }

    // ---- The list -----------------------------------------------------------------------------

    static Kept<List<Show>> known() { return known; }

    /**
     * All shows, then the series, then the films. What is kept on the TV will do, unless it has to be fresh;
     * if the site cannot be reached, it always does.
     */
    static Kept<List<Show>> load(boolean fresh) throws IOException {
        List<Callable<Kept<List<Show>>>> tasks = new ArrayList<>();
        for (String kind : KINDS) {
            tasks.add(() -> read(site + "/api/projects?type=" + kind + "&filter_type=online&sort=popular&online_page=1&limit=" + LIMIT,
                    since(fresh), text -> list(kind, text)));
        }
        List<Show> all = new ArrayList<>();
        long at = Long.MAX_VALUE;
        for (Kept<List<Show>> list : together(tasks)) {
            all.addAll(list.value);
            at = Math.min(at, list.at);
        }
        return known = new Kept<>(all, at);
    }

    /** The ones that can be watched, the most popular first, as on the site. */
    private static List<Show> list(String kind, String text) throws IOException {
        JSONArray data = json(text).optJSONArray("data");
        List<Show> shows = new ArrayList<>();
        for (int i = 0; data != null && i < data.length(); i++) {
            JSONObject json = data.optJSONObject(i);
            if (json == null || json.optString("url").isEmpty()) continue;
            Show show = new Show();
            show.kind = kind;
            show.title = json.optString("title").trim();
            show.page = json.optString("url").startsWith("/") ? site + json.optString("url") : json.optString("url");
            show.image = json.isNull("horizontal_picture") ? "" : json.optString("horizontal_picture");
            shows.add(show);
        }
        if (shows.isEmpty()) throw new IOException("no " + kind);
        return shows;
    }

    static boolean isSame(List<Show> some, List<Show> others) {
        if (some.size() != others.size()) return false;
        for (int i = 0; i < some.size(); i++) {
            Show one = some.get(i), other = others.get(i);
            if (!one.page.equals(other.page) || !one.title.equals(other.title) || !one.image.equals(other.image)) return false;
        }
        return true;
    }

    /** The show an episode belongs to, from the address of either. */
    static String pageOf(String address) {
        String show = Availability.show(address);
        return show.isEmpty() ? address : site + show;
    }

    // ---- One show -----------------------------------------------------------------------------

    /** Only if the video watched last is among the episodes. */
    static Kept<List<Season>> known(String page, History.Entry watched) {
        Kept<List<Season>> show = KNOWN.get(page);
        return show == null || watched != null && !has(show.value, watched.id) ? null : show;
    }

    /**
     * The seasons with their first episodes. The video watched last is among them, if there is one. What is
     * kept on the TV will do, unless it has to be fresh; if the site cannot be reached, it always does.
     */
    static Kept<List<Season>> load(String page, History.Entry watched, boolean fresh) throws IOException {
        Kept<List<Season>> show = read(page, since(fresh), text -> {
            List<Season> seasons = parse(text, page);
            if (seasons.isEmpty()) throw new IOException("no episodes");
            return seasons;
        });
        List<Season> seasons = show.value;
        boolean found = watched == null || has(seasons, watched.id);
        List<Callable<Void>> missing = new ArrayList<>();
        for (Season season : seasons) {
            season.since = show.at;
            if (season.episodes.isEmpty() || !found && watched.title.contains(season.name)) missing.add(() -> {
                season.load();
                return null;
            });
        }
        together(missing);
        seasons.removeIf(season -> season.episodes.isEmpty());
        KNOWN.put(page, show);
        return show;
    }

    /** An episode with only its number and its page known, as the show's list has it; null if it is not there. */
    static Episode find(History.Entry video) {
        String page = pageOf(video.page);
        Kept<List<Season>> known = known(page, video);
        try {
            if (known == null) known = load(page, video, false);
            if (!has(known.value, video.id)) known = load(page, video, true); // newer than the list
        } catch (IOException e) {
            return null;
        }
        for (Season season : known.value) for (Episode episode : season.episodes) if (episode.id.equals(video.id)) return episode;
        return null;
    }

    static boolean has(List<Season> seasons, String id) {
        for (Season season : seasons) if (season.has(id)) return true;
        return false;
    }

    /** Nothing new. One of them may already have more episodes of a season than the other. */
    static boolean isSameShow(List<Season> some, List<Season> others) {
        if (some.size() != others.size()) return false;
        for (int s = 0; s < some.size(); s++) {
            Season one = some.get(s), other = others.get(s);
            if (!one.name.equals(other.name) || !one.id.equals(other.id)) return false;
            int count = Math.min(one.episodes.size(), other.episodes.size());
            for (int i = 0; i < count; i++) if (!one.episodes.get(i).id.equals(other.episodes.get(i).id)) return false;
            if (one.complete && other.complete && one.episodes.size() != other.episodes.size()) return false;
        }
        return true;
    }

    static List<Season> parse(String html, String page) {
        List<Season> seasons = new ArrayList<>();
        Matcher player = PLAYER.matcher(html);
        if (!player.find()) return seasons;
        String partner = player.group(1);

        List<String> tabs = new ArrayList<>(), names = new ArrayList<>();
        for (Matcher tab = TAB.matcher(html); tab.find(); ) {
            tabs.add(first(TAB_OF, tab.group(1)));
            names.add(plain(tab.group(2)));
        }
        Matcher content = CONTENT.matcher(html);
        for (boolean more = content.find(); more; ) {
            String tab = content.group(1);
            int begin = content.end();
            more = content.find();
            String part = html.substring(begin, more ? content.start() : html.length());
            int name = tabs.indexOf(tab);
            Season season = new Season(name < 0 ? "" : names.get(name), first(MORE, part), partner);
            if (name >= 0) { // the site has two tabs with the same name, one after the other
                tabs.remove(name);
                names.remove(name);
            }
            addCards(season, part);
            seasons.add(season);
        }
        if (!seasons.isEmpty()) return seasons;
        for (Matcher button = BUTTON.matcher(html); button.find(); ) {
            seasons.add(new Season(plain(button.group(2).replaceAll("<[^>]*>", " ")), button.group(1), partner));
        }
        if (seasons.isEmpty()) seasons.add(film(html, page, partner, player.group(2)));
        return seasons;
    }

    private static void addCards(Season season, String html) {
        List<Episode> episodes = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        for (boolean more = card.find(); more; ) {
            String link = card.group();
            int begin = card.end();
            more = card.find();
            String inside = html.substring(begin, more ? card.start() : html.length());
            String number = first(NUMBER, link);
            if (number.isEmpty()) continue;
            episodes.add(season.episode(number, plain(first(TITLE, link)), first(HREF, link), first(IMAGE, inside), first(LENGTH, inside)));
        }
        season.episodes = episodes;
    }

    /** A film has only its own page. */
    private static Season film(String html, String page, String partner, String number) {
        Season season = new Season("", "", partner);
        season.episodes.add(season.episode(number, "", page, "", ""));
        return season;
    }

    private static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String plain(String html) {
        return html.replace("&quot;", "\"").replace("&laquo;", "«").replace("&raquo;", "»").replace("&#039;", "'").replace("&#39;", "'")
                .replace("&nbsp;", " ").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }

    private static JSONObject json(String text) throws IOException {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException("not a list", e);
        }
    }

    // ---- The site's answers -------------------------------------------------------------------

    private interface Parser<T> { T parse(String text) throws IOException; }

    static void keepIn(File place) { folder = place; }

    private static boolean isFresh(long at) { return Math.abs(System.currentTimeMillis() - at) < LOAD_AGAIN_MS; }

    private static long since(boolean fresh) { return fresh ? System.currentTimeMillis() - LOAD_AGAIN_MS : 0; }

    /** What came from the site since then, or else a new answer. Only answers that make sense are kept. */
    private static <T> Kept<T> read(String address, long since, Parser<T> parser) throws IOException {
        File file = folder == null ? null : new File(folder, Integer.toHexString(address.hashCode()) + ".txt");
        long at = file == null ? 0 : file.lastModified(), now = System.currentTimeMillis();
        if (at > 0 && at >= since && at <= now) try {
            return new Kept<>(parser.parse(Download.text(file)), at);
        } catch (IOException ignored) {
            // Then the site has to be asked.
        }
        try {
            String text = Download.text(address, MAX_BYTES);
            T value = parser.parse(text);
            if (file != null) {
                Download.save(text, file);
                file.setLastModified(now);
            }
            return new Kept<>(value, now);
        } catch (IOException e) {
            if (at == 0) throw e;
            return new Kept<>(parser.parse(Download.text(file)), at);
        }
    }

    private static <T> List<T> together(List<Callable<T>> tasks) throws IOException {
        List<T> results = new ArrayList<>();
        if (tasks.isEmpty()) return results;
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            for (Future<T> task : workers.invokeAll(tasks)) results.add(task.get());
        } catch (ExecutionException | InterruptedException e) {
            throw new IOException(e);
        } finally {
            workers.shutdownNow();
        }
        return results;
    }
}
