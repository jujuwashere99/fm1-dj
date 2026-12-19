/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class BeatGridCacheTest {
    @Test
    public void preservesLongSampleFramesAndDynamicInterpolation() throws Exception {
        long phaseFrame = 9_000_000_001L;
        long[] beatFrames = {phaseFrame, 9_000_023_438L, 9_000_046_875L};
        BeatGrid grid = new BeatGrid(BeatGrid.Mode.DYNAMIC, 48_000, 123, 48_000 * 60.0 / 123,
                phaseFrame, phaseFrame, 9_100_000_000L, 0.9, 0.8, beatFrames,
                new BeatGrid.WarpMarker[] {
                        new BeatGrid.WarpMarker(0, beatFrames[0]),
                        new BeatGrid.WarpMarker(1, beatFrames[1]),
                        new BeatGrid.WarpMarker(2, beatFrames[2])
                });

        BeatGrid restored = BeatGridCache.decode(BeatGridCache.encode(grid));

        assertEquals(phaseFrame, restored.phaseFrame);
        assertEquals(beatFrames[1], restored.beatFrames[1]);
        assertEquals(beatFrames[1], restored.frameForBeat(1.0));
        assertEquals(123, restored.bpm, 0);
        assertEquals((beatFrames[1] - phaseFrame) / restored.samplesPerBeat,
                restored.rateMultiplierAtFrame(phaseFrame + 1_000), 0.000001);
    }
}
