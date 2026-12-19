/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class PreparedBundle {
    private static final long MAX_AUDIO_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int GRID_LIMIT = 16 * 1024 * 1024;
    private static final int WAVEFORM_BINS = 32768;
    private static final Set<String> ENTRIES = new HashSet<>(java.util.Arrays.asList(
            "manifest.properties", "waveform.bin", "fixed-grid.bin", "dynamic-grid.bin", "audio"));
    final String name;
    final int[] waveform;
    final BeatGrid fixed;
    final BeatGrid dynamic;
    final long[] cues;
    final File stagedAudio;

    private PreparedBundle(String name, int[] waveform, BeatGrid fixed, BeatGrid dynamic,
            long[] cues, File stagedAudio) {
        this.name = name;
        this.waveform = waveform;
        this.fixed = fixed;
        this.dynamic = dynamic;
        this.cues = cues;
        this.stagedAudio = stagedAudio;
    }

    static PreparedBundle stage(File archive, File directory) throws IOException {
        if (!directory.isDirectory())
            throw new IOException("Destination folder is unavailable.");
        File staged = null;
        boolean success = false;
        try (ZipFile zip = new ZipFile(archive)) {
            Set<String> found = new HashSet<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !ENTRIES.contains(entry.getName()) || !found.add(entry.getName()))
                    throw new IOException("Invalid or repeated package entry.");
            }
            if (!found.equals(ENTRIES))
                throw new IOException("The prepared track is incomplete.");
            Properties manifest = new Properties();
            byte[] metadata = readEntry(zip, "manifest.properties", 8192);
            manifest.load(new java.io.ByteArrayInputStream(metadata));
            if (!"1".equals(manifest.getProperty("version")))
                throw new IOException("Unsupported prepared track version.");
            String name = safeName(manifest.getProperty("filename"));
            long expectedBytes = parseLong(manifest.getProperty("bytes"), "audio length");
            if (expectedBytes <= 0 || expectedBytes > MAX_AUDIO_BYTES)
                throw new IOException("Audio length is invalid.");
            if (!Integer.toString(WAVEFORM_BINS).equals(manifest.getProperty("waveformBins")))
                throw new IOException("Waveform size is unsupported.");
            String expectedHash = manifest.getProperty("sha256", "");
            if (!expectedHash.matches("[0-9a-f]{64}"))
                throw new IOException("Track checksum is invalid.");
            String[] existing = directory.list();
            if (existing == null)
                throw new IOException("Could not read the destination folder.");
            for (String file : existing)
                if (file.equalsIgnoreCase(name))
                    throw new IOException("Track already exists; skipped: " + name);
            byte[] packed = readEntry(zip, "waveform.bin", WAVEFORM_BINS);
            if (packed.length != WAVEFORM_BINS)
                throw new IOException("Waveform is incomplete.");
            int[] waveform = new int[packed.length];
            for (int i = 0; i < packed.length; i++) {
                waveform[i] = packed[i] & 255;
                if (waveform[i] > 127)
                    throw new IOException("Waveform data is invalid.");
            }
            BeatGrid fixed = BeatGridCodec.decode(readEntry(zip, "fixed-grid.bin", GRID_LIMIT));
            BeatGrid dynamic = BeatGridCodec.decode(readEntry(zip, "dynamic-grid.bin", GRID_LIMIT));
            long sampleRate = parseLong(manifest.getProperty("sampleRate"), "sample rate");
            double bpm;
            try {
                bpm = Double.parseDouble(manifest.getProperty("bpm", ""));
            } catch (NumberFormatException exception) {
                throw new IOException("BPM is invalid.", exception);
            }
            if (fixed.mode != BeatGrid.Mode.FIXED || dynamic.mode != BeatGrid.Mode.DYNAMIC
                    || fixed.sampleRate != sampleRate || dynamic.sampleRate != sampleRate
                    || Math.abs(fixed.bpm - bpm) > 0.000001
                    || Math.abs(dynamic.bpm - bpm) > 0.000001 || !Double.isFinite(bpm))
                throw new IOException("Beat grids do not match the track manifest.");
            long[] cues = null;
            boolean hasCues = manifest.containsKey("cue0Ms") || manifest.containsKey("cue1Ms")
                    || manifest.containsKey("cue2Ms");
            if (hasCues) {
                cues = new long[3];
                long durationMs = Math.round(fixed.durationFrames * 1000.0 / fixed.sampleRate);
                for (int i = 0; i < cues.length; i++) {
                    cues[i] = parseLong(manifest.getProperty("cue" + i + "Ms"), "cue position");
                    if (cues[i] < 0 || cues[i] >= durationMs
                            || cues[i] > Integer.MAX_VALUE || (i > 0 && cues[i] <= cues[i - 1]))
                        throw new IOException("Automatic cue positions are invalid.");
                }
            }
            staged = File.createTempFile(".klepto-import-", ".tmp", directory);
            MessageDigest digest = newDigest();
            long total = 0;
            try (InputStream input = new DigestInputStream(zip.getInputStream(zip.getEntry("audio")), digest);
                 FileOutputStream output = new FileOutputStream(staged)) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > expectedBytes)
                        throw new IOException("Audio exceeds its declared length.");
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (total != expectedBytes || !hex(digest.digest()).equals(expectedHash))
                throw new IOException("Audio checksum or length did not match.");
            success = true;
            return new PreparedBundle(name, waveform, fixed, dynamic, cues, staged);
        } finally {
            if (!success && staged != null && staged.exists() && !staged.delete())
                throw new IOException("Could not remove the incomplete import: " + staged);
        }
    }

    static String safeName(String name) throws IOException {
        if (name == null || name.isEmpty() || name.length() > 180
                || name.equals(".") || name.equals("..") || name.startsWith(".")
                || name.contains("/") || name.contains("\\"))
            throw new IOException("Invalid file or folder name.");
        for (int i = 0; i < name.length(); i++)
            if (Character.isISOControl(name.charAt(i)))
                throw new IOException("Invalid file or folder name.");
        return name;
    }

    static String safeFolderPath(String path) throws IOException {
        if (path == null || path.length() > 1024 || path.isEmpty())
            throw new IOException("Invalid destination folder path.");
        String[] parts = path.split("/", -1);
        if (parts.length > 16)
            throw new IOException("Destination folder is nested too deeply.");
        for (String part : parts)
            safeName(part);
        return path;
    }

    private static byte[] readEntry(ZipFile zip, String name, int maxBytes) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > maxBytes)
            throw new IOException("Invalid package entry: " + name);
        try (InputStream input = zip.getInputStream(entry);
             ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (result.size() + count > maxBytes)
                    throw new IOException("Package entry is too large: " + name);
                result.write(buffer, 0, count);
            }
            return result.toByteArray();
        }
    }

    private static long parseLong(String value, String label) throws IOException {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new IOException("Invalid " + label + ".", exception);
        }
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private static String hex(byte[] value) {
        StringBuilder text = new StringBuilder(value.length * 2);
        for (byte b : value)
            text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return text.toString();
    }
}
