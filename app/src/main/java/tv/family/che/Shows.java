package tv.family.che;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The site's shows with their seasons and episodes, all in the site's order. Nothing here may be called on
 * the main thread, except for the fields.
 */
final class Shows {
    /** As the site calls them in its addresses: shows, series and films. */
    static final String[] KINDS = { "show", "serials", "kino" };
    private static final long LOAD_AGAIN_MS = 30 * 60_000;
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

    static final class Season {
        final String name;
        /** The site's number for it; empty if the page has all of its episodes. */
        private final String id;
        /** The show's number, which comes before the one of the episode. */
        private final String partner;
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
            JSONArray data = json("/api/videos/" + id).optJSONArray("data");
            if (data == null) throw new IOException("no episodes");
            List<Episode> all = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject json = data.optJSONObject(i);
                if (json == null || json.optLong("vm_id") == 0) continue;
                all.add(episode(json.optString("vm_id"), json.optString("title"), json.optString("url"),
                        json.optString("poster"), json.isNull("formatted_duration") ? "" : json.optString("formatted_duration")));
            }
            if (all.size() < episodes.size()) throw new IOException("episodes are missing");
            episodes = all;
            complete = true;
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
    private static List<Show> last;
    private static long lastLoaded;

    private Shows() { }

    // ---- The list -----------------------------------------------------------------------------

    /** All shows, then the series, then the films. If the site cannot be reached, what is known has to do. */
    static synchronized List<Show> load(long now) throws IOException {
        if (last != null && Math.abs(now - lastLoaded) < LOAD_AGAIN_MS) return last;
        try {
            List<Show> all = new ArrayList<>();
            for (String kind : KINDS) all.addAll(list(kind));
            last = all;
            lastLoaded = now;
        } catch (IOException e) {
            if (last == null) throw e;
        }
        return last;
    }

    /** The ones that can be watched, the most popular first, as on the site. */
    private static List<Show> list(String kind) throws IOException {
        JSONArray data = json("/api/projects?type=" + kind + "&filter_type=online&sort=popular&online_page=1&limit=" + LIMIT)
                .optJSONArray("data");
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

    /** The show an episode belongs to, from the address of either. */
    static String pageOf(String address) {
        String show = Availability.show(address);
        return show.isEmpty() ? address : site + show;
    }

    // ---- One show -----------------------------------------------------------------------------

    /** The seasons with their first episodes. The video watched last is among them, if there is one. */
    static List<Season> seasons(String page, History.Entry watched) throws IOException {
        List<Season> seasons = parse(Download.text(page, MAX_BYTES), page);
        boolean found = watched == null;
        for (Season season : seasons) found |= !found && season.has(watched.id);
        List<Callable<Void>> missing = new ArrayList<>();
        for (Season season : seasons) {
            if (season.episodes.isEmpty() || !found && watched.title.contains(season.name)) missing.add(() -> {
                season.load();
                return null;
            });
        }
        loadTogether(missing);
        seasons.removeIf(season -> season.episodes.isEmpty());
        if (seasons.isEmpty()) throw new IOException("no episodes");
        return seasons;
    }

    private static void loadTogether(List<Callable<Void>> tasks) throws IOException {
        if (tasks.isEmpty()) return;
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            for (Future<Void> task : workers.invokeAll(tasks)) task.get();
        } catch (ExecutionException | InterruptedException e) {
            throw new IOException(e);
        } finally {
            workers.shutdownNow();
        }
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

    private static JSONObject json(String path) throws IOException {
        try {
            return new JSONObject(Download.text(site + path, MAX_BYTES));
        } catch (JSONException e) {
            throw new IOException("not a list", e);
        }
    }
}
