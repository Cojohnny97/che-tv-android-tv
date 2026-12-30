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
public final class ShowActivity extends SiteListActivity<List<Shows.Season>> {
    private static final String EXTRA_PAGE = "page", EXTRA_TITLE = "title", EXTRA_IMAGE = "image";
    /** So many of each season at first; the others follow when it is selected. */
    private static final int FIRST = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private History history;
    private Availability availability;
    private File pictures;
    private String page, title;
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
        list = Shows.known(page, history.latest(page));
    }

    /** From a video: the show may be another one, because the site goes on by itself. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (page.equals(intent.getStringExtra(EXTRA_PAGE))) return;
        setIntent(intent);
        recreate();
    }

    @Override Shows.Kept<List<Shows.Season>> load(boolean fresh) throws IOException {
        return Shows.load(page, history.latest(page), fresh);
    }

    /** Nor if the selected one were gone: whoever is far back in a season is not moved to its beginning. */
    @Override boolean isNew(List<Shows.Season> other) {
        return !Shows.isSameShow(list.value, other) && (selected == null || Shows.has(other, selected));
    }

    @Override void showLoading() {
        String image = getIntent().getStringExtra(EXTRA_IMAGE);
        hero.select(page, title, "", "", 0, -1, image, Pictures.in(pictures, image));
        showPlaces(null, 0, false, true);
    }

    @Override Intent website() {
        return new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_URL, page).putExtra(WatchActivity.EXTRA_BROWSE, true);
    }

    @Override void showList() {
        History.Entry newest = history.latest(page);
        boolean watchedMore = newest != null && !newest.id.equals(latest);
        if (watchedMore) latest = newest.id;
        String last = watchedMore ? latest : selected;
        watched.clear();
        for (History.Entry entry : history.list()) watched.put(entry.id, entry);

        showButtons();
        View[] focus = { last == null ? lastButton() : null, null };
        List<Runnable> rows = new ArrayList<>();
        int selectedRow = 0;
        for (Shows.Season season : list.value) {
            if (season.has(last)) selectedRow = rows.size();
            rows.add(() -> {
                List<Shows.Episode> episodes = season.episodes;
                int count = Math.min(episodes.size(), FIRST);
                for (int i = 0; i < episodes.size(); i++) if (episodes.get(i).id.equals(last)) count = Math.min(episodes.size(), i + FIRST);
                Shelf shelf = new Shelf(season.name.isEmpty() ? title : Language.episode(this, season.name));
                boolean blocked = availability.of(episodes.get(0).address) == Availability.State.BLOCKED;
                for (Shows.Episode episode : episodes.subList(0, count)) {
                    Card card = card(episode, blocked);
                    shelf.add(card);
                    if (focus[1] == null) focus[1] = card;
                    if (episode.id.equals(last)) focus[0] = card;
                }
                int shown = count;
                if (!season.complete || shown < episodes.size()) shelf.onReached(() -> showRest(season, shelf, shown, blocked));
            });
        }
        build(rows, selectedRow);
        show(focus[0] != null ? focus[0] : focus[1]);
    }

    /** The season's other episodes, which the site's page only has after "show more". */
    private void showRest(Shows.Season season, Shelf shelf, int shown, boolean blocked) {
        List<Shows.Season> mine = list.value;
        new Thread(() -> {
            try {
                season.load();
            } catch (IOException e) {
                main.post(() -> shelf.onReached(() -> showRest(season, shelf, shown, blocked))); // with the next key
                return;
            }
            main.post(() -> {
                if (isDestroyed() || mine != list.value || !shelf.isThere()) return;
                shelf.addLater(season.episodes.subList(shown, season.episodes.size()), episode -> card(episode, blocked));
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
