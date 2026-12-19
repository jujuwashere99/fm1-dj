/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class AutoCueBundleTest {
    public static void main(String[] args) throws Exception {
        int beats = 64;
        long[] anchors = new long[beats + 1];
        for (int i = 0; i < anchors.length; i++)
            anchors[i] = i * 22050L;
        BeatGrid fixed = new BeatGrid(BeatGrid.Mode.FIXED, 44100, 120, 22050, 0, 0,
                anchors[beats], 1, 1, anchors, new BeatGrid.WarpMarker[0]);
        BeatGrid dynamic = new BeatGrid(BeatGrid.Mode.DYNAMIC, 44100, 120, 22050, 0, 0,
                anchors[beats], 1, 1, anchors, new BeatGrid.WarpMarker[0]);
        int[] peaks = new int[32768];
        for (int i = 0; i < peaks.length; i++)
            peaks[i] = i >= peaks.length / 4 && i < peaks.length / 2 ? 10 : 100;
        long[] cues = AutoCueAnalyzer.find(peaks, fixed);
        if (!Arrays.equals(cues, new long[] {0, 8000, 16000}))
            throw new AssertionError("Unexpected structural cues: " + Arrays.toString(cues));
        int[] flat = new int[peaks.length];
        Arrays.fill(flat, 100);
        try {
            AutoCueAnalyzer.find(flat, fixed);
            throw new AssertionError("A track without a break was assigned a fabricated drop.");
        } catch (IOException expected) { }
        Path folder = Files.createTempDirectory("klepto-cue-test-");
        Path source = folder.resolve("track.kldj");
        Path output = folder.resolve("track.autocues.kldj");
        Path stage = Files.createDirectory(folder.resolve("staged"));
        byte[] audio = {1, 2, 3, 4};
        try {
            Properties manifest = new Properties();
            manifest.setProperty("version", "1");
            manifest.setProperty("filename", "track.wav");
            manifest.setProperty("bytes", Integer.toString(audio.length));
            manifest.setProperty("sha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(audio)));
            manifest.setProperty("sampleRate", "44100");
            manifest.setProperty("waveformBins", Integer.toString(peaks.length));
            manifest.setProperty("bpm", "120.0");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(source))) {
                zip.putNextEntry(new ZipEntry("manifest.properties"));
                manifest.store(zip, null);
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("waveform.bin"));
                for (int peak : peaks) zip.write(peak);
                zip.closeEntry();
                write(zip, "fixed-grid.bin", BeatGridCodec.encode(fixed));
                write(zip, "dynamic-grid.bin", BeatGridCodec.encode(dynamic));
                write(zip, "audio", audio);
            }
            byte[] original = Files.readAllBytes(source);
            AutoCueBundle.create(source, output);
            if (!Arrays.equals(original, Files.readAllBytes(source)))
                throw new AssertionError("Original package was changed.");
            PreparedBundle imported = PreparedBundle.stage(output.toFile(), stage.toFile());
            try {
                if (!Arrays.equals(cues, imported.cues))
                    throw new AssertionError("Cue positions did not survive packaging.");
            } finally {
                Files.delete(imported.stagedAudio.toPath());
            }
            try {
                AutoCueBundle.create(source, output);
                throw new AssertionError("Existing output was replaced.");
            } catch (IOException expected) { }
            System.out.println("Automatic cue detection, packaging and preservation passed.");
        } finally {
            Files.deleteIfExists(output);
            Files.deleteIfExists(source);
            Files.deleteIfExists(stage);
            Files.deleteIfExists(folder);
        }
    }

    private static void write(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
