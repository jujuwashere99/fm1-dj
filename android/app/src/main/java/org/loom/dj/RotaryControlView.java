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

final class RotaryControlView extends View {
    interface OnValueChangeListener {
        void onValueChanged(int value);
    }

    interface ValueFormatter {
        String format(int value);
    }

    private static final int NO_POINTER = -1;
    private static int activeInteractions;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private String label = "";
    private int minimum;
    private int maximum = 100;
    private int value = 50;
    private int startValue;
    private int activePointerId = NO_POINTER;
    private float startY;
    private OnValueChangeListener listener;
    private ValueFormatter formatter = Integer::toString;

    RotaryControlView(Context context) {
        super(context);
        setMinimumHeight(dp(48));
        setFocusable(true);
        setClickable(true);
    }

    void setLabel(String value) {
        label = value == null ? "" : value;
        updateContentDescription();
        invalidate();
    }

    void setRange(int min, int max) {
        minimum = min;
        maximum = Math.max(min, max);
        setValue(value);
    }

    void setValue(int next) {
        value = Math.max(minimum, Math.min(maximum, next));
        updateContentDescription();
        invalidate();
    }

    void setValueFormatter(ValueFormatter valueFormatter) {
        formatter = valueFormatter == null ? Integer::toString : valueFormatter;
        updateContentDescription();
        invalidate();
    }

    void setOnValueChangeListener(OnValueChangeListener valueListener) {
        listener = valueListener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(108), widthMeasureSpec),
                resolveSize(dp(48), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        float centerX = width / 2f;
        float centerY = height * 0.5f;
        float radius = Math.min(width * 0.32f, height * 0.23f);
        float stroke = dp(3);
        float fraction = maximum == minimum ? 0f
                : (value - minimum) / (float) (maximum - minimum);

        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(8));
        paint.setFakeBoldText(true);
        paint.setColor(0xFFB7C7D6);
        canvas.drawText(label, centerX, dp(9), paint);

        paint.setFakeBoldText(false);
        paint.setColor(0xFF273541);
        canvas.drawCircle(centerX, centerY, radius + dp(2), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        arcBounds.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
        paint.setColor(0xFF536574);
        canvas.drawArc(arcBounds, 135, 270, false, paint);
        paint.setColor(0xFF73D3C4);
        canvas.drawArc(arcBounds, 135, 270 * fraction, false, paint);
        paint.setStyle(Paint.Style.FILL);

        double angle = Math.toRadians(135 + 270 * fraction);
        float pointerX = centerX + (float) Math.cos(angle) * radius * 0.68f;
        float pointerY = centerY + (float) Math.sin(angle) * radius * 0.68f;
        paint.setColor(0xFFFFFFFF);
        paint.setStrokeWidth(dp(3));
        canvas.drawLine(centerX, centerY, pointerX, pointerY, paint);
        canvas.drawCircle(centerX, centerY, dp(3), paint);

        paint.setTextSize(dp(8));
        paint.setColor(0xFFFFFFFF);
        canvas.drawText(formatter.format(value), centerX, height - dp(2), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginInteraction(event.getPointerId(0), event.getY(0));
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (activePointerId == NO_POINTER) {
                    int index = event.getActionIndex();
                    beginInteraction(event.getPointerId(index), event.getY(index));
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (activePointerId != NO_POINTER) {
                    int index = event.findPointerIndex(activePointerId);
                    if (index >= 0) {
                        int range = maximum - minimum;
                        int delta = Math.round((startY - event.getY(index))
                                * range / (float) dp(110));
                        int next = Math.max(minimum, Math.min(maximum, startValue + delta));
                        if (next != value) {
                            value = next;
                            updateContentDescription();
                            invalidate();
                            if (listener != null)
                                listener.onValueChanged(value);
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == activePointerId)
                    endInteraction();
                return true;
            case MotionEvent.ACTION_UP:
                endInteraction();
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                endInteraction();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        endInteraction();
        super.onDetachedFromWindow();
    }

    private void beginInteraction(int pointerId, float y) {
        if (activePointerId != NO_POINTER)
            return;
        activePointerId = pointerId;
        startY = y;
        startValue = value;
        activeInteractions++;
        if (getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void endInteraction() {
        if (activePointerId == NO_POINTER)
            return;
        activePointerId = NO_POINTER;
        activeInteractions = Math.max(0, activeInteractions - 1);
        if (activeInteractions == 0 && getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(false);
    }

    private void updateContentDescription() {
        setContentDescription(label + ", " + formatter.format(value));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
