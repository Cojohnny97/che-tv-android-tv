package tv.family.che;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Measures how long the video watched last takes to start, in several ways, one after the other.
 * It can only be opened with adb and does not change the list of watched videos.
 */
public final class StartTest extends Activity {
    enum Way {
        BEFORE("as in version 2.0"),
        NOW("as now"),
        NO_PICTURES("without pictures and fonts");

        final String label;
        Way(String label) { this.label = label; }
    }

    /** When things happened after the start of a run, in milliseconds; 0 is "not at all". */
    static final class Run {
        Way way;
        long player, addresses, list, piece, picture, steady, at;
        String problem = "";
    }

    static final int ROUNDS = 6;
    private static final long GIVE_UP_MS = 40_000, STEADY_MS = 1500, PAUSE_MS = 1500;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Way> plan = new ArrayList<>();
    final List<Run> runs = new ArrayList<>();
    private final Runnable giveUp = () -> finishRun("did not start");
    private FrameLayout root;
    private TextView text;
    private WebView web;
    private final LatePictures pictures = new LatePictures();
    private History.Entry video;
    private volatile Run run;
    private long started, playingSince;
    private int number;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        text = new TextView(this);
        text.setTextColor(Color.WHITE);
        text.setTextSize(16);
        text.setTypeface(Typeface.MONOSPACE);
        text.setBackgroundColor(0xDD000000);
        int space = (int) (24 * getResources().getDisplayMetrics().density);
        text.setPadding(space, space, space, space);
        root.addView(text, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);

        List<History.Entry> watched = new History(this).list();
        if (watched.isEmpty()) {
            text.setText("Please watch any episode for a minute first, then start this test again.");
            return;
        }
        video = watched.get(0);
        plan.addAll(order());
        next();
    }

    /** One run to warm up, then every way once per round, each time in another order. */
    static List<Way> order() {
        List<Way> order = new ArrayList<>();
        order.add(Way.BEFORE);
        Way[] ways = Way.values();
        for (int round = 0; round < ROUNDS; round++) {
            for (int i = 0; i < ways.length; i++) order.add(ways[(i + round * 2) % ways.length]);
        }
        return order;
    }

    private void next() {
        if (number == plan.size()) { showResult(); return; }
        Run now = new Run();
        now.way = plan.get(number++);
        playingSince = 0;
        text.setText("Start test " + number + " of " + plan.size() + ": " + now.way.label + "\n"
                + video.show + ", " + video.title + "\nThis takes a few minutes. Please do not press anything.");
        web = new WebView(this);
        root.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
        WatchActivity.configure(web);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                note(now, request.getUrl());
                if (request.isForMainFrame()) return null;
                return isLeftOut(now.way, request.getUrl()) ? AdBlocker.nothing() : pictures.answer(request.getUrl());
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (view == web) finishRun("the page crashed");
                return true; // go on with the next run instead of closing the app
            }
        });
        WebView own = web;
        new PlayerBridge().attach(web, new PlayerBridge.Listener() {
            @Override public void onState(PlayerBridge.State state) { if (own == web) onVideo(now, state); }
            @Override public void onSkip(boolean offered, float x, float y) { }
            @Override public void onReady() { }
            @Override public void onNote(String note) { }
        });
        run = now;
        started = SystemClock.elapsedRealtime();
        handler.postDelayed(giveUp, GIVE_UP_MS);
        if (now.way == Way.NOW) pictures.hold(web);
        web.loadUrl(video.address());
    }

    static boolean isLeftOut(Way way, Uri uri) {
        if (AdBlocker.isAd(uri)) return true;
        if (way == Way.BEFORE) return false;
        if (AdBlocker.isTracker(uri)) return true;
        return way == Way.NO_PICTURES && (AdBlocker.isPicture(uri) || String.valueOf(uri.getHost()).endsWith("typekit.net"));
    }

    /** Called from the WebView's background threads. */
    private void note(Run now, Uri uri) {
        long time = Math.max(1, SystemClock.elapsedRealtime() - started);
        String path = String.valueOf(uri.getPath());
        if (now.player == 0 && path.startsWith("/player/")) now.player = time;
        else if (now.addresses == 0 && path.startsWith("/playlist/")) now.addresses = time;
        else if (now.list == 0 && path.endsWith("master.m3u8")) now.list = time;
        else if (now.piece == 0 && path.endsWith(".ts")) now.piece = time;
    }

    /** "Started" means that it runs without stopping again, for example to jump to another place. */
    private void onVideo(Run now, PlayerBridge.State state) {
        if (state.durationMs < 90_000 || run != now) return;
        long time = SystemClock.elapsedRealtime();
        if (!"playing".equals(state.name)) { playingSince = 0; return; }
        if (now.picture == 0) {
            now.picture = time - started;
            pictures.load();
        }
        if (playingSince == 0) { playingSince = time; now.at = state.positionMs / 1000; }
        if (time - playingSince < STEADY_MS) return;
        now.steady = playingSince - started;
        finishRun(null);
    }

    private void finishRun(String problem) {
        handler.removeCallbacks(giveUp);
        if (run == null) return;
        if (problem != null) run.problem = problem;
        if (number > 1) runs.add(run); // the first one was to warm up
        run = null;
        if (problem != null) text.append("\n" + problem);
        closePage();
        handler.postDelayed(this::next, PAUSE_MS);
    }

    private void closePage() {
        pictures.cancel();
        if (web == null) return;
        WebView old = web;
        web = null;
        root.removeView(old);
        old.destroy();
    }

    private void showResult() {
        String result = result(runs);
        text.setTextSize(15);
        text.setText(result + "\nFinished. Take a photo of this, then press Back.");
        StringBuilder all = new StringBuilder(BuildConfig.VERSION_NAME + ", video " + video.id + "\n" + result + "\n");
        all.append("way; player page; asks for addresses; list; first piece; first picture; steady; at second; problem\n");
        for (Run r : runs) {
            all.append(r.way.label).append("; ").append(r.player).append("; ").append(r.addresses).append("; ")
                    .append(r.list).append("; ").append(r.piece).append("; ").append(r.picture).append("; ")
                    .append(r.steady).append("; ").append(r.at).append("; ").append(r.problem).append('\n');
        }
        try (FileOutputStream out = new FileOutputStream(new File(getExternalFilesDir(null), "start-test.txt"))) {
            out.write(all.toString().getBytes("UTF-8"));
        } catch (IOException e) {
            text.append("\nThe file could not be written.");
        }
    }

    static String result(List<Run> runs) {
        StringBuilder out = new StringBuilder("Seconds until the video runs (middle value, fastest to slowest)\n\n");
        for (Way way : Way.values()) {
            List<Long> times = new ArrayList<>();
            int all = 0;
            for (Run r : runs) {
                if (r.way != way) continue;
                all++;
                if (r.steady > 0) times.add(r.steady);
            }
            Collections.sort(times);
            out.append(String.format(Locale.US, "%-28s", way.label));
            if (times.isEmpty()) out.append("did not start");
            else out.append(String.format(Locale.US, "%5.1f   (%.1f to %.1f)", times.get(times.size() / 2) / 1000f,
                    times.get(0) / 1000f, times.get(times.size() - 1) / 1000f));
            if (times.size() < all && !times.isEmpty()) out.append("   started ").append(times.size()).append(" of ").append(all);
            out.append('\n');
        }
        return out.toString();
    }

    @Override protected void onStop() {
        super.onStop();
        handler.removeCallbacksAndMessages(null);
        run = null;
        closePage();
        finish();
    }
}
