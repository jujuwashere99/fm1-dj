/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.media.AudioDeviceInfo;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.concurrent.Executor;

/**
 * A deck voice that is mixed by an {@link EngineOutput}. Starting, pausing and seeking only change
 * state read by the render thread, so the Android output stream is never stopped or restarted.
 */
final class EnginePlayer {
    private static final float GAIN_SMOOTHING = 0.004f;
    private static final double SPEED_SMOOTHING = 0.0015;
    private static final int STAGES = 4;

    private final EngineOutput output;
    private final ByteBuffer pcm;
    private final int sourceRate;
    private final int channels;
    private final long frames;
    private final Executor callbackExecutor;
    private volatile Runnable completionListener;

    private volatile double cursor;
    private volatile double seekTarget = Double.NaN;
    private volatile double frozen;
    private volatile boolean playing;
    private volatile float speed = 1f;
    private volatile float volume;
    private volatile float peak;
    private volatile Filter[] filters = identityFilters();
    private float gain;
    private final double[][] filterState = new double[STAGES][8];

    private static final int FEED_FRAMES = 512;
    private static final float MIN_STRETCH_SPEED = 0.7f;
    private static final float MAX_STRETCH_SPEED = 1.5f;
    private volatile boolean keyLock = false;
    private final Object stretchLock = new Object();
    private final NudgeControl nudge = new NudgeControl();
    private long stretchHandle;
    private boolean stretching;
    private boolean stretchReset;
    private double stretchTempo = 1;
    private double feedPosition;
    private double fedFrames;
    private double consumedFrames;
    private float[] stretched = new float[0];
    private float[] received = new float[0];
    private final float[] feed = new float[FEED_FRAMES * 2];

