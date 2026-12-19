/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class TempoSync {
    static final class Match {
        final int tempo;
        final double fineRate;
        final boolean withinRange;

        Match(int tempo, double fineRate, boolean withinRange) {
            this.tempo = tempo;
            this.fineRate = fineRate;
            this.withinRange = withinRange;
        }
    }

    static final double RANGE = 0.16;

    private TempoSync() { }

    static Match match(double referenceBpm, double trackBpm) {
        if (!isPositiveFinite(referenceBpm) || !isPositiveFinite(trackBpm))
            throw new IllegalArgumentException("Both BPM values must be finite and positive.");
        double desiredRate = referenceBpm / trackBpm;
        int tempo = desiredRate <= 1
                ? 64 - (int) Math.round((1 - desiredRate) * 64 / RANGE)
                : 64 + (int) Math.round((desiredRate - 1) * 63 / RANGE);
        int boundedTempo = Math.max(0, Math.min(127, tempo));
        boolean withinRange = tempo == boundedTempo;
        double fineRate = withinRange ? desiredRate / rateForTempo(boundedTempo) : 1;
        return new Match(boundedTempo, fineRate, withinRange);
    }

    static double rateForTempo(int tempo) {
        int boundedTempo = Math.max(0, Math.min(127, tempo));
        return boundedTempo <= 64
                ? 1 - (64 - boundedTempo) * (RANGE / 64)
                : 1 + (boundedTempo - 64) * (RANGE / 63);
    }

    static double adjustBpmByEncoderSteps(double currentBpm, double trackBpm, int steps) {
        if (!isPositiveFinite(currentBpm) || !isPositiveFinite(trackBpm))
            throw new IllegalArgumentException("Both BPM values must be finite and positive.");
        double minimum = trackBpm * (1 - RANGE);
        double maximum = trackBpm * (1 + RANGE);
        return Math.max(minimum, Math.min(maximum, currentBpm + steps * 0.1));
    }

    private static boolean isPositiveFinite(double value) {
        return value > 0 && !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
