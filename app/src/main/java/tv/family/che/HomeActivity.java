package tv.family.che;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Start screen: open the shows, or continue a recently watched video. Each show has a row. */
public final class HomeActivity extends Activity {
    private static final int ACCENT = 0xFFE8532B;
    private static final long CHECK_EVERY_MS = 6 * 3_600_000;
    private static final int GREY = 0xFFB9BDC7;
    /** Four videos of a show fill the screen; more are reached with the right arrow. */
    private static final int CARD_WIDTH = 204, CARD_GAP = 16;

    private float dp;
    private History history;
    private LinearLayout page;
    /** The video that was selected last, to come back to it. */
    private String selected;
    private Updater.Version update;
    private long updateChecked;
    private boolean resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
        history = new History(this);
        history.cleanUp();
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, px(28), 0, px(28));
        page.setClipChildren(false);
        page.setClipToPadding(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF16181D);
        scroll.setClipChildren(false);
        scroll.setFocusable(false);
        scroll.addView(page);
        setContentView(scroll);
    }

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
        if (!update.notes.isEmpty()) text = update.notes + "\n\n" + text;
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

    private int px(float value) { return Math.round(value * dp); }

    private void showEntries() {
        page.removeAllViews();
        TextView open = text(getString(R.string.open_shows), 22, Color.WHITE);
        open.setId(View.generateViewId());
        open.setGravity(Gravity.CENTER);
        open.setPadding(px(36), px(16), px(36), px(16));
        makeCard(open, 0xFFB8401F, null, 28);
        open.setOnClickListener(v -> watch(null));
        LinearLayout top = new LinearLayout(this);
        top.setPadding(px(48), 0, px(48), 0);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        top.addView(open);
        List<View> buttons = new ArrayList<>(Collections.singletonList(open));
        if (update != null) {
            TextView renew = text(getString(R.string.update_button, update.name), 22, Color.WHITE);
            renew.setId(View.generateViewId());
            renew.setPadding(px(28), px(16), px(28), px(16));
            makeCard(renew, 0xFF262A33, null, 28);
            renew.setOnClickListener(v -> offerUpdate());
            LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
            beside.leftMargin = px(CARD_GAP);
            top.addView(renew, beside);
            buttons.add(renew);
        }
        page.addView(top);

        // The show watched last comes first, and so does the episode within the show.
        Map<String, List<History.Entry>> shows = new LinkedHashMap<>();
        for (History.Entry entry : history.list()) {
            shows.computeIfAbsent(entry.show, name -> new ArrayList<>()).add(entry);
        }
        TextView heading = text(getString(shows.isEmpty() ? R.string.recent_empty : R.string.recent), 16, GREY);
        heading.setPadding(px(48), px(20), px(48), 0);
        page.addView(heading);

        View focus = open;
        List<List<View>> rows = new ArrayList<>(Collections.singletonList(buttons));
        for (Map.Entry<String, List<History.Entry>> show : shows.entrySet()) {
            TextView name = text(show.getKey(), 18, Color.WHITE);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(52), px(12), px(48), 0);
            page.addView(name);

            LinearLayout line = new LinearLayout(this);
            line.setPadding(px(48), px(10), px(48 - CARD_GAP), px(8));
            line.setClipChildren(false);
            line.setClipToPadding(false);
            List<View> row = new ArrayList<>();
            for (History.Entry entry : show.getValue()) {
                // Above a row there is the show's name, above the first one also the button.
                View card = card(entry, rows.size() == 1 ? 180 : 60);
                card.setId(View.generateViewId());
                LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(px(CARD_WIDTH), -2);
                beside.rightMargin = px(CARD_GAP);
                line.addView(card, beside);
                row.add(card);
                if (entry.id.equals(selected)) focus = card;
            }
            rows.add(row);
            HorizontalScrollView sideways = new HorizontalScrollView(this);
            sideways.setClipChildren(false);
            sideways.setFocusable(false);
            sideways.setHorizontalScrollBarEnabled(false);
            sideways.addView(line);
            page.addView(sideways, new LinearLayout.LayoutParams(-1, -2));
        }
        connect(rows);
        focus.requestFocus();
    }

    /** Left and right stay in the row; up and down go to what was selected last in the next one. */
    private static void connect(List<List<View>> rows) {
        for (int r = 0; r < rows.size(); r++) {
            List<View> row = rows.get(r), above = r == 0 ? null : rows.get(r - 1);
            List<View> below = r == rows.size() - 1 ? null : rows.get(r + 1);
            for (int i = 0; i < row.size(); i++) {
                View card = row.get(i);
                card.setNextFocusLeftId(row.get(Math.max(i - 1, 0)).getId());
                card.setNextFocusRightId(row.get(Math.min(i + 1, row.size() - 1)).getId());
                card.setNextFocusUpId((above == null ? card : above.get(0)).getId());
                card.setNextFocusDownId((below == null ? card : below.get(0)).getId());
                View.OnFocusChangeListener look = card.getOnFocusChangeListener();
                card.setOnFocusChangeListener((v, focused) -> {
                    look.onFocusChange(v, focused);
                    if (!focused) return;
                    if (above != null) for (View other : above) other.setNextFocusDownId(v.getId());
                    if (below != null) for (View other : below) other.setNextFocusUpId(v.getId());
                });
            }
        }
    }

    private View card(History.Entry entry, int roomAbove) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(4), px(4), px(4), px(8));
        makeCard(card, 0xFF262A33, entry.id, roomAbove);

        FrameLayout picture = new FrameLayout(this);
        picture.setBackgroundColor(0xFF3A3F4B);
        TextView instead = text(entry.show, 15, GREY); // seen until there is a picture
        instead.setGravity(Gravity.CENTER);
        instead.setPadding(px(10), 0, px(10), 0);
        picture.addView(instead, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Pictures.show(entry.image, history.thumbnail(entry.id), image);
        picture.addView(image, new FrameLayout.LayoutParams(-1, -1));
        float done = entry.isFinished() ? 1 : (float) entry.positionMs / Math.max(1, entry.durationMs);
        LinearLayout progress = new LinearLayout(this);
        progress.setWeightSum(1);
        progress.setBackgroundColor(0x99000000);
        View bar = new View(this);
        bar.setBackgroundColor(ACCENT);
        progress.addView(bar, new LinearLayout.LayoutParams(0, -1, done));
        picture.addView(progress, new FrameLayout.LayoutParams(-1, px(4), Gravity.BOTTOM));
        card.addView(picture, new LinearLayout.LayoutParams(-1, px((CARD_WIDTH - 8) * 9 / 16f)));

        TextView name = text(entry.title, 15, Color.WHITE);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(px(6), px(6), px(6), 0);
        card.addView(name);
        TextView status = text(entry.isFinished() ? getString(R.string.watched)
                : getString(R.string.resume_at, DateUtils.formatElapsedTime(entry.positionMs / 1000)), 13, GREY);
        status.setPadding(px(6), 0, px(6), 0);
        card.addView(status);

        card.setOnClickListener(v -> watch(entry.address()));
        card.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle(entry.show + "\n" + entry.title)
                    .setMessage(R.string.remove_question)
                    .setPositiveButton(R.string.remove, (dialog, which) -> {
                        history.remove(entry.id);
                        showEntries();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return true;
        });
        return card;
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    /** Focusable with the arrows; the selected card grows and gets a white frame. */
    private void makeCard(View view, int color, String id, int roomAbove) {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] { android.R.attr.state_focused }, box(color, Color.WHITE));
        background.addState(new int[0], box(color, Color.TRANSPARENT));
        view.setBackground(background);
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnFocusChangeListener((v, focused) -> {
            if (focused) {
                selected = id;
                // Scroll a little further than to the card itself: TVs cut off the picture's edges.
                Runnable reveal = () -> v.requestRectangleOnScreen(
                        new Rect(-px(48), -px(roomAbove), v.getWidth() + px(48), v.getHeight() + px(28)));
                if (v.isLaidOut()) reveal.run(); else v.post(reveal);
            }
            v.animate().scaleX(focused ? 1.05f : 1).scaleY(focused ? 1.05f : 1).setDuration(120);
        });
    }

    private GradientDrawable box(int color, int frame) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(px(8));
        box.setStroke(px(3), frame);
        return box;
    }

    private void watch(String url) {
        startActivity(new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_URL, url));
    }
}
