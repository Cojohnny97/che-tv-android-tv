package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.NoConnection;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.webkit.JavaScriptReplyProxy;

import org.json.JSONObject;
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

import java.lang.reflect.Proxy;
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
        connect();
        idle(300);
    }

    /** The page's scripts are there. */
    private void connect() {
        ReflectionHelpers.setField((Object) get("bridge"), "frame", new JavaScriptReplyProxy() {
            @Override public void postMessage(String message) { sent.add(message); }
            @Override public void postMessage(byte[] message) { }
        });
    }

    private Uri opened() { return Uri.parse(Shadows.shadowOf(web).getLastLoadedUrl()); }

    /** The site's page is open now, and not only its player. */
    private void assertSite(String video) {
        assertEquals("https://chetv.ru/show/vlad/4-sezon/64-vypusk#chetv=" + video, opened().toString());
        web.getWebViewClient().onPageStarted(web, opened().toString(), null);
        connect();
    }

    private WebResourceRequest request(String address, boolean mainFrame) {
        return (WebResourceRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { WebResourceRequest.class },
                (proxy, method, arguments) -> method.getName().equals("getUrl") ? Uri.parse(address)
                        : method.getName().equals("isForMainFrame") ? mainFrame : null);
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
        assertEquals("not where the player thinks it was", "0", opened().getQueryParameter("at"));
        fullscreen();
        state("playing", 0, 2622);
        assertFalse(covered());
        assertFalse("" + sent, sent.toString().contains("seek"));
    }

    @Test public void onlyThePlayerIsOpenedAndItBeginsWhereItWasLeft() throws Exception {
        open();
        assertEquals("chetv.ru", opened().getHost());
        assertEquals("with the piece of six seconds it is in", "228", opened().getQueryParameter("at"));
        WebResourceResponse page = web.getWebViewClient().shouldInterceptRequest(web, request(opened().toString(), true));
        java.util.Scanner text = new java.util.Scanner(page.getData(), "UTF-8").useDelimiter("\\A");
        assertTrue("the app's own page", text.next().contains("https://odysseus.ctc.ru/player/"));
        assertNull("not the site's", web.getWebViewClient().shouldInterceptRequest(web, request("https://chetv.ru/show/vlad", true)));
        state("playing", 228, 2622);
        assertTrue("asks for full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
        fullscreen();
        idle(400);
        assertFalse("without waiting for the next message", covered());
        state("playing", 229, 2622);
        assertFalse("is there already, no jump: " + sent, sent.toString().contains("seek"));
    }

    /** The way to full screen takes a second on an old TV, and that is over when the video begins. */
    @Test public void fullScreenWhileTheVideoIsLoading() throws Exception {
        open();
        site().onPlayer();
        idle(300);
        assertTrue(pressed(), pressed().contains("'early'"));
        state("playing", 228, 2622);
        assertFalse("a second press would pause it", pressed().contains("'player'"));
        fullscreen();
        idle(400);
        assertFalse(covered());

        web.evaluateJavascript("", null);
        site().onPlayer();
        idle(300);
        assertEquals("the next episode is in full screen already", "", pressed());
    }

    @Test public void theEarlyPressDidNothing() throws Exception {
        open();
        site().onPlayer();
        idle(4100);
        state("playing", 228, 2622);
        assertTrue(pressed(), pressed().contains("'player'"));
    }

    private String pressed() { return Shadows.shadowOf(web).getLastEvaluatedJavascript(); }

    @Test public void atItsPlaceWithinTheFirstSeconds() throws Exception {
        remember(11_000);
        open();
        assertEquals("6", opened().getQueryParameter("at"));
        fullscreen();
        state("playing", 6, 2622);
        assertFalse(covered());
        assertFalse("near enough: " + sent, sent.toString().contains("seek"));
    }

    @Test public void afterTheLastEpisodeItGoesBack() throws Exception {
        open();
        site().onOver();
        assertFalse("not while it is loading", activity.isFinishing());
        fullscreen();
        state("playing", 230, 2622);
        state("ended", 2622, 2622);
        assertFalse("the player says whether something follows", activity.isFinishing());
        site().onOver();
        assertTrue(activity.isFinishing());
    }

    /** Not every episode has what the player needs for that, and the last picture would stay. */
    @Test public void thePlayerDoesNotGoOnByItself() throws Exception {
        Site site = new Site(0);
        try {
            String page = site.address + "/show/vlad/4-sezon/65-vypusk";
            site.page("/show/vlad", "/player/843/3 <div class=\"tab-control__content\" id=\"4_sezon\">"
                    + "<a class=\"episode-link\" data-vm-id=\"3\" title=\"65 выпуск\" href=\"" + page + "\">"
                    + "<div style=\"background-image:url(https://pictures.test/65.jpeg)\">");
            watch();
            site().onNext("843/3", page, "65 выпуск");
            assertFalse("it has not ended", activity.isFinishing());
            state("ended", 2622, 2622);
            site().onNext("843/3", page, "65 выпуск");
            for (int i = 0; i < 300 && !activity.isFinishing(); i++) {
                Thread.sleep(10);
                idle(10);
            }
            assertTrue(activity.isFinishing());
            Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(WatchActivity.class.getName(), next.getComponent().getClassName());
            assertEquals("843/3", next.getStringExtra(WatchActivity.EXTRA_DIRECT));
            assertEquals("Влад решает", next.getStringExtra("show"));
            assertTrue(next.getStringExtra("title"), next.getStringExtra("title").startsWith("65 выпуск"));
            assertEquals("https://pictures.test/65.jpeg", next.getStringExtra("image"));
        } finally {
            site.close();
        }
    }

    /** The player alone says only little about the episode that follows; the show's list knows its name and picture. */
    @Test public void whatFollowsIsNamedAsInTheList() throws Exception {
        Site site = new Site(0);
        try {
            site.page("/show/vlad", "/player/843/3 <div class=\"tab-control__content\" id=\"4_sezon\">"
                    + "<a class=\"episode-link\" data-vm-id=\"3\" title=\"65 выпуск\" href=\"" + site.address + "/show/vlad/4-sezon/65-vypusk\">"
                    + "<div style=\"background-image:url(https://pictures.test/65.jpeg)\">");
            watch();
            JSONObject next = new JSONObject().put("s", "playing").put("id", "843/3").put("title", "4 сезон. 65 выпуск").put("t", 1).put("d", 2600).put("r", 1);
            site().onState(new PlayerBridge.State(next));
            Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue(
                    "{\"page\":\"" + site.address + "/show/vlad/4-sezon/65-vypusk\",\"show\":\"\",\"episode\":\"4 сезон. 65 выпуск\",\"image\":\"\"}");
            String title = "Влад решает – 65 выпуск";
            for (int i = 0; i < 300 && !title.contentEquals(((TextView) get("title")).getText()); i++) {
                Thread.sleep(10);
                idle(10);
            }
            assertEquals(title, ((TextView) get("title")).getText().toString());
            site().onState(new PlayerBridge.State(next.put("t", 60)));
            controller.pause();
            History.Entry entry = new History(activity).find("843/3");
            assertEquals("65 выпуск", entry.title);
            assertEquals("https://pictures.test/65.jpeg", entry.image);
            assertEquals("Влад решает", entry.show);
            assertEquals(60_000, entry.positionMs);
        } finally {
            site.close();
        }
    }

    @Test public void theProcessOfThePageIsGone() throws Exception {
        watch();
        lookUp("843/2", "64 выпуск");
        state("playing", 300, 2622);
        idle(11_000);
        state("playing", 311, 2622);
        for (int i = 0; i < 3; i++) {
            WebView gone = web;
            assertTrue(gone.getWebViewClient().onRenderProcessGone(gone, null));
            web = get("web");
            assertFalse(gone == web);
            assertFalse(activity.isFinishing());
            assertEquals("the player again", "/che-tv-player", opened().getPath());
            assertEquals("goes on there", "306", opened().getQueryParameter("at"));
            connect();
        }
        assertTrue(web.getWebViewClient().onRenderProcessGone(web, null));
        assertTrue("not for ever", activity.isFinishing());
    }

    private void lookUp(String id, String title) throws Exception {
        site().onState(new PlayerBridge.State(new JSONObject().put("s", "playing").put("id", id).put("title", title)
                .put("t", 299).put("d", 2622).put("r", 1)));
        Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue(
                "{\"page\":\"https://chetv.ru/show/vlad\",\"show\":\"Влад решает\",\"episode\":\"" + title + "\"}");
        idle(400);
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
        assertEquals("/che-tv-player", opened().getPath());
        assertEquals("843/2", opened().getQueryParameter("video"));
        assertEquals("https://chetv.ru/show/vlad/4-sezon/64-vypusk", opened().getQueryParameter("page"));
        assertNull("up to the player", opened().getQueryParameter("at"));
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
        assertSite("843/2");
        assertTrue("still to full screen by itself", ReflectionHelpers.<Boolean>getField(activity, "fullscreenWanted"));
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
        assertTrue("without the site's page nothing would say why", activity.isFinishing());
        assertEquals(activity.getString(R.string.blocked_here), ShadowToast.getTextOfLatestToast());
        assertEquals("only the other one", Availability.State.PLAYS, new Availability(activity).of("https://chetv.ru/show/vlad/4-sezon/63-vypusk"));
    }

    @Test public void withoutAConnectionTheMessageIsSeen() throws Exception {
        open();
        web.getWebViewClient().onReceivedError(web, request("https://pictures.test/1.jpeg", false), new NoConnection());
        assertEquals("only a picture", "/che-tv-player", opened().getPath());
        web.getWebViewClient().onReceivedError(web, request("https://odysseus.ctc.ru/player/843/2?autoplay=1", false), new NoConnection());
        idle(400);
        assertSite("843/2");
        assertFalse(covered());
        web.getWebViewClient().onReceivedError(web, request(opened().toString(), true), new NoConnection());
        assertTrue(opened().toString(), opened().toString().contains("offline.html"));
    }

    @Test public void thePlayerIsNotWhereItWas() throws Exception {
        open();
        web.getWebViewClient().onReceivedHttpError(web, request("https://odysseus.ctc.ru/check_connection", false), new WebResourceResponse("", "", null));
        assertTrue(covered());
        WebResourceResponse answer = new WebResourceResponse("text/html", "utf-8", 404, "Not Found", null, null);
        web.getWebViewClient().onReceivedHttpError(web, request("https://odysseus.ctc.ru/player/843/2?autoplay=1", false), answer);
        idle(400);
        assertSite("843/2");
        web.getWebViewClient().onReceivedHttpError(web, request("https://odysseus.ctc.ru/player/843/2?autoplay=1", false), answer);
        assertSite("843/2");
    }

    @Test public void aBadCertificateOfThePlayer() throws Exception {
        open();
        web.getWebViewClient().onReceivedSslError(web, Shadow.newInstanceOf(SslErrorHandler.class),
                new SslError(SslError.SSL_UNTRUSTED, new SslCertificate("CN=x", "CN=y", new java.util.Date(), new java.util.Date()), "https://odysseus.ctc.ru/player/843/2"));
        idle(400);
        assertSite("843/2");
        assertFalse(covered());
        web.getWebViewClient().onReceivedSslError(web, Shadow.newInstanceOf(SslErrorHandler.class),
                new SslError(SslError.SSL_UNTRUSTED, new SslCertificate("CN=x", "CN=y", new java.util.Date(), new java.util.Date()), "https://chetv.ru/show/vlad"));
        assertTrue(opened().toString().contains("offline.html"));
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
        assertSite("843/2");
        assertFalse("whoever leaves the full screen wants to see the page", ReflectionHelpers.<Boolean>getField(activity, "fullscreenWanted"));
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

    @Test public void theOldVersionCanBeChosen() {
        HomeActivity home = Robolectric.buildActivity(HomeActivity.class).setup().get();
        idle(300);
        Intent opened = started(home, true);
        assertEquals("843/2", opened.getStringExtra(WatchActivity.EXTRA_DIRECT));
        choose(home, 1);
        opened = started(home, false);
        assertNull(opened.getStringExtra(WatchActivity.EXTRA_DIRECT));
        assertEquals("https://chetv.ru/show/vlad#chetv=843/2", opened.getStringExtra(WatchActivity.EXTRA_URL));
        choose(home, 0);
        started(home, true);
    }

    /** In the settings on the start screen: 0 is the new version, 1 the old one. */
    private void choose(HomeActivity home, int which) {
        ViewGroup corner = ReflectionHelpers.getField(home, "corner");
        assertEquals(home.getString(R.string.settings), corner.getChildAt(0).getContentDescription());
        corner.getChildAt(0).performClick();
        AlertDialog settings = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("what is chosen now", 1 - which, settings.getListView().getCheckedItemPosition());
        settings.getListView().performItemClick(null, which, which);
        idle(300);
        assertFalse(settings.isShowing());
    }

    private Intent started(HomeActivity home, boolean direct) {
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
