package tv.family.che;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;

/** The large picture and its texts belong to the selected video. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class HeroTest {
    private final History history = new History(RuntimeEnvironment.getApplication());
    private ActivityController<HomeActivity> controller;

    private void watched(int id, int color, long position) {
        History.Entry entry = new History.Entry();
        entry.id = "843/" + id;
        entry.page = "https://chetv.ru/show/x";
        entry.show = "Шоу";
        entry.title = id + " выпуск";
        entry.image = "";
        entry.positionMs = position;
        entry.durationMs = 2_622_000;
        history.save(entry);
        Bitmap picture = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        picture.eraseColor(color);
        history.saveThumbnail(entry.id, picture);
    }

    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** Time for a picture to be read in the background, shown and faded in. */
    private static void rest() throws Exception {
        for (int i = 0; i < 10; i++) {
            idle(100);
            Thread.sleep(20);
        }
    }

    private View window() { return controller.get().getWindow().getDecorView(); }

    /** The strongest color in the large picture: R, G, B, or - without a picture. */
    private String color() {
        Bitmap screen = Bitmap.createBitmap(window().getWidth(), window().getHeight(), Bitmap.Config.ARGB_8888);
        window().draw(new Canvas(screen));
        int c = screen.getPixel(1700, 200), red = Color.red(c), green = Color.green(c), blue = Color.blue(c);
        int most = Math.max(red, Math.max(green, blue));
        return most < 100 ? "-" : most == red ? "R" : most == green ? "G" : "B";
    }

    private String texts() {
        StringBuilder all = new StringBuilder();
        collect(ReflectionHelpers.getField(controller.get(), "hero"), all);
        return all.toString();
    }

    private static void collect(View view, StringBuilder all) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) all.append(((TextView) view).getText()).append('|');
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            collect(((ViewGroup) view).getChildAt(i), all);
        }
    }

    private void select(int direction) {
        window().findFocus().focusSearch(direction).requestFocus(direction);
    }

    @Before public void remote() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        rest();
    }

    @Test public void followsTheSelection() throws Exception {
        watched(1, Color.BLUE, 2_622_000);
        watched(2, Color.GREEN, 3_725_000 / 2);
        watched(3, Color.RED, 668_000);
        open();
        assertEquals("the video watched last", "Шоу|3 выпуск|Продолжить с 11:08|", texts());
        assertEquals("R", color());

        select(View.FOCUS_RIGHT);
        assertEquals("texts at once", "Шоу|2 выпуск|Продолжить с 31:02|", texts());
        rest();
        assertEquals("G", color());

        select(View.FOCUS_RIGHT);
        rest();
        assertEquals("Шоу|1 выпуск|Просмотрено|", texts());
        assertEquals("B", color());
    }

    @Test public void latePictureIsNotShown() throws Exception {
        watched(1, Color.GREEN, 60_000);
        watched(2, Color.RED, 60_000);
        open();
        select(View.FOCUS_RIGHT);
        idle(200); // the picture is being read in the background ...
        Thread.sleep(400);
        controller.pause().stop(); // ... and arrives when it is no longer wanted
        rest();
        assertEquals("-", color());
    }

    @Test public void buttonKeepsThePicture() throws Exception {
        watched(1, Color.GREEN, 60_000);
        watched(2, Color.RED, 60_000);
        open();
        select(View.FOCUS_RIGHT);
        rest();
        select(View.FOCUS_UP);
        rest();
        assertTrue(window().findFocus() instanceof TextView);
        assertEquals("G", color());

        controller.pause().stop();
        assertEquals("the memory is free for the video", "-", color());
        controller.start().resume();
        rest();
        assertTrue("still the button", window().findFocus() instanceof TextView);
        assertEquals("the video watched last", "R", color());
        assertTrue(texts(), texts().contains("2 выпуск"));
    }

    @Test public void comesBackToTheVideo() throws Exception {
        watched(1, Color.GREEN, 60_000);
        watched(2, Color.RED, 60_000);
        open();
        select(View.FOCUS_RIGHT);
        controller.pause().stop();
        watched(1, Color.GREEN, 125_000);
        controller.start().resume();
        rest();
        assertEquals("Шоу|1 выпуск|Продолжить с 02:05|", texts());
        assertEquals("G", color());
        assertFalse(window().findFocus() instanceof TextView);
    }

    @Test public void newListKeepsTheSelection() throws Exception {
        for (int id = 1; id <= 3; id++) watched(id, Color.GREEN, 60_000);
        open();
        select(View.FOCUS_RIGHT);
        ReflectionHelpers.callInstanceMethod(controller.get(), "showEntries"); // as when an update is found
        rest();
        assertEquals("Шоу|2 выпуск|Продолжить с 01:00|", texts());
        assertFalse(window().findFocus() instanceof TextView);
    }

    @Test public void versionCanBeRead() throws Exception {
        watched(1, Color.GREEN, 60_000);
        open();
        StringBuilder all = new StringBuilder();
        collect(window(), all);
        String version = "Версия " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
        assertTrue(all.toString(), all.toString().contains("|" + version + "|"));
    }

    @Test public void nothingWatchedYet() throws Exception {
        open();
        assertEquals(controller.get().getString(R.string.recent_empty) + "|", texts());
        assertEquals("-", color());
        assertTrue(window().findFocus() instanceof TextView);
    }
}
