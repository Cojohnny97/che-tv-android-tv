package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.FileOutputStream;
import java.time.Duration;

/** The schedule: what is on now, what cannot be watched, and the ways from there. Also the language. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class GuideTest {
    private static final String LONG = "/show/uletnoe_video", ARMY = "/serials/soldatyi";
    private Site site;
    private ActivityController<? extends Activity> controller;

    @Before public void remote() throws Exception {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        site = new Site(75);
        for (int i = 0; i < 2; i++) site.item("Дорожные войны", i * 30, 30, "/show/dorojnyie_voynyi", "/show/dorojnyie_voynyi/10-sezon/100" + i + "-vypusk");
        site.item("Улетное видео", 60, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Солдаты", 90, 60, ARMY, ARMY + "/3_sezon/37_seriya").item("Фильм", 150, 90, "", "")
                .item("Улетное видео", 240, 30, LONG, "").item("+100500", 270, 30, "/show/100500", "/show/100500/13-sezon/540-vypusk");
    }

    @After public void close() throws Exception { site.close(); }

    private void idle(long ms) throws Exception {
        for (long at = 0; at < ms; at += 100) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            Thread.sleep(5);
        }
    }

    private void open(Class<? extends Activity> screen) throws Exception {
        controller = Robolectric.buildActivity(screen).setup();
        for (int i = 0; i < 40 && !(focus() instanceof ViewGroup); i++) idle(100);
        idle(500);
    }

    private View window() { return controller.get().getWindow().getDecorView(); }
    private View focus() { return window().findFocus(); }

    private void go(int... directions) throws Exception {
        for (int direction : directions) {
            focus().focusSearch(direction).requestFocus(direction);
            idle(300);
        }
    }

    private static String texts(View view) {
        StringBuilder all = new StringBuilder();
        collect(view, all);
        return all.toString();
    }

    private static void collect(View view, StringBuilder all) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) all.append(((TextView) view).getText()).append('|');
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) collect(((ViewGroup) view).getChildAt(i), all);
    }

    /** The large text, without the times. */
    private String hero() { return texts(ReflectionHelpers.getField(controller.get(), "hero")).replaceAll("\\d\\d:\\d\\d – \\d\\d:\\d\\d", "TIME"); }

    private void shot(String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(window().getWidth(), window().getHeight(), Bitmap.Config.ARGB_8888);
        window().draw(new Canvas(bitmap));
        try (FileOutputStream out = new FileOutputStream(System.getProperty("shots") + "/" + name)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private Intent started() { return Shadows.shadowOf(controller.get()).getNextStartedActivity(); }

    @Test public void beginsWithWhatIsOnNow() throws Exception {
        open(GuideActivity.class);
        shot("guide.png");
        assertEquals("Улетное видео|TIME ∙ 67 выпуск|Сейчас в эфире|", hero());
        assertTrue(texts(focus()), texts(focus()).contains("В эфире|"));
        android.graphics.Rect seen = new android.graphics.Rect();
        assertTrue(focus().getGlobalVisibleRect(seen));
        assertTrue("all of it is visible: " + seen, seen.left >= 80 && seen.right <= 1840 && seen.bottom <= 1040);

        focus().performClick();
        assertEquals("Улетное видео60", started().getStringExtra(WatchActivity.EXTRA_STREAM));
        go(View.FOCUS_LEFT);
        assertEquals("Дорожные войны|TIME ∙ 1001 выпуск|Смотреть|", hero());
    }

    @Test public void saysWhatCannotBeWatched() throws Exception {
        open(GuideActivity.class);
        go(View.FOCUS_RIGHT);
        assertEquals("Солдаты|TIME ∙ 37 выпуск|В вашей стране смотреть нельзя|", hero());
        assertTrue(texts(focus()), texts(focus()).contains("Недоступно|"));
        focus().performClick();
        Intent intent = started();
        assertEquals("only the show's episodes", ShowActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(site.address + ARMY, intent.getStringExtra("page"));
        oldVersion(true);
        focus().performClick();
        intent = started();
        assertEquals("only the show's page", site.address + ARMY, intent.getStringExtra(WatchActivity.EXTRA_URL));
        assertTrue(intent.getBooleanExtra(WatchActivity.EXTRA_BROWSE, false));
        oldVersion(false);

        go(View.FOCUS_RIGHT);
        assertEquals("Фильм|TIME ∙ 5 выпуск|На сайте этого нет|", hero());
        assertTrue(texts(focus()), texts(focus()).contains("Нет на сайте|"));
        focus().performClick();
        focus().performLongClick();
        assertNull("there is no page", started());

        go(View.FOCUS_RIGHT);
        assertEquals("Улетное видео|TIME ∙ 5 выпуск|Этого выпуска на сайте нет, покажем другой|", hero());
        focus().performLongClick();
        assertEquals(site.address + LONG, started().getStringExtra("page"));
        go(View.FOCUS_RIGHT);
        assertEquals("other seasons of this show are blocked", "+100500|TIME ∙ 540 выпуск|Смотреть|", hero());
    }

    private static void oldVersion(boolean on) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().putBoolean("oldVersion", on).commit();
    }

    @Test public void buttonPlaysWhatIsOnNow() throws Exception {
        open(GuideActivity.class);
        go(View.FOCUS_UP);
        assertTrue(focus() instanceof TextView);
        focus().performClick();
        assertEquals("", started().getStringExtra(WatchActivity.EXTRA_STREAM));
        go(View.FOCUS_DOWN);
        assertTrue(hero(), hero().contains("Сейчас в эфире"));
    }

    @Test public void theNextProgrammeBegins() throws Exception {
        open(GuideActivity.class);
        go(View.FOCUS_LEFT);
        site.later(16);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(16));
        idle(1500);
        assertEquals("the selection stays", "Дорожные войны|TIME ∙ 1001 выпуск|Смотреть|", hero());
        go(View.FOCUS_RIGHT, View.FOCUS_RIGHT);
        assertEquals("Солдаты|TIME ∙ 37 выпуск|Сейчас в эфире, но в вашей стране смотреть нельзя|", hero());
    }

    @Test public void triesAgainAfterAFailure() throws Exception {
        site.close();
        open(GuideActivity.class);
        assertEquals("Не получилось загрузить программу|", hero());
        assertEquals("Повторить", ((TextView) focus()).getText().toString());
        remote();
        focus().performClick();
        for (int i = 0; i < 40 && !(focus() instanceof ViewGroup); i++) idle(100);
        assertEquals("Улетное видео|TIME ∙ 67 выпуск|Сейчас в эфире|", hero());
    }

    @Test public void germanAndBack() throws Exception {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(300);
        String russian = texts(window());
        assertTrue(russian, russian.contains("Все шоу|Сегодня на Че|") && russian.endsWith("Deutsch|"));
        go(View.FOCUS_RIGHT, View.FOCUS_RIGHT);
        assertEquals("Настройки", focus().getContentDescription());
        go(View.FOCUS_RIGHT);
        assertEquals("Deutsch", ((TextView) focus()).getText().toString());
        focus().performClick();
        idle(300);
        String german = texts(window());
        assertTrue(german, german.contains("Alle Shows|Live|") && german.endsWith("Русский|"));
        assertEquals("the button stays selected", "Русский", ((TextView) focus()).getText().toString());
        shot("home-german.png");

        open(GuideActivity.class);
        shot("guide-german.png");
        assertEquals("names are not translated", "Улетное видео|TIME ∙ Folge 67|Läuft gerade|", hero());
        Language.change(controller.get());
        open(GuideActivity.class);
        assertEquals("Улетное видео|TIME ∙ 67 выпуск|Сейчас в эфире|", hero());
    }

    @Test public void episodesInGerman() {
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication();
        String[][] names = { { "64 выпуск ∙ 4 сезон", "Folge 64 ∙ Staffel 4" }, { "4 сезон. 63 выпуск", "Staffel 4. Folge 63" },
                { "37 серия", "Folge 37" }, { "Выпуск 12", "Folge 12" }, { "Последний выпуск", "Последний выпуск" },
                { "12 выпусков подряд", "12 выпусков подряд" }, { "Брат 2", "Брат 2" }, { "", "" } };
        for (String[] name : names) assertEquals(name[0], Language.episode(app, name[0]));
        String notes = "Новое: эфир\nDE: Neu: Programm\n";
        assertEquals("Новое: эфир", Language.notes(app, notes));
        Language.change(app);
        for (String[] name : names) assertEquals(name[1], Language.episode(app, name[0]));
        assertEquals("Neu: Programm", Language.notes(app, notes));
        assertEquals("nothing Russian in German", "", Language.notes(app, "Новое: эфир"));
    }

    /** Russian is the default, also on a TV that is set to German. */
    @Config(qualifiers = "de-w960dp-h540dp-land-television-xhdpi")
    @Test public void russianOnAGermanTv() throws Exception {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(300);
        assertTrue(texts(window()), texts(window()).contains("Все шоу|"));
    }

    @Test public void everyTextIsTranslated() throws Exception {
        android.content.res.Configuration german = new android.content.res.Configuration();
        german.setLocale(java.util.Locale.GERMAN);
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication(), other = app.createConfigurationContext(german);
        for (java.lang.reflect.Field field : R.string.class.getFields()) {
            if (!field.getDeclaringClass().getName().startsWith("tv.family.che")) continue;
            String russian = app.getString(field.getInt(null)), text = other.getString(field.getInt(null));
            if (!russian.matches("(?s).*[а-яА-Я].*") || field.getName().equals("app_name")) continue;
            assertFalse(field.getName() + " is still Russian: " + text, text.matches("(?s).*[а-яА-Я].*"));
            assertEquals(field.getName(), russian.replaceAll("[^%]", "").length(), text.replaceAll("[^%]", "").length());
        }
    }

    @Test public void theStartScreenRemembersTheButton() throws Exception {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(300);
        go(View.FOCUS_RIGHT);
        focus().performClick();
        assertNotNull(started());
        controller.pause().stop().start().resume();
        idle(300);
        assertEquals("Сегодня на Че", ((TextView) focus()).getText().toString());
    }
}
