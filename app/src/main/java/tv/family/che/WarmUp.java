package tv.family.che;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * Gets Android's WebView going while somebody looks at a list. On an old TV it takes four seconds until its
 * first page can be opened, and that would be added to the start of the first video.
 */
final class WarmUp {
    /** So long after the last key: part of it is on the main thread and must not disturb anybody. */
    private static final long QUIET_MS = 1200;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable waiting;
    /** Has to stay, because the process for the pages ends with the last page. */
    private static WebView page;

    private WarmUp() { }

    /** After every key and when a list appears. */
    static void soon(Context context) {
        if (page != null) return;
        cancel();
        Context app = context.getApplicationContext();
        waiting = () -> {
            Runnable mine = waiting;
            new Thread(() -> {
                try {
                    WebSettings.getDefaultUserAgent(app); // loads most of it without the main thread
                } catch (RuntimeException e) {
                    return; // Android is just updating it, or there is none
                }
                MAIN.post(() -> { if (mine == waiting) open(app); });
            }).start();
        };
        MAIN.postDelayed(waiting, QUIET_MS);
    }

    private static void open(Context app) {
        page = new WebView(app);
        page.loadUrl("about:blank");
    }

    static void cancel() {
        if (waiting != null) MAIN.removeCallbacks(waiting);
        waiting = null;
    }

    /** A video has its own page now, or another app needs the memory. */
    static void release() {
        cancel();
        if (page != null) page.destroy();
        page = null;
    }
}
