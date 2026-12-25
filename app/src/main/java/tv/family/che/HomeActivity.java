package tv.family.che;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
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

/**
 * Start screen: open the shows, or continue a recently watched video. Each show has a row; the
 * selected video is shown large above them.
 */
public final class HomeActivity extends Activity {
    private static final long CHECK_EVERY_MS = 6 * 3_600_000;
    private static final int GREY = 0xFFB9BDC7;
    /** Four videos of a show fill the screen; more are reached with the right arrow. */
    private static final int PICTURE_WIDTH = 176, PICTURE_HEIGHT = 99, CARD_GAP = 8;
    /** Room for the frame around a selected picture, and where the first picture begins. */
    private static final int FRAME = 6, SIDE = 48;
    /** What is selected grows; a video does so to the right, which needs this much room. */
    private static final float GROWN = 1.05f;
    private static final int GROWTH = 10;
    private static final int ROWS_TOP = 252;

    private float dp;
    private History history;
    private Hero hero;
    private LinearLayout buttons, page;
    private Rows rows;
    /** The video that was selected last, to come back to it; null is a button at the top. */
    private String selected = "";
    private Updater.Version update;
    private long updateChecked;
    private boolean resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
        history = new History(this);
        history.cleanUp();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Hero.BACKGROUND);
        hero = new Hero(this);
        root.addView(hero);

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        rows = new Rows(this);
        rows.addView(page);
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(-1, -1);
        below.topMargin = px(ROWS_TOP);
        root.addView(rows, below);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(SIDE), px(28), px(SIDE), px(GROWTH));
        top.setClipChildren(false);
        top.setClipToPadding(false);
        View mark = new View(this);
        mark.setBackground(box(Hero.ACCENT, 3));
        top.addView(mark, new LinearLayout.LayoutParams(px(6), px(22)));
        TextView name = text(getString(R.string.app_name), 22, Color.WHITE);
        name.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        name.setPadding(px(9), 0, px(28), 0);
        top.addView(name);
        buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        top.addView(buttons);
        // For questions on the phone: which version is on this TV?
        TextView version = text(getString(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), 12, GREY);
        version.setShadowLayer(px(4), 0, 0, Hero.BACKGROUND);
        version.setPadding(px(12), 0, 0, 0);
        top.addView(version);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    @Override protected void onStop() {
        hero.clear();
        super.onStop();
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
        String last = selected; // removing the selected video selects a button for a moment
        page.removeAllViews();
        buttons.removeAllViews();
        View open = button(getString(R.string.open_shows), R.drawable.ic_shows, () -> watch(null));
        List<View> top = new ArrayList<>(Collections.singletonList(open));
        if (update != null) top.add(button(getString(R.string.update_button, update.name), 0, this::offerUpdate));

        // The show watched last comes first, and so does the episode within the show.
        Map<String, List<History.Entry>> shows = new LinkedHashMap<>();
        for (History.Entry entry : history.list()) {
            shows.computeIfAbsent(entry.show, name -> new ArrayList<>()).add(entry);
        }
        if (shows.isEmpty()) hero.welcome();

        View focus = null, first = null;
        List<List<View>> all = new ArrayList<>(Collections.singletonList(top));
        for (Map.Entry<String, List<History.Entry>> show : shows.entrySet()) {
            TextView name = text(show.getKey(), 16, Color.WHITE);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            name.setPadding(px(SIDE), px(12), px(SIDE), px(6));
            page.addView(name);

            LinearLayout line = new LinearLayout(this);
            line.setPadding(px(SIDE - FRAME), px(4), px(SIDE + GROWTH - CARD_GAP), px(8));
            line.setClipChildren(false);
            line.setClipToPadding(false);
            Row sideways = new Row(this);
            sideways.addView(line);
            page.addView(sideways, new LinearLayout.LayoutParams(-1, -2));
            List<View> row = new ArrayList<>();
            for (History.Entry entry : show.getValue()) {
                View card = card(entry, () -> {
                    rows.smoothScrollTo(0, name.getTop());
                    sideways.reveal(row.get(show.getValue().indexOf(entry)));
                });
                LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
                beside.rightMargin = px(CARD_GAP);
                line.addView(card, beside);
                row.add(card);
                if (first == null) first = card;
                if (entry.id.equals(last)) focus = card;
            }
            all.add(row);
        }
        connect(all);
        // Without a last selection it is the video watched last: one press continues it.
        if (focus == null) focus = last == null || first == null ? open : first;
        // When the app opens, Android chooses again once the page is visible.
        if (Build.VERSION.SDK_INT >= 26) focus.setFocusedByDefault(true);
        focus.requestFocus();
        if (focus == open && first != null) {
            History.Entry latest = history.list().get(0);
            hero.select(latest, history.thumbnail(latest.id));
        }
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

    private View card(History.Entry entry, Runnable reveal) {
        LinearLayout card = new LinearLayout(this);
        card.setId(View.generateViewId());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPivotX(px(FRAME));

        FrameLayout framed = new FrameLayout(this);
        framed.setPadding(px(FRAME), px(FRAME), px(FRAME), px(FRAME));
        GradientDrawable frame = box(Color.TRANSPARENT, 10 + FRAME);
        frame.setStroke(px(3), Color.WHITE);
        StateListDrawable frames = new StateListDrawable();
        frames.addState(new int[] { android.R.attr.state_focused }, frame);
        framed.setBackground(frames);
        framed.setDuplicateParentStateEnabled(true);

        FrameLayout picture = new FrameLayout(this);
        picture.setBackground(box(0xFF262A33, 10));
        picture.setClipToOutline(true);
        TextView instead = text(entry.show, 14, GREY); // seen until there is a picture
        instead.setGravity(Gravity.CENTER);
        instead.setPadding(px(10), 0, px(10), 0);
        picture.addView(instead, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Pictures.show(entry.image, history.thumbnail(entry.id), image);
        picture.addView(image, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this); // so that the progress is visible on a bright picture
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0, 0x99000000 }));
        picture.addView(shade, new FrameLayout.LayoutParams(-1, px(36), Gravity.BOTTOM));
        Hero.Bar bar = new Hero.Bar(this);
        bar.setPart(Hero.part(entry));
        FrameLayout.LayoutParams line = new FrameLayout.LayoutParams(-1, px(4), Gravity.BOTTOM);
        line.setMargins(px(8), 0, px(8), px(7));
        picture.addView(bar, line);
        framed.addView(picture, new FrameLayout.LayoutParams(px(PICTURE_WIDTH), px(PICTURE_HEIGHT)));
        card.addView(framed);

        TextView name = text(entry.title, 14, GREY);
        name.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                new int[] { Color.WHITE, GREY }));
        name.setDuplicateParentStateEnabled(true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(px(FRAME), px(1), px(FRAME), 0);
        card.addView(name, new LinearLayout.LayoutParams(px(PICTURE_WIDTH + 2 * FRAME), -2));

        card.setOnFocusChangeListener((v, focused) -> {
            grow(v, focused);
            if (!focused) return;
            selected = entry.id;
            hero.select(entry, history.thumbnail(entry.id));
            if (v.isLaidOut()) reveal.run(); else v.post(reveal);
        });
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

    private View button(String label, int icon, Runnable action) {
        TextView view = text(label, 17, Color.WHITE);
        view.setId(View.generateViewId());
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                new int[] { Hero.BACKGROUND, Color.WHITE }));
        view.setGravity(Gravity.CENTER);
        view.setPadding(px(20), 0, px(20), 0);
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        view.setCompoundDrawablePadding(px(9));
        view.setCompoundDrawableTintList(view.getTextColors());
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] { android.R.attr.state_focused }, box(Color.WHITE, 21));
        background.addState(new int[0], box(0xFF2B2E35, 21));
        view.setBackground(background);
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(v -> action.run());
        view.setOnFocusChangeListener((v, focused) -> {
            grow(v, focused);
            if (focused) selected = null;
        });
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, px(42));
        beside.rightMargin = px(12);
        buttons.addView(view, beside);
        return view;
    }

    private static void grow(View view, boolean focused) {
        view.animate().scaleX(focused ? GROWN : 1).scaleY(focused ? GROWN : 1).setDuration(120);
    }

    private GradientDrawable box(int color, int round) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(px(round));
        return box;
    }

    /** The shows. The selected one moves to the top; the arrows only select, see connect. */
    private static final class Rows extends ScrollView {
        Rows(Context context) {
            super(context);
            setClipChildren(false);
            setFocusable(false);
            setVerticalScrollBarEnabled(false);
        }
        /** Also the last show has to reach the top. */
        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, height);
            ViewGroup page = (ViewGroup) getChildAt(0);
            int shows = page.getChildCount();
            if (shows < 2) return;
            int last = page.getChildAt(shows - 1).getMeasuredHeight() + page.getChildAt(shows - 2).getMeasuredHeight();
            int room = Math.max(0, getMeasuredHeight() - last);
            if (page.getPaddingBottom() == room) return;
            page.setPadding(0, 0, 0, room);
            super.onMeasure(width, height);
        }
        @Override public boolean executeKeyEvent(KeyEvent event) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }
    }

    /** The videos of one show. */
    private final class Row extends HorizontalScrollView {
        Row(Context context) {
            super(context);
            setClipChildren(false);
            setFocusable(false);
            setHorizontalScrollBarEnabled(false);
        }
        /** TVs cut off the picture's edges, so there has to be room beside the video. */
        void reveal(View card) {
            int left = card.getLeft() - px(SIDE - FRAME), right = card.getRight() + px(SIDE + GROWTH);
            if (left < getScrollX()) smoothScrollTo(left, 0);
            else if (right > getScrollX() + getWidth()) smoothScrollTo(right - getWidth(), 0);
        }
        @Override public boolean executeKeyEvent(KeyEvent event) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }
    }

    private void watch(String url) {
        startActivity(new Intent(this, WatchActivity.class).putExtra(WatchActivity.EXTRA_URL, url));
    }
}
