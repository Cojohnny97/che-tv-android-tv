package tv.family.che;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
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

    static String text(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) file.length());
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        return out.toString("UTF-8");
    }

    /** If there is no room for it, it is just not there next time. */
    static void save(String text, File file) {
        File part = new File(file.getPath() + "." + Thread.currentThread().getId());
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(text.getBytes("UTF-8"));
        } catch (IOException e) {
            part.delete();
            return;
        }
        part.renameTo(file);
    }

    /** A part of a file. The connection stays open for the next one. */
    static byte[] part(String address, int from, int length) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setRequestProperty("Range", "bytes=" + from + "-" + (from + length - 1));
        if (connection.getResponseCode() != HttpURLConnection.HTTP_PARTIAL) {
            connection.disconnect(); // otherwise the whole file would come
            throw new IOException("answer " + connection.getResponseCode());
        }
        byte[] part = new byte[length];
        try (InputStream in = connection.getInputStream()) {
            int total = 0;
            for (int n; total < length && (n = in.read(part, total, length - total)) > 0; ) total += n;
            if (total < length) throw new IOException("only " + total + " of " + length + " bytes");
            in.read(); // the end, so that the connection can be used again
        }
        return part;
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
