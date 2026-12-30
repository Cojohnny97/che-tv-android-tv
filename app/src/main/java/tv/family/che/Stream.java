package tv.family.che;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The channel's programme, put together from the site's videos: decides what to play and from where.
 * Someone who joins gets what is on now, at about the same place. After that one programme follows the
 * other; what the site does not have, or does not play here, is left out.
 */
final class Stream {
    /** Whoever joins later than this before the end gets the next one. */
    private static final long MIN_REST_MS = 60_000, FROM_START_MS = 30_000;

    static final class Program {
        Schedule.Item item;
        /** A long slot has several episodes, of which the schedule only names the first. */
        int part, parts = 1;
        /** The episode's page, its number in the site's player and what to call it. */
        String address, video, name;
        long lengthMs;
        /** How far the time for this part has passed on TV, and how much there is; 0 is the beginning. */
        long intoMs, roomMs;
        /** Where it was left, or -1. */
        long leftAtMs = -1;
        /** Picked in the schedule, so what follows is not what is on now either. */
        boolean chosen;
        /** What should come instead, but cannot be shown here. */
        Schedule.Item missed;

        private void set(Page page) {
            video = page.video;
            lengthMs = page.lengthMs;
        }

        long startAt(long durationMs) {
            if (leftAtMs >= 0) return leftAtMs;
            if (roomMs <= 0) return 0;
            long at = durationMs * intoMs / roomMs;
            return at < FROM_START_MS ? 0 : Math.min(at, Math.max(0, durationMs - MIN_REST_MS));
        }

        /** How much of it is over on TV, from 0 to 1. */
        float over() { return roomMs <= 0 ? 0 : (float) intoMs / roomMs; }

        private boolean isAlmostOver() { return lengthMs > 0 && roomMs > 0 && lengthMs - lengthMs * intoMs / roomMs < MIN_REST_MS; }
    }

    interface Listener {
        /** This one is being looked up. */
        void onTrying(Schedule.Item item);
        void onProgram(Program program);
        /** No programme could be found; perhaps there is no connection. */
        void onNothing(String reason);
    }

    /** An episode's or a show's page, as far as it matters here. */
    static final class Page {
        private static final Pattern VIDEO = Pattern.compile("/player/(\\d+/\\d+)");
        private static final Pattern LENGTH = Pattern.compile("\"video:duration\"\\s+content=\"(\\d+)");
        private static final Pattern LINK = Pattern.compile("<a\\b[^>]*>");
        private static final Pattern HREF = Pattern.compile("href=\"(https?://[^\"]+/[^\"/]+/[^\"/]+/[^\"/]+)\"");

        final String video;
        final long lengthMs;
        final List<String> episodes = new ArrayList<>();

        Page(String html) {
            Matcher matcher = VIDEO.matcher(html);
            video = matcher.find() ? matcher.group(1) : "";
            matcher = LENGTH.matcher(html);
            lengthMs = matcher.find() ? Long.parseLong(matcher.group(1)) * 1000 : 0;
            for (matcher = LINK.matcher(html); matcher.find(); ) {
                String link = matcher.group();
                if (!link.contains("episode-link") && !link.contains("episode_card")) continue;
                Matcher href = HREF.matcher(link);
                if (href.find() && !episodes.contains(href.group(1))) episodes.add(href.group(1));
            }
        }

        /** null if the page does not exist. The site leads some dead links to the list of all shows. */
        static Page load(String address) throws IOException {
            try {
                return new Page(Download.text(address, 5_000_000));
            } catch (FileNotFoundException e) {
                return null;
            }
        }
    }

    private final Availability availability;
    private final SharedPreferences left;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Schedule schedule;
    private Program current;
    /** The newest command, and the one being carried out: what an older one finds is not wanted any more. */
    private int request;
    private volatile int working;

    Stream(Context context, Listener listener) {
        this.listener = listener;
        availability = new Availability(context);
        left = context.getSharedPreferences("stream", Context.MODE_PRIVATE);
    }

    // ---- Commands, from the main thread --------------------------------------------------------

