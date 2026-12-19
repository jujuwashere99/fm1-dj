/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertArrayEquals;
import org.junit.Test;

public class SplitterMixTest {
    @Test
    public void downmixesAndSeparatesMasterAndCue() {
        float[] master = {1f, 0.5f, -0.5f, 0.5f};
        float[] cue = {0.25f, 0.75f, -1f, -0.5f};
        SplitterMix.combine(master, cue);
        assertArrayEquals(new float[]{0.75f, 0.5f, 0f, -0.75f}, master, 0.00001f);
    }

    @Test
    public void neverCopiesOneBusIntoTheOther() {
        float[] master = {1f, 1f, 0f, 0f};
        float[] cue = {0f, 0f, 1f, 1f};
        SplitterMix.combine(master, cue);
        assertArrayEquals(new float[]{1f, 0f, 0f, 1f}, master, 0.00001f);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMismatchedBuffers() {
        SplitterMix.combine(new float[2], new float[4]);
    }
}
