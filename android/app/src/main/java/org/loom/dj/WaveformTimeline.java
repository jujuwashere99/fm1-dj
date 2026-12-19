/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class WaveformTimeline {
    private WaveformTimeline() {}

    static double timeAt(double fraction, double position, double duration,
            double window, boolean overview) {
        double span = overview ? Math.max(1.0, duration) : Math.max(1.0, window);
        return position + (fraction - 0.5) * span;
    }

    static double fractionAt(double time, double position, double duration,
            double window, boolean overview) {
        double span = overview ? Math.max(1.0, duration) : Math.max(1.0, window);
        return 0.5 + (time - position) / span;
    }

    static double trackFractionAt(double time, double duration) {
        return duration > 0 ? 1.0 - Math.max(0, Math.min(1, time / duration)) : 1.0;
    }

    static double trackTimeAt(double fraction, double duration) {
        return (1.0 - Math.max(0, Math.min(1, fraction))) * Math.max(0, duration);
    }
}