    /** Plays what is on now, or a certain item of the schedule: from where it was left, or its beginning. */
    void join(String id) {
        run(() -> {
            long now = System.currentTimeMillis();
            schedule = Schedule.load(now);
            Schedule.Item item = id == null ? null : schedule.find(id);
            if (item == null) item = schedule.at(now);
            if (item == null) return null;
            boolean on = item.isOn(now), chosen = id != null && !on;
            Program program = chosen ? continued(item) : null;
            if (program == null) program = prepare(item, on ? now - item.start : 0, on);
            if (program != null && program.isAlmostOver()) program = next(program);
            if (program == null) {
                // What is on cannot be shown. Someone who has been here before is already further.
                Schedule.Item further = left.getBoolean("chosen", false) ? null : schedule.find(left.getString("id", ""));
                if (!chosen && further != null && further.start > item.start) program = continued(further);
                if (program == null) program = beside(item, 1);
                if (program != null) program.missed = item;
            }
            if (program != null) program.chosen = chosen;
            return program;
        });
    }

    void next() {
        Program before = current;
        if (before == null) join(null);
        else follow(before, () -> next(before));
    }

    void previous() {
        Program before = current;
        if (before != null) follow(before, () -> {
            Program program = beside(before.item, -1);
            return program != null ? program : prepare(before.item, 0, false);
        });
    }

    /** The site does not play the current one here. The same show may have others. */
    void blocked() {
        Program before = current;
        if (before == null) return;
        availability.remember(before.address, Availability.State.BLOCKED);
        follow(before, () -> {
            Program program = prepare(before.item, before.part * before.roomMs + before.intoMs, before.roomMs > 0);
            if (program == null) program = beside(before.item, 1);
            if (program != null && program.item != before.item) program.missed = before.item;
            return program;
        });
    }

    /** The current one is running: remembers how far. */
    void watched(long positionMs, long durationMs) {
        if (current == null) return;
        availability.remember(current.address, Availability.State.PLAYS);
        left.edit().putString("id", current.item.id).putInt("part", current.part).putInt("parts", current.parts)
                .putString("address", current.address).putLong("position", positionMs)
                .putLong("duration", durationMs).putBoolean("chosen", current.chosen).apply();
    }

    void close() {
        request++;
        worker.shutdownNow();
    }

    /** How much of an item has been watched, from 0 to 1; 0 if it is not the one watched last. */
    static float watchedPart(Context context, String id) {
        SharedPreferences left = context.getSharedPreferences("stream", Context.MODE_PRIVATE);
        if (!id.equals(left.getString("id", ""))) return 0;
        float part = (float) left.getLong("position", 0) / Math.max(1, left.getLong("duration", 1));
        return (left.getInt("part", 0) + part) / left.getInt("parts", 1);
    }

    // ---- In the background ---------------------------------------------------------------------

    private void follow(Program before, Callable<Program> search) {
        run(() -> {
            Program program = search.call();
            if (program != null) program.chosen = before.chosen;
            return program;
        });
    }

    private void run(Callable<Program> search) {
        if (worker.isShutdown()) return;
        int mine = ++request;
        worker.execute(() -> {
            working = mine;
            Program found = null;
            String reason = "";
            try {
                found = search.call();
            } catch (Exception e) {
                reason = String.valueOf(e);
            }
            Program program = found;
            String why = reason;
            main.post(() -> {
                if (mine != request) return;
                if (program != null) {
                    current = program;
                    listener.onProgram(program);
                } else {
                    listener.onNothing(why);
                }
            });
        });
    }

    private void trying(Schedule.Item item) {
        int mine = working;
        main.post(() -> { if (mine == request) listener.onTrying(item); });
    }

    private Program next(Program before) throws IOException {
        if (before.part + 1 < before.parts) {
            Program following = part(before, 1);
            if (following != null) return following;
        }
        return beside(before.item, 1);
    }

    /** The next item that can be shown, or the one before. */
    private Program beside(Schedule.Item item, int direction) throws IOException {
        schedule = Schedule.load(System.currentTimeMillis());
        int at = schedule.items.indexOf(schedule.find(item.id));
        for (int i = at + direction; at >= 0 && i >= 0 && i < schedule.items.size(); i += direction) {
            Program program = prepare(schedule.items.get(i), 0, false);
            if (program != null) return program;
        }
        return null;
    }

