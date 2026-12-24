package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Two-handle trim bar; shows a waveform when peaks are set. */
@SuppressLint("ViewConstructor")
final class XRangeBar extends View {

    interface Listener {
        void onRange(long startMs, long endMs, long seekMs);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long total;
    private final long minimum;
    private final int accent;
    private final Listener listener;
    private float[] peaks;
    long start;
    long end;
    private long position;
    private int dragging;

    XRangeBar(Context context, long total, long start, long end, int accent, Listener listener) {
        super(context);
        this.total = Math.max(1, total);
        this.minimum = Math.min(1000, this.total);
        this.start = Math.max(0, Math.min(start, this.total - minimum));
        this.end = Math.max(this.start + minimum, Math.min(end, this.total));
        this.accent = accent;
        this.listener = listener;
    }

    void setPeaks(float[] value) {
        peaks = value;
        invalidate();
    }

    void setPosition(long value) {
        position = value;
        invalidate();
    }

    private float x(long ms) {
        return dp(12) + (getWidth() - dp(24)) * (ms / (float) total);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float middle = getHeight() / 2f;
        int bars = peaks != null ? peaks.length : 60;
        float step = (getWidth() - dp(24)) / (float) bars;
        for (int i = 0; i < bars; i++) {
            float left = dp(12) + i * step;
            float half = peaks != null ? Math.max(dp(2), peaks[i] * (middle - dp(6))) : dp(10);
            boolean inside = left >= x(start) && left <= x(end);
            paint.setColor(inside ? accent : 0x40ffffff);
            canvas.drawRect(left, middle - half, left + Math.max(1, step * 0.65f), middle + half, paint);
        }
        paint.setColor(0xffffffff);
        for (long handle : new long[]{start, end}) {
            canvas.drawRoundRect(x(handle) - dp(3), dp(2), x(handle) + dp(3), getHeight() - dp(2), dp(3), dp(3), paint);
        }
        if (position > start && position < end) {
            canvas.drawRect(x(position), dp(6), x(position) + dp(2), getHeight() - dp(6), paint);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        long ms = (long) ((event.getX() - dp(12)) / Math.max(1, getWidth() - dp(24)) * total);
        ms = Math.max(0, Math.min(total, ms));
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            dragging = Math.abs(ms - start) <= Math.abs(ms - end) ? 1 : 2;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (dragging == 1) {
                start = Math.min(ms, end - minimum);
            } else {
                end = Math.max(ms, start + minimum);
            }
            listener.onRange(start, end, dragging == 1 ? start : Math.max(start, end - 1500));
            invalidate();
        }
        return true;
    }
}
