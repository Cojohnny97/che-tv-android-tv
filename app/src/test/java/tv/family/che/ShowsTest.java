package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONArray;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.FileOutputStream;
import java.time.Duration;
import java.util.Collection;
import java.util.List;

/** The app's own lists of shows and episodes: the site's order, everything the site has, and the way into a video. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class ShowsTest {
    private static final String VLAD = "/show/vlad-resaet";
    private static final Bitmap SCREEN = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
    private Site site;
    private ActivityController<? extends Activity> controller;

    @Before public void remote() throws Exception {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        site = new Site(0);
    }

    @After public void close() throws Exception { site.close(); }

    // ---- The site --------------------------------------------------------------------------

    private void shows(String kind, String... titles) throws Exception {
        JSONArray data = new JSONArray();
        for (String title : titles) {
            data.put(new JSONObject().put("title", title).put("url", "/" + kind + "/" + title.toLowerCase()).put("horizontal_picture", JSONObject.NULL));
        }
        site.page("/api/projects?type=" + kind + "&filter_type=online&sort=popular&online_page=1&limit=500",
                new JSONObject().put("status", "success").put("data", data).toString());
    }

    private void allShows() throws Exception {
        shows("show", "Vlad", "Util", "Svyazi", "Pritvor", "Avtoblog", "Ohotniki", "Tainy");
        shows("serials", "Soldatyi", "Bratya", "Pauk");
        shows("kino", "Film");
    }

    private String tab(int season) {
        return "<a href=\"" + site.address + VLAD + "/" + season + "-sezon\" title=\"" + season + " сезон\" data-tab=\"" + season + "_sezon\"\n"
                + " data-href=\"#season-" + season + "\" class=\"tab-control__tabs__container__item__link season-link \">\n " + season + " сезон </a>";
    }

    /** The newest comes first, and the page has at most eight of a season. */
    private String content(int season, int newest, int oldest) {
        StringBuilder html = new StringBuilder("<div class=\"tab-control__content \" id=\"" + season + "_sezon\"><div class=\"row\">");
        for (int i = newest; i >= Math.max(oldest, newest - 7); i--) {
            html.append("<a href=\"").append(site.address).append(VLAD).append("/").append(season).append("-sezon/").append(i)
                    .append("-vypusk\"\n data-video-id=\"3fa1\" data-vm-id=\"").append(3000 + i).append("\" class=\"card card--md-vertical episode-link \" title=\"")
                    .append(i).append(" выпуск\"> <div class=\"card__image\" style=\"background-image: url(https://pictures.test/").append(i)
                    .append(".jpeg)\"><span class=\"duration-video\">43:42</span></div><div class=\"card__title\">").append(i).append(" выпуск ∙ ")
                    .append(season).append(" сезон</div></a>");
        }
        if (newest - oldest > 7) {
            html.append("<a href=\"x\" data-season=\"id-").append(season).append("\" class=\"btn-red js-button-show-more\" title=\"Показать еще\">Показать еще</a>");
        }
        return html + "</div></div>";
    }

    private void season(int season, int newest, int oldest) throws Exception {
        JSONArray data = new JSONArray();
        for (int i = newest; i >= oldest; i--) {
            data.put(new JSONObject().put("id", "x").put("vm_id", 3000 + i).put("title", i + " выпуск").put("season", season)
                    .put("url", site.address + VLAD + "/" + season + "-sezon/" + i + "-vypusk").put("poster", "https://pictures.test/" + i + ".jpeg")
                    .put("formatted_duration", "43:42"));
        }
        site.page("/api/videos/id-" + season, new JSONObject().put("status", "success").put("data", data).toString());
    }

    /** Season 4 with 16 episodes, season 3 with 5. */
    private void vlad() throws Exception {
        site.page(VLAD, "<iframe class=\"video__iframe\" src=\"https://player.test/player/843/3064?autoplay=1\"></iframe>"
                + tab(4) + tab(3) + content(4, 64, 49) + content(3, 47, 43));
        season(4, 64, 49);
    }

    private void watched(int episode, int season, long positionMs) {
        History.Entry entry = new History.Entry();
        entry.id = "843/" + (3000 + episode); entry.page = "https://chetv.ru" + VLAD; entry.show = "Влад решает";
        entry.title = episode + " выпуск ∙ " + season + " сезон"; entry.image = "";
        entry.positionMs = positionMs; entry.durationMs = 2_622_000;
        new History(RuntimeEnvironment.getApplication()).save(entry);
    }

    // ---- The screen ------------------------------------------------------------------------

    private void idle(long ms) throws Exception {
        for (long at = 0; at < ms; at += 100) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            Thread.sleep(5);
        }
    }

    private void open(Class<? extends Activity> screen, Intent intent) throws Exception {
        controller = Robolectric.buildActivity(screen, intent).setup();
        for (int i = 0; i < 100 && !(focus() instanceof BrowseActivity.Card); i++) idle(100);
        idle(500);
    }

    private void openVlad() throws Exception {
        Activity from = Robolectric.buildActivity(Activity.class).get();
        ShowActivity.open(from, site.address + VLAD, "Влад решает", "");
        open(ShowActivity.class, Shadows.shadowOf(from).getNextStartedActivity());
    }

    private View window() { return controller.get().getWindow().getDecorView(); }
    private View focus() { return window().findFocus(); }

    private void go(int... directions) throws Exception {
        for (int direction : directions) {
            focus().focusSearch(direction).requestFocus(direction);
            for (int i = 0; i < 4; i++) {
                idle(100);
                window().draw(new Canvas(SCREEN)); // it only scrolls while it is drawn
            }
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

    /** The name under the selected picture. */
    private String now() { return ((TextView) ((ViewGroup) focus()).getChildAt(1)).getText().toString(); }

    private String hero() { return texts(ReflectionHelpers.getField(controller.get(), "hero")); }

    private String rows() { return texts(ReflectionHelpers.getField(controller.get(), "rows")); }

    private int cards() { return count(window()); }

    private static int count(View view) {
        if (view instanceof BrowseActivity.Card) return 1;
        int cards = 0;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) cards += count(((ViewGroup) view).getChildAt(i));
        return cards;
    }

    private void shot(String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(window().getWidth(), window().getHeight(), Bitmap.Config.ARGB_8888);
        window().draw(new Canvas(bitmap));
        try (FileOutputStream out = new FileOutputStream(System.getProperty("shots") + "/" + name)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private Intent started() { return Shadows.shadowOf(controller.get()).getNextStartedActivity(); }

    // ---- All shows -------------------------------------------------------------------------

    @Test public void allShowsInTheSitesOrder() throws Exception {
        allShows();
        open(ShowsActivity.class, new Intent());
        shot("shows.png");
        assertEquals("Vlad", now());
        assertEquals("Vlad||", hero()); // nothing below the name
        String rows = rows().replaceAll("(\\w+)\\|\\1\\|", "$1|"); // the name is also in place of the picture
        assertEquals("Шоу|Vlad|Util|Svyazi|Pritvor|Avtoblog|Ohotniki|Tainy|Сериалы|Soldatyi|Недоступно|Soldatyi|Bratya|Pauk|Фильмы|Film|", rows);

        go(View.FOCUS_RIGHT, View.FOCUS_DOWN);
        assertEquals("straight down", "Tainy", now());
        go(View.FOCUS_UP, View.FOCUS_RIGHT, View.FOCUS_RIGHT, View.FOCUS_RIGHT);
        assertEquals("Avtoblog", now());
        go(View.FOCUS_RIGHT);
        assertEquals("the line ends here", "Avtoblog", now());
        go(View.FOCUS_DOWN);
        assertEquals("the last one of a shorter line", "Tainy", now());
        go(View.FOCUS_DOWN);
        assertEquals("Bratya", now());
        go(View.FOCUS_LEFT);
        assertTrue("two seasons are blocked", texts(focus()).contains("Недоступно|"));
        go(View.FOCUS_DOWN);
        assertEquals("Film", now());
        android.graphics.Rect seen = new android.graphics.Rect();
        assertTrue(focus().getGlobalVisibleRect(seen));
        assertTrue("all of it is visible: " + seen, seen.bottom <= 1040 && seen.height() >= focus().getHeight());
        focus().performClick();
        Intent intent = started();
        assertEquals(ShowActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(site.address + "/kino/film", intent.getStringExtra("page"));

        controller.pause().stop().start().resume();
        idle(500);
        assertEquals("still there after coming back", "Film", now());
        go(View.FOCUS_UP, View.FOCUS_UP, View.FOCUS_UP, View.FOCUS_UP);
        assertTrue("the site itself", focus() instanceof TextView);
        focus().performClick();
        assertEquals(WatchActivity.class.getName(), started().getComponent().getClassName());
        go(View.FOCUS_DOWN);
        assertEquals("Vlad", now());
    }

    @Test public void withoutAConnection() throws Exception {
        controller = Robolectric.buildActivity(ShowsActivity.class).setup();
        idle(1500);
        assertEquals("Не получилось загрузить|", hero());
        assertEquals("Повторить", ((TextView) focus()).getText().toString());
        allShows();
        focus().performClick();
        for (int i = 0; i < 100 && !(focus() instanceof BrowseActivity.Card); i++) idle(100);
        assertEquals("Vlad", now());
    }

    // ---- One show --------------------------------------------------------------------------

    @Test public void theSeasonsWithTheirEpisodes() throws Exception {
        vlad();
        openVlad();
        shot("show.png");
        assertEquals("64 выпуск", now());
        assertEquals("Влад решает|64 выпуск ∙ 4 сезон ∙ 43:42|Смотреть|", hero());
        String rows = rows().replace("Влад решает|", "");
        assertTrue(rows, rows.startsWith("4 сезон|64 выпуск|63 выпуск|62 выпуск|"));
        assertTrue(rows, rows.endsWith("50 выпуск|49 выпуск|3 сезон|47 выпуск|46 выпуск|45 выпуск|44 выпуск|43 выпуск|"));
        for (int i = 0; i < 9; i++) go(View.FOCUS_RIGHT);
        assertEquals("beyond those that are on the page", "55 выпуск", now());
        go(View.FOCUS_DOWN);
        assertEquals("47 выпуск", now());
        go(View.FOCUS_RIGHT, View.FOCUS_UP);
        assertEquals("where it was", "55 выпуск", now());
        go(View.FOCUS_DOWN);
        assertEquals("46 выпуск", now());

        focus().performClick();
        Intent intent = started();
        assertEquals("843/3046", intent.getStringExtra(WatchActivity.EXTRA_DIRECT));
        assertEquals(site.address + VLAD + "/3-sezon/46-vypusk#chetv=843/3046", intent.getStringExtra(WatchActivity.EXTRA_URL));
        assertEquals("46 выпуск ∙ 3 сезон", intent.getStringExtra("title"));
        assertFalse(intent.getBooleanExtra(WatchActivity.EXTRA_BROWSE, false));
    }

    @Test public void beginsWithTheOneWatchedLast() throws Exception {
        vlad();
        watched(64, 4, 100_000);
        watched(51, 4, 230_000); // the page itself does not have it
        openVlad();
        assertEquals("51 выпуск", now());
        assertEquals("Влад решает|51 выпуск ∙ 4 сезон|Продолжить с 03:50|", hero());
        controller.pause().stop();
        watched(45, 3, 2_620_000);
        controller.start().resume();
        idle(500);
        assertEquals("45 выпуск", now());
        assertTrue(hero(), hero().endsWith("Просмотрено|"));
        assertEquals("the others of season 4 come when they are needed", 13, cards());
        go(View.FOCUS_UP);
        assertEquals("64 выпуск", now());
        assertEquals(21, cards());
        go(View.FOCUS_DOWN);
        assertEquals("45 выпуск", now());
        go(View.FOCUS_RIGHT);
        controller.pause().stop().start().resume();
        idle(500);
        assertEquals("nothing new was watched", "44 выпуск", now());
    }

    @Test public void theRestComesWithTheNextKeyIfTheConnectionWasGone() throws Exception {
        vlad();
        site.page("/api/videos/id-4", "gone");
        openVlad();
        assertEquals("8 of 16, and 5", 13, cards());
        season(4, 64, 49);
        go(View.FOCUS_RIGHT);
        idle(500);
        assertEquals("63 выпуск", now());
        assertEquals(21, cards());
    }

    /** One show has a page of its own, with buttons instead of the tabs. */
    @Test public void aShowWithItsOwnPage() throws Exception {
        site.page(VLAD, "<iframe src=\"https://player.test/player/843/3064\"></iframe>"
                + "<button class=\" opasnye_sviazi_episodes__nav_button active \" data-season-id=\"id-4\"> <div class=\"corner rt\"></div> 4 сезон </button>"
                + "<button class=\" opasnye_sviazi_episodes__nav_button \" data-season-id=\"id-3\">\n<div class=\"corner rt\"></div> 3 сезон\n</button>"
                + "<a href=\"x\" data-card-track-id=\"y\" class=\"episode_card\"><div class=\"episode_card__title\">64 выпуск</div></a>");
        season(4, 64, 49);
        season(3, 47, 43);
        openVlad();
        assertEquals("64 выпуск", now());
        assertEquals("the others come when they are needed", 21, cards());
        go(View.FOCUS_DOWN);
        assertEquals("Влад решает|47 выпуск ∙ 3 сезон ∙ 43:42|Смотреть|", hero());
    }

    @Test public void aFilm() throws Exception {
        site.page(VLAD, "<iframe src=\"https://player.test/player/843/1409022\"></iframe>");
        openVlad();
        assertEquals(1, cards());
        assertEquals("Влад решает", now());
        focus().performClick();
        assertEquals(site.address + VLAD + "#chetv=843/1409022", started().getStringExtra(WatchActivity.EXTRA_URL));
    }

    @Test public void aBlockedSeasonIsMarkedButCanBeTried() throws Exception {
        vlad();
        new Availability(RuntimeEnvironment.getApplication()).remember("https://chetv.ru" + VLAD + "/3-sezon/47-vypusk", Availability.State.BLOCKED);
        openVlad();
        assertFalse(texts(focus()).contains("Недоступно|"));
        go(View.FOCUS_DOWN);
        assertTrue(texts(focus()).contains("Недоступно|"));
        assertTrue(hero(), hero().endsWith("В вашей стране смотреть нельзя|"));
        focus().performClick();
        assertEquals("843/3047", started().getStringExtra(WatchActivity.EXTRA_DIRECT));
    }

    @Test public void german() throws Exception {
        Language.change(RuntimeEnvironment.getApplication());
        vlad();
        openVlad();
        assertEquals("Folge 64", now());
        assertEquals("Влад решает|Folge 64 ∙ Staffel 4 ∙ 43:42|Ansehen|", hero());
        assertTrue(rows(), rows().startsWith("Staffel 4|"));
    }

    @Test public void onlyThePicturesNearbyAreInMemory() throws Exception {
        String[] many = new String[200];
        for (int i = 0; i < many.length; i++) many[i] = "S" + i;
        shows("show", many);
        shows("serials", "Pauk");
        shows("kino", "Film");
        open(ShowsActivity.class, new Intent());
        Collection<?> loaded = ReflectionHelpers.getField(controller.get(), "loaded");
        assertEquals("the first rows", 15, loaded.size());
        for (int i = 0; i < 30; i++) go(View.FOCUS_DOWN);
        assertEquals("S150", now());
        assertTrue("" + loaded.size(), loaded.size() <= 70);
        assertTrue(loaded.contains(focus()));
        controller.pause().stop();
        assertTrue("the video needs the memory", loaded.isEmpty());
    }

    @Test public void theParserStandsStrangePages() {
        assertTrue(Shows.parse("", "x").isEmpty());
        assertTrue(Shows.parse("<html>nothing</html>", "x").isEmpty());
        List<Shows.Season> seasons = Shows.parse("/player/843/1" + tab(3) + tab(3) + content(3, 20, 1) + content(3, 9, 8), "x");
        assertEquals("the site has two seasons with the same number", 2, seasons.size());
        assertEquals("3 сезон", seasons.get(1).name);
        assertFalse(seasons.get(0).complete);
        assertTrue(seasons.get(1).complete);
        assertEquals("843/3020", seasons.get(0).episodes.get(0).id);
        assertEquals("https://pictures.test/20.jpeg", seasons.get(0).episodes.get(0).image);
    }

    @Test public void onlyInTheBeta() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        assertFalse(HomeActivity.direct);
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(300);
        focus().performClick();
        Intent intent = started();
        assertEquals(WatchActivity.class.getName(), intent.getComponent().getClassName());
        assertNull(intent.getStringExtra(WatchActivity.EXTRA_URL));
        HomeActivity.direct = true;
        try {
            focus().performClick();
            assertEquals(ShowsActivity.class.getName(), started().getComponent().getClassName());
        } finally {
            HomeActivity.direct = false;
        }
        assertEquals("tv.family.che", context.getPackageName());
    }
}