    /** Finds an item's video, or returns null if there is none that would play here. */
    private Program prepare(Schedule.Item item, long intoMs, boolean live) throws IOException {
        Availability.State state = availability.of(item);
        boolean refused = state == Availability.State.BLOCKED || state == Availability.State.MISSING;
        if (refused && !availability.isWorthATry(item)) return null;
        trying(item);
        Program program = new Program();
        program.item = item;
        program.address = item.address;
        program.name = item.episode;
        Page page = item.address.isEmpty() ? null : Page.load(item.address);
        if (page == null || page.video.isEmpty()) page = another(program);
        if (page == null || page.video.isEmpty()) return null;
        program.set(page);
        long slot = item.end - item.start;
        program.parts = Math.max(1, Math.round((float) slot / item.episodeMs));
        if (!live) return program;
        long room = slot / program.parts;
        int part = (int) Math.min(program.parts - 1, intoMs / room);
        if (part > 0) program = part(program, part);
        if (program == null) return null;
        program.roomMs = room;
        program.intoMs = intoMs - part * room;
        return program;
    }

    /** The site does not have the episode: another one of the show, always the same for this place in the schedule. */
    private Page another(Program program) throws IOException {
        Schedule.Item item = program.item;
        Page show = item.page.isEmpty() ? null : Page.load(item.page);
        if (show == null) return null;
        List<String> possible = new ArrayList<>();
        for (String address : show.episodes) {
            if (availability.of(address) != Availability.State.BLOCKED) possible.add(address);
        }
        if (possible.isEmpty()) {
            if (show.video.isEmpty()) availability.remember(item.page, Availability.State.MISSING);
            if (!show.episodes.isEmpty() || program.part > 0) return null;
            program.address = item.page; // a film has only this page
            return show;
        }
        // The page begins with the newest episode, so going back in the list is going on in the show.
        program.address = possible.get((int) Math.floorMod(item.start / 300_000 - program.part, (long) possible.size()));
        program.name = name(program.address);
        return Page.load(program.address);
    }

    /** One of the episodes that follow in the same slot. */
    private Program part(Program from, int further) throws IOException {
        Program program = new Program();
        program.item = from.item;
        program.part = from.part + further;
        program.parts = from.parts;
        program.address = following(from.address, further);
        Page page = program.address == null ? null : Page.load(program.address);
        if (page != null && !page.video.isEmpty()) program.name = name(program.address);
        else page = another(program); // the season is over
        if (page == null || page.video.isEmpty()) return null;
        program.set(page);
        return program;
    }

    /** The item that was left, or null if it is another one or was watched to its end. */
    private Program continued(Schedule.Item item) throws IOException {
        long position = left.getLong("position", 0), duration = left.getLong("duration", 0);
        if (!item.id.equals(left.getString("id", "")) || duration - position < MIN_REST_MS) return null;
        String address = left.getString("address", "");
        if (availability.of(address) == Availability.State.BLOCKED) return null;
        trying(item);
        Page page = Page.load(address);
        if (page == null || page.video.isEmpty()) return null;
        Program program = new Program();
        program.item = item;
        program.part = left.getInt("part", 0);
        program.parts = left.getInt("parts", 1);
        program.address = address;
        program.set(page);
        program.name = address.equals(item.address) ? item.episode : name(address);
        program.leftAtMs = position;
        return program;
    }

    private static final Pattern NUMBER = Pattern.compile("(.*[^\\d])(\\d+)([^/\\d]*)");

    /** The site numbers the episodes: after .../67-vypusk comes .../68-vypusk. */
    static String following(String address, int further) {
        Matcher matcher = NUMBER.matcher(address);
        if (!matcher.matches()) return null;
        return matcher.group(1) + (Long.parseLong(matcher.group(2)) + further) + matcher.group(3);
    }

    /** "68 выпуск", as the site calls it; empty for an episode without a number. */
    static String name(String address) {
        Matcher matcher = NUMBER.matcher(address);
        if (!matcher.matches()) return "";
        String word = matcher.group(3);
        return word.contains("seri") ? matcher.group(2) + " серия" : word.contains("usk") ? matcher.group(2) + " выпуск" : "";
    }
}
