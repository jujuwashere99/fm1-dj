/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.io.RandomAccessFile;
import java.util.concurrent.locks.LockSupport;

final class PcmScratchPlayer implements AutoCloseable {
    private static final float CUE_HEADROOM = 0.65f;

    interface Listener {
        void onPosition(int positionMs);
        void onError(String message);
    }

    private static final int FRAMES_PER_BLOCK = 256;
    private final ByteBuffer pcm;
    private final int sampleRate;
    private final int channels;
    private final long frameCount;
    private final Listener listener;
    private final Object stateLock = new Object();
    private final Object outputLock = new Object();
    private volatile boolean running = true;
    private volatile boolean playing = true;
    private volatile double rate;
    private volatile double cursor;
    private volatile float masterGain;
    private volatile float cueGain = CUE_HEADROOM;
    private volatile AudioTrack cueTrack;
    private final AudioTrack masterTrack;
    private final Thread renderThread;

    PcmScratchPlayer(File file, int sampleRate, int channels, long startFrame, double rate,
            AudioDeviceInfo masterDevice, AudioDeviceInfo cueDevice, boolean cueEnabled,
            float masterGain, Listener listener) throws IOException {
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.frameCount = file.length() / (channels * 2L);
        this.cursor = Math.max(0, Math.min(frameCount - 1, startFrame));
        this.rate = rate;
        this.masterGain = masterGain;
        this.listener = listener;
        if (file.length() == 0 || file.length() > Integer.MAX_VALUE)
            throw new IOException("Track is too large for the DVS audio cache.");
        try (RandomAccessFile pcmFile = new RandomAccessFile(file, "r");
                FileChannel channel = pcmFile.getChannel()) {
            pcm = channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
                    .order(ByteOrder.LITTLE_ENDIAN);
        }
        masterTrack = createOutput(sampleRate, channels, masterDevice, masterGain);
        try {
            if (cueEnabled && cueDevice != null)
                cueTrack = createOutput(sampleRate, channels, cueDevice, cueGain);
            masterTrack.play();
            if (cueTrack != null)
                cueTrack.play();
        } catch (IOException | RuntimeException exception) {
            releaseTrack(masterTrack);
            if (cueTrack != null)
                releaseTrack(cueTrack);
            throw exception;
        }
        renderThread = new Thread(this::render, "FM1-DVS-audio");
        renderThread.setPriority(Thread.MAX_PRIORITY);
        renderThread.start();
    }

    void setRate(double value) {
        rate = Math.max(-3.0, Math.min(3.0, value));
    }

    void setMasterGain(float value) {
        masterGain = Math.max(0f, Math.min(1f, value));
        masterTrack.setVolume(masterGain);
    }

    void setCueGain(float value) {
        cueGain = Math.max(0f, Math.min(1f, value));
        AudioTrack track = cueTrack;
        if (track != null)
            track.setVolume(cueGain);
    }

    void setCueEnabled(boolean enabled, AudioDeviceInfo device) {
        if (!enabled) {
            AudioTrack old;
            synchronized (outputLock) {
                old = cueTrack;
                cueTrack = null;
            }
            if (old != null)
                releaseTrack(old);
            return;
        }
        if (cueTrack != null || device == null)
            return;
        AudioTrack created = null;
        try {
            created = createOutput(sampleRate, channels, device, cueGain);
            created.play();
            synchronized (outputLock) {
                if (!running || cueTrack != null) {
                    releaseTrack(created);
                    return;
                }
                cueTrack = created;
            }
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            if (created != null)
                releaseTrack(created);
            listener.onError("FM-1 headphone cue unavailable: " + exception.getMessage());
        }
    }

    int getPositionMs() {
        return (int) Math.max(0, Math.min(frameCount * 1000L / sampleRate,
                cursor * 1000.0 / sampleRate));
    }

