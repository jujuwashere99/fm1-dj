/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class DesktopAnalyzer {
    static final int SAMPLE_RATE = 44100;
    static final int CHANNELS = 2;
    static final int WAVEFORM_BINS = 32768;
    private static final long BPM_LIMIT_US = 120_000_000L;

    private DesktopAnalyzer() { }

    static double analyze(Path audio, Path destination, Path ffmpeg) throws IOException, InterruptedException {
        if (!Files.isRegularFile(audio) || !Files.isReadable(audio))
            throw new IOException("Track is not a readable file: " + audio);
        if (Files.exists(destination))
            throw new IOException("Destination already exists: " + destination);
        byte[] before = digest(audio);
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null || !Files.isDirectory(parent))
            throw new IOException("Choose an existing destination folder.");
        Path pcm = Files.createTempFile("klepto-analysis-", ".pcm");
        Path errorLog = Files.createTempFile("klepto-ffmpeg-", ".log");
        Path bundle = Files.createTempFile(parent, ".klepto-", ".tmp");
        try {
            Process process = new ProcessBuilder(ffmpeg.toString(), "-nostdin", "-v", "error",
                    "-i", audio.toAbsolutePath().toString(), "-map", "0:a:0", "-vn",
                    "-ac", Integer.toString(CHANNELS), "-ar", Integer.toString(SAMPLE_RATE),
                    "-acodec", "pcm_s16le", "-f", "s16le", "-y", pcm.toString())
                    .redirectError(errorLog.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            int exit;
            try {
                exit = process.waitFor();
            } catch (InterruptedException exception) {
                process.destroyForcibly();
                throw exception;
            }
            if (exit != 0)
                throw new IOException("Audio decoding failed: " + Files.readString(errorLog).trim());
            PcmAnalysis.Result result = PcmAnalysis.analyze(pcm.toFile(), SAMPLE_RATE, CHANNELS,
                    WAVEFORM_BINS, true, BPM_LIMIT_US, 0, Thread.currentThread()::isInterrupted);
            if (result == null)
                throw new InterruptedException("Analysis cancelled.");
            if (result.fixedBeatGrid == null || result.dynamicBeatGrid == null)
                throw new IOException("No confident BPM or beat grid was detected; track was not packaged.");
            Properties manifest = new Properties();
            manifest.setProperty("version", "1");
            manifest.setProperty("filename", audio.getFileName().toString());
            manifest.setProperty("sha256", HexFormat.of().formatHex(before));
            manifest.setProperty("bytes", Long.toString(Files.size(audio)));
            manifest.setProperty("sampleRate", Integer.toString(SAMPLE_RATE));
            manifest.setProperty("waveformBins", Integer.toString(WAVEFORM_BINS));
            manifest.setProperty("bpm", Double.toString(result.fixedBeatGrid.bpm));
            MessageDigest payloadDigest = newDigest();
            try (OutputStream file = Files.newOutputStream(bundle);
                 ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(file))) {
                zip.putNextEntry(new ZipEntry("manifest.properties"));
                manifest.store(zip, "Klepto DJ track analysis");
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("waveform.bin"));
                for (int value : result.waveform)
                    zip.write(value);
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("fixed-grid.bin"));
                zip.write(BeatGridCodec.encode(result.fixedBeatGrid));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("dynamic-grid.bin"));
                zip.write(BeatGridCodec.encode(result.dynamicBeatGrid));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("audio"));
                try (InputStream input = new DigestInputStream(Files.newInputStream(audio), payloadDigest)) {
                    input.transferTo(zip);
                }
                zip.closeEntry();
            }
            if (!MessageDigest.isEqual(before, payloadDigest.digest())
                    || !MessageDigest.isEqual(before, digest(audio)))
                throw new IOException("Track changed during analysis; nothing was saved.");
            Files.move(bundle, destination);
            return result.fixedBeatGrid.bpm;
        } finally {
            Files.deleteIfExists(pcm);
            Files.deleteIfExists(errorLog);
            Files.deleteIfExists(bundle);
        }
    }

    private static byte[] digest(Path file) throws IOException {
        MessageDigest digest = newDigest();
        try (InputStream input = new DigestInputStream(
                new BufferedInputStream(Files.newInputStream(file)), digest)) {
            byte[] buffer = new byte[65536];
            while (input.read(buffer) != -1) { }
        }
        return digest.digest();
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
