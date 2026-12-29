package tv.family.che;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which programmes the site plays here. For some the owner of the rights has excluded other countries
 * than Russia, and the site only says so when it is asked to play them. So the app remembers it, for a
 * whole season at a time: what applies to one episode has always applied to its season.
 */
final class Availability {
    enum State { UNKNOWN, PLAYS, BLOCKED, MISSING }

    /** After this time a programme gets another chance. Until then nobody has to wait for it again. */
    private static final long TRY_AGAIN_MS = 14L * 24 * 3_600_000;
    /** Seen from Germany on 29 December 2026, so that the marks are there from the beginning. */
    private static final long SEEN = 1_798_502_400_000L;
    private static final String[] BLOCKED = { "/serials/soldatyi/3-sezon", "/serials/soldatyi/17-sezon",
            "/show/100500/10-sezon", "/show/100500/11-sezon", "/show/100500/12-sezon" };
    private static final String[] PLAYS = { "/show/100500/13-sezon", "/show/100500/2025-sezon", "/show/100500/2026-sezon" };
    private static final String[] MISSING = { "/show/dalnoboyschiki" };

    /** The show and, if the address has one, the season: /show/100500 and 12-sezon. */
    private static final Pattern ADDRESS = Pattern.compile("(?:https?://[^/]+)?(/[^/?#]+/[^/?#]+)(?:/([^/?#]+)/[^/?#]+)?.*");

    private final SharedPreferences prefs;

    Availability(Context context) {
        prefs = context.getSharedPreferences("availability", Context.MODE_PRIVATE);
        if (prefs.contains("begun")) return;
        SharedPreferences.Editor edit = prefs.edit().putBoolean("begun", true);
        for (String key : BLOCKED) edit.putString(key, State.BLOCKED + " " + SEEN);
        for (String key : PLAYS) edit.putString(key, State.PLAYS + " " + SEEN);
        for (String key : MISSING) edit.putString(key, State.MISSING + " " + SEEN);
        edit.apply();
    }

    void remember(String address, State state) {
        String key = key(address);
        if (!key.isEmpty()) prefs.edit().putString(key, state + " " + System.currentTimeMillis()).apply();
    }

    /** What is known about a programme before anything has been loaded. */
    State of(Schedule.Item item) {
        if (item.page.isEmpty() && item.address.isEmpty()) return State.MISSING;
        String show = show(item.address.isEmpty() ? item.page : item.address);
        if (known(show) == State.MISSING) return State.MISSING;
        return item.address.isEmpty() ? ofShow(show) : of(item.address);
    }

    /** What is known about an episode: about its season or else about the show's other seasons. */
    State of(String address) {
        State season = known(key(address));
        return season != State.UNKNOWN ? season : ofShow(show(address));
    }

    /** If two seasons are blocked and none has played, the whole show is taken to be blocked. */
    private State ofShow(String show) {
        int blocked = 0;
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(show + "/")) continue;
            State season = known(key);
            if (season == State.PLAYS) return State.PLAYS;
            if (season == State.BLOCKED) blocked++;
        }
        return blocked > 1 ? State.BLOCKED : State.UNKNOWN;
    }

    /** It was long ago that something of this show was refused: the rights may have changed. */
    boolean isWorthATry(Schedule.Item item) {
        String show = show(item.address.isEmpty() ? item.page : item.address);
        long last = 0;
        for (String key : prefs.getAll().keySet()) {
            boolean same = !show.isEmpty() && (key.equals(show) || key.startsWith(show + "/"));
            if (same && known(key) != State.PLAYS) last = Math.max(last, Long.parseLong(value(key)[1]));
        }
        return last > 0 && System.currentTimeMillis() - last > TRY_AGAIN_MS;
    }

    private State known(String key) {
        String[] value = value(key);
        return value.length < 2 ? State.UNKNOWN : State.valueOf(value[0]);
    }

    /** The state and since when it is known. */
    private String[] value(String key) { return "begun".equals(key) ? new String[0] : prefs.getString(key, "").split(" "); }

    static String show(String address) {
        Matcher matcher = ADDRESS.matcher(address);
        return matcher.matches() ? matcher.group(1) : "";
    }

    /** The site writes both 12-sezon and 12_sezon. */
    private static String key(String address) {
        Matcher matcher = ADDRESS.matcher(address);
        if (!matcher.matches()) return "";
        return matcher.group(2) == null ? matcher.group(1) : matcher.group(1) + "/" + matcher.group(2).replace('_', '-');
    }
}
