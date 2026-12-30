package tv.family.che;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** All shows, series and films, in the site's order. OK opens the episodes. */
public final class ShowsActivity extends BrowseActivity {
    private static final int COLUMNS = 5;
    private static final int[] HEADINGS = { R.string.kind_show, R.string.kind_serials, R.string.kind_kino };

    private final Handler main = new Handler(Looper.getMainLooper());
    private Availability availability;
    private File pictures;
    private List<Shows.Show> shows;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        availability = new Availability(this);
        pictures = Pictures.folder(this, "shows");
        load();
    }

    @Override String note() { return ""; }

    @Override boolean hasManyPictures() { return true; }

    @Override int pictureWidth() { return 157; }

    @Override protected void onResume() {
        super.onResume();
        if (shows != null) showAll(); // a show may turn out to be blocked
    }

    private void load() {
        clear();
        hero.message(getString(R.string.list_loading));
        new Thread(() -> {
            List<Shows.Show> loaded = null;
            try {
                loaded = Shows.load(System.currentTimeMillis());
            } catch (IOException ignored) {
                // Without a connection the screen says so.
            }
            List<Shows.Show> result = loaded;
            main.post(() -> {
                if (isDestroyed()) return;
                shows = result;
                if (shows != null) {
                    selected = "";
                    showAll();
                } else {
                    showButtons();
                    hero.message(getString(R.string.list_failed));
                }
            });
        }).start();
    }

    /** Not while loading: whoever presses OK twice does not want to go to the site. */
    private void showButtons() {
        clear();
        View again = shows == null ? button(buttons, getString(R.string.try_again), 0, this::load) : null;
        button(corner, getString(R.string.website), 0, () -> startActivity(new Intent(this, WatchActivity.class)));
        if (again != null) show(again);
    }

    private void showAll() {
        String last = selected;
        showButtons();
        View focus = last == null ? lastButton() : null, first = null;
        for (int kind = 0; kind < Shows.KINDS.length; kind++) {
            String heading = getString(HEADINGS[kind]);
            Shelf line = null;
            int column = 0;
            for (Shows.Show show : shows) {
                if (!show.kind.equals(Shows.KINDS[kind])) continue;
                if (column % COLUMNS == 0) {
                    line = new Shelf(column == 0 ? heading : null, true);
                }
                column++;
                Card card = card(show);
                line.add(card);
                if (first == null) first = card;
                if (show.page.equals(last)) focus = card;
            }
        }
        show(focus != null ? focus : first);
    }

    private Card card(Shows.Show show) {
        File picture = Pictures.in(pictures, show.image);
        boolean blocked = availability.of(show.page) == Availability.State.BLOCKED;
        Card card = new Card(show.title, show.title, show.image, picture, () -> {
            selected = show.page;
            hero.select(show.page, show.title, "", blocked ? getString(R.string.blocked_here) : "",
                    blocked ? R.drawable.ic_lock : 0, -1, show.image, picture);
        });
        if (blocked) {
            card.darken();
            card.badge(R.string.blocked, R.drawable.ic_lock, 0xE62B2E35, Gravity.BOTTOM | Gravity.START);
        }
        card.setOnClickListener(v -> ShowActivity.open(this, show.page, show.title, show.image));
        return card;
    }
}
