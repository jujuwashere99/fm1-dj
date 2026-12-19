/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.io.IOException;

final class OutputTestTone implements AutoCloseable {
    static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAMES_PER_WRITE = 1024;
    private static final long ROUTE_TIMEOUT_MS = 3000;
    private static final float VOLUME = 0.35f;
    interface Output {
        void play();
        int routedDeviceId();
        int write(short[] samples, int offset, int count);
        int playbackHeadPosition();
        void release();
    }

    interface Clock {
        long nowMillis();
        void sleep(long millis) throws InterruptedException;
    }

    private final Output output;
    private final int expectedDeviceId;
    private final Clock clock;
    private volatile boolean closed;

    OutputTestTone(Output output, int expectedDeviceId, Clock clock) {
        this.output = output;
        this.expectedDeviceId = expectedDeviceId;
        this.clock = clock;
    }

    static OutputTestTone open(AudioDeviceInfo device) throws IOException {
        if (device == null)
            throw new IOException("No audio output is selected.");
        int minBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0)
            throw new IOException("Android could not configure a PCM output.");
        AudioTrack track;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuffer, FRAMES_PER_WRITE * CHANNELS * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw new IOException("Android could not create the PCM output: "
                    + exception.getMessage(), exception);
        }
        if (track.getState() != AudioTrack.STATE_INITIALIZED) {
            track.release();
            throw new IOException("Android did not initialize the PCM output.");
        }
        try {
            if (!track.setPreferredDevice(device)) {
                track.release();
                throw new IOException("Android rejected the selected audio output.");
            }
            track.setVolume(VOLUME);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            track.release();
            throw new IOException("Android could not select the audio output: "
                    + exception.getMessage(), exception);
        }
        Output output = new Output() {
            public void play() { track.play(); }
            public int routedDeviceId() {
                AudioDeviceInfo routed = track.getRoutedDevice();
                return routed == null ? -1 : routed.getId();
            }
            public int write(short[] samples, int offset, int count) {
                return track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING);
            }
            public int playbackHeadPosition() { return track.getPlaybackHeadPosition(); }
            public void release() { track.release(); }
        };
        Clock clock = new Clock() {
            public long nowMillis() { return System.nanoTime() / 1_000_000L; }
            public void sleep(long millis) throws InterruptedException { Thread.sleep(millis); }
        };
        return new OutputTestTone(output, device.getId(), clock);
    }

    static short[] masterBeepSamples() {
        return createSamples(440, 250, 250, 5);
    }

    static short[] headphoneToneSamples() {
        return createSamples(880, 3000, 0, 1);
    }

    static short[] createSamples(int frequency, int toneDurationMs, int gapDurationMs, int repetitions) {
        int totalDurationMs = repetitions * toneDurationMs + (repetitions - 1) * gapDurationMs;
        int totalFrames = totalDurationMs * SAMPLE_RATE / 1000;
        int toneFrames = toneDurationMs * SAMPLE_RATE / 1000;
        int cycleFrames = (toneDurationMs + gapDurationMs) * SAMPLE_RATE / 1000;
        short[] samples = new short[totalFrames * CHANNELS];
        for (int frame = 0; frame < totalFrames; frame++) {
            if (frame % cycleFrames >= toneFrames)
                continue;
            short sample = (short) (Math.sin(2 * Math.PI * frequency * frame / SAMPLE_RATE)
                    * Short.MAX_VALUE * 0.25);
            samples[frame * CHANNELS] = sample;
            samples[frame * CHANNELS + 1] = sample;
        }
        return samples;
    }

    void play(short[] samples) throws IOException, InterruptedException {
        try {
            checkStopped();
            output.play();
            short[] silence = new short[FRAMES_PER_WRITE * CHANNELS];
            long deadline = clock.nowMillis() + ROUTE_TIMEOUT_MS;
            int primingSamples = 0;
            while (output.routedDeviceId() != expectedDeviceId) {
                checkStopped();
                if (clock.nowMillis() >= deadline)
                    throw new IOException("Android did not confirm the selected audio output; no test tone was played.");
                int written = output.write(silence, 0, silence.length);
                if (written < 0)
                    throw new IOException("The audio output stopped: " + written);
                primingSamples += written;
                if (written == 0)
                    clock.sleep(5);
            }
            int offset = 0;
            long progressDeadline = clock.nowMillis() + ROUTE_TIMEOUT_MS;
            while (offset < samples.length) {
                checkStopped();
                requireRoute();
                int count = Math.min(FRAMES_PER_WRITE * CHANNELS, samples.length - offset);
                int written = output.write(samples, offset, count);
                if (written < 0)
                    throw new IOException("The audio output stopped: " + written);
                if (written == 0) {
                    if (clock.nowMillis() >= progressDeadline)
                        throw new IOException("The audio output stopped accepting test audio.");
                    clock.sleep(5);
                    continue;
                }
                offset += written;
                progressDeadline = clock.nowMillis() + ROUTE_TIMEOUT_MS;
            }
            long expectedFrames = (primingSamples + (long) samples.length) / CHANNELS;
            long drainDeadline = clock.nowMillis()
                    + expectedFrames * 1000 / SAMPLE_RATE + ROUTE_TIMEOUT_MS;
            while ((output.playbackHeadPosition() & 0xffffffffL) < expectedFrames) {
                checkStopped();
                requireRoute();
                if (clock.nowMillis() >= drainDeadline)
                    throw new IOException("The audio output did not finish playing the test.");
                clock.sleep(10);
            }
            checkStopped();
            requireRoute();
        } catch (IllegalStateException | IllegalArgumentException exception) {
            throw new IOException("The audio output stopped: " + exception.getMessage(), exception);
        }
    }

    private void checkStopped() throws IOException, InterruptedException {
        if (closed)
            throw new IOException("The output test was stopped.");
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedException();
    }

    private void requireRoute() throws IOException {
        if (output.routedDeviceId() != expectedDeviceId)
            throw new IOException("Android changed the audio route; the test was stopped.");
    }

    @Override
    public synchronized void close() {
        if (closed)
            return;
        closed = true;
        output.release();
    }
}
