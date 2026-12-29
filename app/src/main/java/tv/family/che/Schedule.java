package tv.family.che;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** What the TV channel Че broadcasts today and tomorrow, from the site's programme page. */
final class Schedule {
    /** A day on TV begins at about 6:20 in Moscow, which is 3:20 UTC all year round. */
    private static final long DAY_BEGINS_MS = 200 * 60_000, DAY_MS = 24 * 3_600_000;
    private static final long LOAD_AGAIN_MS = 30 * 60_000;

    static final class Item {
        String id, show, episode, image;
        /** The show's page and the exact episode's. Either may be empty: then the site does not have it. */
        String page, address;
        /** The end is the beginning of the next item. */
        long start, end;
        /** How long one episode takes, with the advertising. In a longer slot others of the show follow. */
        long episodeMs;

        boolean isOn(long now) { return start <= now && now < end; }
    }

    private static String site = BuildConfig.START_URL.replaceAll("(//[^/]+).*", "$1");
    private static Schedule last;
    private static long lastLoaded;

    /** One list per day. */
    final List<List<Item>> days = new ArrayList<>();
    final List<Item> items = new ArrayList<>();

    Schedule(List<List<Item>> days) {
        for (List<Item> day : days) items.addAll(day);
        // The site only states when the first episode ends, although the slot goes on until the next item.
        for (int i = 0; i + 1 < items.size(); i++) items.get(i).end = items.get(i + 1).start;
        items.removeIf(item -> item.end <= item.start); // sometimes two begin at the same time
        for (List<Item> day : days) {
            day.retainAll(items);
            if (!day.isEmpty()) this.days.add(day);
        }
    }

    /** Not on the main thread. If the site cannot be reached, what is already known has to do. */
    static synchronized Schedule load(long now) throws IOException {
        if (last != null && Math.abs(now - lastLoaded) < LOAD_AGAIN_MS && last.at(now) != null) return last;
        try {
            List<List<Item>> days = new ArrayList<>();
            days.add(day(now));
            days.add(day(now + DAY_MS));
            Schedule loaded = new Schedule(days);
            if (loaded.items.isEmpty()) throw new IOException("the schedule is empty");
            last = loaded;
            lastLoaded = now;
        } catch (IOException e) {
            if (last == null || last.at(now) == null) throw e;
        }
        return last;
    }

    private static List<Item> day(long time) throws IOException {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        String address = site + "/api/schedule?data%5Bdate%5D=" + date.format(new Date(time - DAY_BEGINS_MS));
        try {
            return parse(Download.text(address, 2_000_000));
        } catch (JSONException e) {
            throw new IOException("not a schedule", e);
        }
    }

    static List<Item> parse(String text) throws JSONException {
        List<Item> items = new ArrayList<>();
        JSONArray array = new JSONObject(text).getJSONArray("ITEMS");
        for (int i = 0; i < array.length(); i++) {
            JSONObject json = array.getJSONObject(i);
            Item item = new Item();
            item.id = json.optString("id");
            item.show = json.optString("title").trim();
            item.episode = text(json, "episode_name");
            item.image = text(json, "picture");
            item.page = text(json, "url");
            item.address = text(json, "episode_url");
            item.start = json.getLong("time_start") * 1000;
            item.end = json.getLong("time_end") * 1000;
            item.episodeMs = item.end - item.start;
            if (item.episodeMs > 0) items.add(item);
        }
        Collections.sort(items, (a, b) -> Long.compare(a.start, b.start));
        return items;
    }

    private static String text(JSONObject json, String name) {
        return json.isNull(name) ? "" : json.optString(name).trim();
    }

    /** What is on now, or what comes next; null if that is not known. */
    Item at(long now) {
        for (Item item : items) if (now < item.end) return item;
        return null;
    }

    Item find(String id) {
        for (Item item : items) if (item.id.equals(id)) return item;
        return null;
    }
}
