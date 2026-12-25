package tv.family.che;
import static org.junit.Assert.*;
import android.app.Activity; import android.os.Looper; import android.view.*; import android.webkit.*; import android.widget.FrameLayout;
import androidx.webkit.JavaScriptReplyProxy;
import java.lang.reflect.*; import java.util.*; import java.util.concurrent.TimeUnit;
import org.json.JSONObject; import org.junit.*; import org.junit.runner.RunWith; import org.robolectric.*; import org.robolectric.annotation.Config;
@RunWith(RobolectricTestRunner.class) @Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class KeysTest {
  WatchActivity a; List<String> sent = new ArrayList<>(); boolean playing = true; double pos = 100;
  static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
  void state() throws Exception { Method m = WatchActivity.class.getDeclaredMethod("onVideoState", PlayerBridge.State.class); m.setAccessible(true);
    m.invoke(a, new PlayerBridge.State(new JSONObject().put("s", playing ? "playing" : "paused").put("t", pos).put("d", 2665).put("r", 1))); }
  void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS); }
  void key(int code) throws Exception { sent.clear(); View d = a.getWindow().getDecorView(); d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code)); idle(60); d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code)); idle(1500); }
  @Before public void start() throws Exception {
    a = Robolectric.buildActivity(WatchActivity.class).setup().get(); Object bridge = get(a, "bridge");
    try { Field l = PlayerBridge.class.getDeclaredField("listener"); l.setAccessible(true); if (l.get(bridge) == null) fail("no listener"); } catch (NoSuchFieldException e) { }
    Field f = PlayerBridge.class.getDeclaredField("frame"); f.setAccessible(true);
    f.set(bridge, new JavaScriptReplyProxy() { public void postMessage(String m) { sent.add(m); try { if (m.equals("pause")) playing = false; if (m.equals("play")) playing = true; state(); } catch (Exception e) { throw new RuntimeException(e); } } public void postMessage(byte[] b) {} });
    state(); FrameLayout page = new FrameLayout(a); View inner = new View(a); inner.setFocusable(true); inner.setFocusableInTouchMode(true); page.addView(inner, -1, -1);
    WebView web = (WebView) get(a, "web"); Shadows.shadowOf(web).getWebChromeClient().onShowCustomView(page, () -> {}); inner.requestFocus(); idle(500); sent.clear(); }
  boolean only(String c) { return Collections.frequency(sent, c) == 1 && !sent.contains(c.equals("pause") ? "play" : "pause"); }
  @Test public void okRightAfterFullscreen() throws Exception { key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("sent " + sent, only("pause")); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("then " + sent, only("play")); }
  @Test public void okWhenControlsHidden() throws Exception { idle(9000); state(); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("sent " + sent, only("pause")); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("then " + sent, only("play")); }
  @Test public void okAfterSeeking() throws Exception { idle(9000); key(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("seek sent " + sent, sent.toString().contains("seek:11")); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("sent " + sent, only("pause")); }
  @Test public void okWhileControlsFadeOut() throws Exception { for (int ms = 3800; ms < 7600; ms += 400) { playing = true; state(); idle(9000); key(KeyEvent.KEYCODE_DPAD_UP); idle(ms - 1500); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("after " + ms + " sent " + sent, only("pause")); } }
  @Test public void longPressSwitchesOnThePage() throws Exception { Method m = WatchActivity.class.getDeclaredMethod("leaveFullscreen"); m.setAccessible(true); m.invoke(a); boolean before = (Boolean) get(a, "jumpBetweenObjects"); View d = a.getWindow().getDecorView(); long t = 1000; d.dispatchKeyEvent(new KeyEvent(t, t, 0, 23, 0)); d.dispatchKeyEvent(new KeyEvent(t, t + 500, 0, 23, 1, 0, 0, 0, KeyEvent.FLAG_LONG_PRESS)); d.dispatchKeyEvent(new KeyEvent(t, t + 600, 1, 23, 0)); assertNotEquals(before, get(a, "jumpBetweenObjects")); }
  View focus() { return a.getWindow().getDecorView().findFocus(); }
  void arrow(int code) throws Exception { View d = a.getWindow().getDecorView(); sent.clear(); if (!d.dispatchKeyEvent(new KeyEvent(0, code))) { int dir = code == 19 ? View.FOCUS_UP : code == 20 ? View.FOCUS_DOWN : code == 21 ? View.FOCUS_LEFT : View.FOCUS_RIGHT; View n = focus() == null ? null : focus().focusSearch(dir); if (n != null) n.requestFocus(dir); } d.dispatchKeyEvent(new KeyEvent(1, code)); idle(300); }
  String name(View v) { return v == null ? "nothing" : v.getId() > 0 ? a.getResources().getResourceEntryName(v.getId()) : v instanceof android.widget.TextView ? "" + ((android.widget.TextView) v).getText() : v.getClass().getSimpleName(); }
  @Test public void buttonsCanBeReachedAndPressed() throws Exception { idle(9000); List<String> way = new ArrayList<>(); for (int c : new int[] { 19, 19, 22, 19, 20, 20, 20 }) { arrow(c); way.add(name(focus())); } System.out.println("BUTTONS " + way);
    View forward = a.findViewById(androidx.media3.ui.R.id.exo_ffwd_with_amount); if (forward == null) forward = a.findViewById(androidx.media3.ui.R.id.exo_ffwd); idle(9000); arrow(19); forward.requestFocus(); assertSame(forward, focus()); key(KeyEvent.KEYCODE_DPAD_CENTER); System.out.println("FORWARD " + sent); assertTrue("" + sent, sent.toString().contains("seek:") && !sent.contains("pause")); }
  double last() { double to = -1; for (String m : sent) if (m.startsWith("seek:")) to = Double.parseDouble(m.substring(5)); return to; }
  double hold(int code, long ms, int every) throws Exception { idle(9000); pos = 100; state(); sent.clear(); View d = a.getWindow().getDecorView(); long t = android.os.SystemClock.uptimeMillis(); d.dispatchKeyEvent(new KeyEvent(t, t, 0, code, 0)); int n = 1; for (long e = 400; e <= ms; e += every) { idle(every); d.dispatchKeyEvent(new KeyEvent(t, t + e, 0, code, n++)); } d.dispatchKeyEvent(new KeyEvent(t, t + ms, 1, code, 0)); idle(1500); return last(); }
  @Test public void holdingSkipsFaster() throws Exception { double one = hold(22, 0, 50), two = hold(22, 2000, 50), slowKeys = hold(22, 2000, 200), four = hold(22, 4000, 50); System.out.println("HOLD tap " + one + ", 2 s " + two + ", 2 s slow remote " + slowKeys + ", 4 s " + four);
    assertEquals(110, one, 1.5); assertTrue(two > 200 && two < 400); assertEquals("same speed on another remote", two, slowKeys, 45); assertTrue(four - 100 > 2 * (two - 100)); assertTrue("not beyond the end " + four, four <= 2665); }
  @Test public void arrowsSkipWhileTheButtonsAreVisible() throws Exception {
    pos = 100; state(); key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("right after opening, sent " + sent, 110, last(), 1.5);
    idle(9000); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("sent " + sent, only("pause")); idle(3000); pos = 100; state();
    key(KeyEvent.KEYCODE_DPAD_LEFT); assertEquals("while paused, sent " + sent, 90, last(), 1.5); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("OK still continues, sent " + sent, only("play")); }
  /** While the controls fade out, Android selects the settings. The arrows were stuck there after a pause. */
  @Test public void skipAfterPausingWhileControlsFadeOut() throws Exception { for (int ms = 3800; ms < 7600; ms += 400) { playing = true; pos = 100; state(); idle(9000); key(KeyEvent.KEYCODE_DPAD_UP); idle(ms - 1500); key(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue("after " + ms + " sent " + sent, only("pause")); pos = 100; state(); key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("after " + ms + ", selected " + name(focus()) + ", sent " + sent, 110, last(), 1.5); } }
  @Test public void sameTimeTwiceDoesNotCrash() throws Exception { idle(9000); View d = a.getWindow().getDecorView(); d.dispatchKeyEvent(new KeyEvent(5000, 5000, 0, 22, 0)); d.dispatchKeyEvent(new KeyEvent(5000, 5400, 0, 22, 1)); d.dispatchKeyEvent(new KeyEvent(5000, 5400, 0, 22, 2)); d.dispatchKeyEvent(new KeyEvent(5000, 5450, 1, 22, 0)); idle(1500); assertTrue(last() > 105); }
}
