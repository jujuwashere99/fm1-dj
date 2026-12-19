/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

final class LevelMeterView extends View {
    private static final int GREEN = 0xFF55D891;
    private static final int ORANGE = 0xFFFFB44D;
    private static final int RED = 0xFFFF5263;
    private static final int EMPTY = 0xFF263742;
    private static final int SEGMENTS = 18;
    private static final int ORANGE_START = 12;
    private static final int RED_START = 17;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF segment = new RectF();
    private int level;
    private String deckLabel;
    private boolean meterEnabled;

    LevelMeterView(Context context, String deckLabel) {
        super(context);
        this.deckLabel = deckLabel;
        setMinimumHeight(dp(64));
        setFocusable(true);
        setClickable(true);
        setContentDescription(deckLabel + " audio level meter. Tap to enable playback metering.");
    }

    void setLevel(int value) {
        int next = Math.max(0, Math.min(127, value));
        if (next == level)
            return;
        level = next;
        postInvalidateOnAnimation();
    }

    int getLevel() {
        return level;
    }

    void setMeterEnabled(boolean enabled) {
        if (meterEnabled == enabled)
            return;
        meterEnabled = enabled;
        setContentDescription(deckLabel + " audio level meter. "
                + (enabled ? "Live playback metering enabled." : "Tap to enable playback metering."));
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(44), widthMeasureSpec),
                resolveSize(dp(64), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        paint.setColor(0xFFB7C7D6);
        paint.setTextSize(dp(9));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        canvas.drawText(meterEnabled ? "LIVE" : "TAP", width / 2f, dp(9), paint);

        float sideInset = dp(7);
        float top = dp(14);
        float bottom = height - dp(3);
        float gap = dp(2);
        float segmentHeight = (bottom - top - gap * (SEGMENTS - 1)) / SEGMENTS;
        int activeSegments = (level * SEGMENTS + 126) / 127;
        for (int i = 0; i < SEGMENTS; i++) {
            float y = bottom - (i + 1) * segmentHeight - i * gap;
            segment.set(sideInset, y, width - sideInset, y + segmentHeight);
            int zoneColor = i >= RED_START ? RED : i >= ORANGE_START ? ORANGE : GREEN;
            paint.setColor(i < activeSegments ? zoneColor : EMPTY);
            canvas.drawRoundRect(segment, dp(2), dp(2), paint);
        }
        paint.setFakeBoldText(false);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
