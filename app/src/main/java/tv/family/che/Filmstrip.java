package tv.family.che;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.format.DateUtils;
import android.view.View;

/** A row of pictures above the time bar while skipping. The large one is where the video goes on. */
final class Filmstrip extends View {
    private static final float WIDTH = 152, LARGE = 240, GAP = 12, ROUND = 8, FRAME = 6;
    /** Above the standard time bar. */
    private static final float BOTTOM = 96, TIME = 30;

    private final float dp = getResources().getDisplayMetrics().density;
    private final Previews previews;
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint empty = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint time = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF place = new RectF();
    private final Path rounded = new Path();
    private long positionMs;
    /** The number in the middle; follows the position a little later, so that the row glides. */
    private float middle;

    Filmstrip(Context context, Previews previews) {
        super(context);
        this.previews = previews;
        empty.setColor(0xFF262A33);
        frame.setColor(Color.WHITE);
        frame.setStyle(Paint.Style.STROKE);
        frame.setStrokeWidth(3 * dp);
        time.setColor(Color.WHITE);
        time.setTextSize(20 * dp);
        time.setTextAlign(Paint.Align.CENTER);
        time.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setVisibility(GONE);
    }

    void show(long positionMs) {
        this.positionMs = positionMs;
        if (getVisibility() != VISIBLE) {
            middle = wanted();
            setVisibility(VISIBLE);
        }
        invalidate();
    }

    void hide() { setVisibility(GONE); }

    private int wanted() {
        return Math.max(0, Math.min(previews.count() - 1, Math.round(positionMs / (float) Previews.EVERY_MS)));
    }

    @Override protected void onDraw(Canvas canvas) {
        float left = wanted() - middle;
        middle = Math.abs(left) < 0.02f ? wanted() : middle + left * 0.4f;
        if (middle != wanted()) postInvalidateOnAnimation();

        float bottom = getHeight() - (BOTTOM + TIME) * dp, center = getWidth() / 2f;
        int around = (int) Math.ceil((center / dp - LARGE / 2) / (WIDTH + GAP)) + 1;
        for (int i = Math.round(middle) - around; i <= Math.round(middle) + around; i++) {
            if (i < 0 || i >= previews.count()) continue;
            float away = i - middle, near = Math.max(0, 1 - Math.abs(away));
            float width = (WIDTH + (LARGE - WIDTH) * near) * dp, height = width * 9 / 16;
            // The large one pushes its neighbours aside.
            float x = center + (away * (WIDTH + GAP) + Math.max(-1, Math.min(1, away)) * (LARGE - WIDTH) / 2) * dp;
            float y = bottom - LARGE * dp * 9 / 32;
            place.set(x - width / 2, y - height / 2, x + width / 2, y + height / 2);
            draw(canvas, previews.get(i));
        }
        float width = LARGE * dp / 2 + FRAME * dp, height = LARGE * dp * 9 / 32 + FRAME * dp, y = bottom - LARGE * dp * 9 / 32;
        canvas.drawRoundRect(center - width, y - height, center + width, y + height, (ROUND + FRAME) * dp, (ROUND + FRAME) * dp, frame);
        // Rounded like the time beside the time bar.
        canvas.drawText(DateUtils.formatElapsedTime((positionMs + 500) / 1000), center, bottom + TIME * dp, time);
    }

    private void draw(Canvas canvas, Bitmap bitmap) {
        if (bitmap == null) {
            canvas.drawRoundRect(place, ROUND * dp, ROUND * dp, empty);
            return;
        }
        rounded.rewind();
        rounded.addRoundRect(place, ROUND * dp, ROUND * dp, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(rounded);
        canvas.drawBitmap(bitmap, null, place, picture);
        canvas.restore();
    }
}
