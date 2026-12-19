package org.loom.dj;

final class NudgeControl {
    private static final double BEND = 0.04;
    private static final int RAMP_MS = 15;
    private double target;
    private double current;
    private double step;

    void start(int direction, int sampleRate) {
        if (sampleRate <= 0)
            throw new IllegalArgumentException("Invalid sample rate.");
        step = BEND / Math.max(1, sampleRate * (long) RAMP_MS / 1000);
        target = Integer.signum(direction) * BEND;
    }

    void cancel() {
        target = 0;
    }

    boolean active() {
        return target != 0 || current != 0;
    }

    double nextMultiplier() {
        if (current < target)
            current = Math.min(target, current + step);
        else if (current > target)
            current = Math.max(target, current - step);
        return 1.0 + current;
    }
}
