package tv.family.che;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.LongConsumer;

/** Fetches files and texts; not to be used on the main thread. */
final class Download {
    private Download() { }

    /** The file only appears once it is complete. */
    static void file(String address, File file, long maxBytes, LongConsumer progress) throws IOException {
        File part = new File(file.getPath() + "." + Thread.currentThread().getId());
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                copy(address, out, maxBytes, progress);
            }
            if (!part.renameTo(file)) throw new IOException("could not be saved");
        } finally {
            part.delete();
        }
    }

    static String text(String address, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(address, out, maxBytes, total -> { });
        return out.toString("UTF-8");
    }

    private static void copy(String address, OutputStream out, long maxBytes, LongConsumer progress)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        try (InputStream in = connection.getInputStream()) {
            byte[] buffer = new byte[32768];
            long total = 0;
            for (int n; (n = in.read(buffer)) > 0; out.write(buffer, 0, n)) {
                if ((total += n) > maxBytes) throw new IOException("too large");
                progress.accept(total);
            }
        } finally {
            connection.disconnect();
        }
    }
}
