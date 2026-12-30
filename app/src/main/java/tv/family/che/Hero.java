package tv.family.che;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The upper part of the screen: a large picture of the selected video, and where it continues. */
final class Hero extends FrameLayout {
    static final int BACKGROUND = 0xFF0F1115, ACCENT = 0xFFE8532B;
    /** The picture waits until the selection rests, so that moving quickly past videos stays smooth. */
    private static final long REST_MS = 180, FADE_MS = 300;
    private static final int PICTURE_WIDTH = 680, TEXT_WIDTH = 560;

    private final float dp = getResources().getDisplayMetrics().density;
    /** The picture in front and the one before, which it fades over. */
    private ImageView front, behind;
    private final TextView show, episode, resume;
    private final LinearLayout position;
    private final Bar bar;
    /** Bars instead of the name and the two lines below it. */
    private final View[] places = new View[3];
    private String shown;
    private int request;
    private Runnable waiting;

    Hero(Context context) {
        super(context);
        behind = picture();
        front = picture();
        addView(new Fade(context), pictureSize());

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        show = text(46, Color.WHITE, "sans-serif-black");
        texts.addView(show);
        episode = text(19, 0xFFD5D9E0, "sans-serif");
        texts.addView(episode);
        position = new LinearLayout(context);
        position.setGravity(Gravity.CENTER_VERTICAL);
        position.setPadding(0, px(12), 0, 0);
        resume = text(16, Color.WHITE, "sans-serif-medium");
        resume.setCompoundDrawablePadding(px(10));
        position.addView(resume);
        bar = new Bar(context);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(px(180), px(4));
        line.leftMargin = px(16);
        position.addView(bar, line);
        texts.addView(position);
        for (int i = 0; i < places.length; i++) {
            places[i] = new View(context);
            GradientDrawable box = new GradientDrawable();
            box.setColor(BrowseActivity.PLACE);
            box.setCornerRadius(px(i == 0 ? 8 : 4));
            places[i].setBackground(box);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(px(i == 0 ? 300 : i == 1 ? 210 : 130), px(i == 0 ? 36 : 14));
            size.topMargin = px(i == 0 ? 12 : i == 1 ? 10 : 18);
            size.bottomMargin = px(i == 0 ? 8 : 0);
            texts.addView(places[i], size);
        }
        hidePlaces();
        LayoutParams place = new LayoutParams(px(TEXT_WIDTH), LayoutParams.WRAP_CONTENT);
        place.leftMargin = px(48);
        place.topMargin = px(96);
        addView(texts, place);
    }

    void select(History.Entry entry, File picture) {
        String line = entry.isFinished() ? getContext().getString(R.string.watched)
                : getContext().getString(R.string.resume_at, DateUtils.formatElapsedTime(entry.positionMs / 1000));
        select(entry.id, entry.show, entry.title, line, entry.isFinished() ? 0 : R.drawable.ic_play, part(entry),
                entry.image, picture);
    }

    /** Shows the texts at once and the picture a moment later. Without a part there is no bar. */
    void select(String id, String name, String title, String line, int icon, float part, String image, File picture) {
        hidePlaces();
        show.setText(name);
        show.setTextSize(name.length() > 18 ? 34 : 46);
        episode.setText(Language.episode(getContext(), title));
        episode.setVisibility(title.isEmpty() || title.equals(name) ? GONE : VISIBLE);
        resume.setText(line);
        resume.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        bar.setPart(part);
        bar.setVisibility(part < 0 ? GONE : VISIBLE);
        position.setVisibility(VISIBLE);
        if (id.equals(shown)) return;
        shown = id;
        int mine = ++request;
        removeCallbacks(waiting);
        waiting = () -> Pictures.loadLarge(image, picture, px(PICTURE_WIDTH), bitmap -> {
            if (mine == request) fadeTo(bitmap);
        });
        postDelayed(waiting, REST_MS);
    }

    /** Only a text, for example while nothing has been watched yet. */
    void message(String text) {
        clear();
        hidePlaces();
        show.setText(text);
        show.setTextSize(24);
        episode.setVisibility(GONE);
        position.setVisibility(GONE);
    }

    /** While loading: places for the name, unless it is known already, and for the lines below it. */
    List<View> showPlaces(boolean name, boolean lines) {
        if (name) clear();
        show.setVisibility(name ? GONE : VISIBLE);
        episode.setVisibility(GONE);
        position.setVisibility(GONE);
        List<View> shown = new ArrayList<>();
        for (int i = 0; i < places.length; i++) {
            boolean needed = i == 0 ? name : lines;
            places[i].setVisibility(needed ? VISIBLE : GONE);
            if (needed) shown.add(places[i]);
        }
        return shown;
    }

    private void hidePlaces() {
        for (View place : places) place.setVisibility(GONE);
        show.setVisibility(VISIBLE);
    }

    /** Large pictures need much memory, which the video needs more. */
    void clear() {
        shown = null;
        request++;
        removeCallbacks(waiting);
        for (ImageView view : new ImageView[] { front, behind }) {
            view.animate().cancel();
            view.setImageDrawable(null);
        }
    }

    private void fadeTo(Bitmap bitmap) {
        ImageView next = behind;
        behind = front;
        front = next;
        behind.animate().cancel();
        next.animate().cancel();
        next.setImageBitmap(bitmap); // may be null: then only the old one disappears
        next.setAlpha(0f);
        next.animate().alpha(1).setDuration(FADE_MS);
        ImageView old = behind;
        old.animate().alpha(0).setDuration(FADE_MS).withEndAction(() -> old.setImageDrawable(null));
    }

    static float part(History.Entry entry) {
        return entry.isFinished() ? 1 : (float) entry.positionMs / Math.max(1, entry.durationMs);
    }

    private ImageView picture() {
        ImageView view = new ImageView(getContext());
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(view, pictureSize());
        return view;
    }

    private LayoutParams pictureSize() {
        return new LayoutParams(px(PICTURE_WIDTH), px(PICTURE_WIDTH * 9 / 16f), Gravity.TOP | Gravity.END);
    }

    private TextView text(float size, int color, String font) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(font, Typeface.NORMAL));
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setShadowLayer(px(6), 0, 0, BACKGROUND); // a long name reaches into the picture
        return view;
    }

    private int px(float value) { return Math.round(value * dp); }

    /** Lets the picture run out into the background on the left and at the bottom. */
    private static final class Fade extends View {
        private static final int NOTHING = BACKGROUND & 0xFFFFFF;
        private final Paint left = new Paint(), bottom = new Paint();

        Fade(Context context) { super(context); }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            left.setShader(new LinearGradient(0, 0, width * 0.55f, 0,
                    new int[] { BACKGROUND, 0xBF000000 | NOTHING, 0x4E000000 | NOTHING, 0x17000000 | NOTHING, NOTHING },
                    new float[] { 0, 0.36f, 0.73f, 0.91f, 1 }, Shader.TileMode.CLAMP));
            bottom.setShader(new LinearGradient(0, height * 0.45f, 0, height, NOTHING, BACKGROUND, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPaint(left);
            canvas.drawPaint(bottom);
        }
    }

    /** How much of a video has been watched. */
    static final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float part;

        Bar(Context context) { super(context); }

        void setPart(float value) {
            part = Math.max(0, Math.min(1, value));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight(), round = height / 2;
            paint.setColor(0x59FFFFFF);
            canvas.drawRoundRect(0, 0, width, height, round, round, paint);
            paint.setColor(ACCENT);
            canvas.drawRoundRect(0, 0, Math.max(height, width * part), height, round, round, paint);
        }
    }
}
