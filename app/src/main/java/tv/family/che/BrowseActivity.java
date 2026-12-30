package tv.family.che;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;

/**
 * What the start screen, the schedule and the lists of shows and episodes have in common: buttons at the
 * top, below them rows of videos, and above these the selected one in large.
 */
abstract class BrowseActivity extends Activity {
    static final int GREY = 0xFFB9BDC7;
    /** Where a picture or a text will be. */
    static final int PLACE = 0xFF262A33;
    /** Four videos fill the screen; more are reached with the right arrow. */
    private static final int PICTURE_WIDTH = 176, CARD_GAP = 8;
    /** Room for the frame around a selected picture, and where the first picture begins. */
    private static final int FRAME = 6, SIDE = 48;
    /** What is selected grows; a video does so to the right, which needs this much room. */
    private static final float GROWN = 1.05f;
    private static final int GROWTH = 10;
    private static final int ROWS_TOP = 252;
    static final int BUTTON_HEIGHT = 42;
    /** With many pictures: which ones are loaded, seen from the selected one, and how many stay in memory. */
    private static final int BEFORE = 5, AFTER = 8, ROWS_BEFORE = 1, ROWS_AFTER = 2, MAX_PICTURES = 70;

    private float dp;
    Hero hero;
    /** The buttons beside the app's name, and those at the right edge. */
    LinearLayout buttons, corner;
    private LinearLayout page;
    private Rows rows;
    private List<List<View>> all;
    private final List<Shelf> shelves = new ArrayList<>();
    /** The cards with a picture, the longest unused first; only with many pictures. */
    private final Set<Card> loaded = new LinkedHashSet<>();
    /** What is grey while something is loading, and the wave that runs over it. */
    private final List<View> places = new ArrayList<>();
    private ValueAnimator wave;
    /** The video that was selected last, to come back to it; null is a button at the top. */
    String selected = "";
    private int selectedButton;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Language.wrap(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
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
        top.setMinimumHeight(px(28 + BUTTON_HEIGHT + GROWTH)); // while loading there may be no button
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
        TextView note = text(note(), 12, GREY);
        note.setShadowLayer(px(4), 0, 0, Hero.BACKGROUND);
        note.setPadding(0, 0, px(12), 0);
        top.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        corner = new LinearLayout(this);
        corner.setClipChildren(false);
        top.addView(corner);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    /** The small text beside the buttons. */
    abstract String note();

    /** So many that only those near the selected one can be in memory. */
    boolean hasManyPictures() { return false; }

    int pictureWidth() { return PICTURE_WIDTH; }

    @Override protected void onStart() {
        super.onStart();
        if (wave != null) wave.resume();
    }

    @Override protected void onStop() {
        if (wave != null) wave.pause();
        hero.clear();
        for (Card card : loaded) card.forget();
        loaded.clear();
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) Pictures.forget(); // another app needs the memory
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        return !(this instanceof HomeActivity) && HomeActivity.isCalled(this, e) || super.dispatchKeyEvent(e);
    }

    int px(float value) { return Math.round(value * dp); }

    /** Everything is built again: first the buttons, then the rows, at last {@link #show}. */
    void clear() {
        if (wave != null) wave.cancel();
        wave = null;
        int button = selectedButton; // removing the selected view selects the first button for a moment
        page.removeAllViews();
        buttons.removeAllViews();
        corner.removeAllViews();
        selectedButton = button;
        shelves.clear();
        loaded.clear();
        all = new ArrayList<>();
        all.add(new ArrayList<>());
    }

    /**
     * Until it is known which videos there are, their places are seen: exactly where they will be, but nothing
     * of it can be selected. Without a heading there is a place for it, too; without columns the rows go on.
     */
    void showPlaces(String heading, int columns, boolean name, boolean lines) {
        page.removeAllViews();
        places.clear();
        places.addAll(hero.showPlaces(name, lines));
        for (int row = 0; row < 3; row++) {
            if (row == 0 || columns == 0) {
                TextView title = heading(heading == null ? " " : heading);
                page.addView(title, new LinearLayout.LayoutParams(heading == null ? px(SIDE + 80) : -2, -2));
                if (heading == null) asPlace(title, SIDE, 17, 0, 9);
            }
            LinearLayout line = line();
            for (int i = 0; i < (columns == 0 ? 6 : columns); i++) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                View picture = new View(this);
                picture.setBackground(box(PLACE, 10));
                LinearLayout.LayoutParams framed = pictureSize();
                framed.setMargins(px(FRAME), px(FRAME), px(FRAME), px(FRAME));
                card.addView(picture, framed);
                TextView below = text(" ", 14, GREY);
                below.setPadding(0, px(1), 0, 0);
                card.addView(below, new LinearLayout.LayoutParams(-1, -2));
                asPlace(below, FRAME, 6, pictureWidth() * (i % 2 == 0 ? 0.35f : 0.5f), 4);
                LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(px(pictureWidth() + 2 * FRAME), -2);
                beside.rightMargin = px(CARD_GAP);
                line.addView(card, beside);
                places.add(card);
            }
            page.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        startWave();
    }

