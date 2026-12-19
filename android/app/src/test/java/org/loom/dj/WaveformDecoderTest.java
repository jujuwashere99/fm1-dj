/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.media.AudioFormat;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class WaveformDecoderTest {
    @Test
    public void readsSignedPcm16Samples() throws Exception {
        ByteBuffer pcm = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
        pcm.putShort((short) -16384).flip();

        assertEquals(-0.5f, WaveformDecoder.readPcmSample(pcm, AudioFormat.ENCODING_PCM_16BIT), 0.0001f);
    }

    @Test
    public void readsAndClampsFloatPcmSamples() throws Exception {
        ByteBuffer pcm = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        pcm.putFloat(1.5f).flip();

        assertEquals(1f, WaveformDecoder.readPcmSample(pcm, AudioFormat.ENCODING_PCM_FLOAT), 0f);
    }

    @Test
    public void scalesQuietPeaksForVisibleWaveformsAndKeepsSilenceEmpty() {
        int[] quiet = WaveformDecoder.scalePeaks(new float[] {0.01f, 0.02f});
        int[] silence = WaveformDecoder.scalePeaks(new float[] {0f, 0f});

        assertTrue(quiet[0] > 0);
        assertTrue(quiet[1] > quiet[0]);
        assertEquals(0, silence[0]);
        assertEquals(0, silence[1]);
    }

    @Test
    public void limitsBpmSamplesWithoutLimitingFullTrackDecode() {
        assertTrue(WaveformDecoder.shouldAnalyzeBpmSample(119_999_999L, 120_000_000L));
        assertFalse(WaveformDecoder.shouldAnalyzeBpmSample(120_000_000L, 120_000_000L));
        assertTrue(WaveformDecoder.shouldAnalyzeBpmSample(180_000_000L, 0));
    }

    @Test
    public void skipsWaveformBucketingWhenUsingCachedWaveform() {
        assertEquals(-1, WaveformDecoder.waveformBin(500_000L, 1_000_000L, 0));
        assertEquals(0, WaveformDecoder.waveformBin(0, 1_000_000L, 32));
        assertEquals(31, WaveformDecoder.waveformBin(999_999L, 1_000_000L, 32));
    }

    @Test
    public void incrementalWaveformBinsMatchReferenceAtBoundaries() {
        int binCount = 3;
        long durationUs = 1001;
        WaveformDecoder.WaveformBinMapper mapper =
                new WaveformDecoder.WaveformBinMapper(durationUs, binCount);

        for (long timeUs = 0; timeUs <= durationUs; timeUs++) {
            assertEquals(WaveformDecoder.waveformBin(timeUs, durationUs, binCount),
                    mapper.binForTime(timeUs));
        }
    }

    @Test
    public void incrementalWaveformMapperSkipsEmptyWaveform() {
        WaveformDecoder.WaveformBinMapper mapper =
                new WaveformDecoder.WaveformBinMapper(1000, 0);

        assertEquals(-1, mapper.binForTime(500));
    }

    @Test
    public void sampleClockMatchesFrameTimestampCalculation() {
        int[] sampleRates = {44100, 48000};
        for (int sampleRate : sampleRates) {
            long startTimeUs = 25_000;
            WaveformDecoder.SampleClock clock =
                    new WaveformDecoder.SampleClock(startTimeUs, sampleRate);
            for (int frame = 0; frame < 20_000; frame++) {
                assertEquals(startTimeUs + (long) frame * 1_000_000L / sampleRate,
                        clock.timeUs());
                clock.advance();
            }
        }
    }
}
