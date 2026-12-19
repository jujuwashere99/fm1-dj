/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

final class BeatGrid {
    enum Mode {
        FIXED,
        DYNAMIC
    }

    static final class WarpMarker {
        final long beatIndex;
        final long sampleFrame;

        WarpMarker(long beatIndex, long sampleFrame) {
            this.beatIndex = beatIndex;
            this.sampleFrame = sampleFrame;
        }
    }

    final Mode mode;
    final int sampleRate;
    final double bpm;
    final double samplesPerBeat;
    final long phaseFrame;
    final long downbeatFrame;
    final long durationFrames;
    final double tempoConfidence;
    final double downbeatConfidence;
    final long[] beatFrames;
    final WarpMarker[] warpMarkers;

    BeatGrid(Mode mode, int sampleRate, double bpm, double samplesPerBeat,
            long phaseFrame, long downbeatFrame, long durationFrames,
            double tempoConfidence, double downbeatConfidence,
            long[] beatFrames, WarpMarker[] warpMarkers) {
        this.mode = mode;
        this.sampleRate = sampleRate;
        this.bpm = bpm;
        this.samplesPerBeat = samplesPerBeat;
        this.phaseFrame = phaseFrame;
        this.downbeatFrame = downbeatFrame;
        this.durationFrames = durationFrames;
        this.tempoConfidence = tempoConfidence;
        this.downbeatConfidence = downbeatConfidence;
        this.beatFrames = beatFrames.clone();
        this.warpMarkers = warpMarkers.clone();
    }

    long frameForBeat(double beatIndex) {
        if (Double.isNaN(beatIndex) || Double.isInfinite(beatIndex))
            throw new IllegalArgumentException("Beat index must be finite.");
        if (mode == Mode.DYNAMIC && warpMarkers.length >= 2) {
            WarpMarker first = warpMarkers[0];
            WarpMarker last = warpMarkers[warpMarkers.length - 1];
            if (beatIndex < first.beatIndex)
                return interpolate(first, warpMarkers[1], beatIndex);
            if (beatIndex > last.beatIndex)
                return interpolate(warpMarkers[warpMarkers.length - 2], last, beatIndex);
            for (int i = 1; i < warpMarkers.length; i++) {
                if (beatIndex <= warpMarkers[i].beatIndex)
                    return interpolate(warpMarkers[i - 1], warpMarkers[i], beatIndex);
            }
        }
        return roundedFrame(phaseFrame + beatIndex * samplesPerBeat);
    }

    boolean hasDynamicWarpMarkers() {
        return mode == Mode.DYNAMIC && warpMarkers.length > 2;
    }

    double rateMultiplierAtFrame(long sampleFrame) {
        if (!hasDynamicWarpMarkers())
            return 1;
        int right = 1;
        while (right < warpMarkers.length - 1
                && sampleFrame > warpMarkers[right].sampleFrame)
            right++;
        WarpMarker leftMarker = warpMarkers[right - 1];
        WarpMarker rightMarker = warpMarkers[right];
        long beatSpan = rightMarker.beatIndex - leftMarker.beatIndex;
        long frameSpan = rightMarker.sampleFrame - leftMarker.sampleFrame;
        if (beatSpan <= 0 || frameSpan <= 0)
            return 1;
        double localSamplesPerBeat = frameSpan / (double) beatSpan;
        return Math.max(0.72, Math.min(1.28, localSamplesPerBeat / samplesPerBeat));
    }

    private static long interpolate(WarpMarker left, WarpMarker right, double beatIndex) {
        long beatSpan = right.beatIndex - left.beatIndex;
        if (beatSpan <= 0)
            return left.sampleFrame;
        double fraction = (beatIndex - left.beatIndex) / beatSpan;
        return roundedFrame(left.sampleFrame + fraction * (right.sampleFrame - left.sampleFrame));
    }

    private static long roundedFrame(double frame) {
        if (frame >= Long.MAX_VALUE)
            return Long.MAX_VALUE;
        if (frame <= Long.MIN_VALUE)
            return Long.MIN_VALUE;
        return Math.round(frame);
    }
}
