package tv.family.che;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** The site's preview pictures, downloaded once and kept on the TV. */
final class Pictures {
    /** The large picture of the selected video does not wait for the small ones. */
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3), LARGE = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int MAX_BYTES = 8_000_000;
    /** For the pictures of lists. Those of watched videos stay as long as the videos do, see History. */
    private static final long KEEP_MS = 7 * 24 * 3_600_000L, KEEP_BYTES = 100_000_000;

    /** The small ones shown last: they are there at once when somebody comes back to a list. */
    private static final LruCache<String, Bitmap> SHOWN = new LruCache<String, Bitmap>(
            (int) Math.min(48_000_000, Runtime.getRuntime().maxMemory() / 8)) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };

    private Pictures() { }

    /** Downloads the picture if it is not there yet, and says what came of it. */
    static void fetch(String address, File file, Consumer<String> result) {
        WORKERS.execute(() -> result.accept(load(address, file)));
    }

    /** If it is cancelled, the picture does not appear any more. */
    static Future<?> show(String address, File file, ImageView view) {
        Bitmap known = SHOWN.get(key(file));
        if (known != null) {
            view.setImageBitmap(known);
            return CompletableFuture.completedFuture(null);
        }
        Future<?>[] mine = new Future<?>[1];
        mine[0] = load(WORKERS, address, file, 400, bitmap -> {
            if (bitmap != null) SHOWN.put(key(file), bitmap);
            if (!mine[0].isCancelled()) view.setImageBitmap(bitmap);
        });
        return mine[0];
    }

    /** A watched video gets a new picture in the same file. */
    private static String key(File file) { return file.getPath() + file.lastModified(); }

    /** A video needs the memory. */
    static void forget() { SHOWN.evictAll(); }

    /** A folder for the pictures of a list. Old ones are deleted. */
    static File folder(Context context, String name) {
        File folder = new File(context.getCacheDir(), name);
        folder.mkdirs();
        WORKERS.execute(() -> {
            File[] files = folder.listFiles();
            if (files == null) return;
            Map<File, Long> ages = new HashMap<>(); // they could change while sorting
            for (File file : files) ages.put(file, file.lastModified());
            Arrays.sort(files, (a, b) -> Long.compare(ages.get(b), ages.get(a)));
            long now = System.currentTimeMillis(), bytes = 0;
            for (File file : files) {
                bytes += file.length();
                if (now - ages.get(file) > KEEP_MS || bytes > KEEP_BYTES) file.delete();
            }
        });
        return folder;
    }

    static File in(File folder, String address) { return new File(folder, Integer.toHexString(address.hashCode()) + ".jpg"); }

    /** Gives the picture, in about the given width, to the main thread; null if there is none. */
    static void loadLarge(String address, File file, int width, Consumer<Bitmap> result) { load(LARGE, address, file, width, result); }

    private static Future<?> load(ExecutorService worker, String address, File file, int width, Consumer<Bitmap> result) {
        return worker.submit(() -> {
            load(address, file);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, options.outWidth / width)));
            Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
            MAIN.post(() -> result.accept(bitmap));
        });
    }

    private static String load(String address, File file) {
        if (file.exists()) return "is there";
        if (!address.startsWith("https://")) return "has no address";
        try {
            Download.file(address, file, MAX_BYTES, total -> { });
            return "downloaded";
        } catch (IOException e) {
            return "failed: " + e;
        }
    }
}
