package tv.family.che;
import static org.junit.Assert.*;
import android.content.Intent; import android.net.Uri; import android.os.Looper; import android.view.*; import android.webkit.*;
import java.lang.reflect.*; import java.util.*; import java.util.concurrent.TimeUnit;
import org.json.JSONObject; import org.junit.*; import org.junit.runner.RunWith; import org.robolectric.*; import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television", shadows = LateTest.Bridge.class, instrumentedPackages = "tv.family.che")
public class LateTest {
  @Implements(PlayerBridge.class) public static class Bridge { static PlayerBridge.Listener last; @Implementation protected static boolean isSupported() { return true; } @Implementation protected void attach(WebView w, PlayerBridge.Listener l) { last = l; } }
  static final Uri PICTURE = Uri.parse("https://mgf2-cdn-static-ssl.chetv.ru/uploads/video/preview_picture/1.jpg");
  static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
  static void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS); }
  WatchActivity a; WebView web;
  void open(String url) throws Exception { Intent i = new Intent(); if (url != null) i.putExtra((String) staticField("EXTRA_URL"), url); a = Robolectric.buildActivity(WatchActivity.class, i).setup().get(); web = (WebView) get(a, "web"); }
  static Object staticField(String n) throws Exception { Field f = WatchActivity.class.getDeclaredField(n); f.setAccessible(true); return f.get(null); }
  WebResourceResponse ask(String address) { Uri u = Uri.parse(address); return Shadows.shadowOf(web).getWebViewClient().shouldInterceptRequest(web, new WebResourceRequest() { public Uri getUrl() { return u; } public boolean isForMainFrame() { return false; } public boolean isRedirect() { return false; } public boolean hasGesture() { return false; } public String getMethod() { return "GET"; } public Map<String, String> getRequestHeaders() { return new HashMap<>(); } }); }
  boolean held() { WebResourceResponse r = ask(PICTURE.toString()); if (r != null) assertEquals(404, r.getStatusCode()); return r != null; }
  boolean called() { String js = Shadows.shadowOf(web).getLastEvaluatedJavascript(); return js != null && js.contains("__chePictures()"); }
  void state(String s, int d) throws Exception { Bridge.last.onState(new PlayerBridge.State(new JSONObject().put("s", s).put("id", "843/1").put("t", 5).put("d", d).put("r", 1).put("show", "Влад решает").put("title", "63 выпуск"))); }
  static final String VIDEO = "https://chetv.ru/show/vlad-resaet#chetv=843/1";
  @Test public void untilTheVideoRuns() throws Exception { open(VIDEO); assertTrue(held()); assertNull("the video itself", ask("https://edge-b-05.ctc.ru/hls-seg-1-f3-v1-a1.ts")); assertNull(ask("https://chetv.ru/build/js/videoPlayer.js")); state("playing", 15); assertTrue("an ad does not count", held()); state("buffering", 2622); assertTrue(held()); state("playing", 2622); assertFalse(held()); }
  @Test public void loadsThemThen() throws Exception { open(VIDEO); Shadows.shadowOf(web); boolean[] seen = { false }; state("playing", 2622); idle(10); assertFalse(held()); }
  @Test public void afterTwelveSeconds() throws Exception { open(VIDEO); idle(11500); assertTrue(held()); idle(600); assertFalse(held()); assertTrue(called()); }
  @Test public void whenSomeoneNavigates() throws Exception { open(VIDEO); a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)); assertFalse(held()); }
  @Test public void notOnOtherPages() throws Exception { open(null); assertFalse(held()); assertNotNull("trackers never", ask("https://mc.yandex.ru/metrika/tag.js")); assertNotNull(ask("https://ad.mail.ru/static/sync-loader.js")); assertNull(ask("https://odysseus.ctc.ru/player/843/1")); assertNull(ask("https://use.typekit.net/x.css")); }
  @Test public void closedMeanwhile() throws Exception { org.robolectric.android.controller.ActivityController<WatchActivity> c = Robolectric.buildActivity(WatchActivity.class, new Intent().putExtra((String) staticField("EXTRA_URL"), VIDEO)).setup(); c.pause().stop().destroy(); idle(13000); }
}
