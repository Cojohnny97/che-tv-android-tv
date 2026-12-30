package tv.family.che;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Notes for finding problems, in a file on the TV that is started anew each time the site is
 * opened. Addresses are noted without their parameters; no cookies or typed text.
 */
final class Report {
    private static final int MAX_BYTES = 2_000_000;

    private final File file;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private final Set<String> seen = new HashSet<>();
    private int size;

    Report(Context context) {
        file = new File(context.getExternalFilesDir(null), "report.txt");
        WRITER.execute(file::delete);
    }

    void add(String line) {
        long ms = System.currentTimeMillis() % 86_400_000, now = ms / 1000;
        WRITER.execute(() -> {
            byte[] bytes = String.format(Locale.ROOT, "%02d:%02d:%02d.%03d %s%n", now / 3600, now / 60 % 60, now % 60, ms % 1000, line).getBytes();
            if (size + bytes.length > MAX_BYTES) return;
            size += bytes.length;
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(bytes);
            } catch (IOException ignored) {
                // Without the report the app works all the same.
            }
        });
    }

    /** Notes each address once. Called from the WebView's background threads. */
    synchronized void request(Uri uri, boolean blocked) {
        String address = uri.getHost() + uri.getPath();
        if (seen.size() < 4000 && seen.add(address)) add((blocked ? "BLOCKED " : "request ") + address);
    }
}
