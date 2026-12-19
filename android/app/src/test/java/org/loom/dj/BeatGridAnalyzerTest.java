/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BeatGridAnalyzerTest {
    private static final int SAMPLE_RATE = 16_000;

    @Test
    public void fixedGridFindsTempoPhaseAndFourBeatDownbeatFromSpectralFlux() {
        BeatGridAnalyzer analyzer = analyzePulseTrack(120, 120, 20, 0);

        BeatGrid grid = analyzer.analyze(SAMPLE_RATE * 60L * 10, BeatGrid.Mode.FIXED);

        assertTrue("expected a confident beat grid", grid != null);
        assertEquals(120, grid.bpm, 1.5);
        assertEquals(0, grid.warpMarkers.length);
        assertTrue("expected a detected bar-one anchor", grid.downbeatFrame >= 0);
        assertEquals(grid.phaseFrame, grid.downbeatFrame);
        assertTrue(grid.beatFrames.length > 1_100);
        for (int i = 1; i < grid.beatFrames.length; i++) {
            assertEquals(Math.round(grid.phaseFrame + i * grid.samplesPerBeat),
                    grid.beatFrames[i]);
        }
        assertEquals(Math.round(grid.phaseFrame
                        + (grid.beatFrames.length - 1) * grid.samplesPerBeat),
                grid.beatFrames[grid.beatFrames.length - 1]);
    }

    @Test
    public void dynamicGridAddsMarkersOnlyForSustainedTempoDrift() {
        BeatGrid stable = analyzePulseTrack(120, 120, 20, 0)
                .analyze(SAMPLE_RATE * 20L, BeatGrid.Mode.DYNAMIC);
        BeatGrid drift = analyzePulseTrack(120, 108, 34, 32)
                .analyze(SAMPLE_RATE * 34L, BeatGrid.Mode.DYNAMIC);

        assertTrue(stable != null);
        assertTrue(drift != null);
        assertEquals(2, stable.warpMarkers.length);
        assertTrue("sustained drift should produce an interior warp marker",
                drift.warpMarkers.length > 2);
        for (int i = 1; i < drift.warpMarkers.length; i++) {
            assertTrue(drift.warpMarkers[i].beatIndex > drift.warpMarkers[i - 1].beatIndex);
            assertTrue(drift.warpMarkers[i].sampleFrame > drift.warpMarkers[i - 1].sampleFrame);
        }
        boolean hasTempoCorrection = false;
        for (int i = 1; i < drift.warpMarkers.length; i++) {
            long midpoint = drift.warpMarkers[i - 1].sampleFrame
                    + (drift.warpMarkers[i].sampleFrame - drift.warpMarkers[i - 1].sampleFrame) / 2;
            hasTempoCorrection |= Math.abs(drift.rateMultiplierAtFrame(midpoint) - 1) >= 0.02;
        }
        assertTrue("warp-marker slopes should produce playback-rate correction", hasTempoCorrection);
    }

    @Test
    public void rejectsSilenceWithoutInventingTempoOrPhase() {
        BeatGridAnalyzer analyzer = new BeatGridAnalyzer(SAMPLE_RATE);
        for (int i = 0; i < SAMPLE_RATE * 10; i++)
            analyzer.addSample(0);

        assertTrue(analyzer.analyze(SAMPLE_RATE * 10L, BeatGrid.Mode.FIXED) == null);
    }

    @Test
    public void detectsTempoFromEitherIsolatedSpectralBand() {
        BeatGrid lowBand = analyzePulseTrack(120, 120, 12, 0, true, false)
                .analyze(SAMPLE_RATE * 12L, BeatGrid.Mode.FIXED);
        BeatGrid highBand = analyzePulseTrack(120, 120, 12, 0, false, true)
                .analyze(SAMPLE_RATE * 12L, BeatGrid.Mode.FIXED);

        assertTrue("low-end spectral flux should produce a beat grid", lowBand != null);
        assertTrue("high-end spectral flux should produce a beat grid", highBand != null);
        assertEquals(120, lowBand.bpm, 1.5);
        assertEquals(120, highBand.bpm, 1.5);
    }

    private static BeatGridAnalyzer analyzePulseTrack(int initialBpm, int laterBpm,
            int durationSeconds, int changeAfterBeat) {
        return analyzePulseTrack(initialBpm, laterBpm, durationSeconds, changeAfterBeat, true, true);
    }

    private static BeatGridAnalyzer analyzePulseTrack(int initialBpm, int laterBpm,
            int durationSeconds, int changeAfterBeat, boolean includeLowBand, boolean includeHighBand) {
        BeatGridAnalyzer analyzer = new BeatGridAnalyzer(SAMPLE_RATE);
        long totalFrames = (long) SAMPLE_RATE * durationSeconds;
        long[] beatPositions = new long[128];
        int beatCount = 0;
        long beatFrame = 0;
        while (beatFrame < totalFrames && beatCount < beatPositions.length) {
            int bpm = beatCount < changeAfterBeat ? initialBpm : laterBpm;
            beatPositions[beatCount++] = beatFrame;
            beatFrame += Math.round(SAMPLE_RATE * 60.0 / bpm);
        }
        int nextBeat = 0;
        long activeBeat = beatPositions[0];
        for (long frame = 0; frame < totalFrames; frame++) {
            while (nextBeat + 1 < beatCount && beatPositions[nextBeat + 1] <= frame)
                activeBeat = beatPositions[++nextBeat];
            long offset = frame - activeBeat;
            float sample = 0;
            if (offset >= 0 && offset < SAMPLE_RATE / 10 && includeLowBand) {
                int beatNumber = nextBeat;
                double envelope = Math.exp(-offset / (SAMPLE_RATE * 0.025));
                double bassAmplitude = beatNumber % 4 == 0 ? 0.9 : 0.35;
                sample += (float) (bassAmplitude * envelope
                        * Math.sin(2 * Math.PI * 80 * offset / SAMPLE_RATE));
            }
            if (includeHighBand && offset >= 0 && offset < SAMPLE_RATE / 200) {
                double envelope = Math.exp(-offset / (SAMPLE_RATE * 0.025));
                sample += (float) (0.25 * envelope
                        * Math.sin(2 * Math.PI * 6000 * offset / SAMPLE_RATE));
            }
            analyzer.addSample(sample);
        }
        return analyzer;
    }
}
