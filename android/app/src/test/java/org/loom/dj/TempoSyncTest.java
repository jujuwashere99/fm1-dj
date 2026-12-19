/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class TempoSyncTest {
    @Test
    public void compensatesForTempoSliderResolution() {
        double referenceBpm = 123.45;
        double trackBpm = 117.83;

        TempoSync.Match match = TempoSync.match(referenceBpm, trackBpm);
        double matchedBpm = trackBpm
                * TempoSync.rateForTempo(match.tempo) * match.fineRate;

        assertTrue(match.withinRange);
        assertEquals(referenceBpm, matchedBpm, 0.000001);
    }

    @Test
    public void reportsWhenTempoMatchExceedsSliderRange() {
        TempoSync.Match match = TempoSync.match(120, 100);

        assertFalse(match.withinRange);
        assertEquals(127, match.tempo);
        assertEquals(1, match.fineRate, 0);
    }

    @Test
    public void encoderStepsChangeTempoByOneTenthBpmAtDifferentBaseTempos() {
        assertEquals(120.1, TempoSync.adjustBpmByEncoderSteps(120, 120, 1), 0.000001);
        assertEquals(89.9, TempoSync.adjustBpmByEncoderSteps(90, 90, -1), 0.000001);
        assertEquals(200.1, TempoSync.adjustBpmByEncoderSteps(200, 200, 1), 0.000001);
    }

    @Test
    public void encoderStepsStayInsideTheDeckTempoRange() {
        assertEquals(116, TempoSync.adjustBpmByEncoderSteps(116, 100, 1), 0.000001);
        assertEquals(84, TempoSync.adjustBpmByEncoderSteps(84, 100, -1), 0.000001);
    }
}
