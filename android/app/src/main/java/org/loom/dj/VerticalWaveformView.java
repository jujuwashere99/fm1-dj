/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;

final class VerticalWaveformView extends View {
    interface SeekListener {
        void seekTo(int position);
    }

    static final int[] CUE_COLORS = {0xFF42D99A, 0xFFE95DAA, 0xFF46C7ED, 0xFF9276E5, 0xFFFFB85B};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean overview;
    private final int waveformColor;
    private int[] waveform = new int[0];
    private long[] cues = new long[0];
    private int durationMs;
    private int positionMs;
    private long updatedAt;
    private double windowMs = 2000;
    private float playbackRate = 1;
    private boolean playing;
    private SeekListener seekListener;

    VerticalWaveformView(Context context, boolean overview, int waveformColor) {
        super(context);
        this.overview = overview;
        this.waveformColor = waveformColor;
        setContentDescription(overview ? "Track overview, tap to seek" : "Scrolling track waveform");
    }

    void setWaveform(int[] values, int duration) {
        waveform = values == null ? new int[0] : values;
        durationMs = Math.max(0, duration);
        invalidate();
    }

    void setCuePositions(long[] values) {
        cues = values == null ? new long[0] : Arrays.copyOf(values, values.length);
        invalidate();
    }

    void setPlayback(int position, boolean isPlaying, float rate, double window) {
        positionMs = Math.max(0, Math.min(durationMs, position));
        playing = isPlaying;
        playbackRate = Math.max(0, Math.min(3, rate));
        windowMs = Math.max(1, window);
        updatedAt = SystemClock.elapsedRealtime();
        invalidate();
    }

    int currentPositionMs() {
        double position = positionMs;
        if (playing)
            position += (SystemClock.elapsedRealtime() - updatedAt) * playbackRate;
        return (int) Math.max(0, Math.min(durationMs, position));
    }

    void setSeekListener(SeekListener listener) {
        seekListener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float fullWidth = getWidth();
        float width = overview ? fullWidth * 0.7f : fullWidth;
        float height = getHeight();
        double position = currentPositionMs();
        canvas.drawColor(overview ? 0xFF102331 : 0xFF070C12);
        paint.setColor(0xFF293843);
        paint.setStrokeWidth(1);
        canvas.drawLine(width / 2f, 0, width / 2f, height, paint);
        if (durationMs > 0 && waveform.length > 0 && height > 0) {
            int rows = Math.max(1, (int) height);
            paint.setColor(waveformColor);
            for (int y = 0; y < rows; y++) {
                double a = WaveformTimeline.timeAt(y / height, position, durationMs, windowMs, overview);
                double b = WaveformTimeline.timeAt((y + 1) / height, position, durationMs, windowMs, overview);
                double lo = Math.max(0, Math.min(a, b));
                double hi = Math.min(durationMs, Math.max(a, b));
                if (hi < 0 || lo > durationMs || lo > hi)
                    continue;
                int first = Math.max(0, Math.min(waveform.length - 1,
                        (int) (lo * waveform.length / durationMs)));
                int last = Math.max(first + 1, Math.min(waveform.length,
                        (int) Math.ceil(hi * waveform.length / durationMs)));
                int peak = 0;
                for (int i = first; i < last; i++)
                    peak = Math.max(peak, waveform[i]);
                float half = Math.max(0.5f, (width * 0.46f) * peak / 127f);
                canvas.drawLine(width / 2f - half, y, width / 2f + half, y, paint);
            }
        }
        for (int i = 0; i < cues.length; i++) {
            if (cues[i] < 0 || durationMs <= 0)
                continue;
            paint.setColor(CUE_COLORS[i % CUE_COLORS.length]);
            paint.setStrokeWidth(Math.max(2, getResources().getDisplayMetrics().density));
            if (overview) {
                float markerY = (float) (WaveformTimeline.trackFractionAt(cues[i], durationMs) * height);
                canvas.drawLine(width, markerY, fullWidth, markerY, paint);
            }
            double fraction = WaveformTimeline.fractionAt(cues[i], position, durationMs, windowMs, overview);
            if (fraction < 0 || fraction > 1)
                continue;
            float y = (float) (fraction * height);
            canvas.drawLine(0, y, width, y, paint);
        }
        float playhead = height / 2f;
        paint.setColor(0xFFFFD16A);
        paint.setStrokeWidth(Math.max(2, getResources().getDisplayMetrics().density));
        canvas.drawLine(0, playhead, width, playhead, paint);
        if (overview && durationMs > 0) {
            float markerY = (float) (WaveformTimeline.trackFractionAt(position, durationMs) * height);
            canvas.drawLine(width, markerY, fullWidth, markerY, paint);
        }
        if (playing)
            postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (seekListener == null)
            return false;
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            double fraction = Math.max(0, Math.min(1, event.getY() / Math.max(1, getHeight())));
            double time = overview && event.getX() >= getWidth() * 0.7f
                    ? WaveformTimeline.trackTimeAt(fraction, durationMs)
                    : WaveformTimeline.timeAt(fraction, currentPositionMs(), durationMs, windowMs, overview);
            int normalized = durationMs > 0
                    ? (int) Math.round(Math.max(0, Math.min(1, time / durationMs)) * 1000) : 0;
            seekListener.seekTo(normalized);
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
