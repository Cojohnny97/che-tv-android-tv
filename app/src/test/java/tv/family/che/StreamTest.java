package tv.family.che;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.List;

/** Which video follows, and from where, when the channel's programme is played. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StreamTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private Site site;
    private Stream stream;
    private Stream.Program program;
    private String nothing;

    private void open(Site site) {
        this.site = site;
        stream = new Stream(context, new Stream.Listener() {
            @Override public void onTrying(Schedule.Item item) { }
            @Override public void onProgram(Stream.Program found) { program = found; }
            @Override public void onNothing(String reason) { nothing = reason; }
        });
    }

    @After public void close() throws Exception {
        if (stream != null) stream.close();
        if (site != null) site.close();
    }

    /** Waits for the answer: "843/67 at 600", the video's number and the second where it begins. */
    private String answer(int seconds) throws Exception {
        for (int i = 0; i < 500 && program == null && nothing == null; i++) {
            Thread.sleep(10);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        if (nothing != null) return "nothing";
        assertNotNull("no answer", program);
        // The clock goes on during the test, so only in steps of ten seconds.
        String text = program.video + " at " + Math.round(program.startAt(seconds * 1000L) / 10_000f) * 10;
        program = null;
        return text;
    }

    private static final String LONG = "/show/uletnoe_video", ROAD = "/show/dorojnyie_voynyi";

    /** 30 minutes of the first one, 15 of them have passed; then the second one. */
    private Site twoProgrammes() throws Exception {
        return new Site(15).item("Улетное видео", 0, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 30, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200);
    }

    @Test public void joinsAtTheSamePlaceAsOnTv() throws Exception {
        open(twoProgrammes());
        stream.join(null);
        assertEquals("half of it has passed", "843/67 at 600", answer(1200));
        stream.next();
        assertEquals("from its beginning", "843/1007 at 0", answer(1200));
        stream.previous();
        assertEquals("843/67 at 0", answer(1200));
    }

    @Test public void comingBackLeadsToWhatIsOnNow() throws Exception {
        open(twoProgrammes());
        stream.join(null);
        answer(1200);
        stream.next(); // ahead of the schedule, because the advertising is missing
        answer(1200);
        stream.watched(300_000, 1_200_000);
        stream.join(null);
        assertEquals("843/67 at 600", answer(1200));
    }

    @Test public void aBlockContinuesWithTheFollowingEpisodes() throws Exception {
        // The schedule only names episode 67, although there is room for four of them.
        open(new Site(75).item("Улетное видео", 0, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 120, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(LONG + "/2_sezon/69_vyipusk", 1200)
                .episode(LONG + "/2_sezon/70_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join(null);
        assertEquals("the third one", "843/69 at 600", answer(1200));
        stream.next();
        assertEquals("843/70 at 0", answer(1200));
        stream.next();
        assertEquals("843/1007 at 0", answer(1200));
    }

    @Test public void afterTheSeasonsLastEpisodeOthersOfTheShowFillTheBlock() throws Exception {
        open(new Site(45).item("Улетное видео", 0, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 60, 30, ROAD, "")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(LONG + "/1_sezon/9_vyipusk", 1200)
                .show(LONG, LONG + "/1_sezon/9_vyipusk"));
        stream.join(null);
        assertEquals("843/9 at 600", answer(1200));
    }

    @Test public void anotherEpisodeIfTheSiteDoesNotHaveThisOne() throws Exception {
        open(new Site(5).item("Улетное видео", 0, 30, LONG, "").item("Дорожные войны", 30, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .show(LONG, LONG + "/2_sezon/70_vyipusk", LONG + "/2_sezon/69_vyipusk")
                .episode(LONG + "/2_sezon/70_vyipusk", 1200).episode(LONG + "/2_sezon/69_vyipusk", 1200)
                .show(ROAD, ROAD + "/11-sezon/5-vypusk").episode(ROAD + "/11-sezon/5-vypusk", 1200));
        stream.join(null);
        String first = answer(1200);
        assertTrue(first, first.matches("843/(69|70) at 200"));
        stream.join(null);
        assertEquals("not a different one every time", first, answer(1200));
        stream.next();
        assertEquals("the link in the schedule is dead", "843/5 at 0", answer(1200));
    }

    @Test public void whatIsBlockedOrMissingIsLeftOut() throws Exception {
        open(new Site(5).item("Солдаты", 0, 30, "/serials/soldatyi", "/serials/soldatyi/3_sezon/37_seriya")
                .item("Фильм", 30, 30, "", "").item("Дальнобойщики", 60, 30, "/show/dalnoboyschiki", "")
                .item("Дорожные войны", 90, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode("/serials/soldatyi/3_sezon/37_seriya", 2800).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join(null);
        for (int i = 0; i < 300 && program == null; i++) {
            Thread.sleep(10);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals("says what should be on", "Солдаты", program.missed.show);
        assertEquals("843/1007 at 0", answer(1200));
        assertFalse("not even asked for", site.asked.contains("/serials/soldatyi/3_sezon/37_seriya"));
    }

    @Test public void comingBackDuringABlockedProgrammeContinuesWhereItWasLeft() throws Exception {
        open(new Site(5).item("Солдаты", 0, 60, "/serials/soldatyi", "/serials/soldatyi/3_sezon/37_seriya")
                .item("Улетное видео", 60, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 90, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join(null);
        assertEquals("843/67 at 0", answer(1200));
        stream.next();
        assertEquals("843/1007 at 0", answer(1200));
        stream.watched(400_000, 1_200_000);
        assertEquals(1 / 3f, Stream.watchedPart(context, "Дорожные войны90"), 0.01);
        stream.join(null);
        assertEquals("not again from the beginning", "843/1007 at 400", answer(1200));
    }

    @Test public void somethingPickedForLaterDoesNotMoveTheStream() throws Exception {
        open(new Site(5).item("Солдаты", 0, 60, "/serials/soldatyi", "/serials/soldatyi/3_sezon/37_seriya")
                .item("Улетное видео", 60, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 90, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join("Дорожные войны90");
        assertEquals("843/1007 at 0", answer(1200));
        stream.watched(400_000, 1_200_000);
        stream.join(null);
        assertEquals("what comes next on TV", "843/67 at 0", answer(1200));
        stream.join("Дорожные войны90");
        assertEquals("picked again: continues", "843/1007 at 400", answer(1200));
    }

    @Test public void blockedSeasonIsRemembered() throws Exception {
        open(new Site(15).item("Улетное видео", 0, 30, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Улетное видео", 30, 30, LONG, LONG + "/2_sezon/68_vyipusk")
                .item("Улетное видео", 60, 30, LONG, LONG + "/3_sezon/5_vyipusk")
                .item("Дорожные войны", 90, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(LONG + "/2_sezon/68_vyipusk", 1200)
                .episode(LONG + "/3_sezon/5_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join(null);
        assertEquals("843/67 at 600", answer(1200));
        stream.watched(700_000, 1_200_000);
        stream.join("Улетное видео60");
        answer(1200);
        stream.watched(20_000, 1_200_000); // the third season plays
        stream.join(null);
        answer(1200);
        stream.blocked();
        assertEquals("the same season is left out", "843/5 at 0", answer(1200));
        List<Schedule.Item> items = Schedule.load(System.currentTimeMillis()).items;
        Availability known = new Availability(context);
        assertEquals(Availability.State.BLOCKED, known.of(items.get(1)));
        assertEquals(Availability.State.PLAYS, known.of(items.get(2)));
        assertEquals(Availability.State.UNKNOWN, known.of(items.get(3)));
    }

    @Test public void blockedProgrammesAreTriedAgainAfterSomeTime() throws Exception {
        open(new Site(15).item("Солдаты", 0, 30, "/serials/soldatyi", "/serials/soldatyi/3_sezon/37_seriya")
                .item("Дорожные войны", 30, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode("/serials/soldatyi/3_sezon/37_seriya", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        long now = System.currentTimeMillis(), day = 24 * 60 * Site.MINUTE;
        android.content.SharedPreferences known = context.getSharedPreferences("availability", 0);
        for (String season : new String[] { "3", "17" }) known.edit().putString("/serials/soldatyi/" + season + "-sezon", "BLOCKED " + (now - 13 * day)).commit();
        Schedule.Item item = Schedule.load(now).items.get(0);
        stream.join(null);
        assertEquals("843/1007 at 0", answer(1200));
        for (String season : new String[] { "3", "17" }) known.edit().putString("/serials/soldatyi/" + season + "-sezon", "BLOCKED " + (System.currentTimeMillis() - 15 * day)).commit();
        assertEquals("still marked in the schedule", Availability.State.BLOCKED, new Availability(context).of(item));
        stream.join(null);
        assertEquals("843/37 at 600", answer(1200));
        stream.blocked();
        assertEquals("843/1007 at 0", answer(1200));
        stream.join(null);
        assertEquals("only once", "843/1007 at 0", answer(1200));
    }

    @Test public void nothingWithoutAConnection() throws Exception {
        open(twoProgrammes());
        site.close();
        stream.join(null);
        assertEquals("nothing", answer(0));
    }

    @Test public void shortlyBeforeTheEndTheNextOneIsBetter() throws Exception {
        open(new Site(59).item("Улетное видео", 0, 60, LONG, LONG + "/2_sezon/67_vyipusk")
                .item("Дорожные войны", 60, 30, ROAD, ROAD + "/10-sezon/1007-vypusk")
                .episode(LONG + "/2_sezon/67_vyipusk", 1200).episode(ROAD + "/10-sezon/1007-vypusk", 1200));
        stream.join(null);
        assertEquals("843/1007 at 0", answer(1200));
    }

    @Test public void episodesAreNumbered() {
        assertEquals("https://chetv.ru/show/x/2_sezon/68_vyipusk", Stream.following("https://chetv.ru/show/x/2_sezon/67_vyipusk", 1));
        assertEquals("https://chetv.ru/serials/y/17-sezon/559-seriya", Stream.following("https://chetv.ru/serials/y/17-sezon/557-seriya", 2));
        assertNull(Stream.following("https://chetv.ru/show/x/2_sezon/new", 1));
        assertEquals("67 выпуск", Stream.name("https://chetv.ru/show/x/2_sezon/67_vyipusk"));
        assertEquals("557 серия", Stream.name("https://chetv.ru/serials/y/17-sezon/557-seriya"));
        assertEquals("", Stream.name("https://chetv.ru/show/100500/4_sezon/100500-dver-pravosudiya"));
    }

    @Test public void slotsLastUntilTheNextOne() throws Exception {
        open(new Site(0));
        String item = "{\"id\":%d,\"title\":\"x\",\"url\":null,\"episode_url\":\"\",\"time_start\":%d,\"time_end\":%d}";
        List<Schedule.Item> day = Schedule.parse("{\"ITEMS\":[" + String.format(item, 1, 1000, 2000) + ","
                + String.format(item, 2, 5000, 6000) + "," + String.format(item, 3, 5000, 6500) + "]}");
        Schedule schedule = new Schedule(java.util.Arrays.asList(day, Schedule.parse("{\"ITEMS\":[" + String.format(item, 4, 9000, 9500) + "]}")));
        assertEquals("two at the same time are one", 3, schedule.items.size());
        assertEquals(2, schedule.days.size());
        assertEquals(5_000_000, schedule.items.get(0).end);
        assertEquals(1_000_000, schedule.items.get(0).episodeMs);
        assertEquals("until the next day begins", 9_000_000, schedule.items.get(1).end);
        assertEquals("", schedule.items.get(0).page);
        assertEquals("1", schedule.at(4_999_000).id);
        assertEquals("4", schedule.at(9_000_000).id);
        assertNull(schedule.at(9_600_000));
    }
}
