package tv.family.che;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The recently watched videos. Everything stays on the TV. */
final class History {
    static final int MAX_ENTRIES = 60;

    /** Headings such as "Шоу Влад решает 4 сезон", which the site shows for some episodes. */
    private static final Pattern WITH_SEASON = Pattern.compile(
            "(?:(?:шоу|сериал|фильм)\\s+)?(.+?)[\\s.,:–—-]+\\d+\\s*(?:сезон|выпуск|серия).*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The show's plain name, so that all its episodes are in one row. */
    static String showName(String heading) {
        Matcher matcher = WITH_SEASON.matcher(heading.trim());
        return matcher.matches() ? matcher.group(1) : heading.trim();
    }

    static final class Entry {
        /** The video's number in the site's player, for example 843/3040037. */
        String id;
        /** The page with the player. All episodes of a show share one page. */
        String page;
        String show, title, image;
        long positionMs, durationMs;

        /** The page's address together with the episode; see episodes.js. */
        String address() { return page + "#chetv=" + id; }

        boolean isFinished() {
            return durationMs > 0 && positionMs > durationMs - Math.max(30_000, durationMs / 33);
        }
    }

    private final SharedPreferences prefs;
    private final File thumbnails;

    History(Context context) {
        prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE);
        thumbnails = new File(context.getFilesDir(), "thumbnails");
    }

    /** Newest first. */
    List<Entry> list() {
        List<Entry> entries = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("entries", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject json = array.getJSONObject(i);
                Entry entry = new Entry();
                entry.id = json.optString("id");
                if (entry.id.isEmpty()) continue; // up to 1.4 pages were remembered, not videos
                entry.page = json.getString("page");
                entry.show = showName(json.optString("show"));
                entry.title = json.optString("title");
                entry.image = json.optString("image");
                entry.positionMs = json.optLong("position");
                entry.durationMs = json.optLong("duration");
                entries.add(entry);
            }
        } catch (JSONException e) {
            entries.clear();
        }
        return entries;
    }

    Entry find(String id) {
        for (Entry entry : list()) if (entry.id.equals(id)) return entry;
        return null;
    }

    /** The video of this show that was watched last, or null. */
    Entry latest(String page) {
        for (Entry entry : list()) if (Shows.pageOf(entry.page).equals(Shows.pageOf(page))) return entry;
        return null;
    }

    void save(Entry entry) {
        List<Entry> entries = list();
        entries.removeIf(old -> old.id.equals(entry.id));
        entries.add(0, entry);
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);
        write(entries);
    }

    void remove(String id) {
        List<Entry> entries = list();
        entries.removeIf(old -> old.id.equals(id));
        write(entries);
    }

    File thumbnail(String id) {
        thumbnails.mkdirs();
        return new File(thumbnails, id.replace('/', '-') + ".jpg");
    }

    void saveThumbnail(String id, Bitmap bitmap) {
        try (FileOutputStream out = new FileOutputStream(thumbnail(id))) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
        } catch (IOException ignored) {
            // The card is shown without a picture.
        }
    }

    /** Deletes the pictures of videos that are no longer in the list. */
    void cleanUp() {
        Set<String> needed = new HashSet<>();
        for (Entry entry : list()) needed.add(thumbnail(entry.id).getName());
        File[] files = thumbnails.listFiles();
        if (files != null) for (File file : files) if (!needed.contains(file.getName())) file.delete();
    }

    private void write(List<Entry> entries) {
        JSONArray array = new JSONArray();
        try {
            for (Entry entry : entries) {
                array.put(new JSONObject().put("id", entry.id).put("page", entry.page).put("show", entry.show)
                        .put("title", entry.title).put("image", entry.image)
                        .put("position", entry.positionMs).put("duration", entry.durationMs));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString("entries", array.toString()).apply();
    }
}
