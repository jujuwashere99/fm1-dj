/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

final class BeatGridCodec {
    private static final int MAGIC = 0x42475244;
    private static final int VERSION = 1;
    private static final int MAX_BEATS = 1_000_000;
    private static final int MAX_CACHE_BYTES = 16 * 1024 * 1024;

    private BeatGridCodec() { }

    static byte[] encode(BeatGrid grid) throws IOException {
        validate(grid);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(
                80 + grid.beatFrames.length * Long.BYTES
                        + grid.warpMarkers.length * Long.BYTES * 2);
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeByte(grid.mode.ordinal());
            output.writeInt(grid.sampleRate);
            output.writeDouble(grid.bpm);
            output.writeDouble(grid.samplesPerBeat);
            output.writeLong(grid.phaseFrame);
            output.writeLong(grid.downbeatFrame);
            output.writeLong(grid.durationFrames);
            output.writeDouble(grid.tempoConfidence);
            output.writeDouble(grid.downbeatConfidence);
            output.writeInt(grid.beatFrames.length);
            for (long frame : grid.beatFrames)
                output.writeLong(frame);
            output.writeInt(grid.warpMarkers.length);
            for (BeatGrid.WarpMarker marker : grid.warpMarkers) {
                output.writeLong(marker.beatIndex);
                output.writeLong(marker.sampleFrame);
            }
        }
        return bytes.toByteArray();
    }

    static BeatGrid decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length > MAX_CACHE_BYTES)
            throw new IOException("Beat-grid cache data is missing or too large.");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != MAGIC || input.readInt() != VERSION)
                throw new IOException("Beat-grid cache version is invalid.");
            int modeOrdinal = input.readUnsignedByte();
            if (modeOrdinal >= BeatGrid.Mode.values().length)
                throw new IOException("Beat-grid mode is invalid.");
            BeatGrid.Mode mode = BeatGrid.Mode.values()[modeOrdinal];
            int sampleRate = input.readInt();
            double bpm = input.readDouble();
            double samplesPerBeat = input.readDouble();
            long phaseFrame = input.readLong();
            long downbeatFrame = input.readLong();
            long durationFrames = input.readLong();
            double tempoConfidence = input.readDouble();
            double downbeatConfidence = input.readDouble();
            int beatCount = input.readInt();
            if (beatCount < 1 || beatCount > MAX_BEATS
                    || beatCount > input.available() / Long.BYTES)
                throw new IOException("Beat-grid anchor count is invalid.");
            long[] beatFrames = new long[beatCount];
            for (int i = 0; i < beatCount; i++)
                beatFrames[i] = input.readLong();
            int markerCount = input.readInt();
            if (markerCount < 0 || markerCount > beatCount + 2
                    || markerCount > input.available() / (Long.BYTES * 2))
                throw new IOException("Beat-grid warp-marker count is invalid.");
            BeatGrid.WarpMarker[] markers = new BeatGrid.WarpMarker[markerCount];
            for (int i = 0; i < markerCount; i++)
                markers[i] = new BeatGrid.WarpMarker(input.readLong(), input.readLong());
            if (input.read() != -1)
                throw new IOException("Beat-grid cache contains trailing data.");
            BeatGrid grid = new BeatGrid(mode, sampleRate, bpm, samplesPerBeat,
                    phaseFrame, downbeatFrame, durationFrames,
                    tempoConfidence, downbeatConfidence, beatFrames, markers);
            validate(grid);
            return grid;
        } catch (IndexOutOfBoundsException | IllegalArgumentException exception) {
            throw new IOException("Beat-grid cache values are invalid.", exception);
        }
    }

    private static void validate(BeatGrid grid) throws IOException {
        if (grid.mode == null || grid.sampleRate <= 0
                || !isPositiveFinite(grid.bpm) || grid.bpm < 70 || grid.bpm > 180
                || !isPositiveFinite(grid.samplesPerBeat)
                || Math.abs(grid.sampleRate * 60.0 / grid.samplesPerBeat - grid.bpm) > 0.001
                || grid.phaseFrame < 0 || grid.durationFrames < grid.phaseFrame
                || grid.downbeatFrame < -1
                || grid.downbeatFrame >= 0 && grid.downbeatFrame != grid.phaseFrame
                || !isUnitInterval(grid.tempoConfidence)
                || !isUnitInterval(grid.downbeatConfidence)
                || grid.beatFrames.length < 1 || grid.beatFrames.length > MAX_BEATS
                || grid.beatFrames[0] != grid.phaseFrame
                || grid.warpMarkers.length > grid.beatFrames.length + 2)
            throw new IOException("Beat-grid cache values are invalid.");
        long previousFrame = -1;
        for (long frame : grid.beatFrames) {
            if (frame <= previousFrame || frame > grid.durationFrames)
                throw new IOException("Beat-grid sample frames are not increasing.");
            previousFrame = frame;
        }
        long previousBeat = -1;
        previousFrame = -1;
        for (BeatGrid.WarpMarker marker : grid.warpMarkers) {
            if (marker.beatIndex <= previousBeat || marker.beatIndex >= grid.beatFrames.length
                    || marker.sampleFrame <= previousFrame
                    || marker.sampleFrame > grid.durationFrames
                    || grid.beatFrames[(int) marker.beatIndex] != marker.sampleFrame)
                throw new IOException("Beat-grid warp markers are not increasing.");
            previousBeat = marker.beatIndex;
            previousFrame = marker.sampleFrame;
        }
        if (grid.mode == BeatGrid.Mode.FIXED && grid.warpMarkers.length != 0)
            throw new IOException("Fixed beat grids cannot contain warp markers.");
    }

    private static boolean isPositiveFinite(double value) {
        return value > 0 && Double.isFinite(value);
    }

    private static boolean isUnitInterval(double value) {
        return value >= 0 && value <= 1 && Double.isFinite(value);
    }
}
