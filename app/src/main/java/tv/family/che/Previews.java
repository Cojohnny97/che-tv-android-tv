package tv.family.che;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.LruCache;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Small pictures of the video, one every ten seconds, to show where a skip leads. They are loaded
 * while the video runs, because one takes too long to wait for it while an arrow is held. The
 * video itself always comes first.
 */
final class Previews {
    static final long EVERY_MS = 10_000;
    /** So much of the video has to be loaded ahead before pictures are. */
    private static final long AHEAD_MS = 15_000;
    /** Between two pictures, so that the video gets most of the TV's slow processor. */
    static long pauseMs = 150;
    /** After an error, before trying again; each further one doubles it. */
    static long retryMs = 1000;
    private static final long MAX_RETRY_MS = 30_000;
    /** In a row, about a minute and a half. A single picture is left out sooner. */
    private static final int MAX_FAILURES = 8, MAX_TRIES = 3;
    private static final int MAX_LIST_BYTES = 8_000_000, MAX_PICTURE_BYTES = 1_000_000;

    /** Makes a JPEG file out of one picture of the video. */
    interface Decoder {
        byte[] jpeg(byte[] piece) throws Exception;
        void release();
    }

    /** Where a picture is: a part of a piece of the video. */
    static final class Place {
        final String address;
        final long timeMs;
        final int from, length;

