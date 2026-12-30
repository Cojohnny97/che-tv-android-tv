package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.FrameLayout;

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
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** The channel's programme on the screen: one video after the other, without the site being seen in between. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class ProgramTest {
    private static final String LONG = "/show/uletnoe_video", ROAD = "/show/dorojnyie_voynyi", BOLD = "/show/resala";
    private final List<String> sent = new ArrayList<>();
    private Site site;
    private ActivityController<WatchActivity> controller;
    private WatchActivity activity;
    private WebView web;

    @Before public void programme() throws Exception {
        site = new Site(15).item("Улетное видео", 0, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 30, 30, ROAD, ROAD + "/10-sezon/1007-vypusk").item("Решала", 60, 45, BOLD, BOLD + "/4-sezon/140-vypusk")
                .item("Решала", 105, 45, BOLD, BOLD + "/4-sezon/141-vypusk").item("Решала", 150, 45, BOLD, BOLD + "/4-sezon/142-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200)
                .episode(BOLD + "/4-sezon/140-vypusk", 2600).episode(BOLD + "/4-sezon/141-vypusk", 2600).episode(BOLD + "/4-sezon/142-vypusk", 2600);
    }

    @After public void close() throws Exception { site.close(); }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(WatchActivity.class, new Intent().putExtra(WatchActivity.EXTRA_STREAM, "")).setup();
        activity = controller.get();
        web = ReflectionHelpers.getField(activity, "web");
        loaded("67");
    }

    private void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** Waits until the video's page is opened, and lets it start in full screen. */
    private void loaded(String video) throws Exception {
        for (int i = 0; i < 300 && !video.equals(opened()); i++) {
            Thread.sleep(10);
            idle(10);
        }
        assertEquals(video, opened());
        assertTrue("the site is not seen", covered());
        ((WebView) ReflectionHelpers.getField(activity, "web")).getWebViewClient().onPageStarted(web, "https://chetv.ru/x", null);
        ReflectionHelpers.setField((Object) ReflectionHelpers.getField(activity, "bridge"), "frame", new JavaScriptReplyProxy() {
            @Override public void postMessage(String message) { sent.add(message); }
            @Override public void postMessage(byte[] message) { }
        });
    }

    private String opened() {
        String url = Shadows.shadowOf(web).getLastLoadedUrl();
        if (url == null) return null;
        String video = Uri.parse(url).getQueryParameter("video");
        return video != null ? video.replace("843/", "") : url.replaceAll(".*#chetv=843/", "");
    }

    /** The place the player was told to begin at, in seconds. */
    private int begins() { return Integer.parseInt(Uri.parse(Shadows.shadowOf(web).getLastLoadedUrl()).getQueryParameter("at")); }

    private boolean onSite() { return Shadows.shadowOf(web).getLastLoadedUrl().contains("#chetv="); }

    private void fullscreen() { web.getWebChromeClient().onShowCustomView(new FrameLayout(activity), () -> { }); }

    private void play(String video, String name, double at, int seconds) throws Exception {
        PlayerBridge.Listener listener = ReflectionHelpers.getField((Object) ReflectionHelpers.getField(activity, "bridge"), "listener");
        listener.onState(new PlayerBridge.State(new JSONObject().put("s", name).put("id", "843/" + video).put("t", at).put("d", seconds).put("r", 1)));
    }

    /** Runs for a while and is paused. If the app asks the page what this is, it gets an answer. */
    private void seen(String video) throws Exception {
        PlayerBridge.Listener listener = ReflectionHelpers.getField((Object) ReflectionHelpers.getField(activity, "bridge"), "listener");
        listener.onState(new PlayerBridge.State(new JSONObject().put("s", "playing").put("id", "843/" + video)
                .put("title", video + " выпуск").put("t", 700).put("d", 1200).put("r", 1)));
        ValueCallback<String> answer = Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback();
        if (answer != null) answer.onReceiveValue("{\"page\":\"https://chetv.ru/show/y\",\"show\":\"y\"}");
        play(video, "paused", 710, 1200);
        play(video, "playing", 710, 1200);
    }

    /** An ad comes from another frame, which has no number. */
    private void ad(int second) throws Exception {
        PlayerBridge.Listener listener = ReflectionHelpers.getField((Object) ReflectionHelpers.getField(activity, "bridge"), "listener");
        listener.onState(new PlayerBridge.State(new JSONObject().put("s", "playing").put("t", second).put("d", 20).put("r", 1)));
    }

    private boolean covered() {
        View curtain = ReflectionHelpers.getField(activity, "curtain");
        return curtain.getVisibility() == View.VISIBLE;
    }

    private void press(int code) {
        View window = activity.getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** The first video runs in full screen, at its place. */
    private void watch() throws Exception {
        open();
        play("67", "playing", 1, 1200);
        fullscreen();
        play("67", "playing", 600, 1200);
        idle(500);
        assertFalse(covered());
    }

    @Test public void jumpsToTheSamePlaceAsOnTvBeforeAnythingIsSeen() throws Exception {
        open();
        play("67", "playing", 1, 1200);
        assertTrue("full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
        assertEquals(1, sent.size());
        assertTrue(sent.toString(), Math.abs(Float.parseFloat(sent.get(0).replace("seek:", "")) - 600) < 5);
        fullscreen();
        idle(500);
        play("67", "playing", 2, 1200);
        assertTrue("not yet at its place", covered());
        play("67", "playing", 601, 1200);
        idle(500);
        assertFalse(covered());
        assertEquals("Улетное видео – 67 выпуск", ReflectionHelpers.<android.widget.TextView>getField(activity, "title").getText().toString());
        assertTrue("not in the list on the start screen", new History(activity).list().isEmpty());
    }

    @Test public void thePlayerBeginsAtTheRightPlace() throws Exception {
        open();
        assertFalse(onSite());
        assertTrue("" + begins(), Math.abs(begins() - 600) < 5);
        play("67", "playing", begins(), 1200);
        assertTrue("full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
        fullscreen();
        play("67", "playing", begins() + 1, 1200);
        idle(500);
        assertFalse(covered());
        assertFalse("no jump, which would take time: " + sent, sent.toString().contains("seek"));
        play("67", "ended", 1200, 1200);
        loaded("1007");
        assertEquals("the next one from its beginning", 0, begins());
    }

    /** The pages of shows for adults do not say it, but the player finds out in time. */
    @Test public void howLongTheVideoIsIsNotKnownYet() throws Exception {
        site.page(LONG + "/2_sezon/67_vyipusk", "<iframe src=\"https://odysseus.ctc.ru/player/843/67?autoplay=1\">");
        open();
        Uri opened = Uri.parse(Shadows.shadowOf(web).getLastLoadedUrl());
        assertNull(opened.getQueryParameter("at"));
        assertEquals("" + opened, 0.5f, Float.parseFloat(opened.getQueryParameter("over")), 0.01f);
        fullscreen();
        play("67", "playing", 594, 1200);
        idle(500);
        assertFalse(covered());
        assertFalse("" + sent, sent.toString().contains("seek"));
    }

    @Test public void theOldVersionTakesTheSitesPage() throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().putBoolean("oldVersion", true).commit();
        open();
        assertTrue(onSite());
        idle(46_000);
        loaded("1007");
        assertTrue(onSite());
    }

    @Test public void withoutThePlayerItIsTheSitesPage() throws Exception {
        open();
        idle(46_000);
        assertEquals("the same one again", "67", opened());
        assertTrue("with everything around the player", onSite());
        assertTrue(covered());
        play("67", "playing", 1, 1200);
        assertTrue(sent.toString(), sent.toString().contains("seek:"));
        fullscreen();
        play("67", "playing", 600, 1200);
        play("67", "ended", 1200, 1200);
        loaded("1007");
        assertTrue("and stays that way", onSite());
    }

    @Test public void theNextOneFollowsByItself() throws Exception {
        watch();
        play("67", "ended", 1200, 1200);
        play("67", "ended", 1200, 1200); // the player says it more than once
        sent.clear();
        play("68", "playing", 1, 1200);
        assertEquals("what the site plays after it is not heard", "[pause]", sent.toString());
        loaded("1007");
        play("67", "playing", 3, 1200);
        assertFalse("still the one before", sent.contains("seek:0.0"));
        play("1007", "playing", 400, 1200); // the site remembers where someone was
        assertTrue("begins at its beginning, sent " + sent, sent.contains("seek:0.0"));
    }

    /** The site begins its own next episode in the same player, sometimes before this one is over. */
    @Test public void theSitesOwnNextEpisodeIsNotShown() throws Exception {
        watch();
        play("67", "playing", 1190, 1200);
        sent.clear();
        play("68", "playing", 0, 1300);
        assertTrue(covered());
        assertEquals("nothing is heard", "pause", sent.get(0));
        play("68", "playing", 1, 1300);
        loaded("1007");
    }

    @Test public void jumpsOnlyOnceTheVideoIsRunning() throws Exception {
        open();
        play("67", "buffering", 0, 1200);
        assertEquals("the site would begin at 0 again", "[]", sent.toString());
        play("67", "playing", 0, 1200);
        assertTrue(sent.toString(), sent.get(0).startsWith("seek:6") || sent.get(0).startsWith("seek:5"));
    }

    @Test public void theWatchedListDoesNotMoveTheStream() throws Exception {
        History.Entry entry = new History.Entry();
        entry.id = "843/67"; entry.page = "https://chetv.ru/show/x"; entry.show = entry.title = "x"; entry.image = "";
        entry.positionMs = 90_000; entry.durationMs = 1_200_000;
        open();
        new History(activity).save(entry);
        play("67", "playing", 1, 1200);
        assertEquals("only one jump: " + sent, 1, sent.size());
        assertFalse(sent.contains("seek:90.0"));
    }

    /** An evening with the channel is many videos nobody has chosen; they would fill the start screen. */
    @Test public void whatRunsOnTheChannelIsNotOnTheStartScreen() throws Exception {
        History.Entry entry = new History.Entry();
        entry.id = "843/67"; entry.page = "https://chetv.ru/show/x"; entry.show = entry.title = "x"; entry.image = "";
        entry.positionMs = 90_000; entry.durationMs = 1_200_000;
        watch();
        new History(activity).save(entry); // watched before, without the channel
        seen("67");
        play("67", "ended", 1200, 1200);
        loaded("1007");
        play("1007", "playing", 1, 1200);
        seen("1007");
        List<History.Entry> list = new History(activity).list();
        assertEquals("only what was chosen", 1, list.size());
        assertEquals("843/67", list.get(0).id);
        assertEquals("continues where it was left without the channel", 90_000, list.get(0).positionMs);
    }

    @Test public void blockedVideoIsLeftOut() throws Exception {
        open();
        PlayerBridge.Listener listener = ReflectionHelpers.getField((Object) ReflectionHelpers.getField(activity, "bridge"), "listener");
        listener.onBlocked("843/67");
        loaded("1007");
        assertEquals("«Улетное видео» здесь недоступно, показываем следующее",
                ReflectionHelpers.<android.widget.TextView>getField((Object) ReflectionHelpers.getField(activity, "announcement"), "resume").getText().toString());
        assertEquals(Availability.State.BLOCKED, new Availability(activity).of(site.address + LONG + "/2_sezon/68_vyipusk"));
    }

    @Test public void channelKeysChangeTheProgramme() throws Exception {
        watch();
        press(KeyEvent.KEYCODE_CHANNEL_UP);
        assertTrue(covered());
        loaded("1007");
        press(KeyEvent.KEYCODE_CHANNEL_DOWN);
        loaded("67");
    }

    @Test public void backLeadsToTheSchedule() throws Exception {
        watch();
        idle(10_000);
        press(KeyEvent.KEYCODE_BACK);
        assertTrue(activity.isFinishing());
        assertNull("which is below", Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void backWhileLoadingLeadsToTheSchedule() throws Exception {
        open();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(ReflectionHelpers.<Boolean>getField(activity, "fullscreenWanted"));
        press(KeyEvent.KEYCODE_BACK);
        assertTrue(activity.isFinishing());
    }

    @Test public void heldBackLeadsToTheStartScreen() throws Exception {
        watch();
        View window = activity.getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(1000, 1000, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0));
        window.dispatchKeyEvent(new KeyEvent(1000, 1800, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 9));
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals("past the schedule", HomeActivity.class.getName(), intent.getComponent().getClassName());
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
        assertTrue(activity.isFinishing());
    }

    @Test public void afterAShortBreakItGoesOn() throws Exception {
        watch();
        controller.pause().stop();
        idle(60_000);
        sent.clear();
        controller.start().resume();
        assertEquals("[play]", sent.toString());
        assertFalse(covered());

        play("67", "paused", 700, 1200);
        controller.pause().stop();
        sent.clear();
        controller.start().resume();
        assertEquals("was paused before", "[]", sent.toString());
    }

    @Test public void skippingBackIsRemembered() throws Exception {
        watch();
        idle(11_000);
        play("67", "playing", 300, 1200);
        assertEquals(0.25, Stream.watchedPart(activity, "Улетное видео0"), 0.01);
    }

    @Test public void afterALongBreakItIsWhatIsOnNow() throws Exception {
        watch();
        controller.pause().stop();
        site.later(20);
        idle(20 * Site.MINUTE);
        controller.start().resume();
        assertTrue(covered());
        loaded("1007");
        sent.clear();
        play("1007", "playing", 0, 1200);
        assertTrue("5 of 30 minutes have passed: " + sent, Math.abs(Float.parseFloat(sent.get(0).replace("seek:", "")) - 200) < 5);
    }

    @Test public void leftWhileLoadingNothingStarts() throws Exception {
        open();
        controller.pause().stop();
        idle(100_000);
        play("67", "playing", 1, 1200);
        assertTrue(sent.toString(), sent.contains("pause"));
        assertEquals("no other video in the background", "67", opened());
    }

    @Test public void anAdBeforeTheVideoIsSeenAndTheVideoGoesOnAfterwards() throws Exception {
        open();
        ad(1);
        fullscreen();
        for (int second = 2; second < 20; second++) {
            ad(second);
            idle(1000);
        }
        assertFalse("it may have a button to skip it", covered());
        assertTrue("no command to the ad: " + sent, sent.stream().allMatch(command -> command.startsWith("siteui")));
        play("67", "playing", 0, 1200);
        for (int second = 600; second < 700; second++) {
            play("67", "playing", second, 1200);
            idle(1000);
        }
        assertEquals("goes on", "67", opened());
        assertFalse(covered());
    }

    @Test public void theVolumeCanBeChangedWhileLoading() throws Exception {
        open();
        press(KeyEvent.KEYCODE_VOLUME_UP);
        play("67", "playing", 1, 1200);
        assertTrue("still goes to full screen", Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("'player'"));
    }

    @Test public void whatDoesNotStartIsLeftOutUntilItIsTooMuch() throws Exception {
        open();
        idle(46_000);
        assertTrue("first the site's page is tried", onSite());
        idle(46_000);
        loaded("1007");
        idle(46_000);
        loaded("140");
        idle(46_000);
        loaded("141");
        idle(46_000);
        String text = ReflectionHelpers.<android.widget.TextView>getField((Object) ReflectionHelpers.getField(activity, "announcement"), "show").getText().toString();
        assertEquals("Не получилось включить эфир", text);
        idle(100_000);
        assertEquals("gives up", "141", opened());
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        loaded("67");
    }
}
