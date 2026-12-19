/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;
import android.util.Log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One continuously running Android output stream that mixes every deck voice routed to it.
 * Because the stream is never stopped while decks play, pause or load tracks, Android never
 * re-routes the other deck's audio.
 */
final class EngineOutput {
    interface FailureListener {
        void onFailure(EngineOutput output, String message);
    }

    static final int SAMPLE_RATE = 44100;
    private static final int BLOCK_FRAMES = 512;

    private final List<EnginePlayer> players = new CopyOnWriteArrayList<>();
    private final String name;
    private final FailureListener failureListener;
    private volatile AudioTrack track;
    private volatile AudioDeviceInfo device;
    private volatile EngineOutput splitCue;
    private volatile EngineOutput splitOwner;
    private AtomicBoolean stopFlag;
    private Thread thread;
    private volatile boolean failed;

    EngineOutput(String name, FailureListener failureListener) {
        this.name = name;
        this.failureListener = failureListener;
    }

    boolean hasFailed() {
        return failed;
    }

    void add(EnginePlayer player) {
        players.add(player);
    }

    void remove(EnginePlayer player) {
        players.remove(player);
    }

    int deviceId() {
        EngineOutput owner = splitOwner;
        if (owner != null)
            return owner.deviceId();
        AudioDeviceInfo current = device;
        return current == null || track == null || failed ? -1 : current.getId();
    }

    AudioDeviceInfo getRoutedDevice() {
        EngineOutput owner = splitOwner;
        if (owner != null)
            return owner.getRoutedDevice();
        AudioTrack current = track;
        return current == null || failed ? null : current.getRoutedDevice();
    }

    /** Points the output at a device, or at nothing; the mix clock keeps running either way. */
    synchronized boolean setDevice(AudioDeviceInfo next) {
        if (thread != null && thread.isAlive() && !failed && sameDevice(device, next))
            return true;
        if (!stopThread())
            return false;
        device = next;
        AudioTrack created = next == null ? null : createTrack(next);
        track = created;
        if (next != null && created == null) {
            reportFailure("could not open the selected audio output");
            return false;
        }
        failed = false;
        AtomicBoolean stop = new AtomicBoolean();
        stopFlag = stop;
        thread = new Thread(() -> render(created, stop), "FM1-mix-" + name);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        return true;
    }

    synchronized void close() {
        if (stopThread()) {
            device = null;
            track = null;
        }
    }

    synchronized boolean closeForModeChange() {
        if (!stopThread())
            return false;
        track = null;
        device = null;
        return true;
    }

    void setSplitter(EngineOutput cue) {
        if (thread != null || (cue != null && cue.thread != null))
            throw new IllegalStateException("Stop both output mixers before changing splitter mode.");
        EngineOutput previous = splitCue;
        if (previous != null)
            previous.splitOwner = null;
        splitCue = cue;
        if (cue != null)
            cue.splitOwner = this;
    }

    private static boolean sameDevice(AudioDeviceInfo a, AudioDeviceInfo b) {
        return a == null ? b == null : b != null && a.getId() == b.getId();
    }

    private boolean stopThread() {
        if (stopFlag != null)
            stopFlag.set(true);
        AudioTrack current = track;
        if (current != null && thread != null && thread.isAlive()) {
            try {
                current.pause();
            } catch (IllegalStateException exception) {
                Log.w("LoomEngine", name + " could not pause while stopping", exception);
            }
        }
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                reportFailure("mixer stop was interrupted");
                return false;
            }
            if (thread.isAlive()) {
                reportFailure("mixer did not stop; refusing to start another");
                return false;
            }
        }
        thread = null;
        stopFlag = null;
        track = null;
        return true;
    }

    private void reportFailure(String message) {
        failed = true;
        Log.e("LoomEngine", name + " " + message);
        failureListener.onFailure(this, name + " " + message);
    }

    private AudioTrack createTrack(AudioDeviceInfo target) {
        AudioTrack created = null;
        try {
            int minimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0)
                return null;
            created = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minimum, BLOCK_FRAMES * 4 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (created.getState() != AudioTrack.STATE_INITIALIZED || !created.setPreferredDevice(target)) {
                created.release();
                return null;
            }
            created.play();
            return created;
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException exception) {
            if (created != null)
                created.release();
            Log.w("LoomEngine", name + " output unavailable: " + exception.getMessage());
            return null;
        }
    }

    private void render(AudioTrack out, AtomicBoolean stop) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        float[] mix = new float[BLOCK_FRAMES * 2];
        float[] cueMix = new float[BLOCK_FRAMES * 2];
        short[] pcm = new short[BLOCK_FRAMES * 2];
        long blockNanos = BLOCK_FRAMES * 1_000_000_000L / SAMPLE_RATE;
        long next = System.nanoTime();
        try {
            while (!stop.get()) {
                if (out != null) {
                    AudioDeviceInfo routed = out.getRoutedDevice();
                    AudioDeviceInfo expected = device;
                    if (routed == null || expected == null || routed.getId() != expected.getId()) {
                        java.util.Arrays.fill(pcm, (short) 0);
                        if (!writeBlock(out, pcm, stop))
                            break;
                        continue;
                    }
                }
                java.util.Arrays.fill(mix, 0f);
                for (EnginePlayer player : players)
                    player.mixInto(mix, BLOCK_FRAMES, SAMPLE_RATE);
                EngineOutput cue = splitCue;
                if (cue != null) {
                    java.util.Arrays.fill(cueMix, 0f);
                    for (EnginePlayer player : cue.players)
                        player.mixInto(cueMix, BLOCK_FRAMES, SAMPLE_RATE);
                    SplitterMix.combine(mix, cueMix);
                }
                if (out == null) {
                    next += blockNanos;
                    long wait = next - System.nanoTime();
                    if (wait > 0)
                        java.util.concurrent.locks.LockSupport.parkNanos(wait);
                    continue;
                }
                for (int i = 0; i < mix.length; i++) {
                    float value = Math.max(-1f, Math.min(1f, mix[i]));
                    pcm[i] = (short) (value * 32767f);
                }
                if (!writeBlock(out, pcm, stop))
                    break;
            }
        } catch (IllegalStateException exception) {
            if (!stop.get())
                reportFailure("audio stream stopped: " + exception.getMessage());
        } finally {
            if (out != null) {
                try {
                    out.pause();
                    out.flush();
                    out.stop();
                } catch (IllegalStateException ignored) {
                    // Already stopped.
                }
                out.release();
            }
        }
    }

    private boolean writeBlock(AudioTrack out, short[] pcm, AtomicBoolean stop) {
        try {
            int offset = 0;
            while (offset < pcm.length && !stop.get()) {
                int written = out.write(pcm, offset, pcm.length - offset, AudioTrack.WRITE_BLOCKING);
                if (written <= 0) {
                    if (!stop.get())
                        reportFailure("output write failed (" + written + ")");
                    return false;
                }
                offset += written;
            }
            return !stop.get();
        } catch (IllegalStateException | IllegalArgumentException exception) {
            if (!stop.get())
                reportFailure("output write failed: " + exception.getMessage());
            return false;
        }
    }
}
