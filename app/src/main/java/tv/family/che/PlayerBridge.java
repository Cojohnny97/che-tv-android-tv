package tv.family.che;

import android.content.Context;
import android.webkit.WebView;

import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;

/** Talks to the video in whichever frame it is playing, including cross-origin player iframes. */
final class PlayerBridge {
    /** What the video on the page is doing right now. */
    static final class State {
        final String name;
        /** The site's number for this video, and what its player calls it. May be empty. */
        final String id, show, title;
        final long positionMs, durationMs, bufferedMs;
        final boolean live, muted;
        final float speed;

        State(JSONObject json) {
            name = json.optString("s");
            id = json.optString("id");
            show = json.optString("show");
            title = json.optString("title");
            positionMs = (long) (json.optDouble("t", 0) * 1000);
            durationMs = (long) (json.optDouble("d", 0) * 1000);
            bufferedMs = (long) (json.optDouble("b", 0) * 1000);
            live = json.optBoolean("live");
            muted = json.optBoolean("muted");
            speed = (float) json.optDouble("r", 1);
        }

        boolean isRunning() { return "playing".equals(name) || "buffering".equals(name); }
    }

    interface Listener {
        void onState(State state);
        /** The site offers to skip the ad; x and y are its button's place as parts of the screen. */
        void onSkip(boolean offered, float x, float y);
        /** The player knows that the next press means full screen. */
        void onReady();
        void onNote(String note);
        /** Where the list of single pictures of this video is. */
        default void onPreviews(String id, String address) { }
        /** The player says that this video may not be watched in this country. */
        default void onBlocked(String id) { }
        /** The player is there, its video not yet. Only from a page of the app itself, see PlayerPage. */
        default void onPlayer() { }
        /** The video has ended and nothing follows it. Only from a page of the app itself, see PlayerPage. */
        default void onOver() { }
        /** The video has ended, and the player does not go on to the one that follows. */
        default void onNext(String id, String page, String name) { }
    }

    private JavaScriptReplyProxy frame;
    private Listener listener;

    /** Not in very old WebViews: there, the pointer and the site's own player still work. */
    static boolean isSupported() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
    }

    void attach(WebView webView, Listener listener) {
        this.listener = listener;
        if (!isSupported()) return;
        Set<String> everywhere = Collections.singleton("*");
        WebViewCompat.addWebMessageListener(webView, "cheTv", everywhere,
                (view, message, sourceOrigin, isMainFrame, replyProxy) -> {
                    try {
                        JSONObject json = new JSONObject(String.valueOf(message.getData()));
                        if (json.has("note")) {
                            listener.onNote(sourceOrigin + " " + json.getString("note"));
                        } else if (json.has("skip")) {
                            listener.onSkip(json.getBoolean("skip"), (float) json.optDouble("x"),
                                    (float) json.optDouble("y"));
                        } else if (json.has("ready")) {
                            listener.onReady();
                        } else if (json.has("blocked")) {
                            listener.onBlocked(json.getString("blocked"));
                        } else if (json.has("player")) {
                            listener.onPlayer();
                        } else if (json.has("over")) {
                            listener.onOver();
                        } else if (json.has("next")) {
                            listener.onNext(json.getString("next"), json.getString("page"), json.optString("name"));
                        } else if (json.has("previews")) {
                            String address = json.getString("previews");
                            if (address.startsWith("https://")) listener.onPreviews(json.optString("id"), address);
                        } else {
                            State state = new State(json);
                            frame = replyProxy;
                            listener.onState(state);
                        }
                    } catch (JSONException ignored) {
                        // Not from player.js.
                    }
                });
        for (String script : new String[] { "layout.js", "pictures.js", "quality.js", "previews.js", "ahead.js",
                "player.js", "episodes.js", "nav.js" }) {
            WebViewCompat.addDocumentStartJavaScript(webView,
                    readAsset(webView.getContext(), script), everywhere);
        }
    }

    boolean hasVideo() { return frame != null; }

    void reset() { frame = null; }

    /** Commands: play, pause, seek:SECONDS, rate:FACTOR, siteui:on, siteui:off. */
    void send(String command) {
        if (frame == null) return;
        listener.onNote("command " + command);
        frame.postMessage(command);
    }

    private static String readAsset(Context context, String name) {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