    private AudioTrack createOutput(int rate, int channelCount, AudioDeviceInfo device, float gain)
            throws IOException {
        int channelMask = channelCount == 1
                ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minBuffer = AudioTrack.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0)
            throw new IOException("Android could not configure a PCM output.");
        AudioAttributes.Builder audioAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            audioAttributes.setFlags(AudioAttributes.FLAG_LOW_LATENCY);
        AudioTrack.Builder builder = new AudioTrack.Builder()
                .setAudioAttributes(audioAttributes.build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setChannelMask(channelMask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(Math.max(minBuffer, FRAMES_PER_BLOCK * channelCount * 2))
                .setTransferMode(AudioTrack.MODE_STREAM);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        AudioTrack track = builder.build();
        if (track.getState() != AudioTrack.STATE_INITIALIZED) {
            track.release();
            throw new IOException("Android did not initialize the PCM output.");
        }
        if (device != null && !track.setPreferredDevice(device)) {
            track.release();
            throw new IOException("Android rejected the selected audio output.");
        }
        track.setVolume(gain);
        AudioDeviceInfo routed = track.getRoutedDevice();
        if (device != null && routed != null && routed.getId() != device.getId()) {
            track.setVolume(0f);
            track.release();
            throw new IOException("Android selected a different audio output.");
        }
        return track;
    }

    private void render() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        short[] output = new short[FRAMES_PER_BLOCK * channels];
        long lastUpdate = 0;
        while (running && playing) {
            double blockStart;
            double blockRate;
            synchronized (stateLock) {
                blockStart = cursor;
                blockRate = rate;
            }
            for (int frame = 0; frame < FRAMES_PER_BLOCK; frame++) {
                double sourceFrame = blockStart + blockRate * frame;
                if (sourceFrame < 0 || sourceFrame >= frameCount - 1) {
                    synchronized (stateLock) {
                        cursor = Math.max(0, Math.min(frameCount - 1, sourceFrame));
                    }
                    playing = false;
                    listener.onPosition(getPositionMs());
                    break;
                }
                long first = (long) sourceFrame;
                long second = Math.min(frameCount - 1, first + 1);
                double fraction = sourceFrame - first;
                for (int channel = 0; channel < channels; channel++) {
                    int a = pcm.getShort((int) ((first * channels + channel) * 2));
                    int b = pcm.getShort((int) ((second * channels + channel) * 2));
                    output[frame * channels + channel] = (short) Math.max(Short.MIN_VALUE,
                            Math.min(Short.MAX_VALUE, Math.round(a + (b - a) * fraction)));
                }
            }
            if (!playing)
                break;
            int samples = FRAMES_PER_BLOCK * channels;
            boolean writeFailed = false;
            try {
                synchronized (outputLock) {
                    if (!running || !playing)
                        break;
                    AudioTrack cue = cueTrack;
                    int masterOffset = 0;
                    int cueOffset = 0;
                    while (running && playing
                            && (masterOffset < samples || (cue != null && cueOffset < samples))) {
                        boolean progressed = false;
                        if (masterOffset < samples) {
                            int written = masterTrack.write(output, masterOffset,
                                    samples - masterOffset, AudioTrack.WRITE_NON_BLOCKING);
                            if (written < 0) {
                                playing = false;
                                listener.onError("DVS master audio stopped: " + written);
                                writeFailed = true;
                                break;
                            }
                            masterOffset += written;
                            progressed |= written > 0;
                        }
                        if (cue != null && cueOffset < samples) {
                            int written = cue.write(output, cueOffset,
                                    samples - cueOffset, AudioTrack.WRITE_NON_BLOCKING);
                            if (written < 0) {
                                playing = false;
                                listener.onError("DVS headphone audio stopped: " + written);
                                writeFailed = true;
                                break;
                            }
                            cueOffset += written;
                            progressed |= written > 0;
                        }
                        if (!progressed)
                            LockSupport.parkNanos(200_000L);
                    }
                }
            } catch (IllegalStateException exception) {
                playing = false;
                listener.onError("DVS audio output stopped: " + exception.getMessage());
                break;
            }
            if (writeFailed || !running || !playing)
                break;
            synchronized (stateLock) {
                cursor = blockStart + blockRate * FRAMES_PER_BLOCK;
            }
            long now = System.nanoTime();
            if (now - lastUpdate >= 50_000_000L) {
                listener.onPosition(getPositionMs());
                lastUpdate = now;
            }
        }
    }

    @Override
    public void close() {
        running = false;
        playing = false;
        synchronized (outputLock) {
            AudioTrack cue = cueTrack;
            cueTrack = null;
            releaseTrack(masterTrack);
            if (cue != null)
                releaseTrack(cue);
        }
        try {
            renderThread.join(250);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void releaseTrack(AudioTrack track) {
        try {
            track.pause();
            track.flush();
            track.stop();
        } catch (IllegalStateException ignored) {
            // Track may not have started yet.
        } finally {
            track.release();
        }
    }
}