        Place(String address, long timeMs, int from, int length) {
            this.address = address;
            this.timeMs = timeMs;
            this.from = from;
            this.length = length;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Supplier<Decoder> decoders;
    private final Consumer<String> report;
    private final Runnable changed;
    /** The ones on the screen, ready to be drawn. */
    private final LruCache<Integer, Bitmap> drawn = new LruCache<>(12);

    private String id = "", address;
    private Loader loader;

    Previews(Supplier<Decoder> decoders, Consumer<String> report, Runnable changed) {
        this.decoders = decoders;
        this.report = report;
        this.changed = changed;
    }

    /** The page has found the list of pictures of this video. */
    void found(String id, String address) {
        if (id.equals(this.id) && address.equals(this.address)) return;
        stop();
        loader = null;
        drawn.evictAll();
        this.id = id;
        this.address = address;
    }

    /** Called about once per second while the video is on the screen. */
    void update(PlayerBridge.State state) {
        if (address == null || !state.id.equals(id)) return;
        if (loader == null && "buffering".equals(state.name)) return; // the video is still starting
        if (loader == null || loader.stopped && !loader.complete) {
            Loader before = loader;
            loader = new Loader(address, state.durationMs, before);
            new Thread(loader, "previews").start();
        }
        long ahead = state.bufferedMs - state.positionMs;
        loader.follow(state.positionMs, ahead >= AHEAD_MS || state.bufferedMs >= state.durationMs - 1000
                || "paused".equals(state.name));
    }

    /** Whether there are pictures for this video. */
    boolean isReady(PlayerBridge.State state) {
        return state != null && state.id.equals(id) && loader != null && loader.places != null;
    }

    int count() { return loader == null || loader.places == null ? 0 : loader.places.size(); }

    /** The number of the picture that is shown for this time. */
    int number(long positionMs) {
        return Math.max(0, Math.min(count() - 1, Math.round(positionMs / (float) EVERY_MS)));
    }

    /**
     * Where the video has to go on to continue with the picture that is shown for this time: a moment
     * after it begins, or the end of the scene before could still be seen.
     */
    long start(long positionMs) {
        int number = number(positionMs);
        long planned = number * EVERY_MS, real = loader.places.get(number).timeMs;
        return (Math.abs(real - planned) < EVERY_MS / 2 ? real : planned) + 100;
    }

    /** A skip is being chosen: what is around this time is needed now. */
    void hurry(long positionMs) { if (loader != null) loader.hurry(positionMs); }

    void relax() { if (loader != null) loader.relax(); }

    /** The picture number so-and-so, or null as long as it is not loaded. */
    Bitmap get(int number) {
        Bitmap bitmap = drawn.get(number);
        if (bitmap != null || number < 0 || number >= count()) return bitmap;
        byte[] jpeg = loader.pictures[number];
        if (jpeg == null) return null;
        bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (bitmap != null) drawn.put(number, bitmap);
        return bitmap;
    }

    /** What is loaded stays; the rest follows when the video goes on. */
    void stop() { if (loader != null) loader.stop(); }

    private final class Loader implements Runnable {
        private static final int LIST = -1, NONE = -2;
        private final String address;
        private final long durationMs;
        volatile List<Place> places;
        volatile byte[][] pictures;
        volatile boolean stopped, complete;
        private int[] failed;
        private long positionMs;
        private boolean hurry, videoIsFine;

        Loader(String address, long durationMs, Loader before) {
            this.address = address;
            this.durationMs = durationMs;
            if (before == null || before.places == null) return;
            places = before.places;
            pictures = before.pictures;
            failed = new int[pictures.length];
        }

        synchronized void follow(long positionMs, boolean videoIsFine) {
            this.videoIsFine = videoIsFine;
            if (!hurry) this.positionMs = positionMs;
            notifyAll();
        }

        synchronized void hurry(long positionMs) {
            hurry = true;
            this.positionMs = positionMs;
            notifyAll();
        }

        synchronized void relax() { hurry = false; }

        synchronized void stop() {
            stopped = true;
            notifyAll();
        }

        /** Waits for its turn. The next one is the missing one nearest to the position. */
        private synchronized int next() throws InterruptedException {
            if (places == null) return LIST; // it is short, and without it nothing can be shown
            if (!hurry) wait(pauseMs);
            while (!stopped && !hurry && !videoIsFine) wait();
            giveWay(!hurry);
            int best = NONE;
            long nearest = Long.MAX_VALUE;
            for (int i = 0; i < pictures.length; i++) {
                long distance = Math.abs(i * EVERY_MS - positionMs);
                if (pictures[i] != null || failed[i] >= MAX_TRIES || distance >= nearest) continue;
                nearest = distance;
                best = i;
            }
            return best;
        }

        /** Lets everything else go first, unless someone is waiting for the pictures. */
        private void giveWay(boolean yes) {
            Process.setThreadPriority(yes ? Process.THREAD_PRIORITY_BACKGROUND : Process.THREAD_PRIORITY_DEFAULT);
        }

        /** The connection can break for a moment. If someone is skipping, it does not wait long. */
        private synchronized void waitAfter(int failures) throws InterruptedException {
            long start = System.nanoTime();
            while (!stopped) {
                long wait = hurry ? retryMs : Math.min(MAX_RETRY_MS, retryMs << failures - 1);
                long left = wait - (System.nanoTime() - start) / 1_000_000;
                if (left <= 0) return;
                wait(left);
            }
        }

        @Override public void run() {
            int failures = 0;
            giveWay(true);
            Decoder decoder = decoders.get(); // its own: the loader before may not have ended yet
            try {
                while (!stopped && !complete) {
                    int number = next();
                    if (stopped) break;
                    if (number == NONE) {
                        complete = true;
                        report.accept("previews are complete: " + pictures.length);
                        break;
                    }
                    try {
                        if (number == LIST) readList();
                        else {
                            Place place = places.get(number);
                            pictures[number] = decoder.jpeg(Download.part(place.address, place.from, place.length));
                            main.post(changed);
                        }
                        failures = 0;
                    } catch (InterruptedException e) {
                        throw e;
                    } catch (Exception e) {
                        if (number != LIST) failed[number]++;
                        else if (e instanceof IllegalArgumentException) throw e; // a wrong list stays wrong
                        complete = ++failures >= MAX_FAILURES; // not again and again
                        report.accept((number == LIST ? "no previews" : "no preview " + number)
                                + (complete ? ": " : " yet: ") + e);
                        if (!complete) waitAfter(failures);
                    }
                }
            } catch (Exception e) {
                complete = true;
                report.accept("no previews: " + e);
            } finally {
                stopped = true;
                decoder.release();
            }
        }

        private void readList() throws IOException {
            List<Place> all = parse(Download.text(address, MAX_LIST_BYTES), address);
            if (all.isEmpty()) throw new IllegalArgumentException("empty list");
            // Not the list of something that is shown before the video.
            long end = all.get(all.size() - 1).timeMs;
            if (Math.abs(end - durationMs) > 30_000) throw new IllegalArgumentException("list is for " + end / 1000 + " s");
            List<Place> chosen = choose(all, durationMs);
            failed = new int[chosen.size()];
            pictures = new byte[chosen.size()][];
            places = chosen;
            main.post(changed);
            report.accept("previews: " + chosen.size() + " of " + all.size());
        }
    }

    /** All pictures of a list as described in RFC 8216, "EXT-X-I-FRAMES-ONLY". */
    static List<Place> parse(String list, String address) throws IOException {
        List<Place> places = new ArrayList<>();
        double time = 0, lasts = 0;
        int from = 0, length = 0;
        for (String line : list.split("\\r?\\n")) {
            if (line.startsWith("#EXTINF:")) {
                lasts = Double.parseDouble(line.substring(8).split(",")[0].trim());
            } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                String[] range = line.substring(17).trim().split("@");
                if (range.length != 2) throw new IllegalArgumentException("unknown list");
                length = Integer.parseInt(range[0]);
                from = Integer.parseInt(range[1]);
            } else if (!line.isEmpty() && line.charAt(0) != '#') {
                if (length > 0 && length <= MAX_PICTURE_BYTES) {
                    places.add(new Place(new URL(new URL(address), line).toString(), Math.round(time * 1000), from, length));
                }
                time += lasts;
                length = 0;
            }
        }
        return places;
    }

    /** For every ten seconds the picture that is shown then. */
    static List<Place> choose(List<Place> all, long durationMs) {
        List<Place> chosen = new ArrayList<>();
        int at = 0;
        for (long time = 0; time < durationMs; time += EVERY_MS) {
            while (at + 1 < all.size() && all.get(at + 1).timeMs <= time + 500) at++;
            chosen.add(all.get(at));
        }
        return chosen;
    }
}
