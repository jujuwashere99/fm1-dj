/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public final class PcmAnalysisTest {
    @Test
    public void analyzesStereoPcmWithTheSharedBeatGridEngine() throws Exception {
        int rate = 16000;
        int frames = rate * 12;
        File file = File.createTempFile("loom-pcm-", ".raw");
        try {
            BeatGridAnalyzer reference = new BeatGridAnalyzer(rate);
            try (FileOutputStream output = new FileOutputStream(file)) {
                for (int i = 0; i < frames; i++) {
                    int offset = i % (rate / 2);
                    double envelope = Math.exp(-offset / (rate * 0.025));
                    short sample = offset < rate / 10
                            ? (short) (14000 * envelope * Math.sin(2 * Math.PI * 80 * offset / rate))
                            : 0;
                    output.write(sample & 255);
                    output.write((sample >> 8) & 255);
                    output.write(sample & 255);
                    output.write((sample >> 8) & 255);
                    reference.addSample(sample / 32768f);
                }
            }
            PcmAnalysis.Result result = PcmAnalysis.analyze(file, rate, 2, 128,
                    true, 120_000_000L, 0, () -> false);
            BeatGrid expected = reference.analyze(frames, BeatGrid.Mode.FIXED);
            assertNotNull(expected);
            assertNotNull(result.fixedBeatGrid);
            assertNotNull(result.dynamicBeatGrid);
            assertEquals(expected.bpm, result.fixedBeatGrid.bpm, 0);
            assertArrayEquals(expected.beatFrames, result.fixedBeatGrid.beatFrames);
            assertEquals(128, result.waveform.length);
        } finally {
            file.delete();
        }
    }

    @Test
    public void rejectsIncompletePcmAndHonorsCancellation() throws Exception {
        File file = File.createTempFile("loom-pcm-", ".raw");
        try {
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(1);
            }
            assertThrows(IOException.class,
                    () -> PcmAnalysis.analyze(file, 16000, 1, 4, false, 0, 0, () -> false));
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(new byte[] {0, 0});
            }
            assertNull(PcmAnalysis.analyze(file, 16000, 1, 4, false, 0, 0, () -> true));
        } finally {
            file.delete();
        }
    }
}
