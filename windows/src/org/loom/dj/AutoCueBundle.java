/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class AutoCueBundle {
    private AutoCueBundle() { }

    static long[] create(Path original, Path destination) throws IOException {
        if (Files.exists(destination))
            throw new IOException("Automatic-cue package already exists; skipped.");
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null || !Files.isDirectory(parent))
            throw new IOException("Prepared folder is unavailable.");
        byte[] before = digest(original);
        Path staging = null;
        Path result = null;
        PreparedBundle prepared = null;
        try {
            staging = Files.createTempDirectory("klepto-cue-analysis-");
            result = Files.createTempFile(parent, ".klepto-cues-", ".tmp");
            prepared = PreparedBundle.stage(original.toFile(), staging.toFile());
            if (prepared.cues != null)
                throw new IOException("Package already contains cues; skipped.");
            long[] cues = AutoCueAnalyzer.find(prepared.waveform, prepared.fixed);
            try (ZipFile zip = new ZipFile(original.toFile());
                 ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(result))) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    output.putNextEntry(new ZipEntry(entry.getName()));
                    try (InputStream input = zip.getInputStream(entry)) {
                        if ("manifest.properties".equals(entry.getName())) {
                            Properties properties = new Properties();
                            properties.load(input);
                            for (int i = 0; i < cues.length; i++)
                                properties.setProperty("cue" + i + "Ms", Long.toString(cues[i]));
                            properties.store(output, "Klepto DJ track analysis");
                        } else {
                            input.transferTo(output);
                        }
                    }
                    output.closeEntry();
                }
            }
            if (!MessageDigest.isEqual(before, digest(original)))
                throw new IOException("The original package changed during cue detection.");
            Files.move(result, destination);
            return cues;
        } finally {
            if (prepared != null)
                Files.deleteIfExists(prepared.stagedAudio.toPath());
            if (staging != null)
                Files.deleteIfExists(staging);
            if (result != null)
                Files.deleteIfExists(result);
        }
    }

    private static byte[] digest(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new DigestInputStream(Files.newInputStream(path), digest)) {
                byte[] buffer = new byte[65536];
                while (input.read(buffer) != -1) { }
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