    /** A bar instead of the text, which only gives the height. */
    private void asPlace(TextView text, float left, float top, float right, float bottom) {
        int above = text.getPaddingTop(), below = text.getPaddingBottom(); // the background would change them
        text.setBackground(new InsetDrawable(box(PLACE, 4), px(left), px(top), px(right), px(bottom)));
        text.setPadding(0, above, 0, below);
        if (text.getParent() == page) places.add(text);
    }

    private void startWave() {
        if (wave != null) wave.cancel();
        wave = ValueAnimator.ofFloat(0, 1);
        wave.setDuration(1500);
        wave.setInterpolator(new LinearInterpolator());
        wave.setRepeatCount(ValueAnimator.INFINITE);
        wave.addUpdateListener(now -> {
            for (View place : places) {
                float way = (place.getLeft() + ((View) place.getParent()).getTop()) / dp / 1600;
                place.setAlpha(0.7f + 0.3f * (float) Math.cos(2 * Math.PI * (now.getAnimatedFraction() - way)));
            }
        });
        wave.start();
    }

    /** The button that was selected last. */
    View lastButton() { return all.get(0).get(Math.min(selectedButton, all.get(0).size() - 1)); }

    void show(View focus) {
        for (int row = 0; row < all.size(); row++) connect(row, 0);
        // When the app opens, Android chooses again once the page is visible.
        if (Build.VERSION.SDK_INT >= 26) focus.setFocusedByDefault(true);
        focus.requestFocus();
    }

    /**
     * Left and right stay in the row; up and down go to what was selected last in the next one, or in a
     * list with columns to what is above or below. Begins at a certain card if the row has become longer.
     */
    private void connect(int r, int from) {
        List<View> row = all.get(r), above = r == 0 ? null : all.get(r - 1);
        List<View> below = r == all.size() - 1 ? null : all.get(r + 1);
        boolean columnsAbove = isInColumns(r) && isInColumns(r - 1), columnsBelow = isInColumns(r) && isInColumns(r + 1);
        for (int i = from; i < row.size(); i++) {
            View card = row.get(i), before = row.get(Math.max(i - 1, 0));
            card.setNextFocusLeftId(before.getId());
            before.setNextFocusRightId(card.getId());
            card.setNextFocusRightId(card.getId());
            card.setNextFocusUpId(above == null ? card.getId() : columnsAbove ? above.get(Math.min(i, above.size() - 1)).getId()
                    : i > 0 ? before.getNextFocusUpId() : above.get(0).getId());
            card.setNextFocusDownId(below == null ? card.getId() : columnsBelow ? below.get(Math.min(i, below.size() - 1)).getId()
                    : i > 0 ? before.getNextFocusDownId() : below.get(0).getId());
            View.OnFocusChangeListener look = card.getOnFocusChangeListener();
            card.setOnFocusChangeListener((v, focused) -> {
                look.onFocusChange(v, focused);
                if (!focused) return;
                if (above != null && !columnsAbove) for (View other : above) other.setNextFocusDownId(v.getId());
                if (below != null && !columnsBelow) for (View other : below) other.setNextFocusUpId(v.getId());
            });
        }
    }

    private boolean isInColumns(int row) { return row > 0 && row <= shelves.size() && shelves.get(row - 1).columns; }

    /** Loads the pictures around the selected one and forgets those that have not been seen for longest. */
    private void loadPictures(Shelf selected) {
        if (!hasManyPictures()) return;
        int at = shelves.indexOf(selected);
        for (int r = Math.max(0, at - ROWS_BEFORE); r <= Math.min(shelves.size() - 1, at + ROWS_AFTER); r++) {
            Shelf shelf = shelves.get(r);
            for (int i = Math.max(0, shelf.last - BEFORE); i <= Math.min(shelf.cards.size() - 1, shelf.last + AFTER); i++) {
                Card card = (Card) shelf.cards.get(i);
                if (!loaded.remove(card)) card.load();
                loaded.add(card);
            }
        }
        for (Iterator<Card> old = loaded.iterator(); loaded.size() > MAX_PICTURES; old.remove()) old.next().forget();
    }

