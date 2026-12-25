package tv.family.che;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The site's preview pictures of the watched videos, downloaded once and kept on the TV. */
final class Pictures {
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3);
    private static final int MAX_BYTES = 8_000_000;

    private Pictures() { }

    /** Downloads the picture if it is not there yet, and says what came of it. */
    static void fetch(String address, File file, Consumer<String> result) {
        WORKERS.execute(() -> result.accept(load(address, file)));
    }

    static void show(String address, File file, ImageView view) {
        WORKERS.execute(() -> {
            load(address, file);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, options.outWidth / 400)));
            Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
            if (bitmap != null) view.post(() -> view.setImageBitmap(bitmap));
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
