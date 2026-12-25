package tv.family.che;
import static org.junit.Assert.*;
import android.graphics.*; import android.view.*; import android.widget.*; import java.io.*; import java.util.*;
import org.junit.*; import org.junit.runner.RunWith; import org.robolectric.*; import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class HomeTest {
  static String s(String... x) { return String.join("|", x); }
  History h; HomeActivity a;
  void add(String show, int ep, int id, long pos) { History.Entry e = new History.Entry(); e.id = "843/" + id; e.page = "https://chetv.ru/show/x" + show.hashCode(); e.show = show; e.title = ep + " выпуск ∙ 4 сезон"; e.image = ""; e.positionMs = pos; e.durationMs = 2_622_000; h.save(e);
    if (ep == 7) return; Bitmap b = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); Paint p = new Paint(); p.setShader(new LinearGradient(0, 0, 640, 360, Color.HSVToColor(new float[] { id * 47 % 360, .6f, .8f }), Color.HSVToColor(new float[] { (id * 47 + 60) % 360, .7f, .3f }), Shader.TileMode.CLAMP)); c.drawPaint(p); h.saveThumbnail(e.id, b); }
  void idle() throws Exception { View d = a.getWindow().getDecorView(); Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888); for (int i = 0; i < 10; i++) { Thread.sleep(8); Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60)); d.draw(new Canvas(b)); } }
  String now() { View f = a.getWindow().getDecorView().findFocus(); if (f == null) return "nothing"; if (f instanceof TextView) return "button"; LinearLayout c = (LinearLayout) f; return ((TextView) c.getChildAt(1)).getText().toString().split(" ")[0]; }
  String go(int code) throws Exception { View d = a.getWindow().getDecorView(); if (!d.dispatchKeyEvent(new KeyEvent(0, code))) { int dir = code == 19 ? View.FOCUS_UP : code == 20 ? View.FOCUS_DOWN : code == 21 ? View.FOCUS_LEFT : View.FOCUS_RIGHT; View n = a.getWindow().getDecorView().findFocus() == null ? null : a.getWindow().getDecorView().findFocus().focusSearch(dir); if (n != null) n.requestFocus(dir); } d.dispatchKeyEvent(new KeyEvent(1, code)); idle(); View f = a.getWindow().getDecorView().findFocus(); System.out.println("KEY " + code + " -> " + now() + " touch " + d.isInTouchMode()); if (f == null) return "nothing"; Rect r = new Rect(); f.getGlobalVisibleRect(r); boolean seen = r.left >= 80 && r.right <= 1840 && r.top >= 40 && r.bottom <= 1040 && r.height() >= f.getHeight() * f.getScaleY() - 1 && r.width() >= f.getWidth() * f.getScaleX() - 1; return now() + (seen ? "" : "(cut " + r + " of " + f.getWidth() + "x" + f.getHeight() + ")"); }
  void shot(String n) throws Exception { View d = a.getWindow().getDecorView(); Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888); d.draw(new Canvas(b)); try (FileOutputStream o = new FileOutputStream(System.getProperty("shots") + "/" + n)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); } }
  @Test public void lists() throws Exception {
    android.content.Context c = RuntimeEnvironment.getApplication();
    c.getSharedPreferences("history", 0).edit().putString("entries", "[{\"url\":\"https://chetv.ru/show\",\"title\":\"Шоу\",\"position\":20000,\"duration\":2622000}]").commit();
    h = new History(c); assertTrue("old page entries are gone", h.list().isEmpty());
    add("Утилизатор", 9, 11, 900_000); add("Решала", 5, 21, 400_000); add("Решала", 6, 22, 2_620_000); add("Дорожные войны", 7, 31, 90_000); add("Выжить в лесу", 1, 41, 90_000); add("+100500", 2, 51, 700_000);
    add("Влад решает", 59, 59, 800_000); add("Влад решает", 60, 60, 2_620_000); add("Влад решает", 61, 61, 100_000); add("Влад решает", 62, 62, 2_620_000); add("Влад решает", 63, 63, 1_800_000); add("Влад решает", 64, 64, 342_000);
    androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    a = Robolectric.buildActivity(HomeActivity.class).setup().get(); View w = a.getWindow().getDecorView(); StringBuilder t = new StringBuilder(); for (View v = w; v != null; v = v instanceof ViewGroup ? ((ViewGroup) v).getFocusedChild() : null) t.append(v.getClass().getSimpleName()).append(v.isFocused() ? "*" : "").append(" > "); System.out.println("CHAIN " + t); idle(); System.out.println("AFTER " + w.findFocus() + " / " + a.getWindow().getDecorView().findFocus()); shot("home1.png");
    List<String> way = new ArrayList<>(); way.add(now()); for (int k : new int[] { 19, 20, 22, 22, 20, 20, 19, 19, 22, 22, 22, 22, 21, 20, 20, 20, 20, 22, 22, 20, 20, 19, 19 }) way.add(go(k)); System.out.println("WAY " + way); shot("home2.png");
    assertEquals(Arrays.asList("64", "button", "64", "63", "62", "2", "1", "2", "62", "61", "60", "59", "59", "60", "2", "1", "7", "6", "5", "5", "9", "9", "5", "7"), way);
    assertEquals("1", go(19)); assertEquals("2", go(19)); assertEquals("60", go(19)); shot("home3.png"); assertEquals("button", go(19)); assertEquals("60", go(20)); assertEquals("61", go(21));
    a.getWindow().getDecorView().findFocus().performClick(); String url = Shadows.shadowOf(a).getNextStartedActivity().getStringExtra("url"); assertTrue(url, url.endsWith("#chetv=843/61"));
    h.save(h.find("843/61")); org.robolectric.util.ReflectionHelpers.callInstanceMethod(a, "showEntries"); idle(); assertEquals("same video selected again", "61", now()); assertEquals("now the first in its row", "64", go(22));
  }
}
