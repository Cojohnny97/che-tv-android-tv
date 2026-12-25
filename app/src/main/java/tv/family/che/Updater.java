package tv.family.che;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Finds the newest version among the releases of a public GitHub repository and installs it.
 * Android itself only accepts it if it is signed with the same key as the installed app.
 */
final class Updater {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long MAX_BYTES = 100_000_000;

    /** Told why an installation ended without a new version; null if Android took over with a question. */
    private static Consumer<String> failed;

    static final class Version {
        String name, notes, address;
        long size;
    }

    private Updater() { }

    /** Calls back on the main thread, and only if there is something newer. */
    static void check(Consumer<Version> found) {
        if (BuildConfig.UPDATES.isEmpty()) return;
        WORKER.execute(() -> {
            try {
                Version version = parse(Download.text(BuildConfig.UPDATES, 1_000_000), BuildConfig.VERSION_NAME);
                if (version != null) MAIN.post(() -> found.accept(version));
            } catch (IOException | JSONException e) {
                // No internet or nothing published yet: ask again next time.
            }
        });
    }

    /** GitHub's description of the latest release; null if it is not newer or has no APK. */
    static Version parse(String json, String installed) throws JSONException {
        JSONObject release = new JSONObject(json);
        Version version = new Version();
        version.name = release.getString("tag_name").replaceFirst("^[^0-9]+", "");
        version.notes = release.isNull("body") ? "" : release.optString("body").trim();
        if (!isNewer(version.name, installed)) return null;
        JSONArray files = release.getJSONArray("assets");
        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.getJSONObject(i);
            if (!file.getString("name").endsWith(".apk")) continue;
            version.address = file.getString("browser_download_url");
            version.size = file.optLong("size");
            return version;
        }
        return null;
    }

    /** Compares number by number: 2.10 is newer than 2.9. */
    static boolean isNewer(String offered, String installed) {
        String[] a = offered.split("\\."), b = installed.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = number(a, i), y = number(b, i);
            if (x != y) return x > y;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        String digits = i < parts.length ? parts[i].replaceAll("[^0-9].*", "") : "";
        return digits.isEmpty() || digits.length() > 9 ? 0 : Integer.parseInt(digits);
    }

    /**
     * Downloads and installs. The app is closed by Android when the new version is in place.
     * onFailure is told the reason, or null once Android asks the person itself.
     */
    static void install(Context context, Version version, IntConsumer percent, Consumer<String> onFailure) {
        Context app = context.getApplicationContext();
        failed = onFailure;
        WORKER.execute(() -> {
            File file = new File(app.getCacheDir(), "update.apk");
            try {
                int[] shown = { -1 };
                Download.file(version.address, file, MAX_BYTES, total -> {
                    int now = version.size <= 0 ? 0 : (int) Math.min(100, total * 100 / version.size);
                    if (now == shown[0]) return;
                    shown[0] = now;
                    MAIN.post(() -> percent.accept(now));
                });
                PackageInfo info = app.getPackageManager().getPackageArchiveInfo(file.getPath(), 0);
                if (info == null || !app.getPackageName().equals(info.packageName)) {
                    throw new IOException("not this app");
                }
                hand(app, file);
            } catch (IOException | RuntimeException e) {
                MAIN.post(() -> fail(String.valueOf(e.getMessage())));
            } finally {
                file.delete();
            }
        });
    }

    private static void hand(Context app, File file) throws IOException {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(file.length());
        // The person has already agreed in the app. Older versions of Android ask once more.
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file);
                 OutputStream out = session.openWrite("app", 0, file.length())) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(app, id, new Intent(app, Result.class), flags)
                    .getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    private static void fail(String reason) {
        Consumer<String> listener = failed;
        failed = null;
        if (listener != null) listener.accept(reason);
    }

    /** Android's answer to the installation. */
    public static final class Result extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent question = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (question != null) context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                // Android goes on by itself from here, and does not always tell when it was cancelled.
                fail(null);
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                fail(status + " " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    }
}
