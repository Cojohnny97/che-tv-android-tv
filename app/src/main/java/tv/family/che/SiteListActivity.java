package tv.family.che;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.io.IOException;

/**
 * A list from the site. What is known of it is there at once. If that is older than half an hour, the site is
 * asked in the meantime, and the list only changes if there is something new.
 */
abstract class SiteListActivity<T> extends BrowseActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Null until there is something to show. */
    Shows.Kept<T> list;
    private boolean loading, resumed;

    /** Not on the main thread. */
    abstract Shows.Kept<T> load(boolean fresh) throws IOException;

    abstract boolean isNew(T other);

    abstract void showLoading();

    abstract void showList();

    /** The same on the site. */
    abstract Intent website();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Shows.keepIn(Pictures.folder(this, "lists"));
    }

    @Override String note() { return ""; }

    @Override boolean hasManyPictures() { return true; }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (list != null) showList(); // what was watched or turned out to be blocked in the meantime
        if (list == null || !list.isFresh()) load();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    private void load() {
        if (loading) return;
        loading = true;
        boolean fresh = list != null;
        if (!fresh) {
            clear();
            showLoading();
        }
        new Thread(() -> {
            Shows.Kept<T> loaded = null;
            try {
                loaded = load(fresh);
            } catch (IOException ignored) {
                // Without a connection the screen says so, unless it already shows something.
            }
            Shows.Kept<T> result = loaded;
            main.post(() -> {
                loading = false;
                if (!isDestroyed()) use(result);
            });
        }).start();
    }

    private void use(Shows.Kept<T> result) {
        boolean first = list == null;
        if (result == null) {
            if (!first) return;
            showButtons();
            hero.message(getString(R.string.list_failed));
            return;
        }
        if (first) selected = "";
        if (first || isNew(result.value)) {
            list = result;
            if (resumed) showList();
        }
        if (first && !result.isFresh()) load();
    }

    /** Not while loading: whoever presses OK twice does not want to go to the site. */
    void showButtons() {
        clear();
        View again = list == null ? button(buttons, getString(R.string.try_again), 0, this::load) : null;
        button(corner, getString(R.string.website), 0, () -> startActivity(website()));
        if (again != null) show(again);
    }
}
