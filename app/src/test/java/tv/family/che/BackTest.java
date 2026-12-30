package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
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
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Back goes one step back; held, it leads to the start screen at once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class BackTest {
    /** How often Android repeats a held key, and how long it waits before the first time. */
    private static final int REPEAT_MS = 50, FIRST_REPEAT_MS = 400;

    private final List<String> sent = new ArrayList<>();
    private ActivityController<WatchActivity> controller;
    private WatchActivity activity;
    private PlayerBridge.Listener listener;
    private WebView web;

    private void open(String url) throws Exception {
        controller = Robolectric.buildActivity(WatchActivity.class,
                new Intent().putExtra(WatchActivity.EXTRA_URL, url)).setup();
        activity = controller.get();
        web = (WebView) get(activity, "web");
        listener = (PlayerBridge.Listener) get(get(activity, "bridge"), "listener");
        idle(300);
        ShadowToast.reset(); // the explanation of the arrows
    }

    /** The shows, and from there three pages further. */
    private void browse() throws Exception {
        open(null);
        for (int page = 1; page <= 3; page++) Shadows.shadowOf(web).pushEntryToHistory("https://chetv.ru/show/" + page);
        assertTrue(web.canGoBack());
    }

    private void watch(int seconds) throws Exception {
        open(null);
        Field frame = PlayerBridge.class.getDeclaredField("frame");
        frame.setAccessible(true);
        frame.set(get(activity, "bridge"), new JavaScriptReplyProxy() {
            @Override public void postMessage(String message) { sent.add(message); }
            @Override public void postMessage(byte[] message) { }
        });
        state("playing", 50, seconds);
        if (seconds > 90) Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue(
                "{\"page\":\"https://chetv.ru/show/vlad\",\"show\":\"Влад решает\",\"episode\":\"1 выпуск\",\"image\":\"\"}");
        web.getWebChromeClient().onShowCustomView(new FrameLayout(activity), () -> { });
        idle(300);
        assertTrue(fullscreen());
    }

    private void state(String name, double position, int seconds) throws Exception {
        listener.onState(new PlayerBridge.State(new JSONObject().put("s", name).put("id", "843/1")
                .put("t", position).put("d", seconds).put("r", 1).put("title", "1 выпуск")));
    }

    private static Object get(Object from, String name) throws Exception {
        Field field = from.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(from);
    }

    private boolean fullscreen() throws Exception { return get(activity, "fullscreenView") != null; }

    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    /** Presses Back as Android reports it: a held key is repeated, the first repeat is a long press. */
    private void back(long ms) { hold(activity, ms); }

    private static void hold(Activity activity, long ms) {
        View window = activity.getWindow().getDecorView();
        long down = SystemClock.uptimeMillis();
        window.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0));
        int count = 0;
        for (long at = FIRST_REPEAT_MS; at < ms; at += REPEAT_MS) {
            idle(count == 0 ? FIRST_REPEAT_MS : REPEAT_MS);
            window.dispatchKeyEvent(new KeyEvent(down, down + at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK,
                    ++count, 0, 0, 0, count == 1 ? KeyEvent.FLAG_LONG_PRESS : 0));
        }
        window.dispatchKeyEvent(new KeyEvent(down, down + ms, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0));
        idle(300);
    }

    private int pagesBack() { return Shadows.shadowOf(web).getGoBackInvocations(); }

    @Test public void heldOnThePageLeadsToTheStartScreen() throws Exception {
        browse();
        back(1500);
        assertTrue(activity.isFinishing());
        assertEquals("releasing it does nothing more", 0, pagesBack());
    }

    @Test public void pressedGoesOnePageBack() throws Exception {
        browse();
        back(80);
        assertEquals(1, pagesBack());
        back(80);
        assertEquals(2, pagesBack());
        assertFalse(activity.isFinishing());
    }

    @Test public void pressedSlowlyGoesOnePageBack() throws Exception {
        browse();
        back(600);
        assertEquals(1, pagesBack());
        assertFalse(activity.isFinishing());
    }

    @Test public void pressedOnTheFirstPageLeadsToTheStartScreen() throws Exception {
        open(null);
        assertFalse(web.canGoBack());
        back(80);
        assertTrue(activity.isFinishing());
    }

    @Test public void heldInAVideoLeadsToTheStartScreen() throws Exception {
        watch(2622);
        state("playing", 700, 2622);
        back(1500);
        assertTrue(activity.isFinishing());
        controller.pause().stop().destroy();
        assertTrue("no sound on the start screen, sent " + sent, sent.contains("pause"));
        History.Entry entry = new History(activity).find("843/1");
        assertEquals("continues there", 700_000, entry.positionMs);
    }

    @Test public void heldInAnAdLeadsToTheStartScreen() throws Exception {
        watch(20);
        back(1500);
        assertTrue(activity.isFinishing());
    }

    @Test public void pressedInAVideoHidesTheControlsThenLeavesFullScreen() throws Exception {
        watch(2622);
        PlayerControlView controls = (PlayerControlView) get(activity, "controls");
        assertTrue(controls.isVisible());
        back(80);
        assertTrue(fullscreen());
        idle(1000);
        assertFalse(controls.isVisible());
        back(600); // slowly
        assertFalse(fullscreen());
        assertFalse(activity.isFinishing());
    }

    /** From the lists, whether they are there already or still loading, and from what was opened out of them. */
    @Test public void heldAnywhereElseLeadsToTheStartScreen() throws Exception {
        Site site = new Site(0); // it knows nothing
        try {
            Intent show = new Intent().putExtra("page", site.address + "/show/x").putExtra("title", "X").putExtra("image", "");
            for (Class<? extends Activity> screen : List.of(ShowsActivity.class, ShowActivity.class, GuideActivity.class, WatchActivity.class)) {
                for (int wait : new int[] { 0, 1500 }) {
                    Activity list = Robolectric.buildActivity(screen, show).setup().get();
                    for (int at = 0; at < wait; at += 100) {
                        idle(100);
                        Thread.sleep(5);
                    }
                    Shadows.shadowOf(list).clearNextStartedActivities();
                    hold(list, 1500);
                    String name = screen.getSimpleName() + " after " + wait;
                    assertTrue(name, list.isFinishing());
                    Intent home = Shadows.shadowOf(list).getNextStartedActivity();
                    assertEquals(name, HomeActivity.class.getName(), home.getComponent().getClassName());
                    int past = Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
                    assertEquals("past what is in between", past, home.getFlags() & past);
                    assertNull("only once", Shadows.shadowOf(list).getNextStartedActivity());

                    list = Robolectric.buildActivity(screen, show).setup().get();
                    Shadows.shadowOf(list).clearNextStartedActivities();
                    hold(list, 80);
                    assertTrue("one step back", list.isFinishing());
                    assertNull(Shadows.shadowOf(list).getNextStartedActivity());
                }
            }
        } finally {
            site.close();
        }
    }

    /** The start screen appears while Back is still held. It must not close as well. */
    @Test public void startScreenStaysWhileBackIsStillHeld() {
        Activity home = Robolectric.buildActivity(HomeActivity.class).setup().get();
        View window = home.getWindow().getDecorView();
        long down = SystemClock.uptimeMillis();
        for (int count = 15; count < 40; count++) {
            window.dispatchKeyEvent(new KeyEvent(down, down + count * REPEAT_MS, KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_BACK, count));
        }
        window.dispatchKeyEvent(new KeyEvent(down, down + 2000, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0));
        idle(300);
        assertFalse(home.isFinishing());
    }

    @Test public void explainedOncePerVisitUntilUsed() throws Exception {
        String hint = org.robolectric.RuntimeEnvironment.getApplication().getString(R.string.hold_back);
        browse();
        back(80);
        assertEquals(hint, ShadowToast.getTextOfLatestToast());
        ShadowToast.reset();
        back(80);
        assertNull("not again", ShadowToast.getLatestToast());

        browse();
        back(80);
        assertEquals("on the next visit", hint, ShadowToast.getTextOfLatestToast());
        back(1500);

        browse();
        back(80);
        assertNull("known by now", ShadowToast.getLatestToast());
    }
}
