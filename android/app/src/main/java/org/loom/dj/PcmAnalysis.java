/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Platform-independent analysis of decoded signed 16-bit little-endian PCM. */
final class PcmAnalysis {
    interface CancellationCheck {
        boolean isCancelled();
    }

    static final class Result {
        final int[] waveform;
        final BeatGrid fixedBeatGrid;
        final BeatGrid dynamicBeatGrid;

        Result(int[] waveform, BeatGrid fixedBeatGrid, BeatGrid dynamicBeatGrid) {
            this.waveform = waveform;
            this.fixedBeatGrid = fixedBeatGrid;
            this.dynamicBeatGrid = dynamicBeatGrid;
        }
    }

    static class WaveformBinMapper {
        private final long durationUs;
        private final int binCount;
        private int currentBin;
        private long lastTimeUs = Long.MIN_VALUE;
        private long nextBoundaryUs;

        WaveformBinMapper(long durationUs, int binCount) {
            this.durationUs = durationUs;
            this.binCount = binCount;
            nextBoundaryUs = binCount > 0 ? boundaryUs(1) : Long.MAX_VALUE;
        }

        int binForTime(long timeUs) {
            if (binCount <= 0 || durationUs <= 0)
                return -1;
            if (timeUs < lastTimeUs) {
                currentBin = waveformBin(timeUs, durationUs, binCount);
                nextBoundaryUs = boundaryUs(currentBin + 1);
            } else {
                while (currentBin < binCount - 1 && timeUs >= nextBoundaryUs) {
                    currentBin++;
                    nextBoundaryUs = boundaryUs(currentBin + 1);
                }
            }
            lastTimeUs = timeUs;
            return currentBin;
        }

        private long boundaryUs(int exclusiveBin) {
            return (durationUs * exclusiveBin + binCount - 1L) / binCount;
        }
    }

    static class SampleClock {
        private final int sampleRate;
        private final long wholeMicrosecondsPerSample;
        private final int remainderPerSample;
        private long timeUs;
        private int remainder;

        SampleClock(long startTimeUs, int sampleRate) {
            if (sampleRate <= 0)
                throw new IllegalArgumentException("Sample rate must be positive.");
            this.sampleRate = sampleRate;
            timeUs = startTimeUs;
            wholeMicrosecondsPerSample = 1_000_000L / sampleRate;
            remainderPerSample = 1_000_000 % sampleRate;
        }

        long timeUs() { return timeUs; }

        void advance() {
            timeUs += wholeMicrosecondsPerSample;
            remainder += remainderPerSample;
            if (remainder >= sampleRate) {
                timeUs++;
                remainder -= sampleRate;
            }
        }
    }

    private PcmAnalysis() { }

    static Result analyze(File pcm, int sampleRate, int channels, int binCount,
            boolean estimateBpm, long maxBpmDurationUs, double tempoHintBpm,
            CancellationCheck cancellation) throws IOException {
        if (sampleRate <= 0 || channels < 1 || channels > 2 || binCount < 0)
            throw new IOException("The cached audio has an invalid format.");
        long bytesPerFrame = channels * 2L;
        if (pcm.length() % bytesPerFrame != 0)
            throw new IOException("PCM data ends with an incomplete frame.");
        long frames = pcm.length() / bytesPerFrame;
        long durationUs = frames * 1_000_000L / sampleRate;
        float[] peaks = new float[binCount];
        WaveformBinMapper bins = new WaveformBinMapper(durationUs, binCount);
        SampleClock clock = new SampleClock(0, sampleRate);
        BeatGridAnalyzer analyzer = estimateBpm ? new BeatGridAnalyzer(sampleRate) : null;
        if (analyzer != null)
            analyzer.setTempoHint(tempoHintBpm);
        byte[] buffer = new byte[channels * 2 * 16384];
        try (InputStream input = new FileInputStream(pcm)) {
            while (true) {
                if (cancellation.isCancelled())
                    return null;
                int filled = 0;
                while (filled < buffer.length) {
                    int read = input.read(buffer, filled, buffer.length - filled);
                    if (read < 0)
                        break;
                    filled += read;
                }
                if (filled % bytesPerFrame != 0)
                    throw new IOException("PCM data ends with an incomplete frame.");
                int frameCount = (int) (filled / bytesPerFrame);
                ByteBuffer samples = ByteBuffer.wrap(buffer, 0, filled).order(ByteOrder.LITTLE_ENDIAN);
                for (int frame = 0; frame < frameCount; frame++) {
                    long timeUs = clock.timeUs();
                    int bin = bins.binForTime(timeUs);
                    float mono = 0;
                    for (int channel = 0; channel < channels; channel++) {
                        float sample = samples.getShort() / 32768f;
                        mono += sample;
                        if (bin >= 0)
                            peaks[bin] = Math.max(peaks[bin], Math.abs(sample));
                    }
                    if (analyzer != null && (maxBpmDurationUs <= 0 || timeUs < maxBpmDurationUs))
                        analyzer.addSample(mono / channels);
                    clock.advance();
                }
                if (filled < buffer.length)
                    break;
            }
        }
        BeatGrid fixed = analyzer == null ? null : analyzer.analyze(frames, BeatGrid.Mode.FIXED);
        BeatGrid dynamic = analyzer == null ? null : analyzer.analyze(frames, BeatGrid.Mode.DYNAMIC);
        return new Result(scalePeaks(peaks), fixed, dynamic);
    }

    static int waveformBin(long sampleTimeUs, long durationUs, int binCount) {
        if (binCount <= 0 || durationUs <= 0)
            return -1;
        return (int) Math.max(0L, Math.min(binCount - 1L, sampleTimeUs * binCount / durationUs));
    }

    static int[] scalePeaks(float[] peaks) {
        float maxPeak = 0;
        for (float peak : peaks)
            maxPeak = Math.max(maxPeak, peak);
        if (maxPeak <= 0.000001f)
            return new int[peaks.length];
        float scale = 127f / maxPeak;
        int[] result = new int[peaks.length];
        for (int i = 0; i < peaks.length; i++)
            result[i] = Math.min(127, Math.round(peaks[i] * scale));
        return result;
    }
}
