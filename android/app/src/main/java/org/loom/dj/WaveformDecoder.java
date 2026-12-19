/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class WaveformDecoder {
    interface CancellationCheck {
        boolean isCancelled();
    }

    static final class Result {
        final int[] waveform;
        final double bpm;
        final BeatGrid beatGrid;
        final BeatGrid fixedBeatGrid;
        final BeatGrid dynamicBeatGrid;
        final File pcmFile;
        final int sampleRate;
        final int channels;
        final long frameCount;

        Result(int[] waveform, BeatGrid beatGrid, BeatGrid fixedBeatGrid,
                BeatGrid dynamicBeatGrid, File pcmFile, int sampleRate, int channels) {
            this.waveform = waveform;
            this.beatGrid = beatGrid;
            this.fixedBeatGrid = fixedBeatGrid;
            this.dynamicBeatGrid = dynamicBeatGrid;
            this.bpm = beatGrid == null ? 0 : beatGrid.bpm;
            this.pcmFile = pcmFile;
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.frameCount = pcmFile == null ? 0 : pcmFile.length() / (channels * 2L);
        }
    }

    static final class WaveformBinMapper extends PcmAnalysis.WaveformBinMapper {
        WaveformBinMapper(long durationUs, int binCount) {
            super(durationUs, binCount);
        }
    }

    static final class SampleClock extends PcmAnalysis.SampleClock {
        SampleClock(long startTimeUs, int sampleRate) {
            super(startTimeUs, sampleRate);
        }
    }

    private WaveformDecoder() { }

    static Result decode(Context context, Uri uri, int binCount, boolean retainPcm,
            CancellationCheck cancellation)
            throws IOException {
        return decode(context, uri, binCount, retainPcm, true, 0, cancellation);
    }

    static Result decode(Context context, Uri uri, int binCount, boolean retainPcm,
            boolean estimateBpm, long maxDurationUs, CancellationCheck cancellation)
            throws IOException {
        return decode(context, uri, binCount, retainPcm, estimateBpm,
                maxDurationUs, maxDurationUs, cancellation);
    }

    static Result decode(Context context, Uri uri, int binCount, boolean retainPcm,
            boolean estimateBpm, long maxDurationUs, long maxBpmDurationUs,
            CancellationCheck cancellation)
            throws IOException {
        return decode(context, uri, binCount, retainPcm, estimateBpm,
                maxDurationUs, maxBpmDurationUs, BeatGrid.Mode.FIXED, cancellation);
    }

    static Result decode(Context context, Uri uri, int binCount, boolean retainPcm,
            boolean estimateBpm, long maxDurationUs, long maxBpmDurationUs,
            BeatGrid.Mode beatGridMode, CancellationCheck cancellation)
            throws IOException {
        return decode(context, uri, binCount, retainPcm, estimateBpm, maxDurationUs,
                maxBpmDurationUs, beatGridMode, 0, cancellation);
    }

    static Result decode(Context context, Uri uri, int binCount, boolean retainPcm,
            boolean estimateBpm, long maxDurationUs, long maxBpmDurationUs,
            BeatGrid.Mode beatGridMode, double tempoHintBpm, CancellationCheck cancellation)
            throws IOException {
        if (binCount < 0)
            throw new IllegalArgumentException("Waveform bin count cannot be negative.");
        if (beatGridMode == null)
            throw new IllegalArgumentException("A beat-grid mode is required.");
        final long startMs = android.os.SystemClock.elapsedRealtime();
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        boolean decoderStarted = false;
        File pcmFile = null;
        boolean completed = false;
        try {
            if (cancellation.isCancelled())
                return null;
            extractor.setDataSource(context, uri, null);
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    break;
                }
            }
            if (track < 0)
                throw new IOException("The selected file has no audio stream.");

            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime == null)
                throw new IOException("The audio format has no decoder type.");
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0;
            int sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            if (sampleRate <= 0 || channels < 1)
                throw new IOException("The audio stream has an invalid sample rate or channel count.");
            int inputSampleRate = sampleRate;
            int inputChannels = channels;
            boolean retainPcmForScratch = retainPcm && channels <= 2;
            boolean pcmCacheCompatible = retainPcmForScratch;
            int pcmEncoding = AudioFormat.ENCODING_PCM_16BIT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();
            decoderStarted = true;

            float[] peaks = new float[binCount];
            WaveformBinMapper waveformBins = new WaveformBinMapper(durationUs, binCount);
            BeatGridAnalyzer beatGridAnalyzer = null;
            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            if (retainPcmForScratch)
                pcmFile = File.createTempFile("loom-dj-", ".pcm", context.getCacheDir());
            try (FileOutputStream pcmOutput = pcmFile == null ? null : new FileOutputStream(pcmFile)) {
                while (!outputDone) {
                    if (cancellation.isCancelled())
                        return null;
                    while (!inputDone) {
                        int inputIndex = decoder.dequeueInputBuffer(0);
                        if (inputIndex < 0)
                            break;
                        {
                            ByteBuffer input = decoder.getInputBuffer(inputIndex);
                            if (input == null)
                                throw new IOException("The audio decoder did not provide an input buffer.");
                            input.clear();
                            int sampleTrack = extractor.getSampleTrackIndex();
                            long sampleTimeUs = extractor.getSampleTime();
                            if (sampleTrack < 0
                                    || maxDurationUs > 0 && sampleTimeUs >= maxDurationUs) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                int size = extractor.readSampleData(input, 0);
                                if (size < 0) {
                                    decoder.queueInputBuffer(inputIndex, 0, 0, 0,
                                            MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                    inputDone = true;
                                } else {
                                    decoder.queueInputBuffer(inputIndex, 0, size, sampleTimeUs, 0);
                                    extractor.advance();
                                }
                            }
                        }
                    }

                    int outputIndex = decoder.dequeueOutputBuffer(info, 10_000);
                    if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat outputFormat = decoder.getOutputFormat();
                        if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                                && outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            pcmEncoding = outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        if (sampleRate <= 0 || channels <= 0)
                            throw new IOException("The audio decoder returned invalid output format.");
                        if (channels > 2 || channels != inputChannels
                                || sampleRate != inputSampleRate)
                            pcmCacheCompatible = false;
                        continue;
                    }
                    if (outputIndex >= 0) {
                        ByteBuffer output = decoder.getOutputBuffer(outputIndex);
                        if (output != null && info.size > 0) {
                            int bytesPerSample = bytesPerSample(pcmEncoding);
                            if (bytesPerSample == 0)
                                throw new IOException("The audio decoder returned an unsupported PCM format.");
                            if (estimateBpm && beatGridAnalyzer == null)
                                {
                                beatGridAnalyzer = new BeatGridAnalyzer(sampleRate);
                                beatGridAnalyzer.setTempoHint(tempoHintBpm);
                            }
                            ByteBuffer pcm = output.duplicate().order(ByteOrder.LITTLE_ENDIAN);
                            pcm.position(info.offset);
                            pcm.limit(info.offset + info.size);
                            int frameCount = info.size / (bytesPerSample * channels);
                            if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                                if (pcmOutput != null && pcmCacheCompatible) {
                                    ByteBuffer rawPcm = output.duplicate();
                                    rawPcm.position(info.offset);
                                    rawPcm.limit(info.offset + frameCount * channels * 2);
                                    while (rawPcm.hasRemaining())
                                        pcmOutput.getChannel().write(rawPcm);
                                }
                                if (binCount > 0 || estimateBpm) {
                                    SampleClock sampleClock = new SampleClock(
                                            info.presentationTimeUs, sampleRate);
                                    for (int frame = 0; frame < frameCount; frame++) {
                                        long timeUs = sampleClock.timeUs();
                                        int bin = waveformBins.binForTime(timeUs);
                                        float mono = 0;
                                        for (int channel = 0; channel < channels; channel++) {
                                            float sample = pcm.getShort() / 32768f;
                                            mono += sample;
                                            if (bin >= 0)
                                                peaks[bin] = Math.max(peaks[bin], Math.abs(sample));
                                        }
                                        if (beatGridAnalyzer != null
                                                && shouldAnalyzeBpmSample(timeUs, maxBpmDurationUs))
                                            beatGridAnalyzer.addSample(mono / channels);
                                        sampleClock.advance();
                                    }
                                }
                            } else {
                                ByteBuffer scratchPcm = pcmOutput == null || !pcmCacheCompatible
                                        ? null : ByteBuffer.allocate(frameCount * channels * 2)
                                                .order(ByteOrder.LITTLE_ENDIAN);
                                if (binCount > 0 || estimateBpm || scratchPcm != null) {
                                    SampleClock sampleClock = new SampleClock(
                                            info.presentationTimeUs, sampleRate);
                                    for (int frame = 0; frame < frameCount; frame++) {
                                        long timeUs = sampleClock.timeUs();
                                        int bin = waveformBins.binForTime(timeUs);
                                        float mono = 0;
                                        for (int channel = 0; channel < channels; channel++) {
                                            float sample = readPcmSample(pcm, pcmEncoding);
                                            mono += sample;
                                            if (bin >= 0)
                                                peaks[bin] = Math.max(peaks[bin], Math.abs(sample));
                                            if (scratchPcm != null)
                                                scratchPcm.putShort((short) Math.max(Short.MIN_VALUE,
                                                        Math.min(Short.MAX_VALUE,
                                                                Math.round(sample * 32767f))));
                                        }
                                        if (beatGridAnalyzer != null
                                                && shouldAnalyzeBpmSample(timeUs, maxBpmDurationUs))
                                            beatGridAnalyzer.addSample(mono / channels);
                                        sampleClock.advance();
                                    }
                                }
                                if (scratchPcm != null)
                                    pcmOutput.write(scratchPcm.array(), 0, scratchPcm.position());
                            }
                        }
                        outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        decoder.releaseOutputBuffer(outputIndex, false);
                    }
                }
            }

            long decodeDoneMs = android.os.SystemClock.elapsedRealtime();
            int[] result = scalePeaks(peaks);
            if (!pcmCacheCompatible && pcmFile != null) {
                pcmFile.delete();
                pcmFile = null;
            }
            completed = true;
            long durationFrames = durationUs > 0
                    ? Math.round(durationUs * (double) sampleRate / 1_000_000.0)
                    : beatGridAnalyzer == null ? 0 : beatGridAnalyzer.sampleCount();
            BeatGrid fixedBeatGrid = beatGridAnalyzer == null ? null
                    : beatGridAnalyzer.analyze(durationFrames, BeatGrid.Mode.FIXED);
            BeatGrid dynamicBeatGrid = beatGridAnalyzer == null ? null
                    : beatGridAnalyzer.analyze(durationFrames, BeatGrid.Mode.DYNAMIC);
            BeatGrid beatGrid = beatGridMode == BeatGrid.Mode.FIXED
                    ? fixedBeatGrid : dynamicBeatGrid;
            return new Result(result, beatGrid, fixedBeatGrid, dynamicBeatGrid,
                    pcmFile, sampleRate, channels);
        } finally {
            if (!completed && pcmFile != null)
                pcmFile.delete();
            try {
                if (decoder != null && decoderStarted)
                    decoder.stop();
            } finally {
                try {
                    if (decoder != null)
                        decoder.release();
                } finally {
                    extractor.release();
                }
            }
        }
    }

    // Builds the waveform and beat grids from already-decoded 16-bit PCM, avoiding a second codec pass.
    static Result analyzePcm(File pcm, int sampleRate, int channels, int binCount,
            boolean estimateBpm, long maxBpmDurationUs, double tempoHintBpm,
            CancellationCheck cancellation) throws IOException {
        PcmAnalysis.Result result = PcmAnalysis.analyze(pcm, sampleRate, channels, binCount,
                estimateBpm, maxBpmDurationUs, tempoHintBpm, cancellation::isCancelled);
        if (result == null)
            return null;
        return new Result(result.waveform, result.fixedBeatGrid, result.fixedBeatGrid,
                result.dynamicBeatGrid, null, sampleRate, channels);
    }
    static int bytesPerSample(int encoding) {
        switch (encoding) {
        case AudioFormat.ENCODING_PCM_8BIT:
            return 1;
        case AudioFormat.ENCODING_PCM_16BIT:
            return 2;
        case AudioFormat.ENCODING_PCM_24BIT_PACKED:
            return 3;
        case AudioFormat.ENCODING_PCM_32BIT:
        case AudioFormat.ENCODING_PCM_FLOAT:
            return 4;
        default:
            return 0;
        }
    }

    static boolean shouldAnalyzeBpmSample(long sampleTimeUs, long maxBpmDurationUs) {
        return maxBpmDurationUs <= 0 || sampleTimeUs < maxBpmDurationUs;
    }

    static int waveformBin(long sampleTimeUs, long durationUs, int binCount) {
        return PcmAnalysis.waveformBin(sampleTimeUs, durationUs, binCount);
    }

    static int[] scalePeaks(float[] peaks) {
        return PcmAnalysis.scalePeaks(peaks);
    }

    static float readPcmSample(ByteBuffer pcm, int encoding) throws IOException {
        switch (encoding) {
        case AudioFormat.ENCODING_PCM_8BIT:
            return ((pcm.get() & 0xFF) - 128) / 128f;
        case AudioFormat.ENCODING_PCM_16BIT:
            return pcm.getShort() / 32768f;
        case AudioFormat.ENCODING_PCM_24BIT_PACKED: {
            int sample = (pcm.get() & 0xFF) | ((pcm.get() & 0xFF) << 8) | ((pcm.get() & 0xFF) << 16);
            if ((sample & 0x800000) != 0)
                sample |= 0xFF000000;
            return sample / 8388608f;
        }
        case AudioFormat.ENCODING_PCM_32BIT:
            return pcm.getInt() / 2147483648f;
        case AudioFormat.ENCODING_PCM_FLOAT: {
            float sample = pcm.getFloat();
            return Float.isNaN(sample) || Float.isInfinite(sample)
                    ? 0f : Math.max(-1f, Math.min(1f, sample));
        }
        default:
            throw new IOException("The audio decoder returned an unsupported PCM format.");
        }
    }
}
