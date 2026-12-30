package tv.family.che;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * What the channel Че broadcasts today and tomorrow, at the TV's own time. What is on now is selected.
 * OK plays the programme from there (see Stream), holding OK opens the show's page.
 */
public final class GuideActivity extends BrowseActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::load;
    /** So many programmes fit on the screen; those further to the right are built afterwards. */
    private static final int SEEN = 6;
    private Availability availability;
    private File pictures;
    private Schedule schedule;
    /** The item that was on when the rows were built. */
    private String on = "";
    private boolean resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        availability = new Availability(this);
        pictures = Pictures.folder(this, "schedule");
    }

    @Override String note() { return getString(R.string.schedule_keys); }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        selected = ""; // whoever comes back wants to see what is on now
        if (schedule == null) {
            showButtons(false);
            showPlaces(null, 0, true, true);
        } else {
            showItems();
        }
        load();
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(refresh);
        super.onPause();
    }

    /** Now and at the beginning of every programme. */
    private void load() {
        new Thread(() -> {
            Schedule loaded = null;
            try {
                loaded = Schedule.load(System.currentTimeMillis());
            } catch (IOException ignored) {
                // Without a connection the screen says so.
            }
            Schedule result = loaded;
            main.post(() -> { if (resumed) onLoaded(result); });
        }).start();
    }

    private void onLoaded(Schedule loaded) {
        long now = System.currentTimeMillis();
        if (loaded == null) {
            schedule = null;
            showButtons(true);
            hero.message(getString(R.string.schedule_failed));
            return;
        }
        Schedule.Item current = loaded.at(now);
        if (loaded != schedule || current != null && !current.id.equals(on)) {
            if (schedule == null) selected = ""; // so far there was only the button
            schedule = loaded;
            showItems();
        }
        main.removeCallbacks(refresh);
        if (current != null) main.postDelayed(refresh, Math.max(1000, (current.isOn(now) ? current.end : current.start) - now));
    }

    private View showButtons(boolean failed) {
        clear();
        View play = button(buttons, getString(R.string.watch_now), R.drawable.ic_play_white, () -> play(null));
        View focus = failed ? button(buttons, getString(R.string.try_again), 0, () -> {
            showPlaces(null, 0, true, true);
            load();
        }) : play;
        if (schedule == null) show(focus);
        return play;
    }

    private void showItems() {
        String last = selected;
        long now = System.currentTimeMillis();
        View play = showButtons(false), focus = last == null ? play : null, live = null;
        Schedule.Item current = schedule.at(now);
        on = current == null ? "" : current.id;
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        SimpleDateFormat dates = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale);
        int day = 0;
        for (List<Schedule.Item> items : schedule.days) {
            String date = dates.format(new Date(items.get(0).start));
            Shelf shelf = new Shelf(getString(day++ == 0 ? R.string.today : R.string.tomorrow, date));
            int count = Math.min(items.size(), SEEN);
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i) == current || items.get(i).id.equals(last)) count = Math.max(count, Math.min(items.size(), i + SEEN));
            }
            for (Schedule.Item item : items.subList(0, count)) {
                Card card = card(item, now);
                shelf.add(card);
                if (item == current) {
                    live = card;
                    shelf.beginAt(card);
                }
                if (item.id.equals(last)) focus = card;
            }
            shelf.addLater(items.subList(count, items.size()), item -> card(item, now));
        }
        show(focus != null ? focus : live != null ? live : play);
    }

    private Card card(Schedule.Item item, long now) {
        Availability.State state = availability.of(item);
        boolean on = item.isOn(now);
        String time = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(item.start));
        String until = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(item.end));
        String title = time + " – " + until + (item.episode.isEmpty() ? "" : " ∙ " + item.episode);
        File picture = Pictures.in(pictures, item.image);
        float watched = Stream.watchedPart(this, item.id);
        boolean playable = state != Availability.State.BLOCKED && state != Availability.State.MISSING;
        float part = !playable ? -1 : on ? (float) (now - item.start) / (item.end - item.start) : watched > 0 ? watched : -1;
        int icon = playable ? R.drawable.ic_play : state == Availability.State.BLOCKED ? R.drawable.ic_lock : 0;
        String line = getString(line(item, state, on, watched > 0));

        Card card = new Card(item.show, time + "  " + item.show, item.image, picture, () -> {
            selected = item.id;
            hero.select(item.id, item.show, title, line, icon, part, item.image, picture);
        });
        if (!playable) card.darken();
        if (part >= 0) card.progress(part);
        if (on) card.badge(R.string.on_air, 0, Hero.ACCENT, Gravity.TOP | Gravity.START);
        if (state == Availability.State.BLOCKED) {
            card.badge(R.string.blocked, R.drawable.ic_lock, 0xE62B2E35, Gravity.BOTTOM | Gravity.START);
        } else if (state == Availability.State.MISSING) {
            card.badge(R.string.missing, 0, 0xE62B2E35, Gravity.BOTTOM | Gravity.START);
        }
        card.setOnClickListener(v -> { if (playable) play(item); else openShow(item); });
        card.setOnLongClickListener(v -> {
            openShow(item);
            return true;
        });
        return card;
    }

    private static int line(Schedule.Item item, Availability.State state, boolean on, boolean watched) {
        if (state == Availability.State.BLOCKED) return on ? R.string.on_air_blocked : R.string.blocked_here;
        if (state == Availability.State.MISSING) return on ? R.string.on_air_missing : R.string.missing_here;
        boolean other = item.address.isEmpty();
        if (on) return other ? R.string.on_air_other : R.string.on_air_now;
        return watched ? R.string.watch_further : other ? R.string.watch_other : R.string.watch;
    }

    /** What is on now, or a certain item. */
    private void play(Schedule.Item item) {
        startActivity(new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_STREAM, item == null ? "" : item.id));
    }

    private void openShow(Schedule.Item item) {
        if (item.page.isEmpty() || availability.of(item) == Availability.State.MISSING) return;
        if (HomeActivity.isDirect(this)) {
            ShowActivity.open(this, item.page, item.show, item.image);
            return;
        }
        startActivity(new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_URL, item.page)
                .putExtra(WatchActivity.EXTRA_BROWSE, true));
    }
}
