package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.media3.ui.PlayerControlView;
import androidx.webkit.JavaScriptReplyProxy;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The app is left while a video is loading, and the controls while a video is paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class AwayTest {
    private final List<String> sent = new ArrayList<>();
    private ActivityController<WatchActivity> controller;
    private PlayerBridge.Listener listener;
    private WebView web;

    private void open() throws Exception {
        controller = Robolectric.buildActivity(WatchActivity.class,
                new Intent().putExtra(WatchActivity.EXTRA_URL, "https://chetv.ru/show/vlad")).setup();
        web = (WebView) get(controller.get(), "web");
        listener = (PlayerBridge.Listener) get(get(controller.get(), "bridge"), "listener");
        idle(300);
    }

    /** The site's player is there: from now on it can receive commands. */
    private void playerAppears() throws Exception {
        Field frame = PlayerBridge.class.getDeclaredField("frame");
        frame.setAccessible(true);
        frame.set(get(controller.get(), "bridge"), new JavaScriptReplyProxy() {
            @Override public void postMessage(String message) { sent.add(message); }
            @Override public void postMessage(byte[] message) { }
        });
    }

    private void state(String name, double seconds) throws Exception {
        listener.onState(new PlayerBridge.State(new JSONObject().put("s", name).put("id", "843/2")
                .put("t", seconds).put("d", 2622).put("r", 1)));
    }

    private static Object get(Object from, String name) throws Exception {
        Field field = from.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(from);
    }

    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    private boolean askedForFullscreen() {
        return Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'");
    }

    @Test public void videoThatStartsAfterLeavingIsPaused() throws Exception {
        open();
        controller.pause().stop();
        assertTrue("nothing to pause yet: " + sent, sent.isEmpty());
        playerAppears();
        state("playing", 1);
        assertEquals("[pause]", sent.toString());
        assertFalse("no full screen in the background", askedForFullscreen());
        state("paused", 1);
        assertEquals("only while it runs", "[pause]", sent.toString());
        state("playing", 1); // the site's player tries again, for example after an ad
        assertEquals("[pause, pause]", sent.toString());
    }

    @Test public void videoRunsAfterComingBack() throws Exception {
        open();
        controller.pause().stop();
        controller.start().resume();
        playerAppears();
        state("playing", 1);
        assertFalse("sent " + sent, sent.contains("pause"));
        assertTrue(askedForFullscreen());
    }

    @Test public void controlsStayWhilePausedAndHideAfterwards() throws Exception {
        open();
        playerAppears();
        state("playing", 50);
        Shadows.shadowOf(web).getWebChromeClient().onShowCustomView(new FrameLayout(controller.get()), () -> { });
        PlayerControlView controls = (PlayerControlView) get(controller.get(), "controls");
        idle(9000);
        assertFalse("hidden while playing", controls.isVisible());

        // Their timer starts when they appear. On a TV the page answers while they still do, and until
        // they are fully visible, a change no longer reaches the timer. Here they appear at once.
        ok();
        assertEquals("set before the page has answered", 0, controls.getShowTimeoutMs());
        idle(100);
        state("paused", 50);
        idle(20_000);
        assertTrue("sent " + sent, sent.contains("pause"));
        assertTrue("still there while paused", controls.isVisible());

        ok();
        assertTrue("set before the page has answered", controls.getShowTimeoutMs() > 0);
        idle(100);
        state("playing", 50);
        idle(9000);
        assertTrue("sent " + sent, sent.contains("play"));
        assertFalse("hidden again", controls.isVisible());
    }

    private void ok() {
        View window = controller.get().getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
    }
}
