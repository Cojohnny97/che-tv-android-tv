package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.SslErrorHandler;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.webkit.JavaScriptReplyProxy;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** From the app's own lists straight into the video and back, without the site being seen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class DirectTest {
    private final List<String> sent = new ArrayList<>();
    private ActivityController<WatchActivity> controller;
    private WatchActivity activity;
    private WebView web;

    @Before public void watchedBefore() {
        RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().putBoolean("jump", true).commit();
        remember(230_000);
    }

    @After public void switchOff() { HomeActivity.direct = false; }

    private void remember(long positionMs) {
        History.Entry entry = new History.Entry();
        entry.id = "843/2"; entry.page = "https://chetv.ru/show/vlad"; entry.show = "Влад решает"; entry.title = "64 выпуск"; entry.image = "";
        entry.positionMs = positionMs; entry.durationMs = 2_622_000;
        new History(RuntimeEnvironment.getApplication()).save(entry);
    }

    private void open() {
        Activity list = Robolectric.buildActivity(Activity.class).get();
        History.Entry video = new History.Entry();
        video.id = "843/2"; video.page = "https://chetv.ru/show/vlad/4-sezon/64-vypusk"; video.show = "Влад решает"; video.title = "64 выпуск"; video.image = "";
        WatchActivity.watch(list, video, new java.io.File("none"));
        controller = Robolectric.buildActivity(WatchActivity.class, Shadows.shadowOf(list).getNextStartedActivity()).setup();
        activity = controller.get();
        web = get("web");
        ReflectionHelpers.setField((Object) get("bridge"), "frame", new JavaScriptReplyProxy() {
            @Override public void postMessage(String message) { sent.add(message); }
            @Override public void postMessage(byte[] message) { }
        });
        idle(300);
    }

    private <T> T get(String field) { return ReflectionHelpers.getField(activity, field); }

    private PlayerBridge.Listener site() { return ReflectionHelpers.getField((Object) get("bridge"), "listener"); }

    private static void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void state(String name, double at, int duration) throws Exception {
        site().onState(new PlayerBridge.State(new JSONObject().put("s", name).put("id", duration < 90 ? "" : "843/2")
                .put("t", at).put("d", duration).put("r", 1)));
        idle(400);
    }

    private void fullscreen() { web.getWebChromeClient().onShowCustomView(new FrameLayout(activity), () -> { }); }

    private boolean covered() { return ((View) get("curtain")).getVisibility() == View.VISIBLE; }

    private boolean large() { return get("fullscreenView") != null; }

    private String announced(String text) {
        return ((TextView) ReflectionHelpers.getField((Object) get("announcement"), text)).getText().toString();
    }

    private void press(int code) {
        View window = activity.getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        idle(400);
    }

    private void watch() throws Exception {
        open();
        state("playing", 1, 2622);
        fullscreen();
        state("playing", 230, 2622);
        assertFalse(covered());
    }

    @Test public void theSiteIsNotSeenUntilTheVideoIsWhereItWasLeft() throws Exception {
        open();
        assertTrue(covered());
        assertEquals("Влад решает", announced("show"));
        assertEquals("64 выпуск", announced("episode"));
        assertTrue(announced("resume"), announced("resume").endsWith("03:50"));
        state("buffering", 0, 2622);
        state("playing", 1, 2622);
        assertTrue("asks for full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
        assertTrue("" + sent, sent.contains("seek:230.0"));
        assertTrue("not in full screen yet", covered());
        fullscreen();
        state("playing", 2, 2622);
        assertTrue("not at its place yet", covered());
        state("buffering", 230, 2622);
        assertTrue("no picture yet", covered());
        state("playing", 230, 2622);
        assertFalse(covered());
        assertNull("said on the cover already", ShadowToast.getLatestToast());
    }

    @Test public void aFinishedVideoBeginsAgain() throws Exception {
        remember(2_620_000);
        open();
        assertEquals(activity.getString(R.string.stream_loading), announced("resume"));
        fullscreen();
        state("playing", 0, 2622);
        assertFalse(covered());
        assertFalse("" + sent, sent.toString().contains("seek"));
    }

    @Test public void backLeadsToTheStartScreen() throws Exception {
        watch();
        site().onState(new PlayerBridge.State(new JSONObject().put("s", "playing").put("id", "843/2").put("title", "64 выпуск")
                .put("t", 300).put("d", 2622).put("r", 1)));
        Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue(
                "{\"page\":\"https://chetv.ru/show/vlad\",\"show\":\"Влад решает\",\"episode\":\"64 выпуск\"}");
        idle(6000); // the controls are gone
        press(KeyEvent.KEYCODE_BACK);
        assertTrue("not to the site", activity.isFinishing());
        controller.pause();
        assertEquals("continues there", 300_000, new History(activity).find("843/2").positionMs);
    }

    @Test public void whileLoadingOnlyBackDoesSomething() throws Exception {
        open();
        for (int key : new int[] { KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT }) press(key);
        assertTrue(covered());
        state("playing", 1, 2622);
        assertTrue("still goes to full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
        press(KeyEvent.KEYCODE_BACK);
        assertTrue(activity.isFinishing());
    }

    @Test public void aNewVideoBegins() throws Exception {
        new History(RuntimeEnvironment.getApplication()).remove("843/2");
        open();
        assertEquals("https://chetv.ru/show/vlad/4-sezon/64-vypusk#chetv=843/2", Shadows.shadowOf(web).getLastLoadedUrl());
        assertEquals("Влад решает", announced("show"));
        assertEquals("64 выпуск", announced("episode"));
        assertEquals(activity.getString(R.string.stream_loading), announced("resume"));
        fullscreen();
        state("playing", 0, 2622);
        assertFalse(covered());
        assertFalse("" + sent, sent.toString().contains("seek"));
    }

    @Test public void allEpisodesAreInTheirList() throws Exception {
        watch();
        View all = get("allEpisodes");
        assertEquals(View.VISIBLE, all.getVisibility());
        all.performClick();
        assertTrue(activity.isFinishing());
        Intent list = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ShowActivity.class.getName(), list.getComponent().getClassName());
        assertTrue(list.getStringExtra("page"), list.getStringExtra("page").endsWith("/show/vlad"));
    }

    @Test public void holdingBackLeadsPastTheLists() throws Exception {
        watch();
        long now = android.os.SystemClock.uptimeMillis();
        activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0));
        activity.dispatchKeyEvent(new KeyEvent(now, now + 800, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 5));
        assertTrue(activity.isFinishing());
        assertEquals(HomeActivity.class.getName(), Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
    }

    @Test public void whatDoesNotStartIsShownOnTheSite() throws Exception {
        open();
        idle(44_000);
        assertTrue(covered());
        idle(2000);
        assertFalse(covered());
        assertFalse(activity.isFinishing());
        assertEquals("nothing left to press", View.GONE, ((View) get("allEpisodes")).getVisibility());
        fullscreen(); // another episode was chosen there
        state("playing", 5, 2622);
        idle(6000);
        press(KeyEvent.KEYCODE_BACK);
        assertFalse("now back to the site, as always", activity.isFinishing());
        assertFalse(large());
    }

    @Test public void aBlockedVideoLeadsBackAndIsMarked() throws Exception {
        open();
        site().onBlocked("843/2");
        assertTrue("not to the site", activity.isFinishing());
        assertEquals(activity.getString(R.string.blocked_here), ShadowToast.getTextOfLatestToast());
        assertEquals(Availability.State.BLOCKED, new Availability(activity).of("https://chetv.ru/show/vlad/4-sezon/63-vypusk"));
    }

    @Test public void theNextOneIsBlocked() throws Exception {
        watch();
        assertEquals(Availability.State.PLAYS, new Availability(activity).of("https://chetv.ru/show/vlad/4-sezon/63-vypusk"));
        site().onBlocked("843/3");
        idle(400);
        assertFalse("the site says why", activity.isFinishing());
        assertFalse(large());
    }

    @Test public void withoutAConnectionTheMessageIsSeen() throws Exception {
        open();
        web.getWebViewClient().onReceivedSslError(web, Shadow.newInstanceOf(SslErrorHandler.class),
                new SslError(SslError.SSL_UNTRUSTED, new SslCertificate("CN=x", "CN=y", new java.util.Date(), new java.util.Date()), "https://chetv.ru/show/vlad"));
        idle(400);
        assertFalse(covered());
        assertTrue(Shadows.shadowOf(web).getLastLoadedUrl().contains("offline.html"));
    }

    @Test public void anAdIsSeenAndCanBeSkipped() throws Exception {
        open();
        fullscreen();
        state("playing", 3, 20);
        assertFalse(covered());
    }

    @Test public void leftWhileLoadingItGoesOnAfterwards() throws Exception {
        open();
        controller.pause().stop();
        state("playing", 1, 2622);
        assertTrue("silent while away: " + sent, sent.contains("pause"));
        state("paused", 1, 2622);
        idle(60_000);
        assertTrue("nothing happens while away", covered());
        controller.start().resume();
        assertEquals("play", sent.get(sent.size() - 1));
        state("playing", 1, 2622);
        fullscreen();
        state("playing", 230, 2622);
        assertFalse(covered());
    }

    @Test public void closedByTheSite() throws Exception {
        watch();
        web.getWebChromeClient().onHideCustomView();
        idle(400);
        assertFalse(covered());
        press(KeyEvent.KEYCODE_BACK);
        assertTrue("the page has nothing before it", activity.isFinishing());
    }

    @Test public void nothingIsExplainedAboutTheSiteOnTheWayBack() throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().remove("jump").commit();
        watch();
        idle(6000);
        press(KeyEvent.KEYCODE_BACK);
        assertTrue(activity.isFinishing());
        web.getWebChromeClient().onHideCustomView(); // the page closes the full screen, too
        idle(400);
        assertNull(ShadowToast.getLatestToast());
    }

    @Test public void onlyWithTheSwitch() {
        assertFalse("not in the normal app yet", BuildConfig.DIRECT);
        assertNull(started(false).getStringExtra(WatchActivity.EXTRA_DIRECT));
        Intent direct = started(true);
        assertEquals("843/2", direct.getStringExtra(WatchActivity.EXTRA_DIRECT));
        assertEquals("https://chetv.ru/show/vlad#chetv=843/2", direct.getStringExtra(WatchActivity.EXTRA_URL));
    }

    private Intent started(boolean direct) {
        HomeActivity.direct = direct;
        HomeActivity home = Robolectric.buildActivity(HomeActivity.class).setup().get();
        idle(300);
        View card = card(home.getWindow().getDecorView());
        assertNotNull(card);
        card.performLongClick();
        Button episodes = ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEUTRAL);
        assertEquals(direct, episodes != null && episodes.getVisibility() == View.VISIBLE);
        if (direct) {
            episodes.performClick();
            idle(300);
            Intent page = Shadows.shadowOf(home).getNextStartedActivity();
            assertEquals(ShowActivity.class.getName(), page.getComponent().getClassName());
            assertTrue(page.getStringExtra("page"), page.getStringExtra("page").endsWith("/show/vlad"));
        }
        card.performClick();
        return Shadows.shadowOf(home).getNextStartedActivity();
    }

    private static View card(View view) {
        if (view instanceof BrowseActivity.Card) return view;
        if (!(view instanceof android.view.ViewGroup)) return null;
        for (int i = 0; i < ((android.view.ViewGroup) view).getChildCount(); i++) {
            View found = card(((android.view.ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }
}
