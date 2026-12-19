/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class WaveformTimelineTest {
    @Test
    public void zoomedAudioMovesUpAsPlaybackAdvances() {
        double before = WaveformTimeline.fractionAt(5000, 4000, 20000, 4000, false);
        double after = WaveformTimeline.fractionAt(5000, 4500, 20000, 4000, false);
        assertTrue(after < before);
        assertEquals(5000, WaveformTimeline.timeAt(after, 4500, 20000, 4000, false), 0.001);
    }

    @Test
    public void overviewMovesUpAndUsesWholeTrackScale() {
        double before = WaveformTimeline.fractionAt(5000, 4000, 20000, 4000, true);
        double after = WaveformTimeline.fractionAt(5000, 4500, 20000, 4000, true);
        assertTrue(after < before);
        assertEquals(5000, WaveformTimeline.timeAt(after, 4500, 20000, 4000, true), 0.001);
        assertEquals(0, WaveformTimeline.fractionAt(0, 10000, 20000, 4000, true), 0.001);
        assertEquals(1, WaveformTimeline.fractionAt(20000, 10000, 20000, 4000, true), 0.001);
    }

    @Test
    public void trackRailKeepsAllCuePositionsVisibleAndSeeksPrecisely() {
        assertEquals(1, WaveformTimeline.trackFractionAt(0, 20000), 0.001);
        assertEquals(0, WaveformTimeline.trackFractionAt(20000, 20000), 0.001);
        assertEquals(5000, WaveformTimeline.trackTimeAt(
                WaveformTimeline.trackFractionAt(5000, 20000), 20000), 0.001);
        assertEquals(0, WaveformTimeline.trackTimeAt(1.2, 20000), 0.001);
    }
}
