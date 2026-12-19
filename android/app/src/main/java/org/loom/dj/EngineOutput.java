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
    static final int SAMPLE_RATE = 44100;
    private static final int BLOCK_FRAMES = 512;

    private final List<EnginePlayer> players = new CopyOnWriteArrayList<>();
    private final String name;
    private volatile AudioTrack track;
    private volatile AudioDeviceInfo device;
    private volatile EngineOutput splitCue;
    private volatile EngineOutput splitOwner;
    private AtomicBoolean stopFlag;
    private Thread thread;

    EngineOutput(String name) {
        this.name = name;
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
        return current == null || track == null ? -1 : current.getId();
    }

    AudioDeviceInfo getRoutedDevice() {
        EngineOutput owner = splitOwner;
        if (owner != null)
            return owner.getRoutedDevice();
        AudioTrack current = track;
        return current == null ? null : current.getRoutedDevice();
    }

    /** Points the output at a device, or at nothing; the mix clock keeps running either way. */
    synchronized void setDevice(AudioDeviceInfo next) {
        if (thread != null && sameDevice(device, next))
            return;
        stopThread();
        device = next;
        AudioTrack created = next == null ? null : createTrack(next);
        track = created;
        AtomicBoolean stop = new AtomicBoolean();
        stopFlag = stop;
        thread = new Thread(() -> render(created, stop), "FM1-mix-" + name);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    synchronized void close() {
        stopThread();
        device = null;
        track = null;
    }

    synchronized boolean closeForModeChange() {
        if (stopFlag != null)
            stopFlag.set(true);
        AudioTrack current = track;
        if (current != null) {
            try {
                current.pause();
            } catch (IllegalStateException exception) {
                Log.w("LoomEngine", name + " could not pause for routing change", exception);
            }
        }
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
            if (thread.isAlive()) {
                Log.e("LoomEngine", name + " mixer did not stop for routing change");
                return false;
            }
        }
        thread = null;
        stopFlag = null;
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

    private void stopThread() {
        if (stopFlag != null)
            stopFlag.set(true);
        if (thread != null) {
            try {
                thread.join(500);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        thread = null;
        stopFlag = null;
    }

    private AudioTrack createTrack(AudioDeviceInfo target) {
        try {
            int minimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0)
                return null;
            AudioTrack created = new AudioTrack.Builder()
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
        } catch (IllegalArgumentException | UnsupportedOperationException exception) {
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
        while (!stop.get()) {
            java.util.Arrays.fill(mix, 0f);
            for (EnginePlayer player : players)
                player.mixInto(mix, BLOCK_FRAMES, SAMPLE_RATE);
            EngineOutput cue = splitCue;
            if (cue != null) {
                java.util.Arrays.fill(cueMix, 0f);
                for (EnginePlayer player : cue.players)
                    player.mixInto(cueMix, BLOCK_FRAMES, SAMPLE_RATE);
                SplitterMix.combine(mix, cueMix);
                AudioDeviceInfo routed = out == null ? null : out.getRoutedDevice();
                AudioDeviceInfo expected = device;
                if (routed == null || expected == null || routed.getId() != expected.getId())
                    java.util.Arrays.fill(mix, 0f);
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
            int written = out.write(pcm, 0, pcm.length, AudioTrack.WRITE_BLOCKING);
            if (written < 0) {
                Log.w("LoomEngine", name + " output write failed: " + written);
                break;
            }
        }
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
