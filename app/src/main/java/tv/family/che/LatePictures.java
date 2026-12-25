package tv.family.che;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import java.io.ByteArrayInputStream;
import java.util.Collections;

/** Keeps the site's pictures back until the video runs. pictures.js then loads them. */
final class LatePictures {
    private static final long LONGEST_MS = 12_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable load = this::load;
    private volatile boolean waiting; // also read by the WebView's background threads
    private WebView web;

    /** To be called before the page is loaded. */
    void hold(WebView webView) {
        cancel();
        if (!PlayerBridge.isSupported()) return; // pictures.js would be missing
        web = webView;
        waiting = true;
        handler.postDelayed(load, LONGEST_MS);
    }

    /** The answer to a request for a picture that has to wait, otherwise null. */
    WebResourceResponse answer(Uri uri) {
        if (!waiting || !AdBlocker.isPicture(uri)) return null;
        return new WebResourceResponse("text/plain", "utf-8", 404, "Later",
                Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(new byte[0]));
    }

    void load() {
        if (!waiting) return;
        WebView page = web;
        cancel();
        page.evaluateJavascript("window.__chePictures && __chePictures()", null);
    }

    void cancel() {
        waiting = false;
        web = null;
        handler.removeCallbacks(load);
    }
}
