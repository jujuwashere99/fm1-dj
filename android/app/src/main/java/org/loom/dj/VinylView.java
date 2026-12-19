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

final class VinylView extends View {
    interface TouchListener {
        void onScratch(double speed, boolean touching);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean spinning;
    private boolean jogActive;
    private int jogDirection;
    private double jogSpeed = 1;
    private float lastTouchAngle;
    private long lastTouchTime;
    private double filteredTouchSpeed;
    private TouchListener touchListener;

    VinylView(Context context) {
        super(context);
    }

    void setSpinning(boolean value) {
        if (spinning == value)
            return;
        spinning = value;
        invalidate();
    }

    void setJog(int direction, double speed) {
        jogActive = direction != 0;
        jogDirection = Integer.compare(direction, 0);
        jogSpeed = Math.abs(speed);
        invalidate();
    }

    void setTouchListener(TouchListener listener) {
        touchListener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(cx, cy) - dp(3);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF080A0D);
        canvas.drawCircle(cx, cy, radius, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        for (int i = 0; i < 9; i++) {
            paint.setColor(i % 2 == 0 ? 0xFF262C33 : 0xFF171C22);
            canvas.drawCircle(cx, cy, radius * (0.44f + i * 0.055f), paint);
        }

        float degreesPerSecond = jogActive
                ? (float) (jogDirection * jogSpeed * 198) : spinning ? 198 : 0;
        float angle = degreesPerSecond == 0 ? 0
                : (SystemClock.elapsedRealtime() * degreesPerSecond / 1000f) % 360f;
        canvas.save();
        canvas.rotate(angle, cx, cy);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF71D9C8);
        canvas.drawCircle(cx, cy, radius * 0.34f, paint);
        paint.setColor(0xFF101820);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(radius * 0.24f);
        paint.setFakeBoldText(true);
        canvas.drawText("klepto", cx, cy + radius * 0.08f, paint);
        paint.setFakeBoldText(false);
        paint.setColor(0xFF080A0D);
        canvas.drawCircle(cx, cy, radius * 0.045f, paint);
        canvas.restore();

        if (spinning || jogActive)
            postInvalidateDelayed(16);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX() - getWidth() / 2f;
        float y = event.getY() - getHeight() / 2f;
        float angle = (float) Math.toDegrees(Math.atan2(y, x));
        long now = SystemClock.elapsedRealtime();
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            lastTouchAngle = angle;
            lastTouchTime = now;
            filteredTouchSpeed = 0.02;
            if (touchListener != null)
                touchListener.onScratch(filteredTouchSpeed, true);
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float delta = angle - lastTouchAngle;
            if (delta > 180)
                delta -= 360;
            else if (delta < -180)
                delta += 360;
            long elapsed = Math.max(1, now - lastTouchTime);
            double measured = delta * 1000.0 / elapsed / 198.0;
            measured = Math.max(-2.5, Math.min(2.5, measured));
            filteredTouchSpeed = filteredTouchSpeed * 0.3 + measured * 0.7;
            if (Math.abs(filteredTouchSpeed) < 0.025 && Math.abs(measured) < 0.025)
                filteredTouchSpeed = Math.copySign(0.025, filteredTouchSpeed == 0 ? 1 : filteredTouchSpeed);
            lastTouchAngle = angle;
            lastTouchTime = now;
            if (touchListener != null)
                touchListener.onScratch(filteredTouchSpeed, true);
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (touchListener != null)
                touchListener.onScratch(0, false);
            performClick();
            return true;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
