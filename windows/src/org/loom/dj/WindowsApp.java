/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.FileVisitResult;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;

public final class WindowsApp {
    private final JFrame window = new JFrame("Klepto DJ - Windows preparation");
    private final JTextField ffmpeg = new JTextField("ffmpeg");
    private final JTextField output = new JTextField();
    private final javax.swing.JPasswordField pairing = new javax.swing.JPasswordField();
    private final JTextField phoneFolder = new JTextField("PC Tracks");
    private final JTextArea status = new JTextArea(18, 68);
    private final JButton chooseTracks = new JButton("Analyse Waveform & BPM");
    private final JButton autoCues = new JButton("Analyse & Apply Cue Points");
    private final JButton sendTracks = new JButton("Send prepared tracks");
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JLabel progressStatus = new JLabel("Ready");
    private final JButton cancel = new JButton("Cancel");
    private volatile boolean cancelRequested;
    private static final java.util.Set<String> AUDIO_EXTENSIONS = java.util.Set.of(
            "mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "aiff", "aif", "wma");

    private static final class AnalysisItem {
        final Path source;
        final Path destination;
        AnalysisItem(Path source, Path destination) {
            this.source = source;
            this.destination = destination;
        }
    }

    private WindowsApp() {
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        java.net.URL icon = WindowsApp.class.getResource("/org/loom/dj/app-icon.png");
        if (icon == null)
            throw new IllegalStateException("The application icon is missing.");
        window.setIconImage(new javax.swing.ImageIcon(icon).getImage());
        JPanel settings = new JPanel(new GridLayout(4, 1));
        JPanel executableRow = new JPanel(new BorderLayout(6, 0));
        executableRow.add(new JLabel("FFmpeg executable"), BorderLayout.WEST);
        executableRow.add(ffmpeg, BorderLayout.CENTER);
        JButton chooseFfmpeg = new JButton("Browse");
        chooseFfmpeg.addActionListener(event -> chooseFfmpeg());
        executableRow.add(chooseFfmpeg, BorderLayout.EAST);
        settings.add(executableRow);
        JPanel outputRow = new JPanel(new BorderLayout(6, 0));
        outputRow.add(new JLabel("Prepared folder"), BorderLayout.WEST);
        outputRow.add(output, BorderLayout.CENTER);
        JButton chooseOutput = new JButton("Browse");
        chooseOutput.addActionListener(event -> chooseOutput());
        outputRow.add(chooseOutput, BorderLayout.EAST);
        settings.add(outputRow);
        JPanel pairingRow = new JPanel(new BorderLayout(6, 0));
        pairingRow.add(new JLabel("Phone pairing code"), BorderLayout.WEST);
        pairingRow.add(pairing, BorderLayout.CENTER);
        settings.add(pairingRow);
        JPanel folderRow = new JPanel(new BorderLayout(6, 0));
        folderRow.add(new JLabel("Phone library folder"), BorderLayout.WEST);
        folderRow.add(phoneFolder, BorderLayout.CENTER);
        settings.add(folderRow);
        window.add(settings, BorderLayout.NORTH);
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setText("Prepare tracks with the same beat-grid engine as the phone.\n"
                + "On the phone, open Settings and choose Receive Prepared Tracks.\n");
        window.add(new JScrollPane(status), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        chooseTracks.addActionListener(event -> chooseTracks());
        actions.add(chooseTracks);
        autoCues.setToolTipText("Creates separate cue-suggestion packages for review; existing packages are not changed.");
        autoCues.addActionListener(event -> autoCueFolder());
        actions.add(autoCues);
        sendTracks.addActionListener(event -> sendTracks());
        actions.add(sendTracks);
        JPanel footer = new JPanel(new BorderLayout());
        footer.add(actions, BorderLayout.NORTH);
        JPanel progressPanel = new JPanel(new BorderLayout(8, 0));
        progress.setStringPainted(true);
        progressPanel.add(progressStatus, BorderLayout.WEST);
        progressPanel.add(progress, BorderLayout.CENTER);
        cancel.setEnabled(false);
        cancel.addActionListener(event -> {
            cancelRequested = true;
            cancel.setEnabled(false);
            progressStatus.setText("Cancel requested; finishing current item");
        });
        progressPanel.add(cancel, BorderLayout.EAST);
        footer.add(progressPanel, BorderLayout.SOUTH);
        window.add(footer, BorderLayout.SOUTH);
        window.pack();
        window.setLocationByPlatform(true);
    }

    private void chooseFfmpeg() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select ffmpeg.exe");
        if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION)
            ffmpeg.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private void chooseOutput() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION)
            output.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    private void chooseTracks() {
        if (output.getText().isBlank() || !Files.isDirectory(Path.of(output.getText()))) {
            JOptionPane.showMessageDialog(window, "Choose an existing prepared folder first.");
            return;
        }
        if (ffmpeg.getText().isBlank()) {
            JOptionPane.showMessageDialog(window, "Choose the FFmpeg executable first.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setMultiSelectionEnabled(true);
        chooser.setFileFilter(new FileNameExtensionFilter("Audio files",
                "mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "aiff", "aif", "wma"));
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION)
            return;
        List<Path> selection = new ArrayList<>();
        for (File file : chooser.getSelectedFiles())
            selection.add(file.toPath());
        Path ffmpegPath = Path.of(ffmpeg.getText());
        Path destination = Path.of(output.getText());
        beginWork("Scanning", 0);
        new SwingWorker<Void, String>() {
            private int completed;
            private int errors;
            private int total;
            @Override
            protected Void doInBackground() {
                List<AnalysisItem> tracks = new ArrayList<>();
                for (Path selected : selection) {
                    if (cancelRequested) break;
                    if (Files.isDirectory(selected)) {
                        Path rootName = selected.getFileName();
                        String folder = rootName == null
                                ? selected.toString().replace(":", "").replace("\\", "").replace("/", "")
                                : rootName.toString();
                        if (folder.isEmpty()) {
                            errors++;
                            publish("Cannot determine a folder name for " + selected);
                            continue;
                        }
                        try {
                            Files.walkFileTree(selected, new SimpleFileVisitor<Path>() {
                                @Override public FileVisitResult preVisitDirectory(Path directory,
                                        BasicFileAttributes attributes) {
                                    return cancelRequested ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                                }
                                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                                    if (cancelRequested) return FileVisitResult.TERMINATE;
                                    if (attributes.isRegularFile() && isAudio(file))
                                        tracks.add(new AnalysisItem(file, destination.resolve(folder)
                                                .resolve(selected.relativize(file).toString() + ".kldj")));
                                    return FileVisitResult.CONTINUE;
                                }
                                @Override public FileVisitResult visitFileFailed(Path file, IOException exception) {
                                    errors++;
                                    publish("Could not scan " + file + ": " + exception.getMessage());
                                    return cancelRequested ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                                }
                            });
                        } catch (IOException | SecurityException exception) {
                            errors++;
                            publish("Could not scan " + selected + ": " + exception.getMessage());
                        }
                    } else if (Files.isRegularFile(selected) && isAudio(selected)) {
                        tracks.add(new AnalysisItem(selected,
                                destination.resolve(selected.getFileName().toString() + ".kldj")));
                    } else {
                        errors++;
                        publish("Not a readable audio file or folder: " + selected);
                    }
                }
                total = tracks.size();
                if (total == 0 && !cancelRequested) {
                    errors++;
                    publish("No audio files were found.");
                }
                for (AnalysisItem item : tracks) {
                    if (cancelRequested) break;
                    Path track = item.source;
                    Path prepared = item.destination;
                    showProgress("Analysing Waveform/BPM", completed, total);
                    if (Files.exists(prepared)) {
                        publish("Skipped existing: " + prepared);
                        showProgress("Analysing Waveform/BPM", ++completed, total);
                        continue;
                    }
                    publish("Analyzing: " + track.getFileName());
                    try {
                        Files.createDirectories(prepared.toAbsolutePath().getParent());
                        double bpm = DesktopAnalyzer.analyze(track, prepared, ffmpegPath);
                        publish(String.format(Locale.ROOT, "Prepared: %s (%.1f BPM)",
                                track.getFileName(), bpm));
                    } catch (IOException | RuntimeException exception) {
                        errors++;
                        publish("Failed: " + track.getFileName() + ": " + exception.getMessage());
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        errors++;
                        publish("Analysis interrupted.");
                        break;
                    }
                    showProgress("Analysing Waveform/BPM", ++completed, total);
                }
                return null;
            }

            @Override
            protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
                status.setCaretPosition(status.getDocument().getLength());
            }

            @Override
            protected void done() {
                finishWork(this, completed, total, errors);
            }
        }.execute();
    }

    private static boolean isAudio(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && AUDIO_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private void autoCueFolder() {
        if (output.getText().isBlank() || !Files.isDirectory(Path.of(output.getText()))) {
            JOptionPane.showMessageDialog(window, "Choose an existing prepared folder first.");
            return;
        }
        Path folder = Path.of(output.getText());
        beginWork("Scanning", 0);
        new SwingWorker<Void, String>() {
            private int completed;
            private int errors;
            private int total;
            @Override protected Void doInBackground() {
                List<Path> bundles = new ArrayList<>();
                try {
                    Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
                        @Override public FileVisitResult preVisitDirectory(Path directory,
                                BasicFileAttributes attributes) {
                            return cancelRequested ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                        }
                        @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                            if (cancelRequested) return FileVisitResult.TERMINATE;
                            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                            if (attributes.isRegularFile() && name.endsWith(".kldj")
                                    && !name.endsWith(".autocues.kldj"))
                                bundles.add(file);
                            return FileVisitResult.CONTINUE;
                        }
                        @Override public FileVisitResult visitFileFailed(Path file, IOException exception) {
                            errors++;
                            publish("Could not scan " + file + ": " + exception.getMessage());
                            return cancelRequested ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                        }
                    });
                } catch (IOException | SecurityException exception) {
                    errors++;
                    publish("Could not scan " + folder + ": " + exception.getMessage());
                }
                bundles.sort(null);
                total = bundles.size();
                if (total == 0 && !cancelRequested) {
                    errors++;
                    publish("No prepared .kldj tracks were found.");
                }
                for (Path track : bundles) {
                    if (cancelRequested) break;
                    showProgress("Detecting Cues", completed, total);
                    String name = track.getFileName().toString();
                    Path destination = track.resolveSibling(name.substring(0, name.length() - 5)
                            + ".autocues.kldj");
                    try {
                        long[] cues = AutoCueBundle.create(track, destination);
                        publish(String.format(Locale.ROOT,
                                "Suggested cues for %s: intro %.1fs, break %.1fs, drop %.1fs",
                                name, cues[0] / 1000.0, cues[1] / 1000.0, cues[2] / 1000.0));
                    } catch (IOException | RuntimeException exception) {
                        errors++;
                        publish("No cue package for " + name + ": " + exception.getMessage());
                    }
                    showProgress("Detecting Cues", ++completed, total);
                }
                return null;
            }
            @Override protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
            }
            @Override protected void done() {
                finishWork(this, completed, total, errors);
                status.append("Review cue suggestions before use.\n");
            }
        }.execute();
    }

    private void sendTracks() {
        String code = new String(pairing.getPassword());
        String folder = phoneFolder.getText().trim();
        if (code.isBlank() || folder.isEmpty()) {
            JOptionPane.showMessageDialog(window, "Enter the phone pairing code and destination folder.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        if (!output.getText().isBlank() && Files.isDirectory(Path.of(output.getText())))
            chooser.setCurrentDirectory(Path.of(output.getText()).toFile());
        chooser.setMultiSelectionEnabled(true);
        chooser.setFileFilter(new FileNameExtensionFilter("Prepared tracks", "kldj"));
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION)
            return;
        List<Path> selected = new ArrayList<>();
        for (File file : chooser.getSelectedFiles())
            selected.add(file.toPath());
        beginWork("Transferring", selected.size());
        new SwingWorker<Void, String>() {
            private int completed;
            private int errors;
            @Override protected Void doInBackground() {
                for (Path track : selected) {
                    if (cancelRequested) break;
                    showProgress("Transferring", completed, selected.size());
                    publish("Sending: " + track.getFileName());
                    try {
                        publish("Received: " + DesktopSender.send(code, folder, track));
                    } catch (IOException | java.security.GeneralSecurityException | RuntimeException exception) {
                        errors++;
                        publish("Not received: " + track.getFileName() + ": " + exception.getMessage());
                    }
                    showProgress("Transferring", ++completed, selected.size());
                }
                return null;
            }
            @Override protected void process(List<String> messages) {
                for (String message : messages)
                    status.append(message + "\n");
            }
            @Override protected void done() {
                finishWork(this, completed, selected.size(), errors);
            }
        }.execute();
    }

    private void beginWork(String stage, int total) {
        cancelRequested = false;
        chooseTracks.setEnabled(false);
        autoCues.setEnabled(false);
        sendTracks.setEnabled(false);
        cancel.setEnabled(true);
        progress.setValue(0);
        progressStatus.setText(stage + "  0 of " + total);
    }

    private void showProgress(String stage, int completed, int total) {
        SwingUtilities.invokeLater(() -> {
            progress.setValue(total == 0 ? 0 : completed * 100 / total);
            if (!cancelRequested)
                progressStatus.setText(stage + "  " + completed + " of " + total);
        });
    }

    private void finishWork(SwingWorker<?, ?> worker, int completed, int total, int errors) {
        try {
            worker.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            errors++;
            status.append("Could not retrieve the operation result: interrupted.\n");
        } catch (java.util.concurrent.ExecutionException exception) {
            errors++;
            status.append("Operation failed: " + exception.getCause() + "\n");
        }
        chooseTracks.setEnabled(true);
        autoCues.setEnabled(true);
        sendTracks.setEnabled(true);
        cancel.setEnabled(false);
        progress.setValue(total == 0 ? 0 : completed * 100 / total);
        String result = cancelRequested ? "Cancelled"
                : errors == 0 ? "Done" : "Completed with errors";
        String summary = result + ": " + completed + " of " + total
                + ", " + errors + " errors.";
        progressStatus.setText(summary);
        status.append(summary + "\n");
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new WindowsApp().window.setVisible(true));
    }
}
