package org.loom.dj;

final class NudgeControl {
    static final int DURATION_MS = 30;
    private static final double BEND = 0.005;
    private int remainingFrames;
    private int direction;

    void start(int direction, int sampleRate) {
        this.direction = Integer.signum(direction);
        remainingFrames = this.direction == 0 ? 0 : (int) (sampleRate * (long) DURATION_MS / 1000);
    }

    void cancel() {
        remainingFrames = 0;
    }

    boolean active() {
        return remainingFrames > 0;
    }

    double nextMultiplier() {
        if (!active())
            return 1.0;
        remainingFrames--;
        return 1.0 + direction * BEND;
    }
}
