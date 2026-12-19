/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class WaveformCacheTest {
    @Test
    public void packsAndRestoresWaveformPeaksAsBytes() {
        int[] waveform = {0, 1, 64, 127};

        assertArrayEquals(waveform, WaveformCache.unpack(WaveformCache.pack(waveform), waveform.length));
    }

    @Test
    public void rejectsWrongSizeAndInvalidPeakData() {
        assertNull(WaveformCache.unpack(new byte[] {1}, 2));
        assertNull(WaveformCache.unpack(new byte[] {(byte) 0x80}, 1));
    }

    @Test
    public void cacheFileNameIsStableAndSeparatesTrackUris() {
        String first = WaveformCache.cacheFileName("content://music/track/1");
        String second = WaveformCache.cacheFileName("content://music/track/2");

        assertTrue(first.startsWith("waveform-v1-"));
        assertNotEquals(first, second);
    }
}
