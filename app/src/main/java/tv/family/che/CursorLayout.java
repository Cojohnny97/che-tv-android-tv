package tv.family.che;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

/** Holds the web page and draws a pointer over it that is moved with the remote's arrow keys. */
final class CursorLayout extends FrameLayout implements Choreographer.FrameCallback {
    private static final long HIDE_AFTER_MS = 5000;

    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable hide = this::hideCursor;

    private View target;
    private float x = -1, y = -1;
    private int dirX, dirY;
    private long heldSince, lastFrame;
    private boolean running, visible, pressed;

    CursorLayout(Context context) {
        super(context);
        setWillNotDraw(false);
        fill.setColor(0xCCE8532B);
        ring.setColor(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * dp);
    }

    /** The view that receives the clicks: the page, or the fullscreen video. */
    void setTarget(View view) { target = view; }

    boolean isCursorVisible() { return visible; }

    void showCursor() {
        if (x < 0) { x = getWidth() / 2f; y = getHeight() / 2f; }
        visible = true;
        removeCallbacks(hide);
        postDelayed(hide, HIDE_AFTER_MS);
        invalidate();
    }

    void hideCursor() {
        if (running) { postDelayed(hide, HIDE_AFTER_MS); return; }
        visible = false;
        invalidate();
    }

    void setDirection(int dx, int dy) {
        boolean wasIdle = dirX == 0 && dirY == 0;
        dirX = dx;
        dirY = dy;
        if (dx == 0 && dy == 0) { running = false; return; }
        showCursor();
        if (wasIdle) heldSince = SystemClock.uptimeMillis();
        if (!running) {
            running = true;
            lastFrame = 0;
            step(10 * dp); // a short press moves a small, precise step
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override public void doFrame(long nanos) {
        if (!running) return;
        if (lastFrame != 0) {
            float seconds = Math.min(0.05f, (nanos - lastFrame) / 1e9f);
            float held = Math.min(1f, (SystemClock.uptimeMillis() - heldSince) / 1200f);
            step((140 + 560 * held) * dp * seconds);
        }
        lastFrame = nanos;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void step(float distance) {
        x = Math.max(0, Math.min(getWidth() - 1, x + dirX * distance));
        y = Math.max(0, Math.min(getHeight() - 1, y + dirY * distance));
        float edge = 24 * dp;
        if (dirY < 0 && y < edge) scroll(distance);
        if (dirY > 0 && y > getHeight() - edge) scroll(-distance);
        send(MotionEvent.ACTION_HOVER_MOVE, 0);
        invalidate();
    }

    void scroll(float pixels) { send(MotionEvent.ACTION_SCROLL, pixels / (32 * dp)); }

    /** Presses where the pointer is. */
    void click() {
        showCursor();
        press(x, y);
    }

    /** Presses a given place; also used without the pointer being visible. */
    void press(float x, float y) {
        if (target == null || pressed) return;
        pressed = true;
        final View view = target;
        final long down = SystemClock.uptimeMillis();
        touch(view, x, y, down, down, MotionEvent.ACTION_DOWN);
        postDelayed(() -> {
            touch(view, x, y, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP);
            pressed = false;
            invalidate();
        }, 70);
        invalidate();
    }

    private static void touch(View view, float x, float y, long down, long now, int action) {
        MotionEvent event = MotionEvent.obtain(down, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    private void send(int action, float verticalScroll) {
        if (target == null) return;
        MotionEvent.PointerProperties[] pointer = { new MotionEvent.PointerProperties() };
        pointer[0].id = 0;
        pointer[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords[] at = { new MotionEvent.PointerCoords() };
        at[0].x = x;
        at[0].y = y;
        at[0].setAxisValue(MotionEvent.AXIS_VSCROLL, verticalScroll);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, 1, pointer, at,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        target.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!visible) return;
        float radius = (pressed ? 9 : 12) * dp;
        canvas.drawCircle(x, y, radius, fill);
        canvas.drawCircle(x, y, radius, ring);
    }
}
