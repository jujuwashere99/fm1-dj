/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;

final class WaveformView extends View {
    interface SeekListener {
        void seekTo(int position);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveformPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect waveformSource = new Rect();
    private final RectF waveformDestination = new RectF();
    private int[] waveform = new int[0];
    private Bitmap waveformBitmap;
    private long[] cuePositions = new long[0];
    private SeekListener seekListener;
    private int durationMs;
    private int positionMs;
    private long positionUpdatedAt;
    private double windowLengthMs = 2000;
    private float playbackRate = 1;
    private boolean playing;

    WaveformView(Context context) {
        super(context);
        setMinimumHeight(dp(64));
    }

    void setWaveform(int[] values, int duration) {
        int[] nextWaveform = values == null ? new int[0] : values;
        if (waveform != nextWaveform) {
            waveform = nextWaveform;
            rebuildWaveformBitmap();
        }
        durationMs = Math.max(0, duration);
        invalidate();
    }

    void setCuePositions(long[] values) {
        cuePositions = values == null ? new long[0] : Arrays.copyOf(values, values.length);
        invalidate();
    }

    void setPlayback(int position, boolean isPlaying, float rate, double windowLength) {
        positionMs = Math.max(0, Math.min(durationMs, position));
        playing = isPlaying;
        playbackRate = Math.max(0, Math.min(3, rate));
        windowLengthMs = Math.max(1, windowLength);
        positionUpdatedAt = SystemClock.elapsedRealtime();
        invalidate();
    }

    int currentPositionMs() {
        return (int) estimatedPositionMs();
    }

    void setSeekListener(SeekListener listener) {
        seekListener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float mid = getHeight() / 2f;
        paint.setColor(0xFF243140);
        canvas.drawRect(0, mid - 1, width, mid + 1, paint);

        double center = estimatedPositionMs();
        double windowLengthMs = durationMs > 0 ? durationMs : this.windowLengthMs;
        double windowStart = durationMs > 0 ? 0 : center - windowLengthMs / 2.0;
        double windowEnd = windowStart + windowLengthMs;
        if (waveformBitmap != null && durationMs > 0) {
            double visibleStart = Math.max(0, windowStart);
            double visibleEnd = Math.min(durationMs, windowEnd);
            if (visibleEnd > visibleStart) {
                int bitmapWidth = waveformBitmap.getWidth();
                int sourceLeft = Math.max(0,
                        Math.min(bitmapWidth - 1, (int) (visibleStart * bitmapWidth / durationMs)));
                int sourceRight = Math.max(sourceLeft + 1,
                        Math.min(bitmapWidth,
                                (int) Math.ceil(visibleEnd * bitmapWidth / durationMs)));
                float destinationLeft = (float) ((visibleStart - windowStart) * width / windowLengthMs);
                float destinationRight = (float) ((visibleEnd - windowStart) * width / windowLengthMs);
                waveformSource.set(sourceLeft, 0, sourceRight, waveformBitmap.getHeight());
                waveformDestination.set(destinationLeft, 0, destinationRight, getHeight());
                canvas.drawBitmap(waveformBitmap, waveformSource, waveformDestination, waveformPaint);
            }
        }

        paint.setTextSize(dp(10));
        paint.setFakeBoldText(true);
        for (int i = 0; i < cuePositions.length; i++) {
            long cue = cuePositions[i];
            double marker = (cue - windowStart) / windowLengthMs;
            if (cue < 0 || marker < 0 || marker > 1)
                continue;
            float x = (float) (width * marker);
            paint.setColor(0xFFFFC857);
            canvas.drawRect(x - dp(1), dp(10), x + dp(1), getHeight(), paint);
            float labelX = Math.max(0, Math.min(width - dp(18), x + dp(3)));
            canvas.drawText("C" + (i + 1), labelX, dp(9), paint);
        }
        paint.setFakeBoldText(false);
        float marker = durationMs > 0 ? (float) (width * center / durationMs) : width / 2f;
        if (durationMs > 0) {
            paint.setColor(0x66000000);
            canvas.drawRect(0, 0, marker, getHeight(), paint);
        }
        paint.setColor(0xFFFFC857);
        canvas.drawRect(marker - dp(1), 0, marker + dp(1), getHeight(), paint);
        if (playing)
            postInvalidateOnAnimation();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        rebuildWaveformBitmap();
    }

    private void rebuildWaveformBitmap() {
        if (waveformBitmap != null) {
            waveformBitmap.recycle();
            waveformBitmap = null;
        }
        if (waveform.length == 0 || getWidth() <= 0 || getHeight() <= 0)
            return;

        int bitmapWidth = Math.min(waveform.length, getWidth());
        Bitmap bitmap = Bitmap.createBitmap(bitmapWidth, getHeight(), Bitmap.Config.ARGB_8888);
        Canvas bitmapCanvas = new Canvas(bitmap);
        Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        barPaint.setColor(0xFF62D6C8);
        float mid = getHeight() / 2f;
        for (int x = 0; x < bitmapWidth; x++) {
            int first = x * waveform.length / bitmapWidth;
            int last = Math.max(first + 1, (x + 1) * waveform.length / bitmapWidth);
            int peak = 0;
            for (int i = first; i < Math.min(waveform.length, last); i++)
                peak = Math.max(peak, waveform[i]);
            float height = Math.max(dp(2), (peak / 127f) * (getHeight() * 0.78f));
            bitmapCanvas.drawRect(x, mid - height / 2f, x + 1, mid + height / 2f, barPaint);
        }
        waveformBitmap = bitmap;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (seekListener == null)
            return false;
        if (event.getAction() == MotionEvent.ACTION_UP) {
            int value = Math.max(0, Math.min(1000, Math.round(event.getX() * 1000f / Math.max(1, getWidth()))));
            seekListener.seekTo(value);
            return true;
        }
        return true;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private double estimatedPositionMs() {
        double position = positionMs;
        if (playing)
            position += (SystemClock.elapsedRealtime() - positionUpdatedAt) * playbackRate;
        return Math.max(0, Math.min(durationMs, position));
    }
}
