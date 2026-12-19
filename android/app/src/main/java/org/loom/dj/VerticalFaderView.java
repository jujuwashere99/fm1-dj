/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** A mixer-style vertical channel fader with a 0-127 range and a unity mark. */
final class VerticalFaderView extends View {
    interface Listener {
        void onValueChanged(int value);
    }

    private static final int MAX = 127;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int value = MAX;
    private Listener listener;

    VerticalFaderView(Context context) {
        super(context);
        setClickable(true);
    }

    void setValue(int next) {
        int bounded = Math.max(0, Math.min(MAX, next));
        if (bounded == value)
            return;
        value = bounded;
        invalidate();
    }

    void setListener(Listener next) {
        listener = next;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float cx = width / 2f;
        float capHeight = dp(22);
        float top = capHeight / 2f;
        float bottom = height - capHeight / 2f;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        rect.set(cx - dp(2), top, cx + dp(2), bottom);
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);
        paint.setColor(0xFF6A7078);
        paint.setStrokeWidth(dp(1));
        for (int i = 0; i <= 10; i++) {
            float y = top + (bottom - top) * i / 10f;
            float half = i % 5 == 0 ? dp(9) : dp(5);
            canvas.drawLine(cx - half - dp(4), y, cx - dp(4), y, paint);
            canvas.drawLine(cx + dp(4), y, cx + half + dp(4), y, paint);
        }

        float y = bottom - (bottom - top) * value / MAX;
        rect.set(cx - dp(15), y - capHeight / 2f, cx + dp(15), y + capHeight / 2f);
        paint.setColor(0xFF1C1E22);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        paint.setColor(0xFFE8E8E8);
        canvas.drawRect(cx - dp(15) + dp(2), y - dp(1), cx + dp(15) - dp(2), y + dp(1), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN)
            getParent().requestDisallowInterceptTouchEvent(true);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            float capHeight = dp(22);
            float top = capHeight / 2f;
            float bottom = getHeight() - capHeight / 2f;
            float fraction = (bottom - event.getY()) / Math.max(1f, bottom - top);
            int next = Math.max(0, Math.min(MAX, Math.round(fraction * MAX)));
            if (next != value) {
                value = next;
                invalidate();
                if (listener != null)
                    listener.onValueChanged(next);
            }
            return true;
        }
        return action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
    }

    private int dp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }
}
