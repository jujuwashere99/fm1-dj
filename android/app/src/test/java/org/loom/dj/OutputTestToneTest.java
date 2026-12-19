/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public final class OutputTestToneTest {
    @Test
    public void masterPatternContainsFiveBeepPulses() {
        short[] samples = OutputTestTone.masterBeepSamples();
        int channelCount = 2;
        int framesPerBeep = OutputTestTone.SAMPLE_RATE / 4;
        int framesPerGap = OutputTestTone.SAMPLE_RATE / 4;

        assertEquals(2_250 * OutputTestTone.SAMPLE_RATE / 1000 * channelCount, samples.length);
        for (int beep = 0; beep < 5; beep++) {
            int startFrame = beep * (framesPerBeep + framesPerGap);
            assertNotEquals(0, samples[(startFrame + 100) * channelCount]);
            if (beep < 4)
                assertEquals(0, samples[(startFrame + framesPerBeep) * channelCount]);
        }
    }

    @Test
    public void headphonePatternIsOneContinuousThreeSecondTone() {
        short[] samples = OutputTestTone.headphoneToneSamples();

        assertEquals(3_000 * OutputTestTone.SAMPLE_RATE / 1000 * 2, samples.length);
        assertNotEquals(0, samples[100 * 2]);
        assertNotEquals(0, samples[(samples.length / 2) + 100 * 2]);
    }
}