    View button(LinearLayout place, String label, int icon, Runnable action) {
        TextView view = button(this, label, 17, action);
        view.setId(View.generateViewId());
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        view.setCompoundDrawablePadding(px(9));
        view.setCompoundDrawableTintList(view.getTextColors());
        view.setOnFocusChangeListener((v, focused) -> {
            grow(v, focused);
            if (!focused) return;
            selected = null;
            selectedButton = all.get(0).indexOf(v);
        });
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, px(BUTTON_HEIGHT));
        if (place == buttons) beside.rightMargin = px(12);
        place.addView(view, beside);
        all.get(0).add(view);
        return view;
    }

    /** A button as it looks everywhere in the app: white when it is selected. */
    static TextView button(Context context, String label, float size, Runnable action) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                new int[] { Hero.BACKGROUND, Color.WHITE }));
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
        view.setPadding(Math.round(20 * dp), 0, Math.round(20 * dp), 0);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] { android.R.attr.state_focused }, box(Color.WHITE, BUTTON_HEIGHT / 2f * dp));
        background.addState(new int[0], box(0xFF2B2E35, BUTTON_HEIGHT / 2f * dp));
        view.setBackground(background);
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private static void grow(View view, boolean focused) {
        view.animate().scaleX(focused ? GROWN : 1).scaleY(focused ? GROWN : 1).setDuration(120);
    }

    TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private GradientDrawable box(int color, int round) { return box(color, (float) px(round)); }

    private static GradientDrawable box(int color, float radius) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(radius);
        return box;
    }

    private TextView heading(String title) {
        TextView view = text(title, 16, Color.WHITE);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setPadding(px(SIDE), px(12), px(SIDE), px(6));
        return view;
    }

    private LinearLayout line() {
        LinearLayout view = new LinearLayout(this);
        view.setPadding(px(SIDE - FRAME), px(4), px(SIDE + GROWTH - CARD_GAP), px(8));
        view.setClipChildren(false);
        view.setClipToPadding(false);
        return view;
    }

    private LinearLayout.LayoutParams pictureSize() {
        return new LinearLayout.LayoutParams(px(pictureWidth()), px(pictureWidth() * 9 / 16f));
    }

    /** A heading with videos below it. */
    final class Shelf {
        /** What is scrolled to the top: the heading, or the videos if there is none. */
        private final View top;
        private final LinearLayout line;
        private final Row sideways;
        private final List<View> cards = new ArrayList<>();
        private final int row = all.size();
        /** Part of a list with columns: up and down go straight. */
        private final boolean columns;
        /** The one selected last. */
        private int last;
        /** Once, when one of its videos is selected. */
        private Runnable reached;

        Shelf(String title) { this(title, false); }

        /** A list with columns has several of these, and a heading only above the first one. */
        Shelf(String title, boolean columns) {
            this.columns = columns;
            line = line();
            sideways = new Row(BrowseActivity.this);
            sideways.addView(line);
            if (title != null) {
                top = heading(title);
                page.addView(top);
            } else {
                top = sideways;
            }
            page.addView(sideways, new LinearLayout.LayoutParams(-1, -2));
            all.add(cards);
            shelves.add(this);
        }

        void onReached(Runnable action) { reached = action; }

        void add(Card card) {
            LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
            beside.rightMargin = px(CARD_GAP);
            line.addView(card, beside);
            cards.add(card);
            card.shelf = this;
        }

        /** More videos at the end, while the others are already on the screen. */
        void addLater(List<Card> more) {
            int before = cards.size();
            for (Card card : more) add(card);
            connect(row, before);
            if (cards.get(last).isFocused()) loadPictures(this);
        }

        /** The rows are still there, not built anew in the meantime. */
        boolean isThere() { return shelves.contains(this); }

        private void reveal(View card, boolean smoothly) {
            if (!isThere()) return;
            if (smoothly) rows.smoothScrollTo(0, top.getTop()); else rows.scrollTo(0, top.getTop());
            sideways.reveal(card);
            last = cards.indexOf(card);
            loadPictures(this);
            Runnable action = reached;
            reached = null;
            if (action != null) action.run();
        }

        /** Begins here instead of at the first video, with a bit of the one before. */
        void beginAt(View card) {
            sideways.post(() -> sideways.scrollTo(card.getLeft() - px(SIDE + PICTURE_WIDTH / 3f), 0));
        }
    }

    /** A video: its picture and one line of text. */
    final class Card extends LinearLayout {
        private final FrameLayout picture;
        private final ImageView image;
        private final String address;
        private final File file;
        private Future<?> loading;
        private Shelf shelf;

        /** The show's name is seen until there is a picture. */
        Card(String show, String title, String address, File file, Runnable select) {
            super(BrowseActivity.this);
            this.address = address;
            this.file = file;
            setId(View.generateViewId());
            setOrientation(VERTICAL);
            setFocusable(true);
            setClickable(true);
            setPivotX(px(FRAME));
            if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false); // it has a frame

            FrameLayout framed = new FrameLayout(getContext());
            framed.setPadding(px(FRAME), px(FRAME), px(FRAME), px(FRAME));
            GradientDrawable frame = box(Color.TRANSPARENT, 10 + FRAME);
            frame.setStroke(px(3), Color.WHITE);
            StateListDrawable frames = new StateListDrawable();
            frames.addState(new int[] { android.R.attr.state_focused }, frame);
            framed.setBackground(frames);
            framed.setDuplicateParentStateEnabled(true);

            picture = new FrameLayout(getContext());
            picture.setBackground(box(PLACE, 10));
            picture.setClipToOutline(true);
            TextView instead = text(show, 14, GREY);
            instead.setGravity(Gravity.CENTER);
            instead.setPadding(px(10), 0, px(10), 0);
            picture.addView(instead, new FrameLayout.LayoutParams(-1, -1));
            image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (!hasManyPictures()) load();
            picture.addView(image, new FrameLayout.LayoutParams(-1, -1));
            framed.addView(picture, new FrameLayout.LayoutParams(pictureSize()));
            addView(framed);

            TextView name = text(Language.episode(getContext(), title), 14, GREY);
            name.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                    new int[] { Color.WHITE, GREY }));
            name.setDuplicateParentStateEnabled(true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(FRAME), px(1), px(FRAME), 0);
            addView(name, new LinearLayout.LayoutParams(px(pictureWidth() + 2 * FRAME), -2));

            setOnFocusChangeListener((v, focused) -> {
                grow(v, focused);
                if (!focused) return;
                select.run();
                if (v.isLaidOut()) shelf.reveal(v, true); else v.post(() -> shelf.reveal(v, false));
            });
        }

        private void load() { loading = Pictures.show(address, file, image); }

        private void forget() {
            loading.cancel(false);
            image.setImageDrawable(null);
        }

        void progress(float part) {
            View shade = new View(getContext()); // so that the progress is visible on a bright picture
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0, 0x99000000 }));
            picture.addView(shade, new FrameLayout.LayoutParams(-1, px(36), Gravity.BOTTOM));
            Hero.Bar bar = new Hero.Bar(getContext());
            bar.setPart(part);
            FrameLayout.LayoutParams line = new FrameLayout.LayoutParams(-1, px(4), Gravity.BOTTOM);
            line.setMargins(px(8), 0, px(8), px(7));
            picture.addView(bar, line);
        }

        void darken() {
            View shade = new View(getContext());
            shade.setBackgroundColor(0xB30F1115);
            picture.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        }

        void badge(int label, int icon, int color, int gravity) {
            TextView badge = text(getString(label), 12, Color.WHITE);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setGravity(Gravity.CENTER_VERTICAL);
            badge.setPadding(px(7), px(2), px(7), px(3));
            badge.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
            badge.setCompoundDrawablePadding(px(4));
            badge.setBackground(box(color, 6));
            FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, -2, gravity);
            place.setMargins(px(7), px(7), px(7), px(7));
            picture.addView(badge, place);
        }
    }

    /** The shelves. The selected one moves to the top; the arrows only select, see connect. */
    private static final class Rows extends ScrollView {
        Rows(Context context) {
            super(context);
            setClipChildren(false);
            setFocusable(false);
            setVerticalScrollBarEnabled(false);
        }
        /** Also the last shelf has to reach the top. */
        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, height);
            ViewGroup page = (ViewGroup) getChildAt(0);
            int count = page.getChildCount();
            if (count < 2) return;
            View heading = page.getChildAt(count - 2); // lists with columns do not have one everywhere
            int last = page.getChildAt(count - 1).getMeasuredHeight() + (heading instanceof TextView ? heading.getMeasuredHeight() : 0);
            int room = Math.max(0, getMeasuredHeight() - last);
            if (page.getPaddingBottom() == room) return;
            page.setPadding(0, 0, 0, room);
            super.onMeasure(width, height);
        }
        @Override public boolean executeKeyEvent(KeyEvent event) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }
    }

    /** The videos of one shelf. */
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
}
