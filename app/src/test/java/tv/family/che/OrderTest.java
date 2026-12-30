package tv.family.che;
import static org.junit.Assert.*;
import android.content.Intent; import android.os.Looper; import android.view.*; import android.webkit.*; import android.widget.*; import java.util.*; import java.util.concurrent.TimeUnit; import java.lang.reflect.*;
import org.json.JSONObject; import org.junit.*; import org.junit.runner.RunWith; import org.robolectric.*; import org.robolectric.android.controller.ActivityController; import org.robolectric.annotation.Config;
@RunWith(RobolectricTestRunner.class) @Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class OrderTest {
  static Object get(Object o, String n) { return org.robolectric.util.ReflectionHelpers.getField(o, n); }
  List<String> rows(HomeActivity a) throws Exception { LinearLayout p = (LinearLayout) get(a, "page"); List<String> r = new ArrayList<>(); for (int i = 0; i < p.getChildCount(); i++) if (p.getChildAt(i) instanceof TextView) r.add("" + ((TextView) p.getChildAt(i)).getText()); return r; }
  void state(PlayerBridge.Listener l, String s, String id, double t) throws Exception { l.onState(new PlayerBridge.State(new JSONObject().put("s", s).put("id", id).put("t", t).put("d", 2622).put("r", 1).put("title", "x"))); }
  /** Watches like on the TV: the start screen is paused, the video runs, back returns. */
  void watch(ActivityController<HomeActivity> home, String show, String id, double from, double to) throws Exception {
    home.pause(); ActivityController<WatchActivity> c = Robolectric.buildActivity(WatchActivity.class, new Intent().putExtra("url", "https://chetv.ru/show/x#chetv=" + id)).setup(); WatchActivity w = c.get();
    PlayerBridge.Listener l = (PlayerBridge.Listener) get(get(w, "bridge"), "listener"); WebView web = (WebView) get(w, "web"); state(l, "playing", id, from);
    web.getWebChromeClient().onShowCustomView(new FrameLayout(w), () -> { }); state(l, "playing", id, from); // only this counts
    // the page's answer to "which episode is this"
    Method look = WatchActivity.class.getDeclaredMethod("lookUp", PlayerBridge.State.class); look.setAccessible(true); Field up = WatchActivity.class.getDeclaredField("lookedUp"); up.setAccessible(true); up.set(w, null); look.invoke(w, get(w, "lastState"));
    Shadows.shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue(new JSONObject().put("page", "https://chetv.ru/show/x").put("show", show).put("episode", "1 выпуск").put("image", "").toString());
    state(l, "playing", id, to); Shadows.shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
    c.pause(); home.resume(); c.stop().destroy(); }
  @Test public void lastWatchedShowIsOnTop() throws Exception {
    ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).setup(); HomeActivity a = home.get(); List<List<String>> seen = new ArrayList<>();
    watch(home, "A", "843/1", 1, 40); watch(home, "B", "843/2", 1, 40); watch(home, "C", "843/3", 1, 40); seen.add(rows(a));
    watch(home, "A", "843/1", 40, 42); seen.add(rows(a)); // an old video continued for two seconds
    watch(home, "B", "843/9", 1, 30); seen.add(rows(a)); // another episode of an old show
    System.out.println("ROWS " + seen);
    assertEquals(Arrays.asList(Arrays.asList("C", "B", "A"), Arrays.asList("A", "C", "B"), Arrays.asList("B", "A", "C")), seen); }
  static String entry(String id, String show, String title) { return "{\"id\":\"" + id + "\",\"page\":\"https://chetv.ru/show/vlad-resaet\",\"show\":\"" + show + "\",\"title\":\"" + title + "\",\"image\":\"\",\"position\":199000,\"duration\":2610000}"; }
  @Test public void episodesOfOneShowShareARow() throws Exception {
    // exactly what is saved on the TV now
    RuntimeEnvironment.getApplication().getSharedPreferences("history", 0).edit().putString("entries", "[" + entry("843/3040032", "Шоу Влад решает 4 сезон", "63 выпуск ∙ 4 сезон") + "," + entry("843/3040037", "Влад решает", "64 выпуск ∙ 4 сезон") + "]").commit();
    ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).setup(); HomeActivity a = home.get(); assertEquals(Arrays.asList("Влад решает"), rows(a)); LinearLayout p = (LinearLayout) get(a, "page"); LinearLayout line = (LinearLayout) ((HorizontalScrollView) p.getChildAt(1)).getChildAt(0); assertEquals("both episodes in it", 2, line.getChildCount());
    watch(home, "Шоу Влад решает 3 сезон", "843/5", 1, 40); assertEquals(Arrays.asList("Влад решает"), rows(a)); watch(home, "Решала", "843/6", 1, 40); assertEquals(Arrays.asList("Решала", "Влад решает"), rows(a)); }
  @Test public void playersNameComesFirst() throws Exception { WatchActivity w = Robolectric.buildActivity(WatchActivity.class).setup().get(); ((WebView) get(w, "web")).getWebChromeClient().onShowCustomView(new FrameLayout(w), () -> { }); PlayerBridge.Listener l = (PlayerBridge.Listener) get(get(w, "bridge"), "listener"); l.onState(new PlayerBridge.State(new JSONObject().put("s", "playing").put("id", "843/7").put("t", 50).put("d", 2622).put("r", 1).put("show", "Влад решает").put("title", "4 сезон. 63 выпуск")));
    Shadows.shadowOf((WebView) get(w, "web")).getLastEvaluatedJavascriptCallback().onReceiveValue("{\"page\":\"https://chetv.ru/show/x\",\"show\":\"Любой другой заголовок\",\"episode\":\"63 выпуск\",\"image\":\"\"}"); assertEquals("Влад решает", new History(w).list().get(0).show); }
  @Test public void names() { for (String[] n : new String[][] { { "Влад решает", "Влад решает" }, { "Шоу Влад решает 4 сезон", "Влад решает" }, { "Влад решает 4 сезон", "Влад решает" }, { "Шоу Влад решает 4 сезон 63 выпуск", "Влад решает" }, { "Влад решает. 4 сезон", "Влад решает" }, { "+100500", "+100500" }, { "+100500 7 сезон", "+100500" }, { "Шоу Уральских пельменей", "Шоу Уральских пельменей" }, { "Дорожные войны 2.0", "Дорожные войны 2.0" }, { "Дорожные войны 2.0 12 сезон", "Дорожные войны 2.0" }, { "Улётное видео", "Улётное видео" } }) assertEquals(n[1], History.showName(n[0])); }
}
