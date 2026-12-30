package tv.family.che;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Start screen: open the shows or the schedule, or continue a recently watched video. Each show has a
 * row; the selected video is shown large above them.
 */
public final class HomeActivity extends BrowseActivity {
    private static final long CHECK_EVERY_MS = 6 * 3_600_000;
    /** Longer than Android's long press, so that a slow press of Back still goes only one page back. */
    private static final long HOLD_BACK_MS = 700;

    private History history;
    private Updater.Version update;
    private long updateChecked;
    /** The language was just changed: its button stays selected. */
    private boolean resumed, languageChanged;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        languageChanged = state != null && state.getBoolean("language");
        history = new History(this);
        history.cleanUp();
    }

    /**
     * Holding Back leads here at once: from every list and page and out of a video, past everything that was
     * opened in between. Says whether the key has been dealt with.
     */
    static boolean isCalled(Activity from, KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return false;
        if (from.isFinishing()) return true; // still held, or released only now
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() == 0
                || e.getEventTime() - e.getDownTime() < HOLD_BACK_MS) return false;
        from.getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("backHeld", true).apply();
        from.startActivity(new Intent(from, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        from.finish();
        return true;
    }

    /**
     * The app's own lists of the shows and episodes, and videos start without the site being seen. Whoever has
     * chosen the old version in the settings gets the site's pages instead, as up to version 2.5.
     */
    static boolean isDirect(Context context) {
        return !context.getSharedPreferences("settings", MODE_PRIVATE).getBoolean("oldVersion", false);
    }

    /** For questions on the phone: which version is on this TV? */
    @Override String note() { return getString(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE); }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        showEntries();
        long now = SystemClock.elapsedRealtime();
        if (updateChecked != 0 && now - updateChecked < CHECK_EVERY_MS) return;
        updateChecked = now;
        Updater.check(this::onUpdateFound);
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("language", languageChanged);
    }

    private void onUpdateFound(Updater.Version version) {
        if (isDestroyed()) return;
        update = version;
        if (!resumed) return; // the button is there when the person comes back
        showEntries();
        // Asked once; after that there is only the button.
        SharedPreferences settings = getSharedPreferences("settings", MODE_PRIVATE);
        if (version.name.equals(settings.getString("offered", ""))) return;
        settings.edit().putString("offered", version.name).apply();
        offerUpdate();
    }

    private void offerUpdate() {
        String text = getString(R.string.update_question);
        String notes = Language.notes(this, update.notes);
        if (!notes.isEmpty()) text = notes + "\n\n" + text;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_title, update.name))
                .setMessage(text)
                .setPositiveButton(R.string.update_yes, (dialog, which) -> installUpdate())
                .setNegativeButton(R.string.update_later, null)
                .show();
    }

    private void installUpdate() {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_title, update.name))
                .setMessage(getString(R.string.update_loading, 0))
                .setCancelable(false)
                .show();
        Updater.install(this, update, percent -> {
            if (progress.isShowing()) progress.setMessage(percent < 100
                    ? getString(R.string.update_loading, percent) : getString(R.string.update_installing));
        }, reason -> {
            if (isDestroyed()) return;
            progress.dismiss();
            if (reason != null) new AlertDialog.Builder(this).setTitle(R.string.update_failed).setMessage(reason)
                    .setPositiveButton(android.R.string.ok, null).show();
        });
    }

    private void showEntries() {
        String last = selected; // removing the selected video selects a button for a moment
        clear();
        button(buttons, getString(R.string.open_shows), R.drawable.ic_shows, () -> {
            if (isDirect(this)) startActivity(new Intent(this, ShowsActivity.class)); else watch(null);
        });
        button(buttons, getString(R.string.open_schedule), R.drawable.ic_schedule,
                () -> startActivity(new Intent(this, GuideActivity.class)));
        if (update != null) button(buttons, getString(R.string.update_button, update.name), 0, this::offerUpdate);
        View options = button(corner, "", R.drawable.ic_settings, this::showSettings);
        options.setContentDescription(getString(R.string.settings));
        ((LinearLayout.LayoutParams) options.getLayoutParams()).rightMargin = px(12);
        View language = button(corner, getString(R.string.other_language), R.drawable.ic_language, this::changeLanguage);

        // The show watched last comes first, and so does the episode within the show.
        Map<String, List<History.Entry>> shows = new LinkedHashMap<>();
        for (History.Entry entry : history.list()) {
            shows.computeIfAbsent(entry.show, name -> new ArrayList<>()).add(entry);
        }
        if (shows.isEmpty()) hero.message(getString(R.string.recent_empty));

        View[] focus = { null, null };
        List<Runnable> rows = new ArrayList<>();
        int selectedRow = 0;
        for (Map.Entry<String, List<History.Entry>> show : shows.entrySet()) {
            for (History.Entry entry : show.getValue()) if (entry.id.equals(last)) selectedRow = rows.size();
            rows.add(() -> {
                Shelf shelf = new Shelf(show.getKey());
                for (History.Entry entry : show.getValue()) {
                    View card = card(entry, shelf);
                    if (focus[1] == null) focus[1] = card;
                    if (entry.id.equals(last)) focus[0] = card;
                }
            });
        }
        build(rows, selectedRow);
        View first = focus[1];
        if (languageChanged) focus[0] = language;
        languageChanged = false;
        // Without a last selection it is the video watched last: one press continues it.
        if (focus[0] == null) focus[0] = last == null || first == null ? lastButton() : first;
        show(focus[0]);
        if (selected == null && first != null) {
            History.Entry latest = history.list().get(0);
            hero.select(latest, history.thumbnail(latest.id));
        }
    }

    private View card(History.Entry entry, Shelf shelf) {
        Card card = new Card(entry.show, entry.title, entry.image, history.thumbnail(entry.id), () -> {
            selected = entry.id;
            hero.select(entry, history.thumbnail(entry.id));
        });
        card.progress(Hero.part(entry));
        card.setOnClickListener(v -> {
            if (isDirect(this)) WatchActivity.watch(this, entry, history.thumbnail(entry.id)); else watch(entry.address());
        });
        card.setOnLongClickListener(v -> {
            AlertDialog.Builder question = new AlertDialog.Builder(this)
                    .setTitle(entry.show + "\n" + Language.episode(this, entry.title))
                    .setMessage(R.string.remove_question)
                    .setPositiveButton(R.string.remove, (dialog, which) -> {
                        history.remove(entry.id);
                        showEntries();
                    })
                    .setNegativeButton(R.string.cancel, null);
            if (isDirect(this)) question.setNeutralButton(R.string.all_episodes, (dialog, which) ->
                    ShowActivity.open(this, Shows.pageOf(entry.page), entry.show, entry.image));
            question.show();
            return true;
        });
        shelf.add(card);
        return card;
    }

    /** Whoever does not get along with the new version can go back to the site's pages. */
    private void showSettings() {
        String[] versions = { getString(R.string.new_version), getString(R.string.old_version) };
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings)
                .setSingleChoiceItems(versions, isDirect(this) ? 0 : 1, (dialog, which) -> {
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("oldVersion", which == 1).apply();
                    dialog.dismiss();
                    showEntries();
                })
                .show();
    }

    private void changeLanguage() {
        Language.change(this);
        languageChanged = true;
        recreate();
    }

    private void watch(String url) {
        startActivity(new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_URL, url));
    }
}
