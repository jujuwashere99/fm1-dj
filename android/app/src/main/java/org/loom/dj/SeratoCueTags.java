/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class SeratoCueTags {
    static final int CUE_COUNT = 5;
    private static final int MARKER_SIZE = 318;
    private static final int MAX_TAG_SIZE = 16 * 1024 * 1024;
    private static final int IO_BUFFER_SIZE = 64 * 1024;
    private static final byte[] MARKERS_DESCRIPTION =
            "Serato Markers_".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] MIME =
            "application/octet-stream".getBytes(StandardCharsets.ISO_8859_1);

    private SeratoCueTags() { }

    static long[] read(ContentResolver resolver, Uri uri, String name) throws IOException {
        requireMp3(name);
        try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r")) {
            if (descriptor == null)
                throw new IOException("The audio provider did not open this file for reading.");
            long size = fileSize(descriptor);
            byte[] tag = readId3Tag(descriptor, size);
            return cuesFromTag(tag);
        } catch (SecurityException exception) {
            throw new IOException("The document provider denied access to the audio file.", exception);
        }
    }

    static void write(Context context, Uri uri, String name, long[] cues) throws IOException {
        requireMp3(name);
        if (cues == null || cues.length != CUE_COUNT)
            throw new IOException("Exactly five cue positions are required.");

        File backup = File.createTempFile("serato-cue-", ".bak", context.getCacheDir());
        boolean modified = false;
        try (ParcelFileDescriptor descriptor = context.getContentResolver()
                .openFileDescriptor(uri, "rw")) {
            if (descriptor == null)
                throw new IOException("The document provider did not open this file for writing.");
            long originalSize = fileSize(descriptor);
            byte[] oldTag = readId3Tag(descriptor, originalSize);
            validateMp3Frames(descriptor, originalSize, oldTag.length);
            byte[] newTag = updateTag(oldTag, cues);
            copyToBackup(descriptor, originalSize, backup);
            try {
                rewriteFile(descriptor, originalSize, oldTag.length, newTag);
                modified = true;
            } catch (IOException exception) {
                restoreFromBackup(descriptor, backup);
                throw exception;
            } catch (ErrnoException exception) {
                restoreFromBackup(descriptor, backup);
                throw ioException("Could not sync the updated audio file", exception);
            }
        } catch (SecurityException exception) {
            if (modified)
                backup.delete();
            throw new IOException("The document provider denied in-place access to the audio file.", exception);
        } finally {
            backup.delete();
        }
    }

    static byte[] updateTag(byte[] oldTag, long[] cues) throws IOException {
        if (cues == null || cues.length != CUE_COUNT)
            throw new IOException("Exactly five cue positions are required.");
        Tag tag = parseTag(oldTag);
        byte[] markers = markersFromFrames(tag.frames);
        if (markers == null)
            markers = emptyMarkers();
        else
            markers = markers.clone();
        updateMarkers(markers, cues);

        byte[] replacement = geobFrame(tag.version, markers);
        ByteArrayOutputStream frameBytes = new ByteArrayOutputStream();
        boolean inserted = false;
        for (byte[] frame : tag.frames) {
            if (isMarkersFrame(frame)) {
                if (!inserted) {
                    frameBytes.write(replacement, 0, replacement.length);
                    inserted = true;
                }
            } else {
                frameBytes.write(frame, 0, frame.length);
            }
        }
        if (!inserted)
            frameBytes.write(replacement, 0, replacement.length);

        int bodyLength = frameBytes.size() + Math.max(1024, tag.padding);
        if (bodyLength > MAX_TAG_SIZE)
            throw new IOException("The ID3 tag is too large to update safely.");
        byte[] result = new byte[10 + bodyLength];
        result[0] = 'I';
        result[1] = 'D';
        result[2] = '3';
        result[3] = (byte) tag.version;
        result[4] = 0;
        result[5] = 0;
        writeSynchsafe(result, 6, bodyLength);
        System.arraycopy(frameBytes.toByteArray(), 0, result, 10, frameBytes.size());
        return result;
    }

    static long[] cuesFromMarkers(byte[] markers) throws IOException {
        if (markers == null || markers.length != MARKER_SIZE
                || markers[0] != 2 || markers[1] != 5
                || readBigEndian(markers, 2) != 14)
            throw new IOException("The Serato Markers_ payload is malformed.");
        long[] result = new long[CUE_COUNT];
        Arrays.fill(result, -1);
        for (int i = 0; i < CUE_COUNT; i++) {
            int offset = 6 + i * 22;
            if ((markers[offset] & 0xFF) == 0
                    && (markers[offset + 20] & 0xFF) == 1) {
                result[i] = decodeSerato32(markers, offset + 1);
            }
        }
        return result;
    }

    static long[] cuesFromTag(byte[] tagBytes) throws IOException {
        Tag tag = parseTag(tagBytes);
        byte[] markers = markersFromFrames(tag.frames);
        return markers == null ? emptyCues() : cuesFromMarkers(markers);
    }

    private static byte[] markersFromFrames(List<byte[]> frames) throws IOException {
        for (byte[] frame : frames) {
            if (!isGeob(frame) || !isMarkersFrame(frame))
                continue;
            byte[] payload = geobPayload(frame);
            int dataOffset = geobDataOffset(payload);
            if (dataOffset < 0 || payload.length - dataOffset != MARKER_SIZE)
                throw new IOException("The Serato Markers_ payload is malformed.");
            return Arrays.copyOfRange(payload, dataOffset, payload.length);
        }
        return null;
    }

    private static boolean isMarkersFrame(byte[] frame) {
        if (!isGeob(frame))
            return false;
        try {
            return description(geobPayload(frame)).equals("Serato Markers_");
        } catch (IOException exception) {
            return false;
        }
    }

    private static boolean isGeob(byte[] frame) {
        return frame.length >= 10 && frame[0] == 'G' && frame[1] == 'E'
                && frame[2] == 'O' && frame[3] == 'B';
    }

    private static byte[] geobPayload(byte[] frame) {
        return Arrays.copyOfRange(frame, 10, frame.length);
    }

    private static String description(byte[] payload) throws IOException {
        if (payload.length < 2)
            throw new IOException("The GEOB frame is truncated.");
        int encoding = payload[0] & 0xFF;
        if (encoding != 0 && encoding != 3)
            throw new IOException("Unsupported GEOB text encoding.");
        int first = terminator(payload, 1);
        int second = first < 0 ? -1 : terminator(payload, first + 1);
        int third = second < 0 ? -1 : terminator(payload, second + 1);
        if (third < 0)
            throw new IOException("The GEOB frame is truncated.");
        return new String(payload, second + 1, third - second - 1,
                encoding == 3 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
    }

    private static int geobDataOffset(byte[] payload) throws IOException {
        if (payload.length < 2)
            throw new IOException("The GEOB frame is truncated.");
        int encoding = payload[0] & 0xFF;
        if (encoding != 0 && encoding != 3)
            throw new IOException("Unsupported GEOB text encoding.");
        int first = terminator(payload, 1);
        int second = first < 0 ? -1 : terminator(payload, first + 1);
        int third = second < 0 ? -1 : terminator(payload, second + 1);
        return third < 0 ? -1 : third + 1;
    }

    private static int terminator(byte[] bytes, int start) {
        for (int i = start; i < bytes.length; i++) {
            if (bytes[i] == 0)
                return i;
        }
        return -1;
    }

    private static byte[] emptyMarkers() {
        byte[] markers = new byte[MARKER_SIZE];
        markers[0] = 2;
        markers[1] = 5;
        markers[5] = 14;
        for (int i = 0; i < 14; i++) {
            int offset = 6 + i * 22;
            Arrays.fill(markers, offset, offset + 5, (byte) 0x7F);
            markers[offset + 5] = 0x7F;
            Arrays.fill(markers, offset + 6, offset + 10, (byte) 0x7F);
            markers[offset + 10] = 0;
            Arrays.fill(markers, offset + 11, offset + 16, (byte) 0x7F);
            if (i < CUE_COUNT) {
                encodeSerato32(markers, offset + 16, 0xCC0000);
                markers[offset + 20] = 1;
            } else {
                markers[offset + 20] = 3;
            }
            markers[offset + 21] = 0;
        }
        markers[MARKER_SIZE - 4] = 7;
        markers[MARKER_SIZE - 3] = 0x7F;
        markers[MARKER_SIZE - 2] = 0x7F;
        markers[MARKER_SIZE - 1] = 0x7F;
        return markers;
    }

    private static void updateMarkers(byte[] markers, long[] cues) throws IOException {
        if (markers.length != MARKER_SIZE || markers[0] != 2 || markers[1] != 5
                || readBigEndian(markers, 2) != 14)
            throw new IOException("The Serato Markers_ payload is malformed.");
        for (int i = 0; i < CUE_COUNT; i++) {
            int offset = 6 + i * 22;
            long position = cues[i];
            if (position < 0) {
                markers[offset] = 0x7F;
                Arrays.fill(markers, offset + 1, offset + 5, (byte) 0x7F);
            } else {
                if (position > 0xFFFFFFL)
                    throw new IOException("A cue position exceeds Serato's 24-bit millisecond range.");
                markers[offset] = 0;
                encodeSerato32(markers, offset + 1, (int) position);
            }
            markers[offset + 20] = 1;
        }
    }

    private static int decodeSerato32(byte[] bytes, int offset) {
        int w = bytes[offset] & 0x7F;
        int x = bytes[offset + 1] & 0x7F;
        int y = bytes[offset + 2] & 0x7F;
        int z = bytes[offset + 3] & 0x7F;
        int a = (x >> 2) | ((w & 0x07) << 5);
        int b = (y >> 1) | ((x & 0x03) << 6);
        int c = z | ((y & 0x01) << 7);
        return (a << 16) | (b << 8) | c;
    }

    private static void encodeSerato32(byte[] bytes, int offset, int value) {
        int a = (value >> 16) & 0xFF;
        int b = (value >> 8) & 0xFF;
        int c = value & 0xFF;
        bytes[offset] = (byte) (a >> 5);
        bytes[offset + 1] = (byte) (((b >> 6) | (a << 2)) & 0x7F);
        bytes[offset + 2] = (byte) (((c >> 7) | (b << 1)) & 0x7F);
        bytes[offset + 3] = (byte) (c & 0x7F);
    }

    private static byte[] geobFrame(int version, byte[] markers) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(0);
        payload.write(MIME, 0, MIME.length);
        payload.write(0);
        payload.write(0);
        payload.write(MARKERS_DESCRIPTION, 0, MARKERS_DESCRIPTION.length);
        payload.write(0);
        payload.write(markers, 0, markers.length);
        byte[] body = payload.toByteArray();
        byte[] frame = new byte[10 + body.length];
        frame[0] = 'G';
        frame[1] = 'E';
        frame[2] = 'O';
        frame[3] = 'B';
        if (version == 4)
            writeSynchsafe(frame, 4, body.length);
        else
            writeBigEndian(frame, 4, body.length);
        System.arraycopy(body, 0, frame, 10, body.length);
        return frame;
    }

    private static Tag parseTag(byte[] bytes) throws IOException {
        if (bytes.length == 0)
            return new Tag(4, new ArrayList<>(), 1024);
        if (bytes.length < 10 || bytes[0] != 'I' || bytes[1] != 'D' || bytes[2] != '3')
            throw new IOException("This audio file has no supported MP3 ID3 tag.");
        int version = bytes[3] & 0xFF;
        if (version != 3 && version != 4)
            throw new IOException("Only ID3v2.3 and ID3v2.4 MP3 tags can be updated.");
        if (bytes[5] != 0)
            throw new IOException("This ID3 tag uses flags that cannot be preserved safely.");
        int size = readSynchsafe(bytes, 6);
        if (size > MAX_TAG_SIZE || bytes.length != size + 10)
            throw new IOException("The ID3 tag size is invalid or too large.");

        List<byte[]> frames = new ArrayList<>();
        int offset = 10;
        int end = bytes.length;
        while (offset + 10 <= end) {
            if (bytes[offset] == 0)
                break;
            for (int i = 0; i < 4; i++) {
                int c = bytes[offset + i] & 0xFF;
                if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')))
                    throw new IOException("The ID3 frame table is malformed.");
            }
            int frameSize = version == 4 ? readSynchsafe(bytes, offset + 4)
                    : readBigEndian(bytes, offset + 4);
            if (frameSize < 0 || offset + 10L + frameSize > end)
                throw new IOException("An ID3 frame extends beyond the tag.");
            int next = offset + 10 + frameSize;
            frames.add(Arrays.copyOfRange(bytes, offset, next));
            offset = next;
        }
        return new Tag(version, frames, end - offset);
    }

    private static byte[] readId3Tag(ParcelFileDescriptor descriptor, long fileSize)
            throws IOException {
        if (fileSize < 10)
            return new byte[0];
        byte[] header = readFully(descriptor, 0, 10);
        if (header[0] != 'I' || header[1] != 'D' || header[2] != '3')
            return new byte[0];
        int size = readSynchsafe(header, 6);
        if (size > MAX_TAG_SIZE || size + 10L > fileSize)
            throw new IOException("The MP3 ID3 tag size is invalid or too large.");
        return readFully(descriptor, 0, size + 10);
    }

    private static byte[] readFully(ParcelFileDescriptor descriptor, long offset, int length)
            throws IOException {
        byte[] result = new byte[length];
        int read = 0;
        try {
            while (read < length) {
                int count = Os.pread(descriptor.getFileDescriptor(), result, read,
                        length - read, offset + read);
                if (count <= 0)
                    throw new IOException("The document provider returned a truncated ID3 tag.");
                read += count;
            }
        } catch (ErrnoException exception) {
            throw ioException("This document provider does not support random access", exception);
        }
        return result;
    }

    private static void rewriteFile(ParcelFileDescriptor descriptor, long originalSize,
            int oldTagLength, byte[] newTag) throws IOException, ErrnoException {
        long delta = newTag.length - (long) oldTagLength;
        byte[] buffer = new byte[IO_BUFFER_SIZE];
        if (delta > 0) {
            Os.ftruncate(descriptor.getFileDescriptor(), originalSize + delta);
            long position = originalSize;
            while (position > oldTagLength) {
                int length = (int) Math.min(buffer.length, position - oldTagLength);
                long source = position - length;
                readInto(descriptor, source, buffer, length);
                writeFrom(descriptor, source + delta, buffer, length);
                position = source;
            }
        } else if (delta < 0) {
            long source = oldTagLength;
            while (source < originalSize) {
                int length = (int) Math.min(buffer.length, originalSize - source);
                readInto(descriptor, source, buffer, length);
                writeFrom(descriptor, source + delta, buffer, length);
                source += length;
            }
            Os.ftruncate(descriptor.getFileDescriptor(), originalSize + delta);
        }
        writeFrom(descriptor, 0, newTag, newTag.length);
        Os.fsync(descriptor.getFileDescriptor());
    }

    private static void copyToBackup(ParcelFileDescriptor descriptor, long size, File backup)
            throws IOException {
        byte[] buffer = new byte[IO_BUFFER_SIZE];
        try (FileOutputStream output = new FileOutputStream(backup)) {
            long position = 0;
            while (position < size) {
                int length = (int) Math.min(buffer.length, size - position);
                readInto(descriptor, position, buffer, length);
                output.write(buffer, 0, length);
                position += length;
            }
            output.getFD().sync();
        } catch (ErrnoException exception) {
            throw ioException("Could not create a safety copy before editing", exception);
        }
    }

    private static void restoreFromBackup(ParcelFileDescriptor descriptor, File backup)
            throws IOException {
        try (FileInputStream input = new FileInputStream(backup)) {
            Os.ftruncate(descriptor.getFileDescriptor(), 0);
            byte[] buffer = new byte[IO_BUFFER_SIZE];
            long position = 0;
            int length;
            while ((length = input.read(buffer)) != -1) {
                writeFrom(descriptor, position, buffer, length);
                position += length;
            }
            Os.ftruncate(descriptor.getFileDescriptor(), position);
            Os.fsync(descriptor.getFileDescriptor());
        } catch (ErrnoException exception) {
            throw ioException("Could not restore the audio file from its safety copy", exception);
        }
    }

    private static void readInto(ParcelFileDescriptor descriptor, long offset,
            byte[] bytes, int length) throws IOException, ErrnoException {
        int read = 0;
        while (read < length) {
            int count = Os.pread(descriptor.getFileDescriptor(), bytes, read,
                    length - read, offset + read);
            if (count <= 0)
                throw new IOException("The audio file changed while its metadata was being updated.");
            read += count;
        }
    }

    private static void writeFrom(ParcelFileDescriptor descriptor, long offset,
            byte[] bytes, int length) throws IOException, ErrnoException {
        int written = 0;
        while (written < length) {
            int count = Os.pwrite(descriptor.getFileDescriptor(), bytes, written,
                    length - written, offset + written);
            if (count <= 0)
                throw new IOException("The document provider stopped accepting file writes.");
            written += count;
        }
    }

    private static void validateMp3Frames(ParcelFileDescriptor descriptor, long fileSize,
            int audioOffset) throws IOException {
        int probeSize = (int) Math.min(64 * 1024L, fileSize - audioOffset);
        if (probeSize < 4)
            throw new IOException("The selected file does not contain MP3 audio frames.");
        byte[] probe = readFully(descriptor, audioOffset, probeSize);
        for (int i = 0; i + 3 < probe.length; i++) {
            int first = probe[i] & 0xFF;
            int second = probe[i + 1] & 0xFF;
            int third = probe[i + 2] & 0xFF;
            if (first == 0xFF && (second & 0xE0) == 0xE0
                    && ((second >> 1) & 0x03) != 0
                    && ((third >> 4) & 0x0F) != 0x0F
                    && ((third >> 2) & 0x03) != 0x03)
                return;
        }
        throw new IOException("The selected file does not contain MP3 audio frames.");
    }

    private static long fileSize(ParcelFileDescriptor descriptor) throws IOException {
        try {
            StructStat stat = Os.fstat(descriptor.getFileDescriptor());
            return stat.st_size;
        } catch (ErrnoException exception) {
            throw ioException("The document provider does not expose a seekable file", exception);
        }
    }

    private static void requireMp3(String name) throws IOException {
        if (name == null || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3"))
            throw new IOException("Embedded Serato cue editing currently supports MP3 files only.");
    }

    private static IOException ioException(String message, ErrnoException cause) {
        return new IOException(message + ": " + cause.getMessage(), cause);
    }

    private static long[] emptyCues() {
        long[] cues = new long[CUE_COUNT];
        Arrays.fill(cues, -1);
        return cues;
    }

    private static int readSynchsafe(byte[] bytes, int offset) throws IOException {
        int result = 0;
        for (int i = 0; i < 4; i++) {
            int value = bytes[offset + i] & 0xFF;
            if ((value & 0x80) != 0)
                throw new IOException("An ID3 synchsafe size is invalid.");
            result = (result << 7) | value;
        }
        return result;
    }

    private static int readBigEndian(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24) | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8) | (bytes[offset + 3] & 0xFF);
    }

    private static void writeSynchsafe(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) ((value >> 21) & 0x7F);
        bytes[offset + 1] = (byte) ((value >> 14) & 0x7F);
        bytes[offset + 2] = (byte) ((value >> 7) & 0x7F);
        bytes[offset + 3] = (byte) (value & 0x7F);
    }

    private static void writeBigEndian(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >> 24);
        bytes[offset + 1] = (byte) (value >> 16);
        bytes[offset + 2] = (byte) (value >> 8);
        bytes[offset + 3] = (byte) value;
    }

    private static final class Tag {
        final int version;
        final List<byte[]> frames;
        final int padding;

        Tag(int version, List<byte[]> frames, int padding) {
            this.version = version;
            this.frames = frames;
            this.padding = padding;
        }
    }
}
