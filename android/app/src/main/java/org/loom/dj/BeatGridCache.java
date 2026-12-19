/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import android.util.AtomicFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class BeatGridCache {
    private static final int MAX_CACHE_BYTES = 16 * 1024 * 1024;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private BeatGridCache() { }

    static boolean contains(File cacheDir, String identity, BeatGrid.Mode mode) {
        File file = cacheFile(cacheDir, identity, mode);
        File backup = new File(file.getPath() + ".bak");
        return file.isFile() && file.length() > 0
                || backup.isFile() && backup.length() > 0;
    }

    static BeatGrid read(File cacheDir, String identity, BeatGrid.Mode mode) throws IOException {
        File file = cacheFile(cacheDir, identity, mode);
        File backup = new File(file.getPath() + ".bak");
        if (!file.isFile() && !backup.isFile())
            return null;
        AtomicFile atomicFile = new AtomicFile(file);
        try (FileInputStream input = atomicFile.openRead()) {
            if (input.getChannel().size() > MAX_CACHE_BYTES)
                throw new IOException("Beat-grid cache file is too large.");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1)
                bytes.write(buffer, 0, count);
            return decode(bytes.toByteArray());
        }
    }

    static void write(File cacheDir, String identity, BeatGrid grid) throws IOException {
        if (grid == null)
            throw new IllegalArgumentException("A beat grid is required.");
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs())
            throw new IOException("Could not create the beat-grid cache directory.");
        AtomicFile atomicFile = new AtomicFile(cacheFile(cacheDir, identity, grid.mode));
        FileOutputStream output = atomicFile.startWrite();
        try {
            output.write(encode(grid));
            atomicFile.finishWrite(output);
        } catch (IOException | RuntimeException exception) {
            atomicFile.failWrite(output);
            throw exception;
        }
    }

    static void delete(File cacheDir, String identity) throws IOException {
        for (BeatGrid.Mode mode : BeatGrid.Mode.values())
            delete(cacheDir, identity, mode);
    }

    static void delete(File cacheDir, String identity, BeatGrid.Mode mode) throws IOException {
        File file = cacheFile(cacheDir, identity, mode);
        new AtomicFile(file).delete();
        if (file.exists() || new File(file.getPath() + ".bak").exists())
            throw new IOException("Could not remove a beat-grid cache file.");
    }

    static byte[] encode(BeatGrid grid) throws IOException {
        return BeatGridCodec.encode(grid);
    }

    static BeatGrid decode(byte[] bytes) throws IOException {
        return BeatGridCodec.decode(bytes);
    }

    static String cacheFileName(String identity, BeatGrid.Mode mode) {
        if (identity == null || mode == null)
            throw new IllegalArgumentException("A cache identity and grid mode are required.");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((identity + "\u0000" + mode.name()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            char[] name = new char["beat-grid-v1-".length() + digest.length * 2 + 4];
            String prefix = "beat-grid-v1-";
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

    private static File cacheFile(File cacheDir, String identity, BeatGrid.Mode mode) {
        return new File(cacheDir, cacheFileName(identity, mode));
    }

}
