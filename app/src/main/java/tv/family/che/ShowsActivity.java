package tv.family.che;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;

import java.io.File;
import java.io.IOException;
import java.util.List;

/** All shows, series and films, in the site's order. OK opens the episodes. */
public final class ShowsActivity extends SiteListActivity<List<Shows.Show>> {
    private static final int COLUMNS = 5;
    private static final int[] HEADINGS = { R.string.kind_show, R.string.kind_serials, R.string.kind_kino };

    private Availability availability;
    private File pictures;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        availability = new Availability(this);
        pictures = Pictures.folder(this, "shows");
        list = Shows.known();
    }

    @Override int pictureWidth() { return 157; }

    @Override Shows.Kept<List<Shows.Show>> load(boolean fresh) throws IOException { return Shows.load(fresh); }

    @Override boolean isNew(List<Shows.Show> other) { return !Shows.isSame(list.value, other); }

    @Override void showLoading() { showPlaces(getString(HEADINGS[0]), COLUMNS, true, false); }

    @Override Intent website() { return new Intent(this, WatchActivity.class); }

    @Override void showList() {
        String last = selected;
        showButtons();
        View focus = last == null ? lastButton() : null, first = null;
        for (int kind = 0; kind < Shows.KINDS.length; kind++) {
            String heading = getString(HEADINGS[kind]);
            Shelf line = null;
            int column = 0;
            for (Shows.Show show : list.value) {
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
