package tv.family.che;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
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

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * What the start screen and the schedule have in common: buttons at the top, below them rows of
 * videos, and above these the selected one in large.
 */
abstract class BrowseActivity extends Activity {
    static final int GREY = 0xFFB9BDC7;
    /** Four videos fill the screen; more are reached with the right arrow. */
    private static final int PICTURE_WIDTH = 176, PICTURE_HEIGHT = 99, CARD_GAP = 8;
    /** Room for the frame around a selected picture, and where the first picture begins. */
    private static final int FRAME = 6, SIDE = 48;
    /** What is selected grows; a video does so to the right, which needs this much room. */
    private static final float GROWN = 1.05f;
    private static final int GROWTH = 10;
    private static final int ROWS_TOP = 252;

    private float dp;
    Hero hero;
    /** The buttons beside the app's name, and those at the right edge. */
    LinearLayout buttons, corner;
    private LinearLayout page;
    private Rows rows;
    private List<List<View>> all;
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

    @Override protected void onStop() {
        hero.clear();
        super.onStop();
    }

    int px(float value) { return Math.round(value * dp); }

    /** Everything is built again: first the buttons, then the rows, at last {@link #show}. */
    void clear() {
        int button = selectedButton; // removing the selected view selects the first button for a moment
        page.removeAllViews();
        buttons.removeAllViews();
        corner.removeAllViews();
        selectedButton = button;
        all = new ArrayList<>();
        all.add(new ArrayList<>());
    }

    /** The button that was selected last. */
    View lastButton() { return all.get(0).get(Math.min(selectedButton, all.get(0).size() - 1)); }

    void show(View focus) {
        connect(all);
        // When the app opens, Android chooses again once the page is visible.
        if (Build.VERSION.SDK_INT >= 26) focus.setFocusedByDefault(true);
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

    View button(LinearLayout place, String label, int icon, Runnable action) {
        TextView view = text(label, 17, Color.WHITE);
        view.setId(View.generateViewId());
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                new int[] { Hero.BACKGROUND, Color.WHITE }));
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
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
            if (!focused) return;
            selected = null;
            selectedButton = all.get(0).indexOf(v);
        });
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, px(42));
        if (place == buttons) beside.rightMargin = px(12);
        place.addView(view, beside);
        all.get(0).add(view);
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

    private GradientDrawable box(int color, int round) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(px(round));
        return box;
    }

    /** A heading with videos below it. */
    final class Shelf {
        private final TextView name;
        private final LinearLayout line;
        private final Row sideways;
        private final List<View> cards = new ArrayList<>();

        Shelf(String title) {
            name = text(title, 16, Color.WHITE);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            name.setPadding(px(SIDE), px(12), px(SIDE), px(6));
            page.addView(name);
            line = new LinearLayout(BrowseActivity.this);
            line.setPadding(px(SIDE - FRAME), px(4), px(SIDE + GROWTH - CARD_GAP), px(8));
            line.setClipChildren(false);
            line.setClipToPadding(false);
            sideways = new Row(BrowseActivity.this);
            sideways.addView(line);
            page.addView(sideways, new LinearLayout.LayoutParams(-1, -2));
            all.add(cards);
        }

        void add(Card card) {
            LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
            beside.rightMargin = px(CARD_GAP);
            line.addView(card, beside);
            cards.add(card);
            card.shelf = this;
        }

        private void reveal(View card) {
            rows.smoothScrollTo(0, name.getTop());
            sideways.reveal(card);
        }

        /** Begins here instead of at the first video, with a bit of the one before. */
        void beginAt(View card) {
            sideways.post(() -> sideways.scrollTo(card.getLeft() - px(SIDE + PICTURE_WIDTH / 3f), 0));
        }
    }

    /** A video: its picture and one line of text. */
    final class Card extends LinearLayout {
        private final FrameLayout picture;
        private Shelf shelf;

        /** The show's name is seen until there is a picture. */
        Card(String show, String title, String image, File file, Runnable select) {
            super(BrowseActivity.this);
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
            picture.setBackground(box(0xFF262A33, 10));
            picture.setClipToOutline(true);
            TextView instead = text(show, 14, GREY);
            instead.setGravity(Gravity.CENTER);
            instead.setPadding(px(10), 0, px(10), 0);
            picture.addView(instead, new FrameLayout.LayoutParams(-1, -1));
            ImageView view = new ImageView(getContext());
            view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Pictures.show(image, file, view);
            picture.addView(view, new FrameLayout.LayoutParams(-1, -1));
            framed.addView(picture, new FrameLayout.LayoutParams(px(PICTURE_WIDTH), px(PICTURE_HEIGHT)));
            addView(framed);

            TextView name = text(Language.episode(getContext(), title), 14, GREY);
            name.setTextColor(new ColorStateList(new int[][] { { android.R.attr.state_focused }, { } },
                    new int[] { Color.WHITE, GREY }));
            name.setDuplicateParentStateEnabled(true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(FRAME), px(1), px(FRAME), 0);
            addView(name, new LinearLayout.LayoutParams(px(PICTURE_WIDTH + 2 * FRAME), -2));

            setOnFocusChangeListener((v, focused) -> {
                grow(v, focused);
                if (!focused) return;
                select.run();
                if (v.isLaidOut()) shelf.reveal(v); else v.post(() -> shelf.reveal(v));
            });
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
            int last = page.getChildAt(count - 1).getMeasuredHeight() + page.getChildAt(count - 2).getMeasuredHeight();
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
