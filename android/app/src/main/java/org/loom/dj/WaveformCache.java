/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.util.AtomicFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class WaveformCache {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private WaveformCache() { }

    static byte[] pack(int[] waveform) {
        if (waveform == null)
            throw new IllegalArgumentException("A waveform is required.");
        byte[] packed = new byte[waveform.length];
        for (int i = 0; i < waveform.length; i++)
            packed[i] = (byte) Math.max(0, Math.min(127, waveform[i]));
        return packed;
    }

    static int[] unpack(byte[] packed, int expectedBins) {
        if (packed == null || expectedBins < 0 || packed.length != expectedBins)
            return null;
        int[] waveform = new int[expectedBins];
        for (int i = 0; i < packed.length; i++) {
            int value = packed[i] & 0xFF;
            if (value > 127)
                return null;
            waveform[i] = value;
        }
        return waveform;
    }

    static boolean contains(File cacheDir, String identity, int expectedBins) {
        File base = cacheFile(cacheDir, identity);
        File backup = new File(base.getPath() + ".bak");
        return base.isFile() && base.length() == expectedBins
                || backup.isFile() && backup.length() == expectedBins;
    }

    static int[] read(File cacheDir, String identity, int expectedBins) throws IOException {
        File base = cacheFile(cacheDir, identity);
        if (!contains(cacheDir, identity, expectedBins))
            return null;
        AtomicFile atomicFile = new AtomicFile(base);
        byte[] packed = new byte[expectedBins];
        try (FileInputStream input = atomicFile.openRead()) {
            int offset = 0;
            while (offset < packed.length) {
                int count = input.read(packed, offset, packed.length - offset);
                if (count < 0)
                    break;
                offset += count;
            }
            if (offset != packed.length || input.read() != -1) {
                atomicFile.delete();
                return null;
            }
        }
        int[] waveform = unpack(packed, expectedBins);
        if (waveform == null)
            atomicFile.delete();
        return waveform;
    }

    static void write(File cacheDir, String identity, int[] waveform) throws IOException {
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs())
            throw new IOException("Could not create the waveform cache directory.");
        AtomicFile atomicFile = new AtomicFile(cacheFile(cacheDir, identity));
        FileOutputStream output = atomicFile.startWrite();
        try {
            output.write(pack(waveform));
            atomicFile.finishWrite(output);
        } catch (IOException | RuntimeException exception) {
            atomicFile.failWrite(output);
            throw exception;
        }
    }

    static void delete(File cacheDir, String identity) throws IOException {
        File base = cacheFile(cacheDir, identity);
        new AtomicFile(base).delete();
        if (base.exists() || new File(base.getPath() + ".bak").exists())
            throw new IOException("Could not remove the waveform cache file.");
    }

    static String cacheFileName(String identity) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8));
            char[] name = new char["waveform-v1-".length() + digest.length * 2 + 4];
            String prefix = "waveform-v1-";
            prefix.getChars(0, prefix.length(), name, 0);
            int offset = prefix.length();
            for (byte value : digest) {
                int unsigned = value & 0xFF;
                name[offset++] = HEX[unsigned >>> 4];
                name[offset++] = HEX[unsigned & 0x0F];
            }
            ".bin".getChars(0, 4, name, offset);
            return new String(name);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private static File cacheFile(File cacheDir, String identity) {
        return new File(cacheDir, cacheFileName(identity));
    }
}
