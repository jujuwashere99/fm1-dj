/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.IOException;

/** Estimates structural cues from the full-track peak envelope and beat grid. */
final class AutoCueAnalyzer {
    private AutoCueAnalyzer() { }

    static long[] find(int[] waveform, BeatGrid grid) throws IOException {
        int beats = grid.beatFrames.length;
        if (beats < 32 || grid.durationFrames <= 0 || waveform.length == 0)
            throw new IOException("Track is too short for automatic break and drop detection.");
        double[] energy = new double[beats - 1];
        double highest = 0;
        for (int i = 0; i < energy.length; i++) {
            long start = grid.beatFrames[i];
            long end = grid.beatFrames[i + 1];
            int first = (int) Math.min(waveform.length - 1L,
                    start * (double) waveform.length / grid.durationFrames);
            int last = (int) Math.min(waveform.length,
                    Math.max(first + 1, Math.ceil(end * (double) waveform.length / grid.durationFrames)));
            double sum = 0;
            for (int j = first; j < last; j++)
                sum += waveform[j] * waveform[j];
            energy[i] = Math.sqrt(sum / (last - first));
            highest = Math.max(highest, energy[i]);
        }
        if (highest < 4)
            throw new IOException("Track is too quiet for automatic cue detection.");
        int intro = 0;
        while (intro < energy.length && energy[intro] < highest * 0.08)
            intro++;
        if (intro >= energy.length - 24)
            throw new IOException("Could not identify an audible intro.");
        for (int start = intro + 8; start + 16 <= energy.length; start++) {
            double previous = mean(energy, start - 8, start);
            double quiet = mean(energy, start, start + 8);
            if (previous < highest * 0.15 || quiet > previous * 0.55
                    || mean(energy, start - 4, start) < previous * 0.75
                    || mean(energy, start, start + 4) > previous * 0.55
                    || energy[start - 1] < previous * 0.55
                    || energy[start] > previous * 0.55)
                continue;
            for (int drop = start + 8; drop + 8 <= energy.length && drop <= start + 64; drop++) {
                double buildup = mean(energy, drop - 4, drop);
                double after = mean(energy, drop, drop + 8);
                if (buildup <= previous * 0.65 && after >= previous * 0.7
                        && mean(energy, drop, drop + 4) >= previous * 0.7
                        && energy[drop - 1] <= previous * 0.65
                        && energy[drop] >= previous * 0.7
                        && after >= Math.max(quiet, buildup) * 1.7) {
                    return new long[] {milliseconds(grid, intro), milliseconds(grid, start),
                            milliseconds(grid, drop)};
                }
            }
        }
        throw new IOException("No clear first break and following drop found; review manually.");
    }

    private static double mean(double[] values, int start, int end) {
        double total = 0;
        for (int i = start; i < end; i++)
            total += values[i];
        return total / (end - start);
    }

    private static long milliseconds(BeatGrid grid, int beat) {
        return Math.round(grid.beatFrames[beat] * 1000.0 / grid.sampleRate);
    }
}
