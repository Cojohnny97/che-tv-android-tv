package tv.family.che;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A show's episodes: a row for each season, in the site's order. OK starts the video at once. The one
 * watched last is selected, otherwise the first one.
 */
public final class ShowActivity extends BrowseActivity {
    private static final String EXTRA_PAGE = "page", EXTRA_TITLE = "title", EXTRA_IMAGE = "image";
    /** So many of each season at first; the others follow when it is selected. */
    private static final int FIRST = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private History history;
    private Availability availability;
    private File pictures;
    private String page, title;
    private List<Shows.Season> seasons;
    private final Map<String, History.Entry> watched = new HashMap<>();
    /** What had been watched last when the rows were built. */
    private String latest = "";

    static void open(Activity from, String page, String title, String image) {
        from.startActivity(new Intent(from, ShowActivity.class).putExtra(EXTRA_PAGE, page).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_IMAGE, image).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        history = new History(this);
        availability = new Availability(this);
        pictures = Pictures.folder(this, "shows");
        page = getIntent().getStringExtra(EXTRA_PAGE);
        title = getIntent().getStringExtra(EXTRA_TITLE);
        load();
    }

    /** From a video: the show may be another one, because the site goes on by itself. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (page.equals(intent.getStringExtra(EXTRA_PAGE))) return;
        setIntent(intent);
        recreate();
    }

    @Override String note() { return ""; }

    @Override boolean hasManyPictures() { return true; }

    @Override protected void onResume() {
        super.onResume();
        if (seasons != null) showEpisodes(); // how far they have been watched
    }

    private void load() {
        clear();
        String image = getIntent().getStringExtra(EXTRA_IMAGE);
        hero.select(page, title, "", getString(R.string.list_loading), 0, -1, image, Pictures.in(pictures, image));
        History.Entry watched = watchedLast();
        new Thread(() -> {
            List<Shows.Season> loaded = null;
            try {
                loaded = Shows.seasons(page, watched);
            } catch (IOException ignored) {
                // Without a connection the screen says so.
            }
            List<Shows.Season> result = loaded;
            main.post(() -> {
                if (isDestroyed()) return;
                seasons = result;
                if (seasons != null) {
                    selected = "";
                    showEpisodes();
                } else {
                    showButtons();
                    hero.message(getString(R.string.list_failed));
                }
            });
        }).start();
    }

    private History.Entry watchedLast() {
        for (History.Entry entry : history.list()) if (Shows.pageOf(entry.page).equals(Shows.pageOf(page))) return entry;
        return null;
    }

    /** Not while loading: whoever presses OK twice does not want to go to the site. */
    private void showButtons() {
        clear();
        View again = seasons == null ? button(buttons, getString(R.string.try_again), 0, this::load) : null;
        button(corner, getString(R.string.website), 0, () -> startActivity(new Intent(this, WatchActivity.class)
                .putExtra(WatchActivity.EXTRA_URL, page).putExtra(WatchActivity.EXTRA_BROWSE, true)));
        if (again != null) show(again);
    }

    private void showEpisodes() {
        String last = selected;
        History.Entry newest = watchedLast();
        if (newest != null && !newest.id.equals(latest)) last = latest = newest.id;
        watched.clear();
        for (History.Entry entry : history.list()) watched.put(entry.id, entry);

        showButtons();
        View focus = last == null ? lastButton() : null, first = null;
        for (Shows.Season season : seasons) {
            List<Shows.Episode> episodes = season.episodes;
            int count = episodes.size();
            if (count > FIRST && !season.has(last)) count = FIRST;
            Shelf shelf = new Shelf(season.name.isEmpty() ? title : Language.episode(this, season.name));
            boolean blocked = availability.of(episodes.get(0).address) == Availability.State.BLOCKED;
            for (Shows.Episode episode : episodes.subList(0, count)) {
                Card card = card(episode, blocked);
                shelf.add(card);
                if (first == null) first = card;
                if (episode.id.equals(last)) focus = card;
            }
            int shown = count;
            if (!season.complete || shown < episodes.size()) shelf.onReached(() -> showRest(season, shelf, shown, blocked));
        }
        show(focus != null ? focus : first);
    }

    /** The season's other episodes, which the site's page only has after "show more". */
    private void showRest(Shows.Season season, Shelf shelf, int shown, boolean blocked) {
        List<Shows.Season> mine = seasons;
        new Thread(() -> {
            try {
                season.load();
            } catch (IOException e) {
                main.post(() -> shelf.onReached(() -> showRest(season, shelf, shown, blocked))); // with the next key
                return;
            }
            main.post(() -> {
                if (isDestroyed() || mine != seasons || !shelf.isThere()) return;
                List<Card> more = new ArrayList<>();
                for (Shows.Episode episode : season.episodes.subList(shown, season.episodes.size())) {
                    more.add(card(episode, blocked));
                }
                shelf.addLater(more);
            });
        }).start();
    }

    private Card card(Shows.Episode episode, boolean blocked) {
        History.Entry before = watched.get(episode.id);
        String name = episode.name.isEmpty() ? title : episode.name, full = episode.title.isEmpty() ? title : episode.title;
        String image = episode.image.isEmpty() ? getIntent().getStringExtra(EXTRA_IMAGE) : episode.image;
        File picture = Pictures.in(pictures, image);
        Card card = new Card(title, name, image, picture, () -> {
            selected = episode.id;
            if (before != null) hero.select(before, picture);
            else hero.select(episode.id, title, episode.length.isEmpty() ? full : full + " ∙ " + episode.length,
                    getString(blocked ? R.string.blocked_here : R.string.watch), blocked ? R.drawable.ic_lock : R.drawable.ic_play,
                    -1, image, picture);
        });
        if (blocked) {
            card.darken();
            card.badge(R.string.blocked, R.drawable.ic_lock, 0xE62B2E35, Gravity.BOTTOM | Gravity.START);
        }
        if (before != null) card.progress(Hero.part(before));
        card.setOnClickListener(v -> {
            History.Entry video = new History.Entry();
            video.id = episode.id;
            video.page = episode.address; // its own page: there the site knows which episode comes next
            video.show = title;
            video.title = full;
            video.image = image;
            WatchActivity.watch(this, video, picture);
        });
        return card;
    }
}
