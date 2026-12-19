/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

public final class DesktopAnalyzerTest {
    public static void main(String[] args) throws Exception {
        if (args.length != 1)
            throw new IllegalArgumentException("Expected the path to ffmpeg.");
        Path directory = Files.createTempDirectory("klepto-desktop-test-");
        Path audio = directory.resolve("test.wav");
        Path bundle = directory.resolve("test.kldj");
        Path mp3 = directory.resolve("test.mp3");
        Path mp3Bundle = directory.resolve("test-mp3.kldj");
        Path tampered = directory.resolve("tampered.kldj");
        Path imported = directory.resolve("imported");
        try {
            int rate = DesktopAnalyzer.SAMPLE_RATE;
            int frames = rate * 12;
            byte[] pcm = new byte[frames * 4];
            for (int i = 0; i < frames; i++) {
                int offset = i % (rate / 2);
                double envelope = Math.exp(-offset / (rate * 0.025));
                short sample = offset < rate / 10
                        ? (short) (14000 * envelope * Math.sin(2 * Math.PI * 80 * offset / rate))
                        : 0;
                for (int channel = 0; channel < 2; channel++) {
                    pcm[i * 4 + channel * 2] = (byte) sample;
                    pcm[i * 4 + channel * 2 + 1] = (byte) (sample >> 8);
                }
            }
            AudioFormat format = new AudioFormat(rate, 16, 2, true, false);
            try (AudioInputStream input = new AudioInputStream(
                    new ByteArrayInputStream(pcm), format, frames)) {
                AudioSystem.write(input, AudioFileFormat.Type.WAVE, audio.toFile());
            }
            double bpm = DesktopAnalyzer.analyze(audio, bundle, Path.of(args[0]));
            if (Math.abs(bpm - 120) > 2)
                throw new AssertionError("Unexpected BPM: " + bpm);
            Files.createDirectory(imported);
            PreparedBundle staged = PreparedBundle.stage(bundle.toFile(), imported.toFile());
            BeatGrid wavGrid = staged.fixed;
            try {
                if (!Arrays.equals(Files.readAllBytes(audio), Files.readAllBytes(staged.stagedAudio.toPath())))
                    throw new AssertionError("Staged audio differs from the original.");
                if (staged.waveform.length != DesktopAnalyzer.WAVEFORM_BINS
                        || Math.abs(staged.fixed.bpm - bpm) > 0.000001)
                    throw new AssertionError("Staged analysis does not match.");
            } finally {
                Files.delete(staged.stagedAudio.toPath());
            }
            Process encoder = new ProcessBuilder(args[0], "-nostdin", "-v", "error", "-y",
                    "-i", audio.toString(), "-codec:a", "libmp3lame", "-b:a", "192k", mp3.toString())
                    .redirectErrorStream(true).start();
            byte[] encoderOutput = encoder.getInputStream().readAllBytes();
            if (encoder.waitFor() != 0)
                throw new AssertionError("MP3 encoding failed: " + new String(encoderOutput));
            double mp3Bpm = DesktopAnalyzer.analyze(mp3, mp3Bundle, Path.of(args[0]));
            PreparedBundle mp3Staged = PreparedBundle.stage(mp3Bundle.toFile(), imported.toFile());
            try {
                if (Math.abs(mp3Bpm - bpm) > 2
                        || Math.abs(mp3Staged.fixed.phaseFrame - wavGrid.phaseFrame) > rate / 10)
                    throw new AssertionError("MP3 analysis differs unexpectedly from the WAV.");
                if (!Arrays.equals(Files.readAllBytes(mp3), Files.readAllBytes(mp3Staged.stagedAudio.toPath())))
                    throw new AssertionError("Staged MP3 differs from the original.");
            } finally {
                Files.delete(mp3Staged.stagedAudio.toPath());
            }
            Path existingTrack = imported.resolve("TEST.WAV");
            byte[] sentinel = new byte[] {7, 8, 9};
            Files.write(existingTrack, sentinel);
            try {
                try {
                    PreparedBundle.stage(bundle.toFile(), imported.toFile());
                    throw new AssertionError("Case-insensitive duplicate was accepted.");
                } catch (IOException expected) {
                    if (!Arrays.equals(sentinel, Files.readAllBytes(existingTrack)))
                        throw new AssertionError("Existing phone track was changed.");
                }
            } finally {
                Files.delete(existingTrack);
            }
            try (ZipFile zip = new ZipFile(bundle.toFile());
                 ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(tampered))) {
                var entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    output.putNextEntry(new ZipEntry(entry.getName()));
                    byte[] data = zip.getInputStream(entry).readAllBytes();
                    if (entry.getName().equals("audio"))
                        data[data.length - 1] ^= 1;
                    output.write(data);
                    output.closeEntry();
                }
            }
            try {
                PreparedBundle.stage(tampered.toFile(), imported.toFile());
                throw new AssertionError("Tampered audio was accepted.");
            } catch (IOException expected) {
                try (var files = Files.list(imported)) {
                    if (files.findAny().isPresent())
                        throw new AssertionError("Failed import left staged audio behind.");
                }
            }
            try (ZipFile zip = new ZipFile(bundle.toFile())) {
                Properties manifest = new Properties();
                try (InputStream input = zip.getInputStream(zip.getEntry("manifest.properties"))) {
                    manifest.load(input);
                }
                if (!"test.wav".equals(manifest.getProperty("filename")))
                    throw new AssertionError("Track name was not retained.");
                if (zip.getEntry("waveform.bin").getSize() != DesktopAnalyzer.WAVEFORM_BINS)
                    throw new AssertionError("Waveform has the wrong size.");
                BeatGrid fixed = BeatGridCodec.decode(zip.getInputStream(zip.getEntry("fixed-grid.bin")).readAllBytes());
                BeatGrid dynamic = BeatGridCodec.decode(zip.getInputStream(zip.getEntry("dynamic-grid.bin")).readAllBytes());
                if (fixed.mode != BeatGrid.Mode.FIXED || dynamic.mode != BeatGrid.Mode.DYNAMIC)
                    throw new AssertionError("Incorrect beat-grid modes.");
                if (!Arrays.equals(Files.readAllBytes(audio), zip.getInputStream(zip.getEntry("audio")).readAllBytes()))
                    throw new AssertionError("Audio payload differs from the original.");
            }
            byte[] existing = Files.readAllBytes(bundle);
            try {
                DesktopAnalyzer.analyze(audio, bundle, Path.of(args[0]));
                throw new AssertionError("Existing bundle was overwritten.");
            } catch (IOException expected) {
                if (!Arrays.equals(existing, Files.readAllBytes(bundle)))
                    throw new AssertionError("Existing bundle was changed.");
            }
            System.out.println("WAV/MP3 analysis, duplicate preservation and tamper rejection passed.");
        } finally {
            Files.deleteIfExists(tampered);
            Files.deleteIfExists(mp3Bundle);
            Files.deleteIfExists(mp3);
            Files.deleteIfExists(bundle);
            Files.deleteIfExists(audio);
            Files.deleteIfExists(imported);
            Files.deleteIfExists(directory);
        }
    }
}