    static EnginePlayer open(EngineOutput output, File file, int sampleRate, int channels,
            Executor callbackExecutor) throws IOException {
        if (file.length() == 0 || file.length() > Integer.MAX_VALUE)
            throw new IOException("Track is too large for the deck audio cache.");
        ByteBuffer map;
        try (RandomAccessFile pcmFile = new RandomAccessFile(file, "r");
                FileChannel channel = pcmFile.getChannel()) {
            map = channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length());
        }
        return new EnginePlayer(output, map, sampleRate, channels, callbackExecutor);
    }

    EnginePlayer(EngineOutput output, ByteBuffer pcm, int sampleRate, int channels,
            Executor callbackExecutor) {
        this.output = output;
        this.pcm = pcm.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        this.sourceRate = sampleRate;
        this.channels = channels;
        this.frames = pcm.limit() / (channels * 2L);
        this.callbackExecutor = callbackExecutor;
        if (output != null)
            output.add(this);
    }

    void setOnCompletionListener(Runnable listener) {
        completionListener = listener;
    }

    int getDuration() {
        return (int) (frames * 1000L / sourceRate);
    }

    int getCurrentPosition() {
        double position = playing ? cursor : frozen;
        if (!playing && !Double.isNaN(seekTarget))
            position = seekTarget;
        return (int) Math.max(0, Math.min(getDuration(), position * 1000.0 / sourceRate));
    }

    boolean isPlaying() {
        return playing;
    }

    void start() {
        if (playing)
            return;
        if (gain < 0.001f && Double.isNaN(seekTarget))
            seekTarget = frozen;
        playing = true;
    }

    void pause() {
        if (!playing)
            return;
        frozen = Double.isNaN(seekTarget) ? cursor : seekTarget;
        playing = false;
    }

    void seekTo(int positionMs) {
        double target = Math.max(0, Math.min(frames - 1, positionMs * (double) sourceRate / 1000.0));
        frozen = target;
        seekTarget = target;
    }

    void setVolume(float left, float right) {
        volume = Math.max(0f, Math.min(1f, Math.max(left, right)));
    }

    void setSpeed(float value) {
        speed = value;
    }

    void startNudge(int direction) {
        synchronized (stretchLock) {
            nudge.start(direction, EngineOutput.SAMPLE_RATE);
        }
    }

    void cancelNudge() {
        synchronized (stretchLock) {
            nudge.cancel();
        }
    }

    /** Keeps pitch constant when the tempo changes, using SoundTouch time-stretching. */
    void setKeyLock(boolean enabled) {
        keyLock = enabled;
    }

    AudioDeviceInfo getRoutedDevice() {
        return output == null ? null : output.getRoutedDevice();
    }

    int outputDeviceId() {
        return output == null ? -1 : output.deviceId();
    }

    float consumePeak() {
        float value = peak;
        peak = 0f;
        return value;
    }

    void release() {
        playing = false;
        if (output != null)
            output.remove(this);
        synchronized (stretchLock) {
            NativeDsp.stretchDestroy(stretchHandle);
            stretchHandle = 0;
        }
    }

    /** Sets low/mid/high gain in dB and an optional sweep filter (0 Hz disables it). */
    void setEq(double lowDb, double midDb, double highDb, double filterHz, boolean highPass,
            double filterQ) {
        double rate = EngineOutput.SAMPLE_RATE;
        Filter[] next = new Filter[STAGES];
        next[0] = Filter.lowShelf(rate, 250, lowDb);
        next[1] = Filter.peaking(rate, 1000, 0.6, midDb);
        next[2] = Filter.highShelf(rate, 2500, highDb);
        next[3] = filterHz <= 0 ? Filter.identity()
                : Filter.pass(rate, filterHz, filterQ, highPass);
        filters = next;
    }

    void mixInto(float[] mix, int blockFrames, int outputRate) {
        synchronized (stretchLock) {
            mixLocked(mix, blockFrames, outputRate);
        }
    }

    private void mixLocked(float[] mix, int blockFrames, int outputRate) {
        double pendingSeek = seekTarget;
        if (!Double.isNaN(pendingSeek)) {
            cursor = pendingSeek;
            seekTarget = Double.NaN;
            stretchReset = true;
        }
        boolean wasPlaying = playing;
        if (!wasPlaying && gain == 0f)
            return;
        float target = wasPlaying ? volume : 0f;
        float currentSpeed = speed;
        boolean stretch = keyLock && !nudge.active() && currentSpeed >= MIN_STRETCH_SPEED
                && currentSpeed <= MAX_STRETCH_SPEED && Math.abs(currentSpeed - 1f) > 0.002f
                && ensureStretcher(outputRate);
        double base = sourceRate / (double) outputRate;
        double step = currentSpeed * base;
        double position = cursor;
        int have = 0;
        boolean sourceDone = false;
        if (stretch) {
            if (!stretching || stretchReset) {
                feedPosition = cursor;
                fedFrames = 0;
                consumedFrames = 0;
                NativeDsp.stretchClear(stretchHandle);
            }
            if (Math.abs(currentSpeed - stretchTempo) > 0.0001) {
                stretchTempo = currentSpeed;
                NativeDsp.stretchTempo(stretchHandle, currentSpeed);
            }
            if (stretched.length < blockFrames * 2) {
                stretched = new float[blockFrames * 2];
                received = new float[blockFrames * 2];
            }
            for (int guard = 0; have < blockFrames && guard < 24; guard++) {
                int got = NativeDsp.stretchReceive(stretchHandle, received, blockFrames - have);
                if (got > 0) {
                    System.arraycopy(received, 0, stretched, have * 2, got * 2);
                    have += got;
                    consumedFrames += got;
                    continue;
                }
                if (feedPosition < 0 || feedPosition >= frames - 1) {
                    sourceDone = true;
                    break;
                }
                int fed = 0;
                for (; fed < FEED_FRAMES && feedPosition < frames - 1; fed++) {
                    long first = (long) feedPosition;
                    double fraction = feedPosition - first;
                    long second = Math.min(frames - 1, first + 1);
                    double l = sample(first, second, fraction, 0);
                    feed[fed * 2] = (float) l;
                    feed[fed * 2 + 1] = channels > 1 ? (float) sample(first, second, fraction, 1)
                            : (float) l;
                    feedPosition += base;
                }
                fedFrames += fed;
                NativeDsp.stretchPut(stretchHandle, feed, fed);
            }
        }
        stretchReset = false;
        stretching = stretch;
        Filter[] active = filters;
        float blockPeak = 0f;
        boolean ended = false;
        for (int i = 0; i < blockFrames; i++) {
            gain += (target - gain) * GAIN_SMOOTHING;
            double left;
            double right;
            if (stretch) {
                if (i >= have && sourceDone) {
                    ended = playing;
                    if (gain < 0.0001f || ended)
                        break;
                }
                left = i < have ? stretched[i * 2] : 0;
                right = i < have ? stretched[i * 2 + 1] : 0;
            } else {
                if (position < 0 || position >= frames - 1) {
                    ended = playing;
                    position = Math.max(0, Math.min(frames - 1, position));
                    if (gain < 0.0001f || ended)
                        break;
                }
                long first = (long) position;
                double fraction = position - first;
                long second = Math.min(frames - 1, first + 1);
                left = sample(first, second, fraction, 0);
                right = channels > 1 ? sample(first, second, fraction, 1) : left;
            }
            for (int stage = 0; stage < STAGES; stage++) {
                left = active[stage].apply(filterState[stage], 0, left);
                right = active[stage].apply(filterState[stage], 4, right);
            }
            float l = (float) left * gain;
            float r = (float) right * gain;
            mix[i * 2] += l;
            mix[i * 2 + 1] += r;
            blockPeak = Math.max(blockPeak, Math.max(Math.abs(l), Math.abs(r)));
            if (!stretch)
                position += step * nudge.nextMultiplier();
        }
        if (stretch) {
            double lag = Math.max(0, fedFrames - consumedFrames * currentSpeed) * base;
            position = Math.max(0, Math.min(frames - 1, feedPosition - lag));
        }
        cursor = position;
        if (blockPeak > peak)
            peak = blockPeak;
        if (ended) {
            playing = false;
            frozen = position;
            Runnable listener = completionListener;
            if (listener != null && callbackExecutor != null)
                callbackExecutor.execute(listener);
        }
        if (!playing && gain < 0.0001f)
            gain = 0f;
    }

    private boolean ensureStretcher(int outputRate) {
        if (stretchHandle == 0)
            stretchHandle = NativeDsp.stretchCreate(outputRate, 2);
        return stretchHandle != 0;
    }

    private double sample(long first, long second, double fraction, int channel) {
        int a = pcm.getShort((int) ((first * channels + channel) * 2));
        int b = pcm.getShort((int) ((second * channels + channel) * 2));
        return (a + (b - a) * fraction) / 32768.0;
    }

    private static Filter[] identityFilters() {
        Filter[] result = new Filter[STAGES];
        for (int i = 0; i < STAGES; i++)
            result[i] = Filter.identity();
        return result;
    }

    /** Direct-form-I biquad; state holds x1, x2, y1, y2 per channel, left then right. */
    static final class Filter {
        final double b0, b1, b2, a1, a2;

        Filter(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        static Filter identity() {
            return new Filter(1, 0, 0, 1, 0, 0);
        }

        static Filter lowShelf(double rate, double hz, double db) {
            if (Math.abs(db) < 0.01)
                return identity();
            double a = Math.pow(10, db / 40);
            double w = 2 * Math.PI * hz / rate;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / 2 * Math.sqrt(2);
            double beta = 2 * Math.sqrt(a) * alpha;
            return new Filter(
                    a * ((a + 1) - (a - 1) * cos + beta),
                    2 * a * ((a - 1) - (a + 1) * cos),
                    a * ((a + 1) - (a - 1) * cos - beta),
                    (a + 1) + (a - 1) * cos + beta,
                    -2 * ((a - 1) + (a + 1) * cos),
                    (a + 1) + (a - 1) * cos - beta);
        }

        static Filter highShelf(double rate, double hz, double db) {
            if (Math.abs(db) < 0.01)
                return identity();
            double a = Math.pow(10, db / 40);
            double w = 2 * Math.PI * hz / rate;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / 2 * Math.sqrt(2);
            double beta = 2 * Math.sqrt(a) * alpha;
            return new Filter(
                    a * ((a + 1) + (a - 1) * cos + beta),
                    -2 * a * ((a - 1) + (a + 1) * cos),
                    a * ((a + 1) + (a - 1) * cos - beta),
                    (a + 1) - (a - 1) * cos + beta,
                    2 * ((a - 1) - (a + 1) * cos),
                    (a + 1) - (a - 1) * cos - beta);
        }

        static Filter peaking(double rate, double hz, double q, double db) {
            if (Math.abs(db) < 0.01)
                return identity();
            double a = Math.pow(10, db / 40);
            double w = 2 * Math.PI * hz / rate;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / (2 * q);
            return new Filter(1 + alpha * a, -2 * cos, 1 - alpha * a,
                    1 + alpha / a, -2 * cos, 1 - alpha / a);
        }

        static Filter pass(double rate, double hz, double q, boolean highPass) {
            double w = 2 * Math.PI * Math.min(hz, rate * 0.45) / rate;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / (2 * Math.max(0.3, q));
            double b0 = highPass ? (1 + cos) / 2 : (1 - cos) / 2;
            double b1 = highPass ? -(1 + cos) : 1 - cos;
            return new Filter(b0, b1, b0, 1 + alpha, -2 * cos, 1 - alpha);
        }

        double apply(double[] state, int offset, double input) {
            double output = b0 * input + b1 * state[offset] + b2 * state[offset + 1]
                    - a1 * state[offset + 2] - a2 * state[offset + 3];
            if (Math.abs(output) < 1e-20)
                output = 0;
            state[offset + 1] = state[offset];
            state[offset] = input;
            state[offset + 3] = state[offset + 2];
            state[offset + 2] = output;
            return output;
        }
    }
}
